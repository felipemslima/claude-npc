package br.companheiro.mod.trabalho;

import br.companheiro.mod.npc.Combate;
import br.companheiro.mod.npc.NpcJogador;
import br.companheiro.mod.npc.Terreno;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.player.Player;

import java.util.Comparator;
import java.util.Locale;

/**
 * Escolhe a criatura de um pedido de entity_interact, entity_attack ou mount (pelo id, ou a mais
 * proxima de um tipo) e recusa o que nunca se toca: jogadores, o proprio NPC, bichos de outras
 * pessoas e criaturas de outros mods (Pokemon). Atacar so vale para o que {@link Combate#hostil} aceita.
 */
public final class Entidades {
    public enum Modo { INTERAGIR, ATACAR, MONTAR }

    public static final double RAIO_PADRAO = 16;
    public static final double RAIO_MAXIMO = 48;

    private Entidades() {}

    /** id ou tipo (um dos dois). raio 0 = padrao. Lanca IllegalArgumentException/IllegalStateException com o motivo. */
    public static Entity escolher(NpcJogador corpo, ServerPlayer quem, Integer id, String tipo, double raio, Modo modo) {
        double r = Math.clamp(raio <= 0 ? RAIO_PADRAO : raio, 1, RAIO_MAXIMO);
        Entity e;
        if (id != null) {
            e = corpo.level().getEntity(id);
            if (e == null) throw new IllegalStateException("there is no creature with id " + id + " here");
            if (e.distanceTo(corpo) > r) throw new IllegalStateException("that creature is more than " + (int) r + " blocks away");
            String motivo = recusa(e, corpo, quem, modo);
            if (motivo != null) throw new IllegalStateException(motivo);
        } else {
            String t = tipo == null ? "" : tipo.strip().toLowerCase(Locale.ROOT).replace("minecraft:", "");
            if (t.isEmpty()) throw new IllegalArgumentException("give a creature id, or a type such as sheep or villager");
            e = corpo.level().getEntitiesOfClass(Entity.class, corpo.getBoundingBox().inflate(r), x ->
                            x.distanceTo(corpo) <= r && tipoDe(x).equals(t) && recusa(x, corpo, quem, modo) == null)
                    .stream().min(Comparator.comparingDouble(corpo::distanceToSqr)).orElse(null);
            if (e == null) throw new IllegalStateException("no " + t + " within " + (int) r + " blocks that I may "
                    + (modo == Modo.ATACAR ? "attack" : modo == Modo.MONTAR ? "ride" : "touch"));
        }
        return e;
    }

    private static String tipoDe(Entity e) {
        return BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).getPath();
    }

    /** Por que esta criatura nao pode ser alvo, ou null se pode. */
    public static String recusa(Entity e, NpcJogador corpo, ServerPlayer quem, Modo modo) {
        if (e == corpo || e instanceof Player) return "I never do that to players";
        if (!e.isAlive()) return "that creature is gone";
        ResourceLocation id = BuiltInRegistries.ENTITY_TYPE.getKey(e.getType());
        if (!id.getNamespace().equals("minecraft")) return "I only touch vanilla Minecraft creatures, not mod ones";
        if (modo == Modo.ATACAR) {
            if (!(e instanceof LivingEntity vivo) || !Combate.hostil(vivo)) return "I only attack hostile monsters";
        } else if (e instanceof OwnableEntity dono && dono.getOwnerUUID() != null
                && (quem == null || !dono.getOwnerUUID().equals(quem.getUUID()))) {
            return "that animal belongs to someone else";
        }
        if (!Terreno.podeEntidade(corpo.serverLevel(), quem, corpo, e, modo == Modo.ATACAR)) return "that is protected here";
        return null;
    }
}
