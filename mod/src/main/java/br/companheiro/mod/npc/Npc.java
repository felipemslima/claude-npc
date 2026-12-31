package br.companheiro.mod.npc;

import br.companheiro.mod.config.Arquivos;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** O corpo do Claude. Todos os metodos rodam na thread do servidor. */
public final class Npc {
    public final String nome;
    private static final double ALCANCE_OLHAR = 48;
    private static final int ESPERA_RENASCER_TICKS = 40;

    private final Arquivos arquivos;
    private NpcJogador corpo;
    public final Movimento movimento = new Movimento();
    public final Construtor construtor = new Construtor();
    public final Trabalho trabalho = new Trabalho(movimento);
    public final Sobrevivencia sobrevivencia = new Sobrevivencia();
    private int esperando;

    public Npc(Arquivos arquivos) {
        this.nome = arquivos.nome;
        this.arquivos = arquivos;
    }

    /** O NPC no mundo, ou null. */
    public NpcJogador corpo(MinecraftServer server) {
        // foi expulso, ou alguem entrou com o mesmo nome: a referencia deixa de valer
        if (corpo != null && server.getPlayerList().getPlayer(corpo.getUUID()) != corpo) corpo = null;
        return corpo;
    }

    public boolean aparecer(MinecraftServer server, Vec3 pos, float yaw, float pitch, ResourceKey<Level> dimensao) {
        if (corpo(server) == null && server.getPlayerList().getPlayerByName(nome) != null) {
            return false; // ha outro jogador chamado Claude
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

        NpcJogador atual = corpo(server);
        if (atual != null) {
            atual.teleportTo(server.getLevel(dimensao), pos.x, pos.y, pos.z, yaw, pitch);
        } else {
            criar(server);
        }
        return true;
    }

    private void criar(MinecraftServer server) {
        Arquivos.Estado e = arquivos.estado;
        ResourceKey<Level> dimensao = ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(e.dimensao));
        ServerLevel mundo = server.getLevel(dimensao);
        if (mundo == null) mundo = server.overworld();
        corpo = NpcJogador.entrar(server, mundo, nome);
        corpo.teleportTo(mundo, e.x, e.y, e.z, e.yaw, e.pitch);
        corpo.setGameMode(arquivos.modo);
    }

    public boolean sumir(MinecraftServer server) {
        NpcJogador atual = corpo(server);
        arquivos.estado.ativo = false;
        arquivos.salvarEstado();
        esperando = 0;
        if (atual == null) return false;
        atual.sair("removido");
        corpo = null;
        return true;
    }

    /** A cada tick: recolhe o corpo morto e traz o NPC de volta se ele deveria existir. */
    public void conferir(MinecraftServer server) {
        NpcJogador atual = corpo(server);
        if (atual != null) {
            if (atual.morreu()) {
                sobrevivencia.morreu(atual);
                atual.sair("morreu");
                corpo = null;
                esperando = ESPERA_RENASCER_TICKS;
            }
            return;
        }
        if (esperando > 0) {
            esperando--;
        } else if (arquivos.estado.ativo && server.getPlayerList().getPlayerByName(nome) == null) {
            esperando = ESPERA_RENASCER_TICKS;
            criar(server);
        }
    }

    /** Ao desligar: guarda onde estava e sai antes de o servidor expulsar todo mundo. */
    public void desligar(MinecraftServer server) {
        NpcJogador atual = corpo(server);
        if (atual == null) return;
        if (arquivos.estado.ativo && !atual.morreu()) {
            Arquivos.Estado e = arquivos.estado;
            e.x = atual.getX();
            e.y = atual.getY();
            e.z = atual.getZ();
            e.yaw = atual.getYRot();
            e.pitch = atual.getXRot();
            e.dimensao = atual.level().dimension().location().toString();
            arquivos.salvarEstado();
        }
        atual.sair("servidor desligando");
        corpo = null;
    }

    public void olharPara(MinecraftServer server, ServerPlayer alvo) {
        NpcJogador atual = corpo(server);
        if (atual == null || alvo == null || alvo == atual || alvo.level() != atual.level()
                || atual.distanceTo(alvo) > ALCANCE_OLHAR
                || (movimento.ativo() && atual.zza != 0)) return; // andando: olha o caminho
        atual.lookAt(EntityAnchorArgument.Anchor.EYES, alvo.getEyePosition());
        atual.setYHeadRot(atual.getYRot());
        atual.setYBodyRot(atual.getYRot());
    }
}
