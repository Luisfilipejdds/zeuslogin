package dev.zeuslogin.velocity.auth;

import org.junit.jupiter.api.Test;

import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AuthSessionTest {

    private AuthSession newSession() {
        return new AuthSession(UUID.randomUUID(), "Fulano", "1.1.1.1", false, null);
    }

    @Test
    void comecaTrancadaESemConta() {
        AuthSession session = newSession();
        assertFalse(session.isAuthenticated());
        assertFalse(session.isRegistered());
        assertEquals("fulano", session.getLowercaseName());
    }

    @Test
    void umaVerificacaoPorVez() {
        AuthSession session = newSession();

        assertTrue(session.beginVerification());
        assertFalse(session.beginVerification(), "segundo /login enquanto o primeiro roda");
        session.endVerification();
        assertTrue(session.beginVerification(), "depois de terminar, libera de novo");
    }

    /** Dez /login disparados no mesmo instante: so um pode ganhar a vez. */
    @Test
    void soUmGanhaSobConcorrencia() throws InterruptedException {
        AuthSession session = newSession();
        AtomicInteger winners = new AtomicInteger();
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(10);
        try {
            for (int i = 0; i < 10; i++) {
                pool.execute(() -> {
                    try {
                        start.await();
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                    if (session.beginVerification()) {
                        winners.incrementAndGet();
                    }
                });
            }
            start.countDown();
            pool.shutdown();
            assertTrue(pool.awaitTermination(5, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }
        assertEquals(1, winners.get());
    }
}
