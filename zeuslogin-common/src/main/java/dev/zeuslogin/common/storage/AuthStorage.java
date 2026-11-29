package dev.zeuslogin.common.storage;

import dev.zeuslogin.common.account.Account;

import java.util.List;
import java.util.Optional;

/**
 * Acesso as contas. TODOS os metodos bloqueiam em I/O - nunca chamar de thread de evento
 * do proxy sem envelopar em EventTask.async / executor proprio.
 */
public interface AuthStorage {

    void initialize() throws StorageException;

    Optional<Account> findByName(String name) throws StorageException;

    /** Insere se nao existir, atualiza se existir. Chave: nick em minusculo. */
    void save(Account account) throws StorageException;

    void updateLastLogin(String lowercaseName, long timestamp, String ip) throws StorageException;

    boolean delete(String lowercaseName) throws StorageException;

    /** Quantas contas foram REGISTRADAS a partir daquele IP (usado pelo anti-bot). */
    int countRegisteredByIp(String ip) throws StorageException;

    List<String> findNamesByIp(String ip) throws StorageException;

    void close();
}
