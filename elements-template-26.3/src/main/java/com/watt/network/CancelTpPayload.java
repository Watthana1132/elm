package com.watt.network;

import com.watt.Elements;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

public record CancelTpPayload() implements CustomPacketPayload {
	public static final CustomPacketPayload.Type<CancelTpPayload> TYPE =
			new CustomPacketPayload.Type<>(Elements.id("cancel_tp"));

	public static final StreamCodec<RegistryFriendlyByteBuf, CancelTpPayload> CODEC =
			StreamCodec.unit(new CancelTpPayload());

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}