package com.fallrush.client;

import net.minecraft.network.PacketByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

/**
 * Payload custom du canal {@code fallrush:hud}. Transporte les octets bruts
 * definis par le serveur (voir {@code com.fallrush.hud.Packets}). Le codec lit
 * l'integralite du buffer (protocole sans prefixe de longueur).
 */
public record HudPayload(byte[] data) implements CustomPayload {

    public static final CustomPayload.Id<HudPayload> ID =
            new CustomPayload.Id<>(Identifier.of("fallrush", "hud"));

    public static final PacketCodec<PacketByteBuf, HudPayload> CODEC = PacketCodec.ofStatic(
            (buf, payload) -> buf.writeBytes(payload.data),
            buf -> {
                byte[] b = new byte[buf.readableBytes()];
                buf.readBytes(b);
                return new HudPayload(b);
            });

    @Override
    public CustomPayload.Id<HudPayload> getId() {
        return ID;
    }
}
