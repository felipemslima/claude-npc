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

    /** So consulta, nao muda nada. Pedido por voz de qualquer outro comando espera um "sim" digitado. */
    public static boolean soLeitura(String comando) {
        String[] p = comando.strip().split("\\s+");
        String raiz = raiz(comando);
        if (SO_LEITURA.contains(raiz)) return true;
        return switch (raiz) {
            case "time" -> p.length >= 2 && p[1].equals("query");
            case "data" -> p.length >= 2 && p[1].equals("get");
            case "difficulty" -> p.length == 1;
            default -> false;
        };
    }

    /** Limite do jogo para fill e clone, em blocos por comando. */
    static final long LIMITE_DE_BLOCOS = 32_768;

    /**
     * Ensaio: nao executa nada. Devolve o comando normalizado, se passa em {@link #validar} e, para
     * fill/setblock/clone/kill/tp, o alcance calculado so com as coordenadas escritas.
     */
    public static String simular(String bruto) {
        String c;
        try {
            c = validar(bruto);
        } catch (IllegalArgumentException e) {
            return "dry run: nothing was run\nvalid: no (" + e.getMessage() + ")";
        }
        StringBuilder s = new StringBuilder("dry run: nothing was run\ncommand: /").append(c)
                .append("\nvalid: yes\nneeds confirmation: ").append(precisaConfirmar(c, null) ? "yes" : "no");
        String alcance = alcance(c);
        if (alcance != null) s.append('\n').append(alcance);
        return s.toString();
    }

    private static String alcance(String comando) {
        String[] p = comando.strip().split("\\s+");
        switch (raiz(comando)) {
            case "fill": {
                if (p.length < 8) return "reach: incomplete fill (needs x1 y1 z1 x2 y2 z2 block)";
                Long v = volume(p, 1);
                String modo = p.length > 8 ? p[8] : "replace";
                if (v == null) return "reach: fill of unknown size (relative and absolute coordinates mixed, or ^ used); block " + p[7] + ", mode " + modo;
                return "reach: fill " + eixos(p, 1) + " = " + v + " blocks with " + p[7] + ", mode " + modo
                        + (v > LIMITE_DE_BLOCOS ? "; the game refuses more than " + LIMITE_DE_BLOCOS + " blocks, so this would fail" : "");
            }
            case "clone": {
                if (p.length < 10 || p[1].equals("from")) return "reach: clone variant not analysed";
                Long v = volume(p, 1);
                if (v == null) return "reach: clone of unknown size (relative and absolute coordinates mixed, or ^ used)";
                return "reach: clone " + eixos(p, 1) + " = " + v + " blocks to " + p[7] + " " + p[8] + " " + p[9]
                        + (v > LIMITE_DE_BLOCOS ? "; the game refuses more than " + LIMITE_DE_BLOCOS + " blocks, so this would fail" : "");
            }
            case "setblock":
                return p.length < 5 ? "reach: incomplete setblock (needs x y z block)"
                        : "reach: 1 block at " + p[1] + " " + p[2] + " " + p[3] + " becomes " + p[4]
                        + (p.length > 5 ? ", mode " + p[5] : "");
            case "kill":
                return p.length < 2 ? "reach: kills whoever runs the command"
                        : "reach: kills " + alvo(String.join(" ", java.util.Arrays.copyOfRange(p, 1, p.length)));
            case "tp", "teleport":
                return teleporte(p);
            default:
                return null;
        }
    }

    private static String teleporte(String[] p) {
        int n = p.length - 1;
        if (n < 1) return "reach: incomplete tp";
        if (n == 1) return "reach: moves whoever runs it to " + alvo(p[1]);
        if (n == 2) return "reach: moves " + alvo(p[1]) + " to " + alvo(p[2]);
        if (n == 3) return "reach: moves whoever runs it to " + p[1] + " " + p[2] + " " + p[3];
        return "reach: moves " + alvo(p[1]) + " to " + p[2] + " " + p[3] + " " + p[4];
    }

    /** Em palavras, quem um alvo (seletor ou nome) atinge. */
    static String alvo(String t) {
        String s = t.strip();
        String filtros = s.contains("[") ? s.substring(s.indexOf('[')) : "";
        String base = filtros.isEmpty() ? s : s.substring(0, s.indexOf('['));
        String com = filtros.isEmpty() ? " with no filter" : " filtered by " + filtros;
        return switch (base) {
            case "@e" -> filtros.isEmpty() ? "ALL loaded entities (mobs, animals, villagers, items and players)" : "every entity" + com;
            case "@a" -> "every online player" + com;
            case "@p" -> "the nearest player" + com;
            case "@r" -> "one random player" + com;
            case "@s" -> "the command's executor";
            case "@n" -> "the nearest entity" + com;
            default -> base.startsWith("@") ? "selector " + s : "the player or entity named " + s;
        };
    }

    /** "5 x 3 x 2" das tres medidas, ou "?" nas que nao da para calcular. */
    private static String eixos(String[] p, int i) {
        StringBuilder s = new StringBuilder();
        for (int k = 0; k < 3; k++) {
            Long l = lado(p[i + k], p[i + 3 + k]);
            s.append(k > 0 ? " x " : "").append(l == null ? "?" : l);
        }
        return s.toString();
    }

    private static Long volume(String[] p, int i) {
        long v = 1;
        for (int k = 0; k < 3; k++) {
            Long l = lado(p[i + k], p[i + 3 + k]);
            if (l == null) return null;
            v *= l;
        }
        return v;
    }

    /** Quantos blocos de um canto ao outro, contando os dois; null se nao se sabe (misto ou ^). */
    static Long lado(String a, String b) {
        boolean ra = a.startsWith("~");
        boolean rb = b.startsWith("~");
        if (a.startsWith("^") || b.startsWith("^") || ra != rb) return null;
        try {
            double x = a.equals("~") ? 0 : Double.parseDouble(ra ? a.substring(1) : a);
            double y = b.equals("~") ? 0 : Double.parseDouble(rb ? b.substring(1) : b);
            if (!Double.isFinite(x) || !Double.isFinite(y)) return null;
            return (long) Math.abs(Math.floor(x) - Math.floor(y)) + 1;
        } catch (NumberFormatException e) {
            return null;
        }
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
