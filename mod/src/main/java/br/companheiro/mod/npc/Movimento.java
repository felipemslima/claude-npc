package br.companheiro.mod.npc;

import net.minecraft.world.entity.Entity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;

import java.util.Comparator;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Andar ate um lugar, seguir, proteger um jogador ou limpar uma area (regras em {@link Combate}). A rota vem da navegacao de um zumbi que nunca entra
 * no mundo; quem anda e o NPC, apertando "para a frente" e "pular" como um jogador.
 * Tudo roda na thread do servidor.
 */
public final class Movimento {
    /** Fim de uma tarefa. reason: arrived, no_path, stuck, other_dimension, target_left, gone, cancelled, cleared, unreachable, timeout. */
    public record Fim(int tarefa, String tipo, boolean ok, String motivo, String detalhe) {
        public Fim(int tarefa, String tipo, boolean ok, String motivo) { this(tarefa, tipo, ok, motivo, null); }
    }

    private static final int REPLANEJAR_TICKS = 20;
    private static final int TICKS_SEM_ANDAR = 40;
    private static final int TENTATIVAS = 3;
    /** Sem ficar nem um bloco mais perto por este tempo, ele desiste (andar em circulos nao conta). */
    private static final int TICKS_SEM_APROXIMAR = 20 * 20;
    private static final double DISTANCIA_SEGUINDO = 3;

    private int numero;
    /** Fins de tarefas substituidas; drenados um por tick para que nenhum esperador fique preso. */
    private final Deque<Fim> interrompidos = new ArrayDeque<>();
    private int tarefa;
    private String tipo;
    private Vec3 destino;
    private UUID alvo;
    private double chegada;

    private Zombie guia;
    private Path rota;
    private int desdeRota;
    private Vec3 marca;
    private int desdeMarca;
    private int falhas;
    private double maisPerto;
    private int desdeMaisPerto;
    private boolean boiando;
    /** Saida de um buraco quando nao ha caminho: sobe pondo blocos, uma vez por tarefa. */
    private Pilar escada;
    private boolean subiu;
    private static final int PAUSA_SEM_CAMINHO = 60;
    private int pausa;
    /** Do config do mod (teleporte_seguir): desligado, ele so anda. */
    public boolean teletransporte;

    private static final double RAIO_PROTECAO = 8;
    private static final int LIMPEZA_MAXIMA_TICKS = 20 * 90;
    /** Quanto alem do raio ainda se persegue quem ja estava marcado. */
    private static final double FOLGA = 14;
    private static final double RAIO_DE_QUEM_MIRA = 16;
    /** Monstros que estavam na area na hora do pedido. */
    private Set<UUID> marcados;
    private Vec3 centro;
    private double raio;
    private String mob;
    private boolean soUm;
    private LivingEntity vitima;
    private final Set<UUID> fora = new HashSet<>();
    private int duracao;
    private int semAlvo;

    public boolean ativo() {
        return tipo != null;
    }

    public String descricao() {
        return tipo == null ? "none" : tipo + " (task " + tarefa + ")";
    }

    public int irAte(Vec3 ponto, double tolerancia) {
        return comecar("go_to", ponto, null, tolerancia);
    }

    public int irAte(UUID jogador) {
        return comecar("go_to", null, jogador, 2);
    }

    public int seguir(UUID jogador) {
        return comecar("follow", null, jogador, DISTANCIA_SEGUINDO);
    }

    /** Seguir uma criatura, parando um pouco antes. */
    public int acompanhar(UUID criatura, double distancia) {
        return comecar("follow", null, criatura, distancia);
    }

    public int proteger(UUID jogador) {
        return comecar("protect", null, jogador, DISTANCIA_SEGUINDO);
    }

    /** tipo null = qualquer hostil; um = parar depois do primeiro. */
    public int limpar(Vec3 meio, double alcance, String tipoDeMob, boolean um) {
        int n = comecar("clear_area", meio, null, 1.5);
        centro = meio;
        raio = alcance;
        mob = tipoDeMob;
        soUm = um;
        return n;
    }

    /** Numeracao unica de todas as tarefas, inclusive as de construcao. */
    public int novoNumero() {
        return ++numero;
    }

    /** Tarefa assíncrona que não usa movimento (ex.: batalha Cobblemon). */
    public int tarefaExterna(String tipo) { return novoNumero(); }

    /** Publica o fim de uma tarefa assíncrona pela mesma fila usada por movimento e trabalho. */
    public void finalizarExterna(int tarefa, String tipo, boolean ok, String motivo, String detalhe) {
        interrompidos.addLast(new Fim(tarefa, tipo, ok, motivo, detalhe));
    }

    private static final double ALCANCE_DO_APOIO = 4;
    private static final int PARADO_ANTES_DE_DESMONTAR = 200;
    /** Blocos que ele pos para subir e ainda vai tirar. */
    private final java.util.Map<BlockPos, net.minecraft.world.level.block.Block> andaime = new java.util.LinkedHashMap<>();
    private net.minecraft.server.level.ServerLevel mundoDoAndaime;
    private int parado;

    /** Parado ha um tempo, tira o apoio que estiver ao alcance, de cima para baixo, e guarda o bloco. */
    private void desmontar(NpcJogador corpo) {
        if (corpo == null || andaime.isEmpty()) return;
        if (mundoDoAndaime != corpo.serverLevel()) {
            if (mundoDoAndaime != null) andaime.clear();
            mundoDoAndaime = corpo.serverLevel();
        }
        if (++parado < PARADO_ANTES_DE_DESMONTAR || parado % 5 != 0) return;
        var alto = andaime.keySet().stream()
                .filter(p -> corpo.getEyePosition().distanceTo(p.getCenter()) <= 6)
                .max(Comparator.comparingInt(BlockPos::getY)).orElse(null);
        if (alto == null) return;
        var bloco = andaime.remove(alto);
        // trocaram o bloco: nao e mais dele
        if (!mundoDoAndaime.getBlockState(alto).is(bloco)) return;
        if (!mundoDoAndaime.removeBlock(alto, false)) return;
        corpo.swing(net.minecraft.world.InteractionHand.MAIN_HAND, true);
        if (!corpo.isCreative()) {
            var volta = new net.minecraft.world.item.ItemStack(bloco);
            Transferencia.guardar(corpo.getInventory(), 36, volta);
            if (!volta.isEmpty()) corpo.drop(volta, false);
        }
    }

    private int comecar(String novoTipo, Vec3 ponto, UUID jogador, double tolerancia) {
        parado = 0;
        if (andaime.isEmpty()) mundoDoAndaime = null;
        if (tipo != null) interrompidos.addLast(new Fim(tarefa, tipo, false, "cancelled"));
        pausa = 0;
        tipo = novoTipo;
        destino = ponto;
        alvo = jogador;
        chegada = tolerancia;
        rota = null;
        marca = null;
        falhas = 0;
        maisPerto = Double.MAX_VALUE;
        desdeMaisPerto = 0;
        escada = null;
        subiu = false;
        desdeRota = REPLANEJAR_TICKS;
        desdeMarca = 0;
        vitima = null;
        fora.clear();
        marcados = null;
        duracao = 0;
        semAlvo = 0;
        return tarefa = novoNumero();
    }

    /** Para na hora. Devolve o fim da tarefa que havia, ou null. */
    public Fim parar(NpcJogador corpo, String motivo) {
        if (corpo != null) soltar(corpo);
        return terminar(false, motivo);
    }

    /** Interrompe e agenda a notificacao quando o chamador nao consome o fim diretamente. */
    public void interromper(NpcJogador corpo, String motivo) {
        Fim fim = parar(corpo, motivo);
        if (fim != null) interrompidos.addLast(fim);
    }

    private Fim terminar(boolean ok, String motivo) {
        return terminar(ok, motivo, null);
    }

    private Fim terminar(boolean ok, String motivo, String detalhe) {
        if (tipo == null) return null;
        Fim fim = new Fim(tarefa, tipo, ok, motivo, detalhe);
        tipo = null;
        rota = null;
        return fim;
    }

    private static void soltar(NpcJogador corpo) {
        corpo.zza = 0;
        corpo.xxa = 0;
        corpo.setJumping(false);
        corpo.setSprinting(false);
    }

    /** Um passo. Devolve o fim da tarefa quando ela acaba. */
    public Fim tick(MinecraftServer server, Supplier<NpcJogador> corpoAtual) {
        fecharPortas(corpoAtual.get());
        Fim interrompido = interrompidos.pollFirst();
        if (interrompido != null) return interrompido;
        if (tipo == null) {
            desmontar(corpoAtual.get());
            boiar(corpoAtual.get());
            return null;
        }
        NpcJogador corpo = corpoAtual.get();
        if (corpo == null || corpo.morreu()) return terminar(false, "gone");
        boiando = false;

        Vec3 ponto = destino;
        if (alvo != null) {
            Entity p = server.getPlayerList().getPlayer(alvo);
            if (p == null) p = corpo.serverLevel().getEntity(alvo); // um bicho, nao um jogador
            if (p == null || !p.isAlive()) return fim(corpo, false, "target_left");
            if (p.level() != corpo.level()) return fim(corpo, false, "other_dimension");
            ponto = p.position();
        }
        if (escada != null) {
            soltar(corpo);
            String parou = escada.tick(corpo);
            andaime.putAll(escada.postos);
            if (parou == null) return null;
            escada = null; // subiu o que deu: tenta o caminho de novo
            rota = null;
            marca = null;
            falhas = 0;
            maisPerto = Double.MAX_VALUE;
            desdeMaisPerto = 0;
            desdeRota = REPLANEJAR_TICKS;
            return null;
        }
        ponto = naSuperficie(corpo, ponto);
        double parada = chegada;
        if (ponto != destino && !corpo.serverLevel().getFluidState(BlockPos.containing(ponto)).isEmpty()) {
            parada = Math.max(parada, 0.8); // boiando nao da para parar num ponto exato
        }
        boolean limpando = tipo.equals("clear_area");
        if (limpando || tipo.equals("protect")) {
            Vec3 meio = limpando ? centro : ponto;
            if (vitima != null && (!vitima.isAlive() || vitima.level() != corpo.level()
                    || vitima.position().distanceTo(meio) > (limpando ? raio + FOLGA : RAIO_DE_QUEM_MIRA + 4))) {
                boolean morreu = !vitima.isAlive();
                vitima = null;
                if (morreu && soUm && limpando) return fim(corpo, true, "cleared");
            }
            if (vitima == null) {
                vitima = limpando ? alvoDaLimpeza(corpo) : ameaca(server, corpo, meio);
                if (vitima != null) {
                    Combate.armar(corpo);
                    rota = null;
                    marca = null;
                    falhas = 0;
                }
            }
            if (limpando && ++duracao > LIMPEZA_MAXIMA_TICKS) return fim(corpo, false, "timeout");
            if (vitima != null) {
                semAlvo = 0;
                if (corpo.distanceTo(vitima) <= Combate.ALCANCE && corpo.hasLineOfSight(vitima)) {
                    soltar(corpo);
                    olhar(corpo, vitima.getX() - corpo.getX(), vitima.getZ() - corpo.getZ());
                    corpo.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES,
                            vitima.getEyePosition());
                    Combate.bater(corpo, vitima);
                    marca = null;
                    falhas = 0;
                    return null;
                }
                ponto = naSuperficie(corpo, vitima.position());
                parada = 1.5;
            } else if (limpando) {
                soltar(corpo);
                if (++semAlvo < 20) return null;
                return fim(corpo, fora.isEmpty(), fora.isEmpty() ? "cleared" : "unreachable");
            }
        }
        double horizontal = Math.hypot(ponto.x - corpo.getX(), ponto.z - corpo.getZ());
        if (tipo.equals("go_to") && alvo == null) {
            double falta = corpo.position().distanceTo(ponto);
            if (falta < maisPerto - 1) {
                maisPerto = falta;
                desdeMaisPerto = 0;
            } else if (++desdeMaisPerto >= TICKS_SEM_APROXIMAR) {
                return fim(corpo, false, "stuck");
            }
        }
        if (horizontal <= parada && Math.abs(ponto.y - corpo.getY()) <= 2) {
            soltar(corpo);
            if (tipo.equals("go_to")) return terminar(true, "arrived");
            olhar(corpo, ponto.x - corpo.getX(), ponto.z - corpo.getZ());
            marca = null;
            falhas = 0;
            return null;
        }

        if (corpo.isPassenger()) corpo.stopRiding();   // montado ou sentado: so desce se for mesmo andar

        if (pausa > 0) {
            pausa--;
            marca = null;
            return null;
        }

        if (++desdeRota >= REPLANEJAR_TICKS || rota == null) {
            desdeRota = 0;
            rota = calcular(corpo, BlockPos.containing(ponto));
        }
        // na agua o corpo sobe e desce sozinho: so andar de lado conta como progresso, ou subir para a superficie
        if (marca == null || (corpo.isInWater()
                ? Math.hypot(corpo.getX() - marca.x, corpo.getZ() - marca.z) > 1 || corpo.getY() - marca.y > 3
                : corpo.position().distanceToSqr(marca) > 1)) {
            if (marca != null) falhas = 0;
            marca = corpo.position();
            desdeMarca = 0;
        } else if (++desdeMarca >= TICKS_SEM_ANDAR) {
            desdeMarca = 0;
            desdeRota = REPLANEJAR_TICKS;
            if (++falhas >= TENTATIVAS) {
                if (vitima != null) { // nao alcanco este: deixa e procura outro
                    fora.add(vitima.getUUID());
                    vitima = null;
                    return null;
                }
                // seguindo ou protegendo alguem, nao desiste: espera um pouco e tenta de novo
                if (alvo != null) {
                    falhas = 0;
                    rota = null;
                    pausa = PAUSA_SEM_CAMINHO;
                    if (teletransporte && teletransportar(corpo, ponto)) pausa = 20;
                    soltar(corpo);
                    return null;
                }
                // destino acima, debaixo da terra ou bem perto: sobe num apoio temporario antes de desistir
                if (!subiu && tipo.equals("go_to") && ponto.y - corpo.getY() >= 2 && !corpo.isInWater()
                        && (horizontal <= ALCANCE_DO_APOIO
                                || !corpo.serverLevel().canSeeSky(corpo.blockPosition()))) {
                    subiu = true;
                    escada = new Pilar(null, Math.min(32, (int) Math.ceil(ponto.y - corpo.getY())));
                    return null;
                }
                return fim(corpo, false, rota == null || !rota.canReach() ? "no_path" : "stuck");
            }
        }

        Vec3 proximo = proximoPonto(corpo);
        // tolerancia apertada (degrau): a rota acaba antes de entrar no bloco, entao segue direto ate ele
        if (proximo == null && parada < 0.45 && horizontal < 1 && Math.abs(ponto.y - corpo.getY()) <= 2) proximo = ponto;
        // na agua sem caminho ate la: nada em linha reta ate encostar numa margem
        if (corpo.isInWater() && (proximo == null || rota == null || !rota.canReach())) proximo = ponto;
        if (proximo == null) {
            soltar(corpo); // sem rota: espera a proxima tentativa
            return null;
        }
        double dx = proximo.x - corpo.getX();
        double dz = proximo.z - corpo.getZ();
        olhar(corpo, dx, dz);
        abrirPassagem(corpo, BlockPos.containing(proximo));
        corpo.zza = 1;
        corpo.setSprinting(horizontal > 8 && !corpo.isInWater());
        corpo.setJumping(corpo.isInWater() || corpo.isInLava()
                || (corpo.onGround() && proximo.y - corpo.getY() > 0.6 && Math.hypot(dx, dz) < 1.6));
        // encostado numa margem um pouco acima da agua: so segurando o pulo nao sobe
        if (corpo.isInWater() && corpo.horizontalCollision && corpo.getDeltaMovement().y < 0.3
                && margemBaixa(corpo, dx, dz)) {
            var v = corpo.getDeltaMovement();
            corpo.setDeltaMovement(v.x, 0.5, v.z);
        }
        return null;
    }

    /** Portas e portoes que ele abriu e ainda vai fechar. */
    private final java.util.Map<BlockPos, net.minecraft.server.level.ServerLevel> abertas = new java.util.LinkedHashMap<>();

    /** Abre a porta de madeira ou o portao no proximo passo (ou onde ele esta). Ferro nao abre com a mao. */
    private void abrirPassagem(NpcJogador corpo, BlockPos frente) {
        var mundo = corpo.serverLevel();
        for (BlockPos base : new BlockPos[]{frente, corpo.blockPosition()}) {
            for (BlockPos p : new BlockPos[]{base, base.above()}) {
                if (p.getCenter().distanceTo(corpo.position()) > 2.5) continue;
                var estado = mundo.getBlockState(p);
                if (!fechada(estado) || !Terreno.podeUsar(mundo, null, corpo, p)) continue;
                abrir(corpo, mundo, p, estado, true);
                abertas.put(p.immutable(), mundo);
            }
        }
    }

    private static boolean ehPassagem(net.minecraft.world.level.block.state.BlockState e) {
        return e.getBlock() instanceof net.minecraft.world.level.block.DoorBlock d && d.type().canOpenByHand()
                || e.getBlock() instanceof net.minecraft.world.level.block.FenceGateBlock;
    }

    private static boolean fechada(net.minecraft.world.level.block.state.BlockState e) {
        return ehPassagem(e) && !e.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.OPEN);
    }

    private static void abrir(NpcJogador corpo, net.minecraft.server.level.ServerLevel mundo, BlockPos p,
            net.minecraft.world.level.block.state.BlockState estado, boolean aberta) {
        if (estado.getBlock() instanceof net.minecraft.world.level.block.DoorBlock porta) {
            porta.setOpen(corpo, mundo, estado, p, aberta);
        } else {
            mundo.setBlock(p, estado.setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.OPEN, aberta), 10);
        }
        corpo.swing(net.minecraft.world.InteractionHand.MAIN_HAND, true);
    }

    /** Fecha o que abriu quando ja passou e nao ha ninguem no vao. */
    private void fecharPortas(NpcJogador corpo) {
        if (corpo == null || abertas.isEmpty()) return;
        abertas.entrySet().removeIf(e -> {
            BlockPos p = e.getKey();
            var mundo = e.getValue();
            if (mundo != corpo.serverLevel() || !mundo.hasChunkAt(p)) return true;
            var estado = mundo.getBlockState(p);
            if (!ehPassagem(estado)) return true;
            if (p.getCenter().distanceTo(corpo.position()) < 2
                    || !mundo.getEntitiesOfClass(LivingEntity.class, new net.minecraft.world.phys.AABB(p)).isEmpty()) return false;
            if (!fechada(estado)) abrir(corpo, mundo, p, estado, false);
            return true;
        });
    }

    private LivingEntity alvoDaLimpeza(NpcJogador corpo) {
        if (marcados == null) {
            marcados = new HashSet<>();
            Combate.hostis(corpo, centro, raio, mob).forEach(e -> marcados.add(e.getUUID()));
        }
        return Combate.hostis(corpo, centro, raio + FOLGA, mob).stream()
                .filter(e -> !fora.contains(e.getUUID())
                        && (marcados.contains(e.getUUID()) || e.position().distanceTo(centro) <= raio))
                .min(Comparator.comparingDouble(corpo::distanceToSqr)).orElse(null);
    }

    /** Quem chegou perto do protegido, ou ja esta mirando nele (um esqueleto atira de longe). */
    private LivingEntity ameaca(MinecraftServer server, NpcJogador corpo, Vec3 meio) {
        ServerPlayer protegido = server.getPlayerList().getPlayer(alvo);
        return Combate.hostis(corpo, meio, RAIO_DE_QUEM_MIRA, null).stream()
                .filter(e -> !fora.contains(e.getUUID()) && (e.position().distanceTo(meio) <= RAIO_PROTECAO
                        || (e instanceof Mob m && m.getTarget() == protegido)))
                .min(Comparator.comparingDouble(corpo::distanceToSqr)).orElse(null);
    }

    private Fim fim(NpcJogador corpo, boolean ok, String motivo) {
        soltar(corpo);
        String detalhe = null;
        if (motivo.equals("no_path") || motivo.equals("stuck")) {
            BlockPos local = corpo.blockPosition();
            detalhe = local.getX() + " " + local.getY() + " " + local.getZ();
            if (destino != null) {
                BlockPos alvo = BlockPos.containing(destino);
                detalhe += " -> destino " + alvo.getX() + " " + alvo.getY() + " " + alvo.getZ();
            }
        }
        return terminar(ok, motivo, detalhe);
    }

    /** Um lugar firme e livre junto de quem ele segue. So com teleporte_seguir=true. */
    private boolean teletransportar(NpcJogador corpo, Vec3 ponto) {
        var mundo = corpo.serverLevel();
        BlockPos base = BlockPos.containing(ponto);
        for (int dy = 0; dy >= -3; dy--) {
            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    BlockPos p = base.offset(dx, dy, dz);
                    if (!mundo.hasChunkAt(p) || !mundo.getBlockState(p.below()).isFaceSturdy(mundo, p.below(),
                            net.minecraft.core.Direction.UP) || mundo.getBlockState(p.below()).is(
                            net.minecraft.world.level.block.Blocks.MAGMA_BLOCK)) continue;
                    if (!livre(mundo, p) || !livre(mundo, p.above())) continue;
                    corpo.teleportTo(mundo, p.getX() + 0.5, p.getY(), p.getZ() + 0.5, corpo.getYRot(), 0);
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean livre(net.minecraft.server.level.ServerLevel mundo, BlockPos p) {
        var e = mundo.getBlockState(p);
        return e.getCollisionShape(mundo, p).isEmpty() && e.getFluidState().isEmpty()
                && !e.is(net.minecraft.tags.BlockTags.FIRE)
                && !e.is(net.minecraft.world.level.block.Blocks.POWDER_SNOW);
    }

    private Path calcular(NpcJogador corpo, BlockPos ate) {
        if (guia == null || guia.level() != corpo.level()) {
            guia = new Guia(corpo.level());
            guia.getAttribute(Attributes.FOLLOW_RANGE).setBaseValue(64);
            guia.getNavigation().setCanFloat(true); // atravessa pela superficie, nao pelo fundo
            ((net.minecraft.world.entity.ai.navigation.GroundPathNavigation) guia.getNavigation()).setCanOpenDoors(true);
        }
        guia.setPos(corpo.getX(), corpo.getY(), corpo.getZ());
        // nunca fora da altura do mundo: a busca desce bloco a bloco ate achar chao
        ate = ate.atY(Math.clamp(ate.getY(), corpo.level().getMinBuildHeight(), corpo.level().getMaxBuildHeight() - 1));
        guia.setOnGround(true); // a navegacao so calcula para quem esta no chao
        return guia.getNavigation().createPath(ate, 0);
    }

    /** O zumbi que so calcula rotas: as dele contam porta de madeira e portao como passagem. */
    private static final class Guia extends Zombie {
        Guia(net.minecraft.world.level.Level mundo) {
            super(EntityType.ZOMBIE, mundo);
        }

        @Override
        protected net.minecraft.world.entity.ai.navigation.PathNavigation createNavigation(net.minecraft.world.level.Level mundo) {
            return new net.minecraft.world.entity.ai.navigation.GroundPathNavigation(this, mundo) {
                @Override
                protected net.minecraft.world.level.pathfinder.PathFinder createPathFinder(int maximo) {
                    nodeEvaluator = new net.minecraft.world.level.pathfinder.WalkNodeEvaluator() {
                        @Override
                        public net.minecraft.world.level.pathfinder.PathType getPathType(
                                net.minecraft.world.level.pathfinder.PathfindingContext contexto, int x, int y, int z) {
                            var estado = contexto.getBlockState(new BlockPos(x, y, z));
                            if (estado.getBlock() instanceof net.minecraft.world.level.block.FenceGateBlock
                                    && fechada(estado)) {
                                return net.minecraft.world.level.pathfinder.PathType.DOOR_WOOD_CLOSED;
                            }
                            return super.getPathType(contexto, x, y, z);
                        }
                    };
                    nodeEvaluator.setCanPassDoors(true);
                    return new net.minecraft.world.level.pathfinder.PathFinder(nodeEvaluator, maximo);
                }
            };
        }
    }

    /** Ha, logo a frente, um chao ate dois blocos acima dos pes com espaco para ficar de pe. */
    private static boolean margemBaixa(NpcJogador corpo, double dx, double dz) {
        var mundo = corpo.serverLevel();
        double d = Math.hypot(dx, dz);
        if (d < 1e-3) return false;
        BlockPos frente = BlockPos.containing(corpo.getX() + dx / d * 0.8, corpo.getY(), corpo.getZ() + dz / d * 0.8);
        for (int sobe = 0; sobe <= 2; sobe++) {
            BlockPos p = frente.above(sobe);
            if (p.getY() - corpo.getY() < 2.0 && livre(mundo, p) && livre(mundo, p.above())
                    && !mundo.getBlockState(p.below()).getCollisionShape(mundo, p.below()).isEmpty()) return true;
        }
        return false;
    }

    /** Um ponto debaixo dagua vira o ponto boiando logo acima dele. */
    private static Vec3 naSuperficie(NpcJogador corpo, Vec3 ponto) {
        var mundo = corpo.serverLevel();
        BlockPos p = BlockPos.containing(ponto);
        if (!mundo.hasChunkAt(p) || !mundo.getFluidState(p).is(net.minecraft.tags.FluidTags.WATER)
                || !mundo.getFluidState(p.above()).is(net.minecraft.tags.FluidTags.WATER)) return ponto;
        while (p.getY() < mundo.getMaxBuildHeight() - 1
                && mundo.getFluidState(p.above()).is(net.minecraft.tags.FluidTags.WATER)) {
            p = p.above();
        }
        return new Vec3(ponto.x, p.getY(), ponto.z);
    }

    /** Sem tarefa de andar, nao fica no fundo: nada para cima quando a cabeca esta na agua. */
    private void boiar(NpcJogador corpo) {
        if (corpo == null || corpo.morreu() || corpo.isPassenger()) return;
        boolean submerso = corpo.isEyeInFluid(net.minecraft.tags.FluidTags.WATER);
        if (submerso || boiando) corpo.setJumping(submerso);
        boiando = submerso;
    }

    private Vec3 proximoPonto(NpcJogador corpo) {
        if (rota == null) return null;
        while (!rota.isDone()) {
            BlockPos no = rota.getNextNodePos();
            Vec3 centro = Vec3.atBottomCenterOf(no);
            if (Math.hypot(centro.x - corpo.getX(), centro.z - corpo.getZ()) > 0.45
                    || Math.abs(centro.y - corpo.getY()) > 1.2) {
                return centro;
            }
            rota.advance();
        }
        return null;
    }

    private static void olhar(NpcJogador corpo, double dx, double dz) {
        float yaw = (float) (Mth.atan2(dz, dx) * Mth.RAD_TO_DEG) - 90;
        corpo.setYRot(yaw);
        corpo.setXRot(0);
        corpo.setYHeadRot(yaw);
        corpo.setYBodyRot(yaw);
    }
}
