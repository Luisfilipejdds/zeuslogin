package dev.zeuslogin.paper;

import org.bukkit.entity.Player;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Quem esta trancado neste servidor.
 *
 * <p>Regra de ouro: o padrao e TRANCADO. O jogador so e liberado quando chega a mensagem
 * do proxy dizendo que ele autenticou. Se o proxy cair, se a mensagem se perder ou se
 * alguem conectar direto na porta do Paper, o jogador fica preso - que e o comportamento
 * seguro.
 *
 * <p>Um unico mapa guarda todo o estado por jogador (nada de um Set pra cada
 * restricao), e ele e limpo no quit - e o que evita segurar referencia de Player.
 */
public final class LockRegistry {

    /** Estado de um jogador trancado. */
    public static final class LockState {
        private final boolean previousInvulnerable;
        private long lastWarnAt;

        LockState(boolean previousInvulnerable) {
            this.previousInvulnerable = previousInvulnerable;
        }

        boolean wasInvulnerable() {
            return previousInvulnerable;
        }

        /** Anti-spam: so deixa avisar de novo depois do intervalo. */
        boolean shouldWarn(long intervalMillis) {
            long now = System.currentTimeMillis();
            if (now - lastWarnAt < intervalMillis) {
                return false;
            }
            lastWarnAt = now;
            return true;
        }
    }

    private final Map<UUID, LockState> locked = new ConcurrentHashMap<>();

    /**
     * Jogadores cuja liberacao chegou antes do PlayerJoinEvent.
     * Situacao rara (depende da ordem entre a troca de servidor no proxy e o join do
     * backend), mas se acontecer sem esse conjunto o jogador entraria trancado pra sempre.
     */
    private final Set<UUID> preAuthorized = ConcurrentHashMap.newKeySet();

    public boolean isLocked(UUID uuid) {
        return locked.containsKey(uuid);
    }

    public boolean isLocked(Player player) {
        return locked.containsKey(player.getUniqueId());
    }

    /** true quando ninguem esta trancado - atalho pra sair cedo dos listeners quentes. */
    public boolean isEmpty() {
        return locked.isEmpty();
    }

    public LockState state(UUID uuid) {
        return locked.get(uuid);
    }

    public boolean consumePreAuthorization(UUID uuid) {
        return preAuthorized.remove(uuid);
    }

    public void lock(UUID uuid, boolean previousInvulnerable) {
        preAuthorized.remove(uuid);
        locked.put(uuid, new LockState(previousInvulnerable));
    }

    /** Retorna o estado anterior se o jogador estava trancado; null se ja estava livre. */
    public LockState unlock(UUID uuid) {
        return locked.remove(uuid);
    }

    public void markPreAuthorized(UUID uuid) {
        preAuthorized.add(uuid);
    }

    public void forget(UUID uuid) {
        locked.remove(uuid);
        preAuthorized.remove(uuid);
    }

    public void clear() {
        locked.clear();
        preAuthorized.clear();
    }
}
