package dev.zeuslogin.common.security;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SharedSecretTest {

    @Test
    void vazioOuNuloEFaltando() {
        assertEquals(SharedSecret.Status.MISSING, SharedSecret.check(null));
        assertEquals(SharedSecret.Status.MISSING, SharedSecret.check(""));
        assertEquals(SharedSecret.Status.MISSING, SharedSecret.check("   "));
    }

    /** Os valores que vem nos config.yml de exemplo NUNCA podem ser aceitos. */
    @ParameterizedTest
    @ValueSource(strings = {
            "TROQUE-ESSE-VALOR-POR-ALGO-ALEATORIO",
            "troque-esse-valor-por-algo-aleatorio",
            "  TROQUE isso  ",
            "changeme",
            "SECRET",
            "meu-ALGO-ALEATORIO-aqui-123456"
    })
    void valoresDeExemploSaoRecusados(String placeholder) {
        assertEquals(SharedSecret.Status.PLACEHOLDER, SharedSecret.check(placeholder));
    }

    @Test
    void curtoDemaisERecusado() {
        assertEquals(SharedSecret.Status.TOO_SHORT, SharedSecret.check("abc123"));
        assertEquals(SharedSecret.Status.TOO_SHORT, SharedSecret.check("a".repeat(SharedSecret.MIN_LENGTH - 1)));
    }

    @Test
    void espacoEmVoltaNaoContaParaOTamanho() {
        String quase = " " + "a".repeat(SharedSecret.MIN_LENGTH - 1) + " ";
        assertEquals(SharedSecret.Status.TOO_SHORT, SharedSecret.check(quase));
    }

    @Test
    void segredoBomEAceito() {
        SharedSecret.Status status = SharedSecret.check("k3Jx9-q2LmZ8vB0wR7tY");
        assertEquals(SharedSecret.Status.OK, status);
        assertTrue(status.usable());
    }

    @Test
    void soOkEUsavel() {
        for (SharedSecret.Status status : SharedSecret.Status.values()) {
            assertEquals(status == SharedSecret.Status.OK, status.usable(), status.name());
        }
    }

    @Test
    void todoStatusTemExplicacao() {
        for (SharedSecret.Status status : SharedSecret.Status.values()) {
            assertFalse(SharedSecret.explain(status).isBlank(), status.name());
        }
    }
}
