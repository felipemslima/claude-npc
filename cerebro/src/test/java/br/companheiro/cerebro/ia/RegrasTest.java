package br.companheiro.cerebro.ia;

import br.companheiro.cerebro.Texto;
import br.companheiro.cerebro.ferramentas.Gatilho;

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
        List<String> nomes = List.of("claude", "claud");
        for (String s : List.of("claude, oi", "CLAUD onde acho ditto?", "oi Claude!", "e ai claud", "claude.", "claude???", "claude...")) {
            assertTrue(Gatilho.chamou(s, nomes), s);
        }
        for (String s : List.of("claudio chegou", "claudete", "claudee", "xclaude", "nada aqui", "", "Claude-ia e boa",
                "vi no claude.ai", "clauude", "clau, vem", "clauded, para", "claudinho")) {
            assertFalse(Gatilho.chamou(s, nomes), s);
        }
        assertTrue(Gatilho.chamou("oi Zé, tudo?", List.of("zé")));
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
    void falaSemMarkdown() {
        assertEquals("Oi Ana!\nfim", Texto.paraChat("[Claude] Oi **Ana**!\n\n`fim`", "Claude"));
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
