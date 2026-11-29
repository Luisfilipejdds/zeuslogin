package dev.zeuslogin.velocity.listener;

import dev.zeuslogin.velocity.ZeusLoginVelocity;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.command.CommandExecuteEvent;
import com.velocitypowered.api.event.player.PlayerChatEvent;
import com.velocitypowered.api.event.player.ServerPreConnectEvent;
import com.velocitypowered.api.proxy.Player;

import java.util.Locale;
import java.util.Set;

/**
 * Bloqueio de comandos e chat de quem ainda nao autenticou.
 *
 * <p>Fazer isso no proxy - e nao no backend - tem duas vantagens concretas:
 * pega tambem os comandos do proprio proxy (/server, /glist e o que mais estiver
 * registrado la), e garante que a senha digitada em /login nunca e encaminhada para o
 * servidor Paper, entao nao aparece em log de backend nenhum.
 */
public final class RestrictionListener {

    /** Unicos comandos liberados antes de autenticar. */
    private static final Set<String> ALLOWED_WHILE_PENDING = Set.of(
            "register", "registre", "registro", "registrar", "reg",
            "login", "logar", "entrar", "l");

    private final ZeusLoginVelocity plugin;

    public RestrictionListener(ZeusLoginVelocity plugin) {
        this.plugin = plugin;
    }

    @Subscribe
    public void onCommandExecute(CommandExecuteEvent event) {
        CommandSource source = event.getCommandSource();
        if (!(source instanceof Player player) || plugin.getAuthManager().isAuthenticated(player)) {
            return;
        }
        if (ALLOWED_WHILE_PENDING.contains(rootCommand(event.getCommand()))) {
            return;
        }
        event.setResult(CommandExecuteEvent.CommandResult.denied());
        player.sendMessage(plugin.getMessages().get("blocked.command"));
    }

    /**
     * Impede troca de servidor antes de autenticar.
     *
     * <p>A primeira conexao (previousServer vazio) tem que passar - e ela que leva o
     * jogador ate onde ele vai digitar a senha. O que fica barrado e o salto de um
     * servidor para outro, que outro plugin do proxy ou um forced-host poderia disparar e
     * levar alguem nao autenticado para dentro de um backend sensivel.
     */
    @Subscribe
    public void onServerPreConnect(ServerPreConnectEvent event) {
        Player player = event.getPlayer();
        if (event.getPreviousServer() == null || plugin.getAuthManager().isAuthenticated(player)) {
            return;
        }
        event.setResult(ServerPreConnectEvent.ServerResult.denied());
        player.sendMessage(plugin.getMessages().get("blocked.server-switch"));
    }

    @Subscribe
    public void onChat(PlayerChatEvent event) {
        Player player = event.getPlayer();
        if (plugin.getAuthManager().isAuthenticated(player)) {
            return;
        }
        event.setResult(PlayerChatEvent.ChatResult.denied());
        player.sendMessage(plugin.getMessages().get("blocked.chat"));
    }

    private static String rootCommand(String command) {
        int space = command.indexOf(' ');
        String root = space < 0 ? command : command.substring(0, space);
        // um jogador pode digitar "/Login" ou "minecraft:login"
        int colon = root.indexOf(':');
        if (colon >= 0) {
            root = root.substring(colon + 1);
        }
        return root.toLowerCase(Locale.ROOT);
    }
}
