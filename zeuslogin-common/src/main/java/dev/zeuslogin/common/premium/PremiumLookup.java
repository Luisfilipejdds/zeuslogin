package dev.zeuslogin.common.premium;

import java.util.UUID;

/** Resposta da Mojang: status + UUID real (so preenchido quando PREMIUM). */
public record PremiumLookup(PremiumStatus status, UUID uuid) {

    public static final PremiumLookup NOT_PREMIUM = new PremiumLookup(PremiumStatus.NOT_PREMIUM, null);
    public static final PremiumLookup UNKNOWN = new PremiumLookup(PremiumStatus.UNKNOWN, null);

    public static PremiumLookup premium(UUID uuid) {
        return new PremiumLookup(PremiumStatus.PREMIUM, uuid);
    }

    public boolean isPremium() {
        return status == PremiumStatus.PREMIUM;
    }
}
