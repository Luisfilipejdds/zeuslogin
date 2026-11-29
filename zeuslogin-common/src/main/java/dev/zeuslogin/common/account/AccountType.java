package dev.zeuslogin.common.account;

/**
 * Origem da conta.
 *
 * <p>PREMIUM: dono comprovado pelo handshake criptografado com a Mojang (forceOnlineMode
 * no proxy). Nunca tem senha guardada e entra sozinho.
 *
 * <p>CRACKED: conta pirata criada pelo proprio jogador via /registre. Tem hash de senha.
 *
 * <p>BEDROCK: jogador vindo do Minecraft Bedrock pelo Geyser. Quem garante a identidade
 * dele e a autenticacao Xbox Live feita pelo Geyser antes de chegar aqui, entao tambem
 * nao tem senha e entra sozinho - o mesmo tratamento do PREMIUM, so que por outro
 * caminho. Nunca passa pela checagem da Mojang: o nick dele vem prefixado pelo Floodgate
 * (ex: ".Fulano") e nao existe no cadastro da Mojang.
 */
public enum AccountType {
    CRACKED,
    PREMIUM,
    BEDROCK;

    public static AccountType parse(String raw) {
        if (raw == null) {
            return CRACKED;
        }
        String value = raw.trim();
        if ("PREMIUM".equalsIgnoreCase(value)) {
            return PREMIUM;
        }
        if ("BEDROCK".equalsIgnoreCase(value)) {
            return BEDROCK;
        }
        return CRACKED;
    }
}
