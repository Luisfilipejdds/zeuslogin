package dev.zeuslogin.common.security;

import java.util.Locale;

/**
 * Regra unica de validacao do segredo compartilhado, usada pelos dois modulos para que
 * proxy e backend nunca discordem sobre o que e um segredo aceitavel.
 *
 * <p>Segredo em branco ou ainda no valor de exemplo NAO e tratado como aviso: e falha
 * de configuracao que desliga a autenticacao inteira, entao os dois lados param
 * (fail-closed) em vez de rodar sem protecao.
 */
public final class SharedSecret {

    public static final int MIN_LENGTH = 16;

    public enum Status {
        OK,
        MISSING,
        PLACEHOLDER,
        TOO_SHORT;

        public boolean usable() {
            return this == OK;
        }
    }

    private SharedSecret() {
    }

    public static Status check(String secret) {
        if (secret == null || secret.isBlank()) {
            return Status.MISSING;
        }
        String normalized = secret.trim().toUpperCase(Locale.ROOT);
        if (normalized.startsWith("TROQUE") || normalized.contains("ALGO-ALEATORIO")
                || normalized.equals("CHANGEME") || normalized.equals("SECRET")) {
            return Status.PLACEHOLDER;
        }
        if (secret.trim().length() < MIN_LENGTH) {
            return Status.TOO_SHORT;
        }
        return Status.OK;
    }

    public static String explain(Status status) {
        return switch (status) {
            case MISSING -> "backend-secret esta vazio";
            case PLACEHOLDER -> "backend-secret ainda esta no valor de exemplo do arquivo";
            case TOO_SHORT -> "backend-secret tem menos de " + MIN_LENGTH + " caracteres";
            case OK -> "ok";
        };
    }
}
