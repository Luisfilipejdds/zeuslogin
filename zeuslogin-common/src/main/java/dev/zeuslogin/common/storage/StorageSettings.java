package dev.zeuslogin.common.storage;

import java.nio.file.Path;

/** Configuracao do banco. Uma instancia por boot, imutavel. */
public final class StorageSettings {

    public enum Type {
        SQLITE,
        MYSQL;

        public static Type parse(String raw) {
            if (raw != null && "MYSQL".equalsIgnoreCase(raw.trim())) {
                return MYSQL;
            }
            return SQLITE;
        }
    }

    private final Type type;
    private final Path sqliteFile;
    private final String host;
    private final int port;
    private final String database;
    private final String username;
    private final String password;
    private final int poolSize;
    private final String properties;

    private StorageSettings(Type type, Path sqliteFile, String host, int port, String database,
                            String username, String password, int poolSize, String properties) {
        this.type = type;
        this.sqliteFile = sqliteFile;
        this.host = host;
        this.port = port;
        this.database = database;
        this.username = username;
        this.password = password;
        this.poolSize = poolSize;
        this.properties = properties;
    }

    public static StorageSettings sqlite(Path file) {
        return new StorageSettings(Type.SQLITE, file, null, 0, null, null, null, 1, null);
    }

    public static StorageSettings mysql(String host, int port, String database, String username,
                                        String password, int poolSize, String properties) {
        return new StorageSettings(Type.MYSQL, null, host, port, database, username, password,
                Math.max(1, poolSize), properties);
    }

    public Type getType() {
        return type;
    }

    public Path getSqliteFile() {
        return sqliteFile;
    }

    public int getPoolSize() {
        return type == Type.SQLITE ? 1 : poolSize;
    }

    public String getUsername() {
        return username;
    }

    public String getPassword() {
        return password;
    }

    public String buildJdbcUrl() {
        if (type == Type.SQLITE) {
            return "jdbc:sqlite:" + sqliteFile.toAbsolutePath();
        }
        StringBuilder url = new StringBuilder("jdbc:mysql://")
                .append(host).append(':').append(port).append('/').append(database);
        if (properties != null && !properties.isBlank()) {
            url.append('?').append(properties);
        }
        return url.toString();
    }

    public String getDriverClassName() {
        return type == Type.SQLITE ? "org.sqlite.JDBC" : "com.mysql.cj.jdbc.Driver";
    }
}
