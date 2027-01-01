package br.companheiro.mod.npc;

import br.companheiro.mod.Regras;
import br.companheiro.mod.blueprint.VerificacaoPlanta;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Set;

/**
 * Coloca os blocos aos poucos e lembra o que colocou, para desfazer. So ocupa ar ou mato:
 * nunca quebra nem cobre o que ja existe. Tudo roda na thread do servidor.
 */
public final class Construtor {
    private static final int BLOCOS_POR_TICK = 2;
    /** Ate onde o NPC alcanca para desfazer (blocos); mais longe fica para depois. */
    private static final int ALCANCE_DESFAZER = 64;
    private static final Set<String> PROIBIDOS = Set.of("air", "tnt", "lava", "water", "fire", "soul_fire",
            "command_block", "chain_command_block", "repeating_command_block", "structure_block",
            "structure_void", "jigsaw", "barrier", "bedrock", "light", "end_portal", "end_portal_frame",
            "end_gateway", "nether_portal", "spawner", "trial_spawner", "respawn_anchor", "reinforced_deepslate");

    public record Peca(BlockPos pos, BlockState estado) {}

    record Colocado(BlockPos pos, BlockState antes, BlockState depois, int materiaisConsumidos) {}

    private record Obra(String autor, ServerLevel mundo, List<Colocado> blocos) {}

    /** As ultimas obras, gravadas em disco (obras.json); so estado de bloco, nunca o conteudo de baus. */
    private HistoricoDeObras historico = new HistoricoDeObras(null);
    private final Deque<Peca> fila = new ArrayDeque<>();
    private Obra atual;
    private ServerPlayer pedinte;
    private int tarefa;
    private int pulados;
    private String detalhe;
    private VerificacaoPlanta verificacao;
    private final java.util.Map<Integer, String> relatoriosPlanta = new java.util.HashMap<>();

    public void usarHistorico(HistoricoDeObras historico) {
        this.historico = historico;
    }

    public HistoricoDeObras historico() {
        return historico;
    }

    public static BlockState bloco(String nome) {
        ResourceLocation id = ResourceLocation.tryParse(nome.strip().toLowerCase());
        if (id == null || !BuiltInRegistries.BLOCK.containsKey(id)) {
            throw new IllegalArgumentException("unknown block: " + nome);
        }
        Block b = BuiltInRegistries.BLOCK.get(id);
        if (PROIBIDOS.contains(id.getPath()) || Regras.caiOuFere(id.getPath()) || b instanceof DoorBlock || b instanceof BedBlock
                || b instanceof DoublePlantBlock) {
            throw new IllegalArgumentException("this block is not allowed: " + id.getPath());
        }
        return b.defaultBlockState();
    }

    public boolean ocupado() {
        return atual != null;
    }

    /** Grupos de um modelo importado (o que vai junto), onde se pode trocar bloco e o que religar no fim. */
    private final Deque<List<Peca>> grupos = new ArrayDeque<>();
    private final Set<BlockPos> trocaveis = new java.util.HashSet<>();
    private final Deque<BlockPos> religar = new ArrayDeque<>();
    private static final int BLOCOS_DE_MODELO_POR_TICK = 4;
    /** Poe sem avisar os vizinhos: nada cai nem "estoura" enquanto a obra esta pela metade. */
    private static final int SEM_VIZINHOS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    /**
     * Obra de um modelo importado: os estados vem prontos e entram exatamente como sao. podeTrocar sao as
     * casas onde se pode por cima do que existe (o chao, ou o que o dono mandou sobrescrever).
     */
    public int comecarModelo(int numero, String autor, ServerPlayer pedinte, NpcJogador corpo, List<List<Peca>> obra,
            Set<BlockPos> podeTrocar) {
        if (atual != null) throw new IllegalStateException("already building; wait or say the stop phrase");
        this.pedinte = pedinte;
        tarefa = numero;
        pulados = 0;
        detalhe = null;
        verificacao = null;
        fila.clear();
        grupos.clear();
        grupos.addAll(obra);
        trocaveis.clear();
        trocaveis.addAll(podeTrocar);
        religar.clear();
        modelo = true;
        atual = new Obra(autor, corpo.serverLevel(), new ArrayList<>());
        return tarefa;
    }

    /** A planta e conferida apos a ultima colocacao, em fatias nos ticks seguintes. */
    public void verificarModelo(int numero, VerificacaoPlanta verificacao) {
        if (atual == null || tarefa != numero || !modelo) throw new IllegalStateException("blueprint task is not active");
        this.verificacao = verificacao;
    }

    public String consumirRelatorioPlanta(int numero) {
        return relatoriosPlanta.remove(numero);
    }

    private boolean modelo;

    /** Coloca um grupo inteiro (porta, cama, planta alta) ou nada dele. */
    private void colocarGrupo(NpcJogador corpo, List<Peca> grupo) {
        ServerLevel mundo = atual.mundo();
        ServerPlayer quem = pedinte != null ? pedinte : corpo;
        for (Peca p : grupo) {
            BlockState antes = mundo.getBlockState(p.pos());
            boolean livre = antes.canBeReplaced() && (antes.getFluidState().isEmpty() || antes.getFluidState().isSource());
            boolean troca = trocaveis.contains(p.pos()) && mundo.getBlockEntity(p.pos()) == null
                    && antes.getDestroySpeed(mundo, p.pos()) >= 0;
            if (mundo.isOutsideBuildHeight(p.pos()) || !livre && !troca
                    || !mundo.getEntitiesOfClass(Player.class, new AABB(p.pos()),
                            e -> !e.isSpectator() && !p.estado().getCollisionShape(mundo, p.pos()).isEmpty()).isEmpty()
                    || !Terreno.podeAlterar(mundo, quem, corpo, p.pos())) {
                if (detalhe == null) detalhe = "Não pude colocar o grupo em " + p.pos().getX() + " " + p.pos().getY()
                        + " " + p.pos().getZ() + "; confira espaço, proteção do terreno e altura do mundo.";
                pulados += grupo.size();
                return;
            }
        }
        boolean materialConsumido = !corpo.isCreative();
        if (materialConsumido) {
            Peca p = grupo.get(0);
            int custo = grupo.stream().mapToInt(x -> br.companheiro.mod.blueprint.Projeto.custo(x.estado())).sum();
            var inv = corpo.getInventory();
            ItemStack item = new ItemStack(p.estado().getBlock());
            if (inv.countItem(item.getItem()) < custo) {
                pulados += grupo.size();
                return;
            }
            for (int i = 0; i < custo; i++) inv.removeItem(inv.findSlotMatchingItem(item), 1);
        }
        for (Peca p : grupo) {
            BlockState antes = mundo.getBlockState(p.pos());
            mundo.setBlock(p.pos(), p.estado(), SEM_VIZINHOS);
            int custo = materialConsumido ? br.companheiro.mod.blueprint.Projeto.custo(p.estado()) : 0;
            atual.blocos().add(new Colocado(p.pos(), antes, p.estado(), custo));
            Block b = p.estado().getBlock();
            if (b instanceof net.minecraft.world.level.block.StairBlock
                    || b instanceof net.minecraft.world.level.block.FenceBlock
                    || b instanceof net.minecraft.world.level.block.IronBarsBlock
                    || b instanceof net.minecraft.world.level.block.WallBlock) religar.add(p.pos());
        }
        corpo.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, grupo.get(0).pos().getCenter());
        corpo.swing(InteractionHand.MAIN_HAND, true);
    }

    /** Um passo da obra de modelo. Devolve true quando nao ha mais nada. */
    private boolean passoDoModelo(NpcJogador corpo) {
        for (int n = 0; n < BLOCOS_DE_MODELO_POR_TICK && !grupos.isEmpty(); ) {
            List<Peca> g = grupos.poll();
            colocarGrupo(corpo, g);
            n += g.size();
        }
        if (!grupos.isEmpty()) return false;
        // com tudo no lugar: cantos de escada, cercas, vidros e muros se ligam aos vizinhos
        for (int n = 0; n < 64 && !religar.isEmpty(); n++) {
            BlockPos p = religar.poll();
            ServerLevel mundo = atual.mundo();
            BlockState e = mundo.getBlockState(p);
            BlockState ligado = Block.updateFromNeighbourShapes(e, mundo, p);
            if (ligado != e && ligado.is(e.getBlock())) mundo.setBlock(p, ligado, SEM_VIZINHOS);
        }
        return religar.isEmpty();
    }

    /** pedinte pode ser null (pedido do terminal). Devolve o numero da tarefa. */
    public int comecar(int numero, String autor, ServerPlayer pedinte, NpcJogador corpo, List<Peca> pecas) {
        modelo = false;
        if (atual != null) throw new IllegalStateException("already building; wait or say the stop phrase");
        if (corpo.isCreative()) {
            for (Peca p : pecas) {
                String nome = BuiltInRegistries.BLOCK.getKey(p.estado().getBlock()).getPath();
                if (!Regras.liberadoNoCriativo(nome)) {
                    throw new IllegalStateException("in creative mode I only build with common materials, not " + nome);
                }
            }
        }
        boolean materialConsumido = !corpo.isCreative();
        if (materialConsumido) {
            for (Block b : pecas.stream().map(p -> p.estado().getBlock()).distinct().toList()) {
                long precisa = pecas.stream().filter(p -> p.estado().is(b)).count();
                int tem = corpo.getInventory().countItem(b.asItem());
                if (tem < precisa) {
                    throw new IllegalStateException("not enough blocks in my inventory: need " + precisa + " "
                            + BuiltInRegistries.BLOCK.getKey(b).getPath() + ", have " + tem);
                }
            }
        }
        // de baixo para cima, para nada ficar no ar antes da hora
        pecas.stream().sorted(java.util.Comparator.comparingInt((Peca p) -> p.pos().getY())).forEach(fila::add);
        atual = new Obra(autor, corpo.serverLevel(), new ArrayList<>());
        this.pedinte = pedinte;
        pulados = 0;
        return tarefa = numero;
    }

    public Movimento.Fim tick(NpcJogador corpo) {
        if (atual == null) return null;
        if (corpo == null || corpo.serverLevel() != atual.mundo()) return encerrar(false, "gone");
        if (modelo) {
            if (!passoDoModelo(corpo)) return null;
            if (verificacao != null) {
                if (!verificacao.passo()) return null;
                relatoriosPlanta.put(tarefa, verificacao.resumo().texto());
                verificacao = null;
            }
        } else {
            for (int i = 0; i < BLOCOS_POR_TICK && !fila.isEmpty(); i++) colocar(corpo, fila.poll());
            if (!fila.isEmpty()) return null;
        }
        boolean fez = !atual.blocos().isEmpty();
        return encerrar(fez, !fez ? "no_room" : pulados > 0 ? "built_partly" : "built");
    }

    private void colocar(NpcJogador corpo, Peca p) {
        Colocado c = por(atual.mundo(), corpo, pedinte != null ? pedinte : corpo, p);
        if (c == null) {
            if (detalhe == null) detalhe = "Não pude colocar o bloco em " + p.pos().getX() + " " + p.pos().getY()
                    + " " + p.pos().getZ() + "; confira se está ocupado ou protegido.";
            pulados++;
        }
        else atual.blocos().add(c);
    }

    /** As regras de por um bloco, iguais para obra e roteiro. Devolve null se ali nao pode. */
    static Colocado por(ServerLevel mundo, NpcJogador corpo, ServerPlayer quem, Peca p) {
        BlockState antes = mundo.getBlockState(p.pos());
        if (mundo.isOutsideBuildHeight(p.pos()) || !antes.canBeReplaced() || !antes.getFluidState().isEmpty()
                && !antes.getFluidState().isSource()
                || !mundo.getEntitiesOfClass(Player.class, new AABB(p.pos()),
                        e -> !e.isSpectator() && (e != corpo || !p.estado().getCollisionShape(mundo, p.pos()).isEmpty()))
                        .isEmpty()
                || !Terreno.podeAlterar(mundo, quem, corpo, p.pos())) {
            return null;
        }
        boolean materialConsumido = !corpo.isCreative();
        if (materialConsumido) {
            int slot = corpo.getInventory().findSlotMatchingItem(new ItemStack(p.estado().getBlock()));
            if (slot < 0) return null;
            corpo.getInventory().removeItem(slot, 1);
        }
        if (!mundo.setBlock(p.pos(), p.estado(), Block.UPDATE_ALL)) return null;
        corpo.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, p.pos().getCenter());
        corpo.swing(InteractionHand.MAIN_HAND, true);
        return new Colocado(p.pos(), antes, p.estado(), materialConsumido ? 1 : 0);
    }

    /** O que um roteiro pos entra no historico como uma obra so, para poder desfazer. */
    void registrar(String autor, ServerLevel mundo, List<Colocado> blocos) {
        if (blocos.isEmpty()) return;
        List<HistoricoDeObras.Bloco> l = new ArrayList<>(blocos.size());
        for (Colocado c : blocos) {
            l.add(new HistoricoDeObras.Bloco(c.pos().getX(), c.pos().getY(), c.pos().getZ(),
                    BlockStateParser.serialize(c.antes()), BlockStateParser.serialize(c.depois()), c.materiaisConsumidos()));
        }
        historico.registrar(new HistoricoDeObras.Obra(System.currentTimeMillis(), autor,
                mundo.dimension().location().toString(), l));
    }

    private Movimento.Fim encerrar(boolean ok, String motivo) {
        if (atual == null) return null;
        registrar(atual.autor(), atual.mundo(), atual.blocos());
        atual = null;
        fila.clear();
        grupos.clear();
        religar.clear();
        trocaveis.clear();
        verificacao = null;
        Movimento.Fim fim = new Movimento.Fim(tarefa, "build", ok, motivo, detalhe);
        detalhe = null;
        return fim;
    }

    /** Para a obra no meio; o que ja foi colocado fica e pode ser desfeito. */
    public Movimento.Fim parar() {
        return encerrar(false, "cancelled");
    }

    /** blocos postos de volta; pulados: mexidos por outro, protegidos ou ilegiveis; longe: ficam para depois. */
    public record Desfeito(int restaurados, int pulados, int longe) {}

    /**
     * Desfaz a obra mais recente de autor (null = de qualquer um), do fim para o comeco. So troca o que
     * continua como foi posto, onde o terreno deixa e ate {@value #ALCANCE_DESFAZER} blocos do NPC; o que
     * ficou longe (ou num chunk descarregado) volta ao historico. null se nao ha obra.
     */
    public Desfeito desfazer(MinecraftServer server, String autor, NpcJogador corpo) {
        HistoricoDeObras.Obra obra = historico.tirar(autor);
        if (obra == null) return null;
        ResourceLocation id = ResourceLocation.tryParse(obra.dimensao());
        ServerLevel mundo = id == null ? null : server.getLevel(ResourceKey.create(Registries.DIMENSION, id));
        ServerPlayer quem = autor == null ? null : server.getPlayerList().getPlayerByName(autor);
        List<HistoricoDeObras.Bloco> ficou = new ArrayList<>();
        int n = 0;
        int pulados = 0;
        for (int i = obra.blocos().size() - 1; i >= 0; i--) {
            HistoricoDeObras.Bloco c = obra.blocos().get(i);
            BlockPos pos = new BlockPos(c.x(), c.y(), c.z());
            if (mundo == null || corpo.serverLevel() != mundo || mundo.isOutsideBuildHeight(pos)
                    || !mundo.hasChunkAt(pos) || pos.distSqr(corpo.blockPosition()) > ALCANCE_DESFAZER * ALCANCE_DESFAZER) {
                ficou.add(0, c);
                continue;
            }
            // so o que continua como foi posto: se alguem mexeu, fica
            BlockState atual = mundo.getBlockState(pos);
            String agora = BuiltInRegistries.BLOCK.getKey(atual.getBlock()).toString();
            String posto = HistoricoDeObras.idDoEstado(c.depois());
            // grama coberta vira terra sozinha: ainda e o que foi posto
            if (!(agora.equals(posto) || agora.equals("minecraft:dirt") && posto.equals("minecraft:grass_block"))
                    // o terreno pode ter sido protegido depois da obra
                    || !Terreno.podeAlterar(mundo, quem, corpo, pos)) {
                pulados++;
                continue;
            }
            BlockState antes;
            try {
                antes = BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK.asLookup(), c.antes(), false).blockState();
            } catch (CommandSyntaxException e) {
                pulados++;
                continue;
            }
            // sem avisar os vizinhos: tirar meia porta ou um apoio nao pode derrubar o resto e soltar itens
            if (!mundo.setBlock(pos, antes, SEM_VIZINHOS)) {
                ficou.add(0, c);
                continue;
            }
            if (c.materiaisConsumidos() > 0) {
                ItemStack volta = new ItemStack(atual.getBlock(), c.materiaisConsumidos());
                Transferencia.guardar(corpo.getInventory(), 36, volta);
                if (!volta.isEmpty()) corpo.drop(volta, false);
            }
            n++;
        }
        if (!ficou.isEmpty()) {
            historico.devolver(new HistoricoDeObras.Obra(obra.quando(), obra.autor(), obra.dimensao(), ficou));
        }
        return new Desfeito(n, pulados, ficou.size());
    }
}
