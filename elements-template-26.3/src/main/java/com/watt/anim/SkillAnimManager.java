package com.watt.anim;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;

public final class SkillAnimManager {
    private static final Map<Integer, ActiveAnim> CLIENT_ANIMS = new ConcurrentHashMap<>();

    public record ActiveAnim(SkillAnim anim, long startTimeMs, int durationTicks) {
        public float progress(long nowMs) {
            if (durationTicks <= 0) return 1.0f;
            return (float) (nowMs - startTimeMs) / (durationTicks * 50.0f);
        }
    }

    private SkillAnimManager() {}

    // เรียกใน Elements.onInitialize()
    public static void registerServer() {
        PayloadTypeRegistry.clientboundPlay().register(SkillAnimPayload.TYPE, SkillAnimPayload.CODEC);
    }

    // สั่งเล่นแอนิเมชันจากฝั่ง Server (ส่งให้ทุกคนในเซิร์ฟเวอร์เห็น)
    public static void play(Player player, SkillAnim anim) {
        play(player, anim, anim.defaultDurationTicks);
    }

    public static void play(Player player, SkillAnim anim, int durationTicks) {
        if (!(player instanceof ServerPlayer sp)) return;
        if (sp.level().getServer() == null) return;

        SkillAnimPayload packet = new SkillAnimPayload(sp.getId(), anim.ordinal(), durationTicks);
        for (ServerPlayer target : PlayerLookup.all(sp.level().getServer())) {
            ServerPlayNetworking.send(target, packet);
        }
    }

    public static void stop(Player player) {
        play(player, SkillAnim.NONE, 0);
    }

    // ฝั่ง Client รับ Packet มาเก็บไว้ให้ PlayerCastAnimMixin อ่าน
    public static void setClientAnim(int entityId, int animOrdinal, int durationTicks) {
        SkillAnim[] values = SkillAnim.values();
        SkillAnim anim = (animOrdinal >= 0 && animOrdinal < values.length)
                ? values[animOrdinal]
                : SkillAnim.NONE;

        if (anim == SkillAnim.NONE || durationTicks <= 0) {
            CLIENT_ANIMS.remove(entityId);
            return;
        }
        CLIENT_ANIMS.put(entityId, new ActiveAnim(anim, System.currentTimeMillis(), durationTicks));
    }

    public static ActiveAnim getClientAnim(int entityId) {
        ActiveAnim active = CLIENT_ANIMS.get(entityId);
        if (active == null) return null;
        if (active.progress(System.currentTimeMillis()) >= 1.0f) {
            CLIENT_ANIMS.remove(entityId);
            return null;
        }
        return active;
    }
}