package com.watt;

import com.mojang.blaze3d.platform.InputConstants;
import com.watt.transform.ElementalForm;
import com.watt.transform.ElementalFormManager;
import com.watt.transform.TransformPackets;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.KeyMapping;
import net.minecraft.resources.Identifier;

public class ElementsClient implements ClientModInitializer {
    private static final KeyMapping.Category ELEMENTS_CATEGORY =
            KeyMapping.Category.register(Identifier.fromNamespaceAndPath("elements", "keys"));
    private static KeyMapping transformKey;

    @Override
    public void onInitializeClient() {
        transformKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.elements.transform",
                InputConstants.Type.KEYBOARD,
                InputConstants.KEY_X,
                ELEMENTS_CATEGORY
        ));

        // ตรวจจับการกดปุ่ม X แล้วส่งคำขอไปที่ Server
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (transformKey.consumeClick()) {
                if (client.player != null) {
                    ClientPlayNetworking.send(new TransformPackets.TransformRequestPayload());
                }
            }
        });

        // รับสถานะร่างเทพจาก Server มาอัปเดตให้เครื่องเรามองเห็น
        ClientPlayNetworking.registerGlobalReceiver(
                TransformPackets.SyncFormPayload.TYPE,
                (payload, context) -> {
                    ElementalForm[] values = ElementalForm.values();
                    ElementalForm form = (payload.formOrdinal() >= 0 && payload.formOrdinal() < values.length)
                            ? values[payload.formOrdinal()] : ElementalForm.NONE;
                    context.client().execute(() -> ElementalFormManager.setClientForm(payload.playerUuid(), form));
                }
        );
    }
}