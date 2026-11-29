package dev.zeuslogin.common.protocol;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Optional;
import java.util.UUID;

/**
 * Canal proxy -&gt; backend que carrega o estado de autenticacao.
 *
 * <p>A mensagem e assinada com HMAC-SHA256, e o segredo compartilhado NUNCA viaja no
 * pacote - ele e so a chave da assinatura. Isso importa porque no Bukkit qualquer plugin
 * pode registrar o mesmo canal de entrada: mandando o segredo em claro, qualquer um deles
 * leria a chave da rede inteira.
 *
 * <p>Formato (58 bytes, tamanho fixo):
 * <pre>
 *   byte    versao
 *   long    timestamp (ms)
 *   long    uuid msb
 *   long    uuid lsb
 *   byte    estado
 *   byte[32] HMAC-SHA256 dos 26 bytes acima
 * </pre>
 *
 * <p>Camadas de defesa, nesta ordem:
 * <ol>
 *   <li>o proxy cancela o encaminhamento de qualquer mensagem deste canal vinda de um
 *       jogador (PluginMessageGuard) - um cliente modificado nem chega no backend;</li>
 *   <li>a assinatura HMAC so fecha com a chave certa, entao forjar exige conhecer o
 *       segredo, que nunca esta na rede;</li>
 *   <li>o timestamp assinado limita reproducao de um pacote antigo capturado.</li>
 * </ol>
 */
public final class AuthProtocol {

    public static final String NAMESPACE = "zeuslogin";
    public static final String NAME = "auth";
    public static final String CHANNEL = NAMESPACE + ":" + NAME;

    public static final byte STATE_LOCKED = 0;
    public static final byte STATE_AUTHENTICATED = 1;

    private static final byte VERSION = 1;
    private static final String HMAC_ALGORITHM = "HmacSHA256";
    private static final int BODY_BYTES = 1 + 8 + 8 + 8 + 1;
    private static final int MAC_BYTES = 32;
    private static final int TOTAL_BYTES = BODY_BYTES + MAC_BYTES;

    /**
     * Tolerancia de relogio entre proxy e backend. Generosa de proposito: apertar isso
     * transformaria uma dessincronia de relogio entre duas maquinas em "ninguem consegue
     * jogar", e reproducao de pacote ja e impedida pelas camadas 1 e 2.
     */
    public static final long DEFAULT_MAX_SKEW_MILLIS = 300_000L;

    private AuthProtocol() {
    }

    public record StateMessage(UUID player, byte state, long timestamp) {
        public boolean authenticated() {
            return state == STATE_AUTHENTICATED;
        }
    }

    public static byte[] encodeState(String secret, UUID player, byte state) {
        ByteBuffer buffer = ByteBuffer.allocate(TOTAL_BYTES);
        buffer.put(VERSION);
        buffer.putLong(System.currentTimeMillis());
        buffer.putLong(player.getMostSignificantBits());
        buffer.putLong(player.getLeastSignificantBits());
        buffer.put(state);

        byte[] body = new byte[BODY_BYTES];
        buffer.rewind();
        buffer.get(body);
        buffer.put(sign(secret, body));
        return buffer.array();
    }

    public static Optional<StateMessage> verify(String secret, byte[] data) {
        return verify(secret, data, DEFAULT_MAX_SKEW_MILLIS);
    }

    /** Retorna vazio para qualquer coisa que nao seja uma mensagem legitima e recente. */
    public static Optional<StateMessage> verify(String secret, byte[] data, long maxSkewMillis) {
        if (data == null || data.length != TOTAL_BYTES) {
            return Optional.empty();
        }
        ByteBuffer buffer = ByteBuffer.wrap(data);
        if (buffer.get() != VERSION) {
            return Optional.empty();
        }
        long timestamp = buffer.getLong();
        UUID player = new UUID(buffer.getLong(), buffer.getLong());
        byte state = buffer.get();

        byte[] body = new byte[BODY_BYTES];
        System.arraycopy(data, 0, body, 0, BODY_BYTES);
        byte[] received = new byte[MAC_BYTES];
        System.arraycopy(data, BODY_BYTES, received, 0, MAC_BYTES);

        byte[] expected = sign(secret, body);
        // MessageDigest.isEqual e comparacao de tempo constante - String.equals vazaria
        // informacao do prefixo correto por tempo de resposta.
        if (expected.length == 0 || !MessageDigest.isEqual(expected, received)) {
            return Optional.empty();
        }
        if (Math.abs(System.currentTimeMillis() - timestamp) > maxSkewMillis) {
            return Optional.empty();
        }
        if (state != STATE_LOCKED && state != STATE_AUTHENTICATED) {
            return Optional.empty();
        }
        return Optional.of(new StateMessage(player, state, timestamp));
    }

    private static byte[] sign(String secret, byte[] body) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), HMAC_ALGORITHM));
            return mac.doFinal(body);
        } catch (Exception ex) {
            // chave vazia/invalida: devolve array vazio para a verificacao falhar sempre
            return new byte[0];
        }
    }
}
