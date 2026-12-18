package com.watt.transform;



import com.watt.vfx.ElementalVfx;
import com.watt.anim.SkillAnim;
import com.watt.anim.SkillAnimManager;
import com.watt.item.custom.MahabhutaItem;
import com.watt.item.custom.OceanHeartItem;
import com.watt.item.custom.SolarLampItem;
import com.watt.item.custom.TerraCoreItem;
import com.watt.item.custom.TheBreathItem;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.particles.ParticleOptions;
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

    private static final ParticleOptions[] MAHABHUTA_AURA = new ParticleOptions[] {
            ParticleTypes.FLAME,
            ParticleTypes.SPLASH,
            ParticleTypes.HAPPY_VILLAGER,
            ParticleTypes.CLOUD,
            ParticleTypes.END_ROD
    };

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

    // ผูกดาบครบทั้ง 5 เล่มเข้ากับร่างเทพทั้ง 5 องค์
    private static ElementalForm getFormForWeapon(ItemStack stack) {
        Item item = stack.getItem();
        if (item instanceof SolarLampItem) return ElementalForm.FIRE;
        if (item instanceof OceanHeartItem) return ElementalForm.WATER;
        if (item instanceof TerraCoreItem) return ElementalForm.EARTH;
        if (item instanceof TheBreathItem) return ElementalForm.WIND;
        if (item instanceof MahabhutaItem) return ElementalForm.MAHABHUTA;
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

        // รีเซ็ตร่างกลับค่า Default ทันทีเมื่อผู้เล่นตาย
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, damageSource) -> {
            if (entity instanceof ServerPlayer player) {
                resetFormOnDeath(player);
            }
        });

        // ล้างสถานะเมื่อผู้เล่นออกจากเซิร์ฟเวอร์
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            UUID uuid = handler.player.getUUID();
            if (ACTIVE_FORMS.remove(uuid) != null) {
                var packet = new TransformPackets.SyncFormPayload(uuid, ElementalForm.NONE.ordinal());
                for (ServerPlayer target : PlayerLookup.all(server)) {
                    if (!target.getUUID().equals(uuid)) {
                        ServerPlayNetworking.send(target, packet);
                    }
                }
            }
        });

        // ปล่อยออร่า Particle รอบตัวต่อเนื่อง (ไม่คืนร่างอัตโนมัติเมื่อเลื่อน Hotbar)
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                ElementalForm form = getForm(player);
                if (form == ElementalForm.NONE) continue;

                // กันเหนียวอีกชั้น: ถ้าผู้เล่นตายหรือกำลังจะตาย ให้รีเซ็ตร่างทันที
                if (!player.isAlive() || player.isDeadOrDying()) {
                    resetFormOnDeath(player);
                    continue;
                }

                if (player.tickCount % 2 == 0) {
                    ServerLevel level = player.level();
                    double angle = (player.tickCount * 0.35) % (Math.PI * 2);
                    double rx = player.getX() + Math.cos(angle) * 0.9;
                    double rz = player.getZ() + Math.sin(angle) * 0.9;
                    double ry = player.getY() + 0.3 + (player.getRandom().nextDouble() * 1.4);

                    ParticleOptions particle = (form == ElementalForm.MAHABHUTA)
                            ? MAHABHUTA_AURA[(player.tickCount / 2) % MAHABHUTA_AURA.length]
                            : form.getAuraParticle();

                    if (particle != null) {
                        level.sendParticles(particle, rx, ry, rz, 1, 0.05, 0.05, 0.05, 0.01);
                    }
                }
            }
        });
    }

    private static void resetFormOnDeath(ServerPlayer player) {
        ElementalForm current = getForm(player);
        if (current == ElementalForm.NONE) return;
        setFormAndSync(player, ElementalForm.NONE);
        spawnDetransformBurst(player.level(), player, current, true);
    }

    private static void toggleTransform(ServerPlayer player) {
        if (!player.isAlive() || player.isDeadOrDying()) return;

        ElementalForm current = getForm(player);
        ElementalForm weaponForm = getFormForWeapon(player.getMainHandItem());
        ServerLevel level = player.level();

        if (current == ElementalForm.NONE) {
            // ยังไม่ได้แปลงร่าง -> ต้องถือดาบธาตุถึงจะแปลงร่างได้
            if (weaponForm == ElementalForm.NONE) return;
            setFormAndSync(player, weaponForm);
            spawnTransformBurst(level, player, weaponForm);
            return;
        }

        // กำลังอยู่ในร่างเทพแล้ว:
        // - ถ้าถือดาบธาตุอื่นอยู่แล้วกด X -> สลับเป็นร่างของดาบใหม่ทันที
        // - ถ้าถือดาบธาตุเดิม หรือถือของอื่น/มือเปล่า -> ปิดร่างกลับเป็นปกติ
        if (weaponForm != ElementalForm.NONE && weaponForm != current) {
            spawnDetransformBurst(level, player, current, false);
            setFormAndSync(player, weaponForm);
            spawnTransformBurst(level, player, weaponForm);
        } else {
            setFormAndSync(player, ElementalForm.NONE);
            spawnDetransformBurst(level, player, current, true);
        }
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

    // เอฟเฟกต์ระเบิดพลังตอนแปลงร่าง (ตามแต่ละธาตุ)
    private static void spawnTransformBurst(ServerLevel level, ServerPlayer player, ElementalForm form) {
        SkillAnimManager.play(player, SkillAnim.TRANSFORM_ASCEND);
        ElementalVfx.playTransformMandala(level, player, ElementalVfx.Theme.fromForm(form));
        double x = player.getX();
        double y = player.getY() + 1.0;
        double z = player.getZ();

        level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, x, y, z, 1, 0, 0, 0, 0);

        for (int i = 0; i < 36; i++) {
            double a = (Math.PI * 2 * i) / 36.0;
            ParticleOptions p = (form == ElementalForm.MAHABHUTA)
                    ? MAHABHUTA_AURA[i % MAHABHUTA_AURA.length]
                    : form.getAuraParticle();
            if (p != null) {
                level.sendParticles(p, x, y, z, 0, Math.cos(a) * 0.48, 0.16, Math.sin(a) * 0.48, 1.0);
            }
        }

        // เสาแสงพุ่งขึ้นรอบตัว
        for (int i = 0; i < 20; i++) {
            double a = (Math.PI * 2 * i) / 10.0;
            double h = i * 0.12;
            level.sendParticles(ParticleTypes.END_ROD, x + Math.cos(a) * 0.9, player.getY() + h, z + Math.sin(a) * 0.9,
                    1, 0.02, 0.08, 0.02, 0.03);
        }

        level.playSound(null, x, y, z, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS, 0.95f, 1.1f);
        switch (form) {
            case FIRE -> level.playSound(null, x, y, z, SoundEvents.FIRECHARGE_USE, SoundSource.PLAYERS, 1.2f, 0.85f);
            case WATER -> level.playSound(null, x, y, z, SoundEvents.CONDUIT_ACTIVATE, SoundSource.PLAYERS, 1.2f, 1.1f);
            case EARTH -> level.playSound(null, x, y, z, SoundEvents.MACE_SMASH_GROUND_HEAVY, SoundSource.PLAYERS, 1.1f, 0.9f);
            case WIND -> level.playSound(null, x, y, z, SoundEvents.BREEZE_WIND_CHARGE_BURST.value(), SoundSource.PLAYERS, 1.2f, 1.15f);
            case MAHABHUTA -> level.playSound(null, x, y, z, SoundEvents.BEACON_ACTIVATE, SoundSource.PLAYERS, 1.3f, 1.15f);
            default -> {}
        }
    }

    // เอฟเฟกต์สลายพลังตอนปิดร่าง (Detransform)
    private static void spawnDetransformBurst(ServerLevel level, ServerPlayer player, ElementalForm oldForm, boolean playSound) {
        double x = player.getX();
        double y = player.getY() + 1.0;
        double z = player.getZ();

        level.sendParticles(ParticleTypes.POOF, x, y, z, 22, 0.45, 0.65, 0.45, 0.08);
        for (int i = 0; i < 28; i++) {
            double a = (Math.PI * 2 * i) / 28.0;
            ParticleOptions p = (oldForm == ElementalForm.MAHABHUTA)
                    ? MAHABHUTA_AURA[i % MAHABHUTA_AURA.length]
                    : oldForm.getAuraParticle();
            if (p != null) {
                level.sendParticles(p, x + Math.cos(a) * 0.65, y, z + Math.sin(a) * 0.65,
                        0, Math.cos(a) * 0.25, 0.22, Math.sin(a) * 0.25, 0.9);
            }
        }

        if (playSound) {
            SkillAnimManager.play(player, SkillAnim.DETRANSFORM_RELEASE);
            ElementalVfx.playDetransformMist(level, player, ElementalVfx.Theme.fromForm(oldForm));
            level.playSound(null, x, y, z, SoundEvents.BEACON_DEACTIVATE, SoundSource.PLAYERS, 1.0f, 1.15f);
            level.playSound(null, x, y, z, SoundEvents.FIRE_EXTINGUISH, SoundSource.PLAYERS, 0.7f, 1.2f);
        }
    }
}