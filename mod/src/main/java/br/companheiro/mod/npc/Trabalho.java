package br.companheiro.mod.npc;

import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * Quebrar, coletar, guardar em bau e entregar. Cada trabalho e uma fila de passos: andar ate um
 * lugar (usando {@link Movimento}) e entao agir. Tudo roda na thread do servidor.
 */
public final class Trabalho {
    private static final int RAIO = 16;
    private static final int TRONCOS_MAXIMOS = 64;
    private static final int COLETA_MAXIMA = 64;
    private static final int TICKS_POR_BLOCO = 8;
    private static final int DURACAO_MAXIMA = 20 * 120;

    /** Blocos que dizem "isto foi feito por alguem": nao se coleta encostado neles. */
    private static final Pattern DE_CONSTRUCAO = Pattern.compile(
            ".*(planks|glass|door|stairs|slab|fence|wall|wool|carpet|bricks|torch|lantern|chest|barrel|rail|_bed|stripped|"
                    + "sign|ladder|furnace|crafting_table|concrete|terracotta|polished|smooth|chiseled|cut_).*");
    private static final Set<String> NATURAIS = Set.of("dirt", "grass_block", "coarse_dirt", "sand", "red_sand",
            "gravel", "clay", "stone", "andesite", "diorite", "granite", "deepslate", "tuff", "snow_block",
            "netherrack", "end_stone");

    /** Um passo: chegar perto de "onde" (null = agir ja) e fazer a acao. */
    private interface Passo {
        Vec3 onde();

        /** True quando o passo acabou; false para chamar de novo no proximo tick. */
        boolean agir(NpcJogador corpo);

        default double alcance() {
            return 3;
        }
    }

    private final Movimento movimento;
    private final Deque<Passo> passos = new ArrayDeque<>();
    private int tarefa;
    private boolean ativo;
    private int andando;
    private int espera;
    private int duracao;
    private int feitos;
    private String falha;

    public Trabalho(Movimento movimento) {
        this.movimento = movimento;
    }

    public boolean ativo() {
        return ativo;
    }

    /* ---------- montar os trabalhos ---------- */

    private void novo() {
        if (ativo) throw new IllegalStateException("already working; wait or say the stop phrase");
        passos.clear();
        andando = 0;
        espera = 0;
        duracao = 0;
        feitos = 0;
        falha = null;
    }

    /** O que ja tinha no inventario antes: so o que entrar depois e entregue. */
    private final Map<Item, Integer> antes = new HashMap<>();

    private int comecar(NpcJogador corpo) {
        antes.clear();
        antes.putAll(inventario(corpo));
        ativo = true;
        return tarefa = movimento.novoNumero();
    }

    /** Corta a arvore que a pessoa olha, ou a mais proxima. entregarA pode ser null. */
    public int cortarArvore(NpcJogador corpo, ServerPlayer quem, UUID entregarA) {
        novo();
        ServerLevel mundo = corpo.serverLevel();
        BlockPos olhado = olhado(quem);
        Set<BlockPos> arvore = olhado != null ? arvore(mundo, olhado) : null;
        if (arvore == null) {
            BlockPos centro = (quem != null ? quem : corpo).blockPosition();
            arvore = BlockPos.betweenClosedStream(centro.offset(-RAIO, -3, -RAIO), centro.offset(RAIO, 6, RAIO))
                    .map(BlockPos::immutable).filter(p -> mundo.getBlockState(p).is(BlockTags.LOGS))
                    .sorted(Comparator.comparingDouble(p -> p.distSqr(centro)))
                    .map(p -> arvore(mundo, p)).filter(a -> a != null).findFirst().orElse(null);
        }
        if (arvore == null) throw new IllegalStateException("no tree found nearby");
        BlockPos base = arvore.stream().min(Comparator.comparingInt(BlockPos::getY)).orElseThrow();
        arvore.stream().sorted(Comparator.comparingInt(BlockPos::getY))
                .forEach(p -> passos.add(quebrar(base, p, true)));
        passos.add(recolher(base));
        if (entregarA != null) passos.add(entregarNovos(entregarA));
        return comecar(corpo);
    }

    /** O bloco para o qual a pessoa esta olhando. */
    public int quebrarOlhado(NpcJogador corpo, ServerPlayer quem, UUID entregarA) {
        novo();
        BlockPos p = olhado(quem);
        if (p == null) throw new IllegalStateException("you are not looking at a block within reach");
        ServerLevel mundo = corpo.serverLevel();
        BlockState estado = mundo.getBlockState(p);
        conferirQuebravel(mundo, p, estado);
        passos.add(quebrar(p, p, false));
        passos.add(recolher(p));
        if (entregarA != null) passos.add(entregarNovos(entregarA));
        return comecar(corpo);
    }

    /** Quebra um bloco escolhido por um roteiro: so o que a coleta tambem pegaria, plantas, e o que ele mesmo pos. */
    public int quebrarEm(NpcJogador corpo, BlockPos p, boolean foiOProprioRoteiro) {
        novo();
        ServerLevel mundo = corpo.serverLevel();
        BlockState estado = mundo.getBlockState(p);
        if (estado.isAir()) throw new IllegalStateException("there is nothing there");
        conferirQuebravel(mundo, p, estado);
        String id = BuiltInRegistries.BLOCK.getKey(estado.getBlock()).getPath();
        boolean planta = estado.canBeReplaced() || estado.is(BlockTags.CROPS);
        boolean natural = (NATURAIS.contains(id) || id.endsWith("_ore")) && !encostaEmConstrucao(mundo, p);
        if (!foiOProprioRoteiro && !planta && !natural) {
            throw new IllegalStateException("I only break natural blocks away from buildings, and plants");
        }
        passos.add(seContinuar(p, estado.getBlock(), quebrar(p, p, false)));
        passos.add(recolher(p));
        return comecar(corpo);
    }

    /** Se trocaram o bloco enquanto o NPC andava ate ele, nao quebra o que puseram no lugar. */
    private Passo seContinuar(BlockPos p, net.minecraft.world.level.block.Block bloco, Passo passo) {
        return new Passo() {
            public Vec3 onde() {
                return passo.onde();
            }

            public boolean agir(NpcJogador corpo) {
                BlockState agora = corpo.serverLevel().getBlockState(p);
                if (!agora.isAir() && !agora.is(bloco)) throw new IllegalStateException("that block changed");
                return passo.agir(corpo);
            }
        };
    }

    /** Junta "quantos" blocos naturais de um tipo. */
    public int coletar(NpcJogador corpo, String nome, int quantos, UUID entregarA) {
        novo();
        String id = nome.replace("minecraft:", "");
        if (!NATURAIS.contains(id) && !id.endsWith("_ore")) {
            throw new IllegalArgumentException("I only collect natural blocks (dirt, sand, gravel, stone, ores...). "
                    + "For wood use what=tree");
        }
        int n = Math.clamp(quantos <= 0 ? 1 : quantos, 1, COLETA_MAXIMA);
        ServerLevel mundo = corpo.serverLevel();
        BlockPos centro = corpo.blockPosition();
        List<BlockPos> achados = BlockPos.betweenClosedStream(centro.offset(-RAIO, -4, -RAIO),
                        centro.offset(RAIO, 3, RAIO)).map(BlockPos::immutable)
                .filter(p -> BuiltInRegistries.BLOCK.getKey(mundo.getBlockState(p).getBlock()).getPath().equals(id))
                // exposto ao ar, sem estar em cima dele mesmo, e longe de construcao
                .filter(p -> mundo.getBlockState(p.above()).canBeReplaced() && !p.equals(centro.below())
                        && !encostaEmConstrucao(mundo, p))
                .sorted(Comparator.comparingDouble(p -> p.distSqr(centro))).limit(n).toList();
        if (achados.isEmpty()) throw new IllegalStateException("no " + id + " found nearby");
        for (BlockPos p : achados) {
            passos.add(quebrar(p, p, false));
            passos.add(recolher(p));
        }
        if (entregarA != null) passos.add(entregarNovos(entregarA));
        return comecar(corpo);
    }

    /** Acrescenta ao trabalho atual: guardar no bau o que ele juntar. */
    public void guardarNoFim(NpcJogador corpo, ServerPlayer quem) {
        BlockPos bau = bau(corpo, quem);
        passos.add(noBau(bau, quem, (c, corpo2) -> {
            int[] n = {0};
            inventario(corpo2).forEach((item, agora) -> {
                int novos = agora - antes.getOrDefault(item, 0);
                if (novos > 0) n[0] += mover(corpo2.getInventory(), c, i -> i == item, novos);
            });
            return n[0];
        }));
    }

    public int recolherItens(NpcJogador corpo) {
        novo();
        List<ItemEntity> itens = corpo.level().getEntitiesOfClass(ItemEntity.class,
                corpo.getBoundingBox().inflate(RAIO, 4, RAIO));
        if (itens.isEmpty()) throw new IllegalStateException("no items on the ground nearby");
        itens.stream().sorted(Comparator.comparingDouble(corpo::distanceToSqr)).limit(16)
                .forEach(i -> passos.add(irPegar(i)));
        return comecar(corpo);
    }

    /** item null = tudo; quantos 0 = todos. */
    public int entregarItens(NpcJogador corpo, UUID para, String item, int quantos) {
        novo();
        Predicate<Item> qual = filtro(item);
        if (contar(corpo, qual) == 0) throw new IllegalStateException(semItem(item));
        passos.add(entregar(para, qual, quantos));
        return comecar(corpo);
    }

    public int guardar(NpcJogador corpo, ServerPlayer quem, String item, int quantos) {
        novo();
        Predicate<Item> qual = filtro(item);
        if (contar(corpo, qual) == 0) throw new IllegalStateException(semItem(item));
        BlockPos bau = bau(corpo, quem);
        passos.add(noBau(bau, quem, (c, corpo2) -> mover(corpo2.getInventory(), c, qual, quantos)));
        return comecar(corpo);
    }

    public int pegarDoBau(NpcJogador corpo, ServerPlayer quem, String item, int quantos, UUID entregarA) {
        novo();
        Predicate<Item> qual = filtro(item);
        BlockPos bau = bau(corpo, quem);
        passos.add(noBau(bau, quem, (c, corpo2) -> mover(c, corpo2.getInventory(), qual, quantos)));
        if (entregarA != null) passos.add(entregarNovos(entregarA));
        return comecar(corpo);
    }

    /* ---------- passos ---------- */

    private Passo quebrar(BlockPos perto, BlockPos alvo, boolean tronco) {
        return new Passo() {
            public Vec3 onde() {
                return Vec3.atBottomCenterOf(perto);
            }

            public boolean agir(NpcJogador corpo) {
                ServerLevel mundo = corpo.serverLevel();
                BlockState estado = mundo.getBlockState(alvo);
                if (estado.isAir() || (tronco && !estado.is(BlockTags.LOGS))) return true;
                conferirQuebravel(mundo, alvo, estado);
                if (!corpo.isCreative() && estado.requiresCorrectToolForDrops()
                        && !corpo.getMainHandItem().isCorrectToolForDrops(estado) && !pegarFerramenta(corpo, estado)) {
                    throw new IllegalStateException("I have no tool that can collect this block");
                }
                BlockEntity entidade = mundo.getBlockEntity(alvo);
                // respeita protecao do spawn e mods de terreno
                if (!mundo.mayInteract(corpo, alvo) || !PlayerBlockBreakEvents.BEFORE.invoker()
                        .beforeBlockBreak(mundo, corpo, alvo, estado, entidade)) {
                    throw new IllegalStateException("this block is protected");
                }
                corpo.lookAt(EntityAnchorArgument.Anchor.EYES, alvo.getCenter());
                corpo.swing(InteractionHand.MAIN_HAND, true);
                if (mundo.destroyBlock(alvo, true, corpo)) feitos++;
                espera = TICKS_POR_BLOCO;
                return true;
            }
        };
    }

    private Passo recolher(BlockPos onde) {
        return new Passo() {
            public Vec3 onde() {
                return null;
            }

            public boolean agir(NpcJogador corpo) {
                // puxa o que caiu aqui perto (o jogo so deixa pegar depois de um instante)
                for (ItemEntity i : corpo.level().getEntitiesOfClass(ItemEntity.class,
                        new net.minecraft.world.phys.AABB(onde).inflate(4, 8, 4))) {
                    i.setNoPickUpDelay();
                    i.playerTouch(corpo);
                }
                return true;
            }
        };
    }

    private Passo irPegar(ItemEntity item) {
        return new Passo() {
            public Vec3 onde() {
                return item.isAlive() ? item.position() : null;
            }

            public double alcance() {
                return 1;
            }

            public boolean agir(NpcJogador corpo) {
                if (item.isAlive()) {
                    item.setNoPickUpDelay();
                    item.playerTouch(corpo);
                    feitos++;
                } else if (corpo.distanceToSqr(item) < 9) {
                    // ja foi recolhido ao encostar nele durante a caminhada
                    feitos++;
                }
                return true;
            }
        };
    }

    private Passo entregar(UUID para, Predicate<Item> qual, int quantos) {
        return new Passo() {
            public Vec3 onde() {
                ServerPlayer p = servidor.getPlayerList().getPlayer(para);
                return p == null ? null : p.position();
            }

            public boolean agir(NpcJogador corpo) {
                ServerPlayer p = servidor.getPlayerList().getPlayer(para);
                if (p == null || p.level() != corpo.level()) throw new IllegalStateException("the player is gone");
                corpo.lookAt(EntityAnchorArgument.Anchor.EYES, p.getEyePosition());
                feitos += mover(corpo.getInventory(), p.getInventory(), qual, quantos);
                p.containerMenu.broadcastChanges();
                return true;
            }
        };
    }

    /** Entrega so o que este trabalho juntou, nao o resto do inventario. */
    private Passo entregarNovos(UUID para) {
        return new Passo() {
            public Vec3 onde() {
                ServerPlayer p = servidor.getPlayerList().getPlayer(para);
                return p == null ? null : p.position();
            }

            public boolean agir(NpcJogador corpo) {
                ServerPlayer p = servidor.getPlayerList().getPlayer(para);
                if (p == null || p.level() != corpo.level()) throw new IllegalStateException("the player is gone");
                corpo.lookAt(EntityAnchorArgument.Anchor.EYES, p.getEyePosition());
                inventario(corpo).forEach((item, agora) -> {
                    int novos = agora - antes.getOrDefault(item, 0);
                    if (novos > 0) feitos += mover(corpo.getInventory(), p.getInventory(), i -> i == item, novos);
                });
                p.containerMenu.broadcastChanges();
                return true;
            }
        };
    }

    private static Map<Item, Integer> inventario(NpcJogador corpo) {
        Map<Item, Integer> r = new HashMap<>();
        for (int i = 0; i < corpo.getInventory().getContainerSize(); i++) {
            ItemStack s = corpo.getInventory().getItem(i);
            if (!s.isEmpty() && !emprestado(s)) r.merge(s.getItem(), s.getCount(), Integer::sum);
        }
        return r;
    }

    private interface NoBau {
        int fazer(Container bau, NpcJogador corpo);
    }

    private Passo noBau(BlockPos pos, ServerPlayer quem, NoBau acao) {
        return new Passo() {
            public Vec3 onde() {
                return Vec3.atBottomCenterOf(pos);
            }

            public boolean agir(NpcJogador corpo) {
                Container c = container(corpo.serverLevel(), pos);
                if (c == null) throw new IllegalStateException("the chest is gone");
                if (!Terreno.podeUsar(corpo.serverLevel(), quem, corpo, pos)) {
                    throw new IllegalStateException("protected chest");
                }
                corpo.lookAt(EntityAnchorArgument.Anchor.EYES, pos.getCenter());
                corpo.swing(InteractionHand.MAIN_HAND, true);
                int n = acao.fazer(c, corpo);
                c.setChanged();
                if (n == 0) throw new IllegalStateException("nothing was moved (empty, full, or no such item)");
                feitos += n;
                return true;
            }
        };
    }

    /* ---------- andamento ---------- */

    private MinecraftServer servidor;

    /** movimentoFim: o fim de um andar; se era um passo deste trabalho, e consumido aqui. */
    public Movimento.Fim consumir(Movimento.Fim movimentoFim) {
        if (!ativo || movimentoFim == null || movimentoFim.tarefa() != andando) return movimentoFim;
        andando = 0;
        if (!movimentoFim.ok()) falha = movimentoFim.motivo();
        return null;
    }

    public Movimento.Fim tick(MinecraftServer server, NpcJogador corpo) {
        if (!ativo) return null;
        servidor = server;
        if (corpo == null || corpo.morreu()) return encerrar(false, "gone");
        if (++duracao > DURACAO_MAXIMA) return encerrar(false, "timeout");
        if (falha != null) return encerrar(false, falha);
        if (andando != 0) return null;
        if (espera > 0) {
            espera--;
            return null;
        }
        Passo passo = passos.peek();
        if (passo == null) return encerrar(feitos > 0, feitos > 0 ? "done" : "nothing");
        Vec3 onde = passo.onde();
        if (onde != null) {
            double horizontal = Math.hypot(onde.x - corpo.getX(), onde.z - corpo.getZ());
            if (horizontal > passo.alcance() + 0.5 || Math.abs(onde.y - corpo.getY()) > 12) {
                andando = movimento.irAte(onde, passo.alcance());
                return null;
            }
        }
        try {
            if (passo.agir(corpo)) passos.poll();
        } catch (IllegalStateException e) {
            return encerrar(false, e.getMessage().contains("tool") ? "no_tool" : "blocked");
        }
        return null;
    }

    private Movimento.Fim encerrar(boolean ok, String motivo) {
        if (!ativo) return null;
        ativo = false;
        passos.clear();
        andando = 0;
        return new Movimento.Fim(tarefa, "work", ok, motivo);
    }

    public Movimento.Fim parar(NpcJogador corpo) {
        if (ativo) movimento.parar(corpo, "cancelled");
        return encerrar(false, "cancelled");
    }

    /* ---------- regras ---------- */

    private static void conferirQuebravel(ServerLevel mundo, BlockPos p, BlockState estado) {
        if (estado.getDestroySpeed(mundo, p) < 0 || !estado.getFluidState().isEmpty()) {
            throw new IllegalStateException("that block cannot be broken");
        }
        if (mundo.getBlockEntity(p) != null) {
            throw new IllegalStateException("I do not break chests or other blocks that keep things inside");
        }
    }

    private static boolean encostaEmConstrucao(ServerLevel mundo, BlockPos p) {
        return BlockPos.betweenClosedStream(p.offset(-1, -1, -1), p.offset(1, 1, 1)).anyMatch(v ->
                DE_CONSTRUCAO.matcher(BuiltInRegistries.BLOCK.getKey(mundo.getBlockState(v).getBlock()).getPath())
                        .matches());
    }

    /** Os troncos ligados a este, se for uma arvore (tem folhas naturais); senao null. */
    private static Set<BlockPos> arvore(ServerLevel mundo, BlockPos inicio) {
        if (!mundo.getBlockState(inicio).is(BlockTags.LOGS)) return null;
        Set<BlockPos> troncos = new HashSet<>();
        Deque<BlockPos> fila = new ArrayDeque<>(List.of(inicio));
        boolean folhas = false;
        while (!fila.isEmpty() && troncos.size() < TRONCOS_MAXIMOS) {
            BlockPos p = fila.poll();
            if (!troncos.add(p)) continue;
            for (BlockPos v : BlockPos.betweenClosed(p.offset(-1, -1, -1), p.offset(1, 1, 1))) {
                BlockState e = mundo.getBlockState(v);
                if (e.is(BlockTags.LOGS) && !troncos.contains(v)) fila.add(v.immutable());
                else if (e.getBlock() instanceof LeavesBlock && !e.getValue(LeavesBlock.PERSISTENT)) folhas = true;
            }
        }
        return folhas && troncos.stream().noneMatch(p -> encostaEmConstrucao(mundo, p)) ? troncos : null;
    }

    private static BlockPos olhado(ServerPlayer quem) {
        if (quem == null) return null;
        HitResult h = quem.pick(6, 0, false);
        return h.getType() == HitResult.Type.BLOCK ? ((BlockHitResult) h).getBlockPos() : null;
    }

    private static Container container(ServerLevel mundo, BlockPos p) {
        BlockState e = mundo.getBlockState(p);
        if (e.getBlock() instanceof ChestBlock bau) return ChestBlock.getContainer(bau, e, mundo, p, true);
        return mundo.getBlockEntity(p) instanceof Container c ? c : null;
    }

    /** O bau que a pessoa olha, ou o bau (ou barril) mais perto dela. */
    private static BlockPos bau(NpcJogador corpo, ServerPlayer quem) {
        ServerLevel mundo = corpo.serverLevel();
        BlockPos olhado = olhado(quem);
        if (olhado != null && container(mundo, olhado) != null) return olhado;
        BlockPos centro = (quem != null ? quem : corpo).blockPosition();
        return BlockPos.betweenClosedStream(centro.offset(-8, -3, -8), centro.offset(8, 3, 8))
                .map(BlockPos::immutable).filter(p -> mundo.getBlockEntity(p) != null && container(mundo, p) != null)
                .filter(p -> mundo.getBlockState(p).getBlock() instanceof ChestBlock
                        || mundo.getBlockState(p).is(net.minecraft.world.level.block.Blocks.BARREL))
                .min(Comparator.comparingDouble(p -> p.distSqr(centro)))
                .orElseThrow(() -> new IllegalStateException("no chest nearby"));
    }

    private static boolean pegarFerramenta(NpcJogador corpo, BlockState estado) {
        var inv = corpo.getInventory();
        for (int i = 0; i < 9; i++) {
            if (inv.getItem(i).isCorrectToolForDrops(estado)) {
                inv.selected = i;
                return true;
            }
        }
        return false;
    }

    private static Predicate<Item> filtro(String item) {
        if (item == null || item.isBlank() || item.equals("all")) return i -> true;
        String id = item.strip().toLowerCase().replace("minecraft:", "");
        return i -> BuiltInRegistries.ITEM.getKey(i).getPath().equals(id);
    }

    private static String semItem(String item) {
        return item == null || item.isBlank() || item.equals("all") ? "my inventory is empty"
                : "I do not have " + item;
    }

    /** Machado que o combate criou no criativo: nunca vai para ninguem. */
    static boolean emprestado(ItemStack s) {
        var dados = s.get(DataComponents.CUSTOM_DATA);
        return dados != null && dados.copyTag().getBoolean("companheiro:temp");
    }

    private static int contar(NpcJogador corpo, Predicate<Item> qual) {
        int n = 0;
        for (int i = 0; i < corpo.getInventory().getContainerSize(); i++) {
            ItemStack s = corpo.getInventory().getItem(i);
            if (!s.isEmpty() && !emprestado(s) && qual.test(s.getItem())) n += s.getCount();
        }
        return n;
    }

    /** Move de um inventario para outro, sem criar nem perder nada. Devolve quantos foram. */
    private static int mover(Container de, Container para, Predicate<Item> qual, int quantos) {
        int falta = quantos <= 0 ? Integer.MAX_VALUE : quantos;
        int movidos = 0;
        // no inventario de um jogador, so os 36 espacos comuns recebem
        int limite = para instanceof net.minecraft.world.entity.player.Inventory ? 36 : para.getContainerSize();
        for (int i = 0; i < de.getContainerSize() && falta > 0; i++) {
            ItemStack origem = de.getItem(i);
            if (origem.isEmpty() || emprestado(origem) || !qual.test(origem.getItem())) continue;
            for (int j = 0; j < limite && falta > 0 && !origem.isEmpty(); j++) {
                ItemStack destino = para.getItem(j);
                if (!destino.isEmpty() && !ItemStack.isSameItemSameComponents(origem, destino)) continue;
                int cabe = origem.getMaxStackSize() - destino.getCount();
                int n = Math.min(Math.min(cabe, falta), origem.getCount());
                if (n <= 0) continue;
                if (destino.isEmpty()) para.setItem(j, origem.split(n));
                else {
                    destino.grow(n);
                    origem.shrink(n);
                }
                falta -= n;
                movidos += n;
            }
        }
        de.setChanged();
        para.setChanged();
        return movidos;
    }
}
