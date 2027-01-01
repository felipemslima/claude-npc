package br.companheiro.mod.cobblemon;

import br.companheiro.mod.npc.NpcJogador;
import com.cobblemon.mod.common.Cobblemon;
import com.cobblemon.mod.common.CobblemonEntities;
import com.cobblemon.mod.common.api.Priority;
import com.cobblemon.mod.common.api.events.CobblemonEvents;
import com.cobblemon.mod.common.battles.BagItems;
import com.cobblemon.mod.common.api.battles.model.actor.BattleActor;
import com.cobblemon.mod.common.api.pokeball.PokeBalls;
import com.cobblemon.mod.common.api.storage.party.PlayerPartyStore;
import com.cobblemon.mod.common.battles.BattleFormat;
import com.cobblemon.mod.common.battles.BattleRegistry;
import com.cobblemon.mod.common.battles.BattleSide;
import com.cobblemon.mod.common.battles.SuccessfulBattleStart;
import com.cobblemon.mod.common.battles.actor.PlayerBattleActor;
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

import org.slf4j.LoggerFactory;
import com.cobblemon.mod.common.item.battle.BagItemLike;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.List;
import java.util.UUID;

/** Unica classe que toca na API do Cobblemon (1.8, Minecraft 1.21.1). */
public final class CobblemonPokemons implements Pokemons {
    private static final List<String> RAROS = List.of("legendary", "mythical", "ultra_beast", "paradox");
    private static final double ALCANCE_DA_BOLA = 16;
    /** Bolas do NPC no ar e o alvo de cada uma. */
    private final Map<UUID, UUID> alvos = new HashMap<>();
    private final Set<UUID> amistosas = new HashSet<>();
    /** Bolas lancadas com permissao para shiny e raro (raros=true). */
    private final Set<UUID> bolasRaras = new HashSet<>();
    private static final String COPIA = "companheiro_copia";
    /** As copias feitas desde que o servidor ligou; uma marcada fora daqui sobrou de antes. */
    private final Set<UUID> copiasAtuais = new HashSet<>();

    private int capturas;

    @Override
    public String pokedex(ServerLevel mundo, net.minecraft.core.BlockPos onde, String especie, String item) {
        if (especie != null && !especie.isBlank()) return CobblemonDex.especie(especie);
        if (item != null && !item.isBlank()) return CobblemonDex.quemSolta(item);
        return CobblemonDex.aqui(mundo, onde);
    }

    @Override
    public int capturas() {
        return capturas;
    }

    public CobblemonPokemons() {
        CobblemonEvents.POKEMON_CAPTURED.subscribe(Priority.NORMAL, evento -> {
            if (evento.getPlayer() instanceof NpcJogador) capturas++;
        });
        CobblemonEvents.THROWN_POKEBALL_HIT.subscribe(Priority.HIGHEST, evento -> {
            if (!(evento.getPokeBall().getOwner() instanceof NpcJogador)) return;
            try {
                Visto atingido = visto(evento.getPokemon());
                UUID bola = evento.getPokeBall().getUUID();
                boolean eraOAlvo = atingido.entidade().getUUID().equals(alvos.remove(bola));
                boolean raroPermitido = bolasRaras.remove(bola);
                boolean raro = atingido.shiny() || !atingido.raro().isEmpty();
                if (!eraOAlvo || !atingido.selvagem() || raro && !raroPermitido) {
                    evento.cancel(); // bateu em outro no caminho: a bola cai
                    LoggerFactory.getLogger("companheiro").info("NPC ball hit a {} it may not catch; dropped",
                            atingido.especie());
                }
            } catch (LinkageError e) {
                evento.cancel(); // sem como conferir, nao captura
            }
        });
    }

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

    @Override
    public String especie(Entity e) {
        if (!(e instanceof PokemonEntity pokemon)) return "";
        Pokemon dado = pokemon.getPokemon();
        return dado.isWild() ? dado.getSpecies().getName() : "";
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
    private List<BattlePokemon> copias(List<Pokemon> equipe) {
        List<BattlePokemon> lista = new ArrayList<>();
        for (Pokemon p : equipe) {
            BattlePokemon copia = BattlePokemon.Companion.safeCopyOf(p);
            copia.getEffectedPokemon().heal();
            copia.getEffectedPokemon().getPersistentData().putBoolean(COPIA, true);
            copiasAtuais.add(copia.getEffectedPokemon().getUuid());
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
        BattleActor eu = new AtorDoNpc(npc, copias(meus), new RandomBattleAI());
        var inicio = BattleRegistry.startBattle(BattleFormat.Companion.getGEN_9_SINGLES(),
                new BattleSide(jogador), new BattleSide(eu), false);
        if (!(inicio instanceof SuccessfulBattleStart certo)) {
            throw new IllegalStateException("Cobblemon refused to start the battle");
        }
        amistosas.add(certo.getBattle().getBattleId());
        return "friendly battle started (copies of both teams; battle items are blocked, nothing is lost)";
    }

    @Override
    public boolean itemBloqueado(ServerPlayer jogador, ItemStack item) {
        if (amistosas.isEmpty() || item.isEmpty()) return false;
        var batalha = BattleRegistry.getBattleByParticipatingPlayer(jogador);
        // pocoes, eteres e frutas tratam a batalha no proprio uso, fora do registro de itens de bolsa:
        // por isso qualquer item do Cobblemon fica bloqueado
        return batalha != null && amistosas.contains(batalha.getBattleId())
                && (BuiltInRegistries.ITEM.getKey(item.getItem()).getNamespace().equals("cobblemon")
                || item.getItem() instanceof BagItemLike || BagItems.getConvertibleForStack(item) != null);
    }

    @Override
    public String capturar(NpcJogador npc, Visto alvo, boolean raros) {
        if (!(alvo.entidade() instanceof PokemonEntity e) || !e.isAlive()) {
            throw new IllegalStateException("it is gone");
        }
        if (!alvo.selvagem()) throw new IllegalStateException("that Pokemon belongs to someone");
        if (!raros && (alvo.shiny() || !alvo.raro().isEmpty())) {
            throw new IllegalStateException("shiny and rare Pokemon are left for the players");
        }
        if (e.isBattling()) throw new IllegalStateException("it is in a battle");
        if (npc.distanceTo(e) > ALCANCE_DA_BOLA) {
            throw new IllegalStateException("it is " + Math.round(npc.distanceTo(e)) + " blocks away; go closer first");
        }
        PokeBall bola = melhorBola(npc, e.getPokemon());   // gasta a melhor bola para esta situacao
        int vidaAntes = e.getPokemon().getCurrentHealth();
        debilitar(npc, e);
        npc.lookAt(EntityAnchorArgument.Anchor.EYES, e.getEyePosition());
        EmptyPokeBallEntity tiro = new EmptyPokeBallEntity(bola, npc.serverLevel(), npc,
                CobblemonEntities.EMPTY_POKEBALL);
        Vec3 origem = npc.getEyePosition();
        Vec3 ate = e.getBoundingBox().getCenter().subtract(origem);
        tiro.setPos(origem);
        tiro.setOwner(npc);
        // o arco compensa a queda da bola
        tiro.shoot(ate.x, ate.y + ate.horizontalDistance() * 0.08, ate.z, 1.3f, 0);
        alvos.put(tiro.getUUID(), e.getUUID());
        if (raros) bolasRaras.add(tiro.getUUID());
        npc.serverLevel().addFreshEntity(tiro);
        return "wore the " + alvo.especie() + " down (HP " + vidaAntes + " -> " + e.getPokemon().getCurrentHealth() + "/" + e.getPokemon().getMaxHealth()
                + ") and threw a " + bola.getName().getPath() + "; check your team in a few seconds to see if it stayed in";
    }


    /** Fracao da vida maxima em que o NPC deixa o selvagem antes de arremessar (nunca derruba: minimo 1 PS). */
    private static final double VIDA_ALVO = 0.25;

    /** O NPC "ataca" para baixar a vida: golpe visivel e vida reduzida sem nunca derrubar o Pokemon. */
    private static void debilitar(NpcJogador npc, PokemonEntity e) {
        npc.lookAt(EntityAnchorArgument.Anchor.EYES, e.getEyePosition());
        npc.swing(net.minecraft.world.InteractionHand.MAIN_HAND, true);
        com.cobblemon.mod.common.pokemon.Pokemon p = e.getPokemon();
        int alvo = Math.max(1, (int) Math.floor(p.getMaxHealth() * VIDA_ALVO));
        if (p.getCurrentHealth() > alvo) p.setCurrentHealth(alvo);
    }

    /**
     * Escolhe, entre as bolas do inventario (nunca a Master Ball), a de maior multiplicador de captura para
     * ESTE Pokemon agora: usa o proprio modificador de cada bola no Cobblemon (Net contra agua/inseto, Dusk a
     * noite, Repeat se ja tem a especie, Ultra/Great etc.). Em empate fica a primeira. No criativo, sem
     * nenhuma, usa uma Ultra Ball.
     */
    private static PokeBall melhorBola(NpcJogador npc, com.cobblemon.mod.common.pokemon.Pokemon alvo) {
        List<ItemStack> pilhas = npc.getInventory().items;
        int melhor = -1;
        float melhorValor = -1f;
        for (int i = 0; i < pilhas.size(); i++) {
            ItemStack s = pilhas.get(i);
            if (s.isEmpty() || !(s.getItem() instanceof PokeBallItem b)) continue;
            PokeBall tipo = b.getPokeBall();
            if (tipo.getName().getPath().equals("master_ball")) continue;
            float v = pontuacaoDaBola(tipo, npc, alvo);
            if (v > melhorValor) {
                melhorValor = v;
                melhor = i;
            }
        }
        if (melhor < 0) {
            if (npc.isCreative()) {
                PokeBall ultra = PokeBalls.getPokeBall(net.minecraft.resources.ResourceLocation
                        .fromNamespaceAndPath("cobblemon", "ultra_ball"));
                return ultra != null ? ultra : PokeBalls.getPokeBall();
            }
            throw new IllegalStateException("you have no usable Poke Ball (the Master Ball is never used)");
        }
        PokeBall tipo = ((PokeBallItem) pilhas.get(melhor).getItem()).getPokeBall();
        if (!npc.isCreative()) pilhas.get(melhor).shrink(1);
        return tipo;
    }

    private static float pontuacaoDaBola(PokeBall tipo, NpcJogador npc, com.cobblemon.mod.common.pokemon.Pokemon alvo) {
        try {
            var m = tipo.getCatchRateModifier();
            if (String.valueOf(m.behavior(npc, alvo)).toUpperCase().contains("GUARANTEED")) return -1f;
            return m.isValid(npc, alvo) ? m.value(npc, alvo) : 1f;
        } catch (RuntimeException | LinkageError ex) {
            return 1f;   // modificador que nao se deixa consultar: conta como uma bola comum
        }
    }
    /** Gasta a bola comum mais barata do inventario; no criativo, sem nenhuma, uma Poke Ball. */
    private static PokeBall bolaNoInventario(NpcJogador npc) {
        List<ItemStack> pilhas = npc.getInventory().items;
        int i = Pokemons.bolaMaisBarata(pilhas.stream().map(s -> s.getItem() instanceof PokeBallItem b
                ? b.getPokeBall().getName().getPath() : "").toList());
        if (i < 0) {
            if (npc.isCreative()) return PokeBalls.getPokeBall();
            throw new IllegalStateException("you have no Poke, Premier, Great or Ultra Ball");
        }
        PokeBall tipo = ((PokeBallItem) pilhas.get(i).getItem()).getPokeBall();
        if (!npc.isCreative()) pilhas.get(i).shrink(1);
        return tipo;
    }

    @Override
    public String retrato(ServerPlayer jogador) {
        StringBuilder s = new StringBuilder();
        equipeDe(jogador).iterator().forEachRemaining(p ->
                s.append(p.saveToNBT(jogador.registryAccess(), new CompoundTag())).append('\n'));
        return s.toString();
    }

    @Override
    public boolean sobraDeBatalha(Entity e) {
        return e instanceof PokemonEntity p && p.getPokemon().getPersistentData().getBoolean(COPIA)
                && !copiasAtuais.contains(p.getPokemon().getUuid());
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
