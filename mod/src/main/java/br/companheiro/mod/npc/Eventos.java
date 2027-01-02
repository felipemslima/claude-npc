package br.companheiro.mod.npc;

import net.minecraft.world.item.ItemStack;

import java.util.function.BiConsumer;

/** Percebe o que vale avisar. So a mudanca e avisada; o cerebro decide se chama o agente. */
public final class Eventos {
    private float vida = -1;
    private boolean vidaBaixa;
    private boolean cheio;
    private boolean gasta;

    public void tick(NpcJogador c, Trabalho trabalho, BiConsumer<String, String> avisar) {
        if (c == null || c.morreu() || c.tickCount % 20 != 0) return;
        String onde = c.blockPosition().getX() + " " + c.blockPosition().getY() + " " + c.blockPosition().getZ();
        float agora = c.getHealth();
        if (vida >= 0 && agora < vida) avisar.accept("apanhando", "health " + (int) Math.ceil(agora) + " at " + onde);
        vida = agora;
        boolean baixa = agora <= 8;
        if (baixa && !vidaBaixa) avisar.accept("vida_baixa", "health " + (int) Math.ceil(agora) + " at " + onde);
        vidaBaixa = baixa;
        boolean semLugar = c.getInventory().items.stream().noneMatch(ItemStack::isEmpty);
        if (semLugar && !cheio) avisar.accept("inventario_cheio", "no empty slot");
        cheio = semLugar;
        ItemStack mao = c.getMainHandItem();
        boolean acabando = mao.isDamageableItem() && mao.getMaxDamage() - mao.getDamageValue() <= mao.getMaxDamage() / 10;
        if (acabando && !gasta) avisar.accept("ferramenta", mao.getItem().toString() + " is about to break");
        gasta = acabando;
        var diamante = trabalho.diamanteVisto();
        if (diamante != null) {
            avisar.accept("diamante", "diamond ore at " + diamante.getX() + " " + diamante.getY() + " " + diamante.getZ());
        }
    }
}
