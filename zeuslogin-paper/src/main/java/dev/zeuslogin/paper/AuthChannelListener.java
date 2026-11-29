package dev.zeuslogin.paper;

import dev.zeuslogin.common.protocol.AuthProtocol;
import org.bukkit.entity.Player;
import org.bukkit.plugin.messaging.PluginMessageListener;
import org.jetbrains.annotations.NotNull;

import java.util.Optional;

/**
 * Recebe do proxy a ordem de destravar (ou travar) um jogador.
 *
 * <p>Do lado do Bukkit e impossivel distinguir "mensagem vinda do proxy" de "mensagem
 * vinda do cliente": as duas chegam com um Player como remetente. Entao este listener
 * parte do principio de que TODA mensagem pode ser forjada e so aceita a que passar por
 * tres filtros:
 *
 * <ol>
 *   <li>o plugin tem um segredo valido configurado (senao nada e aceito, ponto);</li>
 *   <li>a assinatura HMAC-SHA256 fecha com esse segredo, e o timestamp e recente;</li>
 *   <li>a mensagem fala do proprio jogador que a entregou - ninguem destrava outra pessoa.</li>
 * </ol>
 *
 * <p>A defesa de fora e o proxy cancelar o encaminhamento do que veio de jogador
 * (PluginMessageGuard). Isto aqui e o que segura se aquela camada faltar - por exemplo se
 * o plugin do proxy for removido e o do backend continuar instalado.
 */
public final class AuthChannelListener implements PluginMessageListener {

    private final ZeusLoginPaper plugin;

    public AuthChannelListener(ZeusLoginPaper plugin) {
        this.plugin = plugin;
    }

    @Override
    public void onPluginMessageReceived(@NotNull String channel, @NotNull Player player, byte @NotNull [] message) {
        if (!AuthProtocol.CHANNEL.equals(channel)) {
            return;
        }
        if (!plugin.hasUsableSecret()) {
            // ja foi gritado no boot; aqui so garantimos que nada passa
            return;
        }

        Optional<AuthProtocol.StateMessage> decoded =
                AuthProtocol.verify(plugin.getBackendSecret(), message);

        if (decoded.isEmpty()) {
            plugin.reportRejectedMessage(player);
            return;
        }
        AuthProtocol.StateMessage state = decoded.get();

        if (!state.player().equals(player.getUniqueId())) {
            plugin.reportRejectedMessage(player);
            return;
        }

        if (plugin.isDebug()) {
            plugin.getLogger().info("[debug] recebido do proxy: " + player.getName()
                    + " -> " + (state.authenticated() ? "AUTENTICADO" : "TRANCADO"));
        }

        if (state.authenticated()) {
            plugin.unlock(player);
        } else {
            plugin.lock(player);
        }
    }
}
