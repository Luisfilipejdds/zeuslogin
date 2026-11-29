package dev.zeuslogin.velocity.listener;

import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.connection.PluginMessageEvent;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.messages.ChannelIdentifier;

/**
 * Um cliente modificado tambem consegue enviar plugin message no canal zeuslogin:auth e
 * tentar mandar "estou autenticado" direto pro backend.
 *
 * <p>Este listener corta isso na raiz: qualquer mensagem do canal cuja ORIGEM seja um
 * jogador e marcada como tratada e nunca chega no servidor Paper. O segredo compartilhado
 * conferido do outro lado e a segunda camada, nao a unica.
 */
public final class PluginMessageGuard {

    private final ChannelIdentifier channel;

    public PluginMessageGuard(ChannelIdentifier channel) {
        this.channel = channel;
    }

    @Subscribe
    public void onPluginMessage(PluginMessageEvent event) {
        if (!channel.getId().equals(event.getIdentifier().getId())) {
            return;
        }
        if (event.getSource() instanceof Player) {
            event.setResult(PluginMessageEvent.ForwardResult.handled());
        }
    }
}
