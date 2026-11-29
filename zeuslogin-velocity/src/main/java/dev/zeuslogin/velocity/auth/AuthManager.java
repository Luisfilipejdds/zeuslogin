package dev.zeuslogin.velocity.auth;

import dev.zeuslogin.common.account.Account;
import dev.zeuslogin.common.protocol.AuthProtocol;
import dev.zeuslogin.velocity.ZeusLoginVelocity;
import dev.zeuslogin.velocity.text.Messages;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.messages.ChannelIdentifier;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.title.Title;

import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * Dono do estado de autenticacao de quem esta online.
 *
 * <p>Regra central do plugin: enquanto a sessao existir com authenticated=false, o jogador
 * nao tem permissao pra nada. Quem aplica isso sao os listeners (proxy) e o modulo Paper
 * (backend) - aqui so mora a verdade.
 */
public final class AuthManager {

    private final ZeusLoginVelocity plugin;
    private final ChannelIdentifier channel;
    private final Map<UUID, AuthSession> sessions = new ConcurrentHashMap<>();

    public AuthManager(ZeusLoginVelocity plugin, ChannelIdentifier channel) {
        this.plugin = plugin;
        this.channel = channel;
    }

    public AuthSession open(Player player, Account account, boolean premium) {
        AuthSession session = new AuthSession(
                player.getUniqueId(),
                player.getUsername(),
                player.getRemoteAddress().getAddress().getHostAddress(),
                premium,
                account);
        AuthSession previous = sessions.put(player.getUniqueId(), session);
        if (previous != null) {
            previous.cancelTasks();
        }
        return session;
    }

    public Optional<AuthSession> find(UUID uuid) {
        return Optional.ofNullable(sessions.get(uuid));
    }

    public Optional<AuthSession> find(Player player) {
        return find(player.getUniqueId());
    }

    /**
     * Fail-closed: se por qualquer motivo nao existe sessao para o jogador (erro de boot,
     * reload no meio do login), ele conta como NAO autenticado.
     */
    public boolean isAuthenticated(Player player) {
        AuthSession session = sessions.get(player.getUniqueId());
        return session != null && session.isAuthenticated();
    }

    public void close(UUID uuid) {
        AuthSession session = sessions.remove(uuid);
        if (session != null) {
            session.cancelTasks();
        }
    }

    public int onlinePendingCount() {
        return (int) sessions.values().stream().filter(session -> !session.isAuthenticated()).count();
    }

    /** Liga o cronometro de kick e o lembrete em action bar de quem ainda nao logou. */
    public void beginPending(Player player, AuthSession session) {
        Messages messages = plugin.getMessages();
        String key = session.isRegistered() ? "login.prompt" : "register.prompt";

        player.sendMessage(messages.get(key));

        // Conta bloqueada por erros de senha continua podendo CONECTAR (ver
        // LoginThrottle). Avisar ja na entrada evita que o dono descubra so depois de
        // digitar a senha - e diz a ele que alguem tentou entrar com o nick dele.
        if (session.isRegistered()) {
            long locked = plugin.getLoginThrottle().remainingByName(session.getLowercaseName());
            if (locked > 0) {
                player.sendMessage(messages.get("login.locked",
                        Messages.placeholder("minutes", TimeUnit.MILLISECONDS.toMinutes(locked) + 1)));
            }
        }

        player.showTitle(Title.title(
                messages.get(session.isRegistered() ? "title.login" : "title.register"),
                messages.get(session.isRegistered() ? "subtitle.login" : "subtitle.register"),
                Title.Times.times(Duration.ofMillis(300), Duration.ofSeconds(4), Duration.ofMillis(500))));

        int timeout = plugin.getSettings().getLoginTimeoutSeconds();
        if (timeout > 0) {
            session.setTimeoutTask(plugin.getProxy().getScheduler()
                    .buildTask(plugin, () -> {
                        if (!session.isAuthenticated() && player.isActive()) {
                            player.disconnect(messages.get("kick.timeout",
                                    Messages.placeholder("seconds", timeout)));
                        }
                    })
                    .delay(timeout, TimeUnit.SECONDS)
                    .schedule());
        }

        int interval = plugin.getSettings().getReminderIntervalSeconds();
        if (interval > 0) {
            Component reminder = messages.get(session.isRegistered()
                    ? "login.reminder" : "register.reminder");
            session.setReminderTask(plugin.getProxy().getScheduler()
                    .buildTask(plugin, () -> {
                        if (session.isAuthenticated() || !player.isActive()) {
                            session.cancelTasks();
                            return;
                        }
                        player.sendActionBar(reminder);
                    })
                    .delay(1, TimeUnit.SECONDS)
                    .repeat(interval, TimeUnit.SECONDS)
                    .schedule());
        }
    }

    /** Marca como autenticado, destrava o backend e para os avisos. */
    public void completeLogin(Player player, AuthSession session, Component feedback) {
        session.setAuthenticated(true);
        session.cancelTasks();
        plugin.getLoginThrottle().clear(session.getLowercaseName(), session.getIp());

        if (feedback != null) {
            player.sendMessage(feedback);
        }
        player.clearTitle();
        player.sendActionBar(Component.empty());
        sendStateToBackend(player);
    }

    /**
     * Informa o servidor Paper atual se o jogador esta liberado.
     * Chamado ao autenticar e a cada troca de servidor (o backend novo comeca sempre
     * trancado ate receber essa mensagem).
     */
    public void sendStateToBackend(Player player) {
        String secret = plugin.getSettings().getBackendSecret();
        byte state = isAuthenticated(player)
                ? AuthProtocol.STATE_AUTHENTICATED
                : AuthProtocol.STATE_LOCKED;
        byte[] payload = AuthProtocol.encodeState(secret, player.getUniqueId(), state);

        var currentServer = player.getCurrentServer();
        if (currentServer.isEmpty()) {
            // Sem backend nao ha ninguem pra destravar. Se isso aparecer depois de um
            // login bem-sucedido, o jogador ficaria preso - por isso e WARN, nao debug.
            plugin.getLogger().warn("Nao foi possivel enviar o estado de {}: sem servidor atual",
                    player.getUsername());
            return;
        }

        boolean sent = currentServer.get().sendPluginMessage(channel, payload);
        if (!sent) {
            plugin.getLogger().warn("O backend recusou a mensagem de autenticacao de {} no canal {}."
                    + " O jogador vai continuar travado.", player.getUsername(), channel.getId());
        } else if (plugin.getSettings().isDebug()) {
            plugin.getLogger().info("[debug] estado {} enviado para o backend de {}",
                    state == AuthProtocol.STATE_AUTHENTICATED ? "AUTENTICADO" : "TRANCADO",
                    player.getUsername());
        }
    }

    public void shutdown() {
        sessions.values().forEach(AuthSession::cancelTasks);
        sessions.clear();
    }
}
