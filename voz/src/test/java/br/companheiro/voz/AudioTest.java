package br.companheiro.voz;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class AudioTest {
    @Test
    void silencioECliqueNaoViramPedido() {
        assertFalse(Audio.temFala(new byte[Audio.TAXA * 2]));
        byte[] curto = new byte[1000];
        Arrays.fill(curto, (byte) 60);
        assertFalse(Audio.temFala(curto));
        byte[] alto = new byte[Audio.TAXA * 2];
        Arrays.fill(alto, (byte) 60);
        assertTrue(Audio.temFala(alto));
        assertEquals("", Audio.limpar(" [Música]  (risos) "));
        assertEquals("", Audio.limpar("Obrigado por assistir!"));
        assertEquals("obrigado pela ajuda", Audio.limpar("obrigado pela ajuda\n"));
        assertEquals("me segue", Audio.limpar(" me\nsegue [BLANK_AUDIO] "));
        assertEquals(1999, Audio.limpar("a ".repeat(1000)).length());   // nada e cortado
        assertEquals("um dois", Audio.cortar("um dois tres", 9));
        assertEquals("um dois tres", Audio.cortar("um dois tres", 300));
    }

    /** Fala longa de verdade (VOZ_LONGO = um wav 16 kHz): o fim tem de chegar, e uma vez so. */
    @Test
    void falaLongaChegaInteira() throws Exception {
        String pasta = System.getenv("VOZ_PASTA");
        String longo = System.getenv("VOZ_LONGO");
        assumeTrue(pasta != null && longo != null, "sem whisper ou sem audio longo");
        byte[] arquivo = Files.readAllBytes(Path.of(longo));
        byte[] pcm = Arrays.copyOfRange(arquivo, 44, arquivo.length);
        String texto = new Transcritor(Path.of(pasta), "pt", 4, true, "Pare. Claude, Pikachu.").transcrever(pcm);
        System.out.println("VOZ longo " + Audio.segundos(pcm) + "s " + texto.length() + " letras: " + texto);
        assertTrue(texto.toLowerCase().contains("abacaxi"), texto);
        assertTrue(texto.length() > Audio.segundos(pcm) * 8, texto);
    }

    @Test
    void modeloCarregadoRespondeRapidoENaoSobraProcesso() throws Exception {
        String pasta = System.getenv("VOZ_PASTA");
        String longo = System.getenv("VOZ_LONGO");
        assumeTrue(pasta != null && longo != null, "sem whisper ou sem audio longo");
        byte[] arquivo = Files.readAllBytes(Path.of(longo));
        byte[] pcm = Arrays.copyOfRange(arquivo, 44, arquivo.length);
        byte[] curto = Arrays.copyOfRange(pcm, 0, Audio.TAXA * 2 * 7);
        Transcritor t = new Transcritor(Path.of(pasta), "pt", 4, true, "Pare. Claude, Pikachu.");
        t.opcoes(System.getenv().getOrDefault("VOZ_MODELO", ""), true);
        long antes = System.currentTimeMillis();
        t.transcrever(curto);
        System.out.println("VOZ servidor primeira " + (System.currentTimeMillis() - antes) + "ms");
        long pid = t.pidDoServidor();
        assertTrue(pid > 0, "o whisper-server tem de estar em uso");
        antes = System.currentTimeMillis();
        String seguinte = t.transcrever(curto);
        System.out.println("VOZ servidor seguinte " + (System.currentTimeMillis() - antes) + "ms: " + seguinte);
        String inteiro = t.transcrever(pcm);
        assertTrue(inteiro.toLowerCase().contains("abacaxi"), inteiro);
        assertEquals(pid, t.pidDoServidor(), "o mesmo processo atende");
        t.fechar();
        var morto = ProcessHandle.of(pid);
        if (morto.isPresent()) morto.get().onExit().get(5, java.util.concurrent.TimeUnit.SECONDS);
    }

    /** Ponta a ponta com o whisper de verdade, quando VOZ_PASTA e VOZ_WAVS estao definidas. */
    @Test
    void transcreveFalaSintetizada() throws Exception {
        String pasta = System.getenv("VOZ_PASTA");
        String wavs = System.getenv("VOZ_WAVS");
        assumeTrue(pasta != null && wavs != null, "sem whisper instalado");
        Transcritor t = new Transcritor(Path.of(pasta), "pt", 4, true, "Pare. Pare. Siga-me. Pikachu, Charizard.");
        assertTrue(t.instalado());
        for (String nome : new String[]{"a", "b", "c", "d", "e"}) {
            byte[] arquivo = Files.readAllBytes(Path.of(wavs, nome + ".wav"));
            int dados = 12;
            while (!new String(arquivo, dados, 4).equals("data")) {
                dados += 8 + (arquivo[dados + 4] & 0xff) + ((arquivo[dados + 5] & 0xff) << 8);
            }
            byte[] pcm = Arrays.copyOfRange(arquivo, dados + 8, arquivo.length);
            assertTrue(Audio.temFala(pcm), nome);
            long antes = System.currentTimeMillis();
            String texto = t.transcrever(pcm);
            System.out.println("VOZ " + nome + " " + (System.currentTimeMillis() - antes) + "ms: " + texto);
            assertFalse(texto.isEmpty(), nome);
        }
    }
}
