package br.companheiro.mod.blueprint;

import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Traduz o nome de um bloco como o GrabCraft escreve ("Spruce Wood Stairs (East, Normal)", ainda no
 * estilo de antes da 1.13) para o estado da 1.21.1. Classe pura: nao conhece o Minecraft; quem confere se
 * o estado existe e o Projeto.
 */
public final class Nomes {
    /** estado: "minecraft:oak_log[axis=z]"; nota: o que foi aproximado, ou null. */
    public record Bloco(String estado, String nota) {}

    private static final List<String> MADEIRAS = List.of("dark oak", "oak", "spruce", "birch", "jungle", "acacia",
            "mangrove", "cherry", "crimson", "warped", "bamboo");
    private static final List<String> CORES = List.of("light blue", "light gray", "white", "orange", "magenta",
            "yellow", "lime", "pink", "gray", "cyan", "purple", "blue", "brown", "green", "red", "black");

    private static final Map<String, String> SINONIMOS = Map.ofEntries(
            Map.entry("grass", "grass_block"), Map.entry("wood plank", "oak_planks"), Map.entry("wood", "oak_log"),
            Map.entry("stone brick", "stone_bricks"), Map.entry("mossy stone brick", "mossy_stone_bricks"),
            Map.entry("cracked stone brick", "cracked_stone_bricks"),
            Map.entry("chiseled stone brick", "chiseled_stone_bricks"), Map.entry("brick", "bricks"),
            Map.entry("nether brick", "nether_bricks"), Map.entry("moss stone", "mossy_cobblestone"),
            Map.entry("pillar quartz block", "quartz_pillar"), Map.entry("pillar quartz", "quartz_pillar"),
            Map.entry("stone slab", "smooth_stone_slab"), Map.entry("wooden slab", "oak_slab"),
            Map.entry("stone brick slab", "stone_brick_slab"), Map.entry("stone brick stairs", "stone_brick_stairs"),
            Map.entry("fence", "oak_fence"), Map.entry("fence gate", "oak_fence_gate"),
            Map.entry("wooden door", "oak_door"), Map.entry("wooden trapdoor", "oak_trapdoor"),
            Map.entry("wooden button", "oak_button"), Map.entry("wooden pressure plate", "oak_pressure_plate"),
            Map.entry("wall sign", "oak_wall_sign"), Map.entry("sign", "oak_sign"),
            Map.entry("standing sign", "oak_sign"), Map.entry("bed", "red_bed"), Map.entry("leaves", "oak_leaves"),
            Map.entry("tall grass", "short_grass"), Map.entry("enchantment table", "enchanting_table"),
            Map.entry("jack o'lantern", "jack_o_lantern"), Map.entry("melon block", "melon"),
            Map.entry("hay bale", "hay_block"), Map.entry("hardened clay", "terracotta"),
            Map.entry("wooden stairs", "oak_stairs"), Map.entry("stone stairs", "cobblestone_stairs"),
            Map.entry("snow layer", "snow"), Map.entry("vines", "vine"), Map.entry("cobweb", "cobweb"));

    private static final Map<String, String> PLANTAS_ALTAS = Map.of("large fern", "large_fern",
            "double tallgrass", "tall_grass", "sunflower", "sunflower", "lilac", "lilac", "rose bush", "rose_bush",
            "peony", "peony");

    private Nomes() {}

    private static String direcao(String modos) {
        for (String parte : modos.split("[^a-z]+")) {
            if (parte.equals("north") || parte.equals("south") || parte.equals("east") || parte.equals("west")) {
                return parte;
            }
        }
        return null;
    }

    /** null = nao sei que bloco e. */
    public static Bloco traduzir(String nome) {
        String n = nome.strip().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
        int i = n.indexOf('(');
        if (i < 0) i = n.indexOf(',');
        String base = (i < 0 ? n : n.substring(0, i)).strip();
        String modos = i < 0 ? "" : n.substring(i + 1).replace(")", "").strip();
        String nota = null;
        boolean duplo = base.startsWith("double ") && base.endsWith(" slab");
        if (duplo) base = base.substring(7);

        String id = null;
        if (base.equals("flower") && !modos.isEmpty()) {
            String planta = modos.split(",")[0].strip();
            if (PLANTAS_ALTAS.containsKey(planta)) id = PLANTAS_ALTAS.get(planta);
            else id = planta.replace(' ', '_');
        }
        if (id == null) id = SINONIMOS.get(base);
        if (id == null) id = deMadeira(base);
        if (id == null) id = deCor(base);
        if (id == null) id = PLANTAS_ALTAS.get(base);
        if (id == null) id = base.replace(' ', '_').replace("'", "");
        if (!id.matches("[a-z0-9_]+")) return null;
        if (base.equals("bed") || base.equals("wall sign") || base.equals("sign") || base.equals("standing sign")) {
            nota = base + " -> " + id + " (colour or wood not given)";
        }

        String d = direcao(modos);
        String props;
        if (id.equals("torch")) {
            if (d != null) {
                id = "wall_torch";
                props = "facing=" + d;
            } else props = "";
        } else if (id.endsWith("_stairs")) {
            props = "facing=" + (d == null ? "north" : d) + ",half=" + (modos.contains("upside") ? "top" : "bottom");
        } else if (id.endsWith("_slab")) {
            props = "type=" + (duplo || modos.contains("double") ? "double"
                    : modos.contains("upper") || modos.contains("top") ? "top" : "bottom");
        } else if (id.endsWith("_log") || id.endsWith("_stem") && !id.contains("mushroom")
                || id.equals("quartz_pillar") || id.equals("hay_block")) {
            if (modos.contains("bark") && id.endsWith("_log")) {
                id = id.substring(0, id.length() - 4) + "_wood";
            }
            props = "axis=" + (modos.contains("north/south") ? "z" : modos.contains("east/west") ? "x" : "y");
        } else if (id.endsWith("_leaves")) {
            props = "persistent=true";
        } else if (id.endsWith("_trapdoor")) {
            props = "facing=" + (d == null ? "north" : d) + ",half=" + (modos.contains("top") ? "top" : "bottom")
                    + ",open=" + modos.contains("open");
            nota = "trapdoor orientation follows the name literally (check it)";
        } else if (id.endsWith("_door")) {
            boolean cima = modos.contains("upper");
            // a metade de cima so diz a dobradica; a de baixo, a direcao
            props = "half=" + (cima ? "upper" : "lower") + (cima
                    ? ",hinge=" + (modos.contains("right") ? "right" : "left")
                    : ",facing=" + (d == null ? "north" : d) + ",open=" + modos.contains("open"));
        } else if (id.endsWith("_fence_gate")) {
            props = "facing=" + (d == null ? "north" : d) + ",open=" + (modos.contains("open"));
        } else if (id.endsWith("_bed")) {
            props = "facing=" + (d == null ? "north" : d) + ",part=" + (modos.contains("head") ? "head" : "foot");
        } else if (PLANTAS_ALTAS.containsValue(id)) {
            props = "half=" + (modos.contains("upper") ? "upper" : "lower");
        } else if (id.equals("ladder") || id.endsWith("_wall_sign") || id.endsWith("chest") || id.equals("furnace")) {
            props = d == null ? "" : "facing=" + d;
        } else {
            props = "";
        }
        return new Bloco("minecraft:" + id + (props.isEmpty() ? "" : "[" + props + "]"), nota);
    }

    private static String deMadeira(String base) {
        for (String m : MADEIRAS) {
            if (!base.startsWith(m + " ")) continue;
            String resto = base.substring(m.length() + 1);
            String w = m.replace(' ', '_');
            return switch (resto) {
                case "wood plank", "wood planks", "planks", "plank" -> w + "_planks";
                case "wood", "log" -> w + (m.equals("crimson") || m.equals("warped") ? "_stem" : "_log");
                case "wood stairs", "stairs" -> w + "_stairs";
                case "wood slab", "slab" -> w + "_slab";
                case "leaves" -> w + "_leaves";
                case "fence", "wood fence" -> w + "_fence";
                case "fence gate" -> w + "_fence_gate";
                case "door", "foor", "wood door" -> w + "_door";   // "foor": erro de digitacao do site
                case "trapdoor", "wood trapdoor" -> w + "_trapdoor";
                case "sapling" -> w + "_sapling";
                default -> null;
            };
        }
        return null;
    }

    private static String deCor(String base) {
        for (String c : CORES) {
            if (!base.startsWith(c + " ")) continue;
            String resto = base.substring(c.length() + 1);
            String w = c.replace(' ', '_');
            return switch (resto) {
                case "wool" -> w + "_wool";
                case "stained glass" -> w + "_stained_glass";
                case "stained glass pane" -> w + "_stained_glass_pane";
                case "carpet" -> w + "_carpet";
                case "stained clay", "terracotta", "hardened clay" -> w + "_terracotta";
                case "concrete" -> w + "_concrete";
                default -> null;
            };
        }
        return null;
    }
}
