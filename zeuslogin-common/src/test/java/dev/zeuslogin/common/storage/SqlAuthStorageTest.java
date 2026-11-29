package dev.zeuslogin.common.storage;

import dev.zeuslogin.common.account.Account;
import dev.zeuslogin.common.account.AccountType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** SQLite de verdade num arquivo temporario - o mesmo caminho de codigo da producao. */
class SqlAuthStorageTest {

    @TempDir
    Path dir;

    private SqlAuthStorage storage;

    @BeforeEach
    void abrir() throws StorageException {
        storage = new SqlAuthStorage(StorageSettings.sqlite(dir.resolve("accounts.db")));
        storage.initialize();
    }

    @AfterEach
    void fechar() {
        storage.close();
    }

    @Test
    void inicializarDeNovoNaoQuebra() {
        // todo boot roda CREATE TABLE / CREATE INDEX: tem que ser idempotente
        storage.close();
        SqlAuthStorage again = new SqlAuthStorage(StorageSettings.sqlite(dir.resolve("accounts.db")));
        assertDoesNotThrow(again::initialize);
        again.close();
    }

    @Test
    void contaInexistente() throws StorageException {
        assertTrue(storage.findByName("ninguem").isEmpty());
    }

    @Test
    void salvaEleContaPirata() throws StorageException {
        UUID uuid = UUID.randomUUID();
        storage.save(Account.newCracked("Fulano", uuid, "$2a$12$hash", "10.0.0.1"));

        Account read = storage.findByName("Fulano").orElseThrow();
        assertEquals("Fulano", read.getName());
        assertEquals(uuid, read.getUniqueId());
        assertNull(read.getPremiumUniqueId());
        assertEquals(AccountType.CRACKED, read.getType());
        assertEquals("$2a$12$hash", read.getPasswordHash());
        assertEquals("10.0.0.1", read.getRegisteredIp());
    }

    @Test
    void buscaIgnoraMaiusculas() throws StorageException {
        storage.save(Account.newCracked("Fulano", UUID.randomUUID(), "h", "10.0.0.1"));

        assertTrue(storage.findByName("FULANO").isPresent());
        assertTrue(storage.findByName("fulano").isPresent());
    }

    @Test
    void nickComCaixaDiferenteNaoCriaSegundaConta() throws StorageException {
        storage.save(Account.newCracked("Fulano", UUID.randomUUID(), "h1", "10.0.0.1"));
        storage.save(Account.newCracked("FULANO", UUID.randomUUID(), "h2", "10.0.0.2"));

        // mesma chave (nick minusculo): o segundo save ATUALIZA a linha existente
        Account read = storage.findByName("fulano").orElseThrow();
        assertEquals("FULANO", read.getName());
        assertEquals("h2", read.getPasswordHash());
        // ...e o IP de registro continua sendo o do primeiro cadastro
        assertEquals(1, storage.countRegisteredByIp("10.0.0.1"));
        assertEquals(0, storage.countRegisteredByIp("10.0.0.2"));
    }

    @Test
    void atualizarPreservaDataEIpDeRegistro() throws StorageException {
        Account original = Account.newCracked("Fulano", UUID.randomUUID(), "h", "10.0.0.1");
        storage.save(original);
        long registeredAt = storage.findByName("Fulano").orElseThrow().getRegisteredAt();

        UUID premium = UUID.randomUUID();
        Account changed = storage.findByName("Fulano").orElseThrow();
        changed.setType(AccountType.PREMIUM);
        changed.setPremiumUniqueId(premium);
        changed.setUniqueId(premium);
        changed.setPasswordHash(null);
        changed.setLastIp("10.9.9.9");
        storage.save(changed);

        Account read = storage.findByName("Fulano").orElseThrow();
        assertEquals(AccountType.PREMIUM, read.getType());
        assertEquals(premium, read.getPremiumUniqueId());
        assertNull(read.getPasswordHash());
        assertEquals("10.9.9.9", read.getLastIp());
        assertEquals(registeredAt, read.getRegisteredAt());
        assertEquals("10.0.0.1", read.getRegisteredIp());
    }

    @Test
    void atualizaUltimoLogin() throws StorageException {
        storage.save(Account.newCracked("Fulano", UUID.randomUUID(), "h", "10.0.0.1"));

        storage.updateLastLogin("fulano", 123_456L, "10.0.0.7");

        Account read = storage.findByName("Fulano").orElseThrow();
        assertEquals(123_456L, read.getLastLoginAt());
        assertEquals("10.0.0.7", read.getLastIp());
    }

    @Test
    void contaRegistrosPorIp() throws StorageException {
        storage.save(Account.newCracked("A", UUID.randomUUID(), "h", "10.0.0.1"));
        storage.save(Account.newCracked("B", UUID.randomUUID(), "h", "10.0.0.1"));
        storage.save(Account.newCracked("C", UUID.randomUUID(), "h", "10.0.0.2"));

        assertEquals(2, storage.countRegisteredByIp("10.0.0.1"));
        assertEquals(1, storage.countRegisteredByIp("10.0.0.2"));
        assertEquals(0, storage.countRegisteredByIp("10.0.0.3"));
        assertEquals(0, storage.countRegisteredByIp(null));
    }

    @Test
    void altsIncluemRegistroEUltimoIp() throws StorageException {
        storage.save(Account.newCracked("A", UUID.randomUUID(), "h", "10.0.0.1"));
        storage.save(Account.newCracked("B", UUID.randomUUID(), "h", "10.0.0.2"));
        storage.updateLastLogin("b", 1L, "10.0.0.1");

        List<String> names = storage.findNamesByIp("10.0.0.1");
        assertEquals(2, names.size());
        assertTrue(names.contains("A"));
        assertTrue(names.contains("B"));
        assertTrue(storage.findNamesByIp(null).isEmpty());
    }

    @Test
    void remove() throws StorageException {
        storage.save(Account.newCracked("Fulano", UUID.randomUUID(), "h", "10.0.0.1"));

        assertTrue(storage.delete("FULANO"));
        assertTrue(storage.findByName("Fulano").isEmpty());
        assertFalse(storage.delete("fulano"));
    }

    @Test
    void contaBedrockComNickLongoEPrefixo() throws StorageException {
        // Nick de Bedrock vem com prefixo e pode passar de 16 caracteres.
        String bedrockName = ".GamertagBemComprida1";
        UUID uuid = UUID.randomUUID();
        storage.save(Account.newBedrock(bedrockName, uuid, "10.0.0.1"));

        Optional<Account> read = storage.findByName(bedrockName);
        assertTrue(read.isPresent());
        assertEquals(AccountType.BEDROCK, read.get().getType());
        assertEquals(bedrockName, read.get().getName());
        assertNull(read.get().getPasswordHash());
    }
}
