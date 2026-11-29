package dev.zeuslogin.velocity.config;

import dev.zeuslogin.common.password.PasswordPolicy;
import dev.zeuslogin.common.storage.StorageSettings;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/** Snapshot imutavel do config.yml. Recriado inteiro no /zeuslogin reload. */
public final class PluginSettings {

    /** O que fazer quando a API da Mojang nao responde e o nick e desconhecido. */
    public enum MojangFallback {
        DENY,
        ALLOW_AS_CRACKED;

        static MojangFallback parse(String raw) {
            return "ALLOW_AS_CRACKED".equalsIgnoreCase(String.valueOf(raw).trim())
                    ? ALLOW_AS_CRACKED : DENY;
        }
    }

    private final StorageSettings storage;
    private final PasswordPolicy passwordPolicy;
    private final String backendSecret;
    private final int bcryptCost;
    private final int loginTimeoutSeconds;
    private final int maxLoginAttempts;
    private final int ipLockoutMultiplier;
    private final int lockoutMinutes;
    private final int hashThreads;
    private final int mojangMaxRequestsPerMinute;
    private final boolean premiumEnabled;
    private final boolean premiumAutoLogin;
    private final boolean protectPremiumNames;
    private final MojangFallback mojangFallback;
    private final long premiumPositiveTtlMillis;
    private final long premiumNegativeTtlMillis;
    private final int maxAccountsPerIp;
    private final int maxJoinsPerIpPerMinute;
    private final boolean fontEnabled;
    private final String fontKey;
    private final int reminderIntervalSeconds;
    private final boolean bedrockEnabled;
    private final String bedrockUsernamePrefix;
    private final boolean bedrockAutoLogin;
    private final boolean debug;

    private PluginSettings(YamlConfig cfg, Path dataDirectory) {
        StorageSettings.Type type = StorageSettings.Type.parse(cfg.getString("storage.type", "SQLITE"));
        if (type == StorageSettings.Type.MYSQL) {
            this.storage = StorageSettings.mysql(
                    cfg.getString("storage.mysql.host", "localhost"),
                    cfg.getInt("storage.mysql.port", 3306),
                    cfg.getString("storage.mysql.database", "zeuslogin"),
                    cfg.getString("storage.mysql.username", "root"),
                    cfg.getString("storage.mysql.password", ""),
                    cfg.getInt("storage.mysql.pool-size", 8),
                    cfg.getString("storage.mysql.properties", "useSSL=false&characterEncoding=utf8"));
        } else {
            this.storage = StorageSettings.sqlite(
                    dataDirectory.resolve(cfg.getString("storage.sqlite.file", "accounts.db")));
        }

        this.backendSecret = cfg.getString("security.backend-secret", "");
        this.bcryptCost = cfg.getInt("security.bcrypt-cost", 12);
        this.passwordPolicy = new PasswordPolicy(
                cfg.getInt("security.password.min-length", 6),
                cfg.getInt("security.password.max-length", 64),
                cfg.getBoolean("security.password.block-password-equals-name", true),
                cfg.getStringList("security.password.blacklist"));
        this.loginTimeoutSeconds = cfg.getInt("security.login-timeout-seconds", 60);
        this.maxLoginAttempts = Math.max(1, cfg.getInt("security.max-login-attempts", 3));
        this.ipLockoutMultiplier = Math.max(1, cfg.getInt("security.ip-lockout-multiplier", 3));
        this.lockoutMinutes = Math.max(1, cfg.getInt("security.lockout-minutes", 5));
        this.hashThreads = Math.max(0, cfg.getInt("security.hash-threads", 0));

        this.premiumEnabled = cfg.getBoolean("premium.enabled", true);
        this.premiumAutoLogin = cfg.getBoolean("premium.auto-login", true);
        this.protectPremiumNames = cfg.getBoolean("premium.protect-premium-names", true);
        this.mojangFallback = MojangFallback.parse(cfg.getString("premium.on-mojang-unavailable", "DENY"));
        this.premiumPositiveTtlMillis =
                TimeUnit.MINUTES.toMillis(cfg.getLong("premium.cache.positive-minutes", 360));
        this.premiumNegativeTtlMillis =
                TimeUnit.MINUTES.toMillis(cfg.getLong("premium.cache.negative-minutes", 60));
        this.mojangMaxRequestsPerMinute =
                Math.max(0, cfg.getInt("premium.max-mojang-requests-per-minute", 120));

        this.maxAccountsPerIp = cfg.getInt("antibot.max-accounts-per-ip", 3);
        this.maxJoinsPerIpPerMinute = cfg.getInt("antibot.max-joins-per-ip-per-minute", 6);

        this.bedrockEnabled = cfg.getBoolean("bedrock.enabled", false);
        this.bedrockUsernamePrefix = cfg.getString("bedrock.username-prefix", ".");
        this.bedrockAutoLogin = cfg.getBoolean("bedrock.auto-login", true);

        this.fontEnabled = cfg.getBoolean("font.enabled", true);
        this.fontKey = cfg.getString("font.key", "zeuslogin:versalete").toLowerCase(Locale.ROOT);
        this.reminderIntervalSeconds = Math.max(0, cfg.getInt("messages.reminder-interval-seconds", 10));
        this.debug = cfg.getBoolean("debug", false);
    }

    /** Liga o rastro do handshake proxy-&gt;backend. Util quando alguem fica travado apos logar. */
    public boolean isDebug() {
        return debug;
    }

    public static PluginSettings load(Path dataDirectory) throws IOException {
        return new PluginSettings(YamlConfig.loadOrCopy(dataDirectory, "config.yml", PluginSettings.class),
                dataDirectory);
    }

    public StorageSettings getStorage() {
        return storage;
    }

    public PasswordPolicy getPasswordPolicy() {
        return passwordPolicy;
    }

    public String getBackendSecret() {
        return backendSecret;
    }

    public int getBcryptCost() {
        return bcryptCost;
    }

    public int getLoginTimeoutSeconds() {
        return loginTimeoutSeconds;
    }

    public int getMaxLoginAttempts() {
        return maxLoginAttempts;
    }

    /** Limite de erros por IP = max-login-attempts x este valor. */
    public int getIpLockoutMultiplier() {
        return ipLockoutMultiplier;
    }

    /** Threads dedicadas a BCrypt. 0 = automatico (metade dos nucleos, minimo 2). */
    public int getHashThreads() {
        return hashThreads;
    }

    /** Teto proprio de consultas a Mojang por minuto. 0 = sem teto. */
    public int getMojangMaxRequestsPerMinute() {
        return mojangMaxRequestsPerMinute;
    }

    public int getLockoutMinutes() {
        return lockoutMinutes;
    }

    public long getLockoutMillis() {
        return TimeUnit.MINUTES.toMillis(lockoutMinutes);
    }

    public boolean isPremiumEnabled() {
        return premiumEnabled;
    }

    public boolean isPremiumAutoLogin() {
        return premiumAutoLogin;
    }

    public boolean isProtectPremiumNames() {
        return protectPremiumNames;
    }

    public MojangFallback getMojangFallback() {
        return mojangFallback;
    }

    public long getPremiumPositiveTtlMillis() {
        return premiumPositiveTtlMillis;
    }

    public long getPremiumNegativeTtlMillis() {
        return premiumNegativeTtlMillis;
    }

    public int getMaxAccountsPerIp() {
        return maxAccountsPerIp;
    }

    public int getMaxJoinsPerIpPerMinute() {
        return maxJoinsPerIpPerMinute;
    }

    public boolean isFontEnabled() {
        return fontEnabled;
    }

    public String getFontKey() {
        return fontKey;
    }

    public int getReminderIntervalSeconds() {
        return reminderIntervalSeconds;
    }

    /**
     * Liga o suporte a jogador de Bedrock (Geyser + Floodgate). Desligado por padrao:
     * so faz sentido quando o Geyser existe na rede, e ligar sem ele deixaria o prefixo
     * de nick valendo como atalho para pular a checagem de conta original.
     */
    public boolean isBedrockEnabled() {
        return bedrockEnabled;
    }

    /** Tem que ser IGUAL ao username-prefix do config do Floodgate. */
    public String getBedrockUsernamePrefix() {
        return bedrockUsernamePrefix;
    }

    public boolean isBedrockAutoLogin() {
        return bedrockAutoLogin;
    }
}
