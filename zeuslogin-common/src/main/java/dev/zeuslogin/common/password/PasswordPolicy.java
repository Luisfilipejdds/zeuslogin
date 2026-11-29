package dev.zeuslogin.common.password;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Regras minimas de senha aplicadas no /registre e no /mudarsenha. */
public final class PasswordPolicy {

    public enum Result {
        OK,
        TOO_SHORT,
        TOO_LONG,
        EQUALS_NAME,
        BLACKLISTED
    }

    private final int minLength;
    private final int maxLength;
    private final boolean blockEqualsName;
    private final Set<String> blacklist;

    public PasswordPolicy(int minLength, int maxLength, boolean blockEqualsName, List<String> blacklist) {
        this.minLength = Math.max(4, minLength);
        this.maxLength = Math.min(64, Math.max(this.minLength, maxLength));
        this.blockEqualsName = blockEqualsName;
        this.blacklist = new HashSet<>();
        if (blacklist != null) {
            for (String entry : blacklist) {
                this.blacklist.add(entry.toLowerCase(Locale.ROOT));
            }
        }
    }

    public int getMinLength() {
        return minLength;
    }

    public int getMaxLength() {
        return maxLength;
    }

    public Result check(String password, String playerName) {
        if (password.length() < minLength) {
            return Result.TOO_SHORT;
        }
        if (password.length() > maxLength || !PasswordHasher.fitsInBcrypt(password)) {
            return Result.TOO_LONG;
        }
        if (blockEqualsName && password.equalsIgnoreCase(playerName)) {
            return Result.EQUALS_NAME;
        }
        if (blacklist.contains(password.toLowerCase(Locale.ROOT))) {
            return Result.BLACKLISTED;
        }
        return Result.OK;
    }
}
