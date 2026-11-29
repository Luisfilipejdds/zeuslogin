package dev.zeuslogin.common.storage;

/** Falha de banco. Sempre tratada como "nao deixa entrar" no caminho de login. */
public class StorageException extends Exception {

    public StorageException(String message, Throwable cause) {
        super(message, cause);
    }

    public StorageException(String message) {
        super(message);
    }
}
