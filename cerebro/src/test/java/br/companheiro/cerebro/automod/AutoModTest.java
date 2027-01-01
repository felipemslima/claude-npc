package br.companheiro.cerebro.automod;

import br.companheiro.cerebro.Pedido.Papel;
import br.companheiro.cerebro.Cerebro;
import br.companheiro.cerebro.Config;
import br.companheiro.cerebro.Idioma;
import br.companheiro.cerebro.Pedido;
import br.companheiro.cerebro.ferramentas.Computador;
import br.companheiro.cerebro.seguranca.Confirmacao;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Properties;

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

    private static final Pedido TERMINAL = new Pedido("terminal", "", Papel.DONO, true, false, 0);

    private static void rodar(Path onde, String... comando) throws Exception {
        assertEquals(0, new ProcessBuilder(comando).directory(onde.toFile()).inheritIO().start().waitFor());
    }

    /** Um clone, um servidor, um "claude" que faz o que o teste mandar e um "gradlew" que deixa rastro. */
    private static final class Montagem {
        final Path fonte, mods, rastro, claude;
        final Confirmacao confirmacao = new Confirmacao(Duration.ofSeconds(30), Duration.ZERO);
        final AutoMod auto;

        Montagem(Path pasta) throws Exception {
            boolean win = Computador.windows();
            fonte = Files.createDirectories(pasta.resolve("fonte"));
            mods = Files.createDirectories(pasta.resolve("servidor/mods"));
            rastro = pasta.resolve("compilou");
            claude = pasta.resolve(win ? "claude.bat" : "claude.sh");
            Files.writeString(mods.resolve("companheiro-mod-1.0.jar"), "velho");
            Files.writeString(pasta.resolve("servidor/iniciar.bat"), "");
            Files.createDirectories(fonte.resolve("mod/src/main/java"));
            Files.writeString(fonte.resolve("mod/src/main/java/X.java"), "class X {}\n");
            Files.writeString(fonte.resolve(".gitignore"), "ignorado/\nmod/build/\n");
            Files.writeString(fonte.resolve("gradlew.bat"), "@echo off\r\necho ok> \"" + rastro + "\"\r\n"
                    + "mkdir mod\\build\\libs\r\necho novo> mod\\build\\libs\\companheiro-mod-1.0.jar\r\n");
            Files.writeString(fonte.resolve("gradlew"), "echo ok > '" + rastro + "'\nmkdir -p mod/build/libs\n"
                    + "echo novo > mod/build/libs/companheiro-mod-1.0.jar\n");
            Files.createDirectories(fonte.resolve("ignorado"));
            rodar(fonte, "git", "init", "-q");
            rodar(fonte, "git", "add", "-A");
            rodar(fonte, "git", "-c", "user.name=t", "-c", "user.email=t@t", "commit", "-q", "-m", "i");
            Properties p = new Properties();
            p.setProperty("servidor", "servidor");
            p.setProperty("claude", claude.toString());
            p.setProperty("autenticacao", "claude_code");
            p.setProperty("auto_mod", "true");
            p.setProperty("auto_mod_fonte", "fonte");
            p.setProperty("iniciar_servidor", "iniciar.bat");
            auto = new AutoMod(Config.de(p, pasta), confirmacao, new Idioma("pt_br"), null);
        }

        /** Faz o claude falso escrever o arquivo dado (caminho com barras) e devolver um resultado. */
        void claudeEscreve(String arquivo) throws Exception {
            String fim = "{\"type\":\"result\",\"is_error\":false,\"result\":\"ok\"}";
            if (Computador.windows()) {
                Files.writeString(claude, "@echo off\r\necho class X{int v;}> " + arquivo.replace('/', '\\')
                        + "\r\necho " + fim + "\r\n");
            } else {
                Files.writeString(claude, "#!/bin/sh\necho 'class X{int v;}' > " + arquivo + "\necho '" + fim + "'\n");
                claude.toFile().setExecutable(true);
            }
        }
    }

    @Test
    void nadaRodaAntesDoSimMod(@TempDir Path pasta) throws Exception {
        Montagem m = new Montagem(pasta);
        m.claudeEscreve("mod/src/main/java/X.java");
        m.auto.pedir(TERMINAL, "mude X");
        for (int i = 0; i < 600 && !m.confirmacao.responder("terminal", "nada"); i++) {
            if (Files.exists(pasta.resolve("estado/auto-mod/ultima.diff"))) break;
            Thread.sleep(50);
        }
        Thread.sleep(500);
        assertFalse(Files.exists(m.rastro), "compilou antes da aprovacao");
        assertFalse(m.confirmacao.responder("terminal", "sim"), "um sim comum nao aprova mudanca no mod");
        for (int i = 0; i < 200 && !m.confirmacao.responder("terminal", "sim mod"); i++) Thread.sleep(50);
        m.auto.aguardar();
        assertTrue(Files.exists(m.rastro));
        assertTrue(m.auto.pendente());
        // um segundo pedido nao toma o lugar do que espera o reinicio
        Files.delete(m.rastro);
        m.auto.pedir(TERMINAL, "outra");
        m.auto.aguardar();
        assertFalse(Files.exists(m.rastro));
        assertTrue(m.auto.pendente());
    }

    @Test
    void arquivoIgnoradoOuDoGitDerrubaAMudanca(@TempDir Path pasta) throws Exception {
        for (String ruim : new String[]{"ignorado/plantado.txt", ".git/hooks/pre-commit", ".git/info/exclude",
                "build.gradle"}) {
            Montagem m = new Montagem(pasta.resolve("c" + Math.abs(ruim.hashCode())));
            m.claudeEscreve(ruim);
            m.auto.pedir(TERMINAL, "x");
            m.auto.aguardar();
            assertFalse(m.auto.pendente(), ruim);
            assertFalse(Files.exists(m.rastro), ruim);
        }
    }

    @Test
    void trocaInterrompidaNaoEstragaOBackup(@TempDir Path pasta) throws Exception {
        Montagem m = new Montagem(pasta);
        Path jar = m.mods.resolve("companheiro-mod-1.0.jar");
        Path novo = pasta.resolve("estado/auto-mod/pendente/companheiro-mod-1.0.jar");
        Files.createDirectories(novo.getParent());
        Files.writeString(novo, "novo");
        m.auto.guardarPendente(novo, "r");
        m.auto.instalar();
        assertEquals("novo", Files.readString(jar));
        assertTrue(m.auto.interrompido());
        assertThrows(java.io.IOException.class, m.auto::instalar);
        m.auto.voltarAtras();
        assertEquals("velho", Files.readString(jar));
        assertFalse(m.auto.pendente());

        // falha antes da troca: o jar bom fica onde esta, mesmo havendo um backup antigo
        Files.delete(novo);
        m.auto.guardarPendente(novo, "r");
        assertThrows(java.io.IOException.class, m.auto::instalar);
        m.auto.voltarAtras();
        assertEquals("velho", Files.readString(jar));
    }

    @Test
    void controlesNoDiffFicamVisiveis() {
        assertEquals("a<U+202E>b<U+001B>", AutoMod.visivel("a\u202Eb\u001B\r"));
    }

    @Test
    void reconheceOPedidoNoChat() {
        assertEquals("salude quem entra", Cerebro.pedidoDeFuncao("claude, mod: salude quem entra"));
        assertEquals("x", Cerebro.pedidoDeFuncao("Claude mod: x"));
        assertNull(Cerebro.pedidoDeFuncao("claude, me explica o que é um mod: forge ou fabric?"));
        assertNull(Cerebro.pedidoDeFuncao("claude, gosto de mod"));
    }
}
