package dev.zeuslogin.paper;

import dev.zeuslogin.common.protocol.AuthProtocol;
import dev.zeuslogin.common.security.SharedSecret;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.GameMode;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * ZeusLogin - modulo Paper (backend).
 *
 * <p>Este modulo nao decide nada e nao tem banco de dados: ele so obedece o proxy.
 * Enquanto o proxy nao mandar "esse jogador autenticou", o jogador nao anda, nao
 * interage, nao fala e nao usa comando.
 *
 * <p>Sem task periodica de proposito - todo o custo em TPS e um lookup em mapa dentro
 * dos listeners, e eles saem na primeira linha quando ninguem esta trancado.
 */
public final class ZeusLoginPaper extends JavaPlugin {

    private final LockRegistry registry = new LockRegistry();
    private final MiniMessage miniMessage = MiniMessage.miniMessage();

    private String backendSecret;
    private Component blockedMessage;
    private long warnIntervalMillis;
    private boolean invulnerableWhileLocked;
    private boolean blockMovement;
    private boolean blockInteraction;
    private boolean blockChat;
    private boolean blockCommands;
    private boolean blockDamage;
    private boolean blockInventory;
    private boolean debug;
    private boolean usableSecret;
    private long lastRejectionLogAt;

    private final CommandLogFilter commandLogFilter = new CommandLogFilter();

    @Override
    public void onEnable() {
        // Primeira coisa do boot: a partir daqui nenhum comando com senha vai para o log,
        // mesmo que o proxy o repasse (ver CommandLogFilter).
        try {
            commandLogFilter.attach();
        } catch (RuntimeException | LinkageError ex) {
            getLogger().severe("Nao consegui instalar o filtro que esconde senhas do log ("
                    + ex + "). Se o proxy repassar /login para este servidor, a senha"
                    + " aparece no console. Configure forward-commands-if-rate-limited = false"
                    + " no velocity.toml.");
        }

        saveDefaultConfig();
        loadSettings();

        SharedSecret.Status secretStatus = SharedSecret.check(backendSecret);
        this.usableSecret = secretStatus.usable();
        if (!usableSecret) {
            // Falha fechada: o plugin CONTINUA ativo e trancando todo mundo, mas nao aceita
            // nenhuma ordem de destravar. Desativar o plugin aqui seria pior - deixaria o
            // backend liberado para qualquer um que chegasse nele.
            getLogger().severe("=================================================================");
            getLogger().severe(" ZeusLogin: " + SharedSecret.explain(secretStatus) + ".");
            getLogger().severe(" NENHUM jogador vai ser destravado enquanto isso nao for corrigido.");
            getLogger().severe(" Gere um valor aleatorio com pelo menos " + SharedSecret.MIN_LENGTH
                    + " caracteres e use");
            getLogger().severe(" EXATAMENTE o mesmo no config do modulo Velocity.");
            getLogger().severe("=================================================================");
        }

        getServer().getMessenger().registerIncomingPluginChannel(
                this, AuthProtocol.CHANNEL, new AuthChannelListener(this));

        getServer().getPluginManager().registerEvents(new SessionListener(this), this);
        getServer().getPluginManager().registerEvents(new RestrictionListener(this), this);

        if (getConfig().getBoolean("lock-players-on-enable", true)) {
            // Reload com gente online: tranca todo mundo. O proxy nao reenvia estado
            // sozinho, entao quem estava jogando precisa reconectar - e o preco de
            // recarregar um plugin de autenticacao com o servidor cheio.
            int online = getServer().getOnlinePlayers().size();
            if (online > 0) {
                getServer().getOnlinePlayers().forEach(this::lock);
                getLogger().warning(online + " jogador(es) online foram trancados pelo reload."
                        + " Eles precisam reconectar para autenticar de novo.");
            }
        }

        getLogger().info("ZeusLogin (backend) ativo. Aguardando ordens do proxy.");
    }

    @Override
    public void onDisable() {
        getServer().getOnlinePlayers().forEach(this::unlock);
        registry.clear();
        getServer().getMessenger().unregisterIncomingPluginChannel(this, AuthProtocol.CHANNEL);
        commandLogFilter.detach();
    }

    private void loadSettings() {
        reloadConfig();
        this.backendSecret = getConfig().getString("backend-secret", "");
        this.debug = getConfig().getBoolean("debug", false);
        this.warnIntervalMillis = Math.max(0L, getConfig().getLong("warn-interval-millis", 2500L));
        this.invulnerableWhileLocked = getConfig().getBoolean("restrictions.invulnerable", true);
        this.blockMovement = getConfig().getBoolean("restrictions.movement", true);
        this.blockInteraction = getConfig().getBoolean("restrictions.interaction", true);
        this.blockChat = getConfig().getBoolean("restrictions.chat", true);
        this.blockCommands = getConfig().getBoolean("restrictions.commands", true);
        this.blockDamage = getConfig().getBoolean("restrictions.damage", true);
        this.blockInventory = getConfig().getBoolean("restrictions.inventory", true);

        String raw = getConfig().getString("message-blocked",
                "<red>Voce precisa se autenticar antes de fazer isso.");
        Component parsed = miniMessage.deserialize(raw);
        if (getConfig().getBoolean("font.enabled", true)) {
            parsed = parsed.font(Key.key(getConfig().getString("font.key", "zeuslogin:versalete")));
        }
        this.blockedMessage = parsed;
    }

    public String getBackendSecret() {
        return backendSecret;
    }

    public boolean hasUsableSecret() {
        return usableSecret;
    }

    /**
     * Mensagem recusada: ou a assinatura nao fechou, ou era sobre outro jogador.
     *
     * <p>Log com garganta estreita de proposito - um cliente malicioso pode disparar isso
     * em loop, e um log por mensagem viraria o ataque de negacao de servico em cima do
     * disco do servidor.
     */
    public void reportRejectedMessage(Player player) {
        long now = System.currentTimeMillis();
        if (now - lastRejectionLogAt < 10_000L) {
            return;
        }
        lastRejectionLogAt = now;
        getLogger().warning("Mensagem de autenticacao invalida descartada (remetente: "
                + player.getName() + "). Se ninguem consegue jogar, confira se o backend-secret"
                + " e IDENTICO ao do proxy e se os relogios das duas maquinas batem.");
    }

    /** Liga o rastro do handshake proxy-&gt;backend. */
    public boolean isDebug() {
        return debug;
    }

    public LockRegistry getRegistry() {
        return registry;
    }

    public void lock(Player player) {
        registry.lock(player.getUniqueId(), invulnerabilidadeLegitima(player));
        if (invulnerableWhileLocked) {
            player.setInvulnerable(true);
        }
        refreshCommands(player);
    }

    public void unlock(Player player) {
        LockRegistry.LockState previous = registry.unlock(player.getUniqueId());
        registry.markPreAuthorized(player.getUniqueId());
        if (invulnerableWhileLocked) {
            // Antes so restaurava quando previous != null; com previous null
            // (restart durante o lock, unlock duplicado) a invulnerabilidade
            // do lock ficava ligada pra sempre. Sem estado anterior conhecido,
            // o padrao seguro e desligar.
            player.setInvulnerable(previous != null && previous.wasInvulnerable());
        }
        refreshCommands(player);
    }

    /**
     * Reenvia a arvore de comandos depois que o estado do jogador mudou.
     *
     * <p>O cliente recebe essa lista no join, e nao da para confiar na ordem entre ela e
     * o nosso lock: chamando aqui, o que vale e sempre o estado ATUAL - vazia enquanto
     * trancado (o filtro e o onCommandSend do RestrictionListener), completa ao destravar.
     * O estado no registry ja foi atualizado antes desta chamada, de proposito.
     */
    private void refreshCommands(Player player) {
        if (blockCommands && player.isOnline()) {
            player.updateCommands();
        }
    }

    /**
     * Se a invulnerabilidade que o jogador tem AGORA e de verdade dele.
     *
     * <p>Spoiler: nunca e. O lock roda no PlayerJoinEvent em prioridade LOWEST,
     * antes de qualquer outro plugin poder ter dado god nessa sessao - entao o
     * {@code isInvulnerable()} lido ali so pode ser o valor que veio do
     * playerdata. E o valor que vinha do playerdata era justamente o
     * {@code true} que o proprio lock gravou quando o jogador saiu trancado na
     * sessao anterior (o antigo onQuit nao desfazia nada). Resultado: o unlock
     * "restaurava" esse true, o jogador ficava invulneravel para sempre - sem
     * dano de queda, fogo, afogamento nem mob (mob nem mira alvo invulneravel)
     * - e cada nova sessao reconfirmava o valor, entao o defeito se
     * auto-alimentava e ia acumulando jogadores.
     *
     * <p>Por isso a invulnerabilidade herdada nunca e tratada como legitima:
     * quem quiser god persistente que reaplique do seu proprio lado. Isso
     * tambem cura sozinho, na proxima entrada, quem ja esta com a flag presa.
     * Creative nao depende disso - la a protecao vem de {@code abilities}, nao
     * da flag de entidade.
     */
    private boolean invulnerabilidadeLegitima(Player player) {
        return false;
    }

    /**
     * Desfaz a invulnerabilidade do lock quando o jogador sai ainda trancado,
     * antes que ela seja gravada no playerdata dele.
     */
    public void restaurarAoSair(Player player) {
        if (!invulnerableWhileLocked) {
            return;
        }
        LockRegistry.LockState state = registry.state(player.getUniqueId());
        if (state != null) {
            player.setInvulnerable(state.wasInvulnerable());
        }
    }

    /**
     * Limpa invulnerabilidade orfa de quem entrou ja pre-autorizado pelo proxy
     * (login automatico de conta premium). Esse caminho nunca passa pelo
     * lock/unlock, entao sem isso a flag presa de sessoes antigas nunca sairia.
     */
    public void limparInvulnerabilidadeOrfa(Player player) {
        if (player.isInvulnerable()) {
            player.setInvulnerable(false);
            getLogger().info("Invulnerabilidade presa removida de " + player.getName()
                    + " (sobra de sessao trancada anterior).");
        }
    }

    /** Aviso com anti-spam: quem segura o W nao recebe 20 mensagens por segundo. */
    public void warn(Player player) {
        LockRegistry.LockState state = registry.state(player.getUniqueId());
        if (state != null && state.shouldWarn(warnIntervalMillis)) {
            player.sendActionBar(blockedMessage);
        }
    }

    public boolean isBlockMovement() {
        return blockMovement;
    }

    public boolean isBlockInteraction() {
        return blockInteraction;
    }

    public boolean isBlockChat() {
        return blockChat;
    }

    public boolean isBlockCommands() {
        return blockCommands;
    }

    public boolean isBlockDamage() {
        return blockDamage;
    }

    public boolean isBlockInventory() {
        return blockInventory;
    }
}
