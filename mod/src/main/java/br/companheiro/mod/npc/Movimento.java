package br.companheiro.mod.npc;

import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;

import java.util.UUID;
import java.util.function.Supplier;

/**
 * Andar ate um lugar ou seguir um jogador. A rota vem da navegacao de um zumbi que nunca entra
 * no mundo; quem anda e o NPC, apertando "para a frente" e "pular" como um jogador.
 * Tudo roda na thread do servidor.
 */
public final class Movimento {
    /** Fim de uma tarefa. reason: arrived, no_path, stuck, other_dimension, target_left, gone, cancelled. */
    public record Fim(int tarefa, String tipo, boolean ok, String motivo) {}

    private static final int REPLANEJAR_TICKS = 20;
    private static final int TICKS_SEM_ANDAR = 40;
    private static final int TENTATIVAS = 3;
    private static final double DISTANCIA_SEGUINDO = 3;

    private int numero;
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

    private int comecar(String novoTipo, Vec3 ponto, UUID jogador, double tolerancia) {
        tipo = novoTipo;
        destino = ponto;
        alvo = jogador;
        chegada = tolerancia;
        rota = null;
        marca = null;
        falhas = 0;
        desdeRota = REPLANEJAR_TICKS;
        desdeMarca = 0;
        return tarefa = ++numero;
    }

    /** Para na hora. Devolve o fim da tarefa que havia, ou null. */
    public Fim parar(NpcJogador corpo, String motivo) {
        if (corpo != null) soltar(corpo);
        return terminar(false, motivo);
    }

    private Fim terminar(boolean ok, String motivo) {
        if (tipo == null) return null;
        Fim fim = new Fim(tarefa, tipo, ok, motivo);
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
        if (tipo == null) return null;
        NpcJogador corpo = corpoAtual.get();
        if (corpo == null || corpo.morreu()) return terminar(false, "gone");

        Vec3 ponto = destino;
        if (alvo != null) {
            ServerPlayer p = server.getPlayerList().getPlayer(alvo);
            if (p == null) return fim(corpo, false, "target_left");
            if (p.level() != corpo.level()) return fim(corpo, false, "other_dimension");
            ponto = p.position();
        }
        double horizontal = Math.hypot(ponto.x - corpo.getX(), ponto.z - corpo.getZ());
        if (horizontal <= chegada && Math.abs(ponto.y - corpo.getY()) <= 2) {
            soltar(corpo);
            if (tipo.equals("go_to")) return terminar(true, "arrived");
            olhar(corpo, ponto.x - corpo.getX(), ponto.z - corpo.getZ());
            marca = null;
            falhas = 0;
            return null;
        }

        if (++desdeRota >= REPLANEJAR_TICKS || rota == null) {
            desdeRota = 0;
            rota = calcular(corpo, BlockPos.containing(ponto));
        }
        if (marca == null || corpo.position().distanceToSqr(marca) > 1) {
            if (marca != null) falhas = 0;
            marca = corpo.position();
            desdeMarca = 0;
        } else if (++desdeMarca >= TICKS_SEM_ANDAR) {
            desdeMarca = 0;
            desdeRota = REPLANEJAR_TICKS;
            if (++falhas >= TENTATIVAS) {
                return fim(corpo, false, rota == null || !rota.canReach() ? "no_path" : "stuck");
            }
        }

        Vec3 proximo = proximoPonto(corpo);
        if (proximo == null) {
            soltar(corpo); // sem rota: espera a proxima tentativa
            return null;
        }
        double dx = proximo.x - corpo.getX();
        double dz = proximo.z - corpo.getZ();
        olhar(corpo, dx, dz);
        corpo.zza = 1;
        corpo.setSprinting(horizontal > 8 && !corpo.isInWater());
        corpo.setJumping(corpo.isInWater() || corpo.isInLava()
                || (corpo.onGround() && proximo.y - corpo.getY() > 0.6 && Math.hypot(dx, dz) < 1.6));
        return null;
    }

    private Fim fim(NpcJogador corpo, boolean ok, String motivo) {
        soltar(corpo);
        return terminar(ok, motivo);
    }

    private Path calcular(NpcJogador corpo, BlockPos ate) {
        if (guia == null || guia.level() != corpo.level()) {
            guia = new Zombie(EntityType.ZOMBIE, corpo.level());
            guia.getAttribute(Attributes.FOLLOW_RANGE).setBaseValue(64);
        }
        guia.setPos(corpo.getX(), corpo.getY(), corpo.getZ());
        guia.setOnGround(true); // a navegacao so calcula para quem esta no chao
        return guia.getNavigation().createPath(ate, 0);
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
