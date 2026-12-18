package com.watt.item.custom;


import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

import com.watt.anim.SkillAnim;
import com.watt.anim.SkillAnimManager;
import com.watt.transform.ElementalForm;
import com.watt.transform.ElementalFormManager;
import com.watt.vfx.ElementalVfx;

import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.FloatTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.SlotAccess;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.EvokerFangs;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.hurtingprojectile.SmallFireball;
import net.minecraft.world.entity.projectile.hurtingprojectile.windcharge.WindCharge;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUseAnimation;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

public class MahabhutaItem extends Item {
    // โหมดพ้องธาตุตามสภาพแวดล้อม (Elemental Resonance)
    private enum ElementResonance {
        TIDAL,       // ในน้ำ / กลางฝน
        GALE,        // กลางอากาศ (สูง >= 3 บล็อก) หรือ ยอดเขา (Y >= 105)
        TERRA,       // ใต้ดิน / ในถ้ำ (ไม่เห็นฟ้า นอก Nether)
        SOLAR,       // Nether / ในลาวา / ใกล้ไฟ / กลางแดดจ้าบนพื้นเปิด
        EQUILIBRIUM  // จตุธาตุสมดุล (พื้นเปิดกลางคืน)
    }

    // สีหลอดชาร์จ 4 ธาตุ: ดิน (เขียว) -> น้ำ (ฟ้า) -> ลม (ขาว) -> ไฟ (ส้มทอง)
    private static final int COLOR_EARTH = 0x44DD55;
    private static final int COLOR_WATER = 0x00CCFF;
    private static final int COLOR_WIND = 0xFFFFFF;
    private static final int COLOR_FIRE = 0xFF5500;
    private static final int COLOR_AEGIS_FULL = 0xFFDD55;
    private static final int COLOR_AEGIS_LOW = 0x6644FF;

    private static final Map<Integer, Integer> LIVE_CHARGE_BAR_RATIO = Collections.synchronizedMap(new HashMap<>());
    private static final Map<Integer, Integer> LIVE_CHARGE_BAR_COLOR = Collections.synchronizedMap(new HashMap<>());

    // กันลูปหลังชาร์จ/กางม่านจบ
    private static final Map<UUID, Long> HOLD_LOCK_CLIENT = new HashMap<>();
    private static final Map<UUID, Long> HOLD_LOCK_SERVER = new HashMap<>();

    // ตัวนับคอมโบฟัน 5 ฮิต (ดิน -> น้ำ -> ลม -> ไฟ -> มหาภูตปะทุ!)
    private static final Map<UUID, Integer> HIT_COMBO_COUNT = new HashMap<>();

    // รอยไหม้สุริยะ (Solar Burn) — เช็กสถานะติดไฟได้แม้กับม็อบกันไฟอย่าง Warden หรือม็อบ Nether
    private static final Map<UUID, Long> SOLAR_BURN_UNTIL = new HashMap<>();

    // ตัวนับจำนวนครั้งที่ทุ่มกระแทกโดนศัตรู (ครบ 3 ครั้ง -> เรียกสายฟ้าล็อคเป้า!)
    private static final Map<UUID, Integer> CATACLYSM_HIT_COUNT = new HashMap<>();

    // นับจำนวนกระสุนที่ปัดได้ระหว่างกางม่านมหาภูต เพื่อเพิ่มความแรงตอนระเบิดสวนกลับ (Counter Burst)
    private static final Map<UUID, Integer> AEGIS_DEFLECT_COUNT = new HashMap<>();

    // เก็บพิกัด Magma Block ชั่วคราวจาก Lava Walker (คืนกลับเป็นลาวาหลัง 3 วิ)
    private record LavaBlockKey(ResourceKey<Level> dimension, BlockPos pos) {}
    private static final Map<LavaBlockKey, Long> TEMP_MAGMA_BLOCKS = new HashMap<>();

    // สถานะกำลังดิ่งกระแทกพื้น (สกิล 2: มหาอุกกาบาตธรณี — ยิ่งตกจากที่สูงยิ่งแรง สูงสุด 40D)
    private record CataclysmDropState(double startY, ElementResonance resonance, long expireTick) {}
    private static final Map<UUID, CataclysmDropState> ACTIVE_CATACLYSM_DROPS = new HashMap<>();

    // ระบบปักหมุดวาร์ปจตุธาตุ: หน่วงเวลา -> วาร์ป + ระเบิดสะสมดาเมจ (Anti-Camp + Echo Recall) -> คูลดาวน์แยกเฉพาะ TP 2.25 วิ (45 ticks)
    private static final long TP_DELAY_TICKS = 300L;
    private static final long TP_COOLDOWN_TICKS = 45L;
    private static final float TP_ECHO_DAMAGE_RATIO = 0.45f;
    private static final float TP_BURST_BASE_DAMAGE = 4.0f;
    private static final float TP_BURST_MAX_DAMAGE = 100.0f;
    private static final float TP_HEAL_RATIO = 0.12f;
    private static final float TP_MAX_HEAL = 20.0f; // 
    private static final double TP_BURST_RADIUS = 7.0;
    private static final int TP_MARKER_GLOW_COLOR = 0xFFDD55; // สีทองเรืองแสงของดาบปักหมุด (เปลี่ยนเป็น 0x55FFFF ได้ถ้าชอบสีฟ้า)
    private static class PendingAimTeleport {
        final UUID playerId;
        final ResourceKey<Level> dimension;
        final double targetX, targetY, targetZ;
        final long triggerTick;
        final UUID markerEntityId;
        float storedDamage = 0.0f;
        boolean detonating = false;

        PendingAimTeleport(UUID playerId, ResourceKey<Level> dimension,
                           double targetX, double targetY, double targetZ, long triggerTick,
                           UUID markerEntityId) {
            this.playerId = playerId;
            this.dimension = dimension;
            this.targetX = targetX;
            this.targetY = targetY;
            this.targetZ = targetZ;
            this.triggerTick = triggerTick;
            this.markerEntityId = markerEntityId;
        }
    }
    private static final Map<UUID, PendingAimTeleport> PENDING_AIM_TELEPORTS = new HashMap<>();
    private static final Map<UUID, Long> TP_COOLDOWN_UNTIL = new HashMap<>();

    // สกิล Passive คลิกซ้าย: คลื่นดาบแนวตัด (กว้าง 2 บล็อก สูง 1 บล็อก) — Shift=น้ำแข็ง | ในน้ำ=น้ำ | กลางอากาศ=ลม | บนพื้น=ไฟ (ครบ 5 สแต็ก -> สายฟ้าล็อคเป้า!)
    private enum SlashWaveElement { FIRE, WATER, WIND, ICE }
    private static final long SLASH_WAVE_COOLDOWN_TICKS = 10L;   // คูลดาวน์คลื่นฟาด 0.5 วิ
    private static final float SLASH_WAVE_DAMAGE = 1.5f;         // ดาเมจคลื่นดาบ (ฮิตที่ 2)
    private static final double SLASH_WAVE_SPEED = 1.35;         // ความเร็วคลื่น (บล็อก/tick)
    private static final int SLASH_WAVE_MAX_TICKS = 10;          // ระยะเวลาคลื่น (~13.5 บล็อก)
    private static final double SLASH_WAVE_HALF_WIDTH = 1.0;     // ครึ่งความกว้าง = 1.0 (รวมกว้าง 2 บล็อก)
    private static final double SLASH_WAVE_HALF_HEIGHT = 0.5;    // ครึ่งความสูง = 0.5 (รวมสูง 1 บล็อก)
    private static final int SLASH_WAVE_LIGHTNING_STACKS = 5;    // ฟาดคลื่นครบ 5 ครั้ง -> เรียกสายฟ้าล็อคเป้า
    private static class ActiveSlashWave {
        final UUID ownerId;
        final ResourceKey<Level> dimension;
        Vec3 pos;
        final Vec3 forward;
        final Vec3 right;
        final SlashWaveElement element;
        final boolean lightningCharged;
        final long expireTick;
        int ageTicks = 0;
        final Set<UUID> hitTargets = new HashSet<>();

        ActiveSlashWave(UUID ownerId, ResourceKey<Level> dimension, Vec3 startPos,
                        Vec3 forward, Vec3 right, SlashWaveElement element, boolean lightningCharged, long expireTick) {
            this.ownerId = ownerId;
            this.dimension = dimension;
            this.pos = startPos;
            this.forward = forward;
            this.right = right;
            this.element = element;
            this.lightningCharged = lightningCharged;
            this.expireTick = expireTick;
        }
    }
    private static final List<ActiveSlashWave> ACTIVE_SLASH_WAVES = new ArrayList<>();
    private static final Map<UUID, Long> SLASH_WAVE_COOLDOWN_UNTIL = new HashMap<>();
    private static final Map<UUID, Boolean> WAS_SWINGING = new HashMap<>();
    private static final Map<UUID, Integer> SLASH_WAVE_STACKS = new HashMap<>();
    private static final Map<UUID, Long> CHILLED_PARTICLE_UNTIL = new HashMap<>();

    // สถานะตัดอากาศ 3 วิ (จากโหมดวารี)
    private static final Map<UUID, Long> DROWNED_DEADLINE_TICK = new ConcurrentHashMap<>();
    private static final Map<UUID, Integer> DROWNED_TICK_COUNT = new ConcurrentHashMap<>();

    // คิวฝุ่นขี้เถ้าสำหรับเขี้ยว EvokerFangs
    private record PendingFangDust(ResourceKey<Level> dimension, double x, double y, double z, long triggerTick) {}
    private static final List<PendingFangDust> PENDING_FANG_DUST = new ArrayList<>();

    // คิวเวฟเขี้ยวหยดน้ำวงกลม (ขยายทีละวงแบบ TerraCore)
    private record PendingRippleRing(
            UUID ownerId,
            ResourceKey<Level> dimension,
            double centerX, double centerY, double centerZ,
            double radius,
            int fangCount,
            float ringDamage,
            long triggerTick
    ) {}
    private static final List<PendingRippleRing> PENDING_RIPPLE_RINGS = new ArrayList<>();

    // ติดตามศรจตุธาตุ (Solar Orb) ที่ยิงจากคลิกขวาบนพื้น เพื่อให้ระเบิดแปรผันตามธาตุนำ
    private static class TrackedResonantOrb {
        final ResourceKey<Level> dimension;
        final UUID fireballId;
        final UUID ownerId;
        final ElementResonance resonance;
        final long expireTick;
        Vec3 lastPos;

        TrackedResonantOrb(ResourceKey<Level> dimension, UUID fireballId, UUID ownerId,
                           ElementResonance resonance, long expireTick, Vec3 startPos) {
            this.dimension = dimension;
            this.fireballId = fireballId;
            this.ownerId = ownerId;
            this.resonance = resonance;
            this.expireTick = expireTick;
            this.lastPos = startPos;
        }
    }
    private static final List<TrackedResonantOrb> ACTIVE_RESONANT_ORBS = new ArrayList<>();

    // ติดตามลูกไฟอุกกาบาตในอัลติมหาภูตพิโรธ
    private static class TrackedJudgmentMeteor {
        final ResourceKey<Level> dimension;
        final UUID fireballId;
        final UUID ownerId;
        final long expireTick;
        Vec3 lastPos;

        TrackedJudgmentMeteor(ResourceKey<Level> dimension, UUID fireballId, UUID ownerId, long expireTick, Vec3 startPos) {
            this.dimension = dimension;
            this.fireballId = fireballId;
            this.ownerId = ownerId;
            this.expireTick = expireTick;
            this.lastPos = startPos;
        }
    }
    private static final List<TrackedJudgmentMeteor> ACTIVE_METEORS = new ArrayList<>();

    // อาณาเขตอัลติ: มหาภูตพิโรธ (พายุ 4 ธาตุ + ฝนอุกกาบาต + ปิดฉากเวฟเขี้ยวหยดน้ำ & Sonic Boom & สายฟ้า)
    private static class ActiveJudgment {
        final UUID ownerId;
        final ResourceKey<Level> dimension;
        final Vec3 center;
        final long startTick;
        final long endTick;

        ActiveJudgment(UUID ownerId, ResourceKey<Level> dimension, Vec3 center, long startTick, long endTick) {
            this.ownerId = ownerId;
            this.dimension = dimension;
            this.center = center;
            this.startTick = startTick;
            this.endTick = endTick;
        }
    }
    private static final List<ActiveJudgment> ACTIVE_JUDGMENTS = new ArrayList<>();

    public MahabhutaItem(Properties properties) {
        super(properties);
        ServerTickEvents.END_SERVER_TICK.register(MahabhutaItem::onServerTick);
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            for (PendingAimTeleport tp : PENDING_AIM_TELEPORTS.values()) {
                discardAnchorMarker(server, tp);
            }
            PENDING_AIM_TELEPORTS.clear();
            ACTIVE_SLASH_WAVES.clear();
        });
        ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, baseDamageTaken, damageTaken, blocked) -> {
            if (!blocked && damageTaken > 0.0f) {
                recordBlinkEchoDamage(entity, source, damageTaken);
            }
        });
        ServerLivingEntityEvents.ALLOW_DEATH.register((entity, source, damageAmount) -> {
            if (damageAmount > 0.0f) {
                recordBlinkEchoDamage(entity, source, damageAmount);
            }
            return true;
        });
    }

    // เสกดาบมหาภูตลอยปักหมุนเรืองแสง (Display.ItemDisplay) ตรงจุดหมุดวาร์ป
    private static UUID spawnAnchorMarker(ServerLevel level, double x, double y, double z, ItemStack swordStack) {
        Display.ItemDisplay marker = EntityTypes.ITEM_DISPLAY.create(level, EntitySpawnReason.TRIGGERED);
        if (marker == null) {
            return null;
        }

        CompoundTag nbt = new CompoundTag();
        nbt.putString("item_display", "fixed");
        nbt.putString("billboard", "fixed");
        nbt.putBoolean("Glowing", true);
        nbt.putInt("glow_color_override", TP_MARKER_GLOW_COLOR);
        nbt.putFloat("view_range", 2.0f);
        nbt.putInt("teleport_duration", 2);

        CompoundTag brightness = new CompoundTag();
        brightness.putInt("sky", 15);
        brightness.putInt("block", 15);
        nbt.put("brightness", brightness);

        CompoundTag transformation = new CompoundTag();
        ListTag translation = new ListTag();
        translation.add(FloatTag.valueOf(0.0f));
        translation.add(FloatTag.valueOf(0.0f));
        translation.add(FloatTag.valueOf(0.0f));
        transformation.put("translation", translation);

        ListTag scale = new ListTag();
        scale.add(FloatTag.valueOf(1.45f));
        scale.add(FloatTag.valueOf(1.45f));
        scale.add(FloatTag.valueOf(1.45f));
        transformation.put("scale", scale);

        // หมุนแกน Z +135 องศา ให้ปลายดาบชี้ปักลงพื้นแนวตั้งตรงๆ
        ListTag leftRot = new ListTag();
        leftRot.add(FloatTag.valueOf(0.0f));
        leftRot.add(FloatTag.valueOf(0.0f));
        leftRot.add(FloatTag.valueOf(0.9238795f));
        leftRot.add(FloatTag.valueOf(0.3826834f));
        transformation.put("left_rotation", leftRot);

        ListTag rightRot = new ListTag();
        rightRot.add(FloatTag.valueOf(0.0f));
        rightRot.add(FloatTag.valueOf(0.0f));
        rightRot.add(FloatTag.valueOf(0.0f));
        rightRot.add(FloatTag.valueOf(1.0f));
        transformation.put("right_rotation", rightRot);

        nbt.put("transformation", transformation);

        marker.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), nbt));
        marker.setPos(x, y + 1.05, z);
        marker.setGlowingTag(true);
        marker.setNoGravity(true);

        SlotAccess slot = marker.getSlot(0);
        if (slot != null) {
            slot.set(swordStack.copyWithCount(1));
        }

        level.addFreshEntity(marker);
        return marker.getUUID();
    }

    // ลบดาบปักหมุดออกจากโลกทันทีเมื่อวาร์ป/ยกเลิก/ตาย/สลับมิติ
    private static void discardAnchorMarker(MinecraftServer server, PendingAimTeleport tp) {
        if (server == null || tp == null || tp.markerEntityId == null) {
            return;
        }
        ServerLevel level = server.getLevel(tp.dimension);
        if (level == null) {
            return;
        }
        Entity marker = level.getEntity(tp.markerEntityId);
        if (marker != null && marker.isAlive()) {
            marker.discard();
        }
    }

    // ยิงคลื่นดาบแนวตัด (Passive คลิกซ้าย: Shift=คลื่นน้ำแข็ง | ในน้ำ=คลื่นน้ำ | กลางอากาศ=คลื่นลม | บนพื้น=คลื่นไฟ) ครบ 5 ครั้ง -> สายฟ้าล็อคเป้า
    private static void tryFireSlashWave(ServerLevel level, Player player) {
        long now = level.getServer().getTickCount();
        long cdUntil = SLASH_WAVE_COOLDOWN_UNTIL.getOrDefault(player.getUUID(), 0L);
        if (cdUntil > now) {
            return;
        }
        SLASH_WAVE_COOLDOWN_UNTIL.put(player.getUUID(), now + SLASH_WAVE_COOLDOWN_TICKS);

        SlashWaveElement elem;
        if (player.isShiftKeyDown()) {
            elem = SlashWaveElement.ICE;
        } else if (player.isInWater()) {
            elem = SlashWaveElement.WATER;
        } else if (!player.onGround()) {
            elem = SlashWaveElement.WIND;
        } else {
            elem = SlashWaveElement.FIRE;
        }

        int stacks = SLASH_WAVE_STACKS.getOrDefault(player.getUUID(), 0) + 1;
        boolean lightningCharged = stacks >= SLASH_WAVE_LIGHTNING_STACKS;
        if (lightningCharged) {
            SLASH_WAVE_STACKS.put(player.getUUID(), 0);
        } else {
            SLASH_WAVE_STACKS.put(player.getUUID(), stacks);
            if (stacks == SLASH_WAVE_LIGHTNING_STACKS - 1) {
                level.sendParticles(ParticleTypes.ELECTRIC_SPARK, player.getX(), player.getY() + 1.1, player.getZ(), 14, 0.45, 0.45, 0.45, 0.1);
                level.playSound(null, player.getX(), player.getY(), player.getZ(),
                    SoundEvents.RESPAWN_ANCHOR_CHARGE, SoundSource.PLAYERS, 0.65f, 1.55f);
            }
        }

        Vec3 forward = player.getLookAngle().normalize();
        Vec3 flatRight = new Vec3(-forward.z, 0.0, forward.x);
        Vec3 right = flatRight.lengthSqr() > 1.0E-4 ? flatRight.normalize() : new Vec3(1.0, 0.0, 0.0);
        Vec3 startPos = player.getEyePosition().subtract(0.0, 0.25, 0.0).add(forward.scale(1.0));

        ACTIVE_SLASH_WAVES.add(new ActiveSlashWave(
            player.getUUID(), level.dimension(), startPos, forward, right, elem, lightningCharged, now + SLASH_WAVE_MAX_TICKS
        ));

        level.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.PLAYERS, 0.9f, 1.25f);
        switch (elem) {
            case FIRE -> level.playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.FIRECHARGE_USE, SoundSource.PLAYERS, 0.55f, 1.35f);
            case WATER -> level.playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.PLAYER_SPLASH, SoundSource.PLAYERS, 0.7f, 1.3f);
            case WIND -> level.playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.BREEZE_WIND_CHARGE_BURST.value(), SoundSource.PLAYERS, 0.65f, 1.45f);
            case ICE -> {
                level.playSound(null, player.getX(), player.getY(), player.getZ(),
                    SoundEvents.PLAYER_HURT_FREEZE, SoundSource.PLAYERS, 0.75f, 1.35f);
                level.playSound(null, player.getX(), player.getY(), player.getZ(),
                    SoundEvents.PLAYER_HURT_FREEZE, SoundSource.PLAYERS, 0.45f, 1.6f);
            }
        }
        if (lightningCharged) {
            level.playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.TRIDENT_THUNDER.value(), SoundSource.PLAYERS, 0.7f, 1.4f);
            level.sendParticles(ParticleTypes.ELECTRIC_SPARK, startPos.x, startPos.y, startPos.z, 18, 0.5, 0.3, 0.5, 0.14);
        }
    }

    // สะสมดาเมจที่ผู้เล่นทำได้ระหว่างที่หมุดวาร์ปกำลังนับถอยหลังอยู่
    private static void recordBlinkEchoDamage(LivingEntity victim, DamageSource source, float amount) {
        if (source == null || PENDING_AIM_TELEPORTS.isEmpty()) {
            return;
        }
        Entity attacker = source.getEntity();
        if (!(attacker instanceof ServerPlayer sp) || victim == sp) {
            return;
        }
        PendingAimTeleport tp = PENDING_AIM_TELEPORTS.get(sp.getUUID());
        if (tp == null || tp.detonating) {
            return;
        }
        tp.storedDamage += amount;
    }

    // แปะสถานะไฟ + รอยไหม้สุริยะ (ทำงานกับทั้งม็อบทั่วไปและม็อบกันไฟ เช่น Warden / Nether Mobs)
    private static void markSolarBurn(ServerLevel serverLevel, LivingEntity target, float seconds) {
        target.igniteForSeconds(seconds);
        long ticks = Math.max(20L, Math.round(seconds * 20.0f));
        long now = serverLevel.getServer().getTickCount();
        SOLAR_BURN_UNTIL.put(target.getUUID(), now + ticks);
    }

    private static boolean isSolarBurning(ServerLevel serverLevel, LivingEntity target) {
        if (target.isOnFire()) {
            return true;
        }
        Long until = SOLAR_BURN_UNTIL.get(target.getUUID());
        if (until == null) {
            return false;
        }
        long now = serverLevel.getServer().getTickCount();
        if (until <= now) {
            SOLAR_BURN_UNTIL.remove(target.getUUID());
            return false;
        }
        return true;
    }

    // คอมโบระเบิดมาร์ก (Shatter Mark จาก TerraCore): ถ้าศัตรูติด Glowing -> แตกมาร์กโบนัส +5.0D + Slow III 2 วิ
    private static boolean triggerShatterMark(ServerLevel serverLevel, Player player, LivingEntity target) {
        if (!target.isCurrentlyGlowing()) {
            return false;
        }
        target.removeEffect(MobEffects.GLOWING);
        var src = player != null
            ? serverLevel.damageSources().playerAttack(player)
            : serverLevel.damageSources().magic();
        target.hurtServer(serverLevel, src, 5.0f);
        target.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 40, 2)); // Slow III 2 วิ

        BlockParticleOption mossParticle = new BlockParticleOption(ParticleTypes.BLOCK, Blocks.MOSS_BLOCK.defaultBlockState());
        serverLevel.sendParticles(ParticleTypes.EXPLOSION, target.getX(), target.getY() + 0.9, target.getZ(), 1, 0.1, 0.1, 0.1, 0.0);
        serverLevel.sendParticles(mossParticle, target.getX(), target.getY() + 0.8, target.getZ(), 24, 0.45, 0.5, 0.45, 0.12);
        serverLevel.sendParticles(ParticleTypes.WHITE_ASH, target.getX(), target.getY() + 1.0, target.getZ(), 18, 0.4, 0.5, 0.4, 0.08);
        serverLevel.playSound(null, target.getX(), target.getY(), target.getZ(),
            SoundEvents.MACE_SMASH_GROUND_HEAVY, SoundSource.PLAYERS, 1.0f, 1.15f);
        return true;
    }

    // ตรวจสอบธาตุนำตามสภาพแวดล้อมปัจจุบัน
    private static ElementResonance getActiveResonance(ServerLevel level, Player player) {
        if (player.isInWaterOrRain()) {
            return ElementResonance.TIDAL;
        }
        if ((!player.onGround() && getHeightAboveGround(level, player) >= 3.0) || player.getY() >= 105.0) {
            return ElementResonance.GALE;
        }
        if (level.dimension() != Level.NETHER && !level.canSeeSky(player.blockPosition())) {
            return ElementResonance.TERRA;
        }
        if (level.dimension() == Level.NETHER
            || player.isInLava()
            || hasNearbyFire(level, player, 5)
            || (level.isBrightOutside() && level.canSeeSky(player.blockPosition()))) {
            return ElementResonance.SOLAR;
        }
        return ElementResonance.EQUILIBRIUM;
    }

    private static boolean hasNearbyFire(ServerLevel level, Player player, int radius) {
        BlockPos center = player.blockPosition();
        for (BlockPos pos : BlockPos.betweenClosed(center.offset(-radius, -2, -radius), center.offset(radius, 2, radius))) {
            BlockState state = level.getBlockState(pos);
            if (state.is(Blocks.FIRE) || state.is(Blocks.SOUL_FIRE)
                || state.is(Blocks.LAVA) || state.is(Blocks.CAMPFIRE)
                || state.is(Blocks.SOUL_CAMPFIRE) || state.is(Blocks.MAGMA_BLOCK)) {
                return true;
            }
        }
        return false;
    }

    // คอมโบ Frost Shatter (จากโหมดวารี): โบนัส +4.5D แช่แข็ง + ฮีล 1 หัวใจ
    private static void triggerFrostShatter(ServerLevel serverLevel, Player player, LivingEntity target) {
        target.hurtServer(serverLevel, serverLevel.damageSources().freeze(), 4.5f);
        target.setTicksFrozen(0);
        target.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 40, 1));
        target.clearFire();
        if (player != null) {
            player.heal(2.0f);
        }
        double tx = target.getX();
        double ty = target.getY() + 0.9;
        double tz = target.getZ();
        serverLevel.sendParticles(ParticleTypes.SNOWFLAKE, tx, ty, tz, 30, 0.55, 0.55, 0.55, 0.14);
        serverLevel.sendParticles(ParticleTypes.GLOW, tx, ty + 0.1, tz, 18, 0.45, 0.45, 0.45, 0.08);
        serverLevel.sendParticles(ParticleTypes.END_ROD, tx, ty + 0.1, tz, 10, 0.3, 0.4, 0.3, 0.1);
        serverLevel.playSound(null, tx, ty, tz, SoundEvents.PLAYER_HURT_FREEZE, SoundSource.PLAYERS, 1.05f, 1.35f);
        serverLevel.playSound(null, tx, ty, tz, SoundEvents.PLAYER_HURT_FREEZE, SoundSource.PLAYERS, 0.9f, 1.2f);
    }

    // ปล่อยเวฟเขี้ยวหยดน้ำวงกลมหลายชั้น (แบบ TerraCore ที่สะอาดตาและอลังการ)
    private static void queueFangRippleWave(ServerLevel level, Player owner, double cx, double cy, double cz,
                                            double[] radii, int[] fangCounts, float ringDamage, int tickStep) {
        long baseTick = level.getServer().getTickCount();
        for (int i = 0; i < radii.length; i++) {
            PENDING_RIPPLE_RINGS.add(new PendingRippleRing(
                owner != null ? owner.getUUID() : null,
                level.dimension(), cx, cy, cz,
                radii[i], fangCounts[i], ringDamage,
                baseTick + (long) i * tickStep
            ));
        }
    }

    private static void onServerTick(MinecraftServer server) {
        long now = server.getTickCount();

        if (now % 100L == 0L) {
            if (!SOLAR_BURN_UNTIL.isEmpty()) {
                SOLAR_BURN_UNTIL.entrySet().removeIf(entry -> entry.getValue() <= now);
            }
            if (!TP_COOLDOWN_UNTIL.isEmpty()) {
                TP_COOLDOWN_UNTIL.entrySet().removeIf(entry -> entry.getValue() <= now);
            }
            if (!SLASH_WAVE_COOLDOWN_UNTIL.isEmpty()) {
                SLASH_WAVE_COOLDOWN_UNTIL.entrySet().removeIf(entry -> entry.getValue() <= now);
            }
        }

        // 0. คืน Magma Block จาก Lava Walker กลับเป็นลาวา
        if (!TEMP_MAGMA_BLOCKS.isEmpty()) {
            var lavaIt = TEMP_MAGMA_BLOCKS.entrySet().iterator();
            while (lavaIt.hasNext()) {
                var entry = lavaIt.next();
                if (entry.getValue() <= now) {
                    LavaBlockKey key = entry.getKey();
                    ServerLevel level = server.getLevel(key.dimension());
                    if (level == null || !level.getBlockState(key.pos()).is(Blocks.MAGMA_BLOCK)) {
                        lavaIt.remove();
                        continue;
                    }

                    boolean playerNearby = false;
                    for (ServerPlayer sp : level.players()) {
                        if (!sp.isShiftKeyDown() && sp.blockPosition().distSqr(key.pos()) <= 12) {
                            playerNearby = true;
                            break;
                        }
                    }
                    if (playerNearby) {
                        entry.setValue(now + 20);
                    } else {
                        level.setBlockAndUpdate(key.pos(), Blocks.LAVA.defaultBlockState());
                        level.sendParticles(ParticleTypes.LAVA,
                            key.pos().getX() + 0.5, key.pos().getY() + 1.0, key.pos().getZ() + 0.5,
                            2, 0.25, 0.1, 0.25, 0.02);
                        lavaIt.remove();
                    }
                }
            }
        }

        // 1. คิวฝุ่นเขี้ยว EvokerFangs
        if (!PENDING_FANG_DUST.isEmpty()) {
            var dustIt = PENDING_FANG_DUST.iterator();
            while (dustIt.hasNext()) {
                PendingFangDust dust = dustIt.next();
                if (dust.triggerTick() <= now) {
                    ServerLevel level = server.getLevel(dust.dimension());
                    if (level != null) {
                        level.sendParticles(ParticleTypes.WHITE_ASH, dust.x(), dust.y() + 0.6, dust.z(), 10, 0.3, 0.4, 0.3, 0.04);
                        level.sendParticles(ParticleTypes.FLAME, dust.x(), dust.y() + 0.5, dust.z(), 4, 0.25, 0.3, 0.25, 0.03);
                    }
                    dustIt.remove();
                }
            }
        }

        // 1.5 คิวเวฟเขี้ยวหยดน้ำวงกลม (Terra Resonance / Cataclysm / Ultimate — รองรับ Shatter Mark!)
        if (!PENDING_RIPPLE_RINGS.isEmpty()) {
            var ringIt = PENDING_RIPPLE_RINGS.iterator();
            while (ringIt.hasNext()) {
                PendingRippleRing ring = ringIt.next();
                if (ring.triggerTick() <= now) {
                    ServerLevel level = server.getLevel(ring.dimension());
                    if (level != null) {
                        ServerPlayer owner = ring.ownerId() != null ? server.getPlayerList().getPlayer(ring.ownerId()) : null;
                        BlockParticleOption moss = new BlockParticleOption(ParticleTypes.BLOCK, Blocks.MOSS_BLOCK.defaultBlockState());

                        for (int i = 0; i < ring.fangCount(); i++) {
                            double angle = (2.0 * Math.PI * i) / ring.fangCount();
                            double fx = ring.centerX() + Math.cos(angle) * ring.radius();
                            double fz = ring.centerZ() + Math.sin(angle) * ring.radius();
                            double fy = findGroundY(level, fx, ring.centerY(), fz);
                            level.addFreshEntity(new EvokerFangs(level, fx, fy, fz, (float) angle, 0, owner));
                            PENDING_FANG_DUST.add(new PendingFangDust(ring.dimension(), fx, fy, fz, now + 2));
                            level.sendParticles(moss, fx, fy + 0.35, fz, 5, 0.2, 0.2, 0.2, 0.08);
                            if (i % 2 == 0) {
                                level.sendParticles(ParticleTypes.TOTEM_OF_UNDYING, fx, fy + 0.5, fz, 2, 0.15, 0.2, 0.15, 0.06);
                            }
                        }
                        level.playSound(null, ring.centerX(), ring.centerY(), ring.centerZ(),
                            SoundEvents.CREAKING_ATTACK, SoundSource.PLAYERS, 0.85f, 0.9f + (float) (ring.radius() * 0.04));

                        if (ring.ringDamage() > 0.0f) {
                            double rMin = Math.max(0.0, ring.radius() - 1.2);
                            double rMax = ring.radius() + 1.2;
                            AABB box = AABB.ofSize(new Vec3(ring.centerX(), ring.centerY(), ring.centerZ()), rMax * 2.0, 5.0, rMax * 2.0);
                            List<LivingEntity> victims = level.getEntitiesOfClass(
                                LivingEntity.class, box,
                                e -> e != owner && e.isAlive() && !e.isSpectator()
                            );
                            for (LivingEntity target : victims) {
                                double dist = Math.hypot(target.getX() - ring.centerX(), target.getZ() - ring.centerZ());
                                if (dist >= rMin && dist <= rMax) {
                                    var src = owner != null ? level.damageSources().playerAttack(owner) : level.damageSources().magic();
                                    target.hurtServer(level, src, ring.ringDamage());
                                    target.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 50, 1));
                                    triggerShatterMark(level, owner, target);
                                }
                            }
                        }
                    }
                    ringIt.remove();
                }
            }
        }

        // 1.7 อัปเดตคลื่นดาบแนวตัด (Passive คลิกซ้าย: ไฟ / น้ำ / ลม — กว้าง 2 สูง 1 บล็อก)
        if (!ACTIVE_SLASH_WAVES.isEmpty()) {
            var waveIt = ACTIVE_SLASH_WAVES.iterator();
            while (waveIt.hasNext()) {
                ActiveSlashWave wave = waveIt.next();
                ServerLevel level = server.getLevel(wave.dimension);
                if (level == null || now > wave.expireTick) {
                    waveIt.remove();
                    continue;
                }

                ServerPlayer owner = server.getPlayerList().getPlayer(wave.ownerId);
                if (wave.ageTicks > 0) {
                    wave.pos = wave.pos.add(wave.forward.scale(SLASH_WAVE_SPEED));
                }
                wave.ageTicks++;

                // ชนบล็อกทึบ -> สลายคลื่นทันที
                BlockPos centerBlock = BlockPos.containing(wave.pos.x, wave.pos.y, wave.pos.z);
                if (!level.getBlockState(centerBlock).getCollisionShape(level, centerBlock).isEmpty()) {
                    switch (wave.element) {
                        case FIRE -> level.sendParticles(ParticleTypes.FLAME, wave.pos.x, wave.pos.y, wave.pos.z, 8, 0.3, 0.2, 0.3, 0.05);
                        case WATER -> level.sendParticles(ParticleTypes.SPLASH, wave.pos.x, wave.pos.y, wave.pos.z, 10, 0.3, 0.2, 0.3, 0.08);
                        case WIND -> level.sendParticles(ParticleTypes.CLOUD, wave.pos.x, wave.pos.y, wave.pos.z, 8, 0.3, 0.2, 0.3, 0.05);
                        case ICE -> {
                            level.sendParticles(ParticleTypes.SNOWFLAKE, wave.pos.x, wave.pos.y, wave.pos.z, 12, 0.35, 0.25, 0.35, 0.06);
                            level.sendParticles(ParticleTypes.GLOW, wave.pos.x, wave.pos.y, wave.pos.z, 6, 0.25, 0.2, 0.25, 0.04);
                        }
                    }
                    waveIt.remove();
                    continue;
                }

                // วาดพาร์ติเคิลคลื่นแนวตัดรูปพระจันทร์เสี้ยว (กว้าง 2 บล็อก สูง 1 บล็อก)
                for (int i = -4; i <= 4; i++) {
                    double t = i / 4.0; // -1.0 ถึง +1.0
                    double sideOffset = t * SLASH_WAVE_HALF_WIDTH;
                    double curveFwd = (1.0 - t * t) * 0.45;
                    Vec3 pt = wave.pos.add(wave.right.scale(sideOffset)).add(wave.forward.scale(curveFwd));

                    switch (wave.element) {
                        case FIRE -> {
                            level.sendParticles(ParticleTypes.FLAME, pt.x, pt.y, pt.z, 2, 0.06, 0.22, 0.06, 0.02);
                            if (Math.abs(i) <= 2) {
                                level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, pt.x, pt.y, pt.z, 1, 0.04, 0.16, 0.04, 0.01);
                            }
                            if (Math.abs(i) == 4) {
                                level.sendParticles(ParticleTypes.LAVA, pt.x, pt.y, pt.z, 1, 0.05, 0.12, 0.05, 0.02);
                            }
                        }
                        case WATER -> {
                            level.sendParticles(ParticleTypes.SPLASH, pt.x, pt.y, pt.z, 3, 0.06, 0.22, 0.06, 0.05);
                            level.sendParticles(ParticleTypes.BUBBLE_POP, pt.x, pt.y, pt.z, 1, 0.05, 0.18, 0.05, 0.02);
                            if (Math.abs(i) <= 2) {
                                level.sendParticles(ParticleTypes.SNOWFLAKE, pt.x, pt.y, pt.z, 1, 0.04, 0.16, 0.04, 0.01);
                            }
                            if (i == 0) {
                                level.sendParticles(ParticleTypes.GLOW, pt.x, pt.y, pt.z, 2, 0.08, 0.15, 0.08, 0.02);
                            }
                        }
                        case WIND -> {
                            level.sendParticles(ParticleTypes.CLOUD, pt.x, pt.y, pt.z, 2, 0.06, 0.22, 0.06, 0.02);
                            if (Math.abs(i) <= 2) {
                                level.sendParticles(ParticleTypes.END_ROD, pt.x, pt.y, pt.z, 1, 0.04, 0.15, 0.04, 0.01);
                            }
                        }
                        case ICE -> {
                            level.sendParticles(ParticleTypes.SNOWFLAKE, pt.x, pt.y, pt.z, 3, 0.06, 0.22, 0.06, 0.03);
                            if (Math.abs(i) <= 2) {
                                level.sendParticles(ParticleTypes.GLOW, pt.x, pt.y, pt.z, 1, 0.05, 0.16, 0.05, 0.02);
                            }
                            if (Math.abs(i) % 2 == 0) {
                                level.sendParticles(ParticleTypes.END_ROD, pt.x, pt.y, pt.z, 1, 0.04, 0.14, 0.04, 0.01);
                            }
                        }
                    }

                    // ประกายสายฟ้าวิ่งไปกับคลื่นเมื่อฟาดครบ 5 สแต็ก
                    if (wave.lightningCharged && Math.abs(i) % 2 == 0) {
                        level.sendParticles(ParticleTypes.ELECTRIC_SPARK, pt.x, pt.y, pt.z, 2, 0.08, 0.18, 0.08, 0.06);
                    }
                }
                if (wave.ageTicks % 2 == 1) {
                    level.sendParticles(ParticleTypes.SWEEP_ATTACK, wave.pos.x, wave.pos.y, wave.pos.z, 1, 0.0, 0.0, 0.0, 0.0);
                    if (wave.element == SlashWaveElement.WIND) {
                        level.sendParticles(ParticleTypes.GUST, wave.pos.x, wave.pos.y, wave.pos.z, 1, 0.12, 0.12, 0.12, 0.01);
                    }
                }

                // เช็กการชนศัตรูในขอบเขตกว้าง 2 บล็อก สูง 1 บล็อก (รีเซ็ต invulnerableTime เพื่อให้ติดเป็นฮิตที่ 2 แน่นอน!)
                AABB searchBox = AABB.ofSize(wave.pos, 3.4, 2.2, 3.4);
                List<LivingEntity> candidates = level.getEntitiesOfClass(
                    LivingEntity.class, searchBox,
                    e -> e != owner && e.isAlive() && !e.isSpectator() && !wave.hitTargets.contains(e.getUUID())
                );
                for (LivingEntity target : candidates) {
                    Vec3 targetCenter = target.position().add(0.0, target.getBbHeight() * 0.5, 0.0);
                    Vec3 rel = targetCenter.subtract(wave.pos);
                    double sideDist = Math.abs(rel.dot(wave.right));
                    double fwdDist = Math.abs(rel.dot(wave.forward));
                    double yDist = Math.abs(rel.y);

                    if (sideDist <= SLASH_WAVE_HALF_WIDTH + target.getBbWidth() * 0.5
                        && yDist <= SLASH_WAVE_HALF_HEIGHT + target.getBbHeight() * 0.5
                        && fwdDist <= SLASH_WAVE_SPEED + target.getBbWidth() * 0.5) {
                        wave.hitTargets.add(target.getUUID());

                        float dmg = SLASH_WAVE_DAMAGE;
                        if (wave.element == SlashWaveElement.FIRE && isSolarBurning(level, target)) {
                            dmg += 1.5f;
                        } else if (wave.element == SlashWaveElement.WIND && !target.onGround()) {
                            dmg *= 1.5f;
                        }

                        var src = owner != null ? level.damageSources().playerAttack(owner) : level.damageSources().magic();
                        target.setInvulnerableTime(0); // กันระบบอมตะชั่วคราวบล็อกฮิตที่ 2
                        target.hurtServer(level, src, dmg);

                        switch (wave.element) {
                            case FIRE -> markSolarBurn(level, target, 3.0f);
                            case WATER -> {
                                target.setTicksFrozen(Math.max(target.getTicksFrozen(), 100));
                                target.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 40, 0));
                            }
                            case WIND -> {
                                Vec3 curVel = target.getDeltaMovement();
                                target.setDeltaMovement(curVel.x + wave.forward.x * 0.25, Math.max(curVel.y, 0.28), curVel.z + wave.forward.z * 0.25);
                                target.syncVelocity = true;
                            }
                            case ICE -> {
                                target.setTicksFrozen(Math.max(target.getTicksFrozen(), 200));
                                target.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 70, 1)); // Slow II 3.5 วิ
                                CHILLED_PARTICLE_UNTIL.put(target.getUUID(), now + 70L);
                                level.sendParticles(ParticleTypes.SNOWFLAKE, target.getX(), target.getY() + target.getBbHeight() * 0.5, target.getZ(), 24, 0.45, 0.55, 0.45, 0.08);
                                level.sendParticles(ParticleTypes.GLOW, target.getX(), target.getY() + target.getBbHeight() * 0.5, target.getZ(), 10, 0.4, 0.45, 0.4, 0.04);
                                level.playSound(null, target.getX(), target.getY(), target.getZ(),
                                    SoundEvents.PLAYER_HURT_FREEZE, SoundSource.PLAYERS, 0.85f, 1.2f);
                            }
                        }

                        // ฟาดคลื่นครบ 5 ครั้ง -> เรียกสายฟ้าผ่าล็อคเป้าลงที่ม็อบที่โดนคลื่นฟาด!
                        if (wave.lightningCharged) {
                            LightningBolt bolt = EntityTypes.LIGHTNING_BOLT.create(level, EntitySpawnReason.TRIGGERED);
                            if (bolt != null) {
                                bolt.setPos(target.getX(), target.getY(), target.getZ());
                                if (owner != null) {
                                    bolt.setCause(owner);
                                }
                                level.addFreshEntity(bolt);
                            }
                            level.sendParticles(ParticleTypes.ELECTRIC_SPARK, target.getX(), target.getY() + 1.0, target.getZ(), 26, 0.5, 0.75, 0.5, 0.16);
                        }
                    }
                }
            }
        }

        // 2. ติดตามศรจตุธาตุ (Resonant Orb) จากคลิกขวาบนพื้น
        if (!ACTIVE_RESONANT_ORBS.isEmpty()) {
            var orbIt = ACTIVE_RESONANT_ORBS.iterator();
            while (orbIt.hasNext()) {
                TrackedResonantOrb orb = orbIt.next();
                ServerLevel level = server.getLevel(orb.dimension);
                if (level == null) {
                    orbIt.remove();
                    continue;
                }
                Entity entity = level.getEntity(orb.fireballId);
                if (entity != null && entity.isAlive() && now < orb.expireTick) {
                    orb.lastPos = entity.position();
                    double spin = now * 0.9;
                    double ox = Math.cos(spin) * 0.28;
                    double oz = Math.sin(spin) * 0.28;
                    switch (orb.resonance) {
                        case TIDAL -> {
                            level.sendParticles(ParticleTypes.SPLASH, orb.lastPos.x + ox, orb.lastPos.y, orb.lastPos.z + oz, 4, 0.1, 0.1, 0.1, 0.04);
                            level.sendParticles(ParticleTypes.SNOWFLAKE, orb.lastPos.x - ox, orb.lastPos.y, orb.lastPos.z - oz, 2, 0.08, 0.08, 0.08, 0.02);
                            level.sendParticles(ParticleTypes.GLOW, orb.lastPos.x, orb.lastPos.y, orb.lastPos.z, 1, 0.05, 0.05, 0.05, 0.01);
                        }
                        case GALE -> {
                            level.sendParticles(ParticleTypes.CLOUD, orb.lastPos.x + ox, orb.lastPos.y, orb.lastPos.z + oz, 3, 0.08, 0.08, 0.08, 0.02);
                            level.sendParticles(ParticleTypes.END_ROD, orb.lastPos.x - ox, orb.lastPos.y, orb.lastPos.z - oz, 1, 0.05, 0.05, 0.05, 0.01);
                        }
                        case TERRA -> {
                            BlockParticleOption moss = new BlockParticleOption(ParticleTypes.BLOCK, Blocks.MOSS_BLOCK.defaultBlockState());
                            level.sendParticles(moss, orb.lastPos.x + ox, orb.lastPos.y, orb.lastPos.z + oz, 4, 0.1, 0.1, 0.1, 0.04);
                            level.sendParticles(ParticleTypes.TOTEM_OF_UNDYING, orb.lastPos.x - ox, orb.lastPos.y, orb.lastPos.z - oz, 2, 0.08, 0.08, 0.08, 0.04);
                        }
                        default -> {
                            level.sendParticles(ParticleTypes.FLAME, orb.lastPos.x + ox, orb.lastPos.y, orb.lastPos.z + oz, 4, 0.08, 0.08, 0.08, 0.02);
                            level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, orb.lastPos.x - ox, orb.lastPos.y, orb.lastPos.z - oz, 2, 0.06, 0.06, 0.06, 0.02);
                            level.sendParticles(ParticleTypes.END_ROD, orb.lastPos.x, orb.lastPos.y, orb.lastPos.z, 1, 0.05, 0.05, 0.05, 0.01);
                        }
                    }
                } else {
                    if (entity != null && entity.isAlive()) {
                        entity.discard();
                    }
                    ServerPlayer owner = server.getPlayerList().getPlayer(orb.ownerId);
                    detonateResonantOrb(level, owner, orb.lastPos, orb.resonance);
                    orbIt.remove();
                }
            }
        }

        // 2.5 ปักหมุดวาร์ปจตุธาตุ (ดาบมหาภูตลอยปักหมุนเรืองแสง + สะสมดาเมจ Echo Recall + ระเบิด 4 ธาตุกันดักตี + ฮีลแบบสมดุล + CD แยก 2.25 วิหลังวาร์ป)
        if (!PENDING_AIM_TELEPORTS.isEmpty()) {
            var tpIt = PENDING_AIM_TELEPORTS.entrySet().iterator();
            while (tpIt.hasNext()) {
                PendingAimTeleport tp = tpIt.next().getValue();
                ServerPlayer sp = server.getPlayerList().getPlayer(tp.playerId);
                if (sp == null || !sp.isAlive() || sp.isSpectator()
                    || !sp.level().dimension().equals(tp.dimension)
                    || !(sp.level() instanceof ServerLevel tpLevel)) {
                    discardAnchorMarker(server, tp);
                    tpIt.remove();
                    continue;
                }

                long ticksLeft = tp.triggerTick - now;
                if (ticksLeft > 0) {
                    // พาร์ติเคิลมาร์กจุดรวม 4 ธาตุ + หมุนดาบมหาภูตลอยเรืองแสงตลอดเวลานับถอยหลัง
                    if (ticksLeft % 2L == 0L) {
                        boolean finalPhase = ticksLeft <= 40L;

                        // อัปเดตการหมุนและลอยขึ้นลงของดาบปักหมุด (เร่งหมุนเร็วขึ้นในช่วง 2 วิสุดท้าย)
                        if (tp.markerEntityId != null) {
                            Entity marker = tpLevel.getEntity(tp.markerEntityId);
                            if (marker != null && marker.isAlive()) {
                                float rotSpeed = finalPhase ? 18.0f : 6.0f;
                                float yaw = (now * rotSpeed) % 360.0f;
                                double bobY = tp.targetY + 1.05 + Math.sin(now * 0.14) * 0.14;
                                marker.setPos(tp.targetX, bobY, tp.targetZ);
                                marker.setYRot(yaw);
                            }
                        }

                        double spinSpeed = finalPhase ? 0.65 : 0.28;
                        double spin = now * spinSpeed;
                        double r = finalPhase ? (0.45 + (ticksLeft / 40.0) * 0.65) : 1.1;
                        BlockParticleOption mossParticle = new BlockParticleOption(ParticleTypes.BLOCK, Blocks.MOSS_BLOCK.defaultBlockState());

                        for (int i = 0; i < 4; i++) {
                            double a = spin + (Math.PI * 0.5 * i);
                            double rx = tp.targetX + Math.cos(a) * r;
                            double rz = tp.targetZ + Math.sin(a) * r;
                            double ry = tp.targetY + 0.25 + (finalPhase ? (40L - ticksLeft) * 0.025 : 0.0);
                            if (i == 0) {
                                tpLevel.sendParticles(ParticleTypes.FLAME, rx, ry, rz, 2, 0.05, 0.08, 0.05, 0.02);
                            } else if (i == 1) {
                                tpLevel.sendParticles(ParticleTypes.SPLASH, rx, ry, rz, 3, 0.06, 0.08, 0.06, 0.03);
                                tpLevel.sendParticles(ParticleTypes.GLOW, rx, ry + 0.1, rz, 1, 0.04, 0.06, 0.04, 0.01);
                            } else if (i == 2) {
                                tpLevel.sendParticles(ParticleTypes.CLOUD, rx, ry, rz, 2, 0.06, 0.08, 0.06, 0.02);
                                if (finalPhase && ticksLeft % 6L == 0L) {
                                    tpLevel.sendParticles(ParticleTypes.GUST, rx, ry + 0.2, rz, 1, 0.08, 0.08, 0.08, 0.01);
                                }
                            } else {
                                tpLevel.sendParticles(mossParticle, rx, ry, rz, 2, 0.06, 0.08, 0.06, 0.04);
                                tpLevel.sendParticles(ParticleTypes.TOTEM_OF_UNDYING, rx, ry + 0.1, rz, 1, 0.05, 0.08, 0.05, 0.03);
                            }
                        }

                        // เสาแสงระบุตำแหน่งมาร์กให้เห็นชัดจากระยะไกล
                        if (ticksLeft % 4L == 0L) {
                            tpLevel.sendParticles(ParticleTypes.END_ROD, tp.targetX, tp.targetY + 0.85, tp.targetZ, 2, 0.12, 0.55, 0.12, 0.02);
                        }

                        // Subtitle นับถอยหลังเหนือ Hotbar (Actionbar) พร้อมแสดงพลัง Echo ที่สะสมไว้
                        String secStr = String.format(Locale.ROOT, "%.1f", ticksLeft / 20.0);
                        float previewBurst = Math.min(TP_BURST_BASE_DAMAGE + (tp.storedDamage * TP_ECHO_DAMAGE_RATIO), TP_BURST_MAX_DAMAGE);
                        String echoTag = tp.storedDamage > 0.0f
                            ? String.format(Locale.ROOT, " | Echo: %.1fD", previewBurst)
                            : "";
                        Component actionBar = finalPhase
                            ? Component.literal("✦ Counting down: " + secStr + " s" + echoTag + " ✦").withStyle(ChatFormatting.RED, ChatFormatting.BOLD)
                            : Component.literal("✦ Blink: Teleport in " + secStr + " s" + echoTag + " ✦").withStyle(ChatFormatting.AQUA);
                        sp.sendOverlayMessage(actionBar);
                    }

                    // เสียงติ๊กเตือน 3-2-1 วินาทีสุดท้าย
                    if (ticksLeft == 60L || ticksLeft == 40L || ticksLeft == 20L) {
                        float pitch = ticksLeft == 20L ? 1.55f : (ticksLeft == 40L ? 1.25f : 1.0f);
                        tpLevel.playSound(null, sp.getX(), sp.getY(), sp.getZ(),
                            SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 0.8f, pitch);
                    }
                    continue;
                }

                // ครบกำหนดเวลา -> สลายดาบปักหมุดแล้ววาร์ปกลับจุดมาร์ก (ไม่จำกัดระยะในมิติเดียวกัน)
                tpIt.remove();
                executePendingTeleport(server, tpLevel, sp, tp, now);
            }
        }

        // 3. ติดตามลูกไฟอุกกาบาตของอัลติมหาภูตพิโรธ
        if (!ACTIVE_METEORS.isEmpty()) {
            var meteorIt = ACTIVE_METEORS.iterator();
            while (meteorIt.hasNext()) {
                TrackedJudgmentMeteor tracked = meteorIt.next();
                ServerLevel level = server.getLevel(tracked.dimension);
                if (level == null) {
                    meteorIt.remove();
                    continue;
                }

                Entity entity = level.getEntity(tracked.fireballId);
                if (entity != null && entity.isAlive() && now < tracked.expireTick) {
                    tracked.lastPos = entity.position();
                    level.sendParticles(ParticleTypes.FLAME, tracked.lastPos.x, tracked.lastPos.y, tracked.lastPos.z, 5, 0.18, 0.18, 0.18, 0.03);
                    level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, tracked.lastPos.x, tracked.lastPos.y, tracked.lastPos.z, 3, 0.14, 0.14, 0.14, 0.02);
                    if (now % 2L == 0L) {
                        level.sendParticles(ParticleTypes.LAVA, tracked.lastPos.x, tracked.lastPos.y, tracked.lastPos.z, 2, 0.12, 0.12, 0.12, 0.02);
                        level.sendParticles(ParticleTypes.END_ROD, tracked.lastPos.x, tracked.lastPos.y, tracked.lastPos.z, 1, 0.08, 0.08, 0.08, 0.01);
                    }
                } else {
                    if (entity != null && entity.isAlive()) {
                        entity.discard();
                    }
                    ServerPlayer owner = server.getPlayerList().getPlayer(tracked.ownerId);
                    detonateJudgmentMeteor(level, owner, tracked.lastPos);
                    meteorIt.remove();
                }
            }
        }

        // 4. อัปเดตอัลติ: มหาภูตพิโรธ (Mahabhuta Judgment)
        if (!ACTIVE_JUDGMENTS.isEmpty()) {
            var judgeIt = ACTIVE_JUDGMENTS.iterator();
            while (judgeIt.hasNext()) {
                ActiveJudgment j = judgeIt.next();
                ServerLevel level = server.getLevel(j.dimension);
                if (level == null) {
                    judgeIt.remove();
                    continue;
                }

                ServerPlayer owner = server.getPlayerList().getPlayer(j.ownerId);
                long elapsed = now - j.startTick;
                double radius = 10.0;

                if (now < j.endTick) {
                    double spin = elapsed * 0.45;
                    for (int h = 0; h <= 9; h += 2) {
                        double funnelR = 1.4 + (h / 9.0) * 4.4;
                        double angle = spin + h * 0.6;
                        double px1 = j.center.x + Math.cos(angle) * funnelR;
                        double pz1 = j.center.z + Math.sin(angle) * funnelR;
                        double px2 = j.center.x + Math.cos(angle + Math.PI) * funnelR;
                        double pz2 = j.center.z + Math.sin(angle + Math.PI) * funnelR;

                        level.sendParticles(ParticleTypes.GUST, px1, j.center.y + h, pz1, 1, 0.15, 0.15, 0.15, 0.02);
                        level.sendParticles(ParticleTypes.FLAME, px1, j.center.y + h, pz1, 4, 0.22, 0.22, 0.22, 0.04);
                        level.sendParticles(ParticleTypes.BUBBLE_POP, px2, j.center.y + h, pz2, 4, 0.22, 0.22, 0.22, 0.05);
                        level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, px2, j.center.y + h, pz2, 3, 0.2, 0.2, 0.2, 0.04);
                        if (h % 4 == 0) {
                            level.sendParticles(ParticleTypes.END_ROD, px1, j.center.y + h, pz1, 1, 0.1, 0.1, 0.1, 0.02);
                        }
                    }

                    if (elapsed % 2 == 0) {
                        for (int arm = 0; arm < 4; arm++) {
                            double a = spin + (Math.PI * 0.5 * arm);
                            double rx = j.center.x + Math.cos(a) * 6.8;
                            double rz = j.center.z + Math.sin(a) * 6.8;
                            level.sendParticles(ParticleTypes.NAUTILUS, rx, j.center.y + 0.9, rz, 3, 0.3, 0.25, 0.3, 0.12);
                            level.sendParticles(ParticleTypes.SNOWFLAKE, rx, j.center.y + 0.5, rz, 3, 0.3, 0.2, 0.3, 0.04);
                            level.sendParticles(ParticleTypes.SPLASH, rx, j.center.y + 0.4, rz, 3, 0.25, 0.2, 0.25, 0.06);
                        }
                    }

                    if (elapsed % 5 == 0 && owner != null && owner.isAlive()) {
                        var rand = level.getRandom();
                        double tx = j.center.x + (rand.nextDouble() - 0.5) * 9.0;
                        double tz = j.center.z + (rand.nextDouble() - 0.5) * 9.0;
                        double sx = tx + (rand.nextDouble() - 0.5) * 3.0;
                        double sy = j.center.y + 17.0 + rand.nextDouble() * 4.0;
                        double sz = tz + (rand.nextDouble() - 0.5) * 3.0;

                        Vec3 dir = new Vec3(tx - sx, j.center.y - sy, tz - sz).normalize();
                        SmallFireball meteor = new SmallFireball(level, owner, dir);
                        meteor.setPos(sx, sy, sz);
                        meteor.setDeltaMovement(dir.scale(1.8));
                        level.addFreshEntity(meteor);

                        ACTIVE_METEORS.add(new TrackedJudgmentMeteor(
                            j.dimension, meteor.getUUID(), j.ownerId, now + 80L, new Vec3(sx, sy, sz)
                        ));
                        level.playSound(null, tx, j.center.y, tz, SoundEvents.FIRECHARGE_USE, SoundSource.PLAYERS, 0.95f, 0.75f);
                    }

                    if (elapsed % 10 == 0) {
                        level.playSound(null, j.center.x, j.center.y + 2.0, j.center.z,
                            SoundEvents.BREEZE_WHIRL, SoundSource.PLAYERS, 1.35f, 0.85f);
                        level.playSound(null, j.center.x, j.center.y + 1.0, j.center.z,
                            SoundEvents.BUBBLE_COLUMN_WHIRLPOOL_AMBIENT, SoundSource.PLAYERS, 1.1f, 0.9f);
                    }

                    if (elapsed % 4 == 0) {
                        AABB area = AABB.ofSize(j.center, radius * 2.0, 12.0, radius * 2.0);
                        List<LivingEntity> targets = level.getEntitiesOfClass(
                            LivingEntity.class, area,
                            e -> e != owner && e.isAlive() && !e.isSpectator()
                        );

                        for (LivingEntity target : targets) {
                            Vec3 toCenter = new Vec3(j.center.x - target.getX(), 0.0, j.center.z - target.getZ());
                            Vec3 pullDir = toCenter.lengthSqr() > 0.25 ? toCenter.normalize() : Vec3.ZERO;
                            Vec3 tangent = new Vec3(-pullDir.z, 0.0, pullDir.x);
                            Vec3 swirl = pullDir.scale(0.38).add(tangent.scale(0.32));
                            double liftY = target.getY() < j.center.y + 4.0 ? 0.35 : 0.05;

                            target.setDeltaMovement(swirl.x, liftY, swirl.z);
                            target.syncVelocity = true;
                            target.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 40, 1));
                            target.addEffect(new MobEffectInstance(MobEffects.WITHER, 40, 1));
                            target.setTicksFrozen(Math.max(target.getTicksFrozen(), 160));
                            target.setAirSupply(0);
                        }
                    }
                } else {
                    // ระเบิดปิดฉากอัลติมหาภูตพิโรธ (14.0D + เวฟเขี้ยวหยดน้ำ 3 วง + สายฟ้าปิดฉาก!)
                    level.playSound(null, j.center.x, j.center.y, j.center.z,
                        SoundEvents.WARDEN_SONIC_BOOM, SoundSource.PLAYERS, 1.65f, 0.88f);
                    level.playSound(null, j.center.x, j.center.y, j.center.z,
                        SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS, 1.65f, 0.7f);
                    level.playSound(null, j.center.x, j.center.y, j.center.z,
                        SoundEvents.CREAKING_DEATH, SoundSource.PLAYERS, 1.4f, 0.8f);
                    level.playSound(null, j.center.x, j.center.y, j.center.z,
                        SoundEvents.ANVIL_LAND, SoundSource.PLAYERS, 1.25f, 0.65f);

                    level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, j.center.x, j.center.y + 1.5, j.center.z, 3, 2.2, 1.0, 2.2, 0.0);
                    level.sendParticles(ParticleTypes.SONIC_BOOM, j.center.x, j.center.y + 2.0, j.center.z, 6, 2.6, 1.5, 2.6, 0.0);
                    level.sendParticles(ParticleTypes.GUST_EMITTER_LARGE, j.center.x, j.center.y + 1.5, j.center.z, 3, 2.2, 1.0, 2.2, 0.0);
                    level.sendParticles(ParticleTypes.TOTEM_OF_UNDYING, j.center.x, j.center.y + 2.0, j.center.z, 95, 3.2, 2.0, 3.2, 0.5);
                    level.sendParticles(ParticleTypes.FLAME, j.center.x, j.center.y + 1.2, j.center.z, 75, 3.8, 1.4, 3.8, 0.22);
                    level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, j.center.x, j.center.y + 1.2, j.center.z, 60, 3.8, 1.4, 3.8, 0.22);
                    level.sendParticles(ParticleTypes.SNOWFLAKE, j.center.x, j.center.y + 1.5, j.center.z, 65, 3.8, 1.5, 3.8, 0.14);
                    level.sendParticles(ParticleTypes.END_ROD, j.center.x, j.center.y + 1.8, j.center.z, 40, 2.8, 1.5, 2.8, 0.25);

                    AABB blastArea = AABB.ofSize(j.center, radius * 2.0, 12.0, radius * 2.0);
                    List<LivingEntity> victims = level.getEntitiesOfClass(
                        LivingEntity.class, blastArea,
                        e -> e != owner && e.isAlive() && !e.isSpectator()
                    );
                    int lightningCount = 0;
                    for (LivingEntity target : victims) {
                        var dmgSource = owner != null
                            ? level.damageSources().explosion(owner, owner)
                            : level.damageSources().magic();
                        target.hurtServer(level, dmgSource, 14.0f);
                        markSolarBurn(level, target, 5.0f);
                        target.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 80, 2));
                        target.addEffect(new MobEffectInstance(MobEffects.WITHER, 80, 1));

                        if (lightningCount < 3) {
                            LightningBolt bolt = EntityTypes.LIGHTNING_BOLT.create(level, EntitySpawnReason.TRIGGERED);
                            if (bolt != null) {
                                bolt.setPos(target.getX(), target.getY(), target.getZ());
                                if (owner != null) {
                                    bolt.setCause(owner);
                                }
                                level.addFreshEntity(bolt);
                            }
                            lightningCount++;
                        }

                        Vec3 away = new Vec3(target.getX() - j.center.x, 0.0, target.getZ() - j.center.z);
                        Vec3 dir = away.lengthSqr() > 0.01 ? away.normalize() : new Vec3(0, 0, 1);
                        target.setDeltaMovement(dir.x * 1.45, 0.8, dir.z * 1.45);
                        target.syncVelocity = true;
                    }

                    // ปิดฉากด้วยเวฟเขี้ยวหยดน้ำวงกลม 3 ชั้น (8 -> 12 -> 16 เขี้ยว)
                    queueFangRippleWave(
                        level, owner, j.center.x, j.center.y, j.center.z,
                        new double[]{ 2.6, 5.2, 8.0 },
                        new int[]{ 8, 12, 16 },
                        4.0f, 3
                    );

                    judgeIt.remove();
                }
            }
        }

        // 5. สถานะตัดอากาศ 3 วิ (จากโหมดวารี)
        if (!DROWNED_DEADLINE_TICK.isEmpty()) {
            var it = DROWNED_DEADLINE_TICK.entrySet().iterator();
            while (it.hasNext()) {
                var entry = it.next();
                if (entry.getValue() <= now) {
                    it.remove();
                    DROWNED_TICK_COUNT.remove(entry.getKey());
                    continue;
                }
                Entity entity = null;
                for (ServerLevel level : server.getAllLevels()) {
                    Entity found = level.getEntity(entry.getKey());
                    if (found != null) {
                        entity = found;
                        break;
                    }
                }
                if (!(entity instanceof LivingEntity living) || !living.isAlive()) {
                    it.remove();
                    DROWNED_TICK_COUNT.remove(entry.getKey());
                    continue;
                }
                ServerLevel level = (ServerLevel) living.level();
                int count = DROWNED_TICK_COUNT.getOrDefault(entry.getKey(), 0) + 1;
                DROWNED_TICK_COUNT.put(entry.getKey(), count);
                if (count % 20 == 0) {
                    living.setAirSupply(0);
                }
                if (count % 5 == 0) {
                    level.sendParticles(ParticleTypes.BUBBLE_POP, living.getX(), living.getY() + 0.4, living.getZ(), 4, 0.25, 0.35, 0.25, 0.05);
                }
            }
        }

        // 6. พาร์ติเคิลเกล็ดน้ำแข็งวนรอบตัวม็อบที่โดนคลื่นน้ำแข็ง (Shift + คลิกซ้าย)
        if (!CHILLED_PARTICLE_UNTIL.isEmpty() && now % 4L == 0L) {
            var chillIt = CHILLED_PARTICLE_UNTIL.entrySet().iterator();
            while (chillIt.hasNext()) {
                var entry = chillIt.next();
                if (entry.getValue() <= now) {
                    chillIt.remove();
                    continue;
                }
                Entity found = null;
                for (ServerLevel lvl : server.getAllLevels()) {
                    Entity e = lvl.getEntity(entry.getKey());
                    if (e != null) {
                        found = e;
                        break;
                    }
                }
                if (!(found instanceof LivingEntity living) || !living.isAlive()) {
                    chillIt.remove();
                    continue;
                }
                ServerLevel lvl = (ServerLevel) living.level();
                lvl.sendParticles(ParticleTypes.SNOWFLAKE,
                    living.getX(), living.getY() + living.getBbHeight() * 0.55, living.getZ(),
                    6, 0.4, 0.45, 0.4, 0.03);
            }
        }
    }

    private static void detonateResonantOrb(ServerLevel level, Player owner, Vec3 pos, ElementResonance resonance) {
        double radius = resonance == ElementResonance.TIDAL ? 3.2 : 2.8;
        level.playSound(null, pos.x, pos.y, pos.z, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS, 0.95f, 1.2f);
        level.sendParticles(ParticleTypes.EXPLOSION, pos.x, pos.y + 0.25, pos.z, 2, 0.35, 0.25, 0.35, 0.0);

        switch (resonance) {
            case TIDAL -> {
                level.playSound(null, pos.x, pos.y, pos.z, SoundEvents.PLAYER_HURT_FREEZE, SoundSource.PLAYERS, 1.0f, 1.3f);
                level.sendParticles(ParticleTypes.SPLASH, pos.x, pos.y + 0.3, pos.z, 35, 0.9, 0.5, 0.9, 0.15);
                level.sendParticles(ParticleTypes.SNOWFLAKE, pos.x, pos.y + 0.35, pos.z, 26, 0.8, 0.45, 0.8, 0.1);
                level.sendParticles(ParticleTypes.GLOW, pos.x, pos.y + 0.4, pos.z, 16, 0.7, 0.4, 0.7, 0.08);
            }
            case TERRA -> {
                BlockParticleOption moss = new BlockParticleOption(ParticleTypes.BLOCK, Blocks.MOSS_BLOCK.defaultBlockState());
                level.sendParticles(moss, pos.x, pos.y + 0.3, pos.z, 30, 0.85, 0.45, 0.85, 0.14);
                level.sendParticles(ParticleTypes.TOTEM_OF_UNDYING, pos.x, pos.y + 0.4, pos.z, 18, 0.7, 0.4, 0.7, 0.15);
                // โหมดดิน: ผุดวงเขี้ยวหยดน้ำ 6 เขี้ยวตรงจุดตกทันที!
                queueFangRippleWave(level, owner, pos.x, pos.y, pos.z, new double[]{ 2.0 }, new int[]{ 6 }, 3.5f, 1);
            }
            case GALE -> {
                level.playSound(null, pos.x, pos.y, pos.z, SoundEvents.BREEZE_WIND_CHARGE_BURST.value(), SoundSource.PLAYERS, 1.1f, 1.2f);
                level.sendParticles(ParticleTypes.GUST_EMITTER_SMALL, pos.x, pos.y + 0.3, pos.z, 3, 0.5, 0.3, 0.5, 0.0);
                level.sendParticles(ParticleTypes.CLOUD, pos.x, pos.y + 0.35, pos.z, 24, 0.8, 0.45, 0.8, 0.12);
                level.sendParticles(ParticleTypes.END_ROD, pos.x, pos.y + 0.4, pos.z, 12, 0.5, 0.4, 0.5, 0.1);
            }
            default -> {
                level.playSound(null, pos.x, pos.y, pos.z, SoundEvents.FIRECHARGE_USE, SoundSource.PLAYERS, 1.0f, 1.05f);
                level.sendParticles(ParticleTypes.FLAME, pos.x, pos.y + 0.3, pos.z, 32, 0.85, 0.5, 0.85, 0.15);
                level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, pos.x, pos.y + 0.35, pos.z, 14, 0.65, 0.4, 0.65, 0.1);
                level.sendParticles(ParticleTypes.LAVA, pos.x, pos.y + 0.3, pos.z, 14, 0.65, 0.4, 0.65, 0.08);
                level.sendParticles(ParticleTypes.END_ROD, pos.x, pos.y + 0.4, pos.z, 8, 0.5, 0.35, 0.5, 0.08);
            }
        }

        AABB blastBox = AABB.ofSize(pos, radius * 2.0, 4.5, radius * 2.0);
        List<LivingEntity> victims = level.getEntitiesOfClass(
            LivingEntity.class, blastBox,
            e -> e != owner && e.isAlive() && !e.isSpectator()
                && e.position().distanceToSqr(pos) <= radius * radius
        );
        for (LivingEntity target : victims) {
            float dmg = 5.5f;
            if (resonance == ElementResonance.SOLAR && isSolarBurning(level, target)) {
                dmg += 3.0f;
            }
            if (resonance == ElementResonance.GALE && !target.onGround()) {
                dmg *= 1.5f;
            }
            var src = owner != null ? level.damageSources().explosion(owner, owner) : level.damageSources().magic();
            target.hurtServer(level, src, dmg);

            switch (resonance) {
                case TIDAL -> {
                    if (target.getTicksFrozen() >= 100) {
                        triggerFrostShatter(level, owner, target);
                    } else {
                        target.setTicksFrozen(150);
                        target.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 50, 1));
                    }
                    DROWNED_TICK_COUNT.remove(target.getUUID());
                    DROWNED_DEADLINE_TICK.put(target.getUUID(), (long) level.getServer().getTickCount() + 60);
                }
                case GALE -> {
                    target.setDeltaMovement(target.getDeltaMovement().x, 0.6, target.getDeltaMovement().z);
                    target.syncVelocity = true;
                }
                case TERRA -> {
                    target.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 60, 1));
                    triggerShatterMark(level, owner, target);
                }
                case SOLAR -> markSolarBurn(level, target, 5.0f);
                case EQUILIBRIUM -> {
                    markSolarBurn(level, target, 3.0f);
                    target.setTicksFrozen(Math.max(target.getTicksFrozen(), 100));
                    target.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 40, 0));
                }
            }
        }
    }

    private static void detonateJudgmentMeteor(ServerLevel level, Player owner, Vec3 pos) {
        level.sendParticles(ParticleTypes.EXPLOSION, pos.x, pos.y + 0.5, pos.z, 3, 0.6, 0.35, 0.6, 0.0);
        level.sendParticles(ParticleTypes.LAVA, pos.x, pos.y + 0.4, pos.z, 16, 0.95, 0.45, 0.95, 0.08);
        level.sendParticles(ParticleTypes.FLAME, pos.x, pos.y + 0.45, pos.z, 28, 1.1, 0.5, 1.1, 0.14);
        level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, pos.x, pos.y + 0.5, pos.z, 12, 0.85, 0.4, 0.85, 0.1);
        level.playSound(null, pos.x, pos.y, pos.z, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS, 0.9f, 1.15f);

        AABB area = AABB.ofSize(pos, 7.0, 5.0, 7.0);
        List<LivingEntity> victims = level.getEntitiesOfClass(
            LivingEntity.class, area,
            e -> e != owner && e.isAlive() && !e.isSpectator() && e.position().distanceToSqr(pos) <= 12.25
        );
        for (LivingEntity target : victims) {
            boolean wasOnFire = isSolarBurning(level, target);
            float dmg = wasOnFire ? 8.0f : 5.0f;
            var dmgSource = owner != null
                ? level.damageSources().explosion(owner, owner)
                : level.damageSources().explosion(null, null);
            target.hurtServer(level, dmgSource, dmg);
            markSolarBurn(level, target, 5.0f);
        }
    }

    // ลบ Resistance IV ทันทีเมื่อหยุดชาร์จ/ปล่อยสกิล (คืนสู่ Resistance II ปกติ)
    private static void clearChargeResistance(Player player) {
        MobEffectInstance res = player.getEffect(MobEffects.RESISTANCE);
        if (res != null && res.getAmplifier() >= 3) {
            player.removeEffect(MobEffects.RESISTANCE);
        }
    }

    // วัดความสูงจากพื้นใต้เท้าถึงตัวผู้เล่น (รองรับทั้ง Client/Server)
    private static double getHeightAboveGround(Level level, Player player) {
        if (player.onGround()) {
            return 0.0;
        }
        Vec3 start = player.position();
        Vec3 end = start.subtract(0.0, 64.0, 0.0);
        BlockHitResult hit = level.clip(new ClipContext(
            start, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player
        ));
        if (hit.getType() == HitResult.Type.BLOCK) {
            return Math.max(0.0, start.y - hit.getLocation().y);
        }
        return 64.0;
    }

    // ==========================================
    // Tooltip คำอธิบายสกิล
    // ==========================================
    @SuppressWarnings("deprecation")
    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, TooltipDisplay displayComponent, Consumer<Component> textConsumer, TooltipFlag flag) {
        textConsumer.accept(Component.literal("✦ มหาภูต (Mahābhūta — จตุธาตุพ้องภูมิ)").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
        textConsumer.accept(Component.literal("• Passive อมตะธาตุ: Regen II, Speed II, Strength II, Resistance II (ชาร์จได้ Resistance IV), เดินน้ำ/ลาวา, ล้างดีบัฟ").withStyle(ChatFormatting.GRAY));
        textConsumer.accept(Component.literal("• พ้องธาตุอัตโนมัติ: ในน้ำ/ฝน (วารี) | กลางอากาศ/ยอดเขา (วายุ) | ใต้ดิน/ถ้ำ (พสุธา) | แดดจ้า/ไฟ/Nether (อัคนี)").withStyle(ChatFormatting.AQUA));
        textConsumer.accept(Component.literal("• คลิกซ้าย (Passive คลื่นดาบแนวตัด 2x1): Shift=คลื่นน้ำแข็ง | ในน้ำ=คลื่นน้ำ | กลางอากาศ=คลื่นลม | บนพื้น=คลื่นไฟ (ครบ 5 ครั้ง -> สายฟ้าล็อคเป้า!)").withStyle(ChatFormatting.GOLD));
        textConsumer.accept(Component.literal("• ฟันคอมโบ 5 ฮิต: ดิน (Slow) -> น้ำ (Freeze/Shatter) -> ลม (ลอย) -> ไฟ (เผา) -> ฮิต 5 ระเบิดมหาภูต +7.5D AOE + Shatter Mark!").withStyle(ChatFormatting.YELLOW));
        textConsumer.accept(Component.literal(""));
        textConsumer.accept(Component.literal("• คลิกขวา (บนพื้น): ศรจตุธาตุแปรผันตามธาตุนำ (Solar Orb+WindCharge) / ก้มพื้นระเบิดดีดตัว + เสกเขี้ยวพสุธา 2 วงทันที").withStyle(ChatFormatting.WHITE));
        textConsumer.accept(Component.literal("• วิ่ง + คลิกขวา (ไม่ย่อ, ไม่ก้มพื้น, สูง < 3 บล็อก): พุ่งทะลวงจตุธาตุ 6.0D (Air Crit +50%) แปรผันตามธาตุนำ (CD 1-1.25 วิ) | สูง ≥ 3 บล็อก -> มหาอุกกาบาตธรณี").withStyle(ChatFormatting.GOLD));
        textConsumer.accept(Component.literal("• คลิกขวา + เงยหน้าขึ้นฟ้า (กลางอากาศ): Riptide Air Dash + Sonic Boom 6.5D (Air Crit +50%)").withStyle(ChatFormatting.AQUA));
        textConsumer.accept(Component.literal("• คลิกขวา + มองตรง/ก้มหน้า (สูง < 3 บล็อก): จตุธาตุระเบิด 8 ทิศ 10-15D + เขี้ยว + Knockback").withStyle(ChatFormatting.YELLOW));
        textConsumer.accept(Component.literal("• คลิกขวา + มองตรง/ก้มหน้า (สูง >= 3 บล็อก): มหาอุกกาบาตธรณี ค้อน AOE (12-40D) + เพลิงรอบจุดตก + ท่าเสริมตามธาตุนำ (ครบ 3 ครั้งสายฟ้า!)").withStyle(ChatFormatting.RED));
        textConsumer.accept(Component.literal("• คลิกขวาค้าง (3.5 วิ): ม่านมหาภูต 3 มิติ ปัดกระสุน + ปล่อยมือระเบิดสวนกลับ 6-12D (+2.5D/ลูก, โหมดน้ำได้ Absorption II)").withStyle(ChatFormatting.AQUA));
        textConsumer.accept(Component.literal("• ย่อ + ก้มหน้า (>= 45°) + คลิกขวา: ธาราพิสุทธิ์ ล้างดีบัฟ + ฮีล 3 หัวใจ + ผลักรอบตัว 6 บล็อก").withStyle(ChatFormatting.GREEN));
        textConsumer.accept(Component.literal("• ย่อ + คลิกขวาปล่อยไว: ปะทุเผาผลาญจตุธาตุรอบตัว 9 บล็อก + ปักหมุดวาร์ปจตุธาตุ (หน่วง 6 วิ, CD แยก 3 วิหลังวาร์ป)").withStyle(ChatFormatting.GOLD));
        textConsumer.accept(Component.literal("• ย่อ + คลิกขวาค้าง (3 วิ): [ULTIMATE] มหาภูตพิโรธ พายุ 4 ธาตุ + อุกกาบาต + เวฟเขี้ยว 3 วง + สายฟ้า & Sonic Boom 14D").withStyle(ChatFormatting.LIGHT_PURPLE, ChatFormatting.BOLD));
    }

    // ==========================================
    // UI: ระบบหลอดชาร์จไล่สี 4 ธาตุ
    // ==========================================
    @Override
    public boolean isBarVisible(ItemStack stack) {
        return getLiveChargeRatio(stack) >= 0 || super.isBarVisible(stack);
    }

    @Override
    public int getBarWidth(ItemStack stack) {
        float ratio = getLiveChargeRatio(stack);
        if (ratio >= 0) {
            return Math.round(13.0F * ratio);
        }
        return super.getBarWidth(stack);
    }

    @Override
    public int getBarColor(ItemStack stack) {
        float ratio = getLiveChargeRatio(stack);
        if (ratio >= 0) {
            return LIVE_CHARGE_BAR_COLOR.getOrDefault(getChargeKey(stack), COLOR_FIRE);
        }
        return super.getBarColor(stack);
    }

    private static int getChargeKey(ItemStack stack) {
        return System.identityHashCode(stack);
    }

    private static void setLiveCharge(ItemStack stack, float ratio, int color) {
        int key = getChargeKey(stack);
        LIVE_CHARGE_BAR_RATIO.put(key, (int) (Math.clamp(ratio, 0.0F, 1.0F) * 100));
        LIVE_CHARGE_BAR_COLOR.put(key, color);
    }

    private static void clearLiveCharge(ItemStack stack) {
        int key = getChargeKey(stack);
        LIVE_CHARGE_BAR_RATIO.remove(key);
        LIVE_CHARGE_BAR_COLOR.remove(key);
    }

    private static float getLiveChargeRatio(ItemStack stack) {
        int val = LIVE_CHARGE_BAR_RATIO.getOrDefault(getChargeKey(stack), -1);
        return val < 0 ? -1.0F : val / 100.0F;
    }

    private static int lerpColor(int fromColor, int toColor, float t) {
        t = Math.clamp(t, 0.0F, 1.0F);
        int fromR = (fromColor >> 16) & 0xFF;
        int fromG = (fromColor >> 8) & 0xFF;
        int fromB = fromColor & 0xFF;

        int toR = (toColor >> 16) & 0xFF;
        int toG = (toColor >> 8) & 0xFF;
        int toB = toColor & 0xFF;

        int outR = Math.round(fromR + (toR - fromR) * t);
        int outG = Math.round(fromG + (toG - fromG) * t);
        int outB = Math.round(fromB + (toB - fromB) * t);

        return (outR << 16) | (outG << 8) | outB;
    }

    // ==========================================
    // On-Hit: วงล้อคอมโบ 5 ฮิต 4 ธาตุ -> ปะทุมหาภูต AOE!
    // ==========================================
    @Override
    public void postHurtEnemy(ItemStack stack, LivingEntity target, LivingEntity attacker) {
        if (attacker instanceof Player player && attacker.level() instanceof ServerLevel serverLevel) {
            if (!ElementalFormManager.isTransformedAs(player, ElementalForm.MAHABHUTA)) {
                super.postHurtEnemy(stack, target, attacker);
                return;
            }
            tryFireSlashWave(serverLevel, player);
            int hit = HIT_COMBO_COUNT.getOrDefault(player.getUUID(), 0) + 1;
            double x = target.getX();
            double y = target.getY() + target.getBbHeight() * 0.55;
            double z = target.getZ();

            switch (hit) {
                case 1 -> {
                    target.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 60, 0));
                    BlockParticleOption moss = new BlockParticleOption(ParticleTypes.BLOCK, Blocks.MOSS_BLOCK.defaultBlockState());
                    serverLevel.sendParticles(moss, x, y, z, 18, 0.35, 0.4, 0.35, 0.1);
                    serverLevel.sendParticles(ParticleTypes.ASH, x, y, z, 12, 0.35, 0.35, 0.35, 0.04);
                    serverLevel.playSound(null, x, y, z, SoundEvents.CREAKING_ATTACK, SoundSource.PLAYERS, 0.7f, 1.15f);
                    HIT_COMBO_COUNT.put(player.getUUID(), 1);
                }
                case 2 -> {
                    if (target.getTicksFrozen() >= 100) {
                        triggerFrostShatter(serverLevel, player, target);
                    } else {
                        target.setTicksFrozen(Math.max(target.getTicksFrozen(), 180));
                        serverLevel.sendParticles(ParticleTypes.SNOWFLAKE, x, y, z, 22, 0.4, 0.45, 0.4, 0.08);
                        serverLevel.sendParticles(ParticleTypes.SPLASH, x, y, z, 16, 0.35, 0.35, 0.35, 0.08);
                        serverLevel.sendParticles(ParticleTypes.GLOW, x, y, z, 8, 0.3, 0.35, 0.3, 0.04);
                        serverLevel.playSound(null, x, y, z, SoundEvents.PLAYER_HURT_FREEZE, SoundSource.PLAYERS, 0.8f, 1.2f);
                    }
                    HIT_COMBO_COUNT.put(player.getUUID(), 2);
                }
                case 3 -> {
                    target.addEffect(new MobEffectInstance(MobEffects.LEVITATION, 12, 0));
                    serverLevel.sendParticles(ParticleTypes.GUST, x, target.getY() + 0.3, z, 3, 0.25, 0.2, 0.25, 0.03);
                    serverLevel.sendParticles(ParticleTypes.CLOUD, x, target.getY() + 0.3, z, 14, 0.35, 0.25, 0.35, 0.06);
                    serverLevel.playSound(null, x, y, z, SoundEvents.BREEZE_WIND_CHARGE_BURST.value(), SoundSource.PLAYERS, 0.85f, 1.35f);
                    HIT_COMBO_COUNT.put(player.getUUID(), 3);
                }
                case 4 -> {
                    markSolarBurn(serverLevel, target, 3.5f);
                    serverLevel.sendParticles(ParticleTypes.FLAME, x, y, z, 22, 0.35, 0.4, 0.35, 0.09);
                    serverLevel.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, x, y, z, 10, 0.3, 0.35, 0.3, 0.06);
                    serverLevel.sendParticles(ParticleTypes.LAVA, x, y, z, 6, 0.3, 0.3, 0.3, 0.05);
                    serverLevel.playSound(null, x, y, z, SoundEvents.FIRECHARGE_USE, SoundSource.PLAYERS, 0.85f, 1.25f);
                    HIT_COMBO_COUNT.put(player.getUUID(), 4);
                }
                default -> {
                    HIT_COMBO_COUNT.put(player.getUUID(), 0);
                    target.hurtServer(serverLevel, serverLevel.damageSources().explosion(player, player), 7.5f);
                    markSolarBurn(serverLevel, target, 4.0f);
                    target.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 60, 1));
                    target.addEffect(new MobEffectInstance(MobEffects.GLOWING, 80, 0));

                    // แรงระเบิดมหาภูตกระจายรอบเป้า 3.0 บล็อก (4.5D)
                    AABB splashBox = target.getBoundingBox().inflate(3.0);
                    for (LivingEntity other : serverLevel.getEntitiesOfClass(LivingEntity.class, splashBox,
                        e -> e != player && e != target && e.isAlive() && !e.isSpectator() && e.distanceTo(target) <= 3.0)) {
                        other.hurtServer(serverLevel, serverLevel.damageSources().explosion(player, player), 4.5f);
                        markSolarBurn(serverLevel, other, 3.0f);
                        other.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 40, 0));
                    }

                    serverLevel.sendParticles(ParticleTypes.EXPLOSION, x, y, z, 3, 0.35, 0.35, 0.35, 0.0);
                    serverLevel.sendParticles(ParticleTypes.SONIC_BOOM, x, y, z, 1, 0.0, 0.0, 0.0, 0.0);
                    serverLevel.sendParticles(ParticleTypes.TOTEM_OF_UNDYING, x, y, z, 35, 0.7, 0.7, 0.7, 0.3);
                    serverLevel.sendParticles(ParticleTypes.FLAME, x, y, z, 24, 0.5, 0.5, 0.5, 0.14);
                    serverLevel.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, x, y, z, 18, 0.5, 0.5, 0.5, 0.12);
                    serverLevel.sendParticles(ParticleTypes.SNOWFLAKE, x, y, z, 18, 0.5, 0.5, 0.5, 0.1);
                    serverLevel.sendParticles(ParticleTypes.END_ROD, x, y, z, 12, 0.4, 0.4, 0.4, 0.14);
                    serverLevel.playSound(null, x, y, z, SoundEvents.MACE_SMASH_GROUND_HEAVY, SoundSource.PLAYERS, 1.2f, 1.05f);
                    serverLevel.playSound(null, x, y, z, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS, 1.0f, 1.2f);
                }
            }
        }
        super.postHurtEnemy(stack, target, attacker);
    }

    // ==========================================
    // แอนิเมชันและ Passive ระดับมหาภูต
    // ==========================================
    @Override
    public ItemUseAnimation getUseAnimation(ItemStack stack) {
        return ItemUseAnimation.BLOCK;
    }

    @Override
    public int getUseDuration(ItemStack stack, LivingEntity entity) {
        return 72000;
    }

    @Override
    public void inventoryTick(ItemStack stack, ServerLevel level, Entity entity, EquipmentSlot slot) {
        super.inventoryTick(stack, level, entity, slot);

        if (!(entity instanceof Player player)) {
            return;
        }

        if (!player.isUsingItem() || player.getUseItem() != stack) {
            clearLiveCharge(stack);
            if (!player.isUsingItem()) {
                clearChargeResistance(player);
            }
        }

        if (!ElementalFormManager.isTransformedAs(player, ElementalForm.MAHABHUTA)) {
            WAS_SWINGING.remove(player.getUUID());
            return;
        }

        if (player.isOnFire()) {
            player.clearFire();
        }
        if (!player.onGround()) {
            player.resetFallDistance();
        }

        boolean isHolding = slot == EquipmentSlot.MAINHAND || slot == EquipmentSlot.OFFHAND;

        // ตรวจจับการฟาดคลิกซ้ายกลางอากาศ (ปล่อยคลื่นดาบแนวตัดได้แม้ไม่ได้ฟันโดนตัวระยะประชิด)
        if (slot == EquipmentSlot.MAINHAND) {
            boolean swingingNow = player.isSwinging();
            boolean wasSwinging = Boolean.TRUE.equals(WAS_SWINGING.put(player.getUUID(), swingingNow));
            if (swingingNow && !wasSwinging && !player.isUsingItem() && !player.isSpectator()) {
                tryFireSlashWave(level, player);
            }
        }

        CataclysmDropState drop = ACTIVE_CATACLYSM_DROPS.get(player.getUUID());
        if (drop != null) {
            player.resetFallDistance();
            double diveSpin = level.getGameTime() * 0.75;
            BlockParticleOption moss = new BlockParticleOption(ParticleTypes.BLOCK, Blocks.MOSS_BLOCK.defaultBlockState());
            for (int k = 0; k < 2; k++) {
                double a = diveSpin + k * Math.PI;
                double rx = player.getX() + Math.cos(a) * 0.95;
                double rz = player.getZ() + Math.sin(a) * 0.95;
                level.sendParticles(ParticleTypes.FLAME, rx, player.getY() + 0.85, rz, 5, 0.16, 0.2, 0.16, 0.05);
                level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, rx, player.getY() + 0.9, rz, 3, 0.14, 0.16, 0.14, 0.04);
                level.sendParticles(ParticleTypes.END_ROD, rx, player.getY() + 1.0, rz, 1, 0.05, 0.05, 0.05, 0.02);
            }
            level.sendParticles(ParticleTypes.GUST, player.getX(), player.getY() + 0.8, player.getZ(), 2, 0.3, 0.3, 0.3, 0.04);
            level.sendParticles(moss, player.getX(), player.getY() + 0.6, player.getZ(), 6, 0.35, 0.35, 0.35, 0.06);

            if (player.onGround() || player.isInWater() || level.getGameTime() >= drop.expireTick()) {
                ACTIVE_CATACLYSM_DROPS.remove(player.getUUID());
                if (player.isAutoSpinAttack()) {
                    player.startAutoSpinAttack(1, 0.0f, ItemStack.EMPTY);
                }
                if (player.onGround() || player.isInWater()) {
                    triggerCataclysmDropImpact(level, player, drop.startY(), drop.resonance());
                }
            }
        } else if (isHolding && player.isAutoSpinAttack()) {
            level.sendParticles(ParticleTypes.GUST, player.getX(), player.getY() + 1.0, player.getZ(), 2, 0.3, 0.3, 0.3, 0.05);
            level.sendParticles(ParticleTypes.END_ROD, player.getX(), player.getY() + 1.0, player.getZ(), 2, 0.25, 0.25, 0.25, 0.04);
        }

        if (player.onGround() && !player.isShiftKeyDown()) {
            if (!player.isInWater()) {
                applyFrostWalker(level, player);
            }
            if (!player.isInLava()) {
                applyLavaWalker(level, player);
            }
        }

        if (player.isInLava()) {
            if (player.isSprinting()) {
                Vec3 look = player.getLookAngle().normalize();
                player.setDeltaMovement(look.scale(0.6));
                player.syncVelocity = true;
            } else if (!player.isShiftKeyDown()) {
                Vec3 vel = player.getDeltaMovement();
                if (vel.y < -0.02) {
                    player.setDeltaMovement(vel.x, 0.02, vel.z);
                    player.syncVelocity = true;
                }
            }
        }

        // ออร่ารอบเท้าเปลี่ยนสีตามโหมดพ้องธาตุปัจจุบัน (อัปเดตทุก 4 ticks)
        if (isHolding && !player.hasEffect(MobEffects.INVISIBILITY) && level.getGameTime() % 4 == 0) {
            ElementResonance res = getActiveResonance(level, player);
            double angle = (level.getGameTime() * 0.28) % (Math.PI * 2.0);
            double ox = Math.cos(angle) * 0.9;
            double oz = Math.sin(angle) * 0.9;
            switch (res) {
                case TIDAL -> {
                    level.sendParticles(ParticleTypes.SPLASH, player.getX() + ox, player.getY() + 0.25, player.getZ() + oz, 3, 0.06, 0.06, 0.06, 0.02);
                    level.sendParticles(ParticleTypes.GLOW, player.getX() - ox, player.getY() + 0.28, player.getZ() - oz, 2, 0.05, 0.05, 0.05, 0.01);
                }
                case GALE -> {
                    level.sendParticles(ParticleTypes.CLOUD, player.getX() + ox, player.getY() + 0.25, player.getZ() + oz, 2, 0.06, 0.06, 0.06, 0.02);
                    level.sendParticles(ParticleTypes.END_ROD, player.getX() - ox, player.getY() + 0.3, player.getZ() - oz, 1, 0.05, 0.05, 0.05, 0.01);
                }
                case TERRA -> {
                    BlockParticleOption moss = new BlockParticleOption(ParticleTypes.BLOCK, Blocks.MOSS_BLOCK.defaultBlockState());
                    level.sendParticles(moss, player.getX() + ox, player.getY() + 0.25, player.getZ() + oz, 3, 0.06, 0.06, 0.06, 0.02);
                    level.sendParticles(ParticleTypes.TOTEM_OF_UNDYING, player.getX() - ox, player.getY() + 0.28, player.getZ() - oz, 1, 0.05, 0.05, 0.05, 0.02);
                }
                case SOLAR -> {
                    level.sendParticles(ParticleTypes.SMALL_FLAME, player.getX() + ox, player.getY() + 0.26, player.getZ() + oz, 2, 0.05, 0.05, 0.05, 0.01);
                    level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, player.getX() - ox, player.getY() + 0.26, player.getZ() - oz, 2, 0.05, 0.05, 0.05, 0.01);
                }
                case EQUILIBRIUM -> {
                    level.sendParticles(ParticleTypes.SMALL_FLAME, player.getX() + ox, player.getY() + 0.25, player.getZ() + oz, 1, 0.05, 0.05, 0.05, 0.01);
                    level.sendParticles(ParticleTypes.GLOW, player.getX() - ox, player.getY() + 0.25, player.getZ() - oz, 1, 0.05, 0.05, 0.05, 0.01);
                    if (level.getGameTime() % 8 == 0) {
                        level.sendParticles(ParticleTypes.TOTEM_OF_UNDYING, player.getX() + oz, player.getY() + 0.3, player.getZ() - ox, 1, 0.05, 0.05, 0.05, 0.01);
                    }
                }
            }
        }

        if (level.getGameTime() % 5 != 0) {
            return;
        }

        if (isHolding) {
            List<Holder<MobEffect>> harmfulEffects = new ArrayList<>();
            for (MobEffectInstance inst : player.getActiveEffects()) {
                if (inst.getEffect().value().getCategory() == MobEffectCategory.HARMFUL) {
                    harmfulEffects.add(inst.getEffect());
                }
            }
            for (Holder<MobEffect> debuff : harmfulEffects) {
                player.removeEffect(debuff);
            }
        }

        MobEffectInstance regen = player.getEffect(MobEffects.REGENERATION);
        if (regen == null || regen.getDuration() < 55) {
            player.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 100, 1, true, false, true));
        }
        player.addEffect(new MobEffectInstance(MobEffects.SPEED, 60, 1, true, false, true));
        player.addEffect(new MobEffectInstance(MobEffects.STRENGTH, 60, 1, true, false, true));
        player.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, 60, 1, true, false, true));
        player.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE, 60, 0, true, false, true));
        player.addEffect(new MobEffectInstance(MobEffects.WATER_BREATHING, 60, 0, true, false, true));
        if (player.isInWater() || player.isInWaterOrRain()) {
            player.addEffect(new MobEffectInstance(MobEffects.DOLPHINS_GRACE, 60, 1, true, false, true));
        }
    }

    private void applyFrostWalker(ServerLevel level, Player player) {
        BlockPos center = player.blockPosition();
        int radius = 3;
        BlockPos.MutableBlockPos mutable = new BlockPos.MutableBlockPos();

        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                if (dx * dx + dz * dz > radius * radius) {
                    continue;
                }
                mutable.set(center.getX() + dx, center.getY() - 1, center.getZ() + dz);
                BlockState state = level.getBlockState(mutable);
                if (state.is(Blocks.WATER) && state.getFluidState().isSource()
                    && level.getBlockState(mutable.above()).isAir()) {
                    BlockPos freezePos = mutable.immutable();
                    level.setBlockAndUpdate(freezePos, Blocks.FROSTED_ICE.defaultBlockState());
                    level.scheduleTick(freezePos, Blocks.FROSTED_ICE, Mth.nextInt(level.getRandom(), 60, 120));
                }
            }
        }
    }

    private void applyLavaWalker(ServerLevel level, Player player) {
        BlockPos center = player.blockPosition();
        int radius = 3;
        long revertTick = (long) level.getServer().getTickCount() + 60;
        BlockPos.MutableBlockPos mutable = new BlockPos.MutableBlockPos();

        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                if (dx * dx + dz * dz > radius * radius) {
                    continue;
                }
                mutable.set(center.getX() + dx, center.getY() - 1, center.getZ() + dz);
                BlockState state = level.getBlockState(mutable);
                if (state.is(Blocks.LAVA) && state.getFluidState().isSource()
                    && level.getBlockState(mutable.above()).isAir()) {
                    BlockPos solidPos = mutable.immutable();
                    level.setBlockAndUpdate(solidPos, Blocks.MAGMA_BLOCK.defaultBlockState());
                    TEMP_MAGMA_BLOCKS.put(new LavaBlockKey(level.dimension(), solidPos), revertTick);
                }
            }
        }
    }

    // ==========================================
    // เริ่มกดใช้ & ระหว่างกดค้าง
    // ==========================================
    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        if (!ElementalFormManager.isTransformedAs(player, ElementalForm.MAHABHUTA)) {
            return InteractionResult.PASS;
        }
        ItemStack stack = player.getItemInHand(hand);

        // ย่อ + ก้มหน้า (>= 45°) + คลิกขวา -> ธาราพิสุทธิ์
        if (player.isShiftKeyDown() && player.getXRot() >= 45.0F) {
            if (level instanceof ServerLevel serverLevel) {
                castNirvanaCleanse(serverLevel, player, stack);
            }
            return InteractionResult.SUCCESS;
        }

        Map<UUID, Long> lockMap = level.isClientSide() ? HOLD_LOCK_CLIENT : HOLD_LOCK_SERVER;
        long now = level.getGameTime();
        Long lastTick = lockMap.get(player.getUUID());
        if (lastTick != null && now - lastTick <= 7) {
            lockMap.put(player.getUUID(), now);
            return InteractionResult.PASS;
        }

        // สกิลพุ่งทะลวงจตุธาตุ / มหาอุกกาบาตธรณี: วิ่ง (sprinting) + คลิกขวา + ไม่กดย่อ + ไม่ก้มหน้าลงพื้น (< 35°)
        // สูง < 3 บล็อก -> พุ่งทะลวงจตุธาตุ (Primal Dash แปรผันตามธาตุนำ)
        // สูง >= 3 บล็อก -> เงยหน้าขึ้นฟ้า (<= -20°): Air Dash / มองตรง: มหาอุกกาบาตธรณี (Cataclysm Drop)
        if (player.isSprinting() && !player.isShiftKeyDown() && !(player.getXRot() >= 35.0F)) {
            double height = getHeightAboveGround(level, player);
            if (level instanceof ServerLevel serverLevel) {
                ElementResonance resonance = getActiveResonance(serverLevel, player);
                if (height >= 3.0) {
                    if (player.getXRot() <= -20.0F) {
                        castAirDash(serverLevel, player, stack);
                    } else {
                        startCataclysmDrop(serverLevel, player, stack, resonance);
                    }
                } else {
                    castPrimalDash(serverLevel, player, stack, resonance);
                }
            }
            lockMap.put(player.getUUID(), now);
            return InteractionResult.SUCCESS;
        }

        if (!level.isClientSide()) {
            AEGIS_DEFLECT_COUNT.put(player.getUUID(), 0);
        }

        player.startUsingItem(hand);
        return InteractionResult.CONSUME;
    }

    @Override
    public void onUseTick(Level level, LivingEntity entity, ItemStack stack, int remainingUseDuration) {
        if (!(entity instanceof Player player)) {
            return;
        }
        if (!ElementalFormManager.isTransformedAs(player, ElementalForm.MAHABHUTA)) {
            clearLiveCharge(stack);
            return;
        }

        int usedTicks = getUseDuration(stack, entity) - remainingUseDuration;
        Map<UUID, Long> lockMap = level.isClientSide() ? HOLD_LOCK_CLIENT : HOLD_LOCK_SERVER;

        // ระหว่างกำลังกดใช้/ชาร์จไอเทม -> ได้รับ Resistance IV (amplifier 3)
        if (!level.isClientSide()) {
            player.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, 12, 3, true, false, true));
        }
        if (level instanceof ServerLevel chantSl && usedTicks >= 4 && usedTicks % 2 == 0) {
            ElementalVfx.playChantCircle(chantSl, player, ElementalVfx.Theme.MAHABHUTA, usedTicks);
        }

        if (player.isShiftKeyDown()) {
            // ==================== สกิล 6 [ULTIMATE]: ย่อ + ค้าง 3 วิ (60 ticks) -> มหาภูตพิโรธ ====================
            int maxCharge = 60;
            if (usedTicks >= 5 && usedTicks < maxCharge) {
                float ratio = usedTicks / (float) maxCharge;
                int barColor;
                if (ratio < 0.33f) {
                    barColor = lerpColor(COLOR_EARTH, COLOR_WATER, ratio / 0.33f);
                } else if (ratio < 0.66f) {
                    barColor = lerpColor(COLOR_WATER, COLOR_WIND, (ratio - 0.33f) / 0.33f);
                } else {
                    barColor = lerpColor(COLOR_WIND, COLOR_FIRE, (ratio - 0.66f) / 0.34f);
                }
                setLiveCharge(stack, ratio, barColor);
            }

            if (level instanceof ServerLevel serverLevel && usedTicks >= 6 && usedTicks < maxCharge && usedTicks % 4 == 0) {
                float ratio = usedTicks / (float) maxCharge;
                double spin = usedTicks * 0.48;
                double r = 1.4 + ratio * 1.1;
                for (int i = 0; i < 4; i++) {
                    double a = spin + (Math.PI * 0.5 * i);
                    double px = player.getX() + Math.cos(a) * r;
                    double py = player.getY() + 0.5 + ratio * 1.2;
                    double pz = player.getZ() + Math.sin(a) * r;
                    if (i == 0) serverLevel.sendParticles(ParticleTypes.FLAME, px, py, pz, 3, 0.1, 0.15, 0.1, 0.03);
                    else if (i == 1) serverLevel.sendParticles(ParticleTypes.SPLASH, px, py, pz, 3, 0.1, 0.15, 0.1, 0.04);
                    else if (i == 2) serverLevel.sendParticles(ParticleTypes.CLOUD, px, py, pz, 2, 0.1, 0.15, 0.1, 0.02);
                    else serverLevel.sendParticles(ParticleTypes.TOTEM_OF_UNDYING, px, py, pz, 2, 0.1, 0.15, 0.1, 0.05);
                }
                if (ratio >= 0.7f) {
                    serverLevel.sendParticles(ParticleTypes.END_ROD, player.getX(), player.getY() + 1.3, player.getZ(), 4, 0.6, 0.5, 0.6, 0.06);
                }
                if (usedTicks % 16 == 0) {
                    serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
                        SoundEvents.WARDEN_HEARTBEAT, SoundSource.PLAYERS, 0.95f, 0.8f + ratio * 0.5f);
                }
            }

            if (usedTicks >= maxCharge) {
                if (level instanceof ServerLevel serverLevel) {
                    clearChargeResistance(player);
                    castMahabhutaJudgment(serverLevel, player, stack);
                }
                clearLiveCharge(stack);
                lockMap.put(player.getUUID(), level.getGameTime());
                player.stopUsingItem();
            }
        } else {
            // ==================== สกิล 3: คลิกขวาค้าง (3.5 วิ / 78 ticks) -> ม่านมหาภูต 3 มิติ + ระเบิดสวนกลับ ====================
            int maxAegisTicks = 78;
            if (usedTicks >= 8 && usedTicks < maxAegisTicks) {
                float remainRatio = 1.0F - ((usedTicks - 8.0F) / (maxAegisTicks - 8.0F));
                setLiveCharge(stack, remainRatio, lerpColor(COLOR_AEGIS_LOW, COLOR_AEGIS_FULL, remainRatio));

                if (!player.onGround()) {
                    player.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING, 20, 0, true, false, true));
                    player.resetFallDistance();
                }

                if (level instanceof ServerLevel serverLevel) {
                    runPrimalAegis(serverLevel, player, usedTicks, getActiveResonance(serverLevel, player));
                }
            }

            if (usedTicks >= maxAegisTicks) {
                if (level instanceof ServerLevel serverLevel) {
                    clearChargeResistance(player);
                    triggerPrimalAegisBurst(serverLevel, player, usedTicks, getActiveResonance(serverLevel, player));
                    player.getCooldowns().addCooldown(stack, 30);
                }
                clearLiveCharge(stack);
                lockMap.put(player.getUUID(), level.getGameTime());
                player.stopUsingItem();
            }
        }
    }

    @Override
    public boolean releaseUsing(ItemStack stack, Level level, LivingEntity entity, int timeLeft) {
        clearLiveCharge(stack);

        if (!(entity instanceof Player player) || !(level instanceof ServerLevel serverLevel)) {
            return false;
        }

        clearChargeResistance(player);

        if (!ElementalFormManager.isTransformedAs(player, ElementalForm.MAHABHUTA)) {
            AEGIS_DEFLECT_COUNT.remove(player.getUUID());
            return false;
        }

        int usedTicks = getUseDuration(stack, entity) - timeLeft;
        ElementResonance resonance = getActiveResonance(serverLevel, player);

        if (player.isShiftKeyDown()) {
            AEGIS_DEFLECT_COUNT.remove(player.getUUID());
            if (usedTicks < 8) {
                // ย่อ + คลิกขวาปล่อยไว: เผาผลาญปะทุจตุธาตุรอบตัว + วาร์ปพสุธาตามจุดที่เล็ง (ไม่เกิน 7 บล็อก)
                return castResonanceDetonate(serverLevel, player, stack, resonance);
            }
        } else {
            if (usedTicks < 8) {
                AEGIS_DEFLECT_COUNT.remove(player.getUUID());
                if (!player.onGround()) {
                    if (player.isSprinting() && player.getXRot() <= -20.0F) {
                        return castAirDash(serverLevel, player, stack);
                    }
                    double heightAboveGround = getHeightAboveGround(serverLevel, player);
                    if (heightAboveGround >= 3.0) {
                        return startCataclysmDrop(serverLevel, player, stack, resonance);
                    } else {
                        return castLowAirElementalNova(serverLevel, player, stack, heightAboveGround);
                    }
                }

                Vec3 eyePos = player.getEyePosition();
                Vec3 lookVec = player.getLookAngle().normalize();
                BlockHitResult blockHit = serverLevel.clip(new ClipContext(
                    eyePos, eyePos.add(lookVec.scale(4.5)),
                    ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player
                ));

                if (player.getXRot() >= 35.0F && blockHit.getType() == HitResult.Type.BLOCK) {
                    castPrimalLaunch(serverLevel, player, stack, blockHit.getLocation(), lookVec, resonance);
                } else {
                    castElementalBarrage(serverLevel, player, stack, lookVec, resonance);
                }
                return true;
            } else {
                triggerPrimalAegisBurst(serverLevel, player, usedTicks, resonance);
                player.getCooldowns().addCooldown(stack, 30);
                return true;
            }
        }

        return false;
    }

    // ==================== สกิลใหม่: พุ่งทะลวงจตุธาตุ (Primal Dash — วิ่ง + คลิกขวา ไม่ย่อ ไม่ก้มพื้น สูง < 3 บล็อก) ====================
    // รวมความคล่องตัวจาก Wind Dash + พลังทะลวงจาก Flame Dash + Riptide Dash + Shatter Mark แปรผันตามธาตุนำ!
    private boolean castPrimalDash(ServerLevel serverLevel, Player player, ItemStack stack, ElementResonance resonance) {
        SkillAnimManager.play(player, SkillAnim.DASH_THRUST);
        ElementalVfx.playDashAfterimage(serverLevel, player, ElementalVfx.Theme.MAHABHUTA);
        Vec3 look = player.getLookAngle();
        Vec3 horizLook = new Vec3(look.x, 0.0, look.z);
        horizLook = horizLook.lengthSqr() > 1.0E-4 ? horizLook.normalize() : new Vec3(0, 0, 1);

        Vec3 startPos = player.position().add(0.0, 0.9, 0.0);
        Vec3 rightVec = new Vec3(-horizLook.z, 0.0, horizLook.x);
        Set<LivingEntity> hitTargets = new HashSet<>();
        float baseDamage = 6.0f;
        double dashLength = resonance == ElementResonance.GALE ? 7.0 : 6.5;
        BlockParticleOption moss = new BlockParticleOption(ParticleTypes.BLOCK, Blocks.MOSS_BLOCK.defaultBlockState());
        long nowTick = serverLevel.getServer().getTickCount();

        for (double d = 0.5; d <= dashLength; d += 0.5) {
            Vec3 pt = startPos.add(horizLook.scale(d));
            double wing = Math.sin(d * 1.5) * 0.7;
            Vec3 p1 = pt.add(rightVec.scale(wing));
            Vec3 p2 = pt.subtract(rightVec.scale(wing));

            // พาร์ติเคิลแปรผันตามธาตุนำ
            switch (resonance) {
                case SOLAR -> {
                    serverLevel.sendParticles(ParticleTypes.FLAME, p1.x, p1.y, p1.z, 5, 0.16, 0.2, 0.16, 0.06);
                    serverLevel.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, p2.x, p2.y, p2.z, 3, 0.14, 0.18, 0.14, 0.05);
                    serverLevel.sendParticles(ParticleTypes.LAVA, pt.x, pt.y - 0.3, pt.z, 2, 0.15, 0.15, 0.15, 0.04);
                    BlockPos groundFire = BlockPos.containing(pt.x, player.getY(), pt.z);
                    if (serverLevel.getBlockState(groundFire).isAir()
                        && !serverLevel.getBlockState(groundFire.below()).getCollisionShape(serverLevel, groundFire.below()).isEmpty()) {
                        serverLevel.setBlockAndUpdate(groundFire, Blocks.FIRE.defaultBlockState());
                    }
                }
                case GALE -> {
                    serverLevel.sendParticles(ParticleTypes.CLOUD, p1.x, p1.y, p1.z, 3, 0.14, 0.16, 0.14, 0.05);
                    serverLevel.sendParticles(ParticleTypes.GUST, p2.x, p2.y, p2.z, 1, 0.12, 0.14, 0.12, 0.03);
                    if (d % 1.5 < 0.5) {
                        serverLevel.sendParticles(ParticleTypes.SWEEP_ATTACK, pt.x, pt.y + 0.1, pt.z, 1, 0.15, 0.15, 0.15, 0.0);
                    }
                }
                case TIDAL -> {
                    serverLevel.sendParticles(ParticleTypes.BUBBLE_POP, p1.x, p1.y, p1.z, 4, 0.14, 0.16, 0.14, 0.05);
                    serverLevel.sendParticles(ParticleTypes.SPLASH, p2.x, p2.y, p2.z, 5, 0.15, 0.18, 0.15, 0.08);
                    serverLevel.sendParticles(ParticleTypes.GLOW, pt.x, pt.y + 0.1, pt.z, 2, 0.1, 0.1, 0.1, 0.03);
                }
                case TERRA -> {
                    serverLevel.sendParticles(moss, p1.x, p1.y - 0.2, p1.z, 5, 0.16, 0.18, 0.16, 0.06);
                    serverLevel.sendParticles(ParticleTypes.WHITE_ASH, p2.x, p2.y, p2.z, 4, 0.16, 0.18, 0.16, 0.04);
                    serverLevel.sendParticles(ParticleTypes.TOTEM_OF_UNDYING, pt.x, pt.y, pt.z, 1, 0.1, 0.1, 0.1, 0.04);
                    if (d == 2.0 || d == 4.0 || d == 6.0) {
                        double fy = findGroundY(serverLevel, pt.x, player.getY(), pt.z);
                        serverLevel.addFreshEntity(new EvokerFangs(serverLevel, pt.x, fy, pt.z, (float) Math.atan2(horizLook.z, horizLook.x), 2, player));
                        PENDING_FANG_DUST.add(new PendingFangDust(serverLevel.dimension(), pt.x, fy, pt.z, nowTick + 2));
                    }
                }
                case EQUILIBRIUM -> {
                    serverLevel.sendParticles(ParticleTypes.FLAME, p1.x, p1.y, p1.z, 3, 0.14, 0.16, 0.14, 0.05);
                    serverLevel.sendParticles(ParticleTypes.SPLASH, p2.x, p2.y, p2.z, 3, 0.14, 0.16, 0.14, 0.06);
                    serverLevel.sendParticles(ParticleTypes.CLOUD, pt.x, pt.y, pt.z, 2, 0.14, 0.14, 0.14, 0.04);
                    if (d % 1.5 < 0.5) {
                        serverLevel.sendParticles(ParticleTypes.SWEEP_ATTACK, pt.x, pt.y + 0.1, pt.z, 1, 0.12, 0.12, 0.12, 0.0);
                    }
                }
            }
            serverLevel.sendParticles(ParticleTypes.END_ROD, pt.x, pt.y + 0.1, pt.z, 1, 0.08, 0.08, 0.08, 0.02);

            AABB hitBox = new AABB(pt.x - 1.15, pt.y - 1.0, pt.z - 1.15, pt.x + 1.15, pt.y + 1.2, pt.z + 1.15);
            for (LivingEntity target : serverLevel.getEntitiesOfClass(LivingEntity.class, hitBox, e -> e != player && e.isAlive())) {
                if (hitTargets.add(target)) {
                    boolean airCrit = !target.onGround();
                    float finalDamage = airCrit ? baseDamage * 1.5f : baseDamage;
                    if (resonance == ElementResonance.SOLAR && isSolarBurning(serverLevel, target)) {
                        finalDamage += 2.0f;
                    }
                    target.hurtServer(serverLevel, serverLevel.damageSources().explosion(player, player), finalDamage);

                    switch (resonance) {
                        case SOLAR -> markSolarBurn(serverLevel, target, 4.5f);
                        case GALE -> {
                            target.setDeltaMovement(horizLook.x * 0.45, 0.6, horizLook.z * 0.45);
                            target.syncVelocity = true;
                        }
                        case TIDAL -> {
                            if (target.getTicksFrozen() >= 100) {
                                triggerFrostShatter(serverLevel, player, target);
                            } else {
                                target.setTicksFrozen(140);
                                target.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 40, 1));
                            }
                            target.clearFire();
                        }
                        case TERRA -> {
                            target.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 50, 1));
                            triggerShatterMark(serverLevel, player, target);
                        }
                        case EQUILIBRIUM -> {
                            markSolarBurn(serverLevel, target, 3.5f);
                            target.setTicksFrozen(Math.max(target.getTicksFrozen(), 100));
                            target.setDeltaMovement(horizLook.x * 0.35, 0.42, horizLook.z * 0.35);
                            target.syncVelocity = true;
                        }
                    }

                    if (airCrit) {
                        serverLevel.sendParticles(ParticleTypes.CRIT, target.getX(), target.getY() + 1.0, target.getZ(), 18, 0.4, 0.5, 0.4, 0.2);
                        serverLevel.playSound(null, target.getX(), target.getY(), target.getZ(),
                            SoundEvents.MACE_SMASH_AIR, SoundSource.PLAYERS, 1.05f, 1.3f);
                    }
                }
            }
        }

       
        double thrust = resonance == ElementResonance.GALE ? 2.05 : 1.9;
        player.setDeltaMovement(horizLook.x * thrust, 0.32, horizLook.z * thrust);
        player.syncVelocity = true;
        player.resetFallDistance();
        player.addEffect(new MobEffectInstance(MobEffects.SPEED, 50, 1, true, false, true));
        
        if (resonance == ElementResonance.TIDAL) {
            player.startAutoSpinAttack(10, 0.0f, stack);
        }

        serverLevel.sendParticles(ParticleTypes.GUST_EMITTER_SMALL, startPos.x, startPos.y, startPos.z, 2, 0.3, 0.3, 0.3, 0.0);
        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.TRIDENT_RIPTIDE_1.value(), SoundSource.PLAYERS, 1.15f, 1.35f);
        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.BREEZE_WIND_CHARGE_BURST.value(), SoundSource.PLAYERS, 1.2f, 1.3f);
        if (resonance == ElementResonance.SOLAR || resonance == ElementResonance.EQUILIBRIUM) {
            serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.BLAZE_SHOOT, SoundSource.PLAYERS, 1.1f, 1.15f);
        }

        // โหมดวายุ CD 1.0 วิ (20 ticks) / โหมดอื่น CD 1.25 วิ (25 ticks)
        player.getCooldowns().addCooldown(stack, resonance == ElementResonance.GALE ? 20 : 25);
        return true;
    }

    // ==================== สกิล: จตุธาตุระเบิด 8 ทิศ (ก้มหน้ากลางอากาศ สูง < 3 บล็อก — 10-15D) ====================
    private boolean castLowAirElementalNova(ServerLevel serverLevel, Player player, ItemStack stack, double heightAboveGround) {
        SkillAnimManager.play(player, SkillAnim.SLAM_IMPACT);
        ElementalVfx.playSlamMandala(serverLevel, player.position(), ElementalVfx.Theme.MAHABHUTA, 5.5);
        double radius = 7.5;
        float heightRatio = (float) Math.clamp(heightAboveGround / 3.0, 0.0, 1.0);
        float damage = 10.0F + heightRatio * 5.0F; // 10.0 - 15.0D

        player.resetFallDistance();

        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS, 1.3f, 1.05f);
        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.PLAYERS, 1.4f, 1.15f);
        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.BREEZE_WIND_CHARGE_BURST.value(), SoundSource.PLAYERS, 1.3f, 1.0f);
        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.CONDUIT_ATTACK_TARGET, SoundSource.PLAYERS, 1.15f, 1.1f);
        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.CREAKING_ATTACK, SoundSource.PLAYERS, 1.15f, 0.9f);

        BlockParticleOption moss = new BlockParticleOption(ParticleTypes.BLOCK, Blocks.MOSS_BLOCK.defaultBlockState());
        serverLevel.sendParticles(ParticleTypes.EXPLOSION_EMITTER, player.getX(), player.getY() + 0.8, player.getZ(), 1, 0.0, 0.0, 0.0, 0.0);
        serverLevel.sendParticles(ParticleTypes.GUST_EMITTER_LARGE, player.getX(), player.getY() + 0.9, player.getZ(), 1, 0.0, 0.0, 0.0, 0.0);
        serverLevel.sendParticles(ParticleTypes.SONIC_BOOM, player.getX(), player.getY() + 0.9, player.getZ(), 2, 0.5, 0.3, 0.5, 0.0);
        serverLevel.sendParticles(ParticleTypes.TOTEM_OF_UNDYING, player.getX(), player.getY() + 1.0, player.getZ(), 50, 1.6, 0.8, 1.6, 0.38);
        serverLevel.sendParticles(ParticleTypes.NAUTILUS, player.getX(), player.getY() + 1.2, player.getZ(), 32, 1.4, 0.8, 1.4, 0.3);

        int ringPoints = 40;
        for (int i = 0; i < ringPoints; i++) {
            double angle = (2.0 * Math.PI * i) / ringPoints;
            double dirX = Math.cos(angle);
            double dirZ = Math.sin(angle);
            double rx = player.getX() + dirX * radius;
            double rz = player.getZ() + dirZ * radius;
            double midX = player.getX() + dirX * (radius * 0.55);
            double midZ = player.getZ() + dirZ * (radius * 0.55);

            int mod = i % 4;
            if (mod == 0) {
                serverLevel.sendParticles(ParticleTypes.FLAME, rx, player.getY() + 0.5, rz, 5, 0.2, 0.25, 0.2, 0.09);
                serverLevel.sendParticles(ParticleTypes.LAVA, midX, player.getY() + 0.4, midZ, 2, 0.2, 0.2, 0.2, 0.05);
            } else if (mod == 1) {
                serverLevel.sendParticles(ParticleTypes.SPLASH, rx, player.getY() + 0.5, rz, 6, 0.25, 0.25, 0.25, 0.12);
                serverLevel.sendParticles(ParticleTypes.BUBBLE_POP, midX, player.getY() + 0.6, midZ, 3, 0.2, 0.2, 0.2, 0.05);
            } else if (mod == 2) {
                serverLevel.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, rx, player.getY() + 0.6, rz, 4, 0.2, 0.25, 0.2, 0.07);
                serverLevel.sendParticles(ParticleTypes.SNOWFLAKE, midX, player.getY() + 0.6, midZ, 4, 0.2, 0.2, 0.2, 0.06);
            } else {
                serverLevel.sendParticles(moss, rx, player.getY() + 0.4, rz, 7, 0.2, 0.2, 0.2, 0.09);
                serverLevel.sendParticles(ParticleTypes.END_ROD, midX, player.getY() + 0.85, midZ, 2, 0.15, 0.2, 0.15, 0.05);
            }
        }

        long baseTick = serverLevel.getServer().getTickCount();
        double baseAngle = Math.toRadians(player.getYRot() + 90.0);
        for (int dirIdx = 0; dirIdx < 8; dirIdx++) {
            double angle = baseAngle + (2.0 * Math.PI * dirIdx) / 8.0;
            double dx = Math.cos(angle);
            double dz = Math.sin(angle);

            for (double d = 1.5; d <= radius; d += 1.5) {
                double px = player.getX() + dx * d;
                double py = player.getY() + 0.7;
                double pz = player.getZ() + dz * d;
                serverLevel.sendParticles(ParticleTypes.SWEEP_ATTACK, px, py, pz, 1, 0.1, 0.1, 0.1, 0.0);
                serverLevel.sendParticles(ParticleTypes.GUST, px, py, pz, 1, 0.2, 0.15, 0.2, 0.02);
                serverLevel.sendParticles(ParticleTypes.CLOUD, px, py, pz, 2, 0.2, 0.1, 0.2, 0.03);
            }

            for (int step = 1; step <= 2; step++) {
                double dist = step * 2.8;
                double fx = player.getX() + dx * dist;
                double fz = player.getZ() + dz * dist;
                double fy = findGroundY(serverLevel, fx, player.getY(), fz);
                int delay = step * 2;
                serverLevel.addFreshEntity(new EvokerFangs(serverLevel, fx, fy, fz, (float) angle, delay, player));
                PENDING_FANG_DUST.add(new PendingFangDust(serverLevel.dimension(), fx, fy, fz, baseTick + delay));
                serverLevel.sendParticles(moss, fx, fy + 0.35, fz, 5, 0.2, 0.15, 0.2, 0.06);
            }
        }

        AABB area = player.getBoundingBox().inflate(radius);
        List<LivingEntity> targets = serverLevel.getEntitiesOfClass(
            LivingEntity.class, area,
            e -> e != player && e.isAlive() && e.distanceTo(player) <= radius
        );
        for (LivingEntity target : targets) {
            target.hurtServer(serverLevel, serverLevel.damageSources().explosion(player, player), damage);
            markSolarBurn(serverLevel, target, 4.0f);
            target.setTicksFrozen(Math.max(target.getTicksFrozen(), 160));
            target.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 60, 1));
            target.addEffect(new MobEffectInstance(MobEffects.WITHER, 40, 0));
            triggerShatterMark(serverLevel, player, target);

            Vec3 away = target.position().subtract(player.position());
            Vec3 horiz = new Vec3(away.x, 0.0, away.z);
            Vec3 dir = horiz.lengthSqr() > 0.001 ? horiz.normalize() : player.getLookAngle();
            target.setDeltaMovement(dir.x * 1.45, 0.55, dir.z * 1.45);
            target.syncVelocity = true;
        }

        player.getCooldowns().addCooldown(stack, 40);
        return true;
    }

    // ==================== ระเบิดสวนกลับของสกิล 3: ม่านมหาภูต (Counter Burst 6-12D + โบนัสปัดกระสุน สูงสุด 20D) ====================
    private void triggerPrimalAegisBurst(ServerLevel serverLevel, Player player, int usedTicks, ElementResonance resonance) {
        SkillAnimManager.play(player, SkillAnim.CAST_THRUST);
        ElementalVfx.playSlamMandala(serverLevel, player.position(), ElementalVfx.Theme.MAHABHUTA, 4.5);
        float holdRatio = Math.clamp((usedTicks - 8.0F) / 70.0F, 0.0F, 1.0F);
        int deflected = AEGIS_DEFLECT_COUNT.getOrDefault(player.getUUID(), 0);
        AEGIS_DEFLECT_COUNT.remove(player.getUUID());

        float burstDamage = Math.min(6.0F + (holdRatio * 6.0F) + (deflected * 2.5F), 20.0F);
        double radius = 6.2;

        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS, 1.35f, 0.95f);
        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.BREEZE_WIND_CHARGE_BURST.value(), SoundSource.PLAYERS, 1.35f, 0.9f);
        if (deflected > 0 || holdRatio >= 0.65F) {
            serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.MACE_SMASH_AIR, SoundSource.PLAYERS, 1.25f, 1.1f);
            serverLevel.sendParticles(ParticleTypes.EXPLOSION_EMITTER, player.getX(), player.getY() + 1.0, player.getZ(), 2, 0.6, 0.3, 0.6, 0.0);
        }

        serverLevel.sendParticles(ParticleTypes.GUST_EMITTER_LARGE, player.getX(), player.getY() + 1.0, player.getZ(), 1, 0.0, 0.0, 0.0, 0.0);
        serverLevel.sendParticles(ParticleTypes.SONIC_BOOM, player.getX(), player.getY() + 1.0, player.getZ(), 2, 0.6, 0.4, 0.6, 0.0);
        serverLevel.sendParticles(ParticleTypes.TOTEM_OF_UNDYING, player.getX(), player.getY() + 1.0, player.getZ(), 45, 1.6, 0.9, 1.6, 0.4);

        int points = 36;
        for (int i = 0; i < points; i++) {
            double angle = 2.0 * Math.PI * i / points;
            double dx = Math.cos(angle);
            double dz = Math.sin(angle);
            double px = player.getX() + dx * radius;
            double pz = player.getZ() + dz * radius;
            int mod = i % 4;
            if (mod == 0) {
                serverLevel.sendParticles(ParticleTypes.FLAME, px, player.getY() + 0.6, pz, 5, 0.2, 0.25, 0.2, 0.09);
            } else if (mod == 1) {
                serverLevel.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, px, player.getY() + 0.6, pz, 4, 0.2, 0.25, 0.2, 0.08);
            } else if (mod == 2) {
                serverLevel.sendParticles(ParticleTypes.SNOWFLAKE, px, player.getY() + 0.6, pz, 5, 0.2, 0.25, 0.2, 0.07);
            } else {
                serverLevel.sendParticles(ParticleTypes.END_ROD, player.getX() + dx * 1.2, player.getY() + 1.0, player.getZ() + dz * 1.2,
                    0, dx * 0.65, 0.3, dz * 0.65, 1.0);
            }
        }

        AABB area = player.getBoundingBox().inflate(radius);
        List<LivingEntity> targets = serverLevel.getEntitiesOfClass(
            LivingEntity.class, area,
            e -> e != player && e.isAlive() && e.distanceTo(player) <= radius
        );
        for (LivingEntity target : targets) {
            target.hurtServer(serverLevel, serverLevel.damageSources().explosion(player, player), burstDamage);
            markSolarBurn(serverLevel, target, 4.0f);
            if (resonance == ElementResonance.TIDAL && target.getTicksFrozen() >= 100) {
                triggerFrostShatter(serverLevel, player, target);
            } else {
                target.setTicksFrozen(Math.max(target.getTicksFrozen(), 160));
            }
            target.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 40, 1));

            Vec3 away = target.position().subtract(player.position());
            Vec3 horiz = new Vec3(away.x, 0.0, away.z);
            Vec3 dir = horiz.lengthSqr() > 0.001 ? horiz.normalize() : player.getLookAngle();
            target.setDeltaMovement(dir.x * 1.35, 0.5, dir.z * 1.35);
            target.syncVelocity = true;
        }
    }

    // ==================== สกิลกลางอากาศ (เงยหน้าฟ้า): Riptide Air Dash (6.5D, Air Crit +50%) ====================
    private boolean castAirDash(ServerLevel serverLevel, Player player, ItemStack stack) {
        SkillAnimManager.play(player, SkillAnim.DASH_THRUST);
        ElementalVfx.playDashAfterimage(serverLevel, player, ElementalVfx.Theme.MAHABHUTA);
        Vec3 lookDir = player.getLookAngle().normalize();
        double thrust = 1.65;

        Vec3 startPos = player.position().add(0, 1.0, 0);
        Set<LivingEntity> hitTargets = new HashSet<>();
        float baseDamage = 6.5f;

        for (double d = 0.5; d <= 3.8; d += 0.45) {
            Vec3 checkPos = startPos.add(lookDir.scale(d));
            serverLevel.sendParticles(ParticleTypes.GUST, checkPos.x, checkPos.y, checkPos.z, 1, 0.2, 0.2, 0.2, 0.02);
            serverLevel.sendParticles(ParticleTypes.END_ROD, checkPos.x, checkPos.y, checkPos.z, 1, 0.12, 0.12, 0.12, 0.03);
            serverLevel.sendParticles(ParticleTypes.CLOUD, checkPos.x, checkPos.y, checkPos.z, 2, 0.2, 0.2, 0.2, 0.03);

            AABB hitBox = new AABB(checkPos.x - 1.1, checkPos.y - 1.1, checkPos.z - 1.1,
                checkPos.x + 1.1, checkPos.y + 1.1, checkPos.z + 1.1);
            for (LivingEntity target : serverLevel.getEntitiesOfClass(LivingEntity.class, hitBox, e -> e != player && e.isAlive())) {
                if (hitTargets.add(target)) {
                    boolean airCrit = !target.onGround();
                    float finalDamage = airCrit ? baseDamage * 1.5f : baseDamage;
                    target.hurtServer(serverLevel, serverLevel.damageSources().playerAttack(player), finalDamage);
                    if (airCrit) {
                        serverLevel.sendParticles(ParticleTypes.CRIT, target.getX(), target.getY() + 1.0, target.getZ(), 24, 0.45, 0.55, 0.45, 0.22);
                        serverLevel.playSound(null, target.getX(), target.getY(), target.getZ(),
                            SoundEvents.MACE_SMASH_AIR, SoundSource.PLAYERS, 1.2f, 1.25f);
                    }
                }
            }
        }

        player.setDeltaMovement(lookDir.scale(thrust));
        player.syncVelocity = true;
        player.resetFallDistance();
        player.startAutoSpinAttack(30, 0.0f, stack);
        player.addEffect(new MobEffectInstance(MobEffects.INVISIBILITY, 10, 1, true, false, true));

        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.WARDEN_SONIC_BOOM, SoundSource.PLAYERS, 1.1f, 1.3f);

        player.getCooldowns().addCooldown(stack, 25);
        return true;
    }

    // ==================== สกิล 1A: ศรจตุธาตุแปรผัน (Resonant Solar Orb + WindCharge + ท่าเสริมตามธาตุนำ) ====================
    private void castElementalBarrage(ServerLevel serverLevel, Player player, ItemStack stack, Vec3 lookVec, ElementResonance resonance) {
        SkillAnimManager.play(player, SkillAnim.CAST_THRUST);
        ElementalVfx.playForwardArc(serverLevel, player, ElementalVfx.Theme.MAHABHUTA);
        double sx = player.getX() + lookVec.x * 0.7;
        double sy = player.getEyeY() - 0.1 + lookVec.y * 0.7;
        double sz = player.getZ() + lookVec.z * 0.7;

        SmallFireball fireball = new SmallFireball(serverLevel, player, lookVec);
        fireball.setPos(sx, sy, sz);
        fireball.setDeltaMovement(lookVec.scale(1.7));
        serverLevel.addFreshEntity(fireball);

        ACTIVE_RESONANT_ORBS.add(new TrackedResonantOrb(
            serverLevel.dimension(), fireball.getUUID(), player.getUUID(),
            resonance, (long) serverLevel.getServer().getTickCount() + 80L, new Vec3(sx, sy, sz)
        ));

        WindCharge windCharge = new WindCharge(player, serverLevel, player.getX(), player.getEyeY() - 0.1, player.getZ());
        windCharge.shootFromRotation(player, player.getXRot(), player.getYRot(), 0.0f, 1.75f, 0.3f);
        serverLevel.addFreshEntity(windCharge);

        // โหมดวายุ: ปล่อยคมมีดวายุทะลวงตามหลังเพิ่มอีก 1 แนว (8.5 บล็อก, Air Crit +50%)
        if (resonance == ElementResonance.GALE) {
            Vec3 start = player.getEyePosition().subtract(0.0, 0.15, 0.0);
            Set<LivingEntity> slashed = new HashSet<>();
            for (double d = 1.2; d <= 8.5; d += 0.8) {
                Vec3 pt = start.add(lookVec.scale(d));
                serverLevel.sendParticles(ParticleTypes.SWEEP_ATTACK, pt.x, pt.y, pt.z, 1, 0.1, 0.1, 0.1, 0.0);
                serverLevel.sendParticles(ParticleTypes.CLOUD, pt.x, pt.y, pt.z, 2, 0.15, 0.15, 0.15, 0.02);
                AABB hitBox = new AABB(pt.x - 1.0, pt.y - 1.0, pt.z - 1.0, pt.x + 1.0, pt.y + 1.0, pt.z + 1.0);
                for (LivingEntity target : serverLevel.getEntitiesOfClass(LivingEntity.class, hitBox, e -> e != player && e.isAlive())) {
                    if (slashed.add(target)) {
                        float slashDmg = !target.onGround() ? 8.25f : 5.5f;
                        target.hurtServer(serverLevel, serverLevel.damageSources().playerAttack(player), slashDmg);
                    }
                }
            }
            serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.PLAYERS, 1.3f, 1.25f);
        }

        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.FIRECHARGE_USE, SoundSource.PLAYERS, 1.15f, 1.0f);
        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.WIND_CHARGE_THROW, SoundSource.PLAYERS, 1.1f, 1.15f);

        Vec3 fx = player.getEyePosition().add(lookVec.scale(1.1));
        serverLevel.sendParticles(ParticleTypes.FLAME, fx.x, fx.y, fx.z, 12, 0.22, 0.22, 0.22, 0.06);
        serverLevel.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, fx.x, fx.y, fx.z, 8, 0.2, 0.2, 0.2, 0.05);
        serverLevel.sendParticles(ParticleTypes.END_ROD, fx.x, fx.y, fx.z, 5, 0.15, 0.15, 0.15, 0.05);
        serverLevel.sendParticles(ParticleTypes.GUST, fx.x, fx.y, fx.z, 2, 0.15, 0.15, 0.15, 0.02);

        player.getCooldowns().addCooldown(stack, 15);
    }

    // ==================== สกิล 1B: ระเบิดดีดตัวจตุธาตุแปรผันตามธาตุนำ (ก้มเล็งพื้น + คลิกขวา) ====================
    private void castPrimalLaunch(ServerLevel serverLevel, Player player, ItemStack stack, Vec3 hitPos, Vec3 lookVec, ElementResonance resonance) {
        SkillAnimManager.play(player, SkillAnim.LEAP_LAUNCH);
        ElementalVfx.playLaunchRing(serverLevel, player, ElementalVfx.Theme.MAHABHUTA);
        boolean groundedLaunch = player.onGround();

        Vec3 opposite = lookVec.scale(-1.0);
        player.setDeltaMovement(opposite.x * 2.05, 2.05, opposite.z * 2.05);
        player.syncVelocity = true;
        player.resetFallDistance();

        BlockParticleOption moss = new BlockParticleOption(ParticleTypes.BLOCK, Blocks.MOSS_BLOCK.defaultBlockState());
        serverLevel.sendParticles(ParticleTypes.EXPLOSION_EMITTER, hitPos.x, hitPos.y + 0.35, hitPos.z, 1, 0.0, 0.0, 0.0, 0.0);
        serverLevel.sendParticles(ParticleTypes.FLAME, hitPos.x, hitPos.y + 0.35, hitPos.z, 28, 0.75, 0.35, 0.75, 0.15);
        serverLevel.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, hitPos.x, hitPos.y + 0.35, hitPos.z, 20, 0.65, 0.35, 0.65, 0.12);
        serverLevel.sendParticles(ParticleTypes.GUST_EMITTER_SMALL, hitPos.x, hitPos.y + 0.35, hitPos.z, 4, 0.45, 0.25, 0.45, 0.0);
        serverLevel.sendParticles(moss, hitPos.x, hitPos.y + 0.35, hitPos.z, 24, 0.75, 0.35, 0.75, 0.12);

        // เหยียบพื้นแล้วระเบิดดีดตัว -> ซัมมอนเขี้ยวพสุธา 2 ชั้น (1 บล็อก = 6 เขี้ยว -> 2 บล็อก = 8 เขี้ยว) ทันทีโดยไม่สนสภาพแวดล้อม
        if (groundedLaunch) {
            queueFangRippleWave(serverLevel, player, hitPos.x, hitPos.y, hitPos.z, new double[]{ 1.0, 2.0 }, new int[]{ 6, 8 }, 4.0f, 3);
        }

        // เสริมเสาน้ำหากอยู่ในโหมดวารี
        if (resonance == ElementResonance.TIDAL) {
            for (double h = 0.3; h <= 4.0; h += 0.5) {
                serverLevel.sendParticles(ParticleTypes.SPLASH, hitPos.x, hitPos.y + h, hitPos.z, 12, 0.5, 0.2, 0.5, 0.12);
                serverLevel.sendParticles(ParticleTypes.SNOWFLAKE, hitPos.x, hitPos.y + h, hitPos.z, 6, 0.45, 0.2, 0.45, 0.06);
            }
        }

        serverLevel.playSound(null, hitPos.x, hitPos.y, hitPos.z, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS, 1.0f, 1.15f);
        serverLevel.playSound(null, hitPos.x, hitPos.y, hitPos.z, SoundEvents.BREEZE_WIND_CHARGE_BURST.value(), SoundSource.PLAYERS, 1.25f, 1.0f);

        AABB area = AABB.ofSize(hitPos, 7.0, 4.0, 7.0);
        for (LivingEntity target : serverLevel.getEntitiesOfClass(LivingEntity.class, area, e -> e != player && e.isAlive())) {
            target.hurtServer(serverLevel, serverLevel.damageSources().explosion(player, player), 5.5f);
            markSolarBurn(serverLevel, target, 3.0f);
            if (resonance == ElementResonance.TIDAL) {
                target.setTicksFrozen(Math.max(target.getTicksFrozen(), 130));
            }
            target.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 40, 1));
            triggerShatterMark(serverLevel, player, target);
        }

        player.getCooldowns().addCooldown(stack, 14);
    }

    // ==================== สกิล 2: มหาอุกกาบาตธรณี (ค้อน AOE 12-40D + หมุน 45 ticks + เพลิงรอบจุดตก + ท่าเสริมตามธาตุนำ!) ====================
    private boolean startCataclysmDrop(ServerLevel serverLevel, Player player, ItemStack stack, ElementResonance resonance) {
        SkillAnimManager.play(player, SkillAnim.DIVE_HOLD);
        ElementalVfx.playDiveStart(serverLevel, player, ElementalVfx.Theme.MAHABHUTA);
        Vec3 look = player.getLookAngle().normalize();
        double diveY = Math.min(look.y, -0.60);
        Vec3 diveDir = new Vec3(look.x, diveY, look.z).normalize();

        player.setDeltaMovement(diveDir.scale(2.05));
        player.syncVelocity = true;
        player.resetFallDistance();
        player.startAutoSpinAttack(45, 0.0f, stack);

        ACTIVE_CATACLYSM_DROPS.put(player.getUUID(), new CataclysmDropState(
            player.getY(), resonance, serverLevel.getGameTime() + 80
        ));

        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.TRIDENT_RIPTIDE_1.value(), SoundSource.PLAYERS, 1.25f, 0.85f);
        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.FIRECHARGE_USE, SoundSource.PLAYERS, 1.25f, 0.9f);

        player.getCooldowns().addCooldown(stack, 25);
        return true;
    }

    private void triggerCataclysmDropImpact(ServerLevel serverLevel, Player player, double startY, ElementResonance resonance) {
        SkillAnimManager.play(player, SkillAnim.SLAM_IMPACT);
        ElementalVfx.playSlamMandala(serverLevel, player.position(), ElementalVfx.Theme.MAHABHUTA, 6.0);
        double dropHeight = Math.max(0.0, startY - player.getY());

        // คำนวณดาเมจแบบค้อน AOE บาลานซ์ที่ 12.0D - 40.0D (แกร่งกว่าดาบเดี่ยว ~50% ไม่หลุดสเกล):
        // เริ่มที่ 3 บล็อก = 12.0D | 3-10 บล็อก: +1.6D/บล็อก | 10-25 บล็อก: +0.9D/บล็อก | เกิน 25 บล็อก: +0.5D/บล็อก (สูงสุด 40.0D)
        double extraDrop = Math.max(0.0, dropHeight - 3.0);
        double bonusDamage;
        if (extraDrop <= 7.0) {
            bonusDamage = extraDrop * 1.6;
        } else if (extraDrop <= 22.0) {
            bonusDamage = (7.0 * 1.6) + ((extraDrop - 7.0) * 0.9);
        } else {
            bonusDamage = (7.0 * 1.6) + (15.0 * 0.9) + ((extraDrop - 22.0) * 0.5);
        }
        float damage = (float) Math.min(12.0 + bonusDamage, 40.0);

        double heightScale = Math.clamp(extraDrop / 15.0, 0.0, 1.0);
        double radius = 6.5 + heightScale * 3.5; // 6.5 - 10.0 บล็อก
        boolean heavySlam = dropHeight >= 8.0;

        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS, 1.55f, 0.8f);
        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.FIRECHARGE_USE, SoundSource.PLAYERS, 1.4f, 0.75f);
        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.ANVIL_LAND, SoundSource.PLAYERS, 1.25f, 0.7f);
        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.CREAKING_DEATH, SoundSource.PLAYERS, 1.25f, 0.85f);
        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.BREEZE_WIND_CHARGE_BURST.value(), SoundSource.PLAYERS, 1.35f, 0.9f);
        if (heavySlam) {
            serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.MACE_SMASH_GROUND_HEAVY, SoundSource.PLAYERS, 1.6f, 0.9f);
            serverLevel.sendParticles(ParticleTypes.EXPLOSION_EMITTER, player.getX(), player.getY() + 0.8, player.getZ(), 2, 1.2, 0.5, 1.2, 0.0);
            serverLevel.sendParticles(ParticleTypes.SONIC_BOOM, player.getX(), player.getY() + 1.0, player.getZ(), 4, 1.5, 0.5, 1.5, 0.0);
            serverLevel.sendParticles(ParticleTypes.TOTEM_OF_UNDYING, player.getX(), player.getY() + 1.0, player.getZ(), 60, 2.2, 1.0, 2.2, 0.45);
        } else {
            serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.MACE_SMASH_AIR, SoundSource.PLAYERS, 1.3f, 0.85f);
        }

        BlockParticleOption moss = new BlockParticleOption(ParticleTypes.BLOCK, Blocks.MOSS_BLOCK.defaultBlockState());
        serverLevel.sendParticles(ParticleTypes.EXPLOSION_EMITTER, player.getX(), player.getY() + 0.6, player.getZ(), 1, 0.0, 0.0, 0.0, 0.0);
        serverLevel.sendParticles(ParticleTypes.SONIC_BOOM, player.getX(), player.getY() + 0.8, player.getZ(), 2, 0.6, 0.3, 0.6, 0.0);
        serverLevel.sendParticles(ParticleTypes.EXPLOSION, player.getX(), player.getY() + 0.6, player.getZ(), 14, 2.0, 0.6, 2.0, 0.0);
        serverLevel.sendParticles(ParticleTypes.LARGE_SMOKE, player.getX(), player.getY() + 0.5, player.getZ(), 35, 2.0, 0.8, 2.0, 0.14);
        serverLevel.sendParticles(ParticleTypes.LAVA, player.getX(), player.getY() + 0.5, player.getZ(), 38, 1.8, 0.6, 1.8, 0.15);
        serverLevel.sendParticles(ParticleTypes.SNOWFLAKE, player.getX(), player.getY() + 0.6, player.getZ(), 42, 2.2, 0.7, 2.2, 0.12);
        serverLevel.sendParticles(moss, player.getX(), player.getY() + 0.5, player.getZ(), 45, 2.2, 0.5, 2.2, 0.16);

        int points = 40;
        for (int i = 0; i < points; i++) {
            double angle = 2.0 * Math.PI * i / points;
            double dx = Math.cos(angle);
            double dz = Math.sin(angle);
            double px = player.getX() + dx * radius;
            double pz = player.getZ() + dz * radius;
            // คลื่นเปลวไฟพุ่งกระจายออกจากจุดตก + วงแหวนเพลิงรอบนอกแบบดาบไฟ
            serverLevel.sendParticles(ParticleTypes.FLAME, player.getX() + dx * 1.1, player.getY() + 0.7, player.getZ() + dz * 1.1,
                0, dx * 0.8, 0.28, dz * 0.8, 1.0);
            serverLevel.sendParticles(ParticleTypes.FLAME, px, player.getY() + 0.45, pz, 6, 0.22, 0.25, 0.22, 0.09);
            serverLevel.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, px, player.getY() + 0.65, pz, 3, 0.18, 0.22, 0.18, 0.06);
            if (i % 2 == 0) {
                serverLevel.sendParticles(ParticleTypes.END_ROD, player.getX() + dx * 1.2, player.getY() + 0.9, player.getZ() + dz * 1.2,
                    0, dx * 0.6, 0.35, dz * 0.6, 1.0);
            }
        }

        // จุดเพลิงวงรอบจุดตกทุกครั้งเมื่อลงพื้นแห้ง (เว้นช่องที่ผู้เล่นยืน เหมือนดาบไฟ)
        if (!player.isInWater()) {
            BlockPos center = player.blockPosition();
            for (int dx = -4; dx <= 4; dx++) {
                for (int dz = -4; dz <= 4; dz++) {
                    int distSq = dx * dx + dz * dz;
                    if (distSq >= 4 && distSq <= 16 && serverLevel.getRandom().nextFloat() < 0.45f) {
                        int fx = center.getX() + dx;
                        int fz = center.getZ() + dz;
                        int fy = Mth.floor(findGroundY(serverLevel, fx + 0.5, center.getY(), fz + 0.5));
                        BlockPos firePos = new BlockPos(fx, fy, fz);
                        if (serverLevel.getBlockState(firePos).isAir()
                            && !serverLevel.getBlockState(firePos.below()).getCollisionShape(serverLevel, firePos.below()).isEmpty()) {
                            serverLevel.setBlockAndUpdate(firePos, Blocks.FIRE.defaultBlockState());
                        }
                    }
                }
            }
        }

        AABB area = player.getBoundingBox().inflate(radius);
        List<LivingEntity> targets = serverLevel.getEntitiesOfClass(
            LivingEntity.class, area,
            e -> e != player && e.isAlive() && e.distanceTo(player) <= radius
        );
        double knockbackHoriz = 1.1 + heightScale * 0.6;
        double knockbackVert = resonance == ElementResonance.GALE ? 0.95 + heightScale * 0.45 : 0.65 + heightScale * 0.45;
        for (LivingEntity target : targets) {
            float finalDmg = damage;
            if (resonance == ElementResonance.SOLAR && isSolarBurning(serverLevel, target)) {
                finalDmg = Math.min(finalDmg + 4.0f, 40.0f);
            }
            target.hurtServer(serverLevel, serverLevel.damageSources().explosion(player, player), finalDmg);
            markSolarBurn(serverLevel, target, 4.0f);
            if (resonance == ElementResonance.TIDAL) {
                if (target.getTicksFrozen() >= 100) {
                    triggerFrostShatter(serverLevel, player, target);
                } else {
                    target.setTicksFrozen(180);
                }
                DROWNED_TICK_COUNT.remove(target.getUUID());
                DROWNED_DEADLINE_TICK.put(target.getUUID(), (long) serverLevel.getServer().getTickCount() + 60);
            } else {
                target.setTicksFrozen(Math.max(target.getTicksFrozen(), 160));
            }
            target.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 60, 1));
            triggerShatterMark(serverLevel, player, target);

            Vec3 away = target.position().subtract(player.position());
            Vec3 horiz = new Vec3(away.x, 0.0, away.z);
            Vec3 dir = horiz.lengthSqr() > 0.001 ? horiz.normalize() : player.getLookAngle();
            target.setDeltaMovement(dir.x * knockbackHoriz, knockbackVert, dir.z * knockbackHoriz);
            target.syncVelocity = true;
        }

        // ครบ 3 ครั้ง -> เรียกสายฟ้าล็อคเป้า!
        if (!targets.isEmpty()) {
            int slamHits = CATACLYSM_HIT_COUNT.getOrDefault(player.getUUID(), 0) + 1;
            if (slamHits >= 3) {
                CATACLYSM_HIT_COUNT.put(player.getUUID(), 0);
                AABB lightningArea = player.getBoundingBox().inflate(10.0);
                List<LivingEntity> lightningTargets = serverLevel.getEntitiesOfClass(
                    LivingEntity.class, lightningArea,
                    e -> e != player && e.isAlive() && !e.isSpectator() && e.distanceTo(player) <= 10.0
                );
                for (LivingEntity lt : lightningTargets) {
                    LightningBolt bolt = EntityTypes.LIGHTNING_BOLT.create(serverLevel, EntitySpawnReason.TRIGGERED);
                    if (bolt != null) {
                        bolt.setPos(lt.getX(), lt.getY(), lt.getZ());
                        if (player instanceof ServerPlayer sp) {
                            bolt.setCause(sp);
                        }
                        serverLevel.addFreshEntity(bolt);
                    }
                    serverLevel.sendParticles(ParticleTypes.ELECTRIC_SPARK, lt.getX(), lt.getY() + 1.0, lt.getZ(), 28, 0.5, 0.8, 0.5, 0.16);
                }
            } else {
                CATACLYSM_HIT_COUNT.put(player.getUUID(), slamHits);
                if (slamHits == 2) {
                    serverLevel.sendParticles(ParticleTypes.ELECTRIC_SPARK, player.getX(), player.getY() + 1.2, player.getZ(), 32, 0.8, 0.8, 0.8, 0.14);
                    serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
                        SoundEvents.RESPAWN_ANCHOR_CHARGE, SoundSource.PLAYERS, 1.0f, 1.4f);
                }
            }
        }

        // ซัมมอนเขี้ยวพสุธาทุกครั้งที่ทุ่มกระแทกพื้น (ไม่ต้องพึ่งเงา/ถ้ำ ทุ่มกลางแดดหรือกลางอากาศก็ออกมากัดเสมอ!)
        if (resonance == ElementResonance.TERRA) {
            // โหมดพสุธา (ในถ้ำ/ใต้ดิน): เขี้ยววงกลม 3 ชั้น (6 -> 10 -> 14 เขี้ยว)
            queueFangRippleWave(
                serverLevel, player, player.getX(), player.getY(), player.getZ(),
                new double[]{ 2.2, 4.4, 6.8 },
                new int[]{ 6, 10, 14 },
                4.0f, 3
            );
        } else {
            // ทุกสภาพแวดล้อมอื่น (กลางแดด/กลางอากาศ/ในน้ำ): เขี้ยววงกลม 2 ชั้น (8 -> 12 เขี้ยว) กัดทำดาเมจ 4.0D + Slow + Shatter Mark
            queueFangRippleWave(
                serverLevel, player, player.getX(), player.getY(), player.getZ(),
                new double[]{ 2.6, 5.2 },
                new int[]{ 8, 12 },
                4.0f, 3
            );
        }

        // โหมดวายุ: เสริมคลื่นคมมีดลม 8 ทิศควบคู่กับเขี้ยวพสุธา
        if (resonance == ElementResonance.GALE) {
            for (int dirIdx = 0; dirIdx < 8; dirIdx++) {
                double angle = (2.0 * Math.PI * dirIdx) / 8.0;
                double dx = Math.cos(angle);
                double dz = Math.sin(angle);
                for (double d = 1.8; d <= radius; d += 1.6) {
                    serverLevel.sendParticles(ParticleTypes.SWEEP_ATTACK, player.getX() + dx * d, player.getY() + 0.8, player.getZ() + dz * d, 1, 0.1, 0.1, 0.1, 0.0);
                    serverLevel.sendParticles(ParticleTypes.GUST, player.getX() + dx * d, player.getY() + 0.8, player.getZ() + dz * d, 1, 0.2, 0.15, 0.2, 0.02);
                }
            }
            serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.PLAYERS, 1.4f, 1.15f);
        }
    }

    // ==================== สกิล 3: ม่านมหาภูต 3 มิติ (คลิกขวาค้าง 3.5 วิ — สะสมแต้มปัดกระสุนเพื่อระเบิดสวนกลับ) ====================
    private void runPrimalAegis(ServerLevel serverLevel, Player player, int usedTicks, ElementResonance resonance) {
        if (resonance == ElementResonance.TIDAL && usedTicks == 8) {
            player.addEffect(new MobEffectInstance(MobEffects.ABSORPTION, 75, 1, true, false, true));
        }

        if (usedTicks % 2 == 0) {
            int points = 12;
            double spin = usedTicks * 0.40;
            for (int i = 0; i < points; i++) {
                double a1 = spin + (2.0 * Math.PI * i / points);
                double a2 = -spin + (2.0 * Math.PI * i / points);
                double px1 = player.getX() + Math.cos(a1) * 1.85;
                double py1 = player.getY() + 1.0 + Math.sin(a1 * 2.0) * 0.45;
                double pz1 = player.getZ() + Math.sin(a1) * 1.85;

                double px2 = player.getX() + Math.cos(a2) * 2.15;
                double py2 = player.getY() + 1.0 - Math.sin(a2 * 2.0) * 0.45;
                double pz2 = player.getZ() + Math.sin(a2) * 2.15;

                serverLevel.sendParticles(ParticleTypes.FLAME, px1, py1, pz1, 2, 0.06, 0.06, 0.06, 0.02);
                serverLevel.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, px2, py2, pz2, 2, 0.06, 0.06, 0.06, 0.02);
                if (i % 2 == 0) {
                    serverLevel.sendParticles(ParticleTypes.SPLASH, px1, player.getY() + 0.4, pz1, 1, 0.08, 0.08, 0.08, 0.02);
                    serverLevel.sendParticles(ParticleTypes.GLOW, px2, py2, pz2, 1, 0.06, 0.06, 0.06, 0.01);
                }
                if (i % 3 == 0) {
                    serverLevel.sendParticles(ParticleTypes.END_ROD, player.getX() + Math.cos(a1) * 1.15, player.getY() + 2.3, player.getZ() + Math.sin(a1) * 1.15,
                        1, 0.04, 0.04, 0.04, 0.01);
                }
            }
        }
        if (usedTicks % 10 == 0) {
            serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.BREEZE_WHIRL, SoundSource.PLAYERS, 0.75f, 1.15f);
            serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.BLASTFURNACE_FIRE_CRACKLE, SoundSource.PLAYERS, 0.95f, 1.0f);
        }

        double deflectRadius = resonance == ElementResonance.GALE ? 4.2 : 3.5;
        AABB deflectArea = player.getBoundingBox().inflate(deflectRadius);
        List<Projectile> projectiles = serverLevel.getEntitiesOfClass(
            Projectile.class, deflectArea,
            proj -> proj.isAlive() && proj.getOwner() != player && !proj.onGround()
        );
        Vec3 reflectDir = player.getLookAngle().normalize();
        for (Projectile proj : projectiles) {
            double speed = Math.max(proj.getDeltaMovement().length() * 1.35, 1.75);
            proj.setOwner(player);
            proj.setDeltaMovement(reflectDir.scale(speed));
            proj.syncVelocity = true;
            proj.igniteForSeconds(5.0f);

            AEGIS_DEFLECT_COUNT.put(player.getUUID(), AEGIS_DEFLECT_COUNT.getOrDefault(player.getUUID(), 0) + 1);

            serverLevel.playSound(null, proj.getX(), proj.getY(), proj.getZ(), SoundEvents.BREEZE_WIND_CHARGE_BURST.value(), SoundSource.PLAYERS, 1.1f, 1.5f);
            serverLevel.playSound(null, proj.getX(), proj.getY(), proj.getZ(), SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS, 0.65f, 1.6f);
            serverLevel.sendParticles(ParticleTypes.FLAME, proj.getX(), proj.getY(), proj.getZ(), 12, 0.25, 0.25, 0.25, 0.1);
            serverLevel.sendParticles(ParticleTypes.ELECTRIC_SPARK, proj.getX(), proj.getY(), proj.getZ(), 10, 0.22, 0.22, 0.22, 0.1);
            serverLevel.sendParticles(ParticleTypes.END_ROD, proj.getX(), proj.getY(), proj.getZ(), 6, 0.18, 0.18, 0.18, 0.08);
        }

        AABB pushArea = player.getBoundingBox().inflate(2.7);
        List<LivingEntity> closeMobs = serverLevel.getEntitiesOfClass(
            LivingEntity.class, pushArea,
            e -> e != player && e.isAlive() && e.distanceTo(player) <= 2.7
        );
        for (LivingEntity target : closeMobs) {
            Vec3 away = target.position().subtract(player.position());
            Vec3 horiz = new Vec3(away.x, 0.0, away.z);
            Vec3 dir = horiz.lengthSqr() > 0.001 ? horiz.normalize() : player.getLookAngle();
            target.setDeltaMovement(dir.x * 1.3, 0.4, dir.z * 1.3);
            target.syncVelocity = true;
            markSolarBurn(serverLevel, target, 2.0f);
            target.setTicksFrozen(Math.max(target.getTicksFrozen(), 100));
        }
    }

    // ==================== สกิล 4: ธาราพิสุทธิ์ (ย่อ + ก้มหน้า >= 45° + คลิกขวา) ====================
    private void castNirvanaCleanse(ServerLevel serverLevel, Player player, ItemStack stack) {
        SkillAnimManager.play(player, SkillAnim.WATER_GRACE_SURGE);
        ElementalVfx.playWaterLotusWave(serverLevel, player.position(), 3.8);
        player.clearFire();
        player.heal(6.0f);

        List<Holder<MobEffect>> harmfulEffects = new ArrayList<>();
        for (MobEffectInstance inst : player.getActiveEffects()) {
            if (inst.getEffect().value().getCategory() == MobEffectCategory.HARMFUL) {
                harmfulEffects.add(inst.getEffect());
            }
        }
        for (Holder<MobEffect> debuff : harmfulEffects) {
            player.removeEffect(debuff);
        }

        BlockPos pos = player.blockPosition();
        for (BlockPos checkPos : BlockPos.betweenClosed(pos.offset(-5, -1, -5), pos.offset(5, 2, 5))) {
            if (serverLevel.getBlockState(checkPos).is(Blocks.FIRE) || serverLevel.getBlockState(checkPos).is(Blocks.SOUL_FIRE)) {
                serverLevel.setBlockAndUpdate(checkPos, Blocks.AIR.defaultBlockState());
            }
        }

        AABB area = player.getBoundingBox().inflate(6.0);
        for (LivingEntity target : serverLevel.getEntitiesOfClass(LivingEntity.class, area, e -> e != player && e.isAlive() && e.distanceTo(player) <= 6.0)) {
            Vec3 away = target.position().subtract(player.position());
            Vec3 horiz = new Vec3(away.x, 0.0, away.z);
            Vec3 dir = horiz.lengthSqr() > 0.001 ? horiz.normalize() : player.getLookAngle();
            target.setDeltaMovement(dir.x * 1.5, 0.5, dir.z * 1.5);
            target.syncVelocity = true;
            target.addEffect(new MobEffectInstance(MobEffects.WITHER, 40, 1));
        }

        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.CONDUIT_ACTIVATE, SoundSource.PLAYERS, 1.35f, 1.15f);
        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.BREEZE_WIND_CHARGE_BURST.value(), SoundSource.PLAYERS, 1.25f, 1.1f);
        serverLevel.sendParticles(ParticleTypes.TOTEM_OF_UNDYING, player.getX(), player.getY() + 1.0, player.getZ(), 60, 1.4, 1.0, 1.4, 0.4);
        serverLevel.sendParticles(ParticleTypes.SPLASH, player.getX(), player.getY() + 0.85, player.getZ(), 65, 1.7, 0.7, 1.7, 0.16);
        serverLevel.sendParticles(ParticleTypes.GLOW, player.getX(), player.getY() + 1.0, player.getZ(), 45, 1.4, 0.9, 1.4, 0.1);
        for (int i = 0; i < 28; i++) {
            double a = (2.0 * Math.PI * i) / 28.0;
            double dx = Math.cos(a);
            double dz = Math.sin(a);
            serverLevel.sendParticles(ParticleTypes.END_ROD, player.getX() + dx * 1.0, player.getY() + 0.4 + (i % 4) * 0.45, player.getZ() + dz * 1.0,
                0, dx * 0.4, 0.25, dz * 0.4, 1.0);
        }

        player.getCooldowns().addCooldown(stack, 55);
    }

    private static Vec3 findSafeAimTeleportPos(ServerLevel level, Player player, double maxRange) {
        Vec3 origin = player.position();
        Vec3 eyePos = player.getEyePosition();
        Vec3 lookDir = player.getLookAngle().normalize();

        BlockHitResult hit = level.clip(new ClipContext(
            eyePos, eyePos.add(lookDir.scale(maxRange)),
            ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player
        ));

        Vec3 candidate;
        if (hit.getType() == HitResult.Type.BLOCK) {
            if (hit.getDirection() == Direction.UP) {
                candidate = hit.getLocation();
            } else {
                Vec3 normal = Vec3.atLowerCornerOf(hit.getDirection().getUnitVec3i());
                candidate = hit.getLocation().add(normal.scale(0.6));
            }
        } else {
            candidate = origin.add(lookDir.scale(maxRange));
        }

        Vec3 offset = candidate.subtract(origin);
        if (offset.lengthSqr() > maxRange * maxRange) {
            candidate = origin.add(offset.normalize().scale(maxRange));
        }

        BlockPos footPos = BlockPos.containing(candidate.x, candidate.y, candidate.z);
        if (!level.getBlockState(footPos).getCollisionShape(level, footPos).isEmpty()
            || !level.getBlockState(footPos.above()).getCollisionShape(level, footPos.above()).isEmpty()) {
            BlockPos abovePos = footPos.above();
            if (level.getBlockState(abovePos).getCollisionShape(level, abovePos).isEmpty()
                && level.getBlockState(abovePos.above()).getCollisionShape(level, abovePos.above()).isEmpty()) {
                candidate = new Vec3(candidate.x, abovePos.getY(), candidate.z);
            } else {
                candidate = candidate.subtract(lookDir.scale(0.8));
            }
        }
        return candidate;
    }

    // ==================== สกิล 5: ปะทุจตุธาตุ + วาร์ปพสุธาตามจุดที่เล็ง (ย่อ + คลิกขวาปล่อยไว) ====================
    private boolean castResonanceDetonate(ServerLevel serverLevel, Player player, ItemStack stack, ElementResonance resonance) {
        SkillAnimManager.play(player, SkillAnim.EARTH_STOMP_SUMMON);
        ElementalVfx.playEarthRunicCircle(serverLevel, player.position(), 3.6);
        double radius = 9.0;
        AABB area = player.getBoundingBox().inflate(radius);
        List<LivingEntity> targets = serverLevel.getEntitiesOfClass(
            LivingEntity.class, area,
            e -> e != player && e.isAlive() && e.distanceTo(player) <= radius
        );

        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.BLAZE_SHOOT, SoundSource.PLAYERS, 1.35f, 0.9f);
        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.CONDUIT_ATTACK_TARGET, SoundSource.PLAYERS, 1.25f, 1.1f);

        int points = 40;
        for (int i = 0; i < points; i++) {
            double angle = 2.0 * Math.PI * i / points;
            double dx = Math.cos(angle);
            double dz = Math.sin(angle);
            double px = player.getX() + dx * radius;
            double pz = player.getZ() + dz * radius;
            int mod = i % 4;
            if (mod == 0) {
                serverLevel.sendParticles(ParticleTypes.FLAME, px, player.getY() + 0.5, pz, 5, 0.22, 0.25, 0.22, 0.08);
            } else if (mod == 1) {
                serverLevel.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, px, player.getY() + 0.5, pz, 4, 0.2, 0.25, 0.2, 0.07);
            } else if (mod == 2) {
                serverLevel.sendParticles(ParticleTypes.SNOWFLAKE, px, player.getY() + 0.6, pz, 4, 0.2, 0.25, 0.2, 0.06);
            } else {
                serverLevel.sendParticles(ParticleTypes.TOTEM_OF_UNDYING, px, player.getY() + 0.6, pz, 4, 0.22, 0.25, 0.22, 0.1);
            }
        }

        boolean bigDetonate = false;
        for (LivingEntity target : targets) {
            int elementStacks = 0;
            if (target.hasEffect(MobEffects.SLOWNESS) || target.isCurrentlyGlowing()) elementStacks++;
            if (target.getTicksFrozen() > 0) elementStacks++;
            if (!target.onGround() || target.hasEffect(MobEffects.LEVITATION)) elementStacks++;
            if (isSolarBurning(serverLevel, target)) elementStacks++;

            float totalDamage = 4.5f + (elementStacks * 3.5f);
            target.hurtServer(serverLevel, serverLevel.damageSources().explosion(player, player), totalDamage);

            markSolarBurn(serverLevel, target, 4.0f);
            if (resonance == ElementResonance.TIDAL && target.getTicksFrozen() >= 100) {
                triggerFrostShatter(serverLevel, player, target);
            } else {
                target.setTicksFrozen(Math.max(target.getTicksFrozen(), 140));
            }
            target.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 60, 0));
            target.addEffect(new MobEffectInstance(MobEffects.GLOWING, 100, 0));

            if (elementStacks >= 2) {
                bigDetonate = true;
                serverLevel.sendParticles(ParticleTypes.EXPLOSION_EMITTER, target.getX(), target.getY() + 0.9, target.getZ(), 1, 0.0, 0.0, 0.0, 0.0);
                serverLevel.sendParticles(ParticleTypes.TOTEM_OF_UNDYING, target.getX(), target.getY() + 1.0, target.getZ(), 32, 0.6, 0.65, 0.6, 0.3);
                serverLevel.sendParticles(ParticleTypes.END_ROD, target.getX(), target.getY() + 1.0, target.getZ(), 12, 0.4, 0.5, 0.4, 0.14);
                target.setDeltaMovement(target.getDeltaMovement().add(0.0, 0.48, 0.0));
                target.syncVelocity = true;
            } else {
                serverLevel.sendParticles(ParticleTypes.EXPLOSION, target.getX(), target.getY() + 0.8, target.getZ(), 2, 0.2, 0.2, 0.2, 0.0);
            }
        }

        if (bigDetonate) {
            serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS, 1.35f, 0.9f);
            serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.MACE_SMASH_GROUND_HEAVY, SoundSource.PLAYERS, 1.15f, 1.0f);
        }

        long nowTick = serverLevel.getServer().getTickCount();
        long tpCdUntil = TP_COOLDOWN_UNTIL.getOrDefault(player.getUUID(), 0L);
        if (!PENDING_AIM_TELEPORTS.containsKey(player.getUUID())) {
            if (tpCdUntil <= nowTick) {
                Vec3 tpTarget = findSafeAimTeleportPos(serverLevel, player, 7.0);
                UUID markerId = spawnAnchorMarker(serverLevel, tpTarget.x, tpTarget.y, tpTarget.z, stack);
                PENDING_AIM_TELEPORTS.put(player.getUUID(), new PendingAimTeleport(
                    player.getUUID(), serverLevel.dimension(), tpTarget.x, tpTarget.y, tpTarget.z, nowTick + TP_DELAY_TICKS, markerId
                ));
                serverLevel.playSound(null, tpTarget.x, tpTarget.y, tpTarget.z,
                    SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 1.0f, 1.15f);
                serverLevel.sendParticles(ParticleTypes.END_ROD, tpTarget.x, tpTarget.y + 0.8, tpTarget.z, 12, 0.3, 0.5, 0.3, 0.06);
                String delayStr = String.format(Locale.ROOT, "%.1f", TP_DELAY_TICKS / 20.0);
                player.sendOverlayMessage(
                    Component.literal("✦ ปักหมุดจตุธาตุ: วาร์ปใน " + delayStr + " วิ ✦").withStyle(ChatFormatting.AQUA)
                );
            } else {
                String cdStr = String.format(Locale.ROOT, "%.1f", (tpCdUntil - nowTick) / 20.0);
                player.sendOverlayMessage(
                    Component.literal("✦ วาร์ปจตุธาตุกำลังคูลดาวน์ (" + cdStr + " วิ) ✦").withStyle(ChatFormatting.GRAY)
                );
            }
        }

        player.getCooldowns().addCooldown(stack, 40);
        return true;
    }

    // ==================== สกิล 6 [ULTIMATE]: มหาภูตพิโรธ (ย่อ + ค้าง 3 วิ) ====================
    private void castMahabhutaJudgment(ServerLevel serverLevel, Player player, ItemStack stack) {
        SkillAnimManager.play(player, SkillAnim.TRANSFORM_ASCEND);
        ElementalVfx.playTransformMandala(serverLevel, player, ElementalVfx.Theme.MAHABHUTA);
        Vec3 look = player.getLookAngle();
        Vec3 horizLook = new Vec3(look.x, 0.0, look.z);
        horizLook = horizLook.lengthSqr() > 1.0E-4 ? horizLook.normalize() : new Vec3(0, 0, 1);

        Vec3 center = player.position().add(horizLook.scale(7.0));
        long now = serverLevel.getServer().getTickCount();

        ACTIVE_JUDGMENTS.add(new ActiveJudgment(
            player.getUUID(), serverLevel.dimension(), center, now, now + 60
        ));

        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.WARDEN_ROAR, SoundSource.PLAYERS, 1.45f, 0.85f);
        serverLevel.playSound(null, center.x, center.y, center.z, SoundEvents.ELDER_GUARDIAN_CURSE, SoundSource.PLAYERS, 0.95f, 1.0f);
        serverLevel.playSound(null, center.x, center.y, center.z, SoundEvents.GHAST_SHOOT, SoundSource.PLAYERS, 1.35f, 0.7f);
        serverLevel.sendParticles(ParticleTypes.TOTEM_OF_UNDYING, player.getX(), player.getY() + 1.2, player.getZ(), 75, 1.6, 1.0, 1.6, 0.4);
        serverLevel.sendParticles(ParticleTypes.GUST_EMITTER_LARGE, center.x, center.y + 1.0, center.z, 2, 0.8, 0.5, 0.8, 0.0);
        for (double h = 0.5; h <= 5.5; h += 0.6) {
            serverLevel.sendParticles(ParticleTypes.END_ROD, center.x, center.y + h, center.z, 4, 0.55, 0.2, 0.55, 0.05);
        }

        player.getCooldowns().addCooldown(stack, 85);
    }

    private static double findGroundY(ServerLevel level, double x, double startY, double z) {
        BlockPos.MutableBlockPos pos = BlockPos.containing(x, startY + 2, z).mutable();
        for (int i = 0; i < 6; i++) {
            BlockPos below = pos.below();
            if (!level.getBlockState(below).getCollisionShape(level, below).isEmpty()
                && level.getBlockState(pos).getCollisionShape(level, pos).isEmpty()) {
                return pos.getY();
            }
            pos.move(0, -1, 0);
        }
        return startY;
    }

    // ทำงานตอนวาร์ปถึงจุดหมุด (ใช้ร่วมกันทั้งตอนนับถอยหลังครบ และตอนกดปุ่มวาร์ปทันที)
    private static void executePendingTeleport(MinecraftServer server, ServerLevel tpLevel, ServerPlayer sp,
                                               PendingAimTeleport tp, long now) {
        tp.detonating = true;
        discardAnchorMarker(server, tp);
        SkillAnimManager.play(sp, SkillAnim.TELEPORT_SNAP);
        ElementalVfx.playTeleportSigil(tpLevel, sp.position(), ElementalVfx.Theme.MAHABHUTA);

        double px = sp.getX(), py = sp.getY(), pz = sp.getZ();
        double tx = tp.targetX, ty = tp.targetY, tz = tp.targetZ;

        sp.teleportTo(tx, ty, tz);
        sp.resetFallDistance();
        sp.addEffect(new MobEffectInstance(MobEffects.SPEED, 40, 1, true, false, true));
        // เกราะทองกันดักตี 2 หัวใจ 3 วิ (Anti-Camp Absorption I)
        sp.addEffect(new MobEffectInstance(MobEffects.ABSORPTION, 60, 0, true, false, true));

        // ฮีลเลือดจากดาเมจที่สะสมไว้แบบสมดุล
        float healAmount = tp.storedDamage > 0.0f
            ? Math.min(tp.storedDamage * TP_HEAL_RATIO, TP_MAX_HEAL)
            : 0.0f;
        if (healAmount >= 0.5f) {
            sp.heal(healAmount);
        }

        // คำนวณดาเมจระเบิดจตุธาตุตอนวาร์ปถึงจุดหมุด
        float burstDamage = Math.min(TP_BURST_BASE_DAMAGE + (tp.storedDamage * TP_ECHO_DAMAGE_RATIO), TP_BURST_MAX_DAMAGE);
        AABB burstBox = AABB.ofSize(new Vec3(tx, ty, tz), TP_BURST_RADIUS * 2.0, 5.0, TP_BURST_RADIUS * 2.0);
        List<LivingEntity> burstTargets = tpLevel.getEntitiesOfClass(
            LivingEntity.class, burstBox,
            e -> e != sp && e.isAlive() && !e.isSpectator()
                && e.distanceToSqr(tx, ty, tz) <= TP_BURST_RADIUS * TP_BURST_RADIUS
        );
        for (LivingEntity target : burstTargets) {
            target.hurtServer(tpLevel, tpLevel.damageSources().explosion(sp, sp), burstDamage);
            // ระเบิด 4 ธาตุพร้อมกัน: อัคนี (เผา) + วารี (แช่แข็ง) + พสุธา (Slow II) + วายุ (ผลักกันดักตี)
            markSolarBurn(tpLevel, target, 3.5f);
            target.setTicksFrozen(Math.max(target.getTicksFrozen(), 140));
            target.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 50, 1));
            triggerShatterMark(tpLevel, sp, target);

            Vec3 away = new Vec3(target.getX() - tx, 0.0, target.getZ() - tz);
            Vec3 pushDir = away.lengthSqr() > 0.001 ? away.normalize() : sp.getLookAngle();
            target.setDeltaMovement(pushDir.x * 1.15, 0.45, pushDir.z * 1.15);
            target.syncVelocity = true;
        }

        BlockParticleOption mossParticle = new BlockParticleOption(ParticleTypes.BLOCK, Blocks.MOSS_BLOCK.defaultBlockState());

        // 1) ระเบิดจตุธาตุ + Gust + Poof ทั้งจุดที่มาและจุดที่ไป
        double[][] endpoints = { { px, py, pz }, { tx, ty, tz } };
        for (int ep = 0; ep < 2; ep++) {
            double ex = endpoints[ep][0];
            double ey = endpoints[ep][1];
            double ez = endpoints[ep][2];

            // พสุธา + Poof
            tpLevel.sendParticles(ParticleTypes.POOF, ex, ey + 0.9, ez, 16, 0.35, 0.5, 0.35, 0.08);
            tpLevel.sendParticles(mossParticle, ex, ey + 0.8, ez, 20, 0.45, 0.55, 0.45, 0.12);
            tpLevel.sendParticles(ParticleTypes.WHITE_ASH, ex, ey + 1.0, ez, 14, 0.4, 0.55, 0.4, 0.05);
            tpLevel.sendParticles(ParticleTypes.TOTEM_OF_UNDYING, ex, ey + 1.0, ez, 16, 0.45, 0.55, 0.45, 0.2);

            // วายุ (Gust + Cloud)
            tpLevel.sendParticles(ParticleTypes.GUST_EMITTER_SMALL, ex, ey + 1.0, ez, 1, 0.0, 0.0, 0.0, 0.0);
            tpLevel.sendParticles(ParticleTypes.GUST, ex, ey + 0.9, ez, 4, 0.35, 0.45, 0.35, 0.04);
            tpLevel.sendParticles(ParticleTypes.CLOUD, ex, ey + 0.85, ez, 10, 0.4, 0.4, 0.4, 0.06);

            // อัคนี + วารี
            tpLevel.sendParticles(ParticleTypes.FLAME, ex, ey + 0.8, ez, 12, 0.4, 0.45, 0.4, 0.08);
            tpLevel.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, ex, ey + 0.9, ez, 8, 0.35, 0.45, 0.35, 0.06);
            tpLevel.sendParticles(ParticleTypes.SPLASH, ex, ey + 0.8, ez, 16, 0.45, 0.45, 0.45, 0.12);
            tpLevel.sendParticles(ParticleTypes.SNOWFLAKE, ex, ey + 0.9, ez, 10, 0.4, 0.45, 0.4, 0.06);

            // วงแหวนจตุธาตุ 16 จุดพุ่งกระจายรอบตัว
            for (int i = 0; i < 16; i++) {
                double angle = (2.0 * Math.PI * i) / 16.0;
                double dx = Math.cos(angle);
                double dz = Math.sin(angle);
                double rx = ex + dx * (ep == 1 ? TP_BURST_RADIUS * 0.65 : 1.35);
                double rz = ez + dz * (ep == 1 ? TP_BURST_RADIUS * 0.65 : 1.35);
                int mod = i % 4;
                if (mod == 0) {
                    tpLevel.sendParticles(ParticleTypes.FLAME, rx, ey + 0.55, rz, 3, 0.12, 0.14, 0.12, 0.06);
                } else if (mod == 1) {
                    tpLevel.sendParticles(ParticleTypes.GLOW, rx, ey + 0.65, rz, 3, 0.12, 0.14, 0.12, 0.04);
                } else if (mod == 2) {
                    tpLevel.sendParticles(ParticleTypes.END_ROD, ex + dx * 0.7, ey + 0.9, ez + dz * 0.7, 0, dx * 0.45, 0.2, dz * 0.45, 1.0);
                } else {
                    tpLevel.sendParticles(mossParticle, rx, ey + 0.45, rz, 4, 0.14, 0.14, 0.14, 0.08);
                }
            }
        }

        // เอฟเฟกต์ระเบิดจตุธาตุเสริมตรงจุดหมายปลายทาง
        tpLevel.sendParticles(ParticleTypes.EXPLOSION_EMITTER, tx, ty + 0.9, tz, 1, 0.0, 0.0, 0.0, 0.0);
        if (tp.storedDamage > 0.0f) {
            tpLevel.sendParticles(ParticleTypes.SONIC_BOOM, tx, ty + 1.0, tz, 1, 0.0, 0.0, 0.0, 0.0);
            tpLevel.sendParticles(ParticleTypes.GUST_EMITTER_LARGE, tx, ty + 0.9, tz, 1, 0.0, 0.0, 0.0, 0.0);
        }

        // 2) เส้นแสงจตุธาตุเชื่อมระหว่างจุดที่มา -> จุดที่ไป (จำกัดจำนวนจุดไม่เกิน 40 กันแล็กเมื่อวาร์ประยะไกล)
        Vec3 fromVec = new Vec3(px, py + 0.95, pz);
        Vec3 toVec = new Vec3(tx, ty + 0.95, tz);
        Vec3 diff = toVec.subtract(fromVec);
        double dist = diff.length();
        if (dist > 0.5) {
            Vec3 stepDir = diff.normalize();
            int steps = Math.min(40, Math.max(4, (int) Math.ceil(dist / 0.55)));
            for (int s = 1; s < steps; s++) {
                double frac = s / (double) steps;
                Vec3 pt = fromVec.add(stepDir.scale(dist * frac));
                int mod = s % 4;
                if (mod == 0) tpLevel.sendParticles(ParticleTypes.FLAME, pt.x, pt.y, pt.z, 2, 0.1, 0.1, 0.1, 0.02);
                else if (mod == 1) tpLevel.sendParticles(ParticleTypes.SPLASH, pt.x, pt.y, pt.z, 3, 0.12, 0.12, 0.12, 0.04);
                else if (mod == 2) tpLevel.sendParticles(ParticleTypes.GUST, pt.x, pt.y, pt.z, 1, 0.1, 0.1, 0.1, 0.01);
                else tpLevel.sendParticles(mossParticle, pt.x, pt.y, pt.z, 3, 0.12, 0.12, 0.12, 0.04);
                if (s % 2 == 0) {
                    tpLevel.sendParticles(ParticleTypes.END_ROD, pt.x, pt.y, pt.z, 1, 0.06, 0.06, 0.06, 0.01);
                }
            }
        }

        tpLevel.playSound(null, px, py, pz, SoundEvents.RESPAWN_ANCHOR_CHARGE, SoundSource.PLAYERS, 0.9f, 1.25f);
        tpLevel.playSound(null, px, py, pz, SoundEvents.BREEZE_WIND_CHARGE_BURST.value(), SoundSource.PLAYERS, 1.0f, 1.35f);
        tpLevel.playSound(null, tx, ty, tz, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS, 1.2f, 1.05f);
        tpLevel.playSound(null, tx, ty, tz, SoundEvents.RESPAWN_ANCHOR_CHARGE, SoundSource.PLAYERS, 1.0f, 1.1f);
        tpLevel.playSound(null, tx, ty, tz, SoundEvents.BREEZE_WIND_CHARGE_BURST.value(), SoundSource.PLAYERS, 1.15f, 1.2f);

        // เริ่มนับคูลดาวน์แยกเฉพาะสกิล TP 2.25 วิ หลังวาร์ปสำเร็จ
        TP_COOLDOWN_UNTIL.put(tp.playerId, now + TP_COOLDOWN_TICKS);
        String healMsg = healAmount >= 0.5f
            ? String.format(Locale.ROOT, " | ฮีล +%.1f♥", healAmount / 2.0f)
            : "";
        sp.sendOverlayMessage(
            Component.literal(String.format(Locale.ROOT, "✦ Blink! ระเบิด %.1fD%s (CD 2.25 วิ) ✦", burstDamage, healMsg))
                .withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)
        );
    }

    // เรียกจากฝั่ง Server เมื่อผู้เล่นกดปุ่มวาร์ปกลับทันที (ปุ่ม T)
    public static void triggerPendingTeleportNow(ServerPlayer sp) {
        PendingAimTeleport tp = PENDING_AIM_TELEPORTS.get(sp.getUUID());
        if (tp == null || tp.detonating) {
            return;
        }
        MinecraftServer server = sp.level().getServer();
        if (server == null || !sp.isAlive() || sp.isSpectator()
            || !sp.level().dimension().equals(tp.dimension)
            || !(sp.level() instanceof ServerLevel tpLevel)) {
            PENDING_AIM_TELEPORTS.remove(sp.getUUID());
            discardAnchorMarker(server, tp);
            return;
        }
        PENDING_AIM_TELEPORTS.remove(sp.getUUID());
        executePendingTeleport(server, tpLevel, sp, tp, server.getTickCount());
    }

    // เรียกจากฝั่ง Server เมื่อผู้เล่นกดปุ่ม Cancel TP
    public static void cancelPendingTeleport(ServerPlayer sp) {
        PendingAimTeleport removed = PENDING_AIM_TELEPORTS.remove(sp.getUUID());
        if (removed == null) {
            return; // ไม่ได้ปักหมุดอยู่ ไม่ต้องทำอะไร
        }

        discardAnchorMarker(sp.level().getServer(), removed);

        if (sp.level() instanceof ServerLevel level && level.dimension().equals(removed.dimension)) {
            level.sendParticles(ParticleTypes.POOF, removed.targetX, removed.targetY + 0.8, removed.targetZ, 12, 0.3, 0.4, 0.3, 0.05);
            level.playSound(null, sp.getX(), sp.getY(), sp.getZ(),
                SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 0.85f, 0.85f);
        }

        // ถ้าอยากให้ยกเลิกแล้วติดคูลดาวน์นิดหน่อย (เช่น 1 วิ) ให้เปิดบรรทัดล่างนี้
        // TP_COOLDOWN_UNTIL.put(sp.getUUID(), (long) sp.level().getServer().getTickCount() + 20L);

        sp.sendOverlayMessage(
            Component.literal("✦ ยกเลิกหมุดวาร์ปแล้ว ✦").withStyle(ChatFormatting.GRAY)
        );
    }
}