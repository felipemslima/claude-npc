package br.companheiro.mod.npc;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.monster.piglin.Piglin;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/** Quem o NPC pode atacar e como bate. A escolha do alvo e sempre por estas regras. */
public final class Combate {
    public static final double ALCANCE = 3;

    private Combate() {}

    /**
     * So mob hostil do proprio Minecraft. Nunca jogador, bicho com dono ou com nome, nem
     * criatura de outros mods (um Pokemon fica de fora por ai). Os neutros (enderman, piglin)
     * so contam quando ja estao atacando um jogador.
     */
    public static boolean hostil(LivingEntity e) {
        if (!(e instanceof Enemy) || e instanceof Player || !e.isAlive() || e.hasCustomName()) return false;
        if (e instanceof OwnableEntity dono && dono.getOwnerUUID() != null) return false;
        ResourceLocation id = BuiltInRegistries.ENTITY_TYPE.getKey(e.getType());
        if (!id.getNamespace().equals("minecraft")) return false;
        if (e instanceof NeutralMob || e instanceof Piglin) {
            return e instanceof Mob m && m.getTarget() instanceof Player;
        }
        return true;
    }

    /** O NPC so causa dano em quem o combate pode escolher, mesmo sem querer. */
    public static boolean podeFerir(LivingEntity e) {
        return hostil(e) || (e instanceof Enemy && !e.isAlive());
    }

    /** Os hostis (do tipo pedido, ou qualquer um) a ate "raio" do centro. */
    static List<LivingEntity> hostis(NpcJogador corpo, Vec3 centro, double raio, String tipo) {
        AABB area = AABB.ofSize(centro, raio * 2, raio, raio * 2);
        return corpo.level().getEntitiesOfClass(LivingEntity.class, area, e -> hostil(e)
                && e.position().distanceTo(centro) <= raio
                && (tipo == null || BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).getPath().equals(tipo)));
    }

    /** Bate se o golpe ja recarregou. */
    public static void bater(NpcJogador corpo, LivingEntity alvo) {
        if (corpo.getAttackStrengthScale(0.5f) < 1 || !corpo.hasLineOfSight(alvo)) return;
        // com espada, correr evita o golpe em area, que poderia acertar quem esta do lado.
        // Com machado nao: o empurrao extra jogaria o monstro para longe
        corpo.setSprinting(corpo.getMainHandItem().getItem() instanceof SwordItem);
        corpo.attack(alvo);
        corpo.swing(InteractionHand.MAIN_HAND, true);
        corpo.resetAttackStrengthTicker();
        corpo.setSprinting(false);
    }

    /** Pega o machado (ou a espada) que tiver; no criativo, sem nenhum, usa um machado de ferro. */
    public static void armar(NpcJogador corpo) {
        Inventory inv = corpo.getInventory();
        int melhor = -1;
        for (int i = 0; i < inv.items.size(); i++) {
            ItemStack item = inv.items.get(i);
            if (item.getItem() instanceof AxeItem) {
                melhor = i;
                break;
            }
            if (melhor < 0 && item.getItem() instanceof SwordItem) melhor = i;
        }
        if (melhor < 0) {
            if (!corpo.isCreative()) return;
            melhor = inv.getFreeSlot();
            if (melhor < 0) return;
            ItemStack machado = new ItemStack(Items.IRON_AXE);
            net.minecraft.nbt.CompoundTag marca = new net.minecraft.nbt.CompoundTag();
            marca.putBoolean("companheiro:temp", true);
            machado.set(net.minecraft.core.component.DataComponents.CUSTOM_DATA,
                    net.minecraft.world.item.component.CustomData.of(marca));
            inv.items.set(melhor, machado);
        }
        if (!Inventory.isHotbarSlot(melhor)) {
            ItemStack na_mao = inv.items.get(inv.selected);
            inv.items.set(inv.selected, inv.items.get(melhor));
            inv.items.set(melhor, na_mao);
        } else {
            inv.selected = melhor;
        }
    }
}
