package com.watt;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.watt.item.ModItems;
import com.watt.item.custom.MahabhutaItem;
import com.watt.network.CancelTpPayload;
import com.watt.network.TriggerTpPayload;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.resources.Identifier;

public class Elements implements ModInitializer {
	public static final String MOD_ID = "elements";

	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	@Override
	public void onInitialize() {
		ModItems.initialize();
		com.watt.anim.SkillAnimManager.registerServer();

		com.watt.transform.ElementalFormManager.registerServer();

		// ลงทะเบียน Packet ยกเลิก TP (Client -> Server)
		PayloadTypeRegistry.serverboundPlay().register(CancelTpPayload.TYPE, CancelTpPayload.CODEC);
		ServerPlayNetworking.registerGlobalReceiver(CancelTpPayload.TYPE, (payload, context) -> {
			context.server().execute(() -> {
				MahabhutaItem.cancelPendingTeleport(context.player());
			});
		});


		PayloadTypeRegistry.serverboundPlay().register(TriggerTpPayload.TYPE, TriggerTpPayload.CODEC);

ServerPlayNetworking.registerGlobalReceiver(TriggerTpPayload.TYPE, (payload, context) -> {
    context.server().execute(() -> {
        MahabhutaItem.triggerPendingTeleportNow(context.player());
    });
});

		LOGGER.info("Hello Fabric world!");
	}

	public static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(MOD_ID, path);
	}
}