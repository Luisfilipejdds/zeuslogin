package dev.zeuslogin.common.util;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** Mesma formula que o Minecraft usa em offline-mode - precisa bater byte a byte. */
public final class OfflineUuid {

    private OfflineUuid() {
    }

    public static UUID of(String name) {
        return UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(StandardCharsets.UTF_8));
    }
}
