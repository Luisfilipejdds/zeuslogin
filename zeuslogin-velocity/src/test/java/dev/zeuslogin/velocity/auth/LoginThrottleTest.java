package dev.zeuslogin.velocity.auth;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LoginThrottleTest {

    private static final long FIVE_MIN = 300_000L;

    @Test
    void contaRegressivaDeTentativas() {
        LoginThrottle t = new LoginThrottle(3, 3, FIVE_MIN);

        assertEquals(2, t.registerFailure("Alvo", "1.1.1.1"));
        assertEquals(1, t.registerFailure("Alvo", "1.1.1.1"));
        assertEquals(0, t.registerFailure("Alvo", "1.1.1.1"));
        assertTrue(t.remainingByName("alvo") > 0);
    }

    /**
     * O cenario do bug corrigido: errar a senha do nick de outra pessoa tranca a CONTA,
     * mas nao pode impedir o dono de conectar.
     */
    @Test
    void travarONickDeOutroNaoTiraODonoDoServidor() {
        LoginThrottle t = new LoginThrottle(3, 3, FIVE_MIN);
        for (int i = 0; i < 3; i++) {
            t.registerFailure("Vitima", "6.6.6.6");
        }

        assertTrue(t.remainingByName("Vitima") > 0, "o /login da conta fica barrado");
        assertEquals(0, t.remainingByIp("6.6.6.6"), "3 erros nao bastam para trancar o IP do atacante");
        assertEquals(0, t.remainingByIp("2.2.2.2"), "o dono, de outro IP, conecta normalmente");
    }

    @Test
    void ipQueRotacionaNickEBarradoNoLimiteMultiplicado() {
        LoginThrottle t = new LoginThrottle(3, 3, FIVE_MIN);
        for (int i = 0; i < 8; i++) {
            t.registerFailure("nick" + i, "9.9.9.9");
        }
        assertEquals(0, t.remainingByIp("9.9.9.9"));

        t.registerFailure("nick8", "9.9.9.9");
        assertTrue(t.remainingByIp("9.9.9.9") > 0);
        assertEquals(9, t.getMaxAttemptsPerIp());
    }

    @Test
    void multiplicadorConfiguravel() {
        assertEquals(15, new LoginThrottle(3, 5, FIVE_MIN).getMaxAttemptsPerIp());
    }

    @Test
    void valoresInvalidosSaoCorrigidos() {
        LoginThrottle t = new LoginThrottle(0, 0, FIVE_MIN);
        assertEquals(1, t.getMaxAttempts());
        assertEquals(1, t.getMaxAttemptsPerIp());
    }

    @Test
    void nickECaseInsensitive() {
        LoginThrottle t = new LoginThrottle(2, 3, FIVE_MIN);
        t.registerFailure("Fulano", "1.1.1.1");
        t.registerFailure("FULANO", "1.1.1.2");

        assertTrue(t.remainingByName("fulano") > 0);
    }

    @Test
    void remainingMillisConsideraOsDoisNiveis() {
        LoginThrottle t = new LoginThrottle(1, 1, FIVE_MIN);
        t.registerFailure("A", "1.1.1.1");

        assertTrue(t.remainingMillis("A", "outro-ip") > 0, "pela conta");
        assertTrue(t.remainingMillis("outro-nick", "1.1.1.1") > 0, "pelo IP");
        assertFalse(t.isBlocked("outro-nick", "outro-ip"));
    }

    @Test
    void acertarLimpaOsDoisNiveis() {
        LoginThrottle t = new LoginThrottle(3, 3, FIVE_MIN);
        t.registerFailure("A", "1.1.1.1");
        t.registerFailure("A", "1.1.1.1");
        t.clear("A", "1.1.1.1");

        assertEquals(2, t.registerFailure("A", "1.1.1.1"), "contador recomecou do zero");
    }

    @Test
    void bloqueioExpira() throws InterruptedException {
        LoginThrottle t = new LoginThrottle(1, 1, 50L);
        t.registerFailure("A", "1.1.1.1");
        assertTrue(t.isBlocked("A", "1.1.1.1"));

        Thread.sleep(80L);
        assertFalse(t.isBlocked("A", "1.1.1.1"));
    }

    @Test
    void errosAntigosNaoSomamComNovos() throws InterruptedException {
        LoginThrottle t = new LoginThrottle(3, 3, 50L);
        t.registerFailure("A", "1.1.1.1");
        t.registerFailure("A", "1.1.1.1");

        Thread.sleep(80L);
        assertEquals(2, t.registerFailure("A", "1.1.1.1"), "a janela expirou: conta como 1o erro");
    }

    @Test
    void ipNuloNaoQuebra() {
        LoginThrottle t = new LoginThrottle(3, 3, FIVE_MIN);
        t.registerFailure("A", null);
        assertEquals(0, t.remainingByIp(null));
        t.clear("A", null);
    }
}
