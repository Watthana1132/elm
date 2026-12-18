package com.watt.network;

import com.watt.Elements;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

public record TriggerTpPayload() implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<TriggerTpPayload> TYPE =
        new CustomPacketPayload.Type<>(Elements.id("trigger_tp"));

    public static final StreamCodec<RegistryFriendlyByteBuf, TriggerTpPayload> CODEC =
        StreamCodec.unit(new TriggerTpPayload());

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}