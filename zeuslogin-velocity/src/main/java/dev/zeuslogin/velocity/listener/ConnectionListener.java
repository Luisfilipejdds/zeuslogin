package dev.zeuslogin.velocity.listener;

import dev.zeuslogin.common.storage.StorageException;
import dev.zeuslogin.velocity.ZeusLoginVelocity;
import dev.zeuslogin.velocity.auth.AuthSession;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.connection.DisconnectEvent;
import com.velocitypowered.api.event.connection.PostLoginEvent;
import com.velocitypowered.api.event.player.ServerPostConnectEvent;
import com.velocitypowered.api.proxy.Player;

/** Ciclo de vida da sessao: entrada, troca de servidor e saida. */
public final class ConnectionListener {

    private final ZeusLoginVelocity plugin;

    public ConnectionListener(ZeusLoginVelocity plugin) {
        this.plugin = plugin;
    }

    @Subscribe
    public void onPostLogin(PostLoginEvent event) {
        Player player = event.getPlayer();
        plugin.getAuthManager().find(player).ifPresent(session -> {
            if (session.isAuthenticated()) {
                player.sendMessage(plugin.getMessages().get("premium.auto-login"));
                touchLastLogin(session);
            } else {
                plugin.getAuthManager().beginPending(player, session);
            }
        });
    }

    /**
     * O backend SEMPRE comeca tratando o jogador como trancado; e este evento que
     * destrava. Vale para o primeiro servidor e para toda troca depois.
     */
    @Subscribe
    public void onServerPostConnect(ServerPostConnectEvent event) {
        plugin.getAuthManager().sendStateToBackend(event.getPlayer());
    }

    @Subscribe
    public void onDisconnect(DisconnectEvent event) {
        plugin.getAuthManager().close(event.getPlayer().getUniqueId());
    }

    private void touchLastLogin(AuthSession session) {
        plugin.getIoExecutor().execute(() -> {
            try {
                plugin.getStorage().updateLastLogin(
                        session.getLowercaseName(), System.currentTimeMillis(), session.getIp());
            } catch (StorageException ex) {
                plugin.getLogger().warn("Falha ao atualizar ultimo login de {}", session.getName(), ex);
            }
        });
    }
}
