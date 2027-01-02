package br.companheiro.voz;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** O mesmo pacote que o mod do servidor espera (canal companheiro:fala). */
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
