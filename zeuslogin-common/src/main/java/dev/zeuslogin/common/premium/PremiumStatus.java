package dev.zeuslogin.common.premium;

/**
 * Resultado da consulta "esse nick pertence a uma conta original?".
 *
 * <p>UNKNOWN e diferente de NOT_PREMIUM de proposito: se a API da Mojang caiu ou nos
 * limitou por rate limit, tratar como "nao e premium" abriria exatamente o buraco que o
 * plugin existe pra fechar (pirata registrando o nick de um original durante a queda).
 */
public enum PremiumStatus {
    PREMIUM,
    NOT_PREMIUM,
    UNKNOWN
}
