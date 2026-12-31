package br.companheiro.mod.npc;

import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;

/**
 * Conexao sem ninguem do outro lado: um canal Netty em memoria, e tudo que o servidor
 * manda e descartado. Ela nao entra na lista de conexoes do servidor, entao nao ha
 * keep-alive nem leitura de pacotes.
 */
final class ConexaoFalsa extends Connection {
    ConexaoFalsa() {
        super(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(this); // ativa o canal; isConnected() passa a valer
    }

    @Override
    public void send(Packet<?> pacote, PacketSendListener aoEnviar, boolean descarregar) {
        if (aoEnviar != null) aoEnviar.onSuccess(); // quem espera o envio (ex.: kick) segue em frente
    }
}
