package br.companheiro.mod.cobblemon;

import br.companheiro.mod.npc.NpcJogador;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.UUID;

/**
 * Integracao opcional com o Cobblemon. Nada aqui usa classes dele: a implementacao so e
 * carregada quando o mod esta instalado, entao o companheiro roda sem ele.
 */
public interface Pokemons {
    /** Um Pokemon no mundo. dono: nome do treinador, "" se e selvagem. raro: etiqueta ou "". */
    record Visto(Entity entidade, String especie, int nivel, boolean shiny, String dono, String raro) {
        public boolean selvagem() {
            return dono.isEmpty();
        }
    }

    /** Os Pokemon a ate "raio" do centro, do mais perto para o mais longe. */
    List<Visto> perto(ServerLevel mundo, Vec3 centro, double raio);

    /** A equipe do NPC, um Pokemon por linha. */
    String equipe(NpcJogador npc);

    String soltar(NpcJogador npc, String qual);

    String recolher(NpcJogador npc);

    /** Batalha amistosa (com copias) entre quem pediu e a equipe do NPC. */
    String batalhar(NpcJogador npc, ServerPlayer adversario);

    /** Arremessa uma pokebola num selvagem comum. */
    String capturar(NpcJogador npc, Visto alvo);

    boolean ehPokemon(Entity e);

    /** O Pokemon pertence a esse jogador. */
    boolean ehDe(Entity e, UUID dono);

    /** Especie (nome em ingles) ou "shiny" ou "rare"; vazio aceita qualquer um. */
    static boolean combina(Visto v, String filtro) {
        if (filtro == null || filtro.isBlank()) return true;
        String f = simples(filtro);
        if (f.equals("shiny")) return v.shiny();
        if (f.equals("rare") || f.equals("raro")) return v.shiny() || !v.raro().isEmpty();
        return simples(v.especie()).equals(f);
    }

    static String simples(String nome) {
        return nome.toLowerCase(java.util.Locale.ROOT).replace("cobblemon:", "").replaceAll("[^a-z0-9]", "");
    }

    /** A implementacao, ou null se o Cobblemon nao esta instalado (ou mudou demais). */
    static Pokemons carregar() {
        if (!FabricLoader.getInstance().isModLoaded("cobblemon")) return null;
        try {
            return (Pokemons) Class.forName("br.companheiro.mod.cobblemon.CobblemonPokemons")
                    .getDeclaredConstructor().newInstance();
        } catch (ReflectiveOperationException | LinkageError e) {
            LoggerFactory.getLogger("companheiro").warn("Cobblemon support disabled: {}", e.toString());
            return null;
        }
    }
}
