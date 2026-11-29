package dev.zeuslogin.velocity.text;

import dev.zeuslogin.velocity.config.YamlConfig;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;

import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/**
 * Todo texto que o jogador ve passa por aqui.
 *
 * <p>Duas responsabilidades: ler o messages.yml (MiniMessage) e aplicar a fonte
 * customizada do servidor no componente inteiro. Texto de console/log NAO passa aqui -
 * fonte customizada em log so atrapalha.
 */
public final class Messages {

    private final Map<String, String> entries = new HashMap<>();
    private final Map<String, String> defaults = new HashMap<>();
    private final MiniMessage miniMessage = MiniMessage.miniMessage();
    private final Key font;

    public Messages(Path dataDirectory, boolean fontEnabled, String fontKey) throws IOException {
        // Os padroes empacotados no jar sao carregados SEMPRE, alem do arquivo do usuario.
        //
        // Sem isso, toda mensagem nova que o plugin ganhasse numa atualizacao apareceria
        // como "<mensagem ausente: ...>" para quem ja tem um messages.yml antigo no disco -
        // e o arquivo so e copiado quando nao existe. O do usuario continua mandando em
        // tudo que ele definiu; o padrao so preenche o que faltar.
        YamlConfig.loadResource("messages.yml", Messages.class).flattenInto(defaults);
        YamlConfig.loadOrCopy(dataDirectory, "messages.yml", Messages.class).flattenInto(entries);
        this.font = fontEnabled ? Key.key(fontKey) : null;
    }

    public Component get(String key, TagResolver... resolvers) {
        String raw = entries.getOrDefault(key, defaults.get(key));
        if (raw == null) {
            return Component.text("<mensagem ausente: " + key + ">");
        }
        Component component = miniMessage.deserialize(raw, resolvers);
        return font == null ? component : component.font(font);
    }

    public boolean has(String key) {
        return entries.containsKey(key) || defaults.containsKey(key);
    }

    public static TagResolver placeholder(String name, String value) {
        return Placeholder.unparsed(name, value);
    }

    public static TagResolver placeholder(String name, int value) {
        return Placeholder.unparsed(name, Integer.toString(value));
    }

    public static TagResolver placeholder(String name, long value) {
        return Placeholder.unparsed(name, Long.toString(value));
    }
}
