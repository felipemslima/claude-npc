package br.companheiro.mod.mixin;

import br.companheiro.mod.npc.NpcJogador;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * No criativo, Inventory.add apaga o que nao cabe. No NPC isso sumia com itens fabricados e apanhados
 * do chao: para ele vale a regra normal (o que nao cabe continua na pilha).
 */
@Mixin(Inventory.class)
public class InventarioDoNpcMixin {
    @Redirect(method = "add(ILnet/minecraft/world/item/ItemStack;)Z",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/player/Player;hasInfiniteMaterials()Z"))
    private boolean companheiro$semApagar(Player jogador) {
        return !(jogador instanceof NpcJogador) && jogador.hasInfiniteMaterials();
    }
}
