package dev.zeuslogin.velocity.command;

import dev.zeuslogin.common.account.Account;
import dev.zeuslogin.common.storage.StorageException;
import dev.zeuslogin.velocity.ZeusLoginVelocity;
import dev.zeuslogin.velocity.auth.AuthSession;
import dev.zeuslogin.velocity.text.Messages;
import com.velocitypowered.api.command.SimpleCommand;
import com.velocitypowered.api.proxy.Player;

import java.util.List;
import java.util.concurrent.TimeUnit;

/** /login &lt;senha&gt; - autentica uma conta pirata ja registrada. */
public final class LoginCommand implements SimpleCommand {

    private final ZeusLoginVelocity plugin;

    public LoginCommand(ZeusLoginVelocity plugin) {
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
            player.sendMessage(messages.get("login.already-authenticated"));
            return;
        }
        if (!session.isRegistered()) {
            player.sendMessage(messages.get("login.not-registered"));
            return;
        }

        String[] args = invocation.arguments();
        if (args.length != 1) {
            player.sendMessage(messages.get("login.usage"));
            return;
        }

        // O bloqueio da CONTA vale aqui, e nao no pre-login: o jogador consegue entrar e
        // ver quanto falta, mas nao consegue tentar senha. Ver LoginThrottle.
        long lockedMillis = plugin.getLoginThrottle().remainingByName(session.getLowercaseName());
        if (lockedMillis > 0) {
            player.sendMessage(messages.get("login.locked",
                    Messages.placeholder("minutes", TimeUnit.MILLISECONDS.toMinutes(lockedMillis) + 1)));
            return;
        }

        if (!session.beginVerification()) {
            player.sendMessage(messages.get("login.in-progress"));
            return;
        }

        String password = args[0];
        boolean queued = plugin.submitHash(() -> {
            try {
                verify(player, session, password);
            } finally {
                session.endVerification();
            }
        });
        if (!queued) {
            session.endVerification();
            player.sendMessage(messages.get("error.busy"));
        }
    }

    private void verify(Player player, AuthSession session, String password) {
        Messages messages = plugin.getMessages();

        // O estado pode ter mudado enquanto a tarefa esperava na fila: o jogador saiu, ou
        // a staff deu /zeuslogin forcelogin. Nos dois casos o BCrypt seria desperdicio -
        // e no segundo, um completeLogin duplicado.
        if (!player.isActive() || session.isAuthenticated()) {
            return;
        }

        Account account = session.getAccount();
        if (account == null) {
            player.sendMessage(messages.get("login.not-registered"));
            return;
        }

        if (plugin.getPasswordHasher().verify(password.toCharArray(), account.getPasswordHash())) {
            account.setLastLoginAt(System.currentTimeMillis());
            account.setLastIp(session.getIp());
            try {
                plugin.getStorage().updateLastLogin(
                        account.getLowercaseName(), account.getLastLoginAt(), session.getIp());
            } catch (StorageException ex) {
                // login vale mesmo assim: nao vale barrar quem acertou a senha por causa disso
                plugin.getLogger().warn("Falha ao gravar ultimo login de {}", account.getName(), ex);
            }
            plugin.getAuthManager().completeLogin(player, session, messages.get("login.success"));
            return;
        }

        int remaining = plugin.getLoginThrottle().registerFailure(session.getLowercaseName(), session.getIp());
        if (remaining <= 0) {
            plugin.getLogger().warn("{} ({}) bloqueado por {} min apos {} senhas erradas",
                    session.getName(), session.getIp(),
                    plugin.getSettings().getLockoutMinutes(),
                    plugin.getLoginThrottle().getMaxAttempts());
            player.disconnect(messages.get("kick.locked-out",
                    Messages.placeholder("minutes", plugin.getSettings().getLockoutMinutes()),
                    Messages.placeholder("attempts", plugin.getLoginThrottle().getMaxAttempts())));
            return;
        }
        player.sendMessage(messages.get("login.wrong-password",
                Messages.placeholder("remaining", remaining)));
    }

    @Override
    public List<String> suggest(Invocation invocation) {
        return List.of();
    }
}
