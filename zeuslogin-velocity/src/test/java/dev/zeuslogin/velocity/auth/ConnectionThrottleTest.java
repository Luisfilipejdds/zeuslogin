package dev.zeuslogin.velocity.auth;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConnectionThrottleTest {

    @Test
    void passaAteOLimiteERecusaDepois() {
        ConnectionThrottle t = new ConnectionThrottle(6);
        for (int i = 0; i < 6; i++) {
            assertFalse(t.hitAndCheckExceeded("1.1.1.1"), "conexao " + (i + 1));
        }
        assertTrue(t.hitAndCheckExceeded("1.1.1.1"), "a 7a passa do limite");
    }

    @Test
    void ipsSaoIndependentes() {
        ConnectionThrottle t = new ConnectionThrottle(1);
        t.hitAndCheckExceeded("1.1.1.1");

        assertTrue(t.hitAndCheckExceeded("1.1.1.1"));
        assertFalse(t.hitAndCheckExceeded("2.2.2.2"));
    }

    @Test
    void zeroDesliga() {
        ConnectionThrottle t = new ConnectionThrottle(0);
        for (int i = 0; i < 100; i++) {
            assertFalse(t.hitAndCheckExceeded("1.1.1.1"));
        }
    }

    @Test
    void ipNuloNuncaERecusado() {
        assertFalse(new ConnectionThrottle(1).hitAndCheckExceeded(null));
    }
}
