package dev.zeuslogin.common.protocol;

import org.junit.jupiter.api.Test;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * O canal proxy -> backend e o que destrava o jogador. Qualquer mensagem que passe aqui
 * sem ser legitima e um bypass de login, entao cada caminho de recusa tem teste proprio.
 */
class AuthProtocolTest {

    private static final String SECRET = "um-segredo-de-teste-bem-comprido";
    private static final UUID PLAYER = UUID.fromString("11111111-2222-3333-4444-555555555555");

    @Test
    void mensagemLegitimaIdaEVolta() {
        byte[] data = AuthProtocol.encodeState(SECRET, PLAYER, AuthProtocol.STATE_AUTHENTICATED);

        Optional<AuthProtocol.StateMessage> decoded = AuthProtocol.verify(SECRET, data);

        assertTrue(decoded.isPresent());
        assertEquals(PLAYER, decoded.get().player());
        assertTrue(decoded.get().authenticated());
    }

    @Test
    void estadoTrancadoTambemViaja() {
        byte[] data = AuthProtocol.encodeState(SECRET, PLAYER, AuthProtocol.STATE_LOCKED);

        Optional<AuthProtocol.StateMessage> decoded = AuthProtocol.verify(SECRET, data);

        assertTrue(decoded.isPresent());
        assertFalse(decoded.get().authenticated());
    }

    @Test
    void tamanhoFixoDe58Bytes() {
        assertEquals(58, AuthProtocol.encodeState(SECRET, PLAYER, AuthProtocol.STATE_LOCKED).length);
    }

    @Test
    void segredoNaoViajaNoPacote() {
        byte[] data = AuthProtocol.encodeState(SECRET, PLAYER, AuthProtocol.STATE_AUTHENTICATED);
        String asText = new String(data, StandardCharsets.ISO_8859_1);

        assertFalse(asText.contains(SECRET), "o segredo e so a chave do HMAC, nunca conteudo");
    }

    @Test
    void segredoErradoERecusado() {
        byte[] data = AuthProtocol.encodeState(SECRET, PLAYER, AuthProtocol.STATE_AUTHENTICATED);

        assertTrue(AuthProtocol.verify("outro-segredo-qualquer-comprido", data).isEmpty());
    }

    @Test
    void qualquerByteAlteradoERecusado() {
        byte[] original = AuthProtocol.encodeState(SECRET, PLAYER, AuthProtocol.STATE_AUTHENTICATED);

        // Cobre cabecalho, timestamp, UUID, estado E a propria assinatura.
        for (int i = 0; i < original.length; i++) {
            byte[] tampered = original.clone();
            tampered[i] ^= 0x01;
            assertTrue(AuthProtocol.verify(SECRET, tampered).isEmpty(),
                    "alterar o byte " + i + " deveria invalidar a mensagem");
        }
    }

    @Test
    void trocarOJogadorNaoFunciona() {
        // Cenario de ataque: pegar a mensagem de destravar de A e reescrever o UUID para B.
        byte[] data = AuthProtocol.encodeState(SECRET, PLAYER, AuthProtocol.STATE_AUTHENTICATED);
        UUID other = UUID.randomUUID();
        ByteBuffer.wrap(data, 9, 16).putLong(other.getMostSignificantBits())
                .putLong(other.getLeastSignificantBits());

        assertTrue(AuthProtocol.verify(SECRET, data).isEmpty());
    }

    @Test
    void tamanhoErradoOuNuloERecusado() {
        byte[] data = AuthProtocol.encodeState(SECRET, PLAYER, AuthProtocol.STATE_AUTHENTICATED);

        assertTrue(AuthProtocol.verify(SECRET, null).isEmpty());
        assertTrue(AuthProtocol.verify(SECRET, new byte[0]).isEmpty());
        assertTrue(AuthProtocol.verify(SECRET, java.util.Arrays.copyOf(data, data.length - 1)).isEmpty());
        assertTrue(AuthProtocol.verify(SECRET, java.util.Arrays.copyOf(data, data.length + 1)).isEmpty());
    }

    @Test
    void assinaturaValidaMasAntigaERecusada() {
        long old = System.currentTimeMillis() - AuthProtocol.DEFAULT_MAX_SKEW_MILLIS - 1_000L;
        byte[] data = forge((byte) 1, old, PLAYER, AuthProtocol.STATE_AUTHENTICATED);

        assertTrue(AuthProtocol.verify(SECRET, data).isEmpty());
    }

    @Test
    void assinaturaValidaDoFuturoDistanteERecusada() {
        long future = System.currentTimeMillis() + AuthProtocol.DEFAULT_MAX_SKEW_MILLIS + 1_000L;
        byte[] data = forge((byte) 1, future, PLAYER, AuthProtocol.STATE_AUTHENTICATED);

        assertTrue(AuthProtocol.verify(SECRET, data).isEmpty());
    }

    @Test
    void dentroDaToleranciaDeRelogioEAceita() {
        long skewed = System.currentTimeMillis() - (AuthProtocol.DEFAULT_MAX_SKEW_MILLIS / 2);
        byte[] data = forge((byte) 1, skewed, PLAYER, AuthProtocol.STATE_AUTHENTICATED);

        assertTrue(AuthProtocol.verify(SECRET, data).isPresent());
    }

    @Test
    void estadoDesconhecidoMesmoAssinadoERecusado() {
        byte[] data = forge((byte) 1, System.currentTimeMillis(), PLAYER, (byte) 7);

        assertTrue(AuthProtocol.verify(SECRET, data).isEmpty());
    }

    @Test
    void versaoDesconhecidaMesmoAssinadaERecusada() {
        byte[] data = forge((byte) 2, System.currentTimeMillis(), PLAYER, AuthProtocol.STATE_AUTHENTICATED);

        assertTrue(AuthProtocol.verify(SECRET, data).isEmpty());
    }

    @Test
    void segredoVazioNuncaValida() {
        // Mesmo que alguem "assine" com chave vazia, verify com chave vazia tem que falhar:
        // o sign() devolve array vazio e o isEqual nao fecha.
        byte[] data = AuthProtocol.encodeState("", PLAYER, AuthProtocol.STATE_AUTHENTICATED);

        assertTrue(AuthProtocol.verify("", data).isEmpty());
    }

    @Test
    void forjarComOMesmoAlgoritmoFechaIgualAoOficial() {
        // Garante que o forge() dos testes acima e fiel ao formato real - senao os testes
        // de recusa estariam recusando por erro de montagem, nao pelo motivo testado.
        long now = System.currentTimeMillis();
        byte[] forged = forge((byte) 1, now, PLAYER, AuthProtocol.STATE_AUTHENTICATED);
        Optional<AuthProtocol.StateMessage> decoded = AuthProtocol.verify(SECRET, forged);

        assertTrue(decoded.isPresent());
        assertEquals(now, decoded.get().timestamp());
        assertEquals(PLAYER, decoded.get().player());
        assertTrue(decoded.get().authenticated());
    }

    /** Monta uma mensagem com assinatura correta e campos livres. */
    private static byte[] forge(byte version, long timestamp, UUID player, byte state) {
        ByteBuffer body = ByteBuffer.allocate(26);
        body.put(version).putLong(timestamp)
                .putLong(player.getMostSignificantBits()).putLong(player.getLeastSignificantBits())
                .put(state);
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] sig = mac.doFinal(body.array());
            return ByteBuffer.allocate(58).put(body.array()).put(sig).array();
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }
}
