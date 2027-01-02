package br.companheiro.mod.cobblemon;

import net.minecraft.world.phys.Vec3;
import java.util.Locale;
import java.util.Set;

/** Regras pequenas e puras da IA, separadas da API do Cobblemon para poderem ser testadas. */
final class PoliticaDeCaptura {
    static final double LIMIAR_TROCA = 0.28;
    private static final Set<String> STATUS_NAO_LETAIS = Set.of("growl", "tail-whip", "leer", "sand-attack",
            "charm", "scary-face", "cotton-spore", "feather-dance", "baby-doll-eyes", "string-shot",
            "screech", "fake-tears", "metal-sound", "sweet-scent", "play-nice", "tearful-look");
    private static final Set<String> STATUS = STATUS_NAO_LETAIS.stream().map(PoliticaDeCaptura::semTracos)
            .collect(java.util.stream.Collectors.toUnmodifiableSet());
    private PoliticaDeCaptura() {}

    static boolean trocar(int hp, int maxHp) {
        return hp > 0 && maxHp > 0 && (double) hp / maxHp <= LIMIAR_TROCA;
    }

    static boolean danoSeguro(double estimativa, int hpAlvo) {
        return estimativa >= 0 && hpAlvo > 1 && estimativa * 6 < hpAlvo;
    }

    static boolean naoCausaDano(double power, String categoria) {
        return power <= 0 && categoria != null && categoria.equalsIgnoreCase("status");
    }

    static boolean statusNaoLetal(String id) {
        return id != null && STATUS.contains(semTracos(id));
    }

    /** O Showdown chama os golpes sem hifen ("tailwhip"). */
    static String semTracos(String id) {
        return id.toLowerCase(Locale.ROOT).replace("-", "");
    }

    static String destino(String pnx, boolean multiAlvo, boolean temAlvos) {
        return multiAlvo || !temAlvos ? null : pnx;
    }

    /** Null means wait: no ball is consumed until a finite position in the NPC's dimension exists. */
    static Vec3 posicaoAlvo(Vec3 posicao, boolean mesmaDimensao) {
        return mesmaDimensao && posicao != null && Double.isFinite(posicao.x)
                && Double.isFinite(posicao.y) && Double.isFinite(posicao.z) ? posicao : null;
    }
}
