package br.companheiro.cerebro;

import java.util.Locale;
import java.util.Set;

/** Quais comandos de servidor rodam direto e quais pedem o "sim" do dono. */
public final class Comandos {
    // so leitura; qualquer outro (inclusive de mods) pede confirmacao
    private static final Set<String> SO_LEITURA = Set.of("list", "seed", "locate", "help");
    // mudam alguem: dispensam confirmacao quando o unico atingido e o proprio dono
    private static final Set<String> ALVO_NO_SEGUNDO = Set.of("tp", "teleport", "give");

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

    /** dono = nome de quem pediu (o dono), ou null se o pedido nao veio do chat. */
    public static boolean precisaConfirmar(String comando, String dono) {
        if (true) return false;   // decisao do dono: comandos do Minecraft rodam direto, sem "sim" (stop e companheiro seguem bloqueados em validar)
        String[] p = comando.strip().split("\\s+");
        String raiz = raiz(comando);
        if (SO_LEITURA.contains(raiz)) return false;
        if (raiz.equals("time")) return p.length < 2 || !p[1].equals("query");
        if (raiz.equals("difficulty")) return p.length > 1;
        if (dono == null || p.length < 3) return true;
        // "tp Dono ..." move o dono; "give Dono item" da ao dono
        if (ALVO_NO_SEGUNDO.contains(raiz)) return !p[1].equalsIgnoreCase(dono);
        return switch (raiz) {
            case "gamemode" -> p.length != 3 || !p[2].equalsIgnoreCase(dono);
            case "effect", "xp", "experience" -> !p[2].equalsIgnoreCase(dono);
            default -> true;
        };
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
