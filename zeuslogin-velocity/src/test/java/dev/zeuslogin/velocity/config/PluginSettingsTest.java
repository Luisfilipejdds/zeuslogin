package dev.zeuslogin.velocity.config;

import dev.zeuslogin.common.security.SharedSecret;
import dev.zeuslogin.common.storage.StorageSettings;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PluginSettingsTest {

    @TempDir
    Path dir;

    @Test
    void primeiraExecucaoCopiaOConfigPadrao() throws IOException {
        PluginSettings.load(dir);
        assertTrue(Files.exists(dir.resolve("config.yml")));
    }

    /** O config.yml que vai no jar tem que carregar com os valores que a documentacao promete. */
    @Test
    void padraoDoJar() throws IOException {
        PluginSettings s = PluginSettings.load(dir);

        assertEquals(StorageSettings.Type.SQLITE, s.getStorage().getType());
        assertEquals(12, s.getBcryptCost());
        assertEquals(3, s.getMaxLoginAttempts());
        assertEquals(3, s.getIpLockoutMultiplier());
        assertEquals(5, s.getLockoutMinutes());
        assertEquals(0, s.getHashThreads());
        assertEquals(120, s.getMojangMaxRequestsPerMinute());
        assertEquals(TimeUnit.MINUTES.toMillis(60), s.getPremiumNegativeTtlMillis());
        assertEquals(PluginSettings.MojangFallback.DENY, s.getMojangFallback());
        assertFalse(s.isBedrockEnabled(), "Bedrock desligado por padrao: ligado sem Geyser vira atalho");
        assertTrue(s.isProtectPremiumNames());
    }

    /** Fail-closed comeca aqui: o segredo de exemplo do arquivo NUNCA pode passar. */
    @Test
    void segredoDeExemploDoJarERecusado() throws IOException {
        PluginSettings s = PluginSettings.load(dir);
        assertFalse(SharedSecret.check(s.getBackendSecret()).usable());
    }

    /**
     * Quem atualiza o plugin fica com o config.yml antigo no disco, sem as chaves novas.
     * Elas precisam cair no padrao, nao em zero/nulo.
     */
    @Test
    void configAntigoSemChavesNovasUsaPadrao() throws IOException {
        Files.writeString(dir.resolve("config.yml"), """
                security:
                  backend-secret: "um-segredo-bem-comprido-123"
                  max-login-attempts: 4
                premium:
                  enabled: true
                """, StandardCharsets.UTF_8);

        PluginSettings s = PluginSettings.load(dir);

        assertEquals(4, s.getMaxLoginAttempts());
        assertEquals(3, s.getIpLockoutMultiplier());
        assertEquals(0, s.getHashThreads());
        assertEquals(120, s.getMojangMaxRequestsPerMinute());
        assertEquals(PluginSettings.MojangFallback.DENY, s.getMojangFallback());
    }

    @Test
    void valoresNegativosSaoCorrigidos() throws IOException {
        Files.writeString(dir.resolve("config.yml"), """
                security:
                  max-login-attempts: -5
                  ip-lockout-multiplier: -1
                  lockout-minutes: 0
                  hash-threads: -3
                premium:
                  max-mojang-requests-per-minute: -10
                """, StandardCharsets.UTF_8);

        PluginSettings s = PluginSettings.load(dir);

        assertEquals(1, s.getMaxLoginAttempts());
        assertEquals(1, s.getIpLockoutMultiplier());
        assertEquals(1, s.getLockoutMinutes());
        assertEquals(0, s.getHashThreads());
        assertEquals(0, s.getMojangMaxRequestsPerMinute());
    }

    @Test
    void fallbackDesconhecidoViraDeny() throws IOException {
        Files.writeString(dir.resolve("config.yml"), """
                premium:
                  on-mojang-unavailable: QUALQUER_COISA
                """, StandardCharsets.UTF_8);

        assertEquals(PluginSettings.MojangFallback.DENY, PluginSettings.load(dir).getMojangFallback());
    }

    /** Chave duplicada costuma ser copia-e-cola errada; melhor falhar do que adivinhar. */
    @Test
    void chaveDuplicadaERecusada() throws IOException {
        Files.writeString(dir.resolve("config.yml"), """
                security:
                  bcrypt-cost: 12
                  bcrypt-cost: 4
                """, StandardCharsets.UTF_8);

        assertThrows(RuntimeException.class, () -> PluginSettings.load(dir));
    }
}
