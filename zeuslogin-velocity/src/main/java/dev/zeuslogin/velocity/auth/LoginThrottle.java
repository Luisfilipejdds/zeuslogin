package dev.zeuslogin.velocity.auth;

import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Bloqueio temporario por senha errada, em dois niveis INDEPENDENTES.
 *
 * <p><b>Por NICK</b> (3 erros por padrao): protege a conta. Impede o /login, mas NAO
 * impede conectar. Essa distincao e de seguranca, nao de conforto: para errar a senha de
 * um nick e preciso conectar com ele, entao qualquer um consegue travar o nick de outra
 * pessoa de proposito. Se esse bloqueio negasse a conexao, bastaria uma conexao a cada
 * janela de lockout - barata, bem abaixo do limite de conexoes por IP - para manter o
 * dono real fora do servidor para sempre. Negando so o comando, o ataque perde a graca:
 * o dono entra, ve quanto tempo falta e espera.
 *
 * <p><b>Por IP</b> (3x o limite do nick, configuravel): protege o servidor de quem fica
 * rotacionando nick para escapar do primeiro nivel. Esse sim nega a conexao no pre-login,
 * porque ai o excesso de erros veio todo da mesma origem.
 *
 * <p>Tudo em memoria: se o proxy reiniciar, o bloqueio cai junto - e aceitavel, porque
 * persistir isso custaria I/O em caminho quente sem ganho real de seguranca.
 *
 * <p>O contador de tentativas tambem expira sozinho depois de uma janela de lockout sem
 * novo erro: quem errou uma vez de manha nao chega bloqueado a noite.
 */
public final class LoginThrottle {

    private record Entry(int failures, long blockedUntil, long updatedAt) {
    }

    private final Map<String, Entry> byName = new ConcurrentHashMap<>();
    private final Map<String, Entry> byIp = new ConcurrentHashMap<>();

    private final int maxAttempts;
    private final int maxAttemptsPerIp;
    private final long lockoutMillis;

    public LoginThrottle(int maxAttempts, int ipMultiplier, long lockoutMillis) {
        this.maxAttempts = Math.max(1, maxAttempts);
        this.maxAttemptsPerIp = this.maxAttempts * Math.max(1, ipMultiplier);
        this.lockoutMillis = lockoutMillis;
    }

    public int getMaxAttempts() {
        return maxAttempts;
    }

    public int getMaxAttemptsPerIp() {
        return maxAttemptsPerIp;
    }

    /**
     * Bloqueio da CONTA. Use para recusar /login e /mudarsenha - nunca para recusar
     * conexao (ver o javadoc da classe).
     */
    public long remainingByName(String name) {
        return remainingFor(byName, key(name), System.currentTimeMillis());
    }

    /** Bloqueio da ORIGEM. Este e o unico que justifica negar a conexao. */
    public long remainingByIp(String ip) {
        return remainingFor(byIp, ip, System.currentTimeMillis());
    }

    /** Milissegundos restantes considerando os dois niveis; 0 quando liberado. */
    public long remainingMillis(String name, String ip) {
        long now = System.currentTimeMillis();
        return Math.max(remainingFor(byName, key(name), now), remainingFor(byIp, ip, now));
    }

    public boolean isBlocked(String name, String ip) {
        return remainingMillis(name, ip) > 0L;
    }

    /** Registra um erro de senha. Retorna quantas tentativas ainda restam (0 = bloqueado agora). */
    public int registerFailure(String name, String ip) {
        long now = System.currentTimeMillis();
        Entry updated = bump(byName, key(name), now, maxAttempts);
        bump(byIp, ip, now, maxAttemptsPerIp);
        if (updated == null || updated.blockedUntil() > now) {
            return 0;
        }
        return Math.max(0, maxAttempts - updated.failures());
    }

    public void clear(String name, String ip) {
        String nameKey = key(name);
        if (nameKey != null) {
            byName.remove(nameKey);
        }
        if (ip != null) {
            byIp.remove(ip);
        }
    }

    /** Chamado por task periodica - sem isso os mapas so crescem. */
    public void purgeExpired() {
        long now = System.currentTimeMillis();
        byName.values().removeIf(entry -> isStale(entry, now));
        byIp.values().removeIf(entry -> isStale(entry, now));
    }

    private boolean isStale(Entry entry, long now) {
        return entry.blockedUntil() <= now && entry.updatedAt() + lockoutMillis <= now;
    }

    private Entry bump(Map<String, Entry> map, String key, long now, int limit) {
        if (key == null) {
            return null;
        }
        return map.compute(key, (ignored, current) -> {
            boolean expired = current == null
                    || (current.blockedUntil() <= now && current.updatedAt() + lockoutMillis <= now);
            int failures = expired ? 1 : current.failures() + 1;
            if (failures >= limit) {
                return new Entry(0, now + lockoutMillis, now);
            }
            return new Entry(failures, 0L, now);
        });
    }

    private static long remainingFor(Map<String, Entry> map, String key, long now) {
        if (key == null) {
            return 0L;
        }
        Entry entry = map.get(key);
        if (entry == null || entry.blockedUntil() <= now) {
            return 0L;
        }
        return entry.blockedUntil() - now;
    }

    private static String key(String name) {
        return name == null ? null : name.toLowerCase(Locale.ROOT);
    }
}
