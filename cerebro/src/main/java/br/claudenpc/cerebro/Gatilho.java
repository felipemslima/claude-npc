package br.claudenpc.cerebro;

import java.util.regex.Pattern;

/** So acorda com a palavra inteira "claude" ou "claud". */
public final class Gatilho {
    private static final Pattern NOME = Pattern.compile("(?iU)\\bclaude?\\b");

    private Gatilho() {}

    public static boolean chamou(String texto) {
        return texto != null && NOME.matcher(texto).find();
    }

    /** Protecao extra: nunca responder a si mesmo. O mod ja nao envia as proprias falas. */
    public static boolean ehDoProprioClaude(String nome, String texto) {
        return "Claude".equalsIgnoreCase(nome) || (texto != null && texto.startsWith("[Claude]"));
    }
}
