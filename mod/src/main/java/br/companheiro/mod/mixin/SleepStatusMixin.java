package br.companheiro.mod.mixin;

import br.companheiro.mod.npc.NpcJogador;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.SleepStatus;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import java.util.List;

/** O NPC nao dorme: nao pode contar, senao ninguem consegue passar a noite. */
@Mixin(SleepStatus.class)
public class SleepStatusMixin {
    @ModifyVariable(method = "update", at = @At("HEAD"), argsOnly = true)
    private List<ServerPlayer> companheiro$semNpc(List<ServerPlayer> jogadores) {
        return jogadores.stream().filter(p -> !(p instanceof NpcJogador)).toList();
    }
}
