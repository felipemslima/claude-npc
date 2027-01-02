package br.companheiro.mod;

import java.util.regex.Pattern;

/** Regras sem Minecraft, para poder testar. */
public final class Regras {
    private static final double LONGE_DEMAIS = 256;

    private static final Pattern CAI_OU_FERE = Pattern.compile("sand|red_sand|gravel|suspicious_.*|.*_concrete_powder|"
            + ".*anvil|dragon_egg|pointed_dripstone|scaffolding|magma_block|cactus|sweet_berry_bush|powder_snow|"
            + "wither_rose|campfire|soul_campfire");

    // no criativo os blocos saem de graca e depois podem ser quebrados: so material comum
    private static final Pattern COMUM = Pattern.compile(".*_(planks|log|wood|stem|hyphae|leaves|wool|terracotta|"
            + "concrete|glass|slab|stairs|fence|wall|bricks|sandstone)|glass|bricks|terracotta|sandstone|torch|"
            + "stone|cobblestone|mossy_cobblestone|smooth_stone|andesite|diorite|granite|polished_(andesite|diorite|"
            + "granite|deepslate|blackstone|tuff|basalt)|deepslate|cobbled_deepslate|dirt|coarse_dirt|grass_block");
    private static final Pattern VALIOSO = Pattern.compile(".*(copper|gold|iron|diamond|emerald|netherite|lapis).*");

    private Regras() {}

    public static boolean caiOuFere(String bloco) {
        return CAI_OU_FERE.matcher(bloco).matches();
    }

    private static final Pattern BLOCO_VALIOSO = Pattern.compile(
            "(raw_)?(copper|gold|iron|diamond|emerald|netherite|lapis|coal|redstone|amethyst)_block|.*_ore|"
            + "ancient_debris|beacon|conduit|ender_chest|dragon_egg");

    /** Nas obras importadas no criativo: o que valeria como minerio nao sai de graca. */
    public static boolean blocoValioso(String bloco) {
        return BLOCO_VALIOSO.matcher(bloco).matches();
    }

    public static boolean liberadoNoCriativo(String bloco) {
        return COMUM.matcher(bloco).matches() && !VALIOSO.matcher(bloco).matches();
    }

    /**
     * Um destino absurdo prenderia a thread do servidor (a busca de caminho desce bloco a bloco).
     * Lanca IllegalArgumentException com o motivo.
     */
    public static void conferirDestino(double x, double y, double z, double deX, double deZ, int chao, int teto) {
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) {
            throw new IllegalArgumentException("coordinates must be numbers");
        }
        if (y < chao || y >= teto) {
            throw new IllegalArgumentException("y must be between " + chao + " and " + (teto - 1));
        }
        if (Math.abs(x - deX) > LONGE_DEMAIS || Math.abs(z - deZ) > LONGE_DEMAIS) {
            throw new IllegalArgumentException("too far: at most " + (int) LONGE_DEMAIS + " blocks away");
        }
    }
}
