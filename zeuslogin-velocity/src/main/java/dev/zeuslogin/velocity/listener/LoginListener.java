package dev.zeuslogin.velocity.listener;

import dev.zeuslogin.common.account.Account;
import dev.zeuslogin.common.account.AccountType;
import dev.zeuslogin.common.storage.StorageException;
import dev.zeuslogin.velocity.ZeusLoginVelocity;
import com.velocitypowered.api.event.EventTask;
import com.velocitypowered.api.event.ResultedEvent.ComponentResult;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.connection.LoginEvent;
import com.velocitypowered.api.proxy.Player;

import java.util.Optional;
import java.util.UUID;

/**
 * Aqui a identidade ja esta resolvida: isOnlineMode() diz, sem margem de duvida, se o
 * jogador provou ser dono de uma conta original.
 *
 * <ul>
 *   <li>Original: conta criada/atualizada sozinha e sessao ja nasce autenticada.</li>
 *   <li>Pirata: sessao nasce trancada, esperando /registre ou /login.</li>
 * </ul>
 */
public final class LoginListener {

    private final ZeusLoginVelocity plugin;

    public LoginListener(ZeusLoginVelocity plugin) {
        this.plugin = plugin;
    }

    @Subscribe
    public EventTask onLogin(LoginEvent event) {
        return EventTask.async(() -> handle(event));
    }

    private void handle(LoginEvent event) {
        if (!event.getResult().isAllowed()) {
            return;
        }
        Player player = event.getPlayer();
        String ip = player.getRemoteAddress().getAddress().getHostAddress();
        boolean premium = player.isOnlineMode();

        Optional<Account> found;
        try {
            found = plugin.getStorage().findByName(player.getUsername());
        } catch (StorageException ex) {
            plugin.getLogger().error("Banco indisponivel no login de {}", player.getUsername(), ex);
            event.setResult(ComponentResult.denied(plugin.getMessages().get("kick.database-error")));
            return;
        }

        // Bedrock e checado antes de premium/pirata: ele chega em offline mode (foi o
        // que o PreLoginListener forcou), entao sem esta ramificacao cairia em
        // handleCracked e ficaria preso pedindo /registre.
        if (plugin.getBedrockSupport().isBedrockPlayer(player.getUniqueId(), player.getUsername())) {
            handleBedrock(event, player, ip, found.orElse(null));
            return;
        }

        if (premium) {
            handlePremium(event, player, ip, found.orElse(null));
        } else {
            handleCracked(event, player, ip, found.orElse(null));
        }
    }

    /**
     * Jogador de Bedrock: entra direto, sem senha.
     *
     * <p>Nao ha o que verificar aqui porque a verificacao ja aconteceu fora: o Geyser so
     * repassa a conexao depois da autenticacao no Xbox Live, e o Floodgate assina esses
     * dados com a key.pem. Se alguem forjasse a conexao, ela nem chegaria com identidade
     * de Floodgate.
     *
     * <p>O UUID vem do Floodgate (derivado do XUID) e e estavel entre sessoes, entao
     * serve como identidade permanente do mesmo jeito que o UUID da Mojang serve para o
     * jogador original.
     */
    private void handleBedrock(LoginEvent event, Player player, String ip, Account existing) {
        long now = System.currentTimeMillis();
        Account account = existing;

        if (account == null) {
            account = Account.newBedrock(player.getUsername(), player.getUniqueId(), ip);
        } else if (account.getType() == AccountType.PREMIUM) {
            // Uma conta gravada como PREMIUM com nick de Bedrock nao deveria existir: o
            // prefixo do Floodgate torna os dois espacos de nome disjuntos. Se aconteceu,
            // e sinal de prefixo trocado na config depois que a conta ja existia - recusar
            // e mais seguro do que rebaixar sozinho uma conta original para Bedrock.
            plugin.getLogger().warn("Conta {} esta gravada como original mas conectou como Bedrock."
                    + " Confira o username-prefix do Floodgate contra o do ZeusLogin.",
                    player.getUsername());
            event.setResult(ComponentResult.denied(
                    plugin.getMessages().get("kick.premium-name-protected")));
            return;
        } else {
            account.setName(player.getUsername());
            account.setUniqueId(player.getUniqueId());
            account.setType(AccountType.BEDROCK);
            account.setPasswordHash(null);
            account.setLastLoginAt(now);
            account.setLastIp(ip);
        }

        try {
            plugin.getStorage().save(account);
        } catch (StorageException ex) {
            plugin.getLogger().error("Falha ao salvar a conta Bedrock {}", player.getUsername(), ex);
            event.setResult(ComponentResult.denied(plugin.getMessages().get("kick.database-error")));
            return;
        }

        var session = plugin.getAuthManager().open(player, account, true);

        // Mesma razao do premium: conta Bedrock nao tem hash. Se o auto-login estivesse
        // desligado, o jogador cairia na tela de /login com hash null, toda senha seria
        // recusada e ele levaria o bloqueio por tentativas sem ter como acertar.
        if (plugin.getSettings().isBedrockAutoLogin() || account.getPasswordHash() == null) {
            session.setAuthenticated(true);
        }
    }

    private void handlePremium(LoginEvent event, Player player, String ip, Account existing) {
        long now = System.currentTimeMillis();
        Account account = existing;

        if (account == null) {
            account = Account.newPremium(player.getUsername(), player.getUniqueId(), ip);
        } else {
            // O UUID da Mojang NAO muda quando o dono troca de nick - e justamente por isso
            // que ele e a identidade real. Entao "mesmo nick, UUID diferente" nunca e a
            // mesma pessoa: e um nick que foi liberado e pego por outro alguem.
            //
            // Sobrescrever o UUID aqui entregaria a conta antiga (rank, dados, tudo que o
            // backend indexa por nick) para o novo dono do nick. Recusamos e deixamos a
            // decisao para a staff, que tem /zeuslogin unregister e /zeuslogin info.
            UUID knownPremiumUuid = account.getPremiumUniqueId();
            if (knownPremiumUuid != null && !knownPremiumUuid.equals(player.getUniqueId())) {
                plugin.getLogger().warn("Conta original {} recusada: o nick esta gravado com o UUID {}"
                                + " mas quem autenticou foi {}. Nick reciclado na Mojang -"
                                + " resolva com /zeuslogin info e /zeuslogin unregister.",
                        player.getUsername(), knownPremiumUuid, player.getUniqueId());
                event.setResult(ComponentResult.denied(
                        plugin.getMessages().get("kick.premium-uuid-mismatch")));
                return;
            }

            account.setName(player.getUsername());
            account.setUniqueId(player.getUniqueId());
            account.setPremiumUniqueId(player.getUniqueId());
            account.setType(AccountType.PREMIUM);
            account.setPasswordHash(null);
            account.setLastLoginAt(now);
            account.setLastIp(ip);
        }

        try {
            plugin.getStorage().save(account);
        } catch (StorageException ex) {
            plugin.getLogger().error("Falha ao salvar a conta original {}", player.getUsername(), ex);
            event.setResult(ComponentResult.denied(plugin.getMessages().get("kick.database-error")));
            return;
        }

        var session = plugin.getAuthManager().open(player, account, true);

        // Conta original nao tem senha guardada. Se auto-login estiver desligado e a gente
        // respeitasse isso aqui, o jogador cairia na tela de /login com uma conta cujo hash
        // e null: TODA senha seria recusada, ele levaria o bloqueio de 3 tentativas e
        // nunca mais entraria. Sem hash, autenticar e a unica saida coerente.
        if (plugin.getSettings().isPremiumAutoLogin() || account.getPasswordHash() == null) {
            session.setAuthenticated(true);
        }
    }

    private void handleCracked(LoginEvent event, Player player, String ip, Account existing) {
        // Rede de seguranca: em condicao normal o PreLoginListener teria forcado online mode
        // para um nick premium, entao chegar aqui como offline significa que algo furou
        // (config trocada em runtime, outro plugin mexendo no resultado). Fail-closed.
        if (existing != null && existing.getType() == AccountType.PREMIUM) {
            event.setResult(ComponentResult.denied(
                    plugin.getMessages().get("kick.premium-name-protected")));
            return;
        }
        plugin.getAuthManager().open(player, existing, false);
    }
}
