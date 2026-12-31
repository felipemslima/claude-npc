package br.companheiro.mod.npc;

import br.companheiro.mod.Regras;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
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
    private static final int HISTORICO = 20;
    private static final Set<String> PROIBIDOS = Set.of("air", "tnt", "lava", "water", "fire", "soul_fire",
            "command_block", "chain_command_block", "repeating_command_block", "structure_block",
            "structure_void", "jigsaw", "barrier", "bedrock", "light", "end_portal", "end_portal_frame",
            "end_gateway", "nether_portal", "spawner", "trial_spawner", "respawn_anchor", "reinforced_deepslate");

    public record Peca(BlockPos pos, BlockState estado) {}

    record Colocado(BlockPos pos, BlockState antes, BlockState depois) {}

    private record Obra(String autor, ServerLevel mundo, List<Colocado> blocos) {}

    private final Deque<Obra> historico = new ArrayDeque<>();
    private final Deque<Peca> fila = new ArrayDeque<>();
    private Obra atual;
    private ServerPlayer pedinte;
    private int tarefa;
    private int pulados;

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

    /** pedinte pode ser null (pedido do terminal). Devolve o numero da tarefa. */
    public int comecar(int numero, String autor, ServerPlayer pedinte, NpcJogador corpo, List<Peca> pecas) {
        if (atual != null) throw new IllegalStateException("already building; wait or say the stop phrase");
        if (corpo.isCreative()) {
            for (Peca p : pecas) {
                String nome = BuiltInRegistries.BLOCK.getKey(p.estado().getBlock()).getPath();
                if (!Regras.liberadoNoCriativo(nome)) {
                    throw new IllegalStateException("in creative mode I only build with common materials, not " + nome);
                }
            }
        }
        if (!corpo.isCreative()) {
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
        for (int i = 0; i < BLOCOS_POR_TICK && !fila.isEmpty(); i++) colocar(corpo, fila.poll());
        if (!fila.isEmpty()) return null;
        boolean fez = !atual.blocos().isEmpty();
        return encerrar(fez, !fez ? "no_room" : pulados > 0 ? "built_partly" : "built");
    }

    private void colocar(NpcJogador corpo, Peca p) {
        Colocado c = por(atual.mundo(), corpo, pedinte != null ? pedinte : corpo, p);
        if (c == null) pulados++;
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
                || !Terreno.podeUsar(mundo, quem, corpo, p.pos())) {
            return null;
        }
        if (!corpo.isCreative()) {
            int slot = corpo.getInventory().findSlotMatchingItem(new ItemStack(p.estado().getBlock()));
            if (slot < 0) return null;
            corpo.getInventory().removeItem(slot, 1);
        }
        if (!mundo.setBlock(p.pos(), p.estado(), Block.UPDATE_ALL)) return null;
        corpo.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, p.pos().getCenter());
        corpo.swing(InteractionHand.MAIN_HAND, true);
        return new Colocado(p.pos(), antes, p.estado());
    }

    /** O que um roteiro pos entra no historico como uma obra so, para poder desfazer. */
    void registrar(String autor, ServerLevel mundo, List<Colocado> blocos) {
        if (blocos.isEmpty()) return;
        historico.push(new Obra(autor, mundo, new ArrayList<>(blocos)));
        while (historico.size() > HISTORICO) historico.removeLast();
    }

    private Movimento.Fim encerrar(boolean ok, String motivo) {
        if (atual == null) return null;
        if (!atual.blocos().isEmpty()) {
            historico.push(atual);
            while (historico.size() > HISTORICO) historico.removeLast();
        }
        atual = null;
        fila.clear();
        return new Movimento.Fim(tarefa, "build", ok, motivo);
    }

    /** Para a obra no meio; o que ja foi colocado fica e pode ser desfeito. */
    public Movimento.Fim parar() {
        return encerrar(false, "cancelled");
    }

    /** autor null = a ultima obra de qualquer um. Devolve quantos blocos saíram, ou -1 se nao ha obra. */
    public int desfazer(String autor, NpcJogador corpo) {
        Obra obra = historico.stream().filter(o -> autor == null || o.autor().equalsIgnoreCase(autor))
                .findFirst().orElse(null);
        if (obra == null) return -1;
        historico.remove(obra);
        ServerPlayer quem = corpo == null || autor == null ? null
                : corpo.getServer().getPlayerList().getPlayerByName(autor);
        int n = 0;
        for (int i = obra.blocos().size() - 1; i >= 0; i--) {
            Colocado c = obra.blocos().get(i);
            // so o que continua como foi posto: se alguem mexeu, fica
            if (!obra.mundo().getBlockState(c.pos()).is(c.depois().getBlock())) continue;
            // o terreno pode ter sido protegido depois da obra
            if (corpo != null && !Terreno.podeUsar(obra.mundo(), quem, corpo, c.pos())) continue;
            obra.mundo().setBlock(c.pos(), c.antes().isAir() ? Blocks.AIR.defaultBlockState() : c.antes(),
                    Block.UPDATE_ALL);
            if (corpo != null && !corpo.isCreative()) {
                corpo.getInventory().add(new ItemStack(c.depois().getBlock()));
            }
            n++;
        }
        return n;
    }
}
