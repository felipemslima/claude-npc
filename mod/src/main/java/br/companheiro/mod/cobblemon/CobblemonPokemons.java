package br.companheiro.mod.cobblemon;

import br.companheiro.mod.npc.NpcJogador;
import com.cobblemon.mod.common.Cobblemon;
import com.cobblemon.mod.common.CobblemonEntities;
import com.cobblemon.mod.common.api.battles.model.actor.BattleActor;
import com.cobblemon.mod.common.api.pokeball.PokeBalls;
import com.cobblemon.mod.common.api.storage.party.PlayerPartyStore;
import com.cobblemon.mod.common.battles.BattleFormat;
import com.cobblemon.mod.common.battles.BattleRegistry;
import com.cobblemon.mod.common.battles.BattleSide;
import com.cobblemon.mod.common.battles.SuccessfulBattleStart;
import com.cobblemon.mod.common.battles.actor.PlayerBattleActor;
import com.cobblemon.mod.common.battles.actor.TrainerBattleActor;
import com.cobblemon.mod.common.battles.ai.RandomBattleAI;
import com.cobblemon.mod.common.battles.pokemon.BattlePokemon;
import com.cobblemon.mod.common.entity.pokeball.EmptyPokeBallEntity;
import com.cobblemon.mod.common.entity.pokemon.PokemonEntity;
import com.cobblemon.mod.common.item.PokeBallItem;
import com.cobblemon.mod.common.pokeball.PokeBall;
import com.cobblemon.mod.common.pokemon.Pokemon;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/** Unica classe que toca na API do Cobblemon (1.8, Minecraft 1.21.1). */
public final class CobblemonPokemons implements Pokemons {
    private static final List<String> RAROS = List.of("legendary", "mythical", "ultra_beast", "paradox");
    private static final double ALCANCE_DA_BOLA = 16;

    @Override
    public List<Visto> perto(ServerLevel mundo, Vec3 centro, double raio) {
        AABB area = AABB.ofSize(centro, raio * 2, raio, raio * 2);
        return mundo.getEntitiesOfClass(PokemonEntity.class, area,
                        e -> e.isAlive() && e.position().distanceTo(centro) <= raio).stream()
                .sorted(Comparator.comparingDouble(e -> e.position().distanceToSqr(centro)))
                .map(this::visto)
                .toList();
    }

    private Visto visto(PokemonEntity e) {
        Pokemon p = e.getPokemon();
        String dono = "";
        if (!p.isWild()) {
            ServerPlayer jogador = p.getOwnerPlayer();
            dono = jogador != null ? jogador.getGameProfile().getName() : "a trainer";
        }
        String raro = p.getSpecies().getLabels().stream().filter(RAROS::contains).findFirst().orElse("");
        return new Visto(e, p.getSpecies().getName(), p.getLevel(), p.getShiny(), dono, raro);
    }

    private static PlayerPartyStore equipeDe(ServerPlayer jogador) {
        return Cobblemon.INSTANCE.getStorage().getParty(jogador);
    }

    private static List<Pokemon> membros(ServerPlayer jogador) {
        List<Pokemon> lista = new ArrayList<>();
        equipeDe(jogador).iterator().forEachRemaining(lista::add);
        return lista;
    }

    @Override
    public String equipe(NpcJogador npc) {
        List<Pokemon> lista = membros(npc);
        if (lista.isEmpty()) return "your team is empty";
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < lista.size(); i++) {
            Pokemon p = lista.get(i);
            s.append(i + 1).append(". ").append(p.getSpecies().getName()).append(" level ").append(p.getLevel())
                    .append(p.getShiny() ? " shiny" : "")
                    .append(", hp ").append(p.getCurrentHealth()).append('/').append(p.getMaxHealth())
                    .append(p.getEntity() != null ? ", out" : "").append('\n');
        }
        return s.toString().strip();
    }

    private static Pokemon escolher(ServerPlayer jogador, String qual) {
        for (Pokemon p : membros(jogador)) {
            if (p.isFainted()) continue;
            if (qual == null || qual.isBlank()
                    || Pokemons.simples(p.getSpecies().getName()).equals(Pokemons.simples(qual))) {
                return p;
            }
        }
        throw new IllegalStateException(qual == null || qual.isBlank()
                ? "you have no Pokemon able to come out" : "you have no " + qual + " able to come out");
    }

    @Override
    public String soltar(NpcJogador npc, String qual) {
        Pokemon p = escolher(npc, qual);
        if (p.getEntity() != null) return p.getSpecies().getName() + " is already out";
        Vec3 frente = npc.position().add(Vec3.directionFromRotation(0, npc.getYRot()).scale(2));
        if (p.sendOut(npc.serverLevel(), frente, null, e -> kotlin.Unit.INSTANCE) == null) {
            throw new IllegalStateException("there is no room to send it out here");
        }
        return "sent out " + p.getSpecies().getName();
    }

    @Override
    public String recolher(NpcJogador npc) {
        int n = 0;
        for (Pokemon p : membros(npc)) {
            if (p.getEntity() != null) {
                p.recall();
                n++;
            }
        }
        return n == 0 ? "none of your Pokemon is out" : "recalled " + n;
    }

    /** Copias curadas: a batalha nao mexe na equipe de ninguem. */
    private static List<BattlePokemon> copias(List<Pokemon> equipe) {
        List<BattlePokemon> lista = new ArrayList<>();
        for (Pokemon p : equipe) {
            BattlePokemon copia = BattlePokemon.Companion.safeCopyOf(p);
            copia.getEffectedPokemon().heal();
            lista.add(copia);
        }
        return lista;
    }

    @Override
    public String batalhar(NpcJogador npc, ServerPlayer adversario) {
        List<Pokemon> meus = membros(npc);
        List<Pokemon> dele = membros(adversario);
        if (meus.isEmpty()) throw new IllegalStateException("your team is empty; you cannot battle yet");
        if (dele.isEmpty()) throw new IllegalStateException("that player has no Pokemon");
        if (BattleRegistry.getBattleByParticipatingPlayer(adversario) != null) {
            throw new IllegalStateException("that player is already in a battle");
        }
        BattleActor jogador = new PlayerBattleActor(adversario.getUUID(), copias(dele));
        BattleActor eu = new TrainerBattleActor(npc.getGameProfile().getName(), UUID.randomUUID(),
                copias(meus), new RandomBattleAI());
        var inicio = BattleRegistry.startBattle(BattleFormat.Companion.getGEN_9_SINGLES(),
                new BattleSide(jogador), new BattleSide(eu), false);
        if (!(inicio instanceof SuccessfulBattleStart)) {
            throw new IllegalStateException("Cobblemon refused to start the battle");
        }
        return "friendly battle started (copies of both teams; nothing is lost)";
    }

    @Override
    public String capturar(NpcJogador npc, Visto alvo) {
        if (!(alvo.entidade() instanceof PokemonEntity e) || !e.isAlive()) {
            throw new IllegalStateException("it is gone");
        }
        if (!alvo.selvagem()) throw new IllegalStateException("that Pokemon belongs to someone");
        if (alvo.shiny() || !alvo.raro().isEmpty()) {
            throw new IllegalStateException("shiny and rare Pokemon are left for the players");
        }
        if (e.isBattling()) throw new IllegalStateException("it is in a battle");
        if (npc.distanceTo(e) > ALCANCE_DA_BOLA) {
            throw new IllegalStateException("it is " + Math.round(npc.distanceTo(e)) + " blocks away; go closer first");
        }
        PokeBall bola = bolaNoInventario(npc);
        npc.lookAt(EntityAnchorArgument.Anchor.EYES, e.getEyePosition());
        EmptyPokeBallEntity tiro = new EmptyPokeBallEntity(bola, npc.serverLevel(), npc,
                CobblemonEntities.EMPTY_POKEBALL);
        Vec3 origem = npc.getEyePosition();
        Vec3 ate = e.getBoundingBox().getCenter().subtract(origem);
        tiro.setPos(origem);
        tiro.setOwner(npc);
        // o arco compensa a queda da bola
        tiro.shoot(ate.x, ate.y + ate.horizontalDistance() * 0.08, ate.z, 1.3f, 0);
        npc.serverLevel().addFreshEntity(tiro);
        return "threw a ball at the " + alvo.especie() + "; check your team in a few seconds to see if it stayed in";
    }

    /** Gasta uma bola do inventario; no criativo, sem nenhuma, usa uma Poke Ball comum. */
    private static PokeBall bolaNoInventario(NpcJogador npc) {
        for (ItemStack item : npc.getInventory().items) {
            if (item.getItem() instanceof PokeBallItem bola) {
                PokeBall tipo = bola.getPokeBall();
                if (!npc.isCreative()) item.shrink(1);
                return tipo;
            }
        }
        if (npc.isCreative()) return PokeBalls.getPokeBall();
        throw new IllegalStateException("you have no Poke Ball");
    }

    @Override
    public boolean ehPokemon(Entity e) {
        return e instanceof PokemonEntity;
    }

    @Override
    public boolean ehDe(Entity e, UUID dono) {
        return e instanceof PokemonEntity p && dono.equals(p.getPokemon().getOwnerUUID());
    }
}
