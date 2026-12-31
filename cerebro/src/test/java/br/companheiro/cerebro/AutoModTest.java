package br.companheiro.cerebro;

import br.companheiro.cerebro.Pedido.Papel;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AutoModTest {
    @Test
    void soOTerminalOuODonoComContaConferida() {
        assertTrue(AutoMod.pode(new Pedido("terminal", "", Papel.DONO, true, false, 0)));
        assertTrue(AutoMod.pode(new Pedido("d", "u", Papel.DONO, false, true, 0)));
        assertFalse(AutoMod.pode(new Pedido("d", "u", Papel.DONO, false, false, 0)));
        assertFalse(AutoMod.pode(new Pedido("a", "u", Papel.AMIGO, false, true, 0)));
        assertFalse(AutoMod.pode(new Pedido("j", "u", Papel.JOGADOR, false, true, 0)));
    }

    @Test
    void soMudaOCodigoDoModForaDaPonte() {
        assertTrue(AutoMod.permitido("mod/src/main/java/br/companheiro/mod/Ola.java"));
        assertTrue(AutoMod.permitido("mod/src/main/resources/fabric.mod.json"));
        for (String ruim : new String[]{"mod/build.gradle", "build.gradle", "gradlew.bat", "buildSrc/A.java",
                "mod/src/test/java/A.java", "cerebro/src/main/java/A.java", ".gitignore",
                "mod/src/main/resources/x.jar", "mod/src/main/resources/META-INF/services/x",
                "mod/src/main/java/br/companheiro/mod/bridge/Ponte.java", "mod/src/main/java/../../build.gradle"}) {
            assertFalse(AutoMod.permitido(ruim), ruim);
        }
    }

    @Test
    void reconheceOPedidoNoChat() {
        assertEquals("salude quem entra", Cerebro.pedidoDeFuncao("claude, mod: salude quem entra"));
        assertEquals("x", Cerebro.pedidoDeFuncao("Claude mod: x"));
        assertNull(Cerebro.pedidoDeFuncao("claude, me explica o que é um mod: forge ou fabric?"));
        assertNull(Cerebro.pedidoDeFuncao("claude, gosto de mod"));
    }
}
