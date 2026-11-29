package dev.zeuslogin.common.account;

import java.util.Locale;
import java.util.UUID;

/**
 * Registro de uma conta no banco. A chave real e sempre o nick em minusculo:
 * o Minecraft trata "Fulano" e "fulano" como o mesmo jogador para fins de login,
 * entao a protecao de nick tem que ser case-insensitive.
 */
public final class Account {

    private final String lowercaseName;
    private String name;
    private UUID uniqueId;
    private UUID premiumUniqueId;
    private AccountType type;
    private String passwordHash;
    private final long registeredAt;
    private final String registeredIp;
    private long lastLoginAt;
    private String lastIp;

    public Account(String name,
                   UUID uniqueId,
                   UUID premiumUniqueId,
                   AccountType type,
                   String passwordHash,
                   long registeredAt,
                   String registeredIp,
                   long lastLoginAt,
                   String lastIp) {
        this.name = name;
        this.lowercaseName = name.toLowerCase(Locale.ROOT);
        this.uniqueId = uniqueId;
        this.premiumUniqueId = premiumUniqueId;
        this.type = type;
        this.passwordHash = passwordHash;
        this.registeredAt = registeredAt;
        this.registeredIp = registeredIp;
        this.lastLoginAt = lastLoginAt;
        this.lastIp = lastIp;
    }

    /** Conta pirata recem-criada pelo /registre. */
    public static Account newCracked(String name, UUID offlineUuid, String hash, String ip) {
        long now = System.currentTimeMillis();
        return new Account(name, offlineUuid, null, AccountType.CRACKED, hash, now, ip, now, ip);
    }

    /** Conta original criada sozinha no primeiro acesso, depois do handshake com a Mojang. */
    public static Account newPremium(String name, UUID premiumUuid, String ip) {
        long now = System.currentTimeMillis();
        return new Account(name, premiumUuid, premiumUuid, AccountType.PREMIUM, null, now, ip, now, ip);
    }

    /**
     * Conta de jogador Bedrock, criada sozinha no primeiro acesso.
     *
     * <p>Sem senha, igual a PREMIUM: quem provou a identidade foi o Xbox Live, no Geyser,
     * antes da conexao chegar ao proxy. O UUID e o que o Floodgate atribuiu (derivado do
     * XUID), estavel entre sessoes - por isso serve de identidade permanente.
     */
    public static Account newBedrock(String name, UUID floodgateUuid, String ip) {
        long now = System.currentTimeMillis();
        return new Account(name, floodgateUuid, null, AccountType.BEDROCK, null, now, ip, now, ip);
    }

    public String getLowercaseName() {
        return lowercaseName;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public UUID getUniqueId() {
        return uniqueId;
    }

    public void setUniqueId(UUID uniqueId) {
        this.uniqueId = uniqueId;
    }

    public UUID getPremiumUniqueId() {
        return premiumUniqueId;
    }

    public void setPremiumUniqueId(UUID premiumUniqueId) {
        this.premiumUniqueId = premiumUniqueId;
    }

    public AccountType getType() {
        return type;
    }

    public void setType(AccountType type) {
        this.type = type;
    }

    public boolean isPremium() {
        return type == AccountType.PREMIUM;
    }

    public boolean isBedrock() {
        return type == AccountType.BEDROCK;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public void setPasswordHash(String passwordHash) {
        this.passwordHash = passwordHash;
    }

    public long getRegisteredAt() {
        return registeredAt;
    }

    public String getRegisteredIp() {
        return registeredIp;
    }

    public long getLastLoginAt() {
        return lastLoginAt;
    }

    public void setLastLoginAt(long lastLoginAt) {
        this.lastLoginAt = lastLoginAt;
    }

    public String getLastIp() {
        return lastIp;
    }

    public void setLastIp(String lastIp) {
        this.lastIp = lastIp;
    }
}
