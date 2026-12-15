package com.watt.transform;

import com.watt.item.custom.SolarLampItem;
import com.watt.item.custom.TerraCoreItem;
import com.watt.item.custom.TheBreathItem;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class ElementalFormManager {
    private static final Map<UUID, ElementalForm> ACTIVE_FORMS = new ConcurrentHashMap<>();

    public static ElementalForm getForm(Player player) {
        return ACTIVE_FORMS.getOrDefault(player.getUUID(), ElementalForm.NONE);
    }

    public static boolean isTransformedAs(Player player, ElementalForm required) {
        return getForm(player) == required;
    }

    public static void setClientForm(UUID uuid, ElementalForm form) {
        if (form == ElementalForm.NONE) {
            ACTIVE_FORMS.remove(uuid);
        } else {
            ACTIVE_FORMS.put(uuid, form);
        }
    }

    // ผูกดาบแต่ละเล่มเข้ากับร่างเทพ (ถ้าสร้างดาบน้ำ/จตุรเทพเพิ่มค่อยมาปลดคอมเมนต์)
    private static ElementalForm getFormForWeapon(ItemStack stack) {
        Item item = stack.getItem();
        if (item instanceof SolarLampItem) return ElementalForm.FIRE;
        if (item instanceof TerraCoreItem) return ElementalForm.EARTH;
        if (item instanceof TheBreathItem) return ElementalForm.WIND;
        // if (item instanceof OceanHeartItem) return ElementalForm.WATER;
        // if (item instanceof MahabhutaItem) return ElementalForm.MAHABHUTA;
        return ElementalForm.NONE;
    }

    public static void registerServer() {
        PayloadTypeRegistry.serverboundPlay().register(
                TransformPackets.TransformRequestPayload.TYPE,
                TransformPackets.TransformRequestPayload.CODEC
        );
        PayloadTypeRegistry.clientboundPlay().register(
                TransformPackets.SyncFormPayload.TYPE,
                TransformPackets.SyncFormPayload.CODEC
        );

        // รับคำสั่งเมื่อผู้เล่นกดปุ่ม X
        ServerPlayNetworking.registerGlobalReceiver(
                TransformPackets.TransformRequestPayload.TYPE,
                (payload, context) -> {
                    ServerPlayer player = context.player();
                    context.server().execute(() -> toggleTransform(player));
                }
        );

        // ซิงค์ร่างเทพให้ผู้เล่นที่เพิ่งเข้าเซิร์ฟเวอร์เห็น
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            ACTIVE_FORMS.forEach((uuid, form) ->
                    ServerPlayNetworking.send(handler.player, new TransformPackets.SyncFormPayload(uuid, form.ordinal()))
            );
        });

        // ปล่อยออร่า Particle รอบตัว + คืนร่างอัตโนมัติถ้าสลับไปถือของอื่น
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                ElementalForm form = getForm(player);
                if (form == ElementalForm.NONE) continue;

                if (getFormForWeapon(player.getMainHandItem()) != form) {
                    setFormAndSync(player, ElementalForm.NONE);
                    continue;
                }

                if (player.tickCount % 2 == 0 && form.getAuraParticle() != null) {
                    ServerLevel level = player.level();
                    double angle = (player.tickCount * 0.35) % (Math.PI * 2);
                    double rx = player.getX() + Math.cos(angle) * 0.9;
                    double rz = player.getZ() + Math.sin(angle) * 0.9;
                    double ry = player.getY() + 0.3 + (player.getRandom().nextDouble() * 1.4);
                    level.sendParticles(form.getAuraParticle(), rx, ry, rz, 1, 0.05, 0.05, 0.05, 0.01);
                }
            }
        });
    }

    private static void toggleTransform(ServerPlayer player) {
        ElementalForm current = getForm(player);
        ElementalForm weaponForm = getFormForWeapon(player.getMainHandItem());

        if (current != ElementalForm.NONE) {
            setFormAndSync(player, ElementalForm.NONE);
            return;
        }
        if (weaponForm == ElementalForm.NONE) return;

        setFormAndSync(player, weaponForm);
        spawnTransformBurst(player.level(), player, weaponForm);
    }

    private static void setFormAndSync(ServerPlayer player, ElementalForm newForm) {
        if (newForm == ElementalForm.NONE) {
            ACTIVE_FORMS.remove(player.getUUID());
        } else {
            ACTIVE_FORMS.put(player.getUUID(), newForm);
        }

        var packet = new TransformPackets.SyncFormPayload(player.getUUID(), newForm.ordinal());
        for (ServerPlayer target : PlayerLookup.all(player.level().getServer())) {
            ServerPlayNetworking.send(target, packet);
        }
    }

    private static void spawnTransformBurst(ServerLevel level, ServerPlayer player, ElementalForm form) {
        double x = player.getX(), y = player.getY() + 1.0, z = player.getZ();
        level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, x, y, z, 1, 0, 0, 0, 0);
        if (form.getAuraParticle() != null) {
            for (int i = 0; i < 36; i++) {
                double a = (Math.PI * 2 * i) / 36.0;
                level.sendParticles(form.getAuraParticle(), x, y, z, 0, Math.cos(a) * 0.45, 0.15, Math.sin(a) * 0.45, 1.0);
            }
        }
        level.playSound(null, x, y, z, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS, 1.0f, 1.1f);
        level.playSound(null, x, y, z, SoundEvents.FIRECHARGE_USE, SoundSource.PLAYERS, 1.2f, 0.8f);
    }
}