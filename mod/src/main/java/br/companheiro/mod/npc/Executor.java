package br.companheiro.mod.npc;

import br.companheiro.mod.Regras;
import br.companheiro.mod.cobblemon.Pokemons;
import br.companheiro.mod.script.Roteiro;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.HoeItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Supplier;
import java.util.function.Predicate;

/**
 * Atende os pedidos de um roteiro, tick a tick. O que o roteiro pode vem de "pode" (move, build,
 * others), que o cerebro calcula para quem mandou rodar; nada do script muda isso. As acoes no mundo
 * passam pelas mesmas regras das ferramentas normais.
 */
public final class Executor {
    public static final int MINUTOS_PADRAO = 10;
    public static final int DISTANCIA_PADRAO = 48;
    public static final int ACOES_PADRAO = 5000;
    private static final int CONSULTAS_MAXIMAS = 100_000;
    /** Por tick: uma acao pesa 2, uma consulta 1, uma busca de blocos 10. Passou disto, continua no proximo. */
    private static final int PESO_POR_TICK = 20;
    private static final long NANOS_POR_TICK = 5_000_000;
    private static final int SAIDA_MAXIMA = 2000;

    /** Algo que leva mais de um tick. Devolve a resposta ao script quando acaba, ou null enquanto nao. */
    private interface Espera {
        Object[] conferir(NpcJogador corpo);
    }

    private final Movimento movimento;
    private final Trabalho trabalho;
    private final Construtor construtor;
    private Pokemons pokemons;
    public static final class Cota {
        private final int maximo;
        private int usadas;
        public Cota(int maximo) { this.maximo = maximo; }
        synchronized void usar() { if (maximo > 0 && ++usadas > maximo) throw new Estourou("aggregate script action limit reached"); }
        synchronized void limpar() { usadas = 0; }
    }
    private Cota cota = new Cota(0);
    private Predicate<String> corpoDisponivel = a -> true;

    private Roteiro roteiro;
    private Set<String> pode;
    private String autor;
    private int tarefa;
    private int duracao;
    private int acoes;
    private int acoesMaximas = ACOES_PADRAO;
    private int minutosMaximos = MINUTOS_PADRAO;
    private int alcance = DISTANCIA_PADRAO;
    private int consultas;

    /** Um limite do roteiro: encerra o script (nao adianta ele tentar de novo). */
    private static final class Estourou extends RuntimeException {
        Estourou(String motivo) {
            super(motivo);
        }
    }

    /** Limites do proximo roteiro; 0 = sem limite, negativo = o padrao. Vem da configuracao do dono. */
    public void limitar(int acoes, int minutos, int distancia) {
        acoesMaximas = acoes < 0 ? ACOES_PADRAO : acoes;
        minutosMaximos = minutos < 0 ? MINUTOS_PADRAO : minutos;
        alcance = distancia < 0 ? DISTANCIA_PADRAO : distancia;
    }

    private boolean longeDemais(double x, double y, double z) {
        return alcance > 0 && (Math.abs(x - origem.getX()) > alcance || Math.abs(y - origem.getY()) > alcance
                || Math.abs(z - origem.getZ()) > alcance);
    }

    private IllegalArgumentException longe() {
        return new IllegalArgumentException("too far from where the script started (max " + alcance + " blocks)");
    }

    /** Como o ultimo roteiro acabou, para avisar o agente; null se nao ha a quem contar. */
    /** Marcado no script_run ou pelo proprio roteiro: o agente e chamado quando ele acaba bem. */
    public boolean avisarNoFim() {
        return avisarNoFim;
    }

    public void pedirAviso(boolean sim) {
        avisarNoFim = sim;
    }

    private boolean avisarNoFim;

    public String relatorio() {
        return semQuemPediu ? null : estado();
    }

    private boolean semQuemPediu;
    private int ultimaFala;
    private BlockPos origem;
    private ServerLevel mundo;
    private Espera espera;
    private Object[] resposta;
    private int esperandoDe;
    private Movimento.Fim fimEsperado;
    private final StringBuilder saida = new StringBuilder();
    private final List<Construtor.Colocado> colocados = new ArrayList<>();
    /** O que este roteiro pos, e qual bloco: se trocaram, deixa de ser dele. */
    private final Map<BlockPos, net.minecraft.world.level.block.Block> meus = new java.util.HashMap<>();
    private int falas;
    private boolean ultimoOk = true;
    private String ultimaMensagem = "no script has run yet";

    public Executor(Movimento movimento, Trabalho trabalho, Construtor construtor) {
        this.movimento = movimento;
        this.trabalho = trabalho;
        this.construtor = construtor;
    }

    /** Comeca pot_cook/pot_take (quem sabe das receitas do Cobblemon e a AcoesPokemon). Devolve o numero da tarefa. */
    public interface Pote {
        int iniciar(MinecraftServer server, NpcJogador corpo, ServerPlayer quem, String acao, String item, int vezes,
                boolean dar, BlockPos pedido);
    }

    private Pote pote;
    private Lugares lugares;

    public void usarPote(Pote pote) {
        this.pote = pote;
    }

    public void usarLugares(Lugares lugares) {
        this.lugares = lugares;
    }
    public void usarPokemons(Pokemons pokemons) { this.pokemons = pokemons; }

    public void conferirCorpo(Predicate<String> acesso) { corpoDisponivel = acesso; }
    public void usarCota(Cota cota) { this.cota = cota; }

    public boolean ativo() {
        return roteiro != null;
    }

    public String estado() {
        return (roteiro != null ? "running" : ultimoOk ? "ended: " + ultimaMensagem : "failed: " + ultimaMensagem)
                + (saida.isEmpty() ? "" : "\noutput:\n" + saida);
    }
    public boolean esperando() { return roteiro != null && espera != null; }

    public int comecar(String codigo, String args, String autor, Set<String> pode, NpcJogador corpo) {
        if (roteiro != null) throw new IllegalStateException("a script is already running; stop it first");
        saida.setLength(0);
        try {
            roteiro = new Roteiro(codigo, args);
        } catch (Roteiro.Erro e) {
            ultimoOk = false;
            ultimaMensagem = e.getMessage();
            throw new IllegalStateException(e.getMessage());
        }
        this.autor = autor;
        this.pode = Set.copyOf(pode);
        origem = corpo.blockPosition();
        mundo = corpo.serverLevel();
        duracao = 0;
        acoes = 0;
        consultas = 0;
        semQuemPediu = false;
        ultimaFala = -100;
        espera = null;
        resposta = new Object[0];
        esperandoDe = 0;
        fimEsperado = null;
        colocados.clear();
        meus.clear();
        falas = 0;
        return tarefa = movimento.novoNumero();
    }

    /** Fica com o fim de um movimento ou trabalho que o proprio roteiro pediu. */
    public Movimento.Fim consumir(Movimento.Fim fim) {
        if (roteiro == null || fim == null || fim.tarefa() != esperandoDe) return fim;
        fimEsperado = fim;
        return null;
    }

    public Movimento.Fim tick(MinecraftServer server, NpcJogador corpo, BiConsumer<String, ServerPlayer> dizer) {
        if (roteiro == null) return null;
        if (corpo == null || corpo.morreu() || corpo.serverLevel() != mundo) return encerrar(false, "gone");
        if (!autor.equals("terminal") && server.getPlayerList().getPlayerByName(autor) == null) {
            semQuemPediu = true;
            return falhar("the player who asked for this left the game", corpo);
        }
        duracao++;
        if (minutosMaximos > 0 && duracao > minutosMaximos * 1200L) {
            return estourar("time limit (" + minutosMaximos + " minutes) reached", corpo);
        }
        long comeco = System.nanoTime();
        int peso = 0;
        try {
            while (System.nanoTime() - comeco < NANOS_POR_TICK) {
                if (espera != null) {
                    Object[] r = espera.conferir(corpo);
                    if (r == null) return null;
                    resposta = r;
                    espera = null;
                    roteiro.descansou();   // passou tempo de jogo: o orcamento sem pausa recomeca
                }
                Roteiro.Passo p = roteiro.avancar(resposta);
                resposta = new Object[0];
                if (p.tipo() == Roteiro.Passo.Tipo.FIM) return encerrar(true, "done");
                if (p.tipo() == Roteiro.Passo.Tipo.PAUSA) return null;
                int acoesAntes = acoes;
                try {
                    if ((acaoCorporal(p.nome()) || p.nome().equals("say")) && !corpoDisponivel.test(p.nome()))
                        throw new IllegalStateException(p.nome().equals("say")
                                ? "NPC speech channel is busy" : "NPC body is busy with another script task");
                    resposta = atender(server, corpo, p.nome(), p.args(), dizer);
                    // uma acao no mundo que deu certo na hora (as demoradas renovam quando terminam)
                    if (acoes > acoesAntes && espera == null
                            && !(resposta.length > 0 && Boolean.FALSE.equals(resposta[0]))) roteiro.descansou();
                } catch (IllegalArgumentException | IllegalStateException | SecurityException e) {
                    // o script recebe o motivo e decide o que fazer
                    resposta = new Object[] {false, e.getMessage()};
                }
                peso += switch (p.nome()) {
                    case "find_blocks" -> 10;
                    case "count", "inventory", "see_inventory", "pot_status", "block", "ground", "entities", "pos", "player",
                            "health", "hunger", "time_of_day", "is_day", "player_near" -> 1;
                    case "print", "wait" -> 0;
                    default -> 2;
                };
                if (espera == null && peso >= PESO_POR_TICK) return null;
            }
        } catch (Estourou e) {
            return estourar(e.getMessage(), corpo);
        } catch (Roteiro.Erro e) {
            return e.limite() ? estourar(e.getMessage(), corpo) : falhar(e.getMessage(), corpo);
        } catch (RuntimeException e) {
            org.slf4j.LoggerFactory.getLogger("companheiro").warn("Script action failed", e);
            return falhar("internal error: " + e.getClass().getSimpleName(), corpo);
        }
        return null;
    }

    private static boolean acaoCorporal(String nome) {
        return switch (nome) {
            case "look", "move", "place", "till", "mine", "gather", "deliver", "pillar", "craft", "use_block",
                    "chest", "pot_cook", "pot_take", "pot_load", "transfer_item", "go_to_place", "entity_interact",
                    "entity_attack", "mount", "dismount", "equip", "use_item", "drop", "organize", "undo_build",
                    "place_save", "place_delete", "see_inventory" -> true;
            default -> false;
        };
    }

    private Movimento.Fim estourar(String motivo, NpcJogador corpo) {
        return falhar(motivo, corpo);
    }

    private Movimento.Fim falhar(String motivo, NpcJogador corpo) {
        if (corpo != null) soltar(corpo);
        BlockPos local = corpo == null ? origem : corpo.blockPosition();
        ultimaMensagem = motivo + (local == null ? "" : " (falha perto de " + local.getX() + " " + local.getY()
                + " " + local.getZ() + "; confira o alvo ou ajuste o roteiro)");
        return fechar(false, "script_error");
    }

    public Movimento.Fim parar(NpcJogador corpo) {
        if (roteiro == null) return null;
        soltar(corpo);
        ultimaMensagem = "cancelled";
        return fechar(false, "cancelled");
    }

    private void soltar(NpcJogador corpo) {
        if (espera != null && esperandoDe != 0) {
            trabalho.parar(corpo);
            movimento.parar(corpo, "cancelled");
        }
    }

    private Movimento.Fim encerrar(boolean ok, String motivo) {
        ultimaMensagem = motivo;
        return fechar(ok, motivo);
    }

    private Movimento.Fim fechar(boolean ok, String motivo) {
        roteiro = null;
        espera = null;
        esperandoDe = 0;
        ultimoOk = ok;
        construtor.registrar(autor, mundo, colocados);
        colocados.clear();
        return new Movimento.Fim(tarefa, "script", ok, motivo);
    }

    private void exigir(String capacidade) {
        if (!pode.contains(capacidade)) {
            throw new SecurityException("the player who ran this script is not allowed to do that");
        }
    }

    private static Object[] r(Object... v) {
        return v;
    }

    private static int inteiro(List<Object> a, int i) {
        if (i >= a.size() || !(a.get(i) instanceof Double d) || !Double.isFinite(d)) {
            throw new IllegalArgumentException("argument " + (i + 1) + " must be a number");
        }
        return (int) Math.floor(d);
    }

    private static String texto(List<Object> a, int i) {
        if (i >= a.size() || a.get(i) == null) throw new IllegalArgumentException("argument " + (i + 1) + " is missing");
        return a.get(i).toString();
    }

    private BlockPos bloco(List<Object> a) {
        return blocoEm(a, 0);
    }

    /** x y z opcionais a partir do argumento i: null se nao vieram (ou vieram nil). */
    private BlockPos blocoOpcional(List<Object> a, int i) {
        return a.size() > i && a.get(i) != null ? blocoEm(a, i) : null;
    }

    private static int inteiroOu(List<Object> a, int i, int padrao) {
        return a.size() > i && a.get(i) != null ? inteiro(a, i) : padrao;
    }

    private BlockPos blocoEm(List<Object> a, int i) {
        BlockPos p = new BlockPos(inteiro(a, i), inteiro(a, i + 1), inteiro(a, i + 2));
        if (longeDemais(p.getX(), p.getY(), p.getZ())) throw longe();
        if (mundo.isOutsideBuildHeight(p)) throw new IllegalArgumentException("outside the world height");
        if (!mundo.hasChunkAt(p)) {
            throw new IllegalArgumentException("that area is not loaded; walk closer first");
        }
        return p;
    }

    private void contarAcao() {
        cota.usar();
        if (++acoes > acoesMaximas && acoesMaximas > 0) {
            throw new Estourou("action limit reached: this script did " + acoesMaximas
                    + " world actions; run another one for what is left");
        }
    }

    private void contarConsulta() {
        if (++consultas > CONSULTAS_MAXIMAS && acoesMaximas > 0) {
            throw new Estourou("query limit reached: " + CONSULTAS_MAXIMAS + " queries in one script");
        }
    }

    private Object[] atender(MinecraftServer server, NpcJogador corpo, String nome, List<Object> a,
            BiConsumer<String, ServerPlayer> dizer) {
        ServerPlayer pedinte = server.getPlayerList().getPlayerByName(autor);
        if (List.of("count", "inventory", "see_inventory", "pot_status", "block", "ground", "entities", "find_blocks")
                .contains(nome)) contarConsulta();
        switch (nome) {
            case "print" -> {
                for (Object o : a) if (saida.length() < SAIDA_MAXIMA) saida.append(o).append(' ');
                if (saida.length() < SAIDA_MAXIMA) saida.append('\n');
                return r();
            }
            case "notify_on_end" -> {
                avisarNoFim = true;
                return r();
            }
            case "wait" -> {
                double s = a.isEmpty() || !(a.get(0) instanceof Double d) || !Double.isFinite(d) ? 1
                        : Math.clamp(d, 0.05, 60);
                int[] faltam = {(int) Math.ceil(s * 20)};
                espera = c -> --faltam[0] > 0 ? null : r(true);
                return r();
            }
            case "health" -> {
                return r(Math.round(corpo.getHealth() * 10) / 10.0, (double) corpo.getMaxHealth());
            }
            case "hunger" -> {
                return r(corpo.getFoodData().getFoodLevel());
            }
            case "time_of_day" -> {
                return r((int) (mundo.getDayTime() % 24000L));
            }
            case "is_day" -> {
                return r(mundo.isDay());
            }
            case "player_near" -> {
                String quem = texto(a, 0);
                // onde os outros estao so interessa a amigos e ao dono, como em player()
                if (!quem.equalsIgnoreCase(autor)) exigir("others");
                ServerPlayer p = server.getPlayerList().getPlayerByName(quem);
                double raio = Math.clamp(inteiroOu(a, 1, 16), 1, 64);
                return r(p != null && p != corpo && p.level() == mundo && !p.isSpectator() && p.distanceTo(corpo) <= raio);
            }
            case "undo_build" -> {
                exigir("build");
                contarAcao();
                int vezes = Math.clamp(inteiroOu(a, 0, 1), 1, 5);
                String de = autor.equals("terminal") ? null : autor;
                int feitos = 0;
                int blocos = 0;
                int longe = 0;
                for (; feitos < vezes; feitos++) {
                    Construtor.Desfeito d = construtor.desfazer(server, de, corpo);
                    if (d == null) break;
                    blocos += d.restaurados();
                    longe += d.longe();
                    if (d.longe() > 0) {
                        feitos++;
                        break;
                    }
                }
                if (feitos == 0) return r(false, "there is nothing to undo");
                return r(true, feitos + " build(s), " + blocos + " blocks restored" + (longe > 0 ? ", " + longe
                        + " too far from me (kept in the history)" : ""));
            }
            case "build_history" -> {
                exigir("build");
                String de = autor.equals("terminal") ? null : autor;
                List<Map<String, Object>> lista = new ArrayList<>();
                int i = 0;
                for (HistoricoDeObras.Obra o : construtor.historico().listar()) {
                    if (de != null && !de.equalsIgnoreCase(o.autor())) continue;
                    int[] c = o.centro();
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("index", ++i);
                    m.put("when", o.quando() / 1000);
                    m.put("author", o.autor());
                    m.put("blocks", o.blocos().size());
                    m.put("x", c[0]);
                    m.put("y", c[1]);
                    m.put("z", c[2]);
                    m.put("dimension", o.dimensao());
                    lista.add(m);
                }
                return r(lista);
            }
            case "pos" -> {
                BlockPos p = corpo.blockPosition();
                return r(p.getX(), p.getY(), p.getZ());
            }
            case "player" -> {
                String quem = a.isEmpty() || a.get(0) == null ? autor : a.get(0).toString();
                if (!quem.equalsIgnoreCase(autor)) exigir("others");
                ServerPlayer p = server.getPlayerList().getPlayerByName(quem);
                if (p == null || p.level() != mundo) return r((Object) null);
                BlockPos b = p.blockPosition();
                return r(b.getX(), b.getY(), b.getZ(), p.getDirection().getStepX(), p.getDirection().getStepZ());
            }
            case "block" -> {
                // ver o que ha atras da pedra e raio-x: so para quem ja pode construir
                exigir("build");
                BlockState e = mundo.getBlockState(bloco(a));
                return r(BuiltInRegistries.BLOCK.getKey(e.getBlock()).getPath());
            }
            case "ground" -> {
                exigir("move");
                int x = inteiro(a, 0);
                int z = inteiro(a, 1);
                if (!mundo.hasChunkAt(new BlockPos(x, 0, z))) return r(false, "that area is not loaded");
                // o chao firme mais alto da coluna, sem contar a agua; e quantos blocos de agua ha sobre ele
                int y = mundo.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.OCEAN_FLOOR, x, z);
                int agua = 0;
                while (y + agua < mundo.getMaxBuildHeight() && mundo.getFluidState(new BlockPos(x, y + agua, z))
                        .is(net.minecraft.tags.FluidTags.WATER)) agua++;
                return r(y, agua);
            }
            case "look" -> {
                exigir("move");
                corpo.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, bloco(a).getCenter());
                return r(true);
            }
            case "move" -> {
                exigir("move");
                BlockPos p = bloco(a);
                // destino livre: entra no bloco (senao, num degrau, "chegava" ainda no de cima)
                boolean livre = mundo.getBlockState(p).getCollisionShape(mundo, p).isEmpty();
                andar(Vec3.atBottomCenterOf(p), livre ? 0.19 : 0.8, c -> r(true));
                return r();
            }
            case "say" -> {
                exigir("move");
                if (duracao - ultimaFala < 40) throw new IllegalStateException("say: wait 2 seconds between messages");
                if (++falas > 30 && acoesMaximas > 0) throw new IllegalStateException("say: this script already spoke 30 times");
                ultimaFala = duracao;
                String t = texto(a, 0).replaceAll("[\\p{Cntrl}§]", " ");
                dizer.accept(t.length() > 1000 ? t.substring(0, 1000) + "..." : t, null);
                return r(true);
            }
            case "count" -> {
                String item = texto(a, 0).strip().toLowerCase(java.util.Locale.ROOT).replace("minecraft:", "");
                // "cobblemon:exp_candy_xs" compara o nome inteiro; sem ":", o nome de qualquer mod
                if (!item.contains(":")) return r(inventario(corpo).getOrDefault(item, 0));
                var inv = corpo.getInventory();
                int total = 0;
                for (int i = 0; i < inv.getContainerSize(); i++) {
                    ItemStack s = inv.getItem(i);
                    if (!s.isEmpty() && BuiltInRegistries.ITEM.getKey(s.getItem()).toString().equals(item)) {
                        total += s.getCount();
                    }
                }
                return r(total);
            }
            case "inventory" -> {
                return r(inventario(corpo));
            }
            case "entities" -> {
                return r(entidades(corpo, a.isEmpty() ? 16 : Math.clamp(inteiro(a, 0), 1, 24)));
            }
            case "place" -> {
                exigir("build");
                return colocar(corpo, pedinte, a);
            }
            case "pillar" -> {
                exigir("build");
                contarAcao();
                trabalhar(trabalho.pilar(corpo, pedinte, inteiroOu(a, 0, 1)));
                return r();
            }
            case "till" -> {
                exigir("build");
                return arar(corpo, pedinte, bloco(a));
            }
            case "mine" -> {
                exigir("build");
                BlockPos p = bloco(a);
                contarAcao();
                if (pedinte != null && !Terreno.podeUsar(mundo, pedinte, corpo, p)) {
                    throw new IllegalStateException("bloco protegido em " + xyz(p)
                            + "; peça ao dono para liberar o terreno.");
                }
                trabalhar(trabalho.quebrarEm(corpo, p, mundo.getBlockState(p).is(meus.get(p))));
                return r();
            }
            case "gather" -> {
                exigir("build");
                contarAcao();
                String o = texto(a, 0);
                trabalhar(o.equals("tree") ? trabalho.cortarArvore(corpo, pedinte, null)
                        : trabalho.coletar(corpo, pedinte, o, a.size() > 1 ? inteiro(a, 1) : 1, null));
                return r();
            }
            case "deliver" -> {
                exigir("build");
                contarAcao();
                ServerPlayer para = server.getPlayerList().getPlayerByName(texto(a, 0));
                if (para == null) throw new IllegalArgumentException("player not found");
                String item = a.size() > 1 && a.get(1) != null ? a.get(1).toString() : null;
                trabalhar(trabalho.entregarItens(corpo, para.getUUID(), item, a.size() > 2 ? inteiro(a, 2) : 0));
                return r();
            }
            case "find_blocks" -> {
                // ver o que ha em volta, atras de paredes, e raio-x: mesma capacidade de clear_area
                exigir("others");
                String filtro = a.size() > 0 && a.get(0) != null ? a.get(0).toString() : null;
                return r(Busca.achar(corpo, filtro, Math.clamp(inteiroOu(a, 1, 16), 1, 24),
                        Math.clamp(inteiroOu(a, 2, 30), 1, 100)));
            }
            case "craft" -> {
                exigir("build");
                contarAcao();
                return r(true, Fabricar.fabricar(corpo, texto(a, 0), inteiroOu(a, 1, 1)));
            }
            case "use_block" -> {
                exigir("build");
                BlockPos p = bloco(a);
                contarAcao();
                trabalhar(trabalho.usarBloco(corpo, pedinte, p, a.size() > 3 && Boolean.TRUE.equals(a.get(3))));
                return r();
            }
            case "chest" -> {
                exigir("build");
                String acao = texto(a, 0).strip().toLowerCase(java.util.Locale.ROOT);
                if (!acao.equals("store") && !acao.equals("take")) {
                    throw new IllegalArgumentException("chest: the first argument is \"store\" or \"take\"");
                }
                String item = a.size() > 1 && a.get(1) != null ? a.get(1).toString() : null;
                int quantos = inteiroOu(a, 2, 0);
                BlockPos bau = blocoOpcional(a, 3);
                contarAcao();
                Trabalho.bauPedido(bau);
                try {
                    trabalhar(acao.equals("store") ? trabalho.guardar(corpo, pedinte, item, quantos)
                            : trabalho.pegarDoBau(corpo, pedinte, item, quantos, null));
                } finally {
                    Trabalho.bauPedido(null);
                }
                return r();
            }
            case "pot_cook", "pot_take", "pot_load" -> {
                exigir("build");
                if (pote == null) throw new IllegalStateException("the cooking pot needs the Cobblemon mod");
                boolean cozinhar = !nome.equals("pot_take");
                BlockPos onde = blocoOpcional(a, cozinhar ? 2 : 0);
                contarAcao();
                trabalhar(pote.iniciar(server, corpo, pedinte, nome, cozinhar ? texto(a, 0) : null,
                        cozinhar ? inteiroOu(a, 1, 1) : 1, false, onde));
                return r();
            }
            case "pot_status" -> {
                BlockPos onde = blocoOpcional(a, 0);
                try {
                    return r(true, Recipientes.estadoDaPanela(corpo, pedinte,
                            Trabalho.acharPote(corpo, pedinte, onde)));
                } catch (IllegalStateException e) {
                    return r(false, e.getMessage());
                }
            }
            case "see_inventory" -> {
                Recipientes.Alvo onde = recipienteDoScript(a, 0);
                if (onde.pos() != null) exigir("build");
                return noRecipiente(corpo, onde.pos(), () -> Recipientes.ver(corpo, pedinte, onde));
            }
            case "transfer_item" -> {
                exigir("build");
                Recipientes.Alvo de = recipienteDoScript(a, 0);
                int casaDe = inteiro(a, 1);
                Recipientes.Alvo para = recipienteDoScript(a, 2);
                int casaPara = inteiro(a, 3);
                int quantos = inteiroOu(a, 4, 0);
                contarAcao();
                // anda ate o que estiver fora do alcance
                BlockPos alvo = de.pos() != null && !Recipientes.perto(corpo, de.pos()) || para.pos() == null
                        ? de.pos() : para.pos();
                return noRecipiente(corpo, alvo,
                        () -> Recipientes.transferir(corpo, pedinte, de, casaDe, para, casaPara, quantos));
            }
            case "place_save" -> {
                exigir("build");
                if (lugares == null) throw new IllegalStateException("places are not available");
                BlockPos onde = a.size() > 1 && a.get(1) != null ? blocoEm(a, 1) : corpo.blockPosition();
                lugares.salvar(texto(a, 0), onde.getX(), onde.getY(), onde.getZ(), mundo.dimension().location().toString());
                return r(true);
            }
            case "place_delete" -> {
                exigir("build");
                if (lugares == null) throw new IllegalStateException("places are not available");
                if (!lugares.apagar(texto(a, 0))) return r(false, "there is no place with that name");
                return r(true);
            }
            case "place_list" -> {
                List<Map<String, Object>> lista = new ArrayList<>();
                if (lugares != null) {
                    lugares.todos().forEach((n, l) -> {
                        Map<String, Object> m = new LinkedHashMap<>();
                        m.put("name", n);
                        m.put("x", l.x());
                        m.put("y", l.y());
                        m.put("z", l.z());
                        m.put("dimension", l.dimensao());
                        lista.add(m);
                    });
                }
                return r(lista);
            }
            case "go_to_place" -> {
                exigir("move");
                if (lugares == null) throw new IllegalStateException("places are not available");
                Lugares.Lugar l = lugares.obter(texto(a, 0));
                if (l == null) throw new IllegalArgumentException("there is no place with that name");
                if (!l.dimensao().equals(mundo.dimension().location().toString())) {
                    throw new IllegalArgumentException("that place is in another dimension (" + l.dimensao() + ")");
                }
                Regras.conferirDestino(l.x(), l.y(), l.z(), corpo.getX(), corpo.getZ(), mundo.getMinBuildHeight(),
                        mundo.getMaxBuildHeight());
                contarAcao();
                andar(new Vec3(l.x() + 0.5, l.y(), l.z() + 0.5), 0.8, c -> r(true));
                return r();
            }
            case "entity_interact", "entity_attack", "mount" -> {
                boolean golpe = nome.equals("entity_attack");
                exigir(golpe ? "others" : "build");   // como clear_area (LIMPAR_AREA) e use_block (CONSTRUIR)
                if (nome.equals("mount") && a.size() >= 3 && a.get(0) instanceof Double) {
                    BlockPos p = bloco(a);   // x y z de um banco: o mesmo caminho de use_block
                    contarAcao();
                    trabalhar(trabalho.usarBloco(corpo, pedinte, p));
                    return r();
                }
                Integer id = !a.isEmpty() && a.get(0) instanceof Double ? Integer.valueOf(inteiro(a, 0)) : null;
                String tipo = id == null ? texto(a, 0) : null;
                int golpes = golpe ? Math.clamp(inteiroOu(a, 1, 1), 1, 20) : 1;
                double raio = inteiroOu(a, golpe ? 2 : 1, 16);
                Entity alvo = Entidades.escolher(corpo, pedinte, id, tipo, raio,
                        golpe ? Entidades.Modo.ATACAR : nome.equals("mount") ? Entidades.Modo.MONTAR : Entidades.Modo.INTERAGIR);
                if (longeDemais(alvo.getX(), alvo.getY(), alvo.getZ())) throw longe();
                contarAcao();
                trabalhar(golpe ? trabalho.atacarEntidade(corpo, alvo, golpes)
                        : nome.equals("mount") ? trabalho.montar(corpo, pedinte, alvo)
                        : trabalho.interagirEntidade(corpo, pedinte, alvo));
                return r();
            }
            case "dismount" -> {
                exigir("move");
                if (!corpo.isPassenger()) return r(false, "I am not riding anything");
                corpo.stopRiding();
                return r(true);
            }
            case "equip" -> {
                exigir("build");
                contarAcao();
                return r(true, Itens.equipar(corpo, texto(a, 0), a.size() > 1 && a.get(1) != null ? a.get(1).toString() : null));
            }
            case "use_item" -> {
                exigir("build");
                int vezes = inteiroOu(a, 0, 1);
                BlockPos alvo = blocoOpcional(a, 1);
                contarAcao();
                return r(true, Itens.usar(corpo, pedinte, alvo, vezes, a.size() > 4 && Boolean.TRUE.equals(a.get(4))));
            }
            case "drop" -> {
                exigir("build");
                contarAcao();
                return r(true, Itens.largar(corpo, texto(a, 0), inteiroOu(a, 1, 1)));
            }
            case "organize" -> {
                exigir("build");
                BlockPos bau = blocoOpcional(a, 0);
                contarAcao();
                Trabalho.bauPedido(bau);
                try {
                    trabalhar(trabalho.organizar(corpo, pedinte));
                } finally {
                    Trabalho.bauPedido(null);
                }
                return r();
            }
            default -> throw new IllegalArgumentException("unknown call: " + nome);
        }
    }

    /** "me" (ou nada) = a mochila; "x y z" dentro do raio do script. */
    private Recipientes.Alvo recipienteDoScript(List<Object> a, int i) {
        Recipientes.Alvo r = Recipientes.alvo(a.size() > i && a.get(i) != null ? a.get(i).toString() : null);
        BlockPos p = r.pos();
        if (p != null) blocoEm(List.of((double) p.getX(), (double) p.getY(), (double) p.getZ()), 0);
        return r;
    }

    /** Na hora se ja alcanca; senao anda primeiro. Devolve ok e o texto (ou a lista de itens). */
    private Object[] noRecipiente(NpcJogador corpo, BlockPos alvo, Supplier<Recipientes.Resultado> op) {
        if (Recipientes.perto(corpo, alvo)) {
            try {
                return resposta(op.get());
            } catch (IllegalStateException e) {
                return r(false, recipienteFalha(alvo, e.getMessage()));
            }
        }
        int numero = trabalho.noRecipiente(corpo, alvo, op);
        esperandoDe = numero;
        fimEsperado = null;
        espera = c -> {
            if (fimEsperado == null) return null;
            esperandoDe = 0;
            return fimEsperado.ok() ? resposta(trabalho.resultado()) : r(false, trabalho.detalhe(fimEsperado.motivo()));
        };
        return r();
    }

    private static Object[] resposta(Recipientes.Resultado x) {
        return r(true, x.itens() != null ? x.itens() : x.texto());
    }

    /** Anda e, chegando, faz "depois". */
    private void andar(Vec3 ponto, double tolerancia, java.util.function.Function<NpcJogador, Object[]> depois) {
        esperandoDe = movimento.irAte(ponto, tolerancia);
        fimEsperado = null;
        espera = c -> {
            if (fimEsperado == null) return null;
            esperandoDe = 0;
            return fimEsperado.ok() ? depois.apply(c) : r(false, motivo(fimEsperado));
        };
    }

    private void trabalhar(int numero) {
        esperandoDe = numero;
        fimEsperado = null;
        espera = c -> {
            if (fimEsperado == null) return null;
            esperandoDe = 0;
            return fimEsperado.ok() ? r(true) : r(false, trabalho.detalhe(fimEsperado.motivo()));
        };
    }

    private static String motivo(Movimento.Fim fim) {
        return fim.detalhe() == null ? fim.motivo() : fim.motivo() + " (" + fim.detalhe() + ")";
    }

    private static String recipienteFalha(BlockPos alvo, String motivo) {
        if (alvo == null) return motivo;
        return "Falha no recipiente em " + xyz(alvo) + ": " + motivo
                + ". Confira se ele existe, está carregado e está acessível.";
    }

    /** Chega perto antes de mexer num bloco. */
    private Object[] perto(NpcJogador corpo, BlockPos p, Supplier<Object[]> fazer) {
        if (Math.sqrt(corpo.getEyePosition().distanceToSqr(p.getCenter())) <= 5) return fazer.get();
        andar(p.getCenter(), 3, c -> {
            try {
                return fazer.get();
            } catch (IllegalStateException e) {
                return r(false, e.getMessage());
            }
        });
        return r();
    }

    private Object[] colocar(NpcJogador corpo, ServerPlayer pedinte, List<Object> a) {
        BlockPos p = bloco(a);
        BlockState estado = Construtor.bloco(texto(a, 3));
        String id = BuiltInRegistries.BLOCK.getKey(estado.getBlock()).getPath();
        if (estado.getBlock().asItem() == net.minecraft.world.item.Items.AIR) {
            throw new IllegalArgumentException("this block is not allowed: " + id);
        }
        // plantar gasta a semente, mesmo no criativo nao passa da lista comum
        if (corpo.isCreative() && !Regras.liberadoNoCriativo(id) && !estado.is(BlockTags.CROPS)) {
            throw new IllegalArgumentException("in creative mode I only build with common materials, not " + id);
        }
        contarAcao();
        return perto(corpo, p, () -> {
            if (!estado.canSurvive(mundo, p)) return r(false, id + " não pode ficar em " + xyz(p)
                    + "; coloque o apoio necessário ou escolha outra posição.");
            if (!corpo.isCreative() && corpo.getInventory().countItem(estado.getBlock().asItem()) == 0) {
                return r(false, "Falta " + id + " no inventário para colocar em " + xyz(p) + ". Entregue o bloco e tente de novo.");
            }
            Construtor.Colocado c = Construtor.por(mundo, corpo, pedinte != null ? pedinte : corpo,
                    new Construtor.Peca(p, estado));
            if (c == null) return r(false, "Não consegui colocar " + id + " em " + xyz(p)
                    + "; a posição pode estar ocupada ou protegida. Confira o local ou escolha outro.");
            colocados.add(c);
            meus.put(p, estado.getBlock());
            return r(true);
        });
    }

    private static String xyz(BlockPos p) {
        return p.getX() + " " + p.getY() + " " + p.getZ();
    }

    private Object[] arar(NpcJogador corpo, ServerPlayer pedinte, BlockPos p) {
        contarAcao();
        return perto(corpo, p, () -> {
            BlockState e = mundo.getBlockState(p);
            if (!e.is(Blocks.DIRT) && !e.is(Blocks.GRASS_BLOCK) && !e.is(Blocks.DIRT_PATH)) {
                return r(false, "only dirt or grass can be tilled");
            }
            BlockState acima = mundo.getBlockState(p.above());
            if (!acima.isAir() && !acima.canBeReplaced()) return r(false, "something is on top of it");
            if (!corpo.isCreative() && !temEnxada(corpo)) return r(false, "I have no hoe");
            if (!Terreno.podeAlterar(mundo, pedinte != null ? pedinte : corpo, corpo, p)) {
                return r(false, "it is protected");
            }
            if (!acima.isAir()) mundo.destroyBlock(p.above(), false, corpo);
            mundo.setBlockAndUpdate(p, Blocks.FARMLAND.defaultBlockState());
            corpo.swing(InteractionHand.MAIN_HAND, true);
            return r(true);
        });
    }

    private static boolean temEnxada(NpcJogador corpo) {
        var inv = corpo.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            if (inv.getItem(i).getItem() instanceof HoeItem) return true;
        }
        return false;
    }

    private static Map<String, Integer> inventario(NpcJogador corpo) {
        Map<String, Integer> m = new LinkedHashMap<>();
        var inv = corpo.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack s = inv.getItem(i);
            if (!s.isEmpty()) m.merge(BuiltInRegistries.ITEM.getKey(s.getItem()).getPath(), s.getCount(), Integer::sum);
        }
        return m;
    }

    private List<Map<String, Object>> entidades(NpcJogador corpo, int raio) {
        List<Map<String, Object>> lista = new ArrayList<>();
        for (LivingEntity e : mundo.getEntitiesOfClass(LivingEntity.class, corpo.getBoundingBox().inflate(raio))) {
            if (e == corpo || lista.size() >= 32) continue;
            boolean jogador = e instanceof Player;
            // onde os outros estao so interessa a amigos e ao dono
            if (jogador && !pode.contains("others") && !((Player) e).getGameProfile().getName().equalsIgnoreCase(autor)) {
                continue;
            }
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", e.getId());
            m.put("type", BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).getPath());
            if (pokemons != null) {
                String especie = pokemons.especie(e);
                if (!especie.isBlank()) m.put("species", especie);
            }
            if (jogador) m.put("name", ((Player) e).getGameProfile().getName());
            BlockPos b = e.blockPosition();
            m.put("x", b.getX());
            m.put("y", b.getY());
            m.put("z", b.getZ());
            m.put("hostile", e instanceof Enemy);
            lista.add(m);
        }
        return lista;
    }
}
