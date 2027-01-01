package br.companheiro.mod.cobblemon;

import com.cobblemon.mod.common.battles.BattleFormat;
import com.cobblemon.mod.common.entity.pokemon.PokemonEntity;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

import java.util.UUID;

/**
 * Ponte opcional, por reflexao, com o cobblemonraiddens 0.13.5. O desafio ao chefe chama o mesmo
 * handler que o pacote do cliente chamaria, entao todas as conferencias do mod de raids continuam
 * valendo: ter sido aceito na raid, limite de jogadores, Pokemon proibido, distancia.
 */
final class RaidDens {
    private static final String BASE = "com.necro.raid.dens.common.";

    private RaidDens() {}

    static boolean chefe(Entity e) {
        try {
            Class<?> acesso = Class.forName(BASE + "util.IRaidAccessor");
            return e instanceof PokemonEntity && acesso.isInstance(e)
                    && (Boolean) acesso.getMethod("crd_isRaidBoss").invoke(e);
        } catch (ReflectiveOperationException | LinkageError erro) {
            return false;
        }
    }

    static void desafiar(ServerPlayer npc, PokemonEntity chefe, UUID pokemon) {
        try {
            Class<?> pacote = Class.forName(BASE + "network.packets.RaidChallengePacket");
            Object p = pacote.getConstructor(int.class, UUID.class, BattleFormat.class)
                    .newInstance(chefe.getId(), pokemon, BattleFormat.Companion.getGEN_9_SINGLES());
            pacote.getMethod("handleServer", ServerPlayer.class).invoke(p, npc);
        } catch (ReflectiveOperationException | LinkageError erro) {
            throw new IllegalStateException("this version of the raid mod does not work with the NPC");
        }
    }
}
