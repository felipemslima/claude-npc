package br.companheiro.mod;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** O que o mod de voz do jogador manda: so o texto. Quem falou sai da conexao, nunca do pacote. */
public record FalaPayload(String texto) implements CustomPacketPayload {
    public static final int MAXIMO = 300;
    public static final Type<FalaPayload> TIPO =
            new Type<>(ResourceLocation.fromNamespaceAndPath("companheiro", "fala"));
    public static final StreamCodec<RegistryFriendlyByteBuf, FalaPayload> CODEC =
            ByteBufCodecs.stringUtf8(MAXIMO).map(FalaPayload::new, FalaPayload::texto).cast();

    @Override
    public Type<FalaPayload> type() {
        return TIPO;
    }
}
