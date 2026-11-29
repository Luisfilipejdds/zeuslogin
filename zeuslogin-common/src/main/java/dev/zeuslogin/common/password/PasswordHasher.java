package dev.zeuslogin.common.password;

import at.favre.lib.crypto.bcrypt.BCrypt;

import java.nio.charset.StandardCharsets;

/**
 * BCrypt com custo configuravel.
 *
 * <p>Custo 12 leva ~200-400ms por hash numa CPU de servidor comum. Isso e proposital
 * (encarece brute force), mas significa que hash e verify NUNCA podem rodar na thread
 * de evento do proxy - sempre em pool assincrono.
 */
public final class PasswordHasher {

    /** BCrypt ignora silenciosamente qualquer byte alem do 72o. Bloqueamos antes de chegar la. */
    public static final int MAX_PASSWORD_BYTES = 72;

    private final int cost;

    public PasswordHasher(int cost) {
        this.cost = Math.max(8, Math.min(16, cost));
    }

    public int getCost() {
        return cost;
    }

    public String hash(char[] password) {
        return BCrypt.withDefaults().hashToString(cost, password);
    }

    public boolean verify(char[] password, String hash) {
        if (hash == null || hash.isEmpty()) {
            return false;
        }
        try {
            return BCrypt.verifyer().verify(password, hash.toCharArray()).verified;
        } catch (IllegalArgumentException ex) {
            // hash corrompido / formato desconhecido no banco
            return false;
        }
    }

    public static boolean fitsInBcrypt(String password) {
        return password.getBytes(StandardCharsets.UTF_8).length <= MAX_PASSWORD_BYTES;
    }
}
