package com.watt;

import com.mojang.blaze3d.platform.InputConstants;
import com.watt.Elements;
import com.watt.network.CancelTpPayload;
import com.watt.network.TriggerTpPayload;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.KeyMapping;

public class ElementsClient implements ClientModInitializer {
	private static final KeyMapping.Category ELEMENTS_CATEGORY =
			KeyMapping.Category.register(Elements.id("main"));

	private static KeyMapping cancelTpKey;
	private static KeyMapping triggerTpKey;

	@Override
	public void onInitializeClient() {
		cancelTpKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.elements.cancel_tp",
				InputConstants.Type.KEYBOARD,
				InputConstants.KEY_R, // ปุ่มเริ่มต้นคือ R (ไปเปลี่ยนเองในเกมได้)
				ELEMENTS_CATEGORY
		));

		triggerTpKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
    "key.elements.trigger_tp",
    InputConstants.Type.KEYBOARD,
    InputConstants.KEY_T,
    ELEMENTS_CATEGORY
));

		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			while (cancelTpKey.consumeClick()) {
				if (client.player != null) {
					ClientPlayNetworking.send(new CancelTpPayload());
				}
			}


			while (triggerTpKey.consumeClick()) {
    if (client.player != null) {
        ClientPlayNetworking.send(new TriggerTpPayload());
    }
}
		});
	}
}