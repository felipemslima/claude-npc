package br.companheiro.cerebro;

import java.util.Locale;
import java.util.Set;

/** Quais comandos de servidor rodam direto e quais pedem o "sim" do dono. */
public final class Comandos {
    // lista do que e inofensivo; qualquer outro (inclusive de mods) pede confirmacao
    private static final Set<String> SEM_CONFIRMACAO = Set.of("time", "weather", "list", "tp", "teleport", "give",
            "say", "msg", "tell", "locate", "seed", "difficulty", "xp", "experience", "effect", "playsound",
            "title", "gamemode");

    private Comandos() {}

    /** Devolve o comando sem a barra. Recusa quebras de linha, controles e o que nao pode. */
    public static String validar(String bruto) {
        String c = textoVisivel(bruto, 500).strip();
        while (c.startsWith("/")) c = c.substring(1).strip();
        if (c.isEmpty()) throw new IllegalArgumentException("empty command");
        String minusculo = c.toLowerCase(Locale.ROOT);
        String raiz = raiz(c);
        if (raiz.equals("stop")) throw new IllegalArgumentException("use restart_server instead of stop");
        if (minusculo.contains("companheiro")) {
            throw new IllegalArgumentException("the companion's own commands cannot be run by the agent");
        }
        return c;
    }

    public static boolean precisaConfirmar(String comando) {
        return !SEM_CONFIRMACAO.contains(raiz(comando));
    }

    private static String raiz(String comando) {
        String r = comando.split("\\s+", 2)[0].toLowerCase(Locale.ROOT);
        return r.startsWith("minecraft:") ? r.substring("minecraft:".length()) : r;
    }

    /** O que se mostra para confirmar tem de ser exatamente o que roda: nada invisivel. */
    public static String textoVisivel(String s, int maximo) {
        if (s == null || s.isBlank()) throw new IllegalArgumentException("empty command");
        if (s.length() > maximo) throw new IllegalArgumentException("command longer than " + maximo + " characters");
        s.codePoints().forEach(cp -> {
            int tipo = Character.getType(cp);
            if (cp == '§' || tipo == Character.CONTROL || tipo == Character.FORMAT
                    || tipo == Character.LINE_SEPARATOR || tipo == Character.PARAGRAPH_SEPARATOR
                    || tipo == Character.UNASSIGNED || tipo == Character.PRIVATE_USE) {
                throw new IllegalArgumentException("command has invisible or line-break characters; use one line");
            }
        });
        return s;
    }
}
