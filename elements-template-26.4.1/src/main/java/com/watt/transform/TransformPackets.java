package com.watt.transform;

import java.util.UUID;

import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public class TransformPackets {

    // Client -> Server: ผู้เล่นกดปุ่ม X
    public record TransformRequestPayload() implements CustomPacketPayload {
        public static final Type<TransformRequestPayload> TYPE =
                new Type<>(Identifier.fromNamespaceAndPath("elements", "transform_request"));
        public static final StreamCodec<RegistryFriendlyByteBuf, TransformRequestPayload> CODEC =
                StreamCodec.unit(new TransformRequestPayload());

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    // Server -> Client: ส่งสถานะร่างเทพของแต่ละคนไปให้ทุกเครื่องเห็น
    public record SyncFormPayload(UUID playerUuid, int formOrdinal) implements CustomPacketPayload {
        public static final Type<SyncFormPayload> TYPE =
                new Type<>(Identifier.fromNamespaceAndPath("elements", "sync_form"));
        public static final StreamCodec<RegistryFriendlyByteBuf, SyncFormPayload> CODEC =
                StreamCodec.composite(
                        UUIDUtil.STREAM_CODEC, SyncFormPayload::playerUuid,
                        ByteBufCodecs.VAR_INT, SyncFormPayload::formOrdinal,
                        SyncFormPayload::new
                );

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }
}