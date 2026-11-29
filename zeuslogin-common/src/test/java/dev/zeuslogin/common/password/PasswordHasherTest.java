package dev.zeuslogin.common.password;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PasswordHasherTest {

    /** Custo minimo permitido: rapido o bastante para teste. */
    private final PasswordHasher hasher = new PasswordHasher(8);

    @Test
    void senhaCertaConfere() {
        String hash = hasher.hash("cavalo-bateria".toCharArray());
        assertTrue(hasher.verify("cavalo-bateria".toCharArray(), hash));
    }

    @Test
    void senhaErradaNaoConfere() {
        String hash = hasher.hash("cavalo-bateria".toCharArray());
        assertFalse(hasher.verify("cavalo-bateriA".toCharArray(), hash));
    }

    @Test
    void mesmaSenhaGeraHashesDiferentes() {
        // salt aleatorio: dois hashes iguais significariam salt fixo
        assertNotEquals(hasher.hash("abc123".toCharArray()), hasher.hash("abc123".toCharArray()));
    }

    @Test
    void hashNuloVazioOuCorrompidoNuncaConfere() {
        assertFalse(hasher.verify("x".toCharArray(), null));
        assertFalse(hasher.verify("x".toCharArray(), ""));
        assertFalse(hasher.verify("x".toCharArray(), "isso-nao-e-bcrypt"));
        assertFalse(hasher.verify("x".toCharArray(), "$2a$08$curtodemais"));
    }

    @Test
    void custoFicaEntre8e16() {
        assertEquals(8, new PasswordHasher(1).getCost());
        assertEquals(16, new PasswordHasher(40).getCost());
        assertEquals(12, new PasswordHasher(12).getCost());
    }

    @Test
    void custoGravadoNoHash() {
        assertTrue(hasher.hash("abc123".toCharArray()).startsWith("$2a$08$"));
    }

    @Test
    void limiteDe72Bytes() {
        assertTrue(PasswordHasher.fitsInBcrypt("a".repeat(72)));
        assertFalse(PasswordHasher.fitsInBcrypt("a".repeat(73)));
        assertFalse(PasswordHasher.fitsInBcrypt("é".repeat(37))); // 74 bytes
    }
}
