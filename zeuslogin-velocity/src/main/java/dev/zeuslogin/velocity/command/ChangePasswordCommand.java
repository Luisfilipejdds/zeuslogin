package dev.zeuslogin.velocity.command;

import dev.zeuslogin.common.account.Account;
import dev.zeuslogin.common.password.PasswordPolicy;
import dev.zeuslogin.common.storage.StorageException;
import dev.zeuslogin.velocity.ZeusLoginVelocity;
import dev.zeuslogin.velocity.auth.AuthSession;
import dev.zeuslogin.velocity.text.Messages;
import com.velocitypowered.api.command.SimpleCommand;
import com.velocitypowered.api.proxy.Player;

import java.util.List;
import java.util.concurrent.TimeUnit;

/** /mudarsenha &lt;senha atual&gt; &lt;senha nova&gt; */
public final class ChangePasswordCommand implements SimpleCommand {

    private final ZeusLoginVelocity plugin;

    public ChangePasswordCommand(ZeusLoginVelocity plugin) {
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
        if (session == null || !session.isAuthenticated()) {
            player.sendMessage(messages.get("blocked.command"));
            return;
        }
        if (session.isPremium() || session.getAccount() == null || session.getAccount().isPremium()) {
            player.sendMessage(messages.get("password.premium-has-none"));
            return;
        }

        String[] args = invocation.arguments();
        if (args.length != 2) {
            player.sendMessage(messages.get("password.change-usage"));
            return;
        }

        // Sem limite aqui, quem sentasse no PC de um jogador logado poderia adivinhar a
        // senha atual a vontade e trocar a senha da conta - tomando ela de vez.
        long blocked = plugin.getLoginThrottle().remainingMillis(session.getLowercaseName(), session.getIp());
        if (blocked > 0) {
            player.sendMessage(messages.get("password.change-locked",
                    Messages.placeholder("minutes", TimeUnit.MILLISECONDS.toMinutes(blocked) + 1)));
            return;
        }

        PasswordPolicy policy = plugin.getSettings().getPasswordPolicy();
        PasswordPolicy.Result check = policy.check(args[1], player.getUsername());
        if (check != PasswordPolicy.Result.OK) {
            player.sendMessage(switch (check) {
                case TOO_SHORT -> messages.get("password.too-short",
                        Messages.placeholder("min", policy.getMinLength()));
                case TOO_LONG -> messages.get("password.too-long",
                        Messages.placeholder("max", policy.getMaxLength()));
                case EQUALS_NAME -> messages.get("password.equals-name");
                case BLACKLISTED -> messages.get("password.blacklisted");
                case OK -> messages.get("error.unexpected");
            });
            return;
        }

        if (!session.beginVerification()) {
            player.sendMessage(messages.get("login.in-progress"));
            return;
        }

        // Dois BCrypts (verificar a atual + gerar a nova): pool de hash, nunca o de I/O.
        String current = args[0];
        String next = args[1];
        boolean queued = plugin.submitHash(() -> {
            try {
                apply(player, session, current, next);
            } finally {
                session.endVerification();
            }
        });
        if (!queued) {
            session.endVerification();
            player.sendMessage(messages.get("error.busy"));
        }
    }

    private void apply(Player player, AuthSession session, String current, String next) {
        Messages messages = plugin.getMessages();
        if (!player.isActive()) {
            return;
        }
        Account account = session.getAccount();

        if (!plugin.getPasswordHasher().verify(current.toCharArray(), account.getPasswordHash())) {
            int remaining = plugin.getLoginThrottle()
                    .registerFailure(session.getLowercaseName(), session.getIp());
            plugin.getLogger().warn("Senha atual errada em /mudarsenha de {} ({}), restam {}",
                    session.getName(), session.getIp(), remaining);
            player.sendMessage(messages.get("password.wrong-current"));
            return;
        }
        try {
            account.setPasswordHash(plugin.getPasswordHasher().hash(next.toCharArray()));
            plugin.getStorage().save(account);
            plugin.getLoginThrottle().clear(session.getLowercaseName(), session.getIp());
            player.sendMessage(messages.get("password.changed"));
        } catch (StorageException ex) {
            plugin.getLogger().error("Falha ao trocar a senha de {}", player.getUsername(), ex);
            player.sendMessage(messages.get("error.database"));
        }
    }

    @Override
    public List<String> suggest(Invocation invocation) {
        return List.of();
    }
}
