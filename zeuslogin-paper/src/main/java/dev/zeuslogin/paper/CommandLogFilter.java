package dev.zeuslogin.paper;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.Filter;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.config.LoggerConfig;
import org.apache.logging.log4j.core.filter.AbstractFilter;
import org.apache.logging.log4j.message.Message;

import java.util.regex.Pattern;

/**
 * Impede que comando com senha va parar no console e no logs/latest.log do backend.
 *
 * <h2>Como a senha chegaria aqui</h2>
 * <p>Os comandos de autenticacao moram no proxy e, em condicao normal, nunca chegam a
 * este servidor. Mas o Velocity tem um limite de comandos por jogador
 * ({@code command-rate-limit}, 50 ms por padrao) e, com
 * {@code forward-commands-if-rate-limited = true} (tambem padrao), o comando que estoura
 * esse limite NAO e executado no proxy: ele e repassado ao backend sem passar por nenhum
 * evento do proxy. Basta um Enter duplo, um macro ou um mod de login automatico.
 *
 * <p>Do lado do Paper, a linha "Fulano issued server command: /login senha" e escrita
 * ANTES do PlayerCommandPreprocessEvent - nenhum listener consegue impedir. Por isso
 * a defesa e no Log4j: a linha e descartada antes de chegar a qualquer appender.
 *
 * <p>O jeito de evitar que o comando chegue aqui e configurar
 * {@code forward-commands-if-rate-limited = false} no velocity.toml (a auditoria do
 * proxy avisa). Este filtro e a rede de seguranca para quando isso nao foi feito.
 */
final class CommandLogFilter extends AbstractFilter {

    /**
     * Todo comando do ZeusLogin que pode levar senha nos argumentos, com e sem namespace
     * ("/zeuslogin:login"). Precisa acompanhar os aliases registrados no proxy.
     */
    private static final Pattern SENSITIVE = Pattern.compile(
            "(?i)issued server command: /(?:[a-z0-9_.-]+:)?"
                    + "(?:login|logar|entrar|l|register|registre|registro|registrar|reg"
                    + "|mudarsenha|changepassword|alterarsenha|trocarsenha|zeuslogin|zlogin)"
                    + "(?:\\s|$)");

    private LoggerConfig attachedTo;

    CommandLogFilter() {
        super(Filter.Result.DENY, Filter.Result.NEUTRAL);
    }

    /** true quando a linha de log revelaria argumentos de um comando sensivel. */
    static boolean isSensitive(String line) {
        return line != null && SENSITIVE.matcher(line).find();
    }

    @Override
    public Result filter(LogEvent event) {
        Message message = event == null ? null : event.getMessage();
        if (message == null) {
            return Result.NEUTRAL;
        }
        return isSensitive(message.getFormattedMessage()) ? onMatch : onMismatch;
    }

    /**
     * Pendura o filtro no logger raiz. Todo logger sem configuracao propria - o caso do
     * que escreve "issued server command" - passa por ele antes de qualquer appender.
     */
    void attach() {
        LoggerContext context = (LoggerContext) LogManager.getContext(false);
        LoggerConfig root = context.getConfiguration().getRootLogger();
        root.addFilter(this);
        context.updateLoggers();
        this.attachedTo = root;
    }

    void detach() {
        LoggerConfig root = this.attachedTo;
        if (root == null) {
            return;
        }
        root.removeFilter(this);
        ((LoggerContext) LogManager.getContext(false)).updateLoggers();
        this.attachedTo = null;
    }
}
