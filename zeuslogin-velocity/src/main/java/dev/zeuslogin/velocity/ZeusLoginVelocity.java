package dev.zeuslogin.velocity;

import com.google.inject.Inject;
import dev.zeuslogin.common.password.PasswordHasher;
import dev.zeuslogin.common.premium.PremiumChecker;
import dev.zeuslogin.common.protocol.AuthProtocol;
import dev.zeuslogin.common.storage.AuthStorage;
import dev.zeuslogin.common.storage.SqlAuthStorage;
import dev.zeuslogin.common.storage.StorageException;
import dev.zeuslogin.velocity.auth.AuthManager;
import dev.zeuslogin.velocity.auth.BedrockSupport;
import dev.zeuslogin.velocity.auth.ConnectionThrottle;
import dev.zeuslogin.velocity.auth.LoginThrottle;
import dev.zeuslogin.velocity.command.AdminCommand;
import dev.zeuslogin.velocity.command.ChangePasswordCommand;
import dev.zeuslogin.velocity.command.LoginCommand;
import dev.zeuslogin.velocity.command.RegisterCommand;
import dev.zeuslogin.velocity.config.PluginSettings;
import dev.zeuslogin.velocity.listener.ConnectionListener;
import dev.zeuslogin.velocity.listener.LoginListener;
import dev.zeuslogin.velocity.listener.PluginMessageGuard;
import dev.zeuslogin.velocity.listener.PreLoginListener;
import dev.zeuslogin.velocity.listener.RestrictionListener;
import dev.zeuslogin.velocity.security.StartupAudit;
import dev.zeuslogin.velocity.text.Messages;
import com.velocitypowered.api.command.CommandManager;
import com.velocitypowered.api.command.CommandMeta;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent;
import com.velocitypowered.api.event.proxy.ProxyShutdownEvent;
import com.velocitypowered.api.plugin.Plugin;
import com.velocitypowered.api.plugin.annotation.DataDirectory;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.messages.ChannelIdentifier;
import com.velocitypowered.api.proxy.messages.MinecraftChannelIdentifier;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * ZeusLogin - modulo Velocity (autoridade de autenticacao da rede).
 *
 * <p>ATENCAO ao editar a anotacao @Plugin abaixo: o annotation processor do Velocity esta
 * DESLIGADO neste projeto (proc:none no pom raiz - o motivo esta la), entao o
 * velocity-plugin.json e escrito a mao em src/main/resources. Mudou id/versao/main aqui,
 * mude la tambem.
 */
@Plugin(
        id = "zeuslogin",
        name = "ZeusLogin",
        version = "1.0.0",
        description = "Login e registro com auto-login para contas originais e protecao de nick premium",
        authors = {"ZeusLogin contributors"}
)
public final class ZeusLoginVelocity {

    private final ProxyServer proxy;
    private final Logger logger;
    private final Path dataDirectory;

    private volatile PluginSettings settings;
    private volatile Messages messages;

    private AuthStorage storage;
    private PasswordHasher passwordHasher;
    private PremiumChecker premiumChecker;
    private AuthManager authManager;
    private LoginThrottle loginThrottle;
    private ConnectionThrottle connectionThrottle;
    private BedrockSupport bedrockSupport;
    private ExecutorService ioExecutor;
    private ThreadPoolExecutor hashExecutor;
    private ChannelIdentifier authChannel;
    private volatile boolean ready;

    @Inject
    public ZeusLoginVelocity(ProxyServer proxy, Logger logger, @DataDirectory Path dataDirectory) {
        this.proxy = proxy;
        this.logger = logger;
        this.dataDirectory = dataDirectory;
    }

    @Subscribe
    public void onProxyInitialization(ProxyInitializeEvent event) {
        // Qualquer falha inesperada aqui tem que terminar com ready=false, e isso precisa
        // ficar OBVIO no console: um plugin de autenticacao meio inicializado em silencio e
        // pior do que um que nao subiu.
        try {
            initialize();
        } catch (RuntimeException ex) {
            this.ready = false;
            logger.error("Falha inesperada ao iniciar o ZeusLogin. A autenticacao esta"
                    + " DESLIGADA e nenhum jogador vai conseguir entrar.", ex);
        }
    }

    private void initialize() {
        // O PreLoginListener e registrado ANTES de qualquer coisa que possa falhar, e de
        // proposito.
        //
        // Ele recusa toda conexao enquanto isReady() for false. Se o registro ficasse la
        // embaixo, junto dos outros, qualquer 'return' de erro deste metodo sairia sem
        // listener nenhum - e sem listener o Velocity simplesmente aceita todo mundo em
        // offline mode. Ou seja: o caminho de erro entregaria exatamente o buraco que o
        // plugin existe pra fechar, com o console jurando que a autenticacao esta
        // desligada. Falhar fechado depende desta linha estar aqui em cima.
        proxy.getEventManager().register(this, new PreLoginListener(this));

        try {
            this.settings = PluginSettings.load(dataDirectory);
            this.messages = new Messages(dataDirectory, settings.isFontEnabled(), settings.getFontKey());
        } catch (IOException ex) {
            logger.error("Falha ao ler a configuracao. O plugin NAO vai autenticar ninguem.", ex);
            return;
        }

        if (!new StartupAudit(logger).run(settings, dataDirectory,
                proxy.getConfiguration().isOnlineMode())) {
            return;
        }

        this.storage = new SqlAuthStorage(settings.getStorage());
        try {
            storage.initialize();
        } catch (StorageException ex) {
            logger.error("Falha ao conectar no banco de dados. Nenhum jogador vai conseguir entrar.", ex);
            return;
        }

        this.passwordHasher = new PasswordHasher(settings.getBcryptCost());
        this.premiumChecker = new PremiumChecker(
                settings.getPremiumPositiveTtlMillis(), settings.getPremiumNegativeTtlMillis(),
                settings.getMojangMaxRequestsPerMinute());
        this.loginThrottle = new LoginThrottle(settings.getMaxLoginAttempts(),
                settings.getIpLockoutMultiplier(), settings.getLockoutMillis());
        this.connectionThrottle = new ConnectionThrottle(settings.getMaxJoinsPerIpPerMinute());
        this.bedrockSupport = new BedrockSupport(settings.isBedrockEnabled(), settings.getBedrockUsernamePrefix());

        // Dois pools, de proposito.
        //
        // BCrypt custa centenas de ms por chamada - e esse custo e o ponto dele. Com um
        // pool unico, um punhado de /login simultaneos ocupa todas as threads e trava
        // junto o que NAO e caro: gravar ultimo login, /zeuslogin info, consulta de
        // conta. O resultado pratico seria "o servidor nao deixa ninguem logar" por
        // causa de meia duzia de jogadores digitando senha errada.
        //
        // Entao: hashExecutor so para senha (fila limitada - cheia, o jogador recebe
        // "tente de novo" na hora em vez de esperar um minuto por uma resposta que ja
        // nao interessa) e ioExecutor para banco, que e rapido e nao pode ficar atras
        // de uma fila de BCrypt.
        this.ioExecutor = Executors.newFixedThreadPool(4, namedDaemonFactory("io"));
        int hashThreads = settings.getHashThreads() > 0
                ? settings.getHashThreads()
                : Math.max(2, Runtime.getRuntime().availableProcessors() / 2);
        this.hashExecutor = new ThreadPoolExecutor(
                hashThreads, hashThreads,
                0L, TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(Math.max(16, hashThreads * 8)),
                namedDaemonFactory("hash"),
                new ThreadPoolExecutor.AbortPolicy());

        this.authChannel = MinecraftChannelIdentifier.create(AuthProtocol.NAMESPACE, AuthProtocol.NAME);
        proxy.getChannelRegistrar().register(authChannel);

        this.authManager = new AuthManager(this, authChannel);

        // PreLoginListener ja foi registrado no inicio deste metodo (ver comentario la).
        proxy.getEventManager().register(this, new LoginListener(this));
        proxy.getEventManager().register(this, new ConnectionListener(this));
        proxy.getEventManager().register(this, new RestrictionListener(this));
        proxy.getEventManager().register(this, new PluginMessageGuard(authChannel));

        registerCommands();

        // limpeza dos mapas de throttle: sem isso eles so crescem com o tempo
        proxy.getScheduler().buildTask(this, () -> {
            loginThrottle.purgeExpired();
            connectionThrottle.purgeExpired();

            // Relato agrupado do orcamento da Mojang. Um log por consulta barrada seria
            // exatamente o que um flood quer: o ataque virando spam em disco.
            long barradas = premiumChecker.drainBudgetRejections();
            if (barradas > 0) {
                logger.warn("{} consulta(s) a Mojang foram barradas pelo orcamento de {}/min"
                        + " nos ultimos 5 min. Isso costuma ser flood de nicks desconhecidos."
                        + " Nicks novos nao confirmados sao tratados conforme"
                        + " premium.on-mojang-unavailable ({}).",
                        barradas, settings.getMojangMaxRequestsPerMinute(), settings.getMojangFallback());
            }
        }).delay(5, TimeUnit.MINUTES).repeat(5, TimeUnit.MINUTES).schedule();

        this.ready = true;
        logger.info("ZeusLogin pronto. Banco: {} | auto-login premium: {} | threads de hash: {}",
                settings.getStorage().getType(),
                settings.isPremiumAutoLogin() ? "ligado" : "desligado",
                hashThreads);
    }

    private void registerCommands() {
        CommandManager commands = proxy.getCommandManager();

        CommandMeta register = commands.metaBuilder("register")
                .aliases("registre", "registro", "registrar", "reg")
                .plugin(this).build();
        commands.register(register, new RegisterCommand(this));

        CommandMeta login = commands.metaBuilder("login")
                .aliases("logar", "entrar", "l")
                .plugin(this).build();
        commands.register(login, new LoginCommand(this));

        CommandMeta changePassword = commands.metaBuilder("mudarsenha")
                .aliases("changepassword", "alterarsenha", "trocarsenha")
                .plugin(this).build();
        commands.register(changePassword, new ChangePasswordCommand(this));

        CommandMeta admin = commands.metaBuilder("zeuslogin")
                .aliases("zlogin")
                .plugin(this).build();
        commands.register(admin, new AdminCommand(this));
    }

    @Subscribe
    public void onProxyShutdown(ProxyShutdownEvent event) {
        this.ready = false;
        if (authManager != null) {
            authManager.shutdown();
        }
        if (hashExecutor != null) {
            hashExecutor.shutdownNow();
        }
        if (ioExecutor != null) {
            ioExecutor.shutdown();
        }
        if (storage != null) {
            storage.close();
        }
    }

    /** Recarrega config.yml e messages.yml. Trocar de banco continua exigindo restart. */
    public boolean reload() {
        try {
            PluginSettings reloaded = PluginSettings.load(dataDirectory);

            // Auditar ANTES de aplicar. Sem isso, um /zeuslogin reload com o segredo
            // trocado por engano passaria a assinar com a chave errada: o backend recusaria
            // tudo e ninguem mais seria destravado, com o servidor cheio. Config ruim e
            // descartada e a que estava valendo continua no ar.
            if (!new StartupAudit(logger).run(reloaded, dataDirectory,
                    proxy.getConfiguration().isOnlineMode())) {
                logger.error("Reload RECUSADO: a configuracao nova nao passou na auditoria."
                        + " A configuracao anterior continua ativa.");
                return false;
            }

            this.messages = new Messages(dataDirectory, reloaded.isFontEnabled(), reloaded.getFontKey());
            this.settings = reloaded;
            this.passwordHasher = new PasswordHasher(reloaded.getBcryptCost());
            this.loginThrottle = new LoginThrottle(reloaded.getMaxLoginAttempts(),
                    reloaded.getIpLockoutMultiplier(), reloaded.getLockoutMillis());
            this.connectionThrottle = new ConnectionThrottle(reloaded.getMaxJoinsPerIpPerMinute());
            this.bedrockSupport = new BedrockSupport(reloaded.isBedrockEnabled(), reloaded.getBedrockUsernamePrefix());

            // Instancia nova em vez de clearCache(): assim um ajuste no orcamento de
            // consultas a Mojang vale a partir do reload, e nao so no proximo restart.
            this.premiumChecker = new PremiumChecker(
                    reloaded.getPremiumPositiveTtlMillis(), reloaded.getPremiumNegativeTtlMillis(),
                    reloaded.getMojangMaxRequestsPerMinute());

            // O pool de hash e redimensionado no lugar - recriar derrubaria verificacoes
            // de senha que estao acontecendo neste instante.
            int hashThreads = reloaded.getHashThreads() > 0
                    ? reloaded.getHashThreads()
                    : Math.max(2, Runtime.getRuntime().availableProcessors() / 2);
            if (hashExecutor != null && hashExecutor.getCorePoolSize() != hashThreads) {
                hashExecutor.setMaximumPoolSize(Math.max(hashThreads, hashExecutor.getCorePoolSize()));
                hashExecutor.setCorePoolSize(hashThreads);
                hashExecutor.setMaximumPoolSize(hashThreads);
            }
            return true;
        } catch (IOException ex) {
            logger.error("Falha ao recarregar a configuracao", ex);
            return false;
        }
    }

    private static ThreadFactory namedDaemonFactory(String role) {
        AtomicInteger counter = new AtomicInteger();
        return runnable -> {
            Thread thread = new Thread(runnable, "zeuslogin-" + role + "-" + counter.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        };
    }

    /**
     * Enfileira uma verificacao/geracao de hash de senha.
     *
     * <p>Fila cheia devolve false em vez de bloquear: o jogador recebe "tente de novo" na
     * hora, que e melhor do que esperar meio minuto por uma resposta que ele ja desistiu
     * de ver - e evita que um flood de /login acumule trabalho caro sem limite.
     *
     * @return false quando o pool nao aceitou o trabalho; o chamador avisa o jogador.
     */
    public boolean submitHash(Runnable work) {
        ThreadPoolExecutor executor = this.hashExecutor;
        if (executor == null || executor.isShutdown()) {
            return false;
        }
        try {
            executor.execute(work);
            return true;
        } catch (RejectedExecutionException ex) {
            return false;
        }
    }

    public ProxyServer getProxy() {
        return proxy;
    }

    public Logger getLogger() {
        return logger;
    }

    public PluginSettings getSettings() {
        return settings;
    }

    public Messages getMessages() {
        return messages;
    }

    public AuthStorage getStorage() {
        return storage;
    }

    public PasswordHasher getPasswordHasher() {
        return passwordHasher;
    }

    public PremiumChecker getPremiumChecker() {
        return premiumChecker;
    }

    public AuthManager getAuthManager() {
        return authManager;
    }

    public LoginThrottle getLoginThrottle() {
        return loginThrottle;
    }

    public ConnectionThrottle getConnectionThrottle() {
        return connectionThrottle;
    }

    public BedrockSupport getBedrockSupport() {
        return bedrockSupport;
    }

    /**
     * Pool para banco (consultas e gravacoes disparadas por comando ou evento).
     * Hash de senha NAO vai aqui - use {@link #submitHash(Runnable)}.
     */
    public ExecutorService getIoExecutor() {
        return ioExecutor;
    }

    /** false enquanto o boot falhou - os listeners usam isso para recusar conexao. */
    public boolean isReady() {
        return ready;
    }
}
