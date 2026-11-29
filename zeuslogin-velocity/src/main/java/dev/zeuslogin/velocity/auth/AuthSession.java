package dev.zeuslogin.velocity.auth;

import dev.zeuslogin.common.account.Account;
import com.velocitypowered.api.scheduler.ScheduledTask;

import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Estado de um jogador conectado. Um unico objeto por jogador (nada de mapas soltos por
 * feature) e removido inteiro no disconnect - e o que impede vazamento de referencia.
 */
public final class AuthSession {

    private final UUID uuid;
    private final String name;
    private final String lowercaseName;
    private final String ip;
    private final boolean premium;

    private volatile Account account;
    private volatile boolean authenticated;
    private volatile ScheduledTask timeoutTask;
    private volatile ScheduledTask reminderTask;

    /**
     * Uma verificacao de senha por jogador de cada vez.
     *
     * <p>Sem isso, mandar /login dez vezes seguidas enfileira dez BCrypts (centenas de ms
     * cada) para o mesmo jogador: ele queima o pool de hash do proxy inteiro, gasta mais
     * tentativas do que o limite configurado antes do contador fechar, e dois acertos
     * simultaneos chamariam completeLogin duas vezes.
     */
    private final AtomicBoolean verifying = new AtomicBoolean();

    public AuthSession(UUID uuid, String name, String ip, boolean premium, Account account) {
        this.uuid = uuid;
        this.name = name;
        this.lowercaseName = name.toLowerCase(Locale.ROOT);
        this.ip = ip;
        this.premium = premium;
        this.account = account;
    }

    public UUID getUuid() {
        return uuid;
    }

    public String getName() {
        return name;
    }

    public String getLowercaseName() {
        return lowercaseName;
    }

    public String getIp() {
        return ip;
    }

    /** true quando o jogador provou ser dono da conta original no handshake com a Mojang. */
    public boolean isPremium() {
        return premium;
    }

    public Account getAccount() {
        return account;
    }

    public void setAccount(Account account) {
        this.account = account;
    }

    public boolean isRegistered() {
        return account != null;
    }

    public boolean isAuthenticated() {
        return authenticated;
    }

    public void setAuthenticated(boolean authenticated) {
        this.authenticated = authenticated;
    }

    /**
     * Tenta tomar a vez de verificar senha.
     *
     * @return true quando conseguiu - o chamador e OBRIGADO a chamar
     *         {@link #endVerification()} em bloco finally.
     */
    public boolean beginVerification() {
        return verifying.compareAndSet(false, true);
    }

    public void endVerification() {
        verifying.set(false);
    }

    public ScheduledTask getTimeoutTask() {
        return timeoutTask;
    }

    public void setTimeoutTask(ScheduledTask timeoutTask) {
        this.timeoutTask = timeoutTask;
    }

    public ScheduledTask getReminderTask() {
        return reminderTask;
    }

    public void setReminderTask(ScheduledTask reminderTask) {
        this.reminderTask = reminderTask;
    }

    public void cancelTasks() {
        ScheduledTask timeout = this.timeoutTask;
        if (timeout != null) {
            timeout.cancel();
            this.timeoutTask = null;
        }
        ScheduledTask reminder = this.reminderTask;
        if (reminder != null) {
            reminder.cancel();
            this.reminderTask = null;
        }
    }
}
