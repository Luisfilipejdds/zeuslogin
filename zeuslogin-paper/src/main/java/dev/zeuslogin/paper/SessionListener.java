package dev.zeuslogin.paper;

import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

/** Entrada e saida: quem chega entra trancado; quem sai some do mapa. */
public final class SessionListener implements Listener {

    private final ZeusLoginPaper plugin;

    public SessionListener(ZeusLoginPaper plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent event) {
        // Se a liberacao do proxy chegou antes do join, respeita ela; senao, tranca.
        if (plugin.getRegistry().consumePreAuthorization(event.getPlayer().getUniqueId())) {
            // Esse caminho (premium com login automatico) nunca passa pelo
            // lock/unlock, entao e aqui que a invulnerabilidade presa de
            // sessoes antigas precisa ser limpa.
            plugin.limparInvulnerabilidadeOrfa(event.getPlayer());
            return;
        }
        plugin.lock(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        // Antes daqui so saia o registro do mapa, e a invulnerabilidade ligada
        // pelo lock continuava no jogador - sendo gravada no playerdata dele.
        plugin.restaurarAoSair(event.getPlayer());
        plugin.getRegistry().forget(event.getPlayer().getUniqueId());
    }
}
