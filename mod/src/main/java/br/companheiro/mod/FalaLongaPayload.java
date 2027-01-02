package br.companheiro.mod;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** A fala inteira de quem tem o mod de voz 0.22 ou mais novo. Quem falou sai da conexao. */
public record FalaLongaPayload(String texto) implements CustomPacketPayload {
    public static final int MAXIMO = 8000;
    public static final Type<FalaLongaPayload> TIPO =
            new Type<>(ResourceLocation.fromNamespaceAndPath("companheiro", "fala_longa"));
    public static final StreamCodec<RegistryFriendlyByteBuf, FalaLongaPayload> CODEC =
            ByteBufCodecs.stringUtf8(MAXIMO).map(FalaLongaPayload::new, FalaLongaPayload::texto).cast();

    @Override
    public Type<FalaLongaPayload> type() {
        return TIPO;
    }
}
