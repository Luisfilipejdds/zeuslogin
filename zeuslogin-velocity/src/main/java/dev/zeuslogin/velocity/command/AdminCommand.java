package dev.zeuslogin.velocity.command;

import dev.zeuslogin.common.account.Account;
import dev.zeuslogin.common.account.AccountType;
import dev.zeuslogin.common.password.PasswordPolicy;
import dev.zeuslogin.common.storage.StorageException;
import dev.zeuslogin.common.util.OfflineUuid;
import dev.zeuslogin.velocity.ZeusLoginVelocity;
import dev.zeuslogin.velocity.auth.AuthSession;
import dev.zeuslogin.velocity.text.Messages;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.command.SimpleCommand;
import com.velocitypowered.api.proxy.Player;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/** /zeuslogin - manutencao de contas pela staff. Permissao: zeuslogin.admin */
public final class AdminCommand implements SimpleCommand {

    private static final List<String> SUBCOMMANDS = List.of(
            "reload", "info", "unregister", "resetpassword", "forcelogin", "premium", "cracked", "alts");

    private final ZeusLoginVelocity plugin;

    public AdminCommand(ZeusLoginVelocity plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean hasPermission(Invocation invocation) {
        return invocation.source().hasPermission("zeuslogin.admin");
    }

    @Override
    public void execute(Invocation invocation) {
        CommandSource source = invocation.source();
        Messages messages = plugin.getMessages();
        String[] args = invocation.arguments();

        if (args.length == 0) {
            source.sendMessage(messages.get("admin.usage"));
            return;
        }

        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "reload" -> source.sendMessage(plugin.reload()
                    ? messages.get("admin.reloaded")
                    : messages.get("admin.reload-failed"));

            case "info" -> requireName(source, args, "/zeuslogin info <nick>",
                    name -> async(() -> info(source, name)));

            case "unregister" -> requireName(source, args, "/zeuslogin unregister <nick>",
                    name -> async(() -> unregister(source, name)));

            case "forcelogin" -> requireName(source, args, "/zeuslogin forcelogin <nick>",
                    name -> forceLogin(source, name));

            case "premium" -> requireName(source, args, "/zeuslogin premium <nick>",
                    name -> async(() -> convertToPremium(source, name)));

            case "alts" -> requireName(source, args, "/zeuslogin alts <nick>",
                    name -> async(() -> alts(source, name)));

            case "resetpassword" -> {
                if (args.length < 3) {
                    source.sendMessage(messages.get("admin.usage-detail",
                            Messages.placeholder("usage", "/zeuslogin resetpassword <nick> <nova senha>")));
                    return;
                }
                hashAsync(source, () -> resetPassword(source, args[1], args[2]));
            }

            case "cracked" -> {
                if (args.length < 3) {
                    source.sendMessage(messages.get("admin.usage-detail",
                            Messages.placeholder("usage", "/zeuslogin cracked <nick> <senha inicial>")));
                    return;
                }
                hashAsync(source, () -> convertToCracked(source, args[1], args[2]));
            }

            default -> source.sendMessage(messages.get("admin.usage"));
        }
    }

    private void requireName(CommandSource source, String[] args, String usage,
                             java.util.function.Consumer<String> action) {
        if (args.length < 2) {
            source.sendMessage(plugin.getMessages().get("admin.usage-detail",
                    Messages.placeholder("usage", usage)));
            return;
        }
        action.accept(args[1]);
    }

    private void async(Runnable runnable) {
        plugin.getIoExecutor().execute(runnable);
    }

    /** Subcomandos que geram BCrypt vao para o pool de hash, como todo o resto. */
    private void hashAsync(CommandSource source, Runnable runnable) {
        if (!plugin.submitHash(runnable)) {
            source.sendMessage(plugin.getMessages().get("error.busy"));
        }
    }

    private void info(CommandSource source, String name) {
        Messages messages = plugin.getMessages();
        try {
            Optional<Account> found = plugin.getStorage().findByName(name);
            if (found.isEmpty()) {
                source.sendMessage(messages.get("admin.not-found", Messages.placeholder("player", name)));
                return;
            }
            Account account = found.get();
            SimpleDateFormat format = new SimpleDateFormat("dd/MM/yyyy HH:mm");
            source.sendMessage(messages.get("admin.info",
                    Messages.placeholder("player", account.getName()),
                    Messages.placeholder("type", account.getType().name()),
                    Messages.placeholder("uuid", account.getUniqueId().toString()),
                    Messages.placeholder("registered", format.format(new Date(account.getRegisteredAt()))),
                    Messages.placeholder("lastlogin", format.format(new Date(account.getLastLoginAt()))),
                    Messages.placeholder("ip", String.valueOf(account.getLastIp()))));
        } catch (StorageException ex) {
            fail(source, "info", name, ex);
        }
    }

    private void unregister(CommandSource source, String name) {
        Messages messages = plugin.getMessages();
        try {
            boolean removed = plugin.getStorage().delete(name.toLowerCase(Locale.ROOT));
            plugin.getPremiumChecker().invalidate(name);
            source.sendMessage(removed
                    ? messages.get("admin.unregistered", Messages.placeholder("player", name))
                    : messages.get("admin.not-found", Messages.placeholder("player", name)));

            if (removed) {
                plugin.getProxy().getPlayer(name).ifPresent(player ->
                        player.disconnect(messages.get("kick.account-removed")));
            }
        } catch (StorageException ex) {
            fail(source, "unregister", name, ex);
        }
    }

    private void resetPassword(CommandSource source, String name, String newPassword) {
        Messages messages = plugin.getMessages();
        PasswordPolicy policy = plugin.getSettings().getPasswordPolicy();
        if (policy.check(newPassword, name) != PasswordPolicy.Result.OK) {
            source.sendMessage(messages.get("admin.weak-password",
                    Messages.placeholder("min", policy.getMinLength())));
            return;
        }
        try {
            Optional<Account> found = plugin.getStorage().findByName(name);
            if (found.isEmpty()) {
                source.sendMessage(messages.get("admin.not-found", Messages.placeholder("player", name)));
                return;
            }
            Account account = found.get();
            if (account.isPremium()) {
                source.sendMessage(messages.get("admin.premium-has-no-password",
                        Messages.placeholder("player", account.getName())));
                return;
            }
            account.setPasswordHash(plugin.getPasswordHasher().hash(newPassword.toCharArray()));
            plugin.getStorage().save(account);
            plugin.getLoginThrottle().clear(account.getLowercaseName(), null);
            source.sendMessage(messages.get("admin.password-reset",
                    Messages.placeholder("player", account.getName())));
        } catch (StorageException ex) {
            fail(source, "resetpassword", name, ex);
        }
    }

    /** Destrava alguem que esta preso na tela de login (ex: senha perdida com a staff junto). */
    private void forceLogin(CommandSource source, String name) {
        Messages messages = plugin.getMessages();
        Optional<Player> target = plugin.getProxy().getPlayer(name);
        if (target.isEmpty()) {
            source.sendMessage(messages.get("admin.player-offline", Messages.placeholder("player", name)));
            return;
        }
        Player player = target.get();
        AuthSession session = plugin.getAuthManager().find(player).orElse(null);
        if (session == null || session.isAuthenticated()) {
            source.sendMessage(messages.get("admin.already-authenticated",
                    Messages.placeholder("player", player.getUsername())));
            return;
        }
        plugin.getAuthManager().completeLogin(player, session, messages.get("login.forced"));
        source.sendMessage(messages.get("admin.force-login-done",
                Messages.placeholder("player", player.getUsername())));
    }

    /**
     * Converte uma conta pirata existente em original.
     * Serve pra migracao: nick que ja estava no banco como pirata mas cujo dono e o
     * jogador original de verdade.
     */
    private void convertToPremium(CommandSource source, String name) {
        Messages messages = plugin.getMessages();
        try {
            Optional<Account> found = plugin.getStorage().findByName(name);
            if (found.isEmpty()) {
                source.sendMessage(messages.get("admin.not-found", Messages.placeholder("player", name)));
                return;
            }
            var lookup = plugin.getPremiumChecker().lookup(name);
            if (!lookup.isPremium()) {
                source.sendMessage(messages.get("admin.not-premium", Messages.placeholder("player", name)));
                return;
            }
            Account account = found.get();
            account.setType(AccountType.PREMIUM);
            account.setPasswordHash(null);
            account.setUniqueId(lookup.uuid());
            account.setPremiumUniqueId(lookup.uuid());
            plugin.getStorage().save(account);
            source.sendMessage(messages.get("admin.converted-premium",
                    Messages.placeholder("player", account.getName())));

            plugin.getProxy().getPlayer(name).ifPresent(player ->
                    player.disconnect(messages.get("kick.account-changed")));
        } catch (StorageException ex) {
            fail(source, "premium", name, ex);
        }
    }

    private void convertToCracked(CommandSource source, String name, String password) {
        Messages messages = plugin.getMessages();
        try {
            Optional<Account> found = plugin.getStorage().findByName(name);
            if (found.isEmpty()) {
                source.sendMessage(messages.get("admin.not-found", Messages.placeholder("player", name)));
                return;
            }
            Account account = found.get();
            account.setType(AccountType.CRACKED);
            account.setPremiumUniqueId(null);
            account.setUniqueId(OfflineUuid.of(account.getName()));
            account.setPasswordHash(plugin.getPasswordHasher().hash(password.toCharArray()));
            plugin.getStorage().save(account);
            source.sendMessage(messages.get("admin.converted-cracked",
                    Messages.placeholder("player", account.getName())));

            plugin.getProxy().getPlayer(name).ifPresent(player ->
                    player.disconnect(messages.get("kick.account-changed")));
        } catch (StorageException ex) {
            fail(source, "cracked", name, ex);
        }
    }

    private void alts(CommandSource source, String name) {
        Messages messages = plugin.getMessages();
        try {
            Optional<Account> found = plugin.getStorage().findByName(name);
            if (found.isEmpty() || found.get().getLastIp() == null) {
                source.sendMessage(messages.get("admin.not-found", Messages.placeholder("player", name)));
                return;
            }
            List<String> names = plugin.getStorage().findNamesByIp(found.get().getLastIp());
            source.sendMessage(messages.get("admin.alts",
                    Messages.placeholder("player", found.get().getName()),
                    Messages.placeholder("count", names.size()),
                    Messages.placeholder("names", String.join(", ", names))));
        } catch (StorageException ex) {
            fail(source, "alts", name, ex);
        }
    }

    private void fail(CommandSource source, String action, String name, StorageException ex) {
        plugin.getLogger().error("Falha no /zeuslogin {} {}", action, name, ex);
        source.sendMessage(plugin.getMessages().get("error.database"));
    }

    @Override
    public List<String> suggest(Invocation invocation) {
        // Nao confiar so no hasPermission do CommandManager: sem isso, um jogador comum
        // poderia descobrir a lista de comandos de staff e nicks online pelo Tab.
        if (!hasPermission(invocation)) {
            return List.of();
        }
        String[] args = invocation.arguments();
        if (args.length <= 1) {
            String prefix = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
            return SUBCOMMANDS.stream().filter(sub -> sub.startsWith(prefix)).toList();
        }
        if (args.length == 2) {
            String prefix = args[1].toLowerCase(Locale.ROOT);
            return plugin.getProxy().getAllPlayers().stream()
                    .map(Player::getUsername)
                    .filter(username -> username.toLowerCase(Locale.ROOT).startsWith(prefix))
                    .toList();
        }
        return List.of();
    }
}
