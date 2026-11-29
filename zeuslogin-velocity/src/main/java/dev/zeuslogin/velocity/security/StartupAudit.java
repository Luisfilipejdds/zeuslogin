package dev.zeuslogin.velocity.security;

import dev.zeuslogin.common.security.SharedSecret;
import dev.zeuslogin.velocity.config.PluginSettings;
import org.slf4j.Logger;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Auditoria de configuracao no boot.
 *
 * <p>Na pratica, autenticacao de servidor Minecraft quase nunca cai por ataque
 * sofisticado: cai porque alguem esqueceu de fechar uma porta, deixou o segredo de
 * exemplo, ou ligou log de comando e passou a gravar senha em texto puro no disco.
 * Esta classe procura exatamente esses casos e grita no console.
 *
 * <p>Um achado FATAL desliga a autenticacao (o plugin recusa todas as conexoes) em vez de
 * deixar o servidor rodando desprotegido - falhar fechado e o unico comportamento
 * defensavel aqui.
 */
public final class StartupAudit {

    private static final Pattern FORWARDING_MODE =
            Pattern.compile("(?m)^\\s*player-info-forwarding-mode\\s*=\\s*\"?([A-Za-z]+)\"?");
    private static final Pattern LOG_COMMANDS =
            Pattern.compile("(?m)^\\s*log-command-executions\\s*=\\s*(true|false)");
    private static final Pattern FORWARD_RATE_LIMITED =
            Pattern.compile("(?m)^\\s*forward-commands-if-rate-limited\\s*=\\s*(true|false)");

    private final Logger logger;
    private boolean fatal;

    public StartupAudit(Logger logger) {
        this.logger = logger;
    }

    /** @return true se o plugin pode operar; false se achou algo que invalida a seguranca. */
    public boolean run(PluginSettings settings, Path dataDirectory, boolean proxyOnlineMode) {
        logger.info("--- ZeusLogin: auditoria de seguranca ---");

        checkSecret(settings);
        checkProxyOnlineMode(proxyOnlineMode);
        checkVelocityToml(dataDirectory);
        checkMojangFallback(settings);
        checkPremiumAutoLogin(settings);
        checkPasswordCost(settings);

        if (fatal) {
            logger.error("AUTENTICACAO DESLIGADA por falha de configuracao. Nenhum jogador vai"
                    + " conseguir entrar ate isso ser corrigido - de proposito: rodar assim"
                    + " deixaria as contas desprotegidas.");
        } else {
            logger.info("--- auditoria concluida sem impedimentos ---");
        }
        return !fatal;
    }

    private void checkSecret(PluginSettings settings) {
        SharedSecret.Status status = SharedSecret.check(settings.getBackendSecret());
        if (status.usable()) {
            return;
        }
        fatal = true;
        logger.error("[FATAL] {}. Esse valor e a chave que assina a ordem de destravar o jogador"
                        + " no backend. Gere algo aleatorio com pelo menos {} caracteres e repita"
                        + " o MESMO valor no config do modulo Paper.",
                SharedSecret.explain(status), SharedSecret.MIN_LENGTH);
    }

    private void checkProxyOnlineMode(boolean proxyOnlineMode) {
        if (proxyOnlineMode) {
            logger.warn("[ALERTA] online-mode = true no velocity.toml. Nesse modo TODO jogador e"
                    + " obrigado a ter conta original e nenhum pirata consegue entrar - o"
                    + " /registre nunca vai ser usado. Se a intencao e aceitar pirata, mude"
                    + " para false.");
        }
    }

    private void checkVelocityToml(Path dataDirectory) {
        String content;
        try {
            // O Velocity injeta @DataDirectory como caminho RELATIVO ("plugins/zeuslogin"),
            // entao subir dois niveis sem absolutizar antes devolve null.
            Path root = dataDirectory.toAbsolutePath().normalize().getParent();
            root = root == null ? null : root.getParent();
            if (root == null) {
                logger.warn("[ALERTA] Nao localizei a raiz do proxy a partir de {}; pulei a"
                        + " auditoria do velocity.toml.", dataDirectory);
                return;
            }
            content = Files.readString(root.resolve("velocity.toml"), StandardCharsets.UTF_8);
        } catch (Exception ex) {
            logger.warn("[ALERTA] Nao consegui ler o velocity.toml para auditar ({}). Confira a mao"
                    + " que player-info-forwarding-mode e \"modern\" e que"
                    + " log-command-executions e false.", ex.getMessage());
            return;
        }

        Matcher forwarding = FORWARDING_MODE.matcher(content);
        if (forwarding.find()) {
            String mode = forwarding.group(1).toUpperCase(Locale.ROOT);
            if (!mode.equals("MODERN") && !mode.equals("BUNGEEGUARD")) {
                fatal = true;
                logger.error("[FATAL] player-info-forwarding-mode = \"{}\". Sem modern (ou"
                        + " bungeeguard) o servidor Paper aceita conexao direta na porta dele,"
                        + " e quem conectar assim PULA o proxy - ou seja, pula a autenticacao"
                        + " inteira. Use \"modern\" e repita o forwarding.secret no"
                        + " paper-global.yml.", forwarding.group(1));
            }
        }

        Matcher logCommands = LOG_COMMANDS.matcher(content);
        if (logCommands.find() && "true".equalsIgnoreCase(logCommands.group(1))) {
            logger.warn("[ALERTA GRAVE] log-command-executions = true. Com isso o Velocity grava"
                    + " '/login <senha>' e '/registre <senha>' em TEXTO PURO no console e no"
                    + " arquivo de log. Qualquer um com acesso aos logs le a senha de todo"
                    + " mundo. Desligue, ou aceite que suas senhas estao em claro no disco.");
        }

        // Padrao do Velocity e true - por isso so o "false" explicito escapa do alerta.
        Matcher forwardLimited = FORWARD_RATE_LIMITED.matcher(content);
        boolean forwards = !forwardLimited.find() || "true".equalsIgnoreCase(forwardLimited.group(1));
        if (forwards) {
            logger.warn("[ALERTA] forward-commands-if-rate-limited = true. Quando um jogador manda"
                    + " dois comandos com menos de command-rate-limit ms de intervalo (Enter"
                    + " duplo, macro, mod de auto-login), o Velocity NAO executa o segundo: ele o"
                    + " repassa ao servidor Paper sem passar pelo ZeusLogin. Se for um"
                    + " '/login <senha>', a senha viaja ate o backend. O modulo Paper esconde"
                    + " essas linhas do log, mas o certo e mudar para false no velocity.toml.");
        }
    }

    private void checkMojangFallback(PluginSettings settings) {
        if (settings.isPremiumEnabled()
                && settings.getMojangFallback() == PluginSettings.MojangFallback.ALLOW_AS_CRACKED) {
            logger.warn("[ALERTA] on-mojang-unavailable = ALLOW_AS_CRACKED. Se a API da Mojang"
                    + " cair, nicks desconhecidos entram como pirata. O /registre continua"
                    + " protegido (recusa criar conta sem confirmar que o nick e livre), mas"
                    + " DENY continua sendo a opcao segura.");
        }
    }

    private void checkPremiumAutoLogin(PluginSettings settings) {
        if (settings.isPremiumEnabled() && !settings.isPremiumAutoLogin()) {
            logger.warn("[ALERTA] premium.auto-login = false. Conta original nao tem senha"
                    + " guardada, entao ela e autenticada assim que o handshake com a Mojang"
                    + " passa, independente desta opcao. Ela so faz sentido junto com contas"
                    + " originais que tenham senha definida pela staff.");
        }
    }

    private void checkPasswordCost(PluginSettings settings) {
        if (settings.getBcryptCost() < 10) {
            logger.warn("[ALERTA] bcrypt-cost = {} e baixo demais. Se o banco vazar, quebrar as"
                    + " senhas fica barato. O recomendado e 12.", settings.getBcryptCost());
        }
    }
}
