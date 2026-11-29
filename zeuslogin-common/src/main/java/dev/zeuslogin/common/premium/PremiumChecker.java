package dev.zeuslogin.common.premium;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Consulta a Mojang para saber se um nick pertence a uma conta original.
 *
 * <p>So e chamada no PRIMEIRO acesso de um nick desconhecido. Depois disso o banco vira a
 * autoridade e a Mojang nunca mais e consultada para aquele nick - isso mantem o custo
 * praticamente zero em regime e nos deixa longe do rate limit.
 *
 * <p>Toda chamada bloqueia rede: usar exclusivamente de thread assincrona.
 *
 * <h2>Por que existe um orcamento de chamadas</h2>
 * <p>Nick desconhecido = uma chamada HTTP. Um flood de conexoes com nicks ALEATORIOS
 * (todos desconhecidos) transforma isso em uma chamada por conexao e estoura o rate limit
 * da Mojang de fora para dentro. Quando ela responde 429, todo nick desconhecido passa a
 * ser UNKNOWN - e com {@code on-mojang-unavailable: DENY} isso significa que NENHUM
 * jogador novo entra. Ou seja: sem freio, o atacante usa o limite da Mojang como arma
 * contra o servidor.
 *
 * <p>Duas defesas contra isso, as duas aqui dentro:
 * <ul>
 *   <li><b>orcamento proprio</b> de chamadas por minuto: ao estourar, respondemos UNKNOWN
 *       sem nem tocar na rede. Preferimos gastar o nosso limite a gastar o da Mojang -
 *       o nosso volta sozinho no minuto seguinte, o 429 dela custa minutos de castigo;</li>
 *   <li><b>deduplicacao de consulta em voo</b>: N conexoes simultaneas com o MESMO nick
 *       fazem uma unica chamada e todas aproveitam a resposta.</li>
 * </ul>
 */
public final class PremiumChecker {

    private static final String ENDPOINT = "https://api.mojang.com/users/profiles/minecraft/";
    private static final int MAX_CACHE_ENTRIES = 10_000;

    /** Quanto tempo uma consulta espera pelo resultado de outra igual que ja esta em voo. */
    private static final long IN_FLIGHT_WAIT_SECONDS = 8L;

    private record CacheEntry(PremiumLookup lookup, long expiresAt) {
    }

    /**
     * Quem efetivamente pergunta a Mojang. Em producao e sempre {@link #request}; existe
     * como ponto de troca so para os testes exercitarem cache, orcamento e deduplicacao
     * sem depender de rede.
     */
    @FunctionalInterface
    interface Fetcher {
        PremiumLookup fetch(String name, long now);
    }

    private final HttpClient http;
    private final Fetcher fetcher;
    private final Map<String, CacheEntry> cache = new ConcurrentHashMap<>();

    /** Uma consulta por nick de cada vez; as demais pegam carona na resposta. */
    private final Map<String, CompletableFuture<PremiumLookup>> inFlight = new ConcurrentHashMap<>();

    private final long positiveTtlMillis;
    private final long negativeTtlMillis;
    private final int maxRequestsPerMinute;

    /** Quando a Mojang responde 429, para de bater ate esse instante. */
    private final AtomicLong rateLimitedUntil = new AtomicLong(0L);

    /** Janela do orcamento proprio: quantas chamadas ja saimos e quando o contador zera. */
    private int budgetUsed;
    private long budgetResetAt;

    /** Quantas vezes o orcamento barrou uma consulta desde o ultimo relato. */
    private final AtomicLong budgetRejections = new AtomicLong();

    public PremiumChecker(long positiveTtlMillis, long negativeTtlMillis, int maxRequestsPerMinute) {
        this(positiveTtlMillis, negativeTtlMillis, maxRequestsPerMinute, null);
    }

    /** So para testes: {@code fetcher} nulo = HTTP de verdade. */
    PremiumChecker(long positiveTtlMillis, long negativeTtlMillis, int maxRequestsPerMinute, Fetcher fetcher) {
        this.positiveTtlMillis = positiveTtlMillis;
        this.negativeTtlMillis = negativeTtlMillis;
        this.maxRequestsPerMinute = maxRequestsPerMinute;
        this.http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
        this.fetcher = fetcher != null ? fetcher : this::request;
    }

    public PremiumLookup lookup(String name) {
        String key = name.toLowerCase(Locale.ROOT);
        long now = System.currentTimeMillis();

        CacheEntry cached = cache.get(key);
        if (cached != null && cached.expiresAt() > now) {
            return cached.lookup();
        }
        if (rateLimitedUntil.get() > now) {
            return PremiumLookup.UNKNOWN;
        }

        CompletableFuture<PremiumLookup> mine = new CompletableFuture<>();
        CompletableFuture<PremiumLookup> running = inFlight.putIfAbsent(key, mine);
        if (running != null) {
            // Alguem ja esta perguntando esse nick agora: espera a MESMA resposta em vez
            // de gastar outra chamada. Timeout curto para nao prender a thread de evento
            // mais do que a propria consulta prenderia.
            try {
                return running.get(IN_FLIGHT_WAIT_SECONDS, TimeUnit.SECONDS);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                return PremiumLookup.UNKNOWN;
            } catch (Exception ex) {
                return PremiumLookup.UNKNOWN;
            }
        }

        PremiumLookup result = PremiumLookup.UNKNOWN;
        try {
            if (!tryAcquireBudget(now)) {
                budgetRejections.incrementAndGet();
                return PremiumLookup.UNKNOWN;
            }
            result = fetcher.fetch(name, now);
            if (result.status() != PremiumStatus.UNKNOWN) {
                if (cache.size() >= MAX_CACHE_ENTRIES) {
                    pruneExpired(now);
                }
                long ttl = result.isPremium() ? positiveTtlMillis : negativeTtlMillis;
                cache.put(key, new CacheEntry(result, now + ttl));
            }
            return result;
        } finally {
            // Completar ANTES de remover: quem esta esperando precisa achar o future
            // ainda no mapa ou ja completado - nunca um future orfao sem resposta.
            mine.complete(result);
            inFlight.remove(key, mine);
        }
    }

    /**
     * Consome uma chamada do orcamento do minuto corrente.
     *
     * @return false quando o orcamento acabou - o chamador responde UNKNOWN sem rede.
     */
    synchronized boolean tryAcquireBudget(long now) {
        if (maxRequestsPerMinute <= 0) {
            return true; // 0 = sem freio, decisao explicita de quem configurou
        }
        if (now >= budgetResetAt) {
            budgetResetAt = now + 60_000L;
            budgetUsed = 0;
        }
        if (budgetUsed >= maxRequestsPerMinute) {
            return false;
        }
        budgetUsed++;
        return true;
    }

    /**
     * Quantas consultas o orcamento barrou desde a ultima chamada deste metodo, zerando o
     * contador. Serve para o plugin relatar no console sem transformar flood em spam de log.
     */
    public long drainBudgetRejections() {
        return budgetRejections.getAndSet(0L);
    }

    /** true quando a Mojang nos colocou de castigo (429) e ainda estamos dentro dele. */
    public boolean isRateLimited() {
        return rateLimitedUntil.get() > System.currentTimeMillis();
    }

    private PremiumLookup request(String name, long now) {
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(ENDPOINT + name))
                    .timeout(Duration.ofSeconds(5))
                    .header("Accept", "application/json")
                    .header("User-Agent", "ZeusLogin")
                    .GET()
                    .build();

            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            int code = response.statusCode();

            if (code == 200) {
                JsonObject json = JsonParser.parseString(response.body()).getAsJsonObject();
                if (!json.has("id")) {
                    return PremiumLookup.UNKNOWN;
                }
                return PremiumLookup.premium(parseUndashed(json.get("id").getAsString()));
            }
            if (code == 204 || code == 404) {
                return PremiumLookup.NOT_PREMIUM;
            }
            if (code == 429) {
                rateLimitedUntil.set(now + Duration.ofMinutes(2).toMillis());
            }
            return PremiumLookup.UNKNOWN;

        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return PremiumLookup.UNKNOWN;
        } catch (Exception ex) {
            return PremiumLookup.UNKNOWN;
        }
    }

    private void pruneExpired(long now) {
        cache.entrySet().removeIf(entry -> entry.getValue().expiresAt() <= now);
        if (cache.size() >= MAX_CACHE_ENTRIES) {
            cache.clear();
        }
    }

    public void invalidate(String name) {
        cache.remove(name.toLowerCase(Locale.ROOT));
    }

    public void clearCache() {
        cache.clear();
    }

    private static UUID parseUndashed(String raw) {
        return UUID.fromString(raw.replaceFirst(
                "(\\p{XDigit}{8})(\\p{XDigit}{4})(\\p{XDigit}{4})(\\p{XDigit}{4})(\\p{XDigit}{12})",
                "$1-$2-$3-$4-$5"));
    }
}
