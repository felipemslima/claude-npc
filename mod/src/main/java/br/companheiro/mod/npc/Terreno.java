package br.companheiro.mod.npc;

import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.phys.BlockHitResult;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.minecraft.world.entity.Entity;

/**
 * Antes de colocar um bloco ou mexer num bau, pergunta o mesmo que o jogo perguntaria a um clique:
 * protecao do spawn e o UseBlockCallback, onde mods de terreno recusam. Vale para o NPC e para quem
 * pediu; se um dos dois nao pode, nao e feito.
 */
final class Terreno {
    private Terreno() {}

    /** Areas marcadas pelo dono; o Npc troca ao ligar. */
    static Areas areas = new Areas(null);

    static boolean protegida(ServerLevel mundo, BlockPos pos) {
        return areas.protegida(mundo.dimension().location().toString(), pos.getX(), pos.getY(), pos.getZ());
    }

    static boolean liberada(ServerLevel mundo, BlockPos pos) {
        return areas.liberada(mundo.dimension().location().toString(), pos.getX(), pos.getY(), pos.getZ());
    }

    /** Quebrar ou por um bloco: o mesmo que usar, e fora das areas protegidas. */
    static boolean podeAlterar(ServerLevel mundo, ServerPlayer quem, NpcJogador npc, BlockPos pos) {
        return !protegida(mundo, pos) && podeUsar(mundo, quem, npc, pos);
    }

    static boolean podeUsar(ServerLevel mundo, ServerPlayer quem, NpcJogador npc, BlockPos pos) {
        return pode(mundo, npc, pos) && (quem == null || quem == npc || pode(mundo, quem, pos));
    }

    /** Clique direito (ou golpe) numa criatura: os mesmos eventos do Fabric que os mods de protecao ouvem. */
    static boolean podeEntidade(ServerLevel mundo, ServerPlayer quem, NpcJogador npc, Entity alvo, boolean golpe) {
        return podeNela(mundo, npc, alvo, golpe) && (quem == null || quem == npc || podeNela(mundo, quem, alvo, golpe));
    }

    private static boolean podeNela(ServerLevel mundo, ServerPlayer p, Entity alvo, boolean golpe) {
        if (!golpe && !mundo.mayInteract(p, alvo.blockPosition())) return false;
        return (golpe ? AttackEntityCallback.EVENT.invoker().interact(p, mundo, InteractionHand.MAIN_HAND, alvo, null)
                : UseEntityCallback.EVENT.invoker().interact(p, mundo, InteractionHand.MAIN_HAND, alvo, null))
                == InteractionResult.PASS;
    }

    private static boolean pode(ServerLevel mundo, ServerPlayer p, BlockPos pos) {
        return mundo.mayInteract(p, pos) && UseBlockCallback.EVENT.invoker().interact(p, mundo,
                InteractionHand.MAIN_HAND, new BlockHitResult(pos.getCenter(), Direction.UP, pos, false))
                == InteractionResult.PASS;
    }
}
