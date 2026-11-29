package dev.zeuslogin.velocity.auth;

import java.util.Locale;
import java.util.UUID;

/**
 * Reconhece jogador que entrou pelo Minecraft Bedrock (Geyser + Floodgate).
 *
 * <p>Por que isso e necessario: jogador de Bedrock nao e original nem pirata. Ele nao
 * tem conta na Mojang, entao o handshake criptografado nunca vai funcionar para ele; e
 * tambem nao deve digitar senha, porque quem ja provou a identidade dele foi o Xbox Live
 * la no Geyser, antes da conexao chegar no proxy. Sem tratar esse caso, ele cairia no
 * caminho de pirata e ficaria preso pedindo /registre.
 *
 * <p>A deteccao tenta, nesta ordem:
 * <ol>
 *   <li><b>API do Floodgate por reflexao.</b> E a fonte de verdade. Via reflexao de
 *       proposito: assim o ZeusLogin continua compilando e rodando em servidor que nao
 *       tem Floodgate instalado, sem virar dependencia obrigatoria.</li>
 *   <li><b>Prefixo do nick.</b> Usado quando a API ainda nao respondeu - no PreLogin o
 *       jogador sequer existe como objeto, so temos o nome. O Floodgate prefixa todo
 *       nick de Bedrock (padrao ".") justamente para nao colidir com nick de Java.</li>
 * </ol>
 *
 * <p>O prefixo tambem e o que impede um jogador de Bedrock de tomar o nick de alguem do
 * Java: ".Fulano" e "Fulano" sao contas diferentes para todo efeito.
 */
public final class BedrockSupport {

    private final boolean enabled;
    private final String usernamePrefix;
    private volatile Boolean floodgateApiPresent;

    public BedrockSupport(boolean enabled, String usernamePrefix) {
        this.enabled = enabled;
        this.usernamePrefix = usernamePrefix == null ? "" : usernamePrefix;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public String getUsernamePrefix() {
        return usernamePrefix;
    }

    /**
     * Checagem possivel no PreLogin, onde so existe o nome. Nao e prova criptografica -
     * e por isso que ela nao concede nada sozinha: o unico efeito e mandar a conexao
     * para o modo offline e pular a consulta a Mojang. Quem realmente autentica o
     * jogador de Bedrock e o Geyser, antes de chegar aqui.
     */
    public boolean looksLikeBedrockName(String username) {
        if (!enabled || usernamePrefix.isEmpty() || username == null) {
            return false;
        }
        return username.startsWith(usernamePrefix);
    }

    /**
     * Checagem confiavel, usada depois que a conexao existe. Pergunta ao Floodgate se
     * aquele UUID e de um jogador dele.
     */
    public boolean isBedrockPlayer(UUID uniqueId, String username) {
        if (!enabled || uniqueId == null) {
            return false;
        }
        Boolean viaApi = askFloodgate(uniqueId);
        if (viaApi != null) {
            return viaApi;
        }
        return looksLikeBedrockName(username);
    }

    /**
     * @return TRUE/FALSE quando a API do Floodgate respondeu, ou null quando ela nao
     *         esta disponivel (Floodgate ausente) - ai quem decide e o chamador.
     */
    private Boolean askFloodgate(UUID uniqueId) {
        if (Boolean.FALSE.equals(floodgateApiPresent)) {
            return null;
        }
        try {
            Class<?> apiClass = Class.forName("org.geysermc.floodgate.api.FloodgateApi");
            Object api = apiClass.getMethod("getInstance").invoke(null);
            if (api == null) {
                floodgateApiPresent = Boolean.FALSE;
                return null;
            }
            floodgateApiPresent = Boolean.TRUE;
            Object result = apiClass.getMethod("isFloodgatePlayer", UUID.class).invoke(api, uniqueId);
            return result instanceof Boolean value ? value : null;
        } catch (ClassNotFoundException ex) {
            floodgateApiPresent = Boolean.FALSE;
            return null;
        } catch (ReflectiveOperationException | RuntimeException ex) {
            // API presente mas com assinatura diferente da esperada (versao nova do
            // Floodgate): cai para o prefixo em vez de derrubar o login de todo mundo.
            floodgateApiPresent = Boolean.FALSE;
            return null;
        }
    }

    /** Nick sem o prefixo do Floodgate, so para exibir em log e mensagem de staff. */
    public String stripPrefix(String username) {
        if (username == null || usernamePrefix.isEmpty() || !username.startsWith(usernamePrefix)) {
            return username;
        }
        return username.substring(usernamePrefix.length());
    }

    public String normalize(String username) {
        return username == null ? null : username.toLowerCase(Locale.ROOT);
    }
}
