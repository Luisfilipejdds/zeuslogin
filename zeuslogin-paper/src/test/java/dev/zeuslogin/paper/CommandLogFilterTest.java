package dev.zeuslogin.paper;

import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.core.Filter;
import org.apache.logging.log4j.core.impl.Log4jLogEvent;
import org.apache.logging.log4j.message.SimpleMessage;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CommandLogFilterTest {

    /** Formato exato da linha que o Paper escreve. */
    private static String line(String command) {
        return "Fulano issued server command: " + command;
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "/login minhasenha",
            "/LOGIN MinhaSenha",
            "/l minhasenha",
            "/logar minhasenha",
            "/entrar minhasenha",
            "/registre a b",
            "/register a b",
            "/registro a b",
            "/registrar a b",
            "/reg a b",
            "/mudarsenha velha nova",
            "/changepassword velha nova",
            "/alterarsenha velha nova",
            "/trocarsenha velha nova",
            "/zeuslogin resetpassword Fulano nova",
            "/zlogin cracked Fulano inicial",
            "/zeuslogin:login minhasenha",
            "/login"
    })
    void comandoComSenhaEEscondido(String command) {
        assertTrue(CommandLogFilter.isSensitive(line(command)), command);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "/list",
            "/lp user Fulano info",
            "/logout",
            "/loginho",
            "/region define casa",
            "/spawn",
            "/msg Amigo minha senha e login"
    })
    void comandoComumContinuaNoLog(String command) {
        assertFalse(CommandLogFilter.isSensitive(line(command)), command);
    }

    @Test
    void linhaQueNaoEComandoNaoEAfetada() {
        assertFalse(CommandLogFilter.isSensitive("Fulano joined the game"));
        assertFalse(CommandLogFilter.isSensitive("<Fulano> esqueci minha senha do /login"));
        assertFalse(CommandLogFilter.isSensitive(null));
    }

    @Test
    void filtroNegaSoOQueESensivel() {
        CommandLogFilter filter = new CommandLogFilter();

        assertEquals(Filter.Result.DENY, filter.filter(event(line("/login minhasenha"))));
        assertEquals(Filter.Result.NEUTRAL, filter.filter(event(line("/spawn"))));
        assertEquals(Filter.Result.NEUTRAL, filter.filter((org.apache.logging.log4j.core.LogEvent) null));
    }

    private static Log4jLogEvent event(String text) {
        return Log4jLogEvent.newBuilder()
                .setLevel(Level.INFO)
                .setLoggerName("teste")
                .setMessage(new SimpleMessage(text))
                .build();
    }
}
