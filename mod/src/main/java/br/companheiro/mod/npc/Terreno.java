package br.companheiro.mod.npc;

import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.phys.BlockHitResult;

/**
 * Antes de colocar um bloco ou mexer num bau, pergunta o mesmo que o jogo perguntaria a um clique:
 * protecao do spawn e o UseBlockCallback, onde mods de terreno recusam. Vale para o NPC e para quem
 * pediu; se um dos dois nao pode, nao e feito.
 */
final class Terreno {
    private Terreno() {}

    static boolean podeUsar(ServerLevel mundo, ServerPlayer quem, NpcJogador npc, BlockPos pos) {
        return pode(mundo, npc, pos) && (quem == null || quem == npc || pode(mundo, quem, pos));
    }

    private static boolean pode(ServerLevel mundo, ServerPlayer p, BlockPos pos) {
        return mundo.mayInteract(p, pos) && UseBlockCallback.EVENT.invoker().interact(p, mundo,
                InteractionHand.MAIN_HAND, new BlockHitResult(pos.getCenter(), Direction.UP, pos, false))
                == InteractionResult.PASS;
    }
}
