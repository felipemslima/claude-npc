package br.claudenpc.mod;

import carpet.patches.EntityPlayerMPFake;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** O corpo do Claude: um jogador falso do Carpet. Todos os metodos rodam na thread do servidor. */
final class Npc {
    static final String NOME = "Claude";
    private static final double ALCANCE_OLHAR = 48;
    // o Carpet busca o perfil em segundo plano; espera antes de tentar de novo
    private static final int ESPERA_SPAWN_TICKS = 20 * 20;

    private final Arquivos arquivos;
    private int esperando;

    Npc(Arquivos arquivos) {
        this.arquivos = arquivos;
    }

    EntityPlayerMPFake corpo(MinecraftServer server) {
        return server.getPlayerList().getPlayerByName(NOME) instanceof EntityPlayerMPFake falso ? falso : null;
    }

    boolean aparecer(MinecraftServer server, Vec3 pos, float yaw, float pitch, ResourceKey<Level> dimensao) {
        if (server.getPlayerList().getPlayerByName(NOME) != null && corpo(server) == null) {
            return false; // ha um jogador de verdade chamado Claude
        }
        Arquivos.Estado e = arquivos.estado;
        e.ativo = true;
        e.x = pos.x;
        e.y = pos.y;
        e.z = pos.z;
        e.yaw = yaw;
        e.pitch = pitch;
        e.dimensao = dimensao.location().toString();
        arquivos.salvarEstado();

        EntityPlayerMPFake atual = corpo(server);
        if (atual != null) {
            atual.teleportTo(server.getLevel(dimensao), pos.x, pos.y, pos.z, yaw, pitch);
            return true;
        }
        return criar(server);
    }

    private boolean criar(MinecraftServer server) {
        Arquivos.Estado e = arquivos.estado;
        ResourceKey<Level> dimensao = ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(e.dimensao));
        if (server.getLevel(dimensao) == null) dimensao = Level.OVERWORLD;
        esperando = ESPERA_SPAWN_TICKS;
        // criativo: nao morre nem passa fome; os blocos "criados do nada" vem na etapa 4
        boolean aceito = EntityPlayerMPFake.createFake(NOME, server, new Vec3(e.x, e.y, e.z), e.yaw, e.pitch,
                dimensao, GameType.CREATIVE, false);
        if (!aceito) ClaudeNpcMod.LOG.warn("O Carpet recusou criar o jogador {}", NOME);
        return aceito;
    }

    boolean sumir(MinecraftServer server) {
        EntityPlayerMPFake atual = corpo(server);
        arquivos.estado.ativo = false;
        arquivos.salvarEstado();
        esperando = 0;
        if (atual == null) return false;
        atual.kill(Component.literal("removido"));
        return true;
    }

    /** Chamado uma vez por segundo: traz o NPC de volta (reinicio, /kill) se ele deveria existir. */
    void conferir(MinecraftServer server) {
        if (corpo(server) != null) {
            esperando = 0;
            return;
        }
        if (esperando > 0) {
            esperando -= 20;
            return;
        }
        if (arquivos.estado.ativo && server.getPlayerList().getPlayerByName(NOME) == null) criar(server);
    }

    void guardarPosicao(MinecraftServer server) {
        EntityPlayerMPFake atual = corpo(server);
        if (atual == null || !arquivos.estado.ativo) return;
        Arquivos.Estado e = arquivos.estado;
        e.x = atual.getX();
        e.y = atual.getY();
        e.z = atual.getZ();
        e.yaw = atual.getYRot();
        e.pitch = atual.getXRot();
        e.dimensao = atual.level().dimension().location().toString();
        arquivos.salvarEstado();
    }

    void olharPara(MinecraftServer server, ServerPlayer alvo) {
        EntityPlayerMPFake atual = corpo(server);
        if (atual == null || alvo == null || alvo == atual || alvo.level() != atual.level()
                || atual.distanceTo(alvo) > ALCANCE_OLHAR) return;
        atual.lookAt(EntityAnchorArgument.Anchor.EYES, alvo.getEyePosition());
        atual.setYHeadRot(atual.getYRot());
        atual.setYBodyRot(atual.getYRot());
    }
}
