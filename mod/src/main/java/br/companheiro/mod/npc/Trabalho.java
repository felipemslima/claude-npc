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
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.entity.BannerBlockEntity;
import net.minecraft.world.level.block.entity.BedBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.ArrayList;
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
    private static final int TRONCOS_MAXIMOS = 320;
    private static final int COLETA_MAXIMA = 64;
    private static final int DURACAO_MAXIMA = 20 * 120;

    /** Blocos que dizem "isto foi feito por alguem": nao se coleta encostado neles. */
    private static final Pattern DE_CONSTRUCAO = Pattern.compile(
            ".*(planks|glass|door|stairs|slab|fence|wall|wool|carpet|bricks|torch|lantern|chest|barrel|rail|_bed|stripped|"
                    + "sign|ladder|furnace|crafting_table|concrete|terracotta|polished|smooth(?!_basalt)|chiseled|cut_).*");
    /** Luz solta (mina, caverna) nao diz que ha uma construcao. */
    private static final Pattern LUZ_SOLTA = Pattern.compile("(.*_)?(torch|lantern)");
    /** Quantos blocos construidos encostados fazem uma construcao. */
    private static final int BLOCOS_DE_CONSTRUCAO = 3;

    static boolean contaComoConstrucao(String id) {
        return DE_CONSTRUCAO.matcher(id).matches() && !LUZ_SOLTA.matcher(id).matches();
    }

    /** Falso quando o dono desligou proteger_construcoes no config do mod. */
    public boolean protegerConstrucoes = true;
    /** Quem pediu a coleta: as protecoes de terreno valem para ele tambem. */
    private ServerPlayer pedinte;
    private static final Set<String> NATURAIS = Set.of("dirt", "grass_block", "coarse_dirt", "sand", "red_sand",
            "gravel", "clay", "stone", "andesite", "diorite", "granite", "deepslate", "tuff", "snow_block",
            "netherrack", "end_stone", "calcite", "smooth_basalt", "basalt", "blackstone", "dripstone_block",
            "sandstone", "red_sandstone", "rooted_dirt", "podzol", "mycelium", "mud", "moss_block", "packed_ice",
            "magma_block", "amethyst_block", "raw_iron_block", "raw_copper_block", "infested_stone",
            "infested_deepslate");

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
    /** Ticks que resta para a ida ate um bloco que ele ainda nao ve; 0 = andar sem prazo. */
    private int prazoDaAproximacao;
    private int espera;
    private int duracao;
    private int limite = DURACAO_MAXIMA;
    private int feitos;
    private String falha;
    /** Por que o ultimo passo falhou (texto do jogo), para o roteiro ler. */
    private String detalhe;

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
        limite = DURACAO_MAXIMA;
        feitos = 0;
        falha = null;
        detalhe = null;
        resultado = null;
        pedinte = null;
        quedas.clear();
        prazoDaAproximacao = 0;
    }

    /** O que ja tinha no inventario antes: so o que entrar depois e entregue. */
    private final List<ItemStack> antes = new ArrayList<>();
    /** O que caiu dos blocos que ele quebrou neste trabalho: so isso e puxado. */
    private final Set<ItemEntity> quedas = new HashSet<>();

    /** Das casas 36 em diante ficam a armadura e a outra mao. */
    private static final int CASAS_COMUNS = 36;

    /** Sobe n blocos pondo um embaixo de si. */
    public int pilar(NpcJogador corpo, ServerPlayer quem, int n) {
        novo();
        Pilar torre = new Pilar(quem, n);
        passos.add(new Passo() {
            public Vec3 onde() {
                return null;
            }
            public boolean agir(NpcJogador c) {
                String r = torre.tick(c);
                if (r == null) return false;
                if (!r.isEmpty()) {
                    throw new IllegalStateException(r + " (went up " + torre.feitos() + " blocks)");
                }
                feitos++;
                return true;
            }
        });
        return comecar(corpo);
    }

    private int comecar(NpcJogador corpo) {
        antes.clear();
        antes.addAll(inventario(corpo));
        ativo = true;
        return tarefa = movimento.novoNumero();
    }

    /** Corta a arvore que a pessoa olha, ou a mais proxima. entregarA pode ser null. */
    public int cortarArvore(NpcJogador corpo, ServerPlayer quem, UUID entregarA) {
        novo();
        pedinte = quem;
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
        passos.add(recolher());
        replantar(base, mundo.getBlockState(base).getBlock());
        if (entregarA != null) passos.add(entregarNovos(entregarA));
        return comecar(corpo);
    }

    /** Depois de cortar, planta a muda daquela madeira, se ele tiver uma. Carvalho escuro pede quatro: fica. */
    private void replantar(BlockPos base, Block tronco) {
        String madeira = BuiltInRegistries.BLOCK.getKey(tronco).getPath().replace("_log", "");
        if (madeira.equals("dark_oak")) return;
        passos.add(new Passo() {
            public Vec3 onde() {
                return Vec3.atBottomCenterOf(base);
            }

            public boolean agir(NpcJogador c) {
                ServerLevel mundo = c.serverLevel();
                for (ItemStack s : c.getInventory().items) {
                    if (!(s.getItem() instanceof net.minecraft.world.item.BlockItem item)) continue;
                    String nome = BuiltInRegistries.BLOCK.getKey(item.getBlock()).getPath();
                    if (!nome.equals(madeira + "_sapling") && !nome.equals(madeira + "_propagule")) continue;
                    BlockState muda = item.getBlock().defaultBlockState();
                    if (mundo.getBlockState(base).isAir() && muda.canSurvive(mundo, base)
                            && Terreno.podeAlterar(mundo, pedinte, c, base) && mundo.setBlockAndUpdate(base, muda)) {
                        s.shrink(1);
                    }
                    break;
                }
                return true;
            }
        });
    }

    /* ---------- fazenda ---------- */

    private static final int RAIO_DA_FAZENDA = 16;
    private static final int COLHEITA_MAXIMA = 128;

    /** Colhe so o maduro: plantacoes (replantando) e berries e apricorns do Cobblemon (clicando, sem quebrar). */
    public int colher(NpcJogador corpo, ServerPlayer quem, String nome) {
        novo();
        pedinte = quem;
        ServerLevel mundo = corpo.serverLevel();
        BlockPos centro = corpo.blockPosition();
        String filtro = nome == null ? "" : nome.replace("minecraft:", "").replace("cobblemon:", "");
        List<BlockPos> maduros = BlockPos.betweenClosedStream(centro.offset(-RAIO_DA_FAZENDA, -4, -RAIO_DA_FAZENDA),
                        centro.offset(RAIO_DA_FAZENDA, 8, RAIO_DA_FAZENDA)).map(BlockPos::immutable)
                .filter(p -> maduro(mundo.getBlockState(p))
                        && (filtro.isEmpty() || nomeDe(mundo.getBlockState(p)).contains(filtro))
                        && !Terreno.protegida(mundo, p))
                .sorted(Comparator.comparingDouble(p -> p.distSqr(centro))).limit(COLHEITA_MAXIMA).toList();
        if (maduros.isEmpty()) throw new IllegalStateException("nothing ripe to harvest nearby");
        limite = 20 * 60 * 10;
        maduros.forEach(p -> passos.add(seDerParaVer(colherUm(p))));
        passos.add(recolher());
        return comecar(corpo);
    }

    private static boolean doCobblemon(BlockState estado) {
        var chave = BuiltInRegistries.BLOCK.getKey(estado.getBlock());
        return chave.getNamespace().equals("cobblemon")
                && (chave.getPath().endsWith("_berry") || chave.getPath().endsWith("_apricorn"));
    }

    static boolean maduro(BlockState estado) {
        if (estado.getBlock() instanceof net.minecraft.world.level.block.CropBlock plantacao) return plantacao.isMaxAge(estado);
        if (estado.getBlock() != net.minecraft.world.level.block.Blocks.NETHER_WART && !doCobblemon(estado)) return false;
        for (var p : estado.getProperties()) {
            if (p instanceof net.minecraft.world.level.block.state.properties.IntegerProperty idade && p.getName().equals("age")) {
                return estado.getValue(idade).equals(java.util.Collections.max(idade.getPossibleValues()));
            }
        }
        return false;
    }

    private Passo colherUm(BlockPos p) {
        return new Passo() {
            public Vec3 onde() {
                return Vec3.atBottomCenterOf(p);
            }

            public boolean agir(NpcJogador c) {
                ServerLevel mundo = c.serverLevel();
                BlockState estado = mundo.getBlockState(p);
                if (!maduro(estado)) return true;
                if (!alcancaEVe(c, p, true)) throw new IllegalStateException("I cannot reach or see " + descrever(mundo, p));
                if (!Terreno.podeAlterar(mundo, pedinte, c, p)) throw new IllegalStateException("this block is protected");
                var area = new net.minecraft.world.phys.AABB(p).inflate(2.5);
                Set<ItemEntity> jaEstavam = new HashSet<>(mundo.getEntitiesOfClass(ItemEntity.class, area));
                c.lookAt(EntityAnchorArgument.Anchor.EYES, p.getCenter());
                c.swing(InteractionHand.MAIN_HAND, true);
                if (doCobblemon(estado)) {
                    c.gameMode.useItemOn(c, mundo, c.getMainHandItem(), InteractionHand.MAIN_HAND,
                            new BlockHitResult(p.getCenter(), net.minecraft.core.Direction.UP, p, false));
                    feitos++;
                } else if (PlayerBlockBreakEvents.BEFORE.invoker().beforeBlockBreak(mundo, c, p, estado, null)) {
                    ItemStack semente = estado.getBlock().getCloneItemStack(mundo, p, estado);
                    if (mundo.destroyBlock(p, true, c)) {
                        feitos++;
                        for (ItemEntity i : mundo.getEntitiesOfClass(ItemEntity.class, area)) {
                            if (!jaEstavam.contains(i)) {
                                i.setNoPickUpDelay();
                                i.playerTouch(c);
                            }
                        }
                        // replanta com uma semente que ele tem: nunca do nada
                        int casa = c.getInventory().findSlotMatchingItem(semente);
                        BlockState nova = estado.getBlock().defaultBlockState();
                        if (casa >= 0 && nova.canSurvive(mundo, p) && mundo.setBlockAndUpdate(p, nova)) {
                            c.getInventory().removeItem(casa, 1);
                        }
                    }
                }
                for (ItemEntity i : mundo.getEntitiesOfClass(ItemEntity.class, area)) {
                    if (!jaEstavam.contains(i)) quedas.add(i);
                }
                return true;
            }
        };
    }

    /* ---------- mineracao ---------- */

    private static final int TUNEL_MAXIMO = 64;
    private static final int DESCIDA_MAXIMA = 96;
    private static final int TOCHA_A_CADA = 6;

    /** A ultima mineracao que nao acabou, para retomar de onde parou. */
    private Mina mina;

    private static final class Mina {
        net.minecraft.core.Direction rumo;
        String dimensao;
        BlockPos pe;
        int alturaFinal;
        int falta;
        int passos;
    }

    /** Escada ate a altura y e depois tunel, so com o minerio que aparece. y null = continuar a ultima. */
    public int minerar(NpcJogador corpo, ServerPlayer quem, Integer y, int comprimento, String direcao) {
        novo();
        pedinte = quem;
        ServerLevel mundo = corpo.serverLevel();
        String dimensao = mundo.dimension().location().toString();
        Mina m = mina;
        if (y != null || m == null || !m.dimensao.equals(dimensao)) {
            if (y == null) throw new IllegalStateException("say the height (y) to mine to");
            m = new Mina();
            m.rumo = direcao == null || direcao.isBlank() ? (quem != null ? quem : corpo).getDirection()
                    : net.minecraft.core.Direction.byName(direcao.toLowerCase(java.util.Locale.ROOT));
            if (m.rumo == null || m.rumo.getAxis().isVertical()) {
                throw new IllegalArgumentException("direction must be north, south, east or west");
            }
            m.dimensao = dimensao;
            m.pe = corpo.blockPosition();
            m.alturaFinal = Math.max(y, mundo.getMinBuildHeight() + 5);
            if (m.alturaFinal > m.pe.getY()) throw new IllegalStateException("that height is above me; I only dig down or straight");
            if (m.pe.getY() - m.alturaFinal > DESCIDA_MAXIMA) {
                throw new IllegalStateException("too deep for one job: at most " + DESCIDA_MAXIMA + " blocks down");
            }
            m.falta = Math.clamp(comprimento <= 0 ? 16 : comprimento, 1, TUNEL_MAXIMO);
            mina = m;
        }
        limite = 20 * 60 * 15;
        if (corpo.blockPosition().distSqr(m.pe) > 2) passos.add(andarAte(m.pe));
        passos.add(planejarMina(m));
        return comecar(corpo);
    }

    private Passo andarAte(BlockPos p) {
        return new Passo() {
            public Vec3 onde() {
                return Vec3.atBottomCenterOf(p);
            }

            public double alcance() {
                return 0.3;
            }

            public boolean agir(NpcJogador c) {
                if (c.blockPosition().distSqr(p) > 2) throw new IllegalStateException("I cannot reach the mine at " + p.toShortString());
                return true;
            }
        };
    }

    /** Um degrau ou um bloco de tunel de cada vez: confere, quebra, anda e poe a si mesmo de novo na fila. */
    private Passo planejarMina(Mina m) {
        return new Passo() {
            private int vezes;

            public Vec3 onde() {
                return null;
            }

            public boolean agir(NpcJogador c) {
                ServerLevel mundo = c.serverLevel();
                boolean descendo = m.pe.getY() > m.alturaFinal;
                if (!descendo && m.falta <= 0) {
                    mina = null;
                    return true;
                }
                BlockPos frente = m.pe.relative(m.rumo);
                BlockPos novoPe = descendo ? frente.below() : frente;
                List<BlockPos> cavar = descendo ? List.of(frente.above(), frente, novoPe) : List.of(frente.above(), frente);
                for (BlockPos p : cavar) semLiquido(mundo, p);
                if (mundo.getBlockState(novoPe.below()).getCollisionShape(mundo, novoPe.below()).isEmpty()) {
                    throw new IllegalStateException("there is a cave or a drop ahead at " + novoPe.below().toShortString());
                }
                List<BlockPos> cheios = cavar.stream()
                        .filter(p -> !mundo.getBlockState(p).getCollisionShape(mundo, p).isEmpty()).toList();
                if (!cheios.isEmpty()) {
                    // cascalho e areia caem de novo no buraco: volta aqui ate ficar livre
                    if (++vezes > 40) throw new IllegalStateException("the tunnel keeps filling up at " + frente.toShortString());
                    cheios.forEach(p -> passos.add(quebrar(p, p, false)));
                    passos.add(recolher());
                    passos.add(this);
                    // este passo sai da frente da fila ao voltar true; a copia no fim e a proxima vez
                    return true;
                }
                passos.add(andarAte(novoPe));
                passos.add(new Passo() {
                    public Vec3 onde() {
                        return null;
                    }

                    public boolean agir(NpcJogador corpo) {
                        m.pe = novoPe;
                        m.passos++;
                        if (!descendo) m.falta--;
                        if (m.passos % TOCHA_A_CADA == 0) tocha(corpo, novoPe);
                        List<BlockPos> minerios = expostos(corpo, List.of(novoPe, novoPe.above()));
                        minerios.forEach(p -> passos.add(seDerParaVer(quebrar(p, p, false))));
                        if (!minerios.isEmpty()) passos.add(recolher());
                        passos.add(planejarMina(m));
                        return true;
                    }
                });
                return true;
            }
        };
    }

    private static void semLiquido(ServerLevel mundo, BlockPos p) {
        if (!mundo.getFluidState(p).isEmpty()) throw new IllegalStateException("stopped before liquid at " + p.toShortString());
        for (net.minecraft.core.Direction d : net.minecraft.core.Direction.values()) {
            BlockPos v = p.relative(d);
            if (!mundo.getFluidState(v).isEmpty()) {
                throw new IllegalStateException("stopped before liquid (water or lava) at " + v.toShortString());
            }
        }
    }

    /** Minerio encostado no vazio do tunel (nunca atras de parede) e sem liquido em volta. */
    private List<BlockPos> expostos(NpcJogador corpo, List<BlockPos> vazios) {
        ServerLevel mundo = corpo.serverLevel();
        List<BlockPos> achados = new ArrayList<>();
        for (BlockPos vazio : vazios) {
            for (net.minecraft.core.Direction d : net.minecraft.core.Direction.values()) {
                BlockPos p = vazio.relative(d).immutable();
                String nome = nomeDe(mundo.getBlockState(p));
                if (!nome.endsWith("_ore") && !nome.equals("ancient_debris") || achados.contains(p)
                        || Terreno.protegida(mundo, p)) continue;
                if (nome.contains("diamond")) achouDiamante = p;
                // o chao onde ele pisa fica
                if (p.equals(vazios.get(0).below())) continue;
                if (java.util.Arrays.stream(net.minecraft.core.Direction.values())
                        .allMatch(l -> mundo.getFluidState(p.relative(l)).isEmpty())) achados.add(p);
            }
        }
        return achados;
    }

    /** Ultimo diamante visto, para o aviso de evento; consumido por quem avisa. */
    private BlockPos achouDiamante;

    public BlockPos diamanteVisto() {
        BlockPos p = achouDiamante;
        achouDiamante = null;
        return p;
    }

    private void tocha(NpcJogador c, BlockPos p) {
        ServerLevel mundo = c.serverLevel();
        int casa = c.getInventory().findSlotMatchingItem(new ItemStack(net.minecraft.world.item.Items.TORCH));
        var luz = net.minecraft.world.level.block.Blocks.TORCH.defaultBlockState();
        if (casa < 0 || !mundo.getBlockState(p).isAir() || !luz.canSurvive(mundo, p)
                || !Terreno.podeAlterar(mundo, pedinte, c, p)) return;
        if (mundo.setBlockAndUpdate(p, luz)) c.getInventory().removeItem(casa, 1);
    }

    /** O bloco para o qual a pessoa esta olhando. */
    public int quebrarOlhado(NpcJogador corpo, ServerPlayer quem, UUID entregarA) {
        novo();
        BlockPos p = olhado(quem);
        if (p == null) throw new IllegalStateException("you are not looking at a block within reach");
        pedinte = quem;
        ServerLevel mundo = corpo.serverLevel();
        BlockState estado = mundo.getBlockState(p);
        conferirQuebravel(mundo, p, estado);
        passos.add(quebrar(p, p, false));
        passos.add(recolher());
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
        if (protegerConstrucoes && !foiOProprioRoteiro && !planta && !Terreno.liberada(mundo, p)) {
            boolean luz = LUZ_SOLTA.matcher(id).matches();
            boolean natural = luz || NATURAIS.contains(id) || id.endsWith("_ore")
                    || (estado.is(BlockTags.LOGS) && arvore(mundo, p) != null);
            if (!natural) {
                throw new IllegalStateException("protected: " + descrever(mundo, p) + " is not a natural block"
                        + SOBRE_A_PROTECAO);
            }
            String perto = construcaoPerto(mundo, p);
            if (perto != null) {
                throw new IllegalStateException("protected: " + descrever(mundo, p) + " touches a building ("
                        + perto + ")" + SOBRE_A_PROTECAO);
            }
        }
        Set<BlockPos> daArvore = !foiOProprioRoteiro && estado.is(BlockTags.LOGS) ? arvore(mundo, p) : null;
        if (daArvore == null) {
            passos.add(seContinuar(p, estado.getBlock(), quebrar(p, p, false)));
        } else {
            // arvore natural: o que esta acima vem junto, senao sobra um pedaco flutuando que ninguem alcanca.
            // Para os altos basta chegar embaixo; o que encosta numa construcao fica.
            BlockPos pe = new BlockPos(p.getX(), Math.min(p.getY(), corpo.blockPosition().getY() + 1), p.getZ());
            passos.add(seContinuar(p, estado.getBlock(), quebrar(pe, p, true)));
            daArvore.stream()
                    .filter(v -> v.getY() >= p.getY() && !v.equals(p) && mundo.getBlockState(v).is(estado.getBlock())
                            && construcaoPerto(mundo, v) == null)
                    .sorted(Comparator.comparingInt(BlockPos::getY))
                    .forEach(v -> passos.add(seContinuar(v, estado.getBlock(), quebrar(pe, v, true))));
        }
        passos.add(recolher());
        return comecar(corpo);
    }

    /** Numa coleta, o bloco que nao da para alcancar fica para tras em vez de parar tudo. */
    private Passo seDerParaVer(Passo passo) {
        return new Passo() {
            public Vec3 onde() {
                return passo.onde();
            }

            public boolean agir(NpcJogador corpo) {
                try {
                    return passo.agir(corpo);
                } catch (IllegalStateException e) {
                    if (String.valueOf(e.getMessage()).startsWith("I cannot reach")) return true;
                    throw e;
                }
            }
        };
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
    public int coletar(NpcJogador corpo, ServerPlayer quem, String nome, int quantos, UUID entregarA) {
        novo();
        pedinte = quem;
        String id = nome.replace("minecraft:", "");
        if (protegerConstrucoes && !NATURAIS.contains(id) && !id.endsWith("_ore")
                && !Terreno.liberada(corpo.serverLevel(), corpo.blockPosition())) {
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
                        && !Terreno.protegida(mundo, p)
                        && !(protegerConstrucoes && !Terreno.liberada(mundo, p) && construcaoPerto(mundo, p) != null))
                .sorted(Comparator.comparingDouble(p -> p.distSqr(centro))).limit(n).toList();
        if (achados.isEmpty()) throw new IllegalStateException("no " + id + " found nearby");
        for (BlockPos p : achados) {
            passos.add(seDerParaVer(quebrar(p, p, false)));
            passos.add(recolher());
        }
        if (entregarA != null) passos.add(entregarNovos(entregarA));
        return comecar(corpo);
    }

    /** Acrescenta ao trabalho atual: guardar no bau o que ele juntar. */
    public void guardarNoFim(NpcJogador corpo, ServerPlayer quem) {
        BlockPos bau = bau(corpo, quem);
        passos.add(noBau(bau, quem, (c, corpo2) -> moverNovos(corpo2, c)));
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
        int ate = ate(item);
        if (contar(corpo, qual, ate) == 0) throw new IllegalStateException(semItem(item));
        passos.add(entregar(para, qual, quantos, ate));
        return comecar(corpo);
    }

    public int guardar(NpcJogador corpo, ServerPlayer quem, String item, int quantos) {
        novo();
        Predicate<Item> qual = filtro(item);
        int ate = ate(item);
        if (contar(corpo, qual, ate) == 0) throw new IllegalStateException(semItem(item));
        BlockPos bau = bau(corpo, quem);
        passos.add(noBau(bau, quem,
                (c, corpo2) -> mover(corpo2.getInventory(), c, s -> qual.test(s.getItem()), quantos, ate)));
        return comecar(corpo);
    }

    public int pegarDoBau(NpcJogador corpo, ServerPlayer quem, String item, int quantos, UUID entregarA) {
        novo();
        Predicate<Item> qual = filtro(item);
        BlockPos bau = bau(corpo, quem);
        passos.add(noBau(bau, quem, (c, corpo2) -> mover(c, corpo2.getInventory(), s -> qual.test(s.getItem()),
                quantos, c.getContainerSize())));
        if (entregarA != null) passos.add(entregarNovos(entregarA));
        return comecar(corpo);
    }

    /* ---------- clique direito em um bloco (como um jogador: banco, escada, alavanca, pote, bau...) ---------- */
    /** Anda ate o bloco e clica com o botao direito, com o que tiver na mao. */
    public int usarBloco(NpcJogador corpo, ServerPlayer quem, BlockPos pos) {
        return usarBloco(corpo, quem, pos, false);
    }

    /** agachado: como um jogador segurando shift (por ou pegar mochila, por um bloco em cima de um bau). */
    public int usarBloco(NpcJogador corpo, ServerPlayer quem, BlockPos pos, boolean agachado) {
        novo();
        passos.add(new Passo() {
            public Vec3 onde() {
                return Vec3.atBottomCenterOf(pos);
            }
            public double alcance() {
                return 2.5;
            }
            public boolean agir(NpcJogador c) {
                ServerLevel mundo = c.serverLevel();
                BlockState estado = mundo.getBlockState(pos);
                String nome = BuiltInRegistries.BLOCK.getKey(estado.getBlock()).toString();
                if (estado.isAir()) throw new IllegalStateException("there is no block at " + pos.getX() + " " + pos.getY() + " " + pos.getZ());
                var naMao = c.getMainHandItem().getItem();
                if ((naMao instanceof net.minecraft.world.item.BlockItem || naMao instanceof net.minecraft.world.item.BucketItem)
                        && Terreno.protegida(mundo, pos)) {
                    throw new IllegalStateException("protected area: I place nothing there");
                }
                if (!Terreno.podeUsar(mundo, quem, c, pos)) throw new IllegalStateException("protected block (" + nome + ")");
                c.lookAt(EntityAnchorArgument.Anchor.EYES, pos.getCenter());
                Vec3 de = c.getEyePosition().subtract(pos.getCenter());
                net.minecraft.core.Direction face = net.minecraft.core.Direction.getNearest(de.x, de.y, de.z);
                // agachado com algo na mao e para por no chao: a face de cima, se estiver livre
                if (agachado && !c.getMainHandItem().isEmpty() && mundo.getBlockState(pos.above()).canBeReplaced()) {
                    face = net.minecraft.core.Direction.UP;
                }
                if (agachado && !c.getMainHandItem().isEmpty()
                        && !Terreno.podeUsar(mundo, quem, c, pos.relative(face))) {
                    throw new IllegalStateException("protected place next to " + nome);
                }
                BlockHitResult alvo = new BlockHitResult(pos.getCenter().add(Vec3.atLowerCornerOf(face.getNormal()).scale(0.5)),
                        face, pos, false);
                net.minecraft.world.InteractionResult r;
                c.setShiftKeyDown(agachado);   // so depois das permissoes: elas nao podem disparar o clique
                try {
                    r = c.gameMode.useItemOn(c, mundo, c.getMainHandItem(), InteractionHand.MAIN_HAND, alvo);
                } finally {
                    c.setShiftKeyDown(false);
                }
                if (c.containerMenu != c.inventoryMenu) c.closeContainer();   // so queria clicar, nao ficar com a tela aberta
                if (!r.consumesAction()) {
                    throw new IllegalStateException("clicking " + nome + " at " + pos.getX() + " " + pos.getY() + " " + pos.getZ()
                            + " did nothing (" + r + ")"
                            + (agachado ? "; to pick something up both hands must be empty (equip \"empty\")" : ""));
                }
                c.swing(InteractionHand.MAIN_HAND, true);
                feitos++;
                return true;
            }
        });
        return comecar(corpo);
    }
    /* ---------- criaturas (clique direito, golpes, montaria) e arrumar a mochila ---------- */
    private interface AgirCriatura {
        boolean agir(NpcJogador corpo);
    }

    private Passo passoDeCriatura(Entity alvo, double alcance, AgirCriatura f) {
        return new Passo() {
            public Vec3 onde() {
                return alvo.isAlive() ? alvo.position() : null;
            }
            public double alcance() {
                return alcance;
            }
            public boolean agir(NpcJogador c) {
                return f.agir(c);
            }
        };
    }

    /** Anda ate a criatura e clica com o botao direito, como um jogador: trocar, tosquiar, ordenhar, selar... */
    public int interagirEntidade(NpcJogador corpo, ServerPlayer quem, Entity alvo) {
        novo();
        String nome = BuiltInRegistries.ENTITY_TYPE.getKey(alvo.getType()).getPath();
        passos.add(passoDeCriatura(alvo, 2.5, c -> {
            String motivo = Entidades.recusa(alvo, c, quem, Entidades.Modo.INTERAGIR);
            if (motivo != null) throw new IllegalStateException(motivo);
            c.lookAt(EntityAnchorArgument.Anchor.EYES, alvo.getBoundingBox().getCenter());
            InteractionResult r = c.interactOn(alvo, InteractionHand.MAIN_HAND);
            if (c.containerMenu != c.inventoryMenu) c.closeContainer();   // so queria clicar, nao ficar com a tela aberta
            if (!r.consumesAction()) throw new IllegalStateException("interacting with " + nome + " did nothing (" + r + ")");
            c.swing(InteractionHand.MAIN_HAND, true);
            feitos++;
            return true;
        }));
        return comecar(corpo);
    }

    /** Anda ate o monstro e bate "golpes" vezes (1 a 20) com o que tem na mao. Quem escolhe o alvo e a classe Entidades. */
    public int atacarEntidade(NpcJogador corpo, Entity alvo, int golpes) {
        novo();
        if (!(alvo instanceof LivingEntity)) throw new IllegalStateException("I only attack hostile monsters");
        if (corpo.getMainHandItem().isEmpty()) Combate.armar(corpo);
        int[] resta = {Math.clamp(golpes, 1, 20)};
        int[] semGolpe = {0};
        passos.add(passoDeCriatura(alvo, Combate.ALCANCE, c -> {
            if (!alvo.isAlive()) return true;
            LivingEntity vivo = (LivingEntity) alvo;
            if (!Combate.hostil(vivo)) throw new IllegalStateException("I only attack hostile monsters");
            c.lookAt(EntityAnchorArgument.Anchor.EYES, vivo.getEyePosition());
            if (c.getAttackStrengthScale(0.5f) >= 1 && c.hasLineOfSight(vivo)) {
                Combate.bater(c, vivo);
                semGolpe[0] = 0;
                feitos++;
                return --resta[0] <= 0;
            }
            if (++semGolpe[0] > 100) throw new IllegalStateException("I cannot reach that creature");
            return false;
        }));
        return comecar(corpo);
    }

    /** Anda ate a criatura e sobe nela. Para descer: Movimento (ao andar) ou a acao dismount. */
    public int montar(NpcJogador corpo, ServerPlayer quem, Entity alvo) {
        novo();
        passos.add(passoDeCriatura(alvo, 2, c -> {
            String motivo = Entidades.recusa(alvo, c, quem, Entidades.Modo.MONTAR);
            if (motivo != null) throw new IllegalStateException(motivo);
            if (c.isPassenger()) c.stopRiding();
            if (!c.startRiding(alvo)) throw new IllegalStateException("I cannot ride that");
            feitos++;
            return true;
        }));
        return comecar(corpo);
    }

    /** Guarda no bau tudo da mochila (slots 9 a 35), menos o emprestado. Hotbar, armadura e mao secundaria ficam. */
    public int organizar(NpcJogador corpo, ServerPlayer quem) {
        novo();
        BlockPos bau = bau(corpo, quem);
        passos.add(noBau(bau, quem, (c, corpo2) -> {
            Inventory inv = corpo2.getInventory();
            int total = 0;
            for (int i = 9; i < 36; i++) {
                ItemStack s = inv.getItem(i);
                if (s.isEmpty() || emprestado(s)) continue;
                total += guardarPilha(c, s);
                if (s.isEmpty()) inv.setItem(i, ItemStack.EMPTY);
            }
            if (quem != null && total > 0) quem.sendSystemMessage(Component.literal("Stored " + total + " items in the chest."));
            return total;
        }));
        return comecar(corpo);
    }

    /** Poe a pilha no container (primeiro completando pilhas iguais). Devolve quantos itens couberam. */
    private static int guardarPilha(Container c, ItemStack s) {
        int movidos = 0;
        for (int j = 0; j < c.getContainerSize() && !s.isEmpty(); j++) {
            ItemStack d = c.getItem(j);
            if (d.isEmpty() || !ItemStack.isSameItemSameComponents(s, d)) continue;
            int n = Math.min(Math.min(d.getMaxStackSize(), c.getMaxStackSize()) - d.getCount(), s.getCount());
            if (n <= 0) continue;
            d.grow(n);
            s.shrink(n);
            movidos += n;
        }
        for (int j = 0; j < c.getContainerSize() && !s.isEmpty(); j++) {
            if (!c.getItem(j).isEmpty() || !c.canPlaceItem(j, s)) continue;
            int n = Math.min(s.getCount(), c.getMaxStackSize());
            c.setItem(j, s.split(n));
            movidos += n;
        }
        return movidos;
    }

    /* ---------- pote do Cobblemon (slot 0 = resultado, 1-9 = grade) ---------- */
    private static final int POTE_MAX_VEZES = 20;
    private static boolean ehPote(BlockEntity e) {
        return e instanceof Container && e.getClass().getSimpleName().equals("CampfireBlockEntity");
    }
    /** O pote pedido (x y z) ou o mais perto de quem pediu / do NPC, ate 16 blocos. */
    public static BlockPos acharPote(NpcJogador corpo, ServerPlayer quem, BlockPos pedido) {
        ServerLevel mundo = corpo.serverLevel();
        if (pedido != null) {
            if (!ehPote(mundo.getBlockEntity(pedido))) {
                throw new IllegalStateException("there is no cooking pot at " + pedido.getX() + " " + pedido.getY() + " " + pedido.getZ());
            }
            return pedido;
        }
        BlockPos centro = (quem != null ? quem : corpo).blockPosition();
        return BlockPos.betweenClosedStream(centro.offset(-16, -6, -16), centro.offset(16, 6, 16))
                .map(BlockPos::immutable).filter(p -> ehPote(mundo.getBlockEntity(p)))
                .min(Comparator.comparingDouble(p -> p.distSqr(centro)))
                .orElseThrow(() -> new IllegalStateException("no cooking pot within 16 blocks"));
    }
    /** Poe os ingredientes (um por casa da grade), espera cozinhar tudo e pega o resultado. */
    public int cozinhar(NpcJogador corpo, ServerPlayer quem, BlockPos pote, List<Ingredient> receita, int vezes, UUID entregarA) {
        novo();
        passos.add(poteCarregar(pote, quem, receita, Math.max(1, Math.min(POTE_MAX_VEZES, vezes))));
        passos.add(poteEsperar(pote));
        passos.add(poteTirar(pote, quem));
        if (entregarA != null) passos.add(entregarNovos(entregarA));
        return comecar(corpo);
    }
    /** Pega o que ja esta pronto no pote. */
    public int tirarDoPote(NpcJogador corpo, ServerPlayer quem, BlockPos pote, UUID entregarA) {
        novo();
        passos.add(poteTirar(pote, quem));
        if (entregarA != null) passos.add(entregarNovos(entregarA));
        return comecar(corpo);
    }
    private static Container pote(NpcJogador corpo, BlockPos pos, ServerPlayer quem) {
        BlockEntity e = corpo.serverLevel().getBlockEntity(pos);
        if (!ehPote(e)) throw new IllegalStateException("the cooking pot is gone");
        if (!Terreno.podeUsar(corpo.serverLevel(), quem, corpo, pos)) throw new IllegalStateException("protected pot");
        return (Container) e;
    }
    private static boolean levar(NpcJogador corpo, Container pote) {
        ItemStack r = pote.getItem(0).copy();
        if (r.isEmpty()) return false;
        int movidos = Transferencia.guardar(corpo.getInventory(), 36, r);
        pote.setItem(0, r.isEmpty() ? ItemStack.EMPTY : r);
        pote.setChanged();
        return movidos > 0;
    }
    private Passo poteCarregar(BlockPos pos, ServerPlayer quem, List<Ingredient> receita, int vezes) {
        return new Passo() {
            public Vec3 onde() {
                return Vec3.atBottomCenterOf(pos);
            }
            public boolean agir(NpcJogador corpo) {
                Container c = pote(corpo, pos, quem);
                for (int i = 1; i <= 9; i++) {
                    if (!c.getItem(i).isEmpty()) throw new IllegalStateException("the pot already has ingredients in it; take them out first");
                }
                if (!c.getItem(0).isEmpty()) {
                    levar(corpo, c);
                    if (!c.getItem(0).isEmpty()) throw new IllegalStateException("my inventory is full, cannot empty the pot");
                }
                var inv = corpo.getInventory();
                int n = vezes;
                int[] plano = null;
                while (n >= 1) {
                    int[] resta = new int[36];
                    plano = planejar(inv, receita, n);
                    if (plano != null) break;
                    n--;
                }
                if (plano == null) throw new IllegalStateException("I do not have the ingredients for this in my inventory");
                // o plano esta completo antes de qualquer item sair do lugar
                for (int i = 0; i < plano.length; i++) {
                    if (plano[i] >= 0) c.setItem(i + 1, inv.getItem(plano[i]).split(n));
                }
                carregados = n;
                // a tampa precisa estar fechada para cozinhar
                BlockState e = corpo.serverLevel().getBlockState(pos);
                for (var prop : e.getProperties()) {
                    if (prop.getName().equals("lid") && prop instanceof BooleanProperty bp && !e.getValue(bp)) {
                        corpo.serverLevel().setBlock(pos, e.setValue(bp, true), 3);
                    }
                }
                c.setChanged();
                corpo.lookAt(EntityAnchorArgument.Anchor.EYES, pos.getCenter());
                corpo.swing(InteractionHand.MAIN_HAND, true);
                return true;
            }
        };
    }
    /** Para cada casa da grade, de qual casa do inventario sai o ingrediente (-1 = nenhum); null se falta. */
    private static int[] planejar(Inventory inv, List<Ingredient> receita, int n) {
        int[] resta = new int[36];
        for (int k = 0; k < 36; k++) {
            ItemStack s = inv.getItem(k);
            resta[k] = s.isEmpty() || emprestado(s) ? 0 : s.getCount();
        }
        int[] plano = new int[Math.min(9, receita.size())];
        for (int i = 0; i < plano.length; i++) {
            plano[i] = -1;
            Ingredient ing = receita.get(i);
            if (ing.isEmpty()) continue;
            for (int k = 0; k < 36 && plano[i] < 0; k++) {
                if (resta[k] >= n && ing.test(inv.getItem(k)) && inv.getItem(k).getMaxStackSize() >= n) plano[i] = k;
            }
            if (plano[i] < 0) return null;
            resta[plano[i]] -= n;
        }
        return plano;
    }

    /** So poe os ingredientes e fecha a tampa, sem esperar cozinhar. */
    public int carregarPote(NpcJogador corpo, ServerPlayer quem, BlockPos pote, List<Ingredient> receita, int vezes) {
        novo();
        passos.add(poteCarregar(pote, quem, receita, Math.max(1, Math.min(POTE_MAX_VEZES, vezes))));
        passos.add(new Passo() {
            public Vec3 onde() {
                return null;
            }

            public boolean agir(NpcJogador c) {
                feitos++;
                resultado = new Recipientes.Resultado("loaded " + carregados + " batch(es) into the pot at "
                        + pote.getX() + " " + pote.getY() + " " + pote.getZ()
                        + "; it cooks by itself: check with pot_status and collect with pot_take", null);
                return true;
            }
        });
        return comecar(corpo);
    }

    /** Anda ate perto do recipiente (se preciso) e faz a operacao; o resultado fica em resultado(). */
    public int noRecipiente(NpcJogador corpo, BlockPos alvo, java.util.function.Supplier<Recipientes.Resultado> op) {
        novo();
        passos.add(new Passo() {
            public Vec3 onde() {
                return alvo == null || Recipientes.perto(corpo, alvo) ? null : Vec3.atBottomCenterOf(alvo);
            }

            public boolean agir(NpcJogador c) {
                if (alvo != null) c.lookAt(EntityAnchorArgument.Anchor.EYES, alvo.getCenter());
                resultado = op.get();
                feitos++;
                return true;
            }
        });
        return comecar(corpo);
    }

    public Recipientes.Resultado resultado() {
        return resultado;
    }

    /** O numero do trabalho em andamento, ou 0. */
    public int emAndamento() {
        return ativo ? tarefa : 0;
    }

    private Recipientes.Resultado resultado;
    private int carregados;

    private Passo poteEsperar(BlockPos pos) {
        return new Passo() {
            private String ultimo = "";
            private int parado;
            public Vec3 onde() {
                return null;
            }
            public boolean agir(NpcJogador corpo) {
                Container c = pote(corpo, pos, null);
                StringBuilder s = new StringBuilder();
                boolean vazio = true;
                for (int i = 1; i <= 9; i++) {
                    s.append(c.getItem(i).getCount()).append(',');
                    if (!c.getItem(i).isEmpty()) vazio = false;
                }
                if (vazio) return true;
                if (s.toString().equals(ultimo)) parado++;
                else {
                    parado = 0;
                    ultimo = s.toString();
                }
                if (parado > 260) {
                    throw new IllegalStateException("the pot is not cooking (is there a fire under it, a pot on it, and is the lid on?); "
                            + "the ingredients are still inside");
                }
                return false;
            }
        };
    }
    private Passo poteTirar(BlockPos pos, ServerPlayer quem) {
        return new Passo() {
            public Vec3 onde() {
                return Vec3.atBottomCenterOf(pos);
            }
            public boolean agir(NpcJogador corpo) {
                Container c = pote(corpo, pos, quem);
                if (c.getItem(0).isEmpty()) throw new IllegalStateException("nothing is ready in the pot yet");
                int antes = c.getItem(0).getCount();
                if (!levar(corpo, c)) throw new IllegalStateException("my inventory is full");
                feitos += antes - c.getItem(0).getCount();
                corpo.swing(InteractionHand.MAIN_HAND, true);
                return true;
            }
        };
    }
    /* ---------- passos ---------- */

    private static final double ALCANCE_DE_QUEBRA = 5;

    private static boolean alcancaEVe(NpcJogador corpo, BlockPos p, boolean folhasNaoTapam) {
        Vec3 olhos = corpo.getEyePosition();
        var caixa = new net.minecraft.world.phys.AABB(p);
        double dx = Math.max(0, Math.max(caixa.minX - olhos.x, olhos.x - caixa.maxX));
        double dy = Math.max(0, Math.max(caixa.minY - olhos.y, olhos.y - caixa.maxY));
        double dz = Math.max(0, Math.max(caixa.minZ - olhos.z, olhos.z - caixa.maxZ));
        if (dx * dx + dy * dy + dz * dz > ALCANCE_DE_QUEBRA * ALCANCE_DE_QUEBRA) return false;
        // o centro e perto de cada face: basta um desses pontos a vista
        List<Vec3> pontos = new ArrayList<>(List.of(p.getCenter()));
        for (net.minecraft.core.Direction d : net.minecraft.core.Direction.values()) {
            pontos.add(p.getCenter().add(Vec3.atLowerCornerOf(d.getNormal()).scale(0.45)));
        }
        for (Vec3 ponto : pontos) {
            BlockHitResult h = corpo.level().clip(new net.minecraft.world.level.ClipContext(olhos, ponto,
                    net.minecraft.world.level.ClipContext.Block.COLLIDER,
                    net.minecraft.world.level.ClipContext.Fluid.NONE, corpo));
            if (h.getType() == HitResult.Type.MISS || h.getBlockPos().equals(p)
                    || folhasNaoTapam && corpo.level().getBlockState(h.getBlockPos()).is(BlockTags.LEAVES)) {
                return true;
            }
        }
        return false;
    }

    private Passo quebrar(BlockPos perto, BlockPos alvo, boolean tronco) {
        return new Passo() {
            private boolean aproximou;

            public Vec3 onde() {
                return Vec3.atBottomCenterOf(perto);
            }

            public boolean agir(NpcJogador corpo) {
                ServerLevel mundo = corpo.serverLevel();
                BlockState estado = mundo.getBlockState(alvo);
                if (estado.isAir() || (tronco && !estado.is(BlockTags.LOGS))) return true;
                conferirQuebravel(mundo, alvo, estado);
                // como um jogador: so o que alcanca e ve. Numa arvore basta o tronco de baixo.
                if ((!tronco || alvo.equals(perto)) && !alcancaEVe(corpo, alvo, tronco)) {
                    // chegar mais perto so adianta se ele nao esta quase embaixo e a altura permite
                    double altura = alvo.getY() - corpo.getY();
                    if (!aproximou && altura > -5 && altura < 6 && Math.hypot(alvo.getX() + 0.5 - corpo.getX(),
                            alvo.getZ() + 0.5 - corpo.getZ()) > 1.5) {
                        aproximou = true;
                        andando = movimento.irAte(Vec3.atBottomCenterOf(alvo), 1);
                        prazoDaAproximacao = 100;
                        return false;
                    }
                    throw new IllegalStateException("I cannot reach or see " + descrever(mundo, alvo));
                }
                int slotFerramenta = prepararFerramenta(corpo, estado);
                try {
                    boolean temFerramenta = corpo.getMainHandItem().isCorrectToolForDrops(estado);
                    if (!corpo.isCreative() && estado.requiresCorrectToolForDrops() && !estado.canBeReplaced()
                            && !temFerramenta) {
                        throw new IllegalStateException("I have no tool that can collect " + descrever(mundo, alvo));
                    }
                    BlockEntity entidade = mundo.getBlockEntity(alvo);
                    // respeita protecao do spawn e mods de terreno, do NPC e de quem pediu
                    if (pedinte != null && !Terreno.podeUsar(mundo, pedinte, corpo, alvo)) {
                        throw new IllegalStateException("this block is protected");
                    }
                    if (!mundo.mayInteract(corpo, alvo) || !PlayerBlockBreakEvents.BEFORE.invoker()
                            .beforeBlockBreak(mundo, corpo, alvo, estado, entidade)) {
                        throw new IllegalStateException("this block is protected");
                    }
                    if (mundo.getBlockState(alvo) != estado) {
                        throw new IllegalStateException("that block changed");
                    }
                    corpo.lookAt(EntityAnchorArgument.Anchor.EYES, alvo.getCenter());
                    corpo.swing(InteractionHand.MAIN_HAND, true);
                    var area = new net.minecraft.world.phys.AABB(alvo).inflate(1.5);
                    Set<ItemEntity> jaEstavam = new HashSet<>(mundo.getEntitiesOfClass(ItemEntity.class, area));
                    float progresso = estado.getDestroyProgress(corpo, mundo, alvo);
                    int tempoQuebra = Math.max(1, (int) Math.ceil(progresso > 0 ? 1.0 / progresso : 1));
                    ItemStack ferramenta = corpo.getMainHandItem();
                boolean podeDropar = !estado.requiresCorrectToolForDrops() || temFerramenta;
                    boolean desgastavelUsada = ferramenta.isDamageableItem()
                            && (ferramenta.isCorrectToolForDrops(estado) || ferramenta.getDestroySpeed(estado) > 1.0F);
                    boolean quebrou = mundo.destroyBlock(alvo, false, corpo);
                    if (quebrou) {
                    if (podeDropar) Block.dropResources(estado, mundo, alvo, entidade, corpo, ferramenta);
                        feitos++;
                        if (desgastavelUsada) desgastarFerramenta(ferramenta, corpo);
                        espera = tempoQuebra;
                    }
                    for (ItemEntity i : mundo.getEntitiesOfClass(ItemEntity.class, area)) {
                        if (!jaEstavam.contains(i)) quedas.add(i);
                    }
                    return true;
                } finally {
                    restaurarFerramenta(corpo, slotFerramenta);
                }
            }
        };
    }

    /** Puxa so o que caiu dos blocos que ele quebrou, nunca o que outros largaram por perto. */
    private Passo recolher() {
        return new Passo() {
            public Vec3 onde() {
                return null;
            }

            public boolean agir(NpcJogador corpo) {
                // o jogo so deixaria pegar depois de um instante
                for (ItemEntity i : quedas) {
                    if (!i.isAlive()) continue;
                    i.setNoPickUpDelay();
                    i.playerTouch(corpo);
                }
                quedas.clear();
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

    private Passo entregar(UUID para, Predicate<Item> qual, int quantos, int ate) {
        return new Passo() {
            public Vec3 onde() {
                ServerPlayer p = servidor.getPlayerList().getPlayer(para);
                return p == null ? null : p.position();
            }

            public boolean agir(NpcJogador corpo) {
                ServerPlayer p = servidor.getPlayerList().getPlayer(para);
                if (p == null || p.level() != corpo.level()) throw new IllegalStateException("the player is gone");
                corpo.lookAt(EntityAnchorArgument.Anchor.EYES, p.getEyePosition());
                feitos += mover(corpo.getInventory(), p.getInventory(), s -> qual.test(s.getItem()), quantos, ate);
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
                feitos += moverNovos(corpo, p.getInventory());
                p.containerMenu.broadcastChanges();
                return true;
            }
        };
    }

    /** O inventario em pilhas somadas por item E dados (uma mochila cheia nao e igual a uma vazia). */
    private static List<ItemStack> inventario(NpcJogador corpo) {
        List<ItemStack> r = new ArrayList<>();
        for (int i = 0; i < corpo.getInventory().getContainerSize(); i++) {
            ItemStack s = corpo.getInventory().getItem(i);
            if (s.isEmpty() || emprestado(s)) continue;
            ItemStack igual = r.stream().filter(o -> ItemStack.isSameItemSameComponents(o, s)).findFirst().orElse(null);
            if (igual == null) r.add(s.copy());
            else igual.setCount(igual.getCount() + s.getCount());
        }
        return r;
    }

    private static int total(List<ItemStack> pilhas, Item item) {
        return pilhas.stream().filter(s -> s.is(item)).mapToInt(ItemStack::getCount).sum();
    }

    /** Passa adiante so o que entrou neste trabalho: nunca a pilha antiga do mesmo item no lugar da nova. */
    private int moverNovos(NpcJogador corpo, Container para) {
        List<ItemStack> agora = inventario(corpo);
        Map<Item, Integer> sobrando = new HashMap<>();
        for (ItemStack s : agora) sobrando.putIfAbsent(s.getItem(), total(agora, s.getItem()) - total(antes, s.getItem()));
        int movidos = 0;
        for (ItemStack s : agora) {
            int ja = antes.stream().filter(o -> ItemStack.isSameItemSameComponents(o, s)).mapToInt(ItemStack::getCount)
                    .sum();
            int n = Math.min(s.getCount() - ja, sobrando.get(s.getItem()));
            if (n <= 0) continue;
            sobrando.merge(s.getItem(), -n, Integer::sum);
            movidos += mover(corpo.getInventory(), para, o -> ItemStack.isSameItemSameComponents(o, s), n,
                    corpo.getInventory().getContainerSize());
        }
        return movidos;
    }

    /** "tudo" nao tira o que ele veste nem o que leva na outra mao; so pedindo o item pelo nome. */
    private static int ate(String item) {
        return item == null || item.isBlank() || item.equals("all") ? CASAS_COMUNS : Integer.MAX_VALUE;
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
        // uma aproximacao sem caminho nao derruba o trabalho: o passo diz o que nao alcanca
        if (!movimentoFim.ok() && prazoDaAproximacao == 0) {
            falha = movimentoFim.motivo();
            detalhe = movimentoFim.detalhe();
        }
        prazoDaAproximacao = 0;
        return null;
    }

    public Movimento.Fim tick(MinecraftServer server, NpcJogador corpo) {
        if (!ativo) return null;
        servidor = server;
        if (corpo == null || corpo.morreu()) return encerrar(false, "gone");
        if (++duracao > limite) return encerrar(false, "timeout");
        if (falha != null) return encerrar(false, falha);
        if (andando != 0) {
            if (prazoDaAproximacao == 0 || --prazoDaAproximacao > 0) return null;
            movimento.parar(corpo, "cancelled");   // nao da para chegar: o passo decide o que fazer daqui
            andando = 0;
        }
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
            detalhe = detalheFalha(e.getMessage(), onde);
            return encerrar(false, e.getMessage().contains("tool") ? "no_tool" : "blocked");
        }
        return null;
    }

    /** O motivo de um fim "blocked"/"no_tool" em palavras do jogo, se houver; senao o proprio motivo. */
    public String detalhe(String motivo) {
        return detalhe != null && (motivo.equals("blocked") || motivo.equals("no_tool")) ? detalhe : motivo;
    }

    static String detalheFalha(String original, Vec3 onde) {
        String causa = original == null ? "" : original.replaceAll("[\\r\\n\\p{Cntrl}]", " ");
        if (causa.length() > 120) causa = causa.substring(0, 117) + "...";
        String lower = causa.toLowerCase(java.util.Locale.ROOT);
        String texto;
        if (lower.contains("tool") || lower.contains("pickaxe") || lower.contains("axe")) {
            texto = "Falta a ferramenta adequada; entregue uma ferramenta compatível e tente de novo.";
        } else if (lower.contains("protect")) {
            texto = "O terreno protege esse bloco; peça ao dono para liberar a área.";
        } else if (lower.contains("chest is gone") || lower.contains("container is gone")) {
            texto = "O recipiente não está mais ali; indique outro baú ou recipiente.";
        } else if (lower.contains("nothing was moved")) {
            texto = "Nada foi movido; confira se há o item, espaço no destino e espaço livre no inventário.";
        } else if (lower.contains("cannot reach") || lower.contains("cannot see") || lower.contains("can't reach")) {
            texto = "Não consigo alcançar ou ver o alvo; remova o obstáculo ou escolha uma posição mais próxima.";
        } else if (lower.contains("cannot be broken") || lower.contains("cannot break")) {
            texto = "Esse bloco não pode ser quebrado; escolha outro bloco permitido.";
        } else if (lower.contains("changed")) {
            texto = "O bloco mudou antes da ação; confira o estado atual e tente de novo.";
        } else if (lower.contains("no chest nearby") || lower.contains("no container")) {
            texto = "Não encontrei um recipiente por perto; use find_blocks para localizar um baú ou barril.";
        } else {
            texto = "Não consegui concluir a ação: " + causa + ". Confira o bloco e tente outra posição.";
        }
        if (onde != null) texto += " Local: " + (int) Math.floor(onde.x) + " " + (int) Math.floor(onde.y) + " "
                + (int) Math.floor(onde.z) + ".";
        return texto;
    }

    private Movimento.Fim encerrar(boolean ok, String motivo) {
        if (!ativo) return null;
        ativo = false;
        passos.clear();
        andando = 0;
        String contexto = motivo.equals("blocked") || motivo.equals("no_tool") ? detalhe(motivo)
                : motivo.equals("no_path") || motivo.equals("stuck") ? detalhe : null;
        return new Movimento.Fim(tarefa, "work", ok, motivo, contexto);
    }

    public Movimento.Fim parar(NpcJogador corpo) {
        if (ativo) movimento.parar(corpo, "cancelled");
        return encerrar(false, "cancelled");
    }

    /* ---------- regras ---------- */

    private static final String SOBRE_A_PROTECAO = "; the server owner can turn this off with "
            + "proteger_construcoes=false";

    private void conferirQuebravel(ServerLevel mundo, BlockPos p, BlockState estado) {
        if (Terreno.protegida(mundo, p)) {
            throw new IllegalStateException("protected area at " + p.getX() + " " + p.getY() + " " + p.getZ());
        }
        if (estado.getDestroySpeed(mundo, p) < 0 || !estado.getFluidState().isEmpty()) {
            throw new IllegalStateException("that block cannot be broken");
        }
        BlockEntity dentro = mundo.getBlockEntity(p);
        // sem a protecao, o que comprovadamente nao guarda nada tambem sai; na duvida (mods), fica
        boolean vazio = dentro instanceof Container c && c.isEmpty() || dentro instanceof SignBlockEntity
                || dentro instanceof BedBlockEntity || dentro instanceof BannerBlockEntity;
        if (dentro != null && (protegerConstrucoes || !vazio)) {
            throw new IllegalStateException("I do not break " + descrever(mundo, p)
                    + ": chests and other blocks that keep things inside stay");
        }
    }

    private static String nomeDe(BlockState estado) {
        return BuiltInRegistries.BLOCK.getKey(estado.getBlock()).getPath();
    }

    private static String descrever(ServerLevel mundo, BlockPos p) {
        return nomeDe(mundo.getBlockState(p)) + " at " + p.getX() + " " + p.getY() + " " + p.getZ();
    }

    /** Um dos blocos construidos em volta, se forem tantos que parece construcao; senao null. */
    private static String construcaoPerto(ServerLevel mundo, BlockPos p) {
        BlockPos primeiro = null;
        int n = 0;
        for (BlockPos v : BlockPos.betweenClosed(p.offset(-1, -1, -1), p.offset(1, 1, 1))) {
            if (v.equals(p) || !contaComoConstrucao(nomeDe(mundo.getBlockState(v)))) continue;
            if (primeiro == null) primeiro = v.immutable();
            n++;
        }
        return n < BLOCOS_DE_CONSTRUCAO ? null : descrever(mundo, primeiro) + ", " + n + " built blocks around";
    }

    private static boolean encostaEmConstrucao(ServerLevel mundo, BlockPos p) {
        return BlockPos.betweenClosedStream(p.offset(-1, -1, -1), p.offset(1, 1, 1)).anyMatch(v ->
                DE_CONSTRUCAO.matcher(BuiltInRegistries.BLOCK.getKey(mundo.getBlockState(v).getBlock()).getPath())
                        .matches());
    }

    /** Os troncos ligados a este, se for uma arvore (tem folhas naturais); senao null. */
    private Set<BlockPos> arvore(ServerLevel mundo, BlockPos inicio) {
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
        return folhas && (!protegerConstrucoes
                || troncos.stream().noneMatch(p -> construcaoPerto(mundo, p) != null)) ? troncos : null;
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
    /** Bau pedido por coordenada (x y z); vale so durante a criacao do trabalho. */
    private static BlockPos bauPedido;
    public static void bauPedido(BlockPos p) {
        bauPedido = p;
    }
    private static BlockPos bau(NpcJogador corpo, ServerPlayer quem) {
        ServerLevel mundo = corpo.serverLevel();
        if (bauPedido != null) {
            if (container(mundo, bauPedido) == null) {
                throw new IllegalStateException("there is no chest or barrel at " + bauPedido.getX() + " "
                        + bauPedido.getY() + " " + bauPedido.getZ());
            }
            return bauPedido;
        }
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

    private static final int SLOT_MAO_SECUNDARIA = 40;

    /** Slots normais (0-35) e mao secundaria; armadura nao e ferramenta de quebra. */
    static int indiceFerramenta(Container inv, BlockState estado) {
        return indiceFerramenta(inv, stack -> stack.isCorrectToolForDrops(estado)
                || stack.getDestroySpeed(estado) > 1.0F);
    }

    /** Extracao pura para testar a busca sem precisar carregar as tags de ferramentas do Minecraft. */
    static int indiceFerramenta(Container inv, Predicate<ItemStack> correta) {
        int fim = Math.min(36, inv.getContainerSize());
        for (int i = 0; i < fim; i++) {
            if (correta.test(inv.getItem(i))) return i;
        }
        if (inv.getContainerSize() > SLOT_MAO_SECUNDARIA
                && correta.test(inv.getItem(SLOT_MAO_SECUNDARIA))) return SLOT_MAO_SECUNDARIA;
        return -1;
    }

    /** Põe a ferramenta na mão principal sem alterar sua casa original. */
    private static int prepararFerramenta(NpcJogador corpo, BlockState estado) {
        Inventory inv = corpo.getInventory();
        if (corpo.getMainHandItem().isCorrectToolForDrops(estado)) return -1;
        int slot = indiceFerramenta(inv, estado);
        if (slot < 0) return -1;
        int mao = inv.selected;
        ItemStack ferramenta = inv.getItem(slot);
        ItemStack atual = inv.getItem(mao);
        inv.setItem(slot, atual);
        inv.setItem(mao, ferramenta);
        return slot;
    }

    private static void restaurarFerramenta(NpcJogador corpo, int slot) {
        if (slot < 0) return;
        Inventory inv = corpo.getInventory();
        int mao = inv.selected;
        ItemStack ferramenta = inv.getItem(mao);
        inv.setItem(mao, inv.getItem(slot));
        inv.setItem(slot, ferramenta);
    }

    private static void desgastarFerramenta(ItemStack ferramenta, NpcJogador corpo) {
        if (ferramenta.isEmpty() || !ferramenta.isDamageableItem()) return;
        if (!corpo.isCreative()) {
            ferramenta.hurtAndBreak(1, corpo, EquipmentSlot.MAINHAND);
            return;
        }
        // hurtAndBreak ignora entidades em criativo; o NPC precisa gastar a ferramenta usada.
        int dano = ferramenta.getDamageValue() + 1;
        if (dano >= ferramenta.getMaxDamage()) {
            ferramenta.shrink(1);
            if (!ferramenta.isEmpty()) ferramenta.setDamageValue(0);
        } else {
            ferramenta.setDamageValue(dano);
        }
    }

    private static Predicate<Item> filtro(String item) {
        if (item == null || item.isBlank() || item.equals("all")) return i -> true;
        String id = item.strip().toLowerCase().replace("minecraft:", "");
        return i -> {
            var chave = BuiltInRegistries.ITEM.getKey(i);
            return chave.getPath().equals(id) || chave.toString().equals(id);
        };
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

    private static int contar(NpcJogador corpo, Predicate<Item> qual, int ate) {
        int n = 0;
        for (int i = 0; i < Math.min(ate, corpo.getInventory().getContainerSize()); i++) {
            ItemStack s = corpo.getInventory().getItem(i);
            if (!s.isEmpty() && !emprestado(s) && qual.test(s.getItem())) n += s.getCount();
        }
        return n;
    }

    /** Move de um inventario para outro, sem criar nem perder nada. Devolve quantos foram. */
    private static int mover(Container de, Container para, Predicate<ItemStack> qual, int quantos, int ate) {
        int falta = quantos <= 0 ? Integer.MAX_VALUE : quantos;
        int movidos = 0;
        // no inventario de um jogador, so os 36 espacos comuns recebem
        int limite = para instanceof net.minecraft.world.entity.player.Inventory ? 36 : para.getContainerSize();
        for (int i = 0; i < Math.min(ate, de.getContainerSize()) && falta > 0; i++) {
            ItemStack origem = de.getItem(i);
            if (origem.isEmpty() || emprestado(origem) || !qual.test(origem)) continue;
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
