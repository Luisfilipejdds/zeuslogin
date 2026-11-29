package dev.zeuslogin.velocity.text;

import dev.zeuslogin.velocity.config.YamlConfig;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MessagesTest {

    /** Todo literal "grupo.chave" com um dos grupos do messages.yml. */
    private static final Pattern KEY_LITERAL = Pattern.compile(
            "\"((?:register|login|premium|title|subtitle|blocked|password|kick|error|admin)\\.[a-z-]+)\"");

    @TempDir
    Path dir;

    /**
     * Pega erro de digitacao em chave: o jogador veria "&lt;mensagem ausente: ...&gt;".
     * Varre o codigo-fonte atras de toda chave usada e confere no messages.yml do jar.
     */
    @Test
    void todaChaveUsadaNoCodigoExisteNoMessagesYml() throws IOException {
        Map<String, String> defaults = new HashMap<>();
        YamlConfig.loadResource("messages.yml", Messages.class).flattenInto(defaults);

        Set<String> used = new TreeSet<>();
        Path sources = Path.of("src", "main", "java");
        try (Stream<Path> files = Files.walk(sources)) {
            // config/ fica de fora: la os literais "premium.enabled" etc. sao chaves do
            // config.yml, nao do messages.yml, e dariam falso positivo.
            for (Path file : files
                    .filter(p -> p.toString().endsWith(".java"))
                    .filter(p -> !p.getParent().endsWith("config"))
                    .toList()) {
                Matcher m = KEY_LITERAL.matcher(Files.readString(file, StandardCharsets.UTF_8));
                while (m.find()) {
                    used.add(m.group(1));
                }
            }
        }

        assertTrue(used.size() > 30, "a varredura deveria achar dezenas de chaves; achou " + used.size());
        List<String> missing = new ArrayList<>();
        for (String key : used) {
            if (!defaults.containsKey(key)) {
                missing.add(key);
            }
        }
        assertEquals(List.of(), missing, "chaves usadas no codigo e ausentes do messages.yml");
    }

    @Test
    void todaMensagemDoArquivoPassaPeloMiniMessage() throws IOException {
        Messages messages = new Messages(dir, false, "zeuslogin:versalete");
        Map<String, String> defaults = new HashMap<>();
        YamlConfig.loadResource("messages.yml", Messages.class).flattenInto(defaults);

        for (String key : defaults.keySet()) {
            String plain = PlainTextComponentSerializer.plainText().serialize(messages.get(key));
            assertFalse(plain.isBlank(), key + " ficou vazia depois do MiniMessage");
            assertFalse(plain.contains("mensagem ausente"), key);
        }
    }

    @Test
    void placeholderESubstituido() throws IOException {
        Messages messages = new Messages(dir, false, "zeuslogin:versalete");

        Component c = messages.get("login.locked", Messages.placeholder("minutes", 4));
        String plain = PlainTextComponentSerializer.plainText().serialize(c);

        assertTrue(plain.contains("4 minuto"), plain);
    }

    /** Placeholder unparsed: nick com tag MiniMessage nao vira formatacao. */
    @Test
    void placeholderNaoInterpretaTags() throws IOException {
        Messages messages = new Messages(dir, false, "zeuslogin:versalete");

        Component c = messages.get("admin.not-found", Messages.placeholder("player", "<red>hack"));
        String plain = PlainTextComponentSerializer.plainText().serialize(c);

        assertTrue(plain.contains("<red>hack"), plain);
    }

    @Test
    void chaveInexistenteAvisaEmVezDeQuebrar() throws IOException {
        Messages messages = new Messages(dir, false, "zeuslogin:versalete");
        String plain = PlainTextComponentSerializer.plainText().serialize(messages.get("nao.existe"));
        assertTrue(plain.contains("mensagem ausente"));
    }

    /** messages.yml antigo no disco: chave nova do plugin vem do padrao do jar. */
    @Test
    void arquivoAntigoRecebeChavesNovasDoJar() throws IOException {
        Files.writeString(dir.resolve("messages.yml"), """
                login:
                  success: "<green>Personalizada!"
                """, StandardCharsets.UTF_8);
        Messages messages = new Messages(dir, false, "zeuslogin:versalete");

        assertEquals("Personalizada!",
                PlainTextComponentSerializer.plainText().serialize(messages.get("login.success")));
        assertFalse(PlainTextComponentSerializer.plainText()
                .serialize(messages.get("login.in-progress")).contains("mensagem ausente"));
    }
}
