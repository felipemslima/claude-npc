package br.companheiro.mod.npc;

import net.minecraft.core.component.DataComponents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

import java.util.Comparator;
import java.util.Set;

/** No modo sobrevivencia: come quando tem fome, foge quando esta mal e volta onde morreu. */
public final class Sobrevivencia {
    private static final Set<Item> FAZEM_MAL = Set.of(Items.SPIDER_EYE, Items.PUFFERFISH, Items.POISONOUS_POTATO,
            Items.CHORUS_FRUIT, Items.ROTTEN_FLESH, Items.CHICKEN, Items.SUSPICIOUS_STEW);
    private static final int FOME_PARA_COMER = 14;
    private static final float POUCA_VIDA = 6;
    private static final double PERIGO = 10;
    private static final double VOLTA_MAXIMA = 96;

    private int desdeFuga = 1000;
    private Vec3 morte;
    private String dimensaoDaMorte;
    private boolean voltar;

    /** Comeca a comer. Lanca IllegalStateException dizendo por que nao. */
    public void comer(NpcJogador corpo) {
        if (corpo.isUsingItem()) return;
        if (corpo.isCreative() || !corpo.getFoodData().needsFood()) throw new IllegalStateException("I am not hungry");
        Inventory inv = corpo.getInventory();
        for (int i = 0; i < inv.items.size(); i++) {
            ItemStack s = inv.items.get(i);
            if (!s.has(DataComponents.FOOD) || FAZEM_MAL.contains(s.getItem())) continue;
            if (!Inventory.isHotbarSlot(i)) {
                inv.items.set(i, inv.items.get(inv.selected));
                inv.items.set(inv.selected, s);
            } else {
                inv.selected = i;
            }
            corpo.startUsingItem(InteractionHand.MAIN_HAND);
            return;
        }
        throw new IllegalStateException("I have no food");
    }

    public void morreu(NpcJogador corpo) {
        morte = corpo.position();
        dimensaoDaMorte = corpo.level().dimension().location().toString();
        voltar = !corpo.isCreative();
    }

    /** "x y z" do ultimo lugar onde morreu, ou null. */
    public String ultimaMorte() {
        return morte == null ? null : Math.round(morte.x) + " " + Math.round(morte.y) + " " + Math.round(morte.z);
    }

    public Movimento.Fim tick(NpcJogador corpo, Movimento movimento, Trabalho trabalho) {
        if (corpo == null || corpo.morreu() || corpo.isCreative() || corpo.isSpectator()) return null;
        if (voltar) {
            voltar = false;
            // volta para pegar o que caiu, se nao for longe demais
            if (dimensaoDaMorte.equals(corpo.level().dimension().location().toString())
                    && corpo.position().distanceTo(morte) <= VOLTA_MAXIMA) {
                movimento.irAte(morte, 0.8);
            }
            return null;
        }
        if (++desdeFuga > 100 && corpo.getHealth() < POUCA_VIDA) {
            LivingEntity perigo = Combate.hostis(corpo, corpo.position(), PERIGO, null).stream()
                    .min(Comparator.comparingDouble(corpo::distanceToSqr)).orElse(null);
            if (perigo != null) {
                desdeFuga = 0;
                Movimento.Fim trabalhoInterrompido = trabalho.parar(corpo);
                Vec3 longe = corpo.position().subtract(perigo.position()).multiply(1, 0, 1);
                if (longe.lengthSqr() < 0.01) longe = new Vec3(1, 0, 0);
                movimento.irAte(corpo.position().add(longe.normalize().scale(16)), 1.5);
                return trabalhoInterrompido;
            }
        }
        if (corpo.getFoodData().getFoodLevel() <= FOME_PARA_COMER && !corpo.isUsingItem()
                && corpo.tickCount % 20 == 0) {
            try {
                comer(corpo);
            } catch (IllegalStateException semComida) {
                // sem comida: segue a vida
            }
        }
        return null;
    }

}
