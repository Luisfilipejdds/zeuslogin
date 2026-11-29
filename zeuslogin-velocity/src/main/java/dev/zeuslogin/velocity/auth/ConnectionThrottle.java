package dev.zeuslogin.velocity.auth;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Anti-bot de conexao: limita quantas vezes o mesmo IP tenta entrar por minuto.
 * Janela deslizante simples de 60s, avaliada no PreLoginEvent (antes de qualquer
 * consulta a banco ou a Mojang - e justamente esse trabalho que o flood quer provocar).
 */
public final class ConnectionThrottle {

    private record Window(int hits, long resetAt) {
    }

    private static final long WINDOW_MILLIS = 60_000L;

    private final Map<String, Window> windows = new ConcurrentHashMap<>();
    private final int maxPerMinute;

    public ConnectionThrottle(int maxPerMinute) {
        this.maxPerMinute = maxPerMinute;
    }

    /** true quando a conexao deve ser recusada por excesso de tentativas. */
    public boolean hitAndCheckExceeded(String ip) {
        if (maxPerMinute <= 0 || ip == null) {
            return false;
        }
        long now = System.currentTimeMillis();
        Window window = windows.compute(ip, (ignored, current) -> {
            if (current == null || current.resetAt() <= now) {
                return new Window(1, now + WINDOW_MILLIS);
            }
            return new Window(current.hits() + 1, current.resetAt());
        });
        return window.hits() > maxPerMinute;
    }

    public void purgeExpired() {
        long now = System.currentTimeMillis();
        windows.entrySet().removeIf(entry -> entry.getValue().resetAt() <= now);
    }
}
