package dev.zeuslogin.velocity.listener;

import dev.zeuslogin.common.account.Account;
import dev.zeuslogin.common.premium.PremiumLookup;
import dev.zeuslogin.common.storage.StorageException;
import dev.zeuslogin.velocity.ZeusLoginVelocity;
import dev.zeuslogin.velocity.config.PluginSettings;
import dev.zeuslogin.velocity.text.Messages;
import com.velocitypowered.api.event.EventTask;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.connection.PreLoginEvent;
import com.velocitypowered.api.event.connection.PreLoginEvent.PreLoginComponentResult;

import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * A decisao mais importante do plugin acontece aqui, ANTES da criptografia:
 * essa conexao vai ser tratada como conta original (handshake com a Mojang) ou pirata?
 *
 * <p>Como funciona a protecao de nick:
 * <ul>
 *   <li>nick ja registrado como PREMIUM -&gt; forceOnlineMode. Um cliente pirata nao
 *       consegue completar o handshake e simplesmente nao entra.</li>
 *   <li>nick ja registrado como pirata -&gt; forceOfflineMode, entra e digita /login.</li>
 *   <li>nick desconhecido -&gt; pergunta pra Mojang. Se o nome pertence a alguem, tambem
 *       vira forceOnlineMode; assim um pirata nunca consegue REGISTRAR o nick de um
 *       original.</li>
 * </ul>
 *
 * <p>Limite conhecido: quando o handshake falha, quem escolhe a tela de erro e o
 * cliente/Mojang, nao o servidor - o proxy nao tem gancho pra customizar essa mensagem.
 * Por isso o kick com texto proprio ("esse nick pertence a uma conta original") so
 * aparece nos casos que a gente controla: lockout, banco fora, Mojang indisponivel e a
 * checagem fail-closed do LoginListener.
 *
 * <p>Roda em EventTask.async porque consulta banco e HTTP - bloquear a thread de evento
 * do proxy aqui travaria o login de todo mundo.
 */
public final class PreLoginListener {

    private static final Pattern VALID_NAME = Pattern.compile("^[A-Za-z0-9_]{3,16}$");

    /**
     * Nick de Bedrock nao passa no VALID_NAME acima: ele vem com o prefixo do Floodgate
     * (o "." nao esta na classe permitida) e, com o prefixo, pode passar de 16.
     * Gamertag do Xbox aceita letra, numero, espaco e hifen; o Floodgate troca espaco
     * por "_" quando replace-spaces esta ligado. O prefixo em si e validado a parte,
     * comparando com o que esta configurado.
     */
    private static final Pattern VALID_BEDROCK_NAME = Pattern.compile("^[A-Za-z0-9_ -]{1,20}$");

    private final ZeusLoginVelocity plugin;

    public PreLoginListener(ZeusLoginVelocity plugin) {
        this.plugin = plugin;
    }

    @Subscribe
    public EventTask onPreLogin(PreLoginEvent event) {
        return EventTask.async(() -> handle(event));
    }

    private void handle(PreLoginEvent event) {
        if (!event.getResult().isAllowed()) {
            return; // outro plugin ja recusou
        }

        Messages messages = plugin.getMessages();
        if (!plugin.isReady()) {
            event.setResult(PreLoginComponentResult.denied(messages == null
                    ? net.kyori.adventure.text.Component.text("Servidor iniciando, tente de novo.")
                    : messages.get("kick.not-ready")));
            return;
        }

        String username = event.getUsername();
        String ip = event.getConnection().getRemoteAddress().getAddress().getHostAddress();

        // Bedrock e decidido antes de tudo: o nick dele nunca passaria no VALID_NAME,
        // e mandar esse nome para a Mojang so traria resposta errada.
        boolean bedrock = plugin.getBedrockSupport().looksLikeBedrockName(username);

        if (bedrock) {
            if (!VALID_BEDROCK_NAME.matcher(
                    plugin.getBedrockSupport().stripPrefix(username)).matches()) {
                event.setResult(PreLoginComponentResult.denied(messages.get("kick.invalid-name")));
                return;
            }
        } else if (!VALID_NAME.matcher(username).matches()) {
            event.setResult(PreLoginComponentResult.denied(messages.get("kick.invalid-name")));
            return;
        }

        // anti-flood antes de qualquer I/O: e exatamente esse trabalho que o bot quer causar
        if (plugin.getConnectionThrottle().hitAndCheckExceeded(ip)) {
            event.setResult(PreLoginComponentResult.denied(messages.get("kick.too-many-connections")));
            return;
        }

        // So o bloqueio por IP fecha a porta. O bloqueio por NICK e aplicado no /login,
        // nunca aqui: qualquer um consegue errar a senha de um nick alheio de proposito,
        // e se isso negasse a conexao bastaria repetir a cada lockout para manter o dono
        // real fora do servidor para sempre. Ver o javadoc de LoginThrottle.
        long blockedMillis = plugin.getLoginThrottle().remainingByIp(ip);
        if (blockedMillis > 0) {
            long minutes = TimeUnit.MILLISECONDS.toMinutes(blockedMillis) + 1;
            event.setResult(PreLoginComponentResult.denied(messages.get("kick.locked-out-ip",
                    Messages.placeholder("minutes", minutes))));
            return;
        }

        // Jogador de Bedrock JAMAIS pode ir para online mode: ele nao tem conta na
        // Mojang e o handshake criptografado falharia, deixando-o sem conseguir entrar.
        // Tambem nao pode passar pela consulta a Mojang mais abaixo - se por acaso a
        // gamertag dele coincidir com um nick premium de Java, o resultado seria
        // forceOnlineMode e ele ficaria trancado do lado de fora para sempre.
        // Quem autenticou esse jogador foi o Xbox Live, no Geyser, antes de chegar aqui.
        if (bedrock) {
            event.setResult(PreLoginComponentResult.forceOfflineMode());
            return;
        }

        Optional<Account> account;
        try {
            account = plugin.getStorage().findByName(username);
        } catch (StorageException ex) {
            plugin.getLogger().error("Banco indisponivel no pre-login de {}", username, ex);
            event.setResult(PreLoginComponentResult.denied(messages.get("kick.database-error")));
            return;
        }

        PluginSettings settings = plugin.getSettings();

        if (account.isPresent()) {
            // conta conhecida: o banco e a autoridade, nao precisa falar com a Mojang
            if (account.get().isPremium()) {
                event.setResult(PreLoginComponentResult.forceOnlineMode());
            } else {
                event.setResult(PreLoginComponentResult.forceOfflineMode());
            }
            return;
        }

        if (!settings.isPremiumEnabled() || !settings.isProtectPremiumNames()) {
            event.setResult(PreLoginComponentResult.forceOfflineMode());
            return;
        }

        PremiumLookup lookup = plugin.getPremiumChecker().lookup(username);
        switch (lookup.status()) {
            case PREMIUM -> event.setResult(PreLoginComponentResult.forceOnlineMode());
            case NOT_PREMIUM -> event.setResult(PreLoginComponentResult.forceOfflineMode());
            case UNKNOWN -> {
                if (settings.getMojangFallback() == PluginSettings.MojangFallback.ALLOW_AS_CRACKED) {
                    plugin.getLogger().warn("Mojang indisponivel: {} entrou como pirata por fallback", username);
                    event.setResult(PreLoginComponentResult.forceOfflineMode());
                } else {
                    event.setResult(PreLoginComponentResult.denied(messages.get("kick.mojang-unavailable")));
                }
            }
        }
    }
}
