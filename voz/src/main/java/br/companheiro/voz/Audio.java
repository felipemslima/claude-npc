package br.companheiro.voz;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

/** Contas sobre o audio (16 kHz, 16 bits, mono) e limpeza do que o whisper devolve. */
public final class Audio {
    public static final int TAXA = 16_000;
    private static final int BYTES_POR_SEGUNDO = TAXA * 2;
    /** Abaixo disto (0 a 1) em todos os trechos, ninguem falou. */
    private static final double SILENCIO = 0.01;
    /** O que o whisper costuma inventar quando so ha ruido. */
    private static final Pattern INVENTADO = Pattern.compile("(?iU)^\\W*(obrigad[oa] por assistir|legendas? "
            + "(pela comunidade|por).*|.*amara\\.org.*)?\\W*$");

    private Audio() {}

    public static double segundos(byte[] pcm) {
        return pcm.length / (double) BYTES_POR_SEGUNDO;
    }

    /** Volume de um trecho, de 0 a 1. */
    public static double volume(byte[] pcm, int de, int ate) {
        double soma = 0;
        int n = 0;
        for (int i = de; i + 1 < ate; i += 2, n++) {
            double v = (short) ((pcm[i] & 0xff) | pcm[i + 1] << 8) / 32768.0;
            soma += v * v;
        }
        return n == 0 ? 0 : Math.sqrt(soma / n);
    }

    /** Curto demais ou so silencio: nem vale transcrever. */
    public static boolean temFala(byte[] pcm) {
        if (segundos(pcm) < 0.3) return false;
        int passo = BYTES_POR_SEGUNDO / 10;
        for (int i = 0; i < pcm.length; i += passo) {
            if (volume(pcm, i, Math.min(pcm.length, i + passo)) > SILENCIO) return true;
        }
        return false;
    }

    /** Arquivo WAV so na memoria, para entregar ao whisper pela entrada padrao. */
    public static byte[] wav(byte[] pcm) {
        ByteBuffer b = ByteBuffer.allocate(44 + pcm.length).order(ByteOrder.LITTLE_ENDIAN);
        b.put("RIFF".getBytes(StandardCharsets.US_ASCII)).putInt(36 + pcm.length)
                .put("WAVEfmt ".getBytes(StandardCharsets.US_ASCII)).putInt(16).putShort((short) 1)
                .putShort((short) 1).putInt(TAXA).putInt(BYTES_POR_SEGUNDO).putShort((short) 2).putShort((short) 16)
                .put("data".getBytes(StandardCharsets.US_ASCII)).putInt(pcm.length).put(pcm);
        return b.array();
    }

    /** "" quando nao ha o que mandar. */
    public static String limpar(String saida) {
        String s = saida.replaceAll("\\[[^\\]]*\\]|\\([^)]*\\)|♪", " ").replaceAll("[\\p{Cntrl}§]", " ")
                .replaceAll("\\s+", " ").strip();
        if (INVENTADO.matcher(s).matches()) return "";
        return s;
    }

    /** No maximo "maximo" caracteres, sem partir palavra. */
    public static String cortar(String s, int maximo) {
        if (s.length() <= maximo) return s;
        int corte = s.lastIndexOf(' ', maximo);
        return s.substring(0, corte > 0 ? corte : maximo);
    }
}
