package dev.zeuslogin.common.premium;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Sem rede: a chamada a Mojang e trocada por um Fetcher falso que conta as chamadas. */
class PremiumCheckerTest {

    private static final long HOUR = 3_600_000L;

    @Test
    void cacheEvitaSegundaConsulta() {
        AtomicInteger calls = new AtomicInteger();
        UUID id = UUID.randomUUID();
        PremiumChecker checker = new PremiumChecker(HOUR, HOUR, 0, (name, now) -> {
            calls.incrementAndGet();
            return PremiumLookup.premium(id);
        });

        assertTrue(checker.lookup("Notch").isPremium());
        assertTrue(checker.lookup("notch").isPremium()); // chave e minuscula
        assertEquals(1, calls.get());
    }

    @Test
    void respostaNegativaTambemECacheada() {
        AtomicInteger calls = new AtomicInteger();
        PremiumChecker checker = new PremiumChecker(HOUR, HOUR, 0, (name, now) -> {
            calls.incrementAndGet();
            return PremiumLookup.NOT_PREMIUM;
        });

        checker.lookup("pirata");
        checker.lookup("pirata");
        assertEquals(1, calls.get());
    }

    /** UNKNOWN e "nao sei", nunca pode ficar guardado como resposta. */
    @Test
    void desconhecidoNaoECacheado() {
        AtomicInteger calls = new AtomicInteger();
        PremiumChecker checker = new PremiumChecker(HOUR, HOUR, 0, (name, now) -> {
            calls.incrementAndGet();
            return PremiumLookup.UNKNOWN;
        });

        checker.lookup("x");
        checker.lookup("x");
        assertEquals(2, calls.get());
    }

    @Test
    void invalidarForcaNovaConsulta() {
        AtomicInteger calls = new AtomicInteger();
        PremiumChecker checker = new PremiumChecker(HOUR, HOUR, 0, (name, now) -> {
            calls.incrementAndGet();
            return PremiumLookup.NOT_PREMIUM;
        });

        checker.lookup("Fulano");
        checker.invalidate("FULANO");
        checker.lookup("Fulano");
        assertEquals(2, calls.get());
    }

    @Test
    void orcamentoEsgotadoNaoTocaNaRede() {
        AtomicInteger calls = new AtomicInteger();
        PremiumChecker checker = new PremiumChecker(HOUR, HOUR, 3, (name, now) -> {
            calls.incrementAndGet();
            return PremiumLookup.NOT_PREMIUM;
        });

        // flood de nicks aleatorios: todos desconhecidos, cada um custaria uma chamada
        for (int i = 0; i < 50; i++) {
            checker.lookup("bot" + i);
        }

        assertEquals(3, calls.get(), "so o orcamento do minuto pode chegar na Mojang");
        assertEquals(47, checker.drainBudgetRejections());
        assertEquals(0, checker.drainBudgetRejections(), "o contador zera ao ser lido");
    }

    @Test
    void orcamentoEsgotadoRespondeDesconhecido() {
        PremiumChecker checker = new PremiumChecker(HOUR, HOUR, 1, (name, now) -> PremiumLookup.NOT_PREMIUM);

        checker.lookup("primeiro");
        assertEquals(PremiumStatus.UNKNOWN, checker.lookup("segundo").status());
    }

    @Test
    void cacheContinuaRespondendoComOrcamentoEsgotado() {
        UUID id = UUID.randomUUID();
        PremiumChecker checker = new PremiumChecker(HOUR, HOUR, 1, (name, now) -> PremiumLookup.premium(id));

        checker.lookup("Notch");          // gasta o unico do minuto
        checker.lookup("outro");          // barrado
        assertTrue(checker.lookup("Notch").isPremium(), "quem ja esta no cache nao depende do orcamento");
    }

    @Test
    void orcamentoVoltaNoMinutoSeguinte() {
        PremiumChecker checker = new PremiumChecker(HOUR, HOUR, 2, null);
        long now = System.currentTimeMillis();

        assertTrue(checker.tryAcquireBudget(now));
        assertTrue(checker.tryAcquireBudget(now));
        assertFalse(checker.tryAcquireBudget(now));
        assertTrue(checker.tryAcquireBudget(now + 60_001L));
    }

    @Test
    void orcamentoZeroESemFreio() {
        PremiumChecker checker = new PremiumChecker(HOUR, HOUR, 0, null);
        long now = System.currentTimeMillis();
        for (int i = 0; i < 1_000; i++) {
            assertTrue(checker.tryAcquireBudget(now));
        }
    }

    /**
     * Varias conexoes com o MESMO nick ao mesmo tempo: uma chamada so, e todas recebem a
     * mesma resposta.
     */
    @Test
    void consultasSimultaneasDoMesmoNickViramUmaSo() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        CountDownLatch inside = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        UUID id = UUID.randomUUID();

        PremiumChecker checker = new PremiumChecker(HOUR, HOUR, 0, (name, now) -> {
            calls.incrementAndGet();
            inside.countDown();
            try {
                release.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
            return PremiumLookup.premium(id);
        });

        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Future<PremiumLookup>> results = new ArrayList<>();
            results.add(pool.submit(() -> checker.lookup("Notch")));
            assertTrue(inside.await(5, TimeUnit.SECONDS), "a primeira consulta deveria estar em voo");
            for (int i = 0; i < 7; i++) {
                results.add(pool.submit(() -> checker.lookup("NOTCH")));
            }
            Thread.sleep(200); // da tempo das 7 chegarem e encontrarem a consulta em voo
            release.countDown();

            for (Future<PremiumLookup> result : results) {
                PremiumLookup lookup = result.get(5, TimeUnit.SECONDS);
                assertTrue(lookup.isPremium());
                assertEquals(id, lookup.uuid());
            }
            assertEquals(1, calls.get());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void falhaNoFetcherNaoDeixaConsultaPresa() {
        AtomicInteger calls = new AtomicInteger();
        PremiumChecker checker = new PremiumChecker(HOUR, HOUR, 0, (name, now) -> {
            if (calls.incrementAndGet() == 1) {
                throw new IllegalStateException("simulando erro inesperado");
            }
            return PremiumLookup.NOT_PREMIUM;
        });

        try {
            checker.lookup("Fulano");
        } catch (IllegalStateException expected) {
            // a excecao sobe, mas a consulta em voo tem que ser liberada
        }
        // se o future tivesse ficado orfao, esta chamada esperaria 8s e voltaria UNKNOWN
        long start = System.nanoTime();
        assertEquals(PremiumStatus.NOT_PREMIUM, checker.lookup("Fulano").status());
        assertTrue(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start) < 2_000L);
    }
}
