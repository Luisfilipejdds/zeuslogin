package dev.zeuslogin.velocity.config;

import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Leitor de YAML enxuto com acesso por caminho ("premium.cache.positive-minutes").
 * SafeConstructor: o arquivo e editado pelo dono do servidor, mas nao ha motivo pra
 * habilitar instanciacao de classe arbitraria via YAML.
 */
public final class YamlConfig {

    private final Map<String, Object> root;

    private YamlConfig(Map<String, Object> root) {
        this.root = root == null ? Collections.emptyMap() : root;
    }

    /** Copia o arquivo empacotado no jar para a pasta de dados na primeira execucao. */
    public static YamlConfig loadOrCopy(Path dataDirectory, String resourceName, Class<?> owner) throws IOException {
        Files.createDirectories(dataDirectory);
        Path target = dataDirectory.resolve(resourceName);
        if (!Files.exists(target)) {
            try (InputStream in = owner.getResourceAsStream("/" + resourceName)) {
                if (in == null) {
                    throw new IOException("Recurso " + resourceName + " nao encontrado dentro do jar");
                }
                Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
            }
        }
        try (Reader reader = Files.newBufferedReader(target, StandardCharsets.UTF_8)) {
            return new YamlConfig(newYaml().load(reader));
        }
    }

    /** Le o arquivo empacotado no jar, sem tocar no disco. Usado como valor padrao. */
    public static YamlConfig loadResource(String resourceName, Class<?> owner) throws IOException {
        try (InputStream in = owner.getResourceAsStream("/" + resourceName)) {
            if (in == null) {
                throw new IOException("Recurso " + resourceName + " nao encontrado dentro do jar");
            }
            return new YamlConfig(newYaml().load(new java.io.InputStreamReader(in, StandardCharsets.UTF_8)));
        }
    }

    private static Yaml newYaml() {
        LoaderOptions options = new LoaderOptions();
        options.setAllowDuplicateKeys(false);
        return new Yaml(new SafeConstructor(options));
    }

    @SuppressWarnings("unchecked")
    private Object resolve(String path) {
        Object current = root;
        for (String part : path.split("\\.")) {
            if (!(current instanceof Map<?, ?> map)) {
                return null;
            }
            current = ((Map<String, Object>) map).get(part);
            if (current == null) {
                return null;
            }
        }
        return current;
    }

    public String getString(String path, String def) {
        Object value = resolve(path);
        return value == null ? def : String.valueOf(value);
    }

    public int getInt(String path, int def) {
        Object value = resolve(path);
        if (value instanceof Number number) {
            return number.intValue();
        }
        try {
            return value == null ? def : Integer.parseInt(String.valueOf(value).trim());
        } catch (NumberFormatException ex) {
            return def;
        }
    }

    public long getLong(String path, long def) {
        Object value = resolve(path);
        if (value instanceof Number number) {
            return number.longValue();
        }
        try {
            return value == null ? def : Long.parseLong(String.valueOf(value).trim());
        } catch (NumberFormatException ex) {
            return def;
        }
    }

    public boolean getBoolean(String path, boolean def) {
        Object value = resolve(path);
        if (value instanceof Boolean bool) {
            return bool;
        }
        if (value == null) {
            return def;
        }
        String raw = String.valueOf(value).trim().toLowerCase(Locale.ROOT);
        return raw.equals("true") || raw.equals("yes") || raw.equals("on");
    }

    @SuppressWarnings("unchecked")
    public List<String> getStringList(String path) {
        Object value = resolve(path);
        if (value instanceof List<?> list) {
            return (List<String>) list.stream().map(String::valueOf).toList();
        }
        return List.of();
    }

    /** Achata a arvore inteira em chaves "a.b.c" -> valor. Usado pelo messages.yml. */
    @SuppressWarnings("unchecked")
    public void flattenInto(Map<String, String> target) {
        flatten("", (Map<String, Object>) (Map<?, ?>) root, target);
    }

    @SuppressWarnings("unchecked")
    private static void flatten(String prefix, Map<String, Object> map, Map<String, String> target) {
        for (Map.Entry<String, Object> entry : map.entrySet()) {
            String key = prefix.isEmpty() ? entry.getKey() : prefix + "." + entry.getKey();
            Object value = entry.getValue();
            if (value instanceof Map<?, ?> child) {
                flatten(key, (Map<String, Object>) child, target);
            } else if (value != null) {
                target.put(key, String.valueOf(value));
            }
        }
    }
}
