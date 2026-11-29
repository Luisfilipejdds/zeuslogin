package dev.zeuslogin.common.storage;

import dev.zeuslogin.common.account.Account;
import dev.zeuslogin.common.account.AccountType;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

/**
 * Implementacao unica para SQLite e MySQL - o schema usado e o subconjunto que os dois
 * aceitam sem traducao. Onde a sintaxe diverge de verdade (criacao de indice) ha um
 * desvio explicito por dialeto.
 *
 * <p>Escrita usa UPDATE-entao-INSERT em vez de UPSERT justamente para nao ter duas
 * versoes de SQL (ON CONFLICT no SQLite x ON DUPLICATE KEY no MySQL).
 */
public final class SqlAuthStorage implements AuthStorage {

    private static final String TABLE = "zeuslogin_accounts";

    /*
     * Por que VARCHAR(32) e nao 16 no nome: nick de Java cabe em 16, mas jogador de
     * Bedrock chega pelo Floodgate com um prefixo no nick (ex: ".Fulano"), o que passa
     * de 16 e seria truncado - ou recusado, dependendo do modo estrito do MySQL.
     *
     * Atencao: isto so vale para tabela criada do zero. Se a tabela ja existir em MySQL,
     * o CREATE TABLE IF NOT EXISTS nao altera nada e a coluna continua com o tamanho
     * antigo; nesse caso e preciso um ALTER TABLE manual. Em SQLite nao ha o que fazer:
     * ele ignora o tamanho declarado.
     */
    private static final String CREATE_TABLE = """
            CREATE TABLE IF NOT EXISTS %s (
              lowercase_name VARCHAR(32) NOT NULL,
              name           VARCHAR(32) NOT NULL,
              uuid           CHAR(36)    NOT NULL,
              premium_uuid   CHAR(36)             DEFAULT NULL,
              account_type   VARCHAR(8)  NOT NULL,
              password_hash  VARCHAR(80)          DEFAULT NULL,
              registered_at  BIGINT      NOT NULL,
              registered_ip  VARCHAR(45)          DEFAULT NULL,
              last_login_at  BIGINT      NOT NULL,
              last_ip        VARCHAR(45)          DEFAULT NULL,
              PRIMARY KEY (lowercase_name)
            )
            """.formatted(TABLE);

    private static final String SELECT_BY_NAME =
            "SELECT lowercase_name, name, uuid, premium_uuid, account_type, password_hash, "
                    + "registered_at, registered_ip, last_login_at, last_ip FROM " + TABLE
                    + " WHERE lowercase_name = ?";

    private static final String UPDATE_ACCOUNT =
            "UPDATE " + TABLE + " SET name = ?, uuid = ?, premium_uuid = ?, account_type = ?, "
                    + "password_hash = ?, last_login_at = ?, last_ip = ? WHERE lowercase_name = ?";

    private static final String INSERT_ACCOUNT =
            "INSERT INTO " + TABLE + " (lowercase_name, name, uuid, premium_uuid, account_type, "
                    + "password_hash, registered_at, registered_ip, last_login_at, last_ip) "
                    + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";

    private static final String UPDATE_LAST_LOGIN =
            "UPDATE " + TABLE + " SET last_login_at = ?, last_ip = ? WHERE lowercase_name = ?";

    private static final String DELETE_ACCOUNT =
            "DELETE FROM " + TABLE + " WHERE lowercase_name = ?";

    private static final String COUNT_BY_IP =
            "SELECT COUNT(*) FROM " + TABLE + " WHERE registered_ip = ?";

    private static final String NAMES_BY_IP =
            "SELECT name FROM " + TABLE + " WHERE registered_ip = ? OR last_ip = ?";

    private final StorageSettings settings;
    private HikariDataSource dataSource;

    public SqlAuthStorage(StorageSettings settings) {
        this.settings = settings;
    }

    @Override
    public void initialize() throws StorageException {
        HikariConfig config = new HikariConfig();
        config.setPoolName("ZeusLogin-Pool");
        config.setJdbcUrl(settings.buildJdbcUrl());
        // driver explicito: com o Hikari relocado pelo shade, o ServiceLoader nem sempre
        // acha o driver sozinho dentro do jar do plugin.
        config.setDriverClassName(settings.getDriverClassName());
        config.setMaximumPoolSize(settings.getPoolSize());
        config.setMinimumIdle(settings.getType() == StorageSettings.Type.SQLITE ? 1 : 2);
        config.setConnectionTimeout(10_000L);
        config.setMaxLifetime(1_800_000L);
        config.setInitializationFailTimeout(-1);

        if (settings.getType() == StorageSettings.Type.MYSQL) {
            config.setUsername(settings.getUsername());
            config.setPassword(settings.getPassword());
            config.addDataSourceProperty("cachePrepStmts", "true");
            config.addDataSourceProperty("prepStmtCacheSize", "250");
            config.addDataSourceProperty("prepStmtCacheSqlLimit", "2048");
            config.addDataSourceProperty("useServerPrepStmts", "true");
        }

        try {
            this.dataSource = new HikariDataSource(config);
        } catch (RuntimeException ex) {
            throw new StorageException("Nao foi possivel abrir o pool de conexoes", ex);
        }

        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement()) {

            if (settings.getType() == StorageSettings.Type.SQLITE) {
                // WAL evita "database is locked" quando um login escreve enquanto outro le
                statement.execute("PRAGMA journal_mode=WAL");
                statement.execute("PRAGMA busy_timeout=5000");
            }
            statement.execute(CREATE_TABLE);
            createIpIndex(statement);

        } catch (SQLException ex) {
            throw new StorageException("Falha ao preparar o schema do ZeusLogin", ex);
        }
    }

    /** MySQL nao aceita CREATE INDEX IF NOT EXISTS; SQLite aceita. */
    private void createIpIndex(Statement statement) throws SQLException {
        if (settings.getType() == StorageSettings.Type.SQLITE) {
            statement.execute("CREATE INDEX IF NOT EXISTS idx_zeuslogin_registered_ip ON "
                    + TABLE + " (registered_ip)");
            return;
        }
        try {
            statement.execute("CREATE INDEX idx_zeuslogin_registered_ip ON "
                    + TABLE + " (registered_ip)");
        } catch (SQLException ex) {
            // 1061 = ER_DUP_KEYNAME: indice ja existe, roda todo boot, nao e erro
            if (ex.getErrorCode() != 1061) {
                throw ex;
            }
        }
    }

    @Override
    public Optional<Account> findByName(String name) throws StorageException {
        String key = name.toLowerCase(Locale.ROOT);
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(SELECT_BY_NAME)) {
            statement.setString(1, key);
            try (ResultSet rs = statement.executeQuery()) {
                if (!rs.next()) {
                    return Optional.empty();
                }
                return Optional.of(read(rs));
            }
        } catch (SQLException ex) {
            throw new StorageException("Falha ao consultar a conta " + key, ex);
        }
    }

    @Override
    public void save(Account account) throws StorageException {
        try (Connection connection = dataSource.getConnection()) {
            try (PreparedStatement update = connection.prepareStatement(UPDATE_ACCOUNT)) {
                update.setString(1, account.getName());
                update.setString(2, account.getUniqueId().toString());
                update.setString(3, account.getPremiumUniqueId() == null
                        ? null : account.getPremiumUniqueId().toString());
                update.setString(4, account.getType().name());
                update.setString(5, account.getPasswordHash());
                update.setLong(6, account.getLastLoginAt());
                update.setString(7, account.getLastIp());
                update.setString(8, account.getLowercaseName());
                if (update.executeUpdate() > 0) {
                    return;
                }
            }
            try (PreparedStatement insert = connection.prepareStatement(INSERT_ACCOUNT)) {
                insert.setString(1, account.getLowercaseName());
                insert.setString(2, account.getName());
                insert.setString(3, account.getUniqueId().toString());
                insert.setString(4, account.getPremiumUniqueId() == null
                        ? null : account.getPremiumUniqueId().toString());
                insert.setString(5, account.getType().name());
                insert.setString(6, account.getPasswordHash());
                insert.setLong(7, account.getRegisteredAt());
                insert.setString(8, account.getRegisteredIp());
                insert.setLong(9, account.getLastLoginAt());
                insert.setString(10, account.getLastIp());
                insert.executeUpdate();
            }
        } catch (SQLException ex) {
            throw new StorageException("Falha ao salvar a conta " + account.getLowercaseName(), ex);
        }
    }

    @Override
    public void updateLastLogin(String lowercaseName, long timestamp, String ip) throws StorageException {
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(UPDATE_LAST_LOGIN)) {
            statement.setLong(1, timestamp);
            statement.setString(2, ip);
            statement.setString(3, lowercaseName);
            statement.executeUpdate();
        } catch (SQLException ex) {
            throw new StorageException("Falha ao atualizar o ultimo login de " + lowercaseName, ex);
        }
    }

    @Override
    public boolean delete(String lowercaseName) throws StorageException {
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(DELETE_ACCOUNT)) {
            statement.setString(1, lowercaseName.toLowerCase(Locale.ROOT));
            return statement.executeUpdate() > 0;
        } catch (SQLException ex) {
            throw new StorageException("Falha ao remover a conta " + lowercaseName, ex);
        }
    }

    @Override
    public int countRegisteredByIp(String ip) throws StorageException {
        if (ip == null) {
            return 0;
        }
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(COUNT_BY_IP)) {
            statement.setString(1, ip);
            try (ResultSet rs = statement.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        } catch (SQLException ex) {
            throw new StorageException("Falha ao contar contas do IP", ex);
        }
    }

    @Override
    public List<String> findNamesByIp(String ip) throws StorageException {
        List<String> names = new ArrayList<>();
        if (ip == null) {
            return names;
        }
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(NAMES_BY_IP)) {
            statement.setString(1, ip);
            statement.setString(2, ip);
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    names.add(rs.getString(1));
                }
            }
        } catch (SQLException ex) {
            throw new StorageException("Falha ao listar contas do IP", ex);
        }
        return names;
    }

    @Override
    public void close() {
        if (dataSource != null && !dataSource.isClosed()) {
            dataSource.close();
        }
    }

    private static Account read(ResultSet rs) throws SQLException {
        String premiumRaw = rs.getString("premium_uuid");
        return new Account(
                rs.getString("name"),
                UUID.fromString(rs.getString("uuid")),
                premiumRaw == null ? null : UUID.fromString(premiumRaw),
                AccountType.parse(rs.getString("account_type")),
                rs.getString("password_hash"),
                rs.getLong("registered_at"),
                rs.getString("registered_ip"),
                rs.getLong("last_login_at"),
                rs.getString("last_ip"));
    }
}
