package br.companheiro.mod.npc;

import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Jogador falso proprio. Para o jogo e para outros mods e um ServerPlayer comum (esta na lista
 * de jogadores, dispara os eventos de entrada e saida, toma dano, carrega chunks). A diferenca
 * e que nao existe cliente: o que o cliente faria (mover, cair) roda aqui no servidor.
 */
public final class NpcJogador extends ServerPlayer {
    private boolean morto;

    private NpcJogador(MinecraftServer server, ServerLevel mundo, GameProfile perfil) {
        super(server, mundo, perfil, ClientInformation.createDefault());
    }

    /** Coloca um novo NPC no servidor, como se um jogador tivesse entrado. */
    static NpcJogador entrar(MinecraftServer server, ServerLevel mundo, String nome) {
        // id fixo derivado do nome: nao consulta a Mojang nem colide com contas originais
        GameProfile perfil = new GameProfile(UUIDUtil.createOfflinePlayerUUID(nome), nome);
        NpcJogador npc = new NpcJogador(server, mundo, perfil);
        server.getPlayerList().placeNewPlayer(new ConexaoFalsa(), npc,
                CommonListenerCookie.createInitial(perfil, false));
        // o arquivo do jogador pode ter sido salvo morto ou pegando fogo
        npc.unsetRemoved();
        npc.setHealth(npc.getMaxHealth());
        npc.deathTime = 0;
        npc.clearFire();
        npc.removeAllEffects();
        return npc;
    }

    /** Sai do servidor pelo mesmo caminho de um jogador que se desconecta. */
    public void sair(String motivo) {
        if (server.getPlayerList().getPlayer(getUUID()) != this) return;
        // mesmo caminho de um /kick: assim os eventos de saida do Fabric e dos mods disparam
        connection.disconnect(net.minecraft.network.chat.Component.literal(motivo));
    }

    public boolean morreu() {
        return morto;
    }

    @Override
    public void tick() {
        if (server.getTickCount() % 10 == 0) {
            connection.resetPosition();
            serverLevel().getChunkSource().move(this);
        }
        if (isChangingDimension()) hasChangedDimension(); // nao ha cliente para confirmar
        super.tick();
        doTick(); // normalmente chamado pela conexao: fisica, fome, efeitos
    }

    @Override
    protected void checkFallDamage(double y, boolean noChao, BlockState estado, BlockPos pos) {
        doCheckFallDamage(0, y, 0, noChao);
    }

    @Override
    public void die(DamageSource causa) {
        super.die(causa);
        morto = true; // o Npc tira o corpo e traz outro
    }
}
