package dev.zeuslogin.common.password;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PasswordPolicyTest {

    private final PasswordPolicy policy =
            new PasswordPolicy(6, 64, true, List.of("123456", "Senha123", "MINECRAFT"));

    @Test
    void senhaBoaPassa() {
        assertEquals(PasswordPolicy.Result.OK, policy.check("cavalo-bateria-42", "Fulano"));
    }

    @Test
    void curtaDemais() {
        assertEquals(PasswordPolicy.Result.TOO_SHORT, policy.check("abc12", "Fulano"));
    }

    @Test
    void exatamenteNoMinimoPassa() {
        assertEquals(PasswordPolicy.Result.OK, policy.check("abc123", "Fulano"));
    }

    @Test
    void longaDemais() {
        assertEquals(PasswordPolicy.Result.TOO_LONG, policy.check("a".repeat(65), "Fulano"));
    }

    /**
     * BCrypt ignora tudo depois do 72o BYTE. Com acento, 40 caracteres ja passam disso:
     * se a politica aceitasse, duas senhas diferentes no final virariam a mesma.
     */
    @Test
    void acimaDe72BytesEmUtf8ERecusadaMesmoComPoucosCaracteres() {
        String acentuada = "é".repeat(40); // 40 caracteres, 80 bytes
        assertEquals(PasswordPolicy.Result.TOO_LONG, policy.check(acentuada, "Fulano"));
    }

    @Test
    void igualAoNickIgnorandoMaiusculas() {
        assertEquals(PasswordPolicy.Result.EQUALS_NAME, policy.check("FULANO123", "fulano123"));
    }

    @Test
    void igualAoNickPermitidoQuandoDesligado() {
        PasswordPolicy permissiva = new PasswordPolicy(6, 64, false, List.of());
        assertEquals(PasswordPolicy.Result.OK, permissiva.check("fulano123", "fulano123"));
    }

    @Test
    void blacklistIgnoraMaiusculasDosDoisLados() {
        // entrada da lista em caixa mista, senha digitada em outra caixa
        assertEquals(PasswordPolicy.Result.BLACKLISTED, policy.check("SENHA123", "Fulano"));
        assertEquals(PasswordPolicy.Result.BLACKLISTED, policy.check("senha123", "Fulano"));
        assertEquals(PasswordPolicy.Result.BLACKLISTED, policy.check("minecraft", "Fulano"));
        assertEquals(PasswordPolicy.Result.BLACKLISTED, policy.check("123456", "Fulano"));
    }

    /** Comportamento atual, documentado: a blacklist so casa a senha inteira. */
    @Test
    void blacklistCasaSoASenhaInteira() {
        assertEquals(PasswordPolicy.Result.OK, policy.check("senha1234", "Fulano"));
    }

    @Test
    void minimoNuncaFicaAbaixoDe4() {
        PasswordPolicy frouxa = new PasswordPolicy(1, 64, false, null);
        assertEquals(4, frouxa.getMinLength());
        assertEquals(PasswordPolicy.Result.TOO_SHORT, frouxa.check("abc", "x"));
    }

    @Test
    void maximoNuncaPassaDe64NemFicaAbaixoDoMinimo() {
        assertEquals(64, new PasswordPolicy(6, 500, false, null).getMaxLength());
        assertEquals(10, new PasswordPolicy(10, 3, false, null).getMaxLength());
    }
}
