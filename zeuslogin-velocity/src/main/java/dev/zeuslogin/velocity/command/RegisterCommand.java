package dev.zeuslogin.velocity.command;

import dev.zeuslogin.common.account.Account;
import dev.zeuslogin.common.password.PasswordPolicy;
import dev.zeuslogin.common.premium.PremiumStatus;
import dev.zeuslogin.common.storage.StorageException;
import dev.zeuslogin.velocity.ZeusLoginVelocity;
import dev.zeuslogin.velocity.auth.AuthSession;
import dev.zeuslogin.velocity.text.Messages;
import com.velocitypowered.api.command.SimpleCommand;
import com.velocitypowered.api.proxy.Player;

import java.util.List;
import java.util.concurrent.RejectedExecutionException;

/** /registre &lt;senha&gt; &lt;senha&gt; - cria a conta pirata. */
public final class RegisterCommand implements SimpleCommand {

    private final ZeusLoginVelocity plugin;

    public RegisterCommand(ZeusLoginVelocity plugin) {
        this.plugin = plugin;
    }

    @Override
    public void execute(Invocation invocation) {
        Messages messages = plugin.getMessages();
        if (!(invocation.source() instanceof Player player)) {
            invocation.source().sendMessage(messages.get("error.players-only"));
            return;
        }

        AuthSession session = plugin.getAuthManager().find(player).orElse(null);
        if (session == null) {
            player.sendMessage(messages.get("error.no-session"));
            return;
        }
        if (session.isAuthenticated()) {
            player.sendMessage(messages.get("register.already-authenticated"));
            return;
        }
        if (session.isRegistered()) {
            player.sendMessage(messages.get("register.already-registered"));
            return;
        }

        String[] args = invocation.arguments();
        if (args.length != 2) {
            player.sendMessage(messages.get("register.usage"));
            return;
        }
        if (!args[0].equals(args[1])) {
            player.sendMessage(messages.get("register.mismatch"));
            return;
        }

        PasswordPolicy policy = plugin.getSettings().getPasswordPolicy();
        PasswordPolicy.Result check = policy.check(args[0], player.getUsername());
        if (check != PasswordPolicy.Result.OK) {
            player.sendMessage(passwordError(check, policy));
            return;
        }

        if (!session.beginVerification()) {
            player.sendMessage(messages.get("login.in-progress"));
            return;
        }

        // Duas etapas em pools diferentes: as checagens (Mojang + banco) sao rede, podem
        // demorar segundos numa queda da Mojang e nao podem prender thread de BCrypt; o
        // hash em si vai para o pool de hash. endVerification() roda uma unica vez, no
        // fim de qualquer um dos caminhos.
        String password = args[0];
        try {
            plugin.getIoExecutor().execute(() -> precheck(player, session, password));
        } catch (RejectedExecutionException ex) {
            session.endVerification();
            player.sendMessage(messages.get("error.busy"));
        }
    }

    /** Etapa 1 (pool de I/O): pode este nick virar conta pirata a partir deste IP? */
    private void precheck(Player player, AuthSession session, String password) {
        Messages messages = plugin.getMessages();
        boolean handedOff = false;
        try {
            if (!player.isActive() || session.isAuthenticated() || session.isRegistered()) {
                return;
            }
            // Segunda barreira contra registro de nick alheio.
            //
            // O PreLoginListener ja deveria ter forcado autenticacao Mojang para um nick
            // premium, mas ele depende de a consulta ter dado certo NAQUELE instante. Com
            // on-mojang-unavailable: ALLOW_AS_CRACKED, uma queda da Mojang - ou um flood
            // que estoure o rate limit de proposito - abriria exatamente a janela para
            // alguem CRIAR uma conta pirata com o nick de um jogador original.
            //
            // Criacao de conta e o unico momento que realmente importa, entao aqui a
            // regra e mais dura que no login: so registra com NOT_PREMIUM confirmado.
            // Em regime isso e um acerto de cache, nao uma chamada de rede.
            if (plugin.getSettings().isPremiumEnabled() && plugin.getSettings().isProtectPremiumNames()) {
                PremiumStatus status = plugin.getPremiumChecker().lookup(player.getUsername()).status();
                if (status == PremiumStatus.PREMIUM) {
                    plugin.getLogger().warn("Registro bloqueado: {} ({}) tentou criar conta pirata"
                            + " com o nick de uma conta original", player.getUsername(), session.getIp());
                    player.disconnect(messages.get("kick.premium-name-protected"));
                    return;
                }
                if (status == PremiumStatus.UNKNOWN) {
                    player.sendMessage(messages.get("register.premium-check-unavailable"));
                    return;
                }
            }

            int maxPerIp = plugin.getSettings().getMaxAccountsPerIp();
            if (maxPerIp > 0 && plugin.getStorage().countRegisteredByIp(session.getIp()) >= maxPerIp) {
                player.sendMessage(messages.get("register.ip-limit",
                        Messages.placeholder("max", maxPerIp)));
                return;
            }

            handedOff = plugin.submitHash(() -> {
                try {
                    createAccount(player, session, password);
                } finally {
                    session.endVerification();
                }
            });
            if (!handedOff) {
                player.sendMessage(messages.get("error.busy"));
            }

        } catch (StorageException ex) {
            plugin.getLogger().error("Falha ao checar o registro de {}", player.getUsername(), ex);
            player.sendMessage(messages.get("error.database"));
        } finally {
            // Se a etapa 2 foi enfileirada, e ELA que libera a vez. Liberar aqui tambem
            // abriria uma janela para um segundo /registre correr em paralelo.
            if (!handedOff) {
                session.endVerification();
            }
        }
    }

    /** Etapa 2 (pool de hash): gera o BCrypt e grava a conta. */
    private void createAccount(Player player, AuthSession session, String password) {
        Messages messages = plugin.getMessages();
        try {
            if (!player.isActive() || session.isAuthenticated() || session.isRegistered()) {
                return;
            }
            String hash = plugin.getPasswordHasher().hash(password.toCharArray());
            Account account = Account.newCracked(
                    player.getUsername(), player.getUniqueId(), hash, session.getIp());
            plugin.getStorage().save(account);
            session.setAccount(account);

            plugin.getAuthManager().completeLogin(player, session, messages.get("register.success"));
            plugin.getLogger().info("Conta pirata registrada: {} ({})",
                    player.getUsername(), session.getIp());

        } catch (StorageException ex) {
            plugin.getLogger().error("Falha ao registrar {}", player.getUsername(), ex);
            player.sendMessage(messages.get("error.database"));
        }
    }

    private net.kyori.adventure.text.Component passwordError(PasswordPolicy.Result result,
                                                             PasswordPolicy policy) {
        Messages messages = plugin.getMessages();
        return switch (result) {
            case TOO_SHORT -> messages.get("password.too-short",
                    Messages.placeholder("min", policy.getMinLength()));
            case TOO_LONG -> messages.get("password.too-long",
                    Messages.placeholder("max", policy.getMaxLength()));
            case EQUALS_NAME -> messages.get("password.equals-name");
            case BLACKLISTED -> messages.get("password.blacklisted");
            case OK -> messages.get("error.unexpected");
        };
    }

    /** Sem sugestao: nao existe motivo pro cliente receber dica de senha. */
    @Override
    public List<String> suggest(Invocation invocation) {
        return List.of();
    }
}
