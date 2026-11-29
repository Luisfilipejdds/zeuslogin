package dev.zeuslogin.common.util;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

/** Precisa bater byte a byte com o que o Minecraft gera em offline mode. */
class OfflineUuidTest {

    @Test
    void mesmaFormulaDoMinecraft() {
        UUID expected = UUID.nameUUIDFromBytes("OfflinePlayer:Fulano".getBytes(StandardCharsets.UTF_8));
        assertEquals(expected, OfflineUuid.of("Fulano"));
    }

    @Test
    void eUuidVersao3() {
        assertEquals(3, OfflineUuid.of("Fulano").version());
    }

    @Test
    void deterministico() {
        assertEquals(OfflineUuid.of("Fulano"), OfflineUuid.of("Fulano"));
    }

    /**
     * O Minecraft diferencia maiuscula no UUID offline. Por isso o banco guarda o UUID da
     * conta separado do nick: a chave de conta e o nick minusculo, mas o UUID nao.
     */
    @Test
    void diferenciaMaiusculas() {
        assertNotEquals(OfflineUuid.of("Fulano"), OfflineUuid.of("fulano"));
    }
}
