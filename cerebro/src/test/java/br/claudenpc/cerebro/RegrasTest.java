package br.claudenpc.cerebro;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

class RegrasTest {
    @Test
    void gatilhoSoPalavraInteira() {
        for (String s : List.of("claude, oi", "CLAUD onde acho ditto?", "oi Claude!", "e ai claud")) {
            assertTrue(Gatilho.chamou(s), s);
        }
        for (String s : List.of("claudio chegou", "claudete", "claudee", "xclaude", "nada aqui", "")) {
            assertFalse(Gatilho.chamou(s), s);
        }
    }

    @Test
    void naoRespondeASiMesmo() {
        assertTrue(Gatilho.ehDoProprioClaude("Claude", "claude"));
        assertTrue(Gatilho.ehDoProprioClaude("Outro", "[Claude] oi claude"));
        assertFalse(Gatilho.ehDoProprioClaude("Ana", "claude oi"));
    }

    @Test
    void limitePorJogador() {
        AtomicLong agora = new AtomicLong();
        Limite l = new Limite(2, Duration.ofSeconds(60), Duration.ofSeconds(5), agora::get);
        assertTrue(l.permitir("a"));
        assertFalse(l.permitir("a"), "rapido demais");
        assertTrue(l.permitir("b"), "outro jogador nao e afetado");
        agora.set(6_000);
        assertTrue(l.permitir("a"));
        agora.set(20_000);
        assertFalse(l.permitir("a"), "estourou a janela");
        agora.set(60_000);
        assertTrue(l.permitir("a"));
    }

    @Test
    void separaNotasDaFala() {
        Resposta r = Resposta.de("[Claude] Oi **Ana**!\nNOTA: Ana gosta de Eevee\n- NOTA: mora na praia\n`fim`");
        assertEquals("Oi Ana!\nfim", r.fala());
        assertEquals(List.of("Ana gosta de Eevee", "mora na praia"), r.notas());
    }

    @Test
    void memoriaAceitaArquivosDoAgenteAntigoERespeitaLimites(@TempDir Path pasta) throws IOException {
        Files.writeString(pasta.resolve("agente-sessao.txt"), "\uFEFFc507e72c-1111-4222-8333-444455556666\r\n");
        Files.write(pasta.resolve("agente-notas.md"), "Ana é Aninha".getBytes(Charset.forName("windows-1252")));
        Memoria m = new Memoria(pasta);
        assertEquals("c507e72c-1111-4222-8333-444455556666", m.sessao());
        assertEquals("Ana é Aninha", m.notas());

        for (int i = 0; i < 400; i++) m.registrar("linha " + i);
        assertEquals(Memoria.MAXIMO_HISTORICO, m.ultimas(1000).size());
        assertEquals("linha 399", m.ultimas(1).get(0));

        for (int i = 0; i < 200; i++) m.anotar("nota numero " + i + " " + "x".repeat(50));
        assertTrue(m.notas().length() <= Memoria.MAXIMO_NOTAS);
        assertTrue(m.notas().contains("nota numero 199"));

        m.descartarSessao();
        assertNull(m.sessao());
        assertTrue(Files.exists(pasta.resolve("agente-sessao.txt.bak")));
    }
}
