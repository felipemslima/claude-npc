package br.companheiro.mod.cobblemon;

import com.cobblemon.mod.common.api.battles.model.actor.ActorType;
import com.cobblemon.mod.common.api.battles.model.actor.EntityBackedBattleActor;
import com.cobblemon.mod.common.api.battles.model.ai.BattleAI;
import com.cobblemon.mod.common.battles.actor.TrainerBattleActor;
import com.cobblemon.mod.common.battles.pokemon.BattlePokemon;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.UUID;

/**
 * O lado do NPC numa batalha. O Cobblemon so poe o Pokemon em campo se o dono do lado tem corpo no
 * mundo; sem isso o ativo fica vazio, o NPC nunca joga e a batalha para no primeiro turno.
 */
final class AtorDoNpc extends TrainerBattleActor implements EntityBackedBattleActor<ServerPlayer> {
    private final ServerPlayer corpo;
    private final Vec3 inicio;

    AtorDoNpc(ServerPlayer corpo, List<BattlePokemon> equipe, BattleAI ia) {
        super(corpo.getGameProfile().getName(), UUID.randomUUID(), equipe, ia);
        this.corpo = corpo;
        this.inicio = corpo.position();
    }

    /** Como numa batalha entre jogadores: vencer um "NPC" paga dinheiro em modpacks, e isso viraria fonte sem fim. */
    @Override
    public ActorType getType() {
        return ActorType.PLAYER;
    }

    @Override
    public ServerPlayer getEntity() {
        return corpo;
    }

    @Override
    public Vec3 getInitialPos() {
        return inicio;
    }
}
