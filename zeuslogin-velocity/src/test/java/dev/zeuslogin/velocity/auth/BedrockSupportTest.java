package dev.zeuslogin.velocity.auth;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BedrockSupportTest {

    /**
     * Desligado, o prefixo NAO pode valer nada - senao bastaria entrar com "." no nick
     * para pular a checagem de conta original.
     */
    @Test
    void desligadoNuncaReconhece() {
        BedrockSupport off = new BedrockSupport(false, ".");
        assertFalse(off.looksLikeBedrockName(".Fulano"));
        assertFalse(off.isBedrockPlayer(UUID.randomUUID(), ".Fulano"));
    }

    @Test
    void reconhecePeloPrefixo() {
        BedrockSupport on = new BedrockSupport(true, ".");
        assertTrue(on.looksLikeBedrockName(".Fulano"));
        assertFalse(on.looksLikeBedrockName("Fulano"));
    }

    @Test
    void prefixoVazioDesligaADeteccaoPorNome() {
        BedrockSupport on = new BedrockSupport(true, "");
        assertFalse(on.looksLikeBedrockName("Fulano"));
        assertFalse(on.looksLikeBedrockName(".Fulano"));
    }

    @Test
    void semFloodgateCaiNoPrefixo() {
        // Sem a API do Floodgate no classpath, isBedrockPlayer usa o nome.
        BedrockSupport on = new BedrockSupport(true, ".");
        assertTrue(on.isBedrockPlayer(UUID.randomUUID(), ".Fulano"));
        assertFalse(on.isBedrockPlayer(UUID.randomUUID(), "Fulano"));
        assertFalse(on.isBedrockPlayer(null, ".Fulano"));
    }

    @Test
    void tiraOPrefixoSoQuandoExiste() {
        BedrockSupport on = new BedrockSupport(true, ".");
        assertEquals("Fulano", on.stripPrefix(".Fulano"));
        assertEquals("Fulano", on.stripPrefix("Fulano"));
        assertEquals(null, on.stripPrefix(null));
    }
}
