package br.companheiro.mod.cobblemon;

import br.companheiro.mod.npc.NpcJogador;
import com.cobblemon.mod.common.Cobblemon;
import com.cobblemon.mod.common.CobblemonEntities;
import com.cobblemon.mod.common.api.Priority;
import com.cobblemon.mod.common.api.events.CobblemonEvents;
import com.cobblemon.mod.common.battles.BagItems;
import com.cobblemon.mod.common.api.battles.model.actor.BattleActor;
import com.cobblemon.mod.common.api.storage.party.PlayerPartyStore;
import com.cobblemon.mod.common.battles.BattleFormat;
import com.cobblemon.mod.common.battles.BattleRegistry;
import com.cobblemon.mod.common.battles.BattleSide;
import com.cobblemon.mod.common.battles.SuccessfulBattleStart;
import com.cobblemon.mod.common.battles.actor.PlayerBattleActor;
import com.cobblemon.mod.common.battles.actor.PokemonBattleActor;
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
    private final Map<UUID, com.cobblemon.mod.common.api.battles.model.PokemonBattle> batalhasAmistosas = new HashMap<>();
    /** Bolas lancadas com permissao para shiny e raro (raros=true). */
    private final Set<UUID> bolasRaras = new HashSet<>();
    private static final String COPIA = "companheiro_copia";
    /** As copias feitas desde que o servidor ligou; uma marcada fora daqui sobrou de antes. */
    private final Set<UUID> copiasAtuais = new HashSet<>();
    private static final class Captura {
        final UUID id;
        final NpcJogador npc;
        final PokemonEntity alvo;
        final com.cobblemon.mod.common.api.battles.model.PokemonBattle batalha;
        final PlayerBattleActor atorNpc;
        final PokemonBattleActor atorSelvagem;
        final int capturasAntes;
        final IADeCaptura ia;
        boolean raid;
        com.cobblemon.mod.common.battles.ShowdownActionRequest pedido;
        boolean bolaLancada;
        boolean respondido;
        int ticksAguardando;
        int escolhasNpc;
        int ticks;
        final Set<UUID> bolas = new HashSet<>();
        ResultadoCaptura resultado = ResultadoCaptura.EM_ANDAMENTO;
        Captura(UUID id, NpcJogador npc, PokemonEntity alvo,
                com.cobblemon.mod.common.api.battles.model.PokemonBattle batalha,
                PlayerBattleActor atorNpc, PokemonBattleActor atorSelvagem, IADeCaptura ia, int capturasAntes) {
            this.id = id; this.npc = npc; this.alvo = alvo; this.batalha = batalha;
            this.atorNpc = atorNpc; this.atorSelvagem = atorSelvagem; this.ia = ia; this.capturasAntes = capturasAntes;
        }
    }
    private final Map<UUID, Captura> capturasAtivas = new HashMap<>();
    private final Map<UUID, ResultadoCaptura> capturasTerminadas = new HashMap<>();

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

    @Override
    public CapturaIniciada iniciarCaptura(NpcJogador npc, Visto visto, boolean raros) {
        if (!(visto.entidade() instanceof PokemonEntity alvo) || !alvo.isAlive()) throw new IllegalStateException("the wild Pokemon is gone");
        if (!visto.selvagem()) throw new IllegalStateException("that Pokemon belongs to someone");
        if (!raros && (visto.shiny() || !visto.raro().isEmpty())) throw new IllegalStateException("shiny and rare Pokemon are left for the players");
        if (RaidDens.chefe(alvo)) throw new IllegalStateException("that is a raid boss; use pokemon_raid from inside the raid");
        if (alvo.isBattling()) throw new IllegalStateException("it is already in a battle");
        if (npc.distanceTo(alvo) > ALCANCE_DA_BOLA) throw new IllegalStateException("walk closer first (within 16 blocks)");
        if (membros(npc).stream().noneMatch(p -> !p.isFainted())) throw new IllegalStateException("your team is down");
        if (bolaReal(npc, false) == null) throw new IllegalStateException("you have no Poke, Premier, Great or Ultra Ball");
        List<BattlePokemon> equipe = equipeDe(npc).toBattleTeam(false, false, null);
        // Ao contrário das batalhas amistosas, o wrapper do selvagem usa o Pokemon real como
        // original e effected: dano, status e captura seguem o ciclo normal do Cobblemon.
        BattlePokemon selvagem = new BattlePokemon(alvo.getPokemon(), alvo.getPokemon(), entity -> kotlin.Unit.INSTANCE);
        var ia = new IADeCaptura();
        var npcAtor = new PlayerBattleActor(npc.getUUID(), equipe);
        var selvagemAtor = new PokemonBattleActor(alvo.getPokemon().getUuid(), selvagem, 16f, new RandomBattleAI());
        var inicio = BattleRegistry.startBattle(BattleFormat.Companion.getGEN_9_SINGLES(),
                new BattleSide(npcAtor), new BattleSide(selvagemAtor), false);
        if (!(inicio instanceof SuccessfulBattleStart certo)) throw new IllegalStateException("Cobblemon refused to start the wild battle");
        // BattleBuilder.pve faz isto no callback de sucesso; o onHit da bola usa getBattle() do selvagem.
        alvo.setBattleId(certo.getBattle().getBattleId());
        Captura c = new Captura(certo.getBattle().getBattleId(), npc, alvo, certo.getBattle(), npcAtor,
                selvagemAtor, ia, capturas);
        capturasAtivas.put(certo.getBattle().getBattleId(), c);
        return new CapturaIniciada(certo.getBattle().getBattleId(), "wild battle started; the NPC will weaken the target and throw real balls");
    }

    @Override public ResultadoCaptura resultadoCaptura(UUID id) {
        Captura c = capturasAtivas.get(id);
        return c == null ? capturasTerminadas.getOrDefault(id, ResultadoCaptura.FALHA) : c.resultado;
    }

    @Override public void cancelarCaptura(UUID id) {
        Captura c = capturasAtivas.remove(id);
        if (c == null) return;
        for (UUID bola : c.bolas) {
            Entity entidade = c.npc.serverLevel().getEntity(bola);
            if (entidade instanceof EmptyPokeBallEntity) entidade.discard();
            alvos.remove(bola); bolasRaras.remove(bola);
        }
        c.resultado = ResultadoCaptura.CANCELADO;
        capturasTerminadas.put(id, c.resultado);
        limparIdBatalha(c);
        BattleRegistry.closeBattle(c.batalha);
    }

    @Override public void tick() {
        for (Captura c : List.copyOf(capturasAtivas.values())) {
            try {
                tickCaptura(c);
            } catch (RuntimeException | LinkageError erro) {
                LoggerFactory.getLogger("companheiro").error("Falha na integração de batalha do Cobblemon; encerrando captura sem derrubar o servidor", erro);
                falhaSegura(c);
            }
        }
    }

    private void tickCaptura(Captura c) {
            if (c.npc.isRemoved() || !c.npc.isAlive()) { encerrar(c, ResultadoCaptura.FALHA); return; }
            if (c.raid) { tickRaid(c); return; }
            if (++c.ticks > 20 * 120 && !c.batalha.getEnded() && c.batalha.getCaptureActions().isEmpty()) {
                encerrar(c, ResultadoCaptura.TEMPO);
                return;
            }
            if (c.batalha.getEnded()) {
                if (capturas > c.capturasAntes) encerrar(c, ResultadoCaptura.CAPTURADO);
                else if (!c.batalha.getCaptureActions().isEmpty()) return;
                else if (!c.alvo.isAlive()) encerrar(c, ResultadoCaptura.FALHA);
                else if (c.atorSelvagem.getPokemon().getEffectedPokemon().isFainted()) encerrar(c, ResultadoCaptura.DESMAIOU);
                else if (membros(c.npc).stream().noneMatch(p -> !p.isFainted())) encerrar(c, ResultadoCaptura.TIME_CAIDO);
                else encerrar(c, ResultadoCaptura.FUGIU);
                return;
            }
            if (membros(c.npc).stream().noneMatch(p -> !p.isFainted())) {
                encerrar(c, ResultadoCaptura.TIME_CAIDO);
                return;
            }
            var pedido = c.atorNpc.getRequest();
            if (pedido == null) return;
            if (pedido != c.pedido) {
                c.pedido = pedido;
                novaVez(c);
            }
            if (!c.atorNpc.getExpectingPassActions().isEmpty()) {
                // forceChoose queues this response for a real client. The NPC has no client,
                // so echo the forced pass through the actor API before checking canFit again.
                c.atorNpc.setActionResponses(List.copyOf(c.atorNpc.getExpectingPassActions()));
                c.respondido = true;
                return;
            }
            // mustChoose, e nao canFitForcedAction: este e falso na troca obrigatoria (o ativo desmaiou)
            if (!c.atorNpc.getMustChoose()) return;
            // o Cobblemon pode pedir outra escolha com o mesmo pedido; podendo responder, e uma vez nova
            if (c.respondido) novaVez(c);
            boolean trocaForcada = pedido.getForceSwitch() != null
                    && pedido.getForceSwitch().stream().anyMatch(Boolean.TRUE::equals);
            boolean ativoPerigoso = c.atorNpc.getActivePokemon().stream()
                    .map(com.cobblemon.mod.common.battles.ActiveBattlePokemon::getBattlePokemon)
                    .filter(java.util.Objects::nonNull)
                    .anyMatch(p -> PoliticaDeCaptura.trocar(p.getHealth(), p.getMaxHealth()));
            // so troca para quem esta inteiro o bastante: com os dois fracos, ficar trocando nunca chega na bola
            boolean reservaDisponivel = c.atorNpc.getPokemonList().stream()
                    .filter(BattlePokemon::canBeSentOut)
                    .filter(p -> !PoliticaDeCaptura.trocar(p.getHealth(), p.getMaxHealth()))
                    .anyMatch(p -> c.atorNpc.getActivePokemon().stream().noneMatch(a -> a.getBattlePokemon() == p));
            if (trocaForcada || ativoPerigoso && reservaDisponivel) {
                responderNpc(c, pedido);
                return;
            }
            if (c.escolhasNpc < 2) {
                responderNpc(c, pedido);
                return;
            }
            c.ticksAguardando++;
            if (!c.atorNpc.canFitForcedAction()) return;
            if (c.bolaLancada) {
                if (c.ticksAguardando >= 60) responderNpc(c, pedido);
                return;
            }
            com.cobblemon.mod.common.battles.ActiveBattlePokemon ativo = null;
            for (var a : c.batalha.getActivePokemon()) {
                if (a.getActor() == c.atorSelvagem && a.hasPokemon()) { ativo = a; break; }
            }
            if (ativo == null) {
                if (c.ticksAguardando >= 60) responderNpc(c, pedido);
                return;
            }
            // Battle positions are often null for NPCs and server-only actors. Aim at the actual
            // loaded wild entity instead; if it is temporarily unavailable, keep waiting and do
            // not consume a ball or mark this turn as thrown.
            if (!c.alvo.isAlive() || c.alvo.isRemoved()) { encerrar(c, ResultadoCaptura.FALHA); return; }
            if (c.alvo.level() != c.npc.level()) {
                if (c.ticksAguardando >= 60) responderNpc(c, pedido);
                return;
            }
            Vec3 destino = PoliticaDeCaptura.posicaoAlvo(c.alvo.position(), c.alvo.level() == c.npc.level());
            if (destino == null) {
                if (c.ticksAguardando >= 60) responderNpc(c, pedido);
                return;
            }
            PokeBall bola = bolaReal(c.npc, false);
            if (bola == null) { encerrar(c, ResultadoCaptura.SEM_BOLAS); return; }
            EmptyPokeBallEntity tiro = new EmptyPokeBallEntity(bola, c.npc.serverLevel(), c.npc,
                    CobblemonEntities.EMPTY_POKEBALL);
            tiro.setPos(c.npc.getEyePosition());
            tiro.setOwner(c.npc);
            Vec3 ate = destino.subtract(c.npc.getEyePosition());
            tiro.shoot(ate.x, ate.y + ate.horizontalDistance() * 0.08, ate.z, 1.3f, 0);
            alvos.put(tiro.getUUID(), c.alvo.getUUID());
            if (c.alvo.getPokemon().getShiny() || c.alvo.getPokemon().getSpecies().getLabels().stream().anyMatch(RAROS::contains)) {
                bolasRaras.add(tiro.getUUID());
            }
            if (!c.npc.serverLevel().addFreshEntity(tiro)) {
                alvos.remove(tiro.getUUID()); bolasRaras.remove(tiro.getUUID());
                encerrar(c, ResultadoCaptura.FALHA); return;
            }
            c.bolas.add(tiro.getUUID());
            bolaReal(c.npc, true);
            c.bolaLancada = true;
            c.ticksAguardando = 0;
            // EmptyPokeBallEntity detecta a batalha no impacto e o Cobblemon anexa o BattleCaptureAction.
    }

    /** Na raid nao ha bola nem cuidado com o alvo: so responder cada vez que o Cobblemon pedir. */
    private void tickRaid(Captura c) {
        if (c.batalha.getEnded()) {
            boolean venceu = false;
            for (BattleActor ator : c.batalha.getWinners()) venceu |= ator == c.atorNpc;
            encerrar(c, venceu ? ResultadoCaptura.VENCEU : ResultadoCaptura.PERDEU);
            return;
        }
        if (++c.ticks > 20 * 600) { encerrar(c, ResultadoCaptura.TEMPO); return; }
        var pedido = c.atorNpc.getRequest();
        if (pedido == null) return;
        if (!c.atorNpc.getExpectingPassActions().isEmpty()) {
            c.atorNpc.setActionResponses(List.copyOf(c.atorNpc.getExpectingPassActions()));
        } else if (c.atorNpc.getMustChoose()) {
            c.respondido = false;
            responderNpc(c, pedido);
        }
    }

    @Override
    public CapturaIniciada desafiarRaid(NpcJogador npc, String qual) {
        PokemonEntity chefe = npc.serverLevel().getEntitiesOfClass(PokemonEntity.class,
                        npc.getBoundingBox().inflate(32), RaidDens::chefe).stream()
                .min(Comparator.comparingDouble(npc::distanceToSqr))
                .orElseThrow(() -> new IllegalStateException("there is no raid boss here; right-click the raid crystal first and be accepted by the host"));
        Pokemon meu = escolher(npc, qual);
        if (BattleRegistry.getBattleByParticipatingPlayer(npc) != null) throw new IllegalStateException("you are already in a battle");
        RaidDens.desafiar(npc, chefe, meu.getUuid());
        var batalha = BattleRegistry.getBattleByParticipatingPlayer(npc);
        if (batalha != null && batalha.getActor(npc.getUUID()) instanceof PlayerBattleActor eu) {
            Captura c = new Captura(batalha.getBattleId(), npc, chefe, batalha, eu, null, new IADeCaptura(true), capturas);
            c.raid = true;
            capturasAtivas.put(c.id, c);
            return new CapturaIniciada(c.id, "raid battle started with " + meu.getSpecies().getName());
        }
        throw new IllegalStateException("the raid mod refused the challenge (not accepted by the host, raid full or over, "
                + "that Pokemon not allowed, or too far from the boss)");
    }

    private static final int ALCANCE_DA_MAQUINA = 8;

    @Override
    public String ginasios(ServerPlayer quem) {
        return GuiaDeGinasios.para(quem);
    }

    @Override
    public String cuidarDoTime(NpcJogador npc, String acao, int vaga, int outra, String nome) {
        var time = equipeDe(npc);
        var pc = Cobblemon.INSTANCE.getStorage().getPC(npc);
        if (acao.equals("pc")) {
            List<String> guardados = new ArrayList<>();
            pc.iterator().forEachRemaining(p -> guardados.add(p.getSpecies().getName() + " level " + p.getLevel()));
            return guardados.isEmpty() ? "your PC box is empty" : String.join(", ",
                    guardados.subList(0, Math.min(60, guardados.size()))) + " (" + guardados.size() + " in total)";
        }
        if (BattleRegistry.getBattleByParticipatingPlayer(npc) != null) throw new IllegalStateException("not during a battle");
        switch (acao) {
            case "heal" -> {
                // como um jogador: so numa maquina de cura
                boolean maquina = net.minecraft.core.BlockPos.betweenClosedStream(
                        npc.blockPosition().offset(-ALCANCE_DA_MAQUINA, -3, -ALCANCE_DA_MAQUINA),
                        npc.blockPosition().offset(ALCANCE_DA_MAQUINA, 3, ALCANCE_DA_MAQUINA))
                        .anyMatch(p -> BuiltInRegistries.BLOCK.getKey(npc.serverLevel().getBlockState(p).getBlock())
                                .toString().equals("cobblemon:healing_machine"));
                if (!maquina) throw new IllegalStateException("walk to a healing machine first (within 8 blocks)");
                time.heal();
                return "team healed";
            }
            case "swap" -> {
                membro(time, vaga);
                if (outra < 1 || outra > 6 || outra == vaga) throw new IllegalStateException("say two different slots from 1 to 6");
                time.swap(vaga - 1, outra - 1);
                return "slots " + vaga + " and " + outra + " swapped";
            }
            case "give" -> {
                Pokemon p = membro(time, vaga);
                String id = nome.contains(":") ? nome : "cobblemon:" + nome;
                for (ItemStack s : npc.getInventory().items) {
                    String deste = BuiltInRegistries.ITEM.getKey(s.getItem()).toString();
                    if (s.isEmpty() || !deste.equals(id) && !deste.equals("minecraft:" + nome)) continue;
                    devolver(npc, p.swapHeldItem(s, true, false));
                    return p.getSpecies().getName() + " now holds " + deste;
                }
                throw new IllegalStateException("you do not have " + nome);
            }
            case "take" -> {
                Pokemon p = membro(time, vaga);
                ItemStack item = p.removeHeldItem();
                if (item.isEmpty()) throw new IllegalStateException(p.getSpecies().getName() + " holds nothing");
                String texto = "took " + BuiltInRegistries.ITEM.getKey(item.getItem()) + " from " + p.getSpecies().getName();
                devolver(npc, item);
                return texto;
            }
            case "to_pc" -> {
                Pokemon p = membro(time, vaga);
                if (membros(npc).size() < 2) throw new IllegalStateException("that is your only Pokemon");
                if (p.getEntity() != null) p.recall();
                if (!time.remove(p)) throw new IllegalStateException("could not take it out of the team");
                if (!pc.add(p)) {
                    time.add(p);
                    throw new IllegalStateException("the PC box is full");
                }
                return p.getSpecies().getName() + " moved to the PC";
            }
            case "from_pc" -> {
                if (membros(npc).size() >= 6) throw new IllegalStateException("the team is full; move one to the PC first");
                Pokemon achado = null;
                var todos = pc.iterator();
                while (todos.hasNext() && achado == null) {
                    Pokemon p = todos.next();
                    if (Pokemons.simples(p.getSpecies().getName()).equals(Pokemons.simples(nome))) achado = p;
                }
                if (achado == null) throw new IllegalStateException("no " + nome + " in your PC");
                if (!pc.remove(achado)) throw new IllegalStateException("could not take it out of the PC");
                if (!time.add(achado)) {
                    pc.add(achado);
                    throw new IllegalStateException("the team is full");
                }
                return achado.getSpecies().getName() + " joined the team";
            }
            default -> throw new IllegalStateException("action must be heal, swap, give, take, pc, to_pc or from_pc");
        }
    }

    private static Pokemon membro(PlayerPartyStore time, int vaga) {
        Pokemon p = vaga >= 1 && vaga <= 6 ? time.get(vaga - 1) : null;
        if (p == null) throw new IllegalStateException("there is no Pokemon in slot " + vaga);
        return p;
    }

    private static void devolver(NpcJogador npc, ItemStack item) {
        if (item.isEmpty()) return;
        br.companheiro.mod.npc.Transferencia.guardar(npc.getInventory(), 36, item);
        if (!item.isEmpty()) npc.drop(item, false);
    }

    private static void responderNpc(Captura c,
            com.cobblemon.mod.common.battles.ShowdownActionRequest pedido) {
        if (c.atorNpc.getRequest() != pedido || !c.atorNpc.getMustChoose()) return;
        var respostas = pedido.iterate(c.atorNpc.getActivePokemon(),
                (ativo, moveset, forceSwitch) -> c.ia.choose(ativo, c.batalha, c.atorNpc.getSide(), moveset, forceSwitch));
        c.atorNpc.setActionResponses(respostas);
        c.respondido = true;
        c.escolhasNpc++;
    }

    private static void novaVez(Captura c) {
        c.bolaLancada = false;
        c.respondido = false;
        c.ticksAguardando = 0;
    }

    private void falhaSegura(Captura c) {
        capturasAtivas.remove(c.id);
        c.resultado = ResultadoCaptura.FALHA;
        capturasTerminadas.put(c.id, c.resultado);
        for (UUID bola : c.bolas) {
            try {
                Entity entidade = c.npc.serverLevel().getEntity(bola);
                if (entidade instanceof EmptyPokeBallEntity) entidade.discard();
            } catch (RuntimeException | LinkageError falhaLimpeza) {
                LoggerFactory.getLogger("companheiro").warn("Falha limpando Pokeball após erro de integração", falhaLimpeza);
            }
            alvos.remove(bola); bolasRaras.remove(bola);
        }
        limparIdBatalha(c);
        while (capturasTerminadas.size() > 128) capturasTerminadas.remove(capturasTerminadas.keySet().iterator().next());
        try { if (!c.batalha.getEnded()) BattleRegistry.closeBattle(c.batalha); }
        catch (RuntimeException | LinkageError erro) {
            LoggerFactory.getLogger("companheiro").warn("Não foi possível fechar a batalha Cobblemon após erro; servidor continua ativo", erro);
        }
    }

    private void encerrar(Captura c, ResultadoCaptura resultado) {
        capturasAtivas.remove(c.id);
        c.resultado = resultado;
        capturasTerminadas.put(c.id, resultado);
        for (UUID bola : c.bolas) { alvos.remove(bola); bolasRaras.remove(bola); }
        limparIdBatalha(c);
        while (capturasTerminadas.size() > 128) capturasTerminadas.remove(capturasTerminadas.keySet().iterator().next());
        if (!c.batalha.getEnded()) BattleRegistry.closeBattle(c.batalha);
    }

    private static void limparIdBatalha(Captura c) {
        if (!c.raid && c.id.equals(c.alvo.getBattleId())) c.alvo.setBattleId(null);
    }

    /** Remove uma bola permitida do inventário do NPC; não cria bola nem altera times alheios. */
    private static PokeBall bolaReal(NpcJogador npc, boolean consumir) {
        List<ItemStack> pilhas = npc.getInventory().items;
        int i = Pokemons.bolaMaisBarata(pilhas.stream().map(s -> s.getItem() instanceof PokeBallItem b
                ? b.getPokeBall().getName().getPath() : "").toList());
        if (i < 0) return null;
        ItemStack stack = pilhas.get(i);
        PokeBall bola = ((PokeBallItem) stack.getItem()).getPokeBall();
        if (consumir) stack.shrink(1);
        return bola;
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
        batalhasAmistosas.put(certo.getBattle().getBattleId(), certo.getBattle());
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
    public String pararBatalhaAmistosa(NpcJogador npc, ServerPlayer quem, boolean dono) {
        var batalha = batalhasAmistosas.values().stream().filter(b -> {
            for (BattleActor ator : b.getActors()) if (ator instanceof AtorDoNpc atorNpc && atorNpc.getEntity() == npc) return true;
            return false;
        }).findFirst().orElse(null);
        if (batalha == null || !amistosas.contains(batalha.getBattleId())) {
            throw new IllegalStateException("the NPC is not in a friendly battle");
        }
        boolean participa = false;
        for (UUID uuid : batalha.getPlayerUUIDs()) if (uuid.equals(quem.getUUID())) { participa = true; break; }
        if (!dono && !participa) {
            throw new IllegalStateException("only the owner or a participant can stop this friendly battle");
        }
        amistosas.remove(batalha.getBattleId());
        batalhasAmistosas.remove(batalha.getBattleId());
        BattleRegistry.closeBattle(batalha);
        return "friendly battle stopped safely";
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
