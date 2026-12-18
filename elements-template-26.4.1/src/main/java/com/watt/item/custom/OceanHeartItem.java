package com.watt.item.custom;



import com.watt.vfx.ElementalVfx;
import com.watt.anim.SkillAnim;
import com.watt.anim.SkillAnimManager;
import com.watt.transform.ElementalForm;
import com.watt.transform.ElementalFormManager;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUseAnimation;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

public class OceanHeartItem extends Item {
    // สีหลอดชาร์จ (ธีมธาตุน้ำ: น้ำเงินเข้ม -> ฟ้าสว่าง / พายุน้ำวน: น้ำเงิน -> ม่วงทะเล)
    private static final int COLOR_SONIC_EMPTY = 0x0033AA;
    private static final int COLOR_SONIC_READY = 0x00AAFF;
    private static final int COLOR_SONIC_FULL = 0x00FFFF;
    private static final int COLOR_TOXIC_START = 0x0044AA;
    private static final int COLOR_TOXIC_FULL = 0x8833FF;

    private static final Map<Integer, Integer> LIVE_CHARGE_BAR_RATIO = Collections.synchronizedMap(new HashMap<>());
    private static final Map<Integer, Integer> LIVE_CHARGE_BAR_COLOR = Collections.synchronizedMap(new HashMap<>());

    // กันลูปหลังชาร์จเต็มจบ
    private static final Map<UUID, Long> HOLD_LOCK_CLIENT = new HashMap<>();
    private static final Map<UUID, Long> HOLD_LOCK_SERVER = new HashMap<>();

    // ตัวนับคอมโบฟัน 3 ฮิต (เยือกแข็งแตกสลาย — Frostbite Shatter)
    private static final Map<UUID, Integer> HIT_COMBO_COUNT = new HashMap<>();

    // สถานะกำลังดิ่งสมุทร (Abyssal Dive — กลางอากาศคลิกขวา พุ่งหมุนดิ่งลงพื้นระเบิดสึนามิ)
    private record AbyssalDropState(double startY, double multiplier, long expireTick) {}
    private static final Map<UUID, AbyssalDropState> ACTIVE_ABYSSAL_DROPS = new HashMap<>();

    // สถานะม่านวารีสะท้อน (Aqua Barrier — กางม่านน้ำรอบตัว 3 วิ สะท้อนโปรเจกไทล์ + แช่แข็งศัตรูประชิด)
    private record AquaBarrierState(ResourceKey<Level> dimension, double multiplier, long startTick, long endTick) {}
    private static final Map<UUID, AquaBarrierState> ACTIVE_AQUA_BARRIERS = new HashMap<>();

    // ติดตามม็อบที่ถูกตัดฟองอากาศจากระเบิดวารี (นาน 3 วิ)
    private static final Map<UUID, Long> DROWNED_DEADLINE_TICK = new ConcurrentHashMap<>();
    private static final Map<UUID, Integer> DROWNED_TICK_COUNT = new ConcurrentHashMap<>();

    // เก็บบล็อกน้ำชั่วคราวจากสกิลธาราชำระล้าง
    private record TempWater(ResourceKey<Level> dimension, BlockPos pos, long removeTick) {}
    private static final List<TempWater> TEMP_WATERS = new ArrayList<>();

    // เก็บบล็อกน้ำแข็งชั่วคราวจากสกิล: คุกน้ำแข็ง (Glacial Cage) ละลายใน 3 วิ
    private record TempIceCage(ResourceKey<Level> dimension, List<BlockPos> blocks, long removeTick) {}
    private static final List<TempIceCage> TEMP_ICE_CAGES = new ArrayList<>();

    // เก็บพายุน้ำวนที่กำลังทำงานอยู่ (Maelstrom — ดูดศัตรูเข้ากลางวง 3 วิ แล้วระเบิดคลื่นปิดฉาก)
    private static class ActiveMaelstrom {
        final UUID ownerId;
        final ResourceKey<Level> dimension;
        final Vec3 center;
        final double multiplier;
        final long startTick;
        final long endTick;

        ActiveMaelstrom(UUID ownerId, ResourceKey<Level> dimension, Vec3 center, double multiplier, long startTick, long endTick) {
            this.ownerId = ownerId;
            this.dimension = dimension;
            this.center = center;
            this.multiplier = multiplier;
            this.startTick = startTick;
            this.endTick = endTick;
        }
    }
    private static final List<ActiveMaelstrom> ACTIVE_MAELSTROMS = new ArrayList<>();

    // สกิล Passive คลิกซ้าย: คลื่นดาบวารี/น้ำแข็งแนวตัด (กว้าง 2 บล็อก สูง 1 บล็อก — ปกติ=น้ำ | Shift=น้ำแข็ง)
    private static final long SLASH_WAVE_COOLDOWN_TICKS = 10L;   // คูลดาวน์คลื่นฟาด 0.5 วิ
    private static final float SLASH_WAVE_DAMAGE = 1.5f;         // ดาเมจคลื่นดาบ (ฮิตที่ 2)
    private static final double SLASH_WAVE_SPEED = 1.35;         // ความเร็วคลื่น (บล็อก/tick)
    private static final int SLASH_WAVE_MAX_TICKS = 10;          // ระยะเวลาคลื่น (~13.5 บล็อก)
    private static final double SLASH_WAVE_HALF_WIDTH = 1.0;     // ครึ่งความกว้าง = 1.0 (รวมกว้าง 2 บล็อก)
    private static final double SLASH_WAVE_HALF_HEIGHT = 0.5;    // ครึ่งความสูง = 0.5 (รวมสูง 1 บล็อก)
    private static class ActiveSlashWave {
        final UUID ownerId;
        final ResourceKey<Level> dimension;
        Vec3 pos;
        final Vec3 forward;
        final Vec3 right;
        final boolean iceMode;
        final double multiplier;
        final long expireTick;
        int ageTicks = 0;
        final Set<UUID> hitTargets = new HashSet<>();

        ActiveSlashWave(UUID ownerId, ResourceKey<Level> dimension, Vec3 startPos,
                        Vec3 forward, Vec3 right, boolean iceMode, double multiplier, long expireTick) {
            this.ownerId = ownerId;
            this.dimension = dimension;
            this.pos = startPos;
            this.forward = forward;
            this.right = right;
            this.iceMode = iceMode;
            this.multiplier = multiplier;
            this.expireTick = expireTick;
        }
    }
    private static final List<ActiveSlashWave> ACTIVE_SLASH_WAVES = new ArrayList<>();
    private static final Map<UUID, Long> SLASH_WAVE_COOLDOWN_UNTIL = new HashMap<>();
    private static final Map<UUID, Boolean> WAS_SWINGING = new HashMap<>();
    private static final Map<UUID, Long> CHILLED_PARTICLE_UNTIL = new HashMap<>();

    public OceanHeartItem(Properties properties) {
        super(properties);
        ServerTickEvents.END_SERVER_TICK.register(OceanHeartItem::onServerTick);
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> ACTIVE_SLASH_WAVES.clear());
    }

    // ยิงคลื่นดาบวารี/น้ำแข็งแนวตัด (Passive คลิกซ้าย: ปกติ=คลื่นน้ำ | Shift=คลื่นน้ำแข็ง)
    private static void tryFireSlashWave(ServerLevel level, Player player) {
        long now = level.getServer().getTickCount();
        long cdUntil = SLASH_WAVE_COOLDOWN_UNTIL.getOrDefault(player.getUUID(), 0L);
        if (cdUntil > now) {
            return;
        }
        SLASH_WAVE_COOLDOWN_UNTIL.put(player.getUUID(), now + SLASH_WAVE_COOLDOWN_TICKS);

        boolean iceMode = player.isShiftKeyDown();
        boolean isWet = player.isInWater() || player.isInWaterOrRain();
        double multiplier = isWet ? 1.0 : 0.85;

        Vec3 forward = player.getLookAngle().normalize();
        Vec3 flatRight = new Vec3(-forward.z, 0.0, forward.x);
        Vec3 right = flatRight.lengthSqr() > 1.0E-4 ? flatRight.normalize() : new Vec3(1.0, 0.0, 0.0);
        Vec3 startPos = player.getEyePosition().subtract(0.0, 0.25, 0.0).add(forward.scale(1.0));

        ACTIVE_SLASH_WAVES.add(new ActiveSlashWave(
            player.getUUID(), level.dimension(), startPos, forward, right, iceMode, multiplier, now + SLASH_WAVE_MAX_TICKS
        ));

        level.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.PLAYERS, 0.9f, 1.25f);
        if (iceMode) {
            level.playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.PLAYER_HURT_FREEZE, SoundSource.PLAYERS, 0.75f, 1.35f);
            level.playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.PLAYER_HURT_FREEZE, SoundSource.PLAYERS, 0.45f, 1.6f);
        } else {
            level.playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.PLAYER_SPLASH, SoundSource.PLAYERS, 0.7f, 1.3f);
        }
    }

    // ลบ Resistance III ทันทีเมื่อหยุดชาร์จ/ปล่อยสกิล
    private static void clearChargeResistance(Player player) {
        MobEffectInstance res = player.getEffect(MobEffects.RESISTANCE);
        if (res != null && res.getAmplifier() >= 2) {
            player.removeEffect(MobEffects.RESISTANCE);
        }
    }

    // คอมโบ Frost Shatter: ระเบิดเกล็ดน้ำแข็งทำโบนัสดาเมจ +4.5D + ฮีลตัวเอง 1 หัวใจ (2.0 HP)
    private static void triggerFrostShatter(ServerLevel serverLevel, Player player, LivingEntity target, double multiplier) {
        float bonusDamage = (float) (4.5 * multiplier);
        target.hurtServer(serverLevel, serverLevel.damageSources().freeze(), bonusDamage);
        target.setTicksFrozen(0);
        target.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 40, 1));
        target.clearFire();
        player.heal(2.0F);

        double tx = target.getX();
        double ty = target.getY() + 0.9;
        double tz = target.getZ();
        serverLevel.sendParticles(ParticleTypes.SNOWFLAKE, tx, ty, tz, 40, 0.65, 0.65, 0.65, 0.16);
        serverLevel.sendParticles(ParticleTypes.GLOW, tx, ty + 0.1, tz, 24, 0.55, 0.55, 0.55, 0.1);
        serverLevel.sendParticles(ParticleTypes.SPLASH, tx, ty, tz, 30, 0.55, 0.5, 0.55, 0.15);
        serverLevel.sendParticles(ParticleTypes.END_ROD, tx, ty + 0.1, tz, 14, 0.35, 0.45, 0.35, 0.12);
        for (int i = 0; i < 16; i++) {
            double angle = (2.0 * Math.PI * i) / 16.0;
            double dx = Math.cos(angle);
            double dz = Math.sin(angle);
            serverLevel.sendParticles(ParticleTypes.SNOWFLAKE, tx + dx * 0.4, ty, tz + dz * 0.4, 0, dx * 0.35, 0.12, dz * 0.35, 1.0);
            if (i % 2 == 0) {
                serverLevel.sendParticles(ParticleTypes.END_ROD, tx + dx * 0.3, ty + 0.15, tz + dz * 0.3, 0, dx * 0.28, 0.18, dz * 0.28, 1.0);
            }
        }
        serverLevel.playSound(null, target.getX(), target.getY(), target.getZ(),
            SoundEvents.PLAYER_HURT_FREEZE, SoundSource.PLAYERS, 1.1f, 1.35f);
        serverLevel.playSound(null, target.getX(), target.getY(), target.getZ(),
            SoundEvents.PLAYER_HURT_FREEZE, SoundSource.PLAYERS, 0.9f, 1.2f);
    }

    private static void onServerTick(MinecraftServer server) {
        long now = server.getTickCount();

        if (now % 100L == 0L && !SLASH_WAVE_COOLDOWN_UNTIL.isEmpty()) {
            SLASH_WAVE_COOLDOWN_UNTIL.entrySet().removeIf(entry -> entry.getValue() <= now);
        }

        // 0.5 อัปเดตคลื่นดาบวารี/น้ำแข็งแนวตัด (Passive คลิกซ้าย — กว้าง 2 สูง 1 บล็อก)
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

                BlockPos centerBlock = BlockPos.containing(wave.pos.x, wave.pos.y, wave.pos.z);
                if (!level.getBlockState(centerBlock).getCollisionShape(level, centerBlock).isEmpty()) {
                    if (wave.iceMode) {
                        level.sendParticles(ParticleTypes.SNOWFLAKE, wave.pos.x, wave.pos.y, wave.pos.z, 12, 0.35, 0.25, 0.35, 0.06);
                        level.sendParticles(ParticleTypes.GLOW, wave.pos.x, wave.pos.y, wave.pos.z, 6, 0.25, 0.2, 0.25, 0.04);
                    } else {
                        level.sendParticles(ParticleTypes.SPLASH, wave.pos.x, wave.pos.y, wave.pos.z, 10, 0.3, 0.2, 0.3, 0.08);
                    }
                    waveIt.remove();
                    continue;
                }

                for (int i = -4; i <= 4; i++) {
                    double t = i / 4.0;
                    double sideOffset = t * SLASH_WAVE_HALF_WIDTH;
                    double curveFwd = (1.0 - t * t) * 0.45;
                    Vec3 pt = wave.pos.add(wave.right.scale(sideOffset)).add(wave.forward.scale(curveFwd));

                    if (wave.iceMode) {
                        level.sendParticles(ParticleTypes.SNOWFLAKE, pt.x, pt.y, pt.z, 3, 0.06, 0.22, 0.06, 0.03);
                        if (Math.abs(i) <= 2) {
                            level.sendParticles(ParticleTypes.GLOW, pt.x, pt.y, pt.z, 1, 0.05, 0.16, 0.05, 0.02);
                        }
                        if (Math.abs(i) % 2 == 0) {
                            level.sendParticles(ParticleTypes.END_ROD, pt.x, pt.y, pt.z, 1, 0.04, 0.14, 0.04, 0.01);
                        }
                    } else {
                        level.sendParticles(ParticleTypes.SPLASH, pt.x, pt.y, pt.z, 3, 0.06, 0.22, 0.06, 0.05);
                        level.sendParticles(ParticleTypes.BUBBLE_POP, pt.x, pt.y, pt.z, 1, 0.05, 0.18, 0.05, 0.02);
                        if (Math.abs(i) <= 2) {
                            level.sendParticles(ParticleTypes.SNOWFLAKE, pt.x, pt.y, pt.z, 1, 0.04, 0.16, 0.04, 0.01);
                        }
                        if (i == 0) {
                            level.sendParticles(ParticleTypes.GLOW, pt.x, pt.y, pt.z, 2, 0.08, 0.15, 0.08, 0.02);
                        }
                    }
                }
                if (wave.ageTicks % 2 == 1) {
                    level.sendParticles(ParticleTypes.SWEEP_ATTACK, wave.pos.x, wave.pos.y, wave.pos.z, 1, 0.0, 0.0, 0.0, 0.0);
                }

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

                        float dmg = (float) (SLASH_WAVE_DAMAGE * wave.multiplier);
                        var src = owner != null ? level.damageSources().playerAttack(owner) : level.damageSources().magic();
                        target.setInvulnerableTime(0);
                        target.hurtServer(level, src, dmg);
                        target.clearFire();

                        if (wave.iceMode) {
                            target.setTicksFrozen(Math.max(target.getTicksFrozen(), 200));
                            target.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 70, 1));
                            CHILLED_PARTICLE_UNTIL.put(target.getUUID(), now + 70L);
                            level.sendParticles(ParticleTypes.SNOWFLAKE, target.getX(), target.getY() + target.getBbHeight() * 0.5, target.getZ(), 24, 0.45, 0.55, 0.45, 0.08);
                            level.sendParticles(ParticleTypes.GLOW, target.getX(), target.getY() + target.getBbHeight() * 0.5, target.getZ(), 10, 0.4, 0.45, 0.4, 0.04);
                            level.playSound(null, target.getX(), target.getY(), target.getZ(),
                                SoundEvents.PLAYER_HURT_FREEZE, SoundSource.PLAYERS, 0.85f, 1.2f);
                        } else {
                            target.setTicksFrozen(Math.max(target.getTicksFrozen(), 100));
                            target.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 40, 0));
                        }
                    }
                }
            }
        }

        // 0.6 พาร์ติเคิลเกล็ดน้ำแข็งวนรอบตัวม็อบที่โดนคลื่นน้ำแข็ง (Shift + คลิกซ้าย)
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

        // 1. ลบบล็อกน้ำต้นน้ำจากธาราชำระล้าง
        if (!TEMP_WATERS.isEmpty()) {
            var waterIt = TEMP_WATERS.iterator();
            while (waterIt.hasNext()) {
                TempWater tw = waterIt.next();
                if (tw.removeTick() <= now) {
                    ServerLevel targetLevel = server.getLevel(tw.dimension());
                    if (targetLevel != null && targetLevel.getBlockState(tw.pos()).is(Blocks.WATER)) {
                        targetLevel.setBlockAndUpdate(tw.pos(), Blocks.AIR.defaultBlockState());
                    }
                    waterIt.remove();
                }
            }
        }

        // 2. ทำลายคุกน้ำแข็ง (Glacial Cage) เมื่อครบ 3 วิ
        if (!TEMP_ICE_CAGES.isEmpty()) {
            var iceIt = TEMP_ICE_CAGES.iterator();
            while (iceIt.hasNext()) {
                TempIceCage cage = iceIt.next();
                if (cage.removeTick() <= now) {
                    ServerLevel targetLevel = server.getLevel(cage.dimension());
                    if (targetLevel != null) {
                        boolean playedSound = false;
                        for (BlockPos pos : cage.blocks()) {
                            if (targetLevel.getBlockState(pos).is(Blocks.PACKED_ICE)) {
                                targetLevel.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
                                targetLevel.sendParticles(ParticleTypes.POOF,
                                    pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5,
                                    4, 0.25, 0.25, 0.25, 0.04);
                                targetLevel.sendParticles(ParticleTypes.SNOWFLAKE,
                                    pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5,
                                    8, 0.3, 0.3, 0.3, 0.07);
                                targetLevel.sendParticles(ParticleTypes.END_ROD,
                                    pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5,
                                    2, 0.2, 0.2, 0.2, 0.05);
                                targetLevel.sendParticles(ParticleTypes.SPLASH,
                                    pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5,
                                    5, 0.25, 0.25, 0.25, 0.06);
                                if (!playedSound) {
                                    targetLevel.playSound(null, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5,
                                        SoundEvents.PLAYER_HURT_FREEZE, SoundSource.BLOCKS, 0.9f, 1.3f);
                                    playedSound = true;
                                }
                            }
                        }
                    }
                    iceIt.remove();
                }
            }
        }

        // 3. อัปเดตพายุน้ำวน (Maelstrom) — ดูดศัตรูเข้ากลางวง + เกลียวน้ำ + ระเบิดปิดฉาก
        if (!ACTIVE_MAELSTROMS.isEmpty()) {
            var vortexIt = ACTIVE_MAELSTROMS.iterator();
            while (vortexIt.hasNext()) {
                ActiveMaelstrom vortex = vortexIt.next();
                ServerLevel level = server.getLevel(vortex.dimension);
                if (level == null) {
                    vortexIt.remove();
                    continue;
                }

                ServerPlayer owner = server.getPlayerList().getPlayer(vortex.ownerId);
                long elapsed = now - vortex.startTick;
                double radius = 8.0 * vortex.multiplier;

                if (now < vortex.endTick) {
                    // วาดเกลียวพายุน้ำวน + เสามหาสมุทรกลางวงทุก 2 ticks
                    if (elapsed % 2 == 0) {
                        double spin = elapsed * 0.38;
                        for (int arm = 0; arm < 4; arm++) {
                            double baseAngle = spin + (Math.PI * 0.5 * arm);
                            for (double r = 1.0; r <= radius; r += 1.25) {
                                double angle = baseAngle + r * 0.38;
                                double px = vortex.center.x + Math.cos(angle) * r;
                                double py = vortex.center.y + 0.25 + (radius - r) * 0.22;
                                double pz = vortex.center.z + Math.sin(angle) * r;
                                level.sendParticles(ParticleTypes.BUBBLE_POP, px, py, pz, 3, 0.15, 0.14, 0.15, 0.04);
                                level.sendParticles(ParticleTypes.SPLASH, px, py, pz, 4, 0.18, 0.15, 0.18, 0.06);
                                if (r < 3.6) {
                                    level.sendParticles(ParticleTypes.GLOW, px, py + 0.2, pz, 1, 0.1, 0.12, 0.1, 0.02);
                                }
                            }
                        }
                        // วงขอบนอกหมุนวน + เสาเกลียวตรงกลาง
                        for (int k = 0; k < 12; k++) {
                            double edgeAngle = -spin * 0.8 + (2.0 * Math.PI * k / 12.0);
                            double ex = vortex.center.x + Math.cos(edgeAngle) * radius;
                            double ez = vortex.center.z + Math.sin(edgeAngle) * radius;
                            level.sendParticles(ParticleTypes.SPLASH, ex, vortex.center.y + 0.35, ez, 2, 0.15, 0.15, 0.15, 0.05);
                            if (k % 2 == 0) {
                                level.sendParticles(ParticleTypes.GLOW_SQUID_INK, ex, vortex.center.y + 0.5, ez, 1, 0.15, 0.15, 0.15, 0.03);
                            }
                        }
                        for (double h = 0.5; h <= 4.0; h += 0.7) {
                            double funnelR = 0.45 + h * 0.25;
                            double fa = spin * 1.6 + h * 1.3;
                            double fx = vortex.center.x + Math.cos(fa) * funnelR;
                            double fz = vortex.center.z + Math.sin(fa) * funnelR;
                            level.sendParticles(ParticleTypes.BUBBLE_POP, fx, vortex.center.y + h, fz, 2, 0.08, 0.08, 0.08, 0.03);
                            if (elapsed >= 36) {
                                level.sendParticles(ParticleTypes.END_ROD, fx, vortex.center.y + h, fz, 1, 0.05, 0.05, 0.05, 0.02);
                            }
                        }
                        level.sendParticles(ParticleTypes.NAUTILUS,
                            vortex.center.x, vortex.center.y + 1.8, vortex.center.z, 14, 1.4, 1.1, 1.4, 0.25);
                        level.sendParticles(ParticleTypes.GLOW_SQUID_INK,
                            vortex.center.x, vortex.center.y + 0.8, vortex.center.z, 10, 1.8, 0.5, 1.8, 0.1);
                    }

                    if (elapsed % 12 == 0) {
                        level.playSound(null, vortex.center.x, vortex.center.y, vortex.center.z,
                            SoundEvents.BUBBLE_COLUMN_WHIRLPOOL_AMBIENT, SoundSource.PLAYERS, 1.1f, 0.9f);
                    }

                    // ดูดศัตรูเข้ากลางวงวน + ตัดอากาศ + Wither II & Slow II ทุก 4 ticks
                    if (elapsed % 4 == 0) {
                        AABB area = AABB.ofSize(vortex.center, radius * 2.0, 7.0, radius * 2.0);
                        List<LivingEntity> targets = level.getEntitiesOfClass(
                            LivingEntity.class, area,
                            e -> e != owner && e.isAlive() && !e.isSpectator()
                                && e.position().distanceToSqr(vortex.center) <= radius * radius
                        );

                        for (LivingEntity target : targets) {
                            Vec3 toCenter = new Vec3(vortex.center.x - target.getX(), 0.0, vortex.center.z - target.getZ());
                            double dist = toCenter.length();
                            if (dist > 0.6) {
                                Vec3 pullDir = toCenter.normalize();
                                Vec3 tangent = new Vec3(-pullDir.z, 0.0, pullDir.x);
                                Vec3 pullVel = pullDir.scale(0.32 * vortex.multiplier).add(tangent.scale(0.22));
                                target.setDeltaMovement(pullVel.x, target.getDeltaMovement().y * 0.5, pullVel.z);
                                target.syncVelocity = true;
                            }
                            target.addEffect(new MobEffectInstance(MobEffects.WITHER, 40, 1));
                            target.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 40, 1));
                            target.setAirSupply(0);
                            target.clearFire();

                            // ช่วงใกล้จบ (วินาทีที่ 2) ยกลอยขึ้นเตรียมระเบิด!
                            if (elapsed == 40) {
                                target.addEffect(new MobEffectInstance(MobEffects.LEVITATION, 16, 1));
                            }
                        }
                    }
                } else {
                    // ระเบิดคลื่นปิดฉากพายุน้ำวน!
                    level.playSound(null, vortex.center.x, vortex.center.y, vortex.center.z,
                        SoundEvents.CONDUIT_ATTACK_TARGET, SoundSource.PLAYERS, 1.4f, 0.85f);
                    level.playSound(null, vortex.center.x, vortex.center.y, vortex.center.z,
                        SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS, 1.1f, 1.1f);
                    level.sendParticles(ParticleTypes.GUST_EMITTER_LARGE,
                        vortex.center.x, vortex.center.y + 1.2, vortex.center.z, 3, 1.0, 0.6, 1.0, 0.0);
                    level.sendParticles(ParticleTypes.NAUTILUS,
                        vortex.center.x, vortex.center.y + 1.8, vortex.center.z, 45, 2.2, 1.4, 2.2, 0.45);
                    level.sendParticles(ParticleTypes.GLOW_SQUID_INK,
                        vortex.center.x, vortex.center.y + 1.0, vortex.center.z, 40, 2.6, 1.0, 2.6, 0.25);
                    level.sendParticles(ParticleTypes.SPLASH,
                        vortex.center.x, vortex.center.y + 1.2, vortex.center.z, 110, 3.0, 1.5, 3.0, 0.28);
                    level.sendParticles(ParticleTypes.GLOW,
                        vortex.center.x, vortex.center.y + 1.4, vortex.center.z, 65, 2.6, 1.2, 2.6, 0.15);
                    for (int i = 0; i < 32; i++) {
                        double angle = (2.0 * Math.PI * i) / 32.0;
                        double dx = Math.cos(angle);
                        double dz = Math.sin(angle);
                        level.sendParticles(ParticleTypes.BUBBLE_POP, vortex.center.x + dx * 1.5, vortex.center.y + 0.8, vortex.center.z + dz * 1.5,
                            0, dx * 0.75, 0.28, dz * 0.75, 1.0);
                        level.sendParticles(ParticleTypes.END_ROD, vortex.center.x + dx * 1.2, vortex.center.y + 1.0, vortex.center.z + dz * 1.2,
                            0, dx * 0.6, 0.35, dz * 0.6, 1.0);
                    }

                    AABB blastArea = AABB.ofSize(vortex.center, radius * 2.0, 8.0, radius * 2.0);
                    List<LivingEntity> victims = level.getEntitiesOfClass(
                        LivingEntity.class, blastArea,
                        e -> e != owner && e.isAlive() && !e.isSpectator()
                            && e.position().distanceToSqr(vortex.center) <= radius * radius
                    );

                    float burstDamage = (float) (6.0 * vortex.multiplier);
                    for (LivingEntity target : victims) {
                        var dmgSource = owner != null
                            ? level.damageSources().playerAttack(owner)
                            : level.damageSources().drown();
                        target.hurtServer(level, dmgSource, burstDamage);
                        target.addEffect(new MobEffectInstance(MobEffects.WITHER, 60, 1));
                        target.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 60, 1));
                        DROWNED_TICK_COUNT.remove(target.getUUID());
                        DROWNED_DEADLINE_TICK.put(target.getUUID(), now + 60);
                    }
                    vortexIt.remove();
                }
            }
        }

        // 3.5 อัปเดตม่านวารีสะท้อน (Aqua Barrier — สะท้อนโปรเจกไทล์ + แช่แข็งศัตรูประชิดรอบตัว 3 วิ)
        if (!ACTIVE_AQUA_BARRIERS.isEmpty()) {
            var barrierIt = ACTIVE_AQUA_BARRIERS.entrySet().iterator();
            while (barrierIt.hasNext()) {
                var entry = barrierIt.next();
                AquaBarrierState barrier = entry.getValue();
                ServerPlayer owner = server.getPlayerList().getPlayer(entry.getKey());
                if (owner == null || !owner.isAlive() || owner.isSpectator()
                    || !owner.level().dimension().equals(barrier.dimension())) {
                    barrierIt.remove();
                    continue;
                }
                ServerLevel level = (ServerLevel) owner.level();
                long elapsed = now - barrier.startTick();
                double radius = 3.0 * barrier.multiplier();

                if (now >= barrier.endTick()) {
                    level.playSound(null, owner.getX(), owner.getY(), owner.getZ(),
                        SoundEvents.GENERIC_SPLASH, SoundSource.PLAYERS, 0.9f, 1.35f);
                    level.sendParticles(ParticleTypes.BUBBLE_POP, owner.getX(), owner.getY() + 1.0, owner.getZ(),
                        32, 1.5, 1.0, 1.5, 0.12);
                    level.sendParticles(ParticleTypes.SPLASH, owner.getX(), owner.getY() + 1.0, owner.getZ(),
                        40, 1.6, 1.0, 1.6, 0.14);
                    level.sendParticles(ParticleTypes.SNOWFLAKE, owner.getX(), owner.getY() + 1.1, owner.getZ(),
                        20, 1.4, 0.9, 1.4, 0.08);
                    barrierIt.remove();
                    continue;
                }

                // วาดม่านน้ำทรงโดม 3 มิติ (ฐาน + คลื่นกลาง + ยอดโดม) หมุนรอบตัวทุก 2 ticks
                if (elapsed % 2 == 0) {
                    double spin = elapsed * 0.30;
                    // วงฐาน + วงกลาง
                    int ringPoints = 18;
                    for (int i = 0; i < ringPoints; i++) {
                        double angle = spin + (2.0 * Math.PI * i / ringPoints);
                        double baseR = 2.4;
                        double bx = owner.getX() + Math.cos(angle) * baseR;
                        double bz = owner.getZ() + Math.sin(angle) * baseR;
                        level.sendParticles(ParticleTypes.SPLASH, bx, owner.getY() + 0.35, bz, 2, 0.08, 0.08, 0.08, 0.03);

                        double midAngle = -spin * 0.8 + (2.0 * Math.PI * i / ringPoints);
                        double midR = 2.25;
                        double mx = owner.getX() + Math.cos(midAngle) * midR;
                        double my = owner.getY() + 1.2 + Math.sin(midAngle * 3.0 + spin) * 0.35;
                        double mz = owner.getZ() + Math.sin(midAngle) * midR;
                        level.sendParticles(ParticleTypes.BUBBLE_POP, mx, my, mz, 2, 0.06, 0.06, 0.06, 0.02);
                        if (i % 2 == 0) {
                            level.sendParticles(ParticleTypes.GLOW, mx, my + 0.15, mz, 1, 0.05, 0.05, 0.05, 0.01);
                        }
                        if (i % 3 == 0) {
                            level.sendParticles(ParticleTypes.SNOWFLAKE, mx, my, mz, 1, 0.06, 0.06, 0.06, 0.02);
                        }
                    }
                    // วงยอดโดมเหนือหัว
                    for (int i = 0; i < 8; i++) {
                        double topAngle = spin * 1.3 + (2.0 * Math.PI * i / 8.0);
                        double tx = owner.getX() + Math.cos(topAngle) * 1.15;
                        double tz = owner.getZ() + Math.sin(topAngle) * 1.15;
                        level.sendParticles(ParticleTypes.END_ROD, tx, owner.getY() + 2.35, tz, 1, 0.04, 0.04, 0.04, 0.01);
                        level.sendParticles(ParticleTypes.SPLASH, tx, owner.getY() + 2.25, tz, 1, 0.06, 0.06, 0.06, 0.02);
                    }
                }
                if (elapsed % 15 == 0) {
                    level.playSound(null, owner.getX(), owner.getY(), owner.getZ(),
                        SoundEvents.BUBBLE_COLUMN_WHIRLPOOL_AMBIENT, SoundSource.PLAYERS, 0.7f, 1.25f);
                }

                // ปัดสะท้อนลูกธนูและโปรเจกไทล์ที่พุ่งเข้ามาให้เด้งกลับ
                AABB projArea = owner.getBoundingBox().inflate(radius);
                List<Projectile> projectiles = level.getEntitiesOfClass(
                    Projectile.class,
                    projArea,
                    proj -> proj.isAlive() && proj.getOwner() != owner && !proj.onGround()
                );
                for (Projectile proj : projectiles) {
                    Vec3 away = proj.position().subtract(owner.getEyePosition());
                    Vec3 reflectDir = away.lengthSqr() > 1.0E-4
                        ? away.normalize()
                        : owner.getLookAngle().normalize();
                    double speed = Math.max(proj.getDeltaMovement().length() * 1.25, 1.45);
                    proj.setOwner(owner);
                    proj.setDeltaMovement(reflectDir.scale(speed));
                    proj.syncVelocity = true;

                    level.playSound(null, proj.getX(), proj.getY(), proj.getZ(),
                        SoundEvents.BUBBLE_COLUMN_UPWARDS_INSIDE, SoundSource.PLAYERS, 1.0f, 1.4f);
                    level.playSound(null, proj.getX(), proj.getY(), proj.getZ(),
                        SoundEvents.PLAYER_HURT_FREEZE, SoundSource.PLAYERS, 0.65f, 1.6f);
                    level.sendParticles(ParticleTypes.GUST, proj.getX(), proj.getY(), proj.getZ(), 2, 0.15, 0.15, 0.15, 0.02);
                    level.sendParticles(ParticleTypes.SPLASH, proj.getX(), proj.getY(), proj.getZ(), 22, 0.35, 0.35, 0.35, 0.16);
                    level.sendParticles(ParticleTypes.GLOW, proj.getX(), proj.getY(), proj.getZ(), 14, 0.3, 0.3, 0.3, 0.08);
                    level.sendParticles(ParticleTypes.END_ROD, proj.getX(), proj.getY(), proj.getZ(), 8, 0.22, 0.22, 0.22, 0.1);
                    level.sendParticles(ParticleTypes.SNOWFLAKE, proj.getX(), proj.getY(), proj.getZ(), 12, 0.3, 0.3, 0.3, 0.08);
                }

                // แช่แข็ง + ดันศัตรูที่เข้ามาประชิดตัวทุก 6 ticks
                if (elapsed % 6 == 0) {
                    AABB meleeArea = owner.getBoundingBox().inflate(radius);
                    List<LivingEntity> nearby = level.getEntitiesOfClass(
                        LivingEntity.class,
                        meleeArea,
                        e -> e != owner && e.isAlive() && !e.isSpectator() && e.distanceTo(owner) <= radius
                    );
                    float chillDamage = (float) (1.5 * barrier.multiplier());
                    for (LivingEntity target : nearby) {
                        target.hurtServer(level, level.damageSources().freeze(), chillDamage);
                        target.setTicksFrozen(Math.min(target.getTicksFrozen() + 50, 150));
                        target.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 30, 1));
                        target.clearFire();

                        Vec3 away = new Vec3(target.getX() - owner.getX(), 0.0, target.getZ() - owner.getZ());
                        Vec3 dir = away.lengthSqr() > 0.001 ? away.normalize() : owner.getLookAngle();
                        target.setDeltaMovement(dir.x * 0.48, 0.18, dir.z * 0.48);
                        target.syncVelocity = true;

                        level.sendParticles(ParticleTypes.SNOWFLAKE, target.getX(), target.getY() + 0.9, target.getZ(),
                            14, 0.4, 0.45, 0.4, 0.07);
                        level.sendParticles(ParticleTypes.BUBBLE_POP, target.getX(), target.getY() + 0.8, target.getZ(),
                            8, 0.35, 0.35, 0.35, 0.06);
                        level.sendParticles(ParticleTypes.GLOW, target.getX(), target.getY() + 1.0, target.getZ(),
                            6, 0.3, 0.3, 0.3, 0.04);
                    }
                }
            }
        }

        // 4. สถานะตัดอากาศ 3 วิ
        if (DROWNED_DEADLINE_TICK.isEmpty()) {
            return;
        }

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
                level.sendParticles(ParticleTypes.BUBBLE, living.getX(), living.getY() + 0.1, living.getZ(), 3, 0.25, 0.2, 0.25, 0.02);
            }
        }
    }

    // ==========================================
    // Passive โจมตีปกติ: ลอบฟันจากหมอก (Ambush Crit) + คอมโบ 3 ฮิต เยือกแข็งแตกสลาย (Frost Shatter)
    // ==========================================
    @Override
    public void hurtEnemy(ItemStack stack, LivingEntity target, LivingEntity attacker) {
        super.hurtEnemy(stack, target, attacker);

        if (!(attacker instanceof Player player) || !(attacker.level() instanceof ServerLevel serverLevel)) {
            return;
        }
        if (!ElementalFormManager.isTransformedAs(player, ElementalForm.WATER)) {
            return;
        }

        tryFireSlashWave(serverLevel, player);
        boolean isWet = player.isInWater() || player.isInWaterOrRain();
        double multiplier = isWet ? 1.0 : 0.85;

        // 1. โบนัสลอบสังหารจากหมอกวารี (Ambush Crit +5.0D + Slow III + แช่แข็ง)
        if (player.hasEffect(MobEffects.INVISIBILITY)) {
            player.removeEffect(MobEffects.INVISIBILITY);
            float ambushDamage = (float) (5.0 * multiplier);
            target.hurtServer(serverLevel, serverLevel.damageSources().playerAttack(player), ambushDamage);
            target.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 40, 2)); // Slow III 2 วิ
            target.setTicksFrozen(Math.max(target.getTicksFrozen(), 120));
            target.clearFire();

            serverLevel.sendParticles(ParticleTypes.CRIT, target.getX(), target.getY() + 1.0, target.getZ(), 28, 0.5, 0.55, 0.5, 0.25);
            serverLevel.sendParticles(ParticleTypes.SNOWFLAKE, target.getX(), target.getY() + 0.9, target.getZ(), 32, 0.55, 0.55, 0.55, 0.14);
            serverLevel.sendParticles(ParticleTypes.SPLASH, target.getX(), target.getY() + 0.8, target.getZ(), 30, 0.5, 0.5, 0.5, 0.15);
            serverLevel.sendParticles(ParticleTypes.CLOUD, target.getX(), target.getY() + 0.9, target.getZ(), 14, 0.5, 0.4, 0.5, 0.06);
            serverLevel.sendParticles(ParticleTypes.END_ROD, target.getX(), target.getY() + 1.1, target.getZ(), 12, 0.35, 0.45, 0.35, 0.12);
            serverLevel.playSound(null, target.getX(), target.getY(), target.getZ(),
                SoundEvents.TRIDENT_HIT, SoundSource.PLAYERS, 1.2f, 1.25f);
            serverLevel.playSound(null, target.getX(), target.getY(), target.getZ(),
                SoundEvents.PLAYER_HURT_FREEZE, SoundSource.PLAYERS, 1.0f, 1.15f);
            return;
        }

        // 2. คอมโบเยือกแข็งแตกสลาย (Frost Shatter): ฮิตที่ 3 หรือฟันศัตรูที่โดนแช่แข็งอยู่แล้ว
        int hitCount = HIT_COMBO_COUNT.getOrDefault(player.getUUID(), 0) + 1;
        if (target.getTicksFrozen() >= 100 || hitCount >= 3) {
            HIT_COMBO_COUNT.put(player.getUUID(), 0);
            triggerFrostShatter(serverLevel, player, target, multiplier);
        } else {
            HIT_COMBO_COUNT.put(player.getUUID(), hitCount);
            target.setTicksFrozen(Math.min(target.getTicksFrozen() + 65, 160));
            target.clearFire();
            serverLevel.sendParticles(ParticleTypes.SNOWFLAKE, target.getX(), target.getY() + 0.9, target.getZ(), 14, 0.4, 0.4, 0.4, 0.06);
            serverLevel.sendParticles(ParticleTypes.BUBBLE_POP, target.getX(), target.getY() + 0.8, target.getZ(), 10, 0.35, 0.35, 0.35, 0.05);
            serverLevel.sendParticles(ParticleTypes.SPLASH, target.getX(), target.getY() + 0.8, target.getZ(), 12, 0.35, 0.35, 0.35, 0.08);
            serverLevel.sendParticles(ParticleTypes.GLOW, target.getX(), target.getY() + 1.0, target.getZ(), 5, 0.3, 0.3, 0.3, 0.04);
        }
    }

    // ==========================================
    // Tooltip คำอธิบายสกิล
    // ==========================================
    @SuppressWarnings("deprecation")
    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, TooltipDisplay displayComponent, Consumer<Component> textConsumer, TooltipFlag flag) {
        textConsumer.accept(Component.literal("✦ ธาตุน้ำ (Water Element)").withStyle(ChatFormatting.BLUE, ChatFormatting.BOLD));
        textConsumer.accept(Component.literal("• Passive ในน้ำ/ฝน: Regen I, Dolphin II, Water Breathing, Strength II (ขณะชาร์จได้ Resistance III)").withStyle(ChatFormatting.GRAY));
        textConsumer.accept(Component.literal("• Passive บนบก: Frost Walker I (กด Shift เพื่อลงน้ำ, พลังสกิลลดลง 15% เมื่อตัวแห้ง)").withStyle(ChatFormatting.GRAY));
        textConsumer.accept(Component.literal("• คลิกซ้าย (Passive คลื่นดาบวารี/น้ำแข็งแนวตัด 2x1): ปกติ=คลื่นน้ำ | Shift=คลื่นน้ำแข็ง (หนาวเย็น+Slow II+เกล็ดน้ำแข็ง)").withStyle(ChatFormatting.AQUA));
        textConsumer.accept(Component.literal("• คอมโบ Frost Shatter: ฟันฮิตที่ 3 / ฟันศัตรูแช่แข็ง -> โบนัส +4.5D + ฮีล 1 หัวใจ (ลอบฟันตอนล่องหน +5.0D + Slow III!)").withStyle(ChatFormatting.YELLOW));
        textConsumer.accept(Component.literal(""));
        textConsumer.accept(Component.literal("• คลิกขวา (บนพื้น): หมอกวารี ล่องหน + Speed II 3 วิ / ก้มหน้าลงพื้น: น้ำพุแรงดันสูง ดีดตัว + แช่แข็ง").withStyle(ChatFormatting.AQUA));
        textConsumer.accept(Component.literal("• คลิกขวา (กลางอากาศ): สึนามิดิ่งสมุทร พุ่งหมุนกระแทกพื้น 6.5-9D + แช่แข็ง + ตัดอากาศ (CD 2 วิ)").withStyle(ChatFormatting.BLUE));
        textConsumer.accept(Component.literal("• ในน้ำ/ฝน + วิ่ง/ว่ายน้ำ + คลิกขวา: Riptide Dash ดาเมจ 5.0D (CD 1.25 วิ)").withStyle(ChatFormatting.AQUA));
        textConsumer.accept(Component.literal("• กดค้าง 2.5 วิ: ระเบิดวารีรอบตัว 8 บล็อก 8.0D + กระเด็น + Slow II/Wither II/ตัดอากาศ 3 วิ (CD 3 วิ)").withStyle(ChatFormatting.BLUE));
        textConsumer.accept(Component.literal("• ย่อ + ก้มหน้า + คลิกขวา: ธาราชำระล้าง ล้างดีบัฟทุกชนิด + ดับไฟ + ฮีล 2 หัวใจ + ผลักศัตรู (CD 5 วิ)").withStyle(ChatFormatting.GREEN));
        textConsumer.accept(Component.literal("• ย่อ + คลิกขวาปล่อยไว: เล็งศัตรู -> คุกน้ำแข็ง 3 วิ / ไม่เล็งเป้า -> ม่านวารีสะท้อน 3 วิ (เกราะน้ำ + สะท้อนโปรเจกไทล์ + แช่แข็งประชิด, CD 5 วิ)").withStyle(ChatFormatting.AQUA));
        textConsumer.accept(Component.literal("• ย่อ + คลิกขวาค้าง (3 วิ): พายุน้ำวน (Maelstrom) ดูดศัตรู 8 บล็อก 3 วิ + ตัดอากาศ + ระเบิดปิดฉาก 6.0D (CD 5 วิ)").withStyle(ChatFormatting.DARK_PURPLE));
    }

    // ==========================================
    // UI: ระบบหลอดชาร์จใต้ไอเทม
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
            return LIVE_CHARGE_BAR_COLOR.getOrDefault(getChargeKey(stack), COLOR_SONIC_FULL);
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
    // แอนิเมชันและ Passive Skills
    // ==========================================
    @Override
    public ItemUseAnimation getUseAnimation(ItemStack stack) {
        return ItemUseAnimation.SPEAR;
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

        if (!ElementalFormManager.isTransformedAs(player, ElementalForm.WATER)) {
            WAS_SWINGING.remove(player.getUUID());
            return;
        }

        boolean isWet = player.isInWater() || player.isInWaterOrRain();
        boolean isHolding = slot == EquipmentSlot.MAINHAND || slot == EquipmentSlot.OFFHAND;

        // ตรวจจับการฟาดคลิกซ้ายกลางอากาศ (ปล่อยคลื่นดาบวารี/น้ำแข็งแนวตัด)
        if (slot == EquipmentSlot.MAINHAND) {
            boolean swingingNow = player.isSwinging();
            boolean wasSwinging = Boolean.TRUE.equals(WAS_SWINGING.put(player.getUUID(), swingingNow));
            if (swingingNow && !wasSwinging && !player.isUsingItem() && !player.isSpectator()) {
                tryFireSlashWave(level, player);
            }
        }

        // ตรวจจับการตกกระทบพื้น/น้ำของสกิล: สึนามิดิ่งสมุทร (Abyssal Dive)
        AbyssalDropState drop = ACTIVE_ABYSSAL_DROPS.get(player.getUUID());
        if (drop != null) {
            player.resetFallDistance();
            double diveSpin = level.getGameTime() * 0.7;
            for (int k = 0; k < 2; k++) {
                double a = diveSpin + k * Math.PI;
                double rx = player.getX() + Math.cos(a) * 0.95;
                double rz = player.getZ() + Math.sin(a) * 0.95;
                level.sendParticles(ParticleTypes.BUBBLE_POP, rx, player.getY() + 0.9, rz, 4, 0.15, 0.2, 0.15, 0.05);
                level.sendParticles(ParticleTypes.SPLASH, rx, player.getY() + 0.8, rz, 5, 0.2, 0.25, 0.2, 0.08);
                level.sendParticles(ParticleTypes.END_ROD, rx, player.getY() + 1.0, rz, 1, 0.06, 0.06, 0.06, 0.02);
            }
            level.sendParticles(ParticleTypes.SNOWFLAKE, player.getX(), player.getY() + 0.8, player.getZ(), 10, 0.45, 0.45, 0.45, 0.06);
            level.sendParticles(ParticleTypes.GLOW, player.getX(), player.getY() + 0.9, player.getZ(), 6, 0.35, 0.35, 0.35, 0.04);

            if (player.onGround() || player.isInWater() || level.getGameTime() >= drop.expireTick()) {
                ACTIVE_ABYSSAL_DROPS.remove(player.getUUID());
                if (player.isAutoSpinAttack()) {
                    player.startAutoSpinAttack(1, 0.0f, ItemStack.EMPTY);
                }
                if (player.onGround() || player.isInWater()) {
                    triggerAbyssalDiveImpact(level, player, drop.startY(), drop.multiplier());
                }
            }
        } else if (isHolding && player.isAutoSpinAttack()) {
            double spinA = level.getGameTime() * 0.65;
            double sx = player.getX() + Math.cos(spinA) * 0.85;
            double sz = player.getZ() + Math.sin(spinA) * 0.85;
            level.sendParticles(ParticleTypes.BUBBLE_POP, player.getX(), player.getY() + 1.0, player.getZ(), 14, 0.45, 0.45, 0.45, 0.1);
            level.sendParticles(ParticleTypes.SPLASH, sx, player.getY() + 1.0, sz, 10, 0.3, 0.3, 0.3, 0.08);
            level.sendParticles(ParticleTypes.GLOW, sx, player.getY() + 1.0, sz, 4, 0.25, 0.25, 0.25, 0.04);
            level.sendParticles(ParticleTypes.END_ROD, player.getX(), player.getY() + 1.0, player.getZ(), 2, 0.2, 0.2, 0.2, 0.03);
        }

        // เดินบนน้ำ (กด Shift เพื่อดำลงน้ำได้)
        if (!isWet && player.onGround() && !player.isShiftKeyDown()) {
            applyFrostWalker(level, player);
        }

        // หมอกละอองน้ำลอยรอบตัวขณะล่องหน (พร่าฟ้าหักเหแสง)
        if (isHolding && player.hasEffect(MobEffects.INVISIBILITY) && level.getGameTime() % 5 == 0) {
            level.sendParticles(ParticleTypes.CLOUD, player.getX(), player.getY() + 0.6, player.getZ(), 2, 0.4, 0.3, 0.4, 0.02);
            level.sendParticles(ParticleTypes.SPLASH, player.getX(), player.getY() + 0.3, player.getZ(), 1, 0.3, 0.15, 0.3, 0.02);
        }

        // ออร่าธาตุน้ำเกลียวคู่หมุนรอบเท้าเมื่อถือดาบ (ปิดตอนล่องหนเพื่อไม่ให้เปิดเผยตำแหน่ง)
        if (isHolding && !player.hasEffect(MobEffects.INVISIBILITY) && level.getGameTime() % 4 == 0) {
            double angle = (level.getGameTime() * 0.28) % (Math.PI * 2.0);
            double ox = Math.cos(angle) * 0.85;
            double oz = Math.sin(angle) * 0.85;
            level.sendParticles(ParticleTypes.GLOW, player.getX() + ox, player.getY() + 0.28, player.getZ() + oz, 2, 0.06, 0.06, 0.06, 0.01);
            level.sendParticles(ParticleTypes.BUBBLE_POP, player.getX() + ox, player.getY() + 0.2, player.getZ() + oz, 2, 0.06, 0.05, 0.06, 0.02);
            level.sendParticles(ParticleTypes.SPLASH, player.getX() - ox, player.getY() + 0.22, player.getZ() - oz, 3, 0.08, 0.06, 0.08, 0.03);
            if (level.getGameTime() % 8 == 0) {
                level.sendParticles(ParticleTypes.SNOWFLAKE, player.getX() - ox, player.getY() + 0.35, player.getZ() - oz, 1, 0.05, 0.05, 0.05, 0.01);
            }
        }

        if (level.getGameTime() % 5 != 0) {
            return;
        }

        if (isWet) {
            MobEffectInstance regen = player.getEffect(MobEffects.REGENERATION);
            if (regen == null || regen.getDuration() < 55) {
                player.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 100, 0, true, false, true));
            }
            player.addEffect(new MobEffectInstance(MobEffects.DOLPHINS_GRACE, 60, 1, true, false, true));
            player.addEffect(new MobEffectInstance(MobEffects.WATER_BREATHING, 60, 0, true, false, true));
            player.addEffect(new MobEffectInstance(MobEffects.STRENGTH, 60, 1, true, false, true));
            player.addEffect(new MobEffectInstance(MobEffects.SPEED, 60, 1, true, false, true));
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

    // ==========================================
    // เริ่มกดใช้ & ระหว่างกดชาร์จ
    // ==========================================
    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        if (!ElementalFormManager.isTransformedAs(player, ElementalForm.WATER)) {
            return InteractionResult.PASS;
        }
        ItemStack stack = player.getItemInHand(hand);

        // สกิล 4 (อัปเกรด): ย่อ + ก้มหน้า (>= 45 องศา) + คลิกขวา -> ธาราชำระล้าง + ฮีล 2 หัวใจ + ผลักศัตรู
        if (player.isShiftKeyDown() && player.getXRot() >= 45.0F) {
            if (level instanceof ServerLevel serverLevel) {
                castSacredCleanse(serverLevel, player, stack);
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

        player.startUsingItem(hand);
        return InteractionResult.CONSUME;
    }

    @Override
    public void onUseTick(Level level, LivingEntity entity, ItemStack stack, int remainingUseDuration) {
        if (!(entity instanceof Player player)) {
            return;
        }
        if (!ElementalFormManager.isTransformedAs(player, ElementalForm.WATER)) {
            clearLiveCharge(stack);
            return;
        }

        int usedTicks = getUseDuration(stack, entity) - remainingUseDuration;
        Map<UUID, Long> lockMap = level.isClientSide() ? HOLD_LOCK_CLIENT : HOLD_LOCK_SERVER;
        boolean isWet = player.isInWater() || player.isInWaterOrRain();
        double multiplier = isWet ? 1.0 : 0.85;

        // ระหว่างชาร์จ -> ได้รับ Resistance III (amplifier 2)
        if (!level.isClientSide()) {
            player.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, 12, 2, true, false, true));
        }
        if (level instanceof ServerLevel chantSl && usedTicks >= 4 && usedTicks % 2 == 0) {
            ElementalVfx.playChantCircle(chantSl, player, ElementalVfx.Theme.WATER, usedTicks);
        }

        if (player.isShiftKeyDown()) {
            // สกิล 1: ย่อ + คลิกขวาค้าง 3 วิ (60 ticks) -> พายุน้ำวน (Maelstrom)
            if (usedTicks >= 5 && usedTicks < 60) {
                float ratio = usedTicks / 60.0F;
                setLiveCharge(stack, ratio, lerpColor(COLOR_TOXIC_START, COLOR_TOXIC_FULL, ratio));
            }

            if (level instanceof ServerLevel serverLevel && usedTicks >= 6 && usedTicks < 60 && usedTicks % 4 == 0) {
                float ratio = usedTicks / 60.0F;
                double chargeR = 1.0 + ratio * 1.4;
                double spin = usedTicks * 0.45;
                for (int i = 0; i < 6; i++) {
                    double a = spin + (2.0 * Math.PI * i / 6.0);
                    double px = player.getX() + Math.cos(a) * chargeR;
                    double py = player.getY() + 0.3 + ratio * 1.3;
                    double pz = player.getZ() + Math.sin(a) * chargeR;
                    serverLevel.sendParticles(ParticleTypes.BUBBLE_POP, px, py, pz, 2, 0.08, 0.08, 0.08, 0.03);
                    serverLevel.sendParticles(ParticleTypes.SPLASH, px, py - 0.15, pz, 2, 0.1, 0.1, 0.1, 0.04);
                }
                serverLevel.sendParticles(ParticleTypes.NAUTILUS, player.getX(), player.getY() + 1.3, player.getZ(), 8, 0.9, 0.6, 0.9, 0.16);
                serverLevel.sendParticles(ParticleTypes.GLOW_SQUID_INK, player.getX(), player.getY() + 0.8, player.getZ(), 5, 0.9, 0.4, 0.9, 0.08);
                if (usedTicks % 8 == 0) {
                    serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
                        SoundEvents.BUBBLE_COLUMN_WHIRLPOOL_AMBIENT, SoundSource.PLAYERS, 0.55f, 1.0f + ratio * 0.45f);
                }
            }

            if (usedTicks >= 60) {
                if (level instanceof ServerLevel serverLevel) {
                    clearChargeResistance(player);
                    castMaelstrom(serverLevel, player, stack, multiplier);
                }
                clearLiveCharge(stack);
                lockMap.put(player.getUUID(), level.getGameTime());
                player.stopUsingItem();
            }
        } else {
            // สกิลชาร์จ: คลิกขวาค้าง 2.5 วิ (50 ticks) -> ระเบิดวารีรอบตัว 8 บล็อก
            if (usedTicks >= 5 && usedTicks < 50) {
                float ratio = usedTicks / 50.0F;
                setLiveCharge(stack, ratio, lerpColor(COLOR_SONIC_EMPTY, COLOR_SONIC_FULL, ratio));
            }

            if (level instanceof ServerLevel serverLevel && usedTicks >= 6 && usedTicks < 50) {
                if (usedTicks % 4 == 0) {
                    float ratio = usedTicks / 50.0F;
                    double chargeR = 1.6 - ratio * 0.5;
                    double spin = usedTicks * 0.4;
                    for (int i = 0; i < 8; i++) {
                        double a = spin + (2.0 * Math.PI * i / 8.0);
                        double px = player.getX() + Math.cos(a) * chargeR;
                        double pz = player.getZ() + Math.sin(a) * chargeR;
                        serverLevel.sendParticles(ParticleTypes.BUBBLE_POP, px, player.getY() + 0.85, pz, 2, 0.08, 0.1, 0.08, 0.03);
                        serverLevel.sendParticles(ParticleTypes.GLOW, px, player.getY() + 1.0, pz, 1, 0.06, 0.08, 0.06, 0.02);
                    }
                    if (ratio >= 0.7F) {
                        serverLevel.sendParticles(ParticleTypes.END_ROD, player.getX(), player.getY() + 1.1, player.getZ(), 4, 0.6, 0.5, 0.6, 0.05);
                    }
                }
                if (usedTicks % 10 == 0) {
                    serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
                        SoundEvents.BUBBLE_COLUMN_UPWARDS_INSIDE, SoundSource.PLAYERS, 0.35f, 0.8f + (usedTicks / 50.0f) * 0.6f);
                }
            }

            if (usedTicks >= 50) {
                if (level instanceof ServerLevel serverLevel) {
                    clearChargeResistance(player);
                    castTidalBlast(serverLevel, player, stack, multiplier);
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

        if (!ElementalFormManager.isTransformedAs(player, ElementalForm.WATER)) {
            return false;
        }

        int usedTicks = getUseDuration(stack, entity) - timeLeft;
        boolean isWet = player.isInWater() || player.isInWaterOrRain();
        double multiplier = isWet ? 1.0 : 0.85;

        if (player.isShiftKeyDown()) {
            if (usedTicks < 8) {
                // ย่อ + คลิกขวาปล่อยไว: เล็งศัตรู -> คุกน้ำแข็ง / ไม่เล็งโดนเป้า -> ม่านวารีสะท้อน 3 วิ
                if (castGlacialCage(serverLevel, player, stack, multiplier)) {
                    return true;
                }
                return castAquaBarrier(serverLevel, player, stack, multiplier);
            }
        } else {
            if (usedTicks < 8) {
                if (player.isInWaterOrRain() && (player.isSwimming() || player.isSprinting())) {
                    return castRiptideDash(serverLevel, player, stack, multiplier);
                }

                // กลางอากาศ + คลิกขวาปล่อยไว -> สึนามิดิ่งสมุทร (Abyssal Dive)
                if (!player.onGround()) {
                    return startAbyssalDive(serverLevel, player, stack, multiplier);
                }

                // บนพื้น + ก้มหน้าลงพื้น (>= 35°) -> น้ำพุแรงดันสูง (Geyser Launch)
                Vec3 eyePos = player.getEyePosition();
                Vec3 lookVec = player.getLookAngle().normalize();
                BlockHitResult blockHit = serverLevel.clip(new ClipContext(
                    eyePos, eyePos.add(lookVec.scale(4.5)),
                    ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player
                ));
                if (player.getXRot() >= 35.0F && blockHit.getType() == HitResult.Type.BLOCK) {
                    return castGeyserLaunch(serverLevel, player, stack, blockHit.getLocation(), lookVec, multiplier);
                }

                return castMistVeil(serverLevel, player, stack);
            }
        }

        return false;
    }

    // ==================== สกิลใหม่: บนพื้น + ก้มหน้าลงพื้น -> น้ำพุแรงดันสูง (Geyser Launch) ====================
    private boolean castGeyserLaunch(ServerLevel serverLevel, Player player, ItemStack stack, Vec3 hitPos, Vec3 lookVec, double multiplier) {
        SkillAnimManager.play(player, SkillAnim.LEAP_LAUNCH);
        ElementalVfx.playLaunchRing(serverLevel, player, ElementalVfx.Theme.WATER);
        Vec3 opposite = lookVec.scale(-1.0);
        double horizontalBoost = 1.45 * multiplier;
        double verticalBoost = 1.65 * multiplier;

        player.setDeltaMovement(opposite.x * horizontalBoost, verticalBoost, opposite.z * horizontalBoost);
        player.syncVelocity = true;
        player.resetFallDistance();

        serverLevel.sendParticles(ParticleTypes.GUST_EMITTER_LARGE, hitPos.x, hitPos.y + 0.6, hitPos.z, 1, 0.0, 0.0, 0.0, 0.0);
        // เสาม่านน้ำพุพุ่งสูงขึ้นฟ้า 4.5 บล็อก
        for (double h = 0.2; h <= 4.5; h += 0.45) {
            double colR = 0.5 + (h / 4.5) * 0.75;
            for (int i = 0; i < 8; i++) {
                double angle = (2.0 * Math.PI * i / 8.0) + h * 0.7;
                double px = hitPos.x + Math.cos(angle) * colR;
                double pz = hitPos.z + Math.sin(angle) * colR;
                serverLevel.sendParticles(ParticleTypes.SPLASH, px, hitPos.y + h, pz, 3, 0.12, 0.15, 0.12, 0.12);
                serverLevel.sendParticles(ParticleTypes.BUBBLE_POP, px, hitPos.y + h, pz, 2, 0.1, 0.1, 0.1, 0.08);
            }
            serverLevel.sendParticles(ParticleTypes.END_ROD, hitPos.x, hitPos.y + h, hitPos.z, 2, 0.25, 0.1, 0.25, 0.06);
        }
        // วงคลื่นน้ำแข็งระเบิดรอบฐานน้ำพุ
        for (int i = 0; i < 24; i++) {
            double angle = (2.0 * Math.PI * i) / 24.0;
            double dx = Math.cos(angle);
            double dz = Math.sin(angle);
            serverLevel.sendParticles(ParticleTypes.SNOWFLAKE, hitPos.x + dx * 0.8, hitPos.y + 0.4, hitPos.z + dz * 0.8,
                0, dx * 0.45, 0.18, dz * 0.45, 1.0);
            serverLevel.sendParticles(ParticleTypes.GLOW, hitPos.x + dx * 1.1, hitPos.y + 0.5, hitPos.z + dz * 1.1,
                0, dx * 0.35, 0.22, dz * 0.35, 1.0);
        }

        serverLevel.playSound(null, hitPos.x, hitPos.y, hitPos.z,
            SoundEvents.GENERIC_SPLASH, SoundSource.PLAYERS, 1.4f, 0.9f);
        serverLevel.playSound(null, hitPos.x, hitPos.y, hitPos.z,
            SoundEvents.TRIDENT_RIPTIDE_1.value(), SoundSource.PLAYERS, 1.1f, 1.15f);
        serverLevel.playSound(null, hitPos.x, hitPos.y, hitPos.z,
            SoundEvents.BUBBLE_COLUMN_UPWARDS_INSIDE, SoundSource.PLAYERS, 1.1f, 1.2f);

        double radius = 3.2 * multiplier;
        float damage = (float) (4.0 * multiplier);
        AABB area = new AABB(
            hitPos.x - radius, hitPos.y - 1.5, hitPos.z - radius,
            hitPos.x + radius, hitPos.y + 2.5, hitPos.z + radius
        );
        List<LivingEntity> targets = serverLevel.getEntitiesOfClass(
            LivingEntity.class, area,
            target -> target != player && target.isAlive()
        );
        for (LivingEntity target : targets) {
            target.hurtServer(serverLevel, serverLevel.damageSources().freeze(), damage);
            target.setTicksFrozen(Math.max(target.getTicksFrozen(), 110));
            target.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 40, 1));
            target.clearFire();

            Vec3 away = new Vec3(target.getX() - hitPos.x, 0.0, target.getZ() - hitPos.z);
            Vec3 dir = away.lengthSqr() > 0.01 ? away.normalize() : Vec3.ZERO;
            target.setDeltaMovement(dir.x * 0.7, 0.55, dir.z * 0.7);
            target.syncVelocity = true;
        }

        // คูลดาวน์สั้น (0.7 วิ) เพื่อให้ต่อคอมโบสึนามิดิ่งสมุทรกลางอากาศได้ทันที
        player.getCooldowns().addCooldown(stack, 14);
        return true;
    }

    // ==================== สกิลใหม่: กลางอากาศ + คลิกขวา -> สึนามิดิ่งสมุทร (Abyssal Dive) ====================
    private boolean startAbyssalDive(ServerLevel serverLevel, Player player, ItemStack stack, double multiplier) {
        SkillAnimManager.play(player, SkillAnim.DIVE_HOLD);
        ElementalVfx.playDiveStart(serverLevel, player, ElementalVfx.Theme.WATER);
        Vec3 look = player.getLookAngle().normalize();
        double diveY = Math.min(look.y, -0.68);
        Vec3 diveDir = new Vec3(look.x, diveY, look.z).normalize();

        player.setDeltaMovement(diveDir.scale(1.95));
        player.syncVelocity = true;
        player.resetFallDistance();
        player.startAutoSpinAttack(45, 0.0f, stack);

        ACTIVE_ABYSSAL_DROPS.put(player.getUUID(), new AbyssalDropState(
            player.getY(), multiplier, serverLevel.getGameTime() + 45
        ));

        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.TRIDENT_RIPTIDE_1.value(), SoundSource.PLAYERS, 1.2f, 0.85f);

        player.getCooldowns().addCooldown(stack, 30); // CD 2 วิ
        return true;
    }

    private void triggerAbyssalDiveImpact(ServerLevel serverLevel, Player player, double startY, double multiplier) {
        SkillAnimManager.play(player, SkillAnim.SLAM_IMPACT);
        ElementalVfx.playSlamMandala(serverLevel, player.position(), ElementalVfx.Theme.WATER, 4.8);
        double dropHeight = Math.max(0.0, startY - player.getY());
        double heightRatio = Math.clamp(dropHeight / 12.0, 0.0, 1.0);
        float damage = (float) ((6.5 + heightRatio * 2.5) * multiplier); // 6.5D - 9.0D
        double radius = 6.5 * multiplier;
        int effectTicks = (int) Math.round(60 * multiplier);

        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.GENERIC_SPLASH, SoundSource.PLAYERS, 1.6f, 0.8f);
        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.CONDUIT_ATTACK_TARGET, SoundSource.PLAYERS, 1.3f, 0.95f);
        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.PLAYER_HURT_FREEZE, SoundSource.PLAYERS, 1.1f, 1.2f);

        serverLevel.sendParticles(ParticleTypes.GUST_EMITTER_LARGE, player.getX(), player.getY() + 0.8, player.getZ(), 2, 0.6, 0.3, 0.6, 0.0);
        serverLevel.sendParticles(ParticleTypes.NAUTILUS, player.getX(), player.getY() + 1.4, player.getZ(), 45, 2.2, 1.2, 2.2, 0.4);
        serverLevel.sendParticles(ParticleTypes.GLOW_SQUID_INK, player.getX(), player.getY() + 0.9, player.getZ(), 32, 2.0, 0.7, 2.0, 0.2);

        // คลื่นสึนามิน้ำแข็ง 3 ชั้น + มงกุฎน้ำพุ่งขึ้นฟ้า
        int points = 36;
        for (int i = 0; i < points; i++) {
            double angle = (2.0 * Math.PI * i) / points;
            double dx = Math.cos(angle);
            double dz = Math.sin(angle);
            // ยอดคลื่นพุ่งกระจายออกจากจุดกระแทก
            serverLevel.sendParticles(ParticleTypes.GLOW, player.getX() + dx * 1.2, player.getY() + 0.7, player.getZ() + dz * 1.2,
                0, dx * 0.7, 0.28, dz * 0.7, 1.0);
            if (i % 2 == 0) {
                serverLevel.sendParticles(ParticleTypes.END_ROD, player.getX() + dx * 1.0, player.getY() + 0.9, player.getZ() + dz * 1.0,
                    0, dx * 0.55, 0.35, dz * 0.55, 1.0);
            }
            for (double r = 1.8; r <= radius; r += 1.6) {
                double px = player.getX() + dx * r;
                double pz = player.getZ() + dz * r;
                double crestY = player.getY() + 0.4 + Math.sin((r / radius) * Math.PI) * 0.9;
                serverLevel.sendParticles(ParticleTypes.SPLASH, px, crestY, pz, 5, 0.28, 0.35, 0.28, 0.16);
                serverLevel.sendParticles(ParticleTypes.SNOWFLAKE, px, crestY + 0.15, pz, 3, 0.22, 0.28, 0.22, 0.08);
                if (i % 2 == 0) {
                    serverLevel.sendParticles(ParticleTypes.BUBBLE_POP, px, crestY + 0.2, pz, 3, 0.2, 0.25, 0.2, 0.08);
                }
            }
        }

        AABB area = player.getBoundingBox().inflate(radius);
        List<LivingEntity> targets = serverLevel.getEntitiesOfClass(
            LivingEntity.class, area,
            target -> target != player && target.isAlive() && target.distanceTo(player) <= radius
        );

        for (LivingEntity target : targets) {
            boolean wasFrozen = target.getTicksFrozen() >= 100;
            target.hurtServer(serverLevel, serverLevel.damageSources().playerAttack(player), damage);
            target.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, effectTicks, 1));
            target.clearFire();

            if (wasFrozen) {
                triggerFrostShatter(serverLevel, player, target, multiplier);
            } else {
                target.setTicksFrozen(140);
            }

            Vec3 away = new Vec3(target.getX() - player.getX(), 0.0, target.getZ() - player.getZ());
            Vec3 dir = away.lengthSqr() > 0.001 ? away.normalize() : player.getLookAngle();
            target.setDeltaMovement(dir.x * 1.0 * multiplier, 0.55, dir.z * 1.0 * multiplier);
            target.syncVelocity = true;

            DROWNED_TICK_COUNT.remove(target.getUUID());
            DROWNED_DEADLINE_TICK.put(target.getUUID(), (long) serverLevel.getServer().getTickCount() + effectTicks);
        }
    }

    // ==================== สกิลใหม่: ย่อ + คลิกขวาปล่อยไว (ไม่เล็งเป้า) -> ม่านวารีสะท้อน (Aqua Barrier) 3 วิ ====================
    private boolean castAquaBarrier(ServerLevel serverLevel, Player player, ItemStack stack, double multiplier) {
        SkillAnimManager.play(player, SkillAnim.WATER_GRACE_SURGE);
        ElementalVfx.playWaterLotusWave(serverLevel, player.position(), 3.2);
        long now = serverLevel.getServer().getTickCount();
        ACTIVE_AQUA_BARRIERS.put(
            player.getUUID(),
            new AquaBarrierState(serverLevel.dimension(), multiplier, now, now + 60)
        );

        // เกราะซับดาเมจ Absorption II (4 หัวใจ) นาน ~3 วิ + ดับไฟบนตัว
        player.addEffect(new MobEffectInstance(MobEffects.ABSORPTION, 65, 1, true, false, true));
        player.clearFire();

        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.CONDUIT_ACTIVATE, SoundSource.PLAYERS, 1.15f, 1.25f);
        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.BUBBLE_COLUMN_UPWARDS_INSIDE, SoundSource.PLAYERS, 1.1f, 1.1f);
        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.GENERIC_SPLASH, SoundSource.PLAYERS, 1.0f, 1.2f);

        serverLevel.sendParticles(ParticleTypes.NAUTILUS, player.getX(), player.getY() + 1.4, player.getZ(), 24, 1.4, 0.9, 1.4, 0.25);
        // ระเบิดเปิดโดมน้ำ 3 ชั้น (ฐาน -> กลาง -> ยอดโดม)
        double[] domeRadii = { 2.4, 2.0, 1.1 };
        double[] domeHeights = { 0.4, 1.35, 2.25 };
        int[] domeCounts = { 28, 22, 12 };
        for (int layer = 0; layer < domeRadii.length; layer++) {
            double r = domeRadii[layer];
            double h = domeHeights[layer];
            int count = domeCounts[layer];
            for (int i = 0; i < count; i++) {
                double angle = (2.0 * Math.PI * i) / count;
                double px = player.getX() + Math.cos(angle) * r;
                double pz = player.getZ() + Math.sin(angle) * r;
                serverLevel.sendParticles(ParticleTypes.SPLASH, px, player.getY() + h, pz, 3, 0.12, 0.15, 0.12, 0.08);
                serverLevel.sendParticles(ParticleTypes.BUBBLE_POP, px, player.getY() + h, pz, 2, 0.1, 0.12, 0.1, 0.05);
                if (i % 2 == 0) {
                    serverLevel.sendParticles(ParticleTypes.GLOW, px, player.getY() + h + 0.1, pz, 2, 0.08, 0.1, 0.08, 0.03);
                    serverLevel.sendParticles(ParticleTypes.END_ROD, px, player.getY() + h, pz, 1, 0.06, 0.08, 0.06, 0.03);
                }
            }
        }

        player.getCooldowns().addCooldown(stack, 45); // CD 5 วิ
        return true;
    }

    // ==================== สกิล 1: พายุน้ำวน (Maelstrom — ดูดศัตรู 8 บล็อก 3 วิ + ตัดอากาศ + ระเบิดปิดฉาก 6.0D) ====================
    private void castMaelstrom(ServerLevel serverLevel, Player player, ItemStack stack, double multiplier) {
        SkillAnimManager.play(player, SkillAnim.WATER_GRACE_SURGE);
        ElementalVfx.playWaterLotusWave(serverLevel, player.position(), 4.2);
        Vec3 look = player.getLookAngle();
        Vec3 horizLook = new Vec3(look.x, 0.0, look.z);
        horizLook = horizLook.lengthSqr() > 1.0E-4 ? horizLook.normalize() : new Vec3(0, 0, 1);

        // เสกพายุน้ำวนด้านหน้าผู้เล่น 5 บล็อก
        Vec3 center = player.position().add(horizLook.scale(5.0 * multiplier));
        long now = serverLevel.getServer().getTickCount();

        ACTIVE_MAELSTROMS.add(new ActiveMaelstrom(
            player.getUUID(), serverLevel.dimension(), center, multiplier, now, now + 60
        ));

        serverLevel.playSound(null, center.x, center.y, center.z,
            SoundEvents.ELDER_GUARDIAN_CURSE, SoundSource.PLAYERS, 0.8f, 1.15f);
        serverLevel.playSound(null, center.x, center.y, center.z,
            SoundEvents.GENERIC_SPLASH, SoundSource.PLAYERS, 1.5f, 0.75f);
        serverLevel.sendParticles(ParticleTypes.GUST_EMITTER_LARGE, center.x, center.y + 1.0, center.z, 2, 0.5, 0.3, 0.5, 0.0);
        serverLevel.sendParticles(ParticleTypes.NAUTILUS, center.x, center.y + 1.6, center.z, 35, 1.8, 1.0, 1.8, 0.35);
        serverLevel.sendParticles(ParticleTypes.GLOW_SQUID_INK, center.x, center.y + 0.8, center.z, 25, 1.6, 0.5, 1.6, 0.15);
        for (int i = 0; i < 24; i++) {
            double angle = (2.0 * Math.PI * i) / 24.0;
            double px = center.x + Math.cos(angle) * 3.5;
            double pz = center.z + Math.sin(angle) * 3.5;
            serverLevel.sendParticles(ParticleTypes.SPLASH, px, center.y + 0.5, pz, 4, 0.2, 0.25, 0.2, 0.1);
            serverLevel.sendParticles(ParticleTypes.BUBBLE_POP, px, center.y + 0.6, pz, 3, 0.2, 0.2, 0.2, 0.06);
        }

        player.getCooldowns().addCooldown(stack, 75); // CD 5 วิ
    }

    // ==================== สกิล: คุกน้ำแข็ง (Glacial Cage — ย่อ + คลิกขวาปล่อยไว เล็งศัตรูขังน้ำแข็ง 3 วิ) ====================
    private boolean castGlacialCage(ServerLevel serverLevel, Player player, ItemStack stack, double multiplier) {
        double maxRange = 16.0 * multiplier;
        LivingEntity target = findAimedTarget(serverLevel, player, maxRange);
        if (target == null) {
            return false;
        }

        // วาดลำแสงน้ำแข็งพุ่งจากผู้เล่นไปหาเป้าหมาย
        SkillAnimManager.play(player, SkillAnim.CAST_THRUST);
        ElementalVfx.playForwardArc(serverLevel, player, ElementalVfx.Theme.WATER);
        Vec3 beamStart = player.getEyePosition().subtract(0, 0.2, 0);
        Vec3 beamEnd = target.getBoundingBox().getCenter();
        Vec3 beamDiff = beamEnd.subtract(beamStart);
        double beamDist = beamDiff.length();
        if (beamDist > 0.1) {
            Vec3 beamDir = beamDiff.normalize();
            Vec3 up = Math.abs(beamDir.y) > 0.9 ? new Vec3(1, 0, 0) : new Vec3(0, 1, 0);
            Vec3 right = beamDir.cross(up).normalize();
            Vec3 perpUp = right.cross(beamDir).normalize();
            for (double d = 0.5; d <= beamDist; d += 0.45) {
                Vec3 pt = beamStart.add(beamDir.scale(d));
                double twist = d * 1.4;
                Vec3 offset = right.scale(Math.cos(twist) * 0.35).add(perpUp.scale(Math.sin(twist) * 0.35));
                Vec3 h1 = pt.add(offset);
                Vec3 h2 = pt.subtract(offset);
                serverLevel.sendParticles(ParticleTypes.SNOWFLAKE, pt.x, pt.y, pt.z, 3, 0.08, 0.08, 0.08, 0.02);
                serverLevel.sendParticles(ParticleTypes.END_ROD, h1.x, h1.y, h1.z, 1, 0.03, 0.03, 0.03, 0.01);
                serverLevel.sendParticles(ParticleTypes.GLOW, h2.x, h2.y, h2.z, 2, 0.05, 0.05, 0.05, 0.01);
                serverLevel.sendParticles(ParticleTypes.SPLASH, h2.x, h2.y, h2.z, 1, 0.06, 0.06, 0.06, 0.02);
            }
        }

        // ดาเมจความเย็น + Slow III + แช่แข็ง
        float damage = (float) (3.0 * multiplier);
        target.hurtServer(serverLevel, serverLevel.damageSources().freeze(), damage);
        target.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 60, 2));
        target.setTicksFrozen(140);
        target.clearFire();

        // สร้างกรง PACKED_ICE ล้อมรอบตัวศัตรู (เว้นช่องกลางที่ยืนอยู่) ละลายใน 3 วิ (60 ticks)
        BlockPos center = target.blockPosition();
        List<BlockPos> placedBlocks = new ArrayList<>();

        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (dx == 0 && dz == 0) {
                    continue;
                }
                for (int dy = 0; dy <= 1; dy++) {
                    BlockPos icePos = center.offset(dx, dy, dz);
                    if (serverLevel.getBlockState(icePos).canBeReplaced()) {
                        serverLevel.setBlockAndUpdate(icePos, Blocks.PACKED_ICE.defaultBlockState());
                        placedBlocks.add(icePos.immutable());
                    }
                }
            }
        }
        // ปิดฝาด้านบนหัวกันกระโดดหนี
        BlockPos roofPos = center.above(2);
        if (serverLevel.getBlockState(roofPos).canBeReplaced()) {
            serverLevel.setBlockAndUpdate(roofPos, Blocks.PACKED_ICE.defaultBlockState());
            placedBlocks.add(roofPos.immutable());
        }

        if (!placedBlocks.isEmpty()) {
            TEMP_ICE_CAGES.add(new TempIceCage(
                serverLevel.dimension(), placedBlocks,
                (long) serverLevel.getServer().getTickCount() + 60
            ));
        }

        serverLevel.playSound(null, target.getX(), target.getY(), target.getZ(),
            SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 1.3f, 1.2f);
        serverLevel.playSound(null, target.getX(), target.getY(), target.getZ(),
            SoundEvents.PLAYER_HURT_FREEZE, SoundSource.PLAYERS, 1.0f, 1.1f);
        serverLevel.sendParticles(ParticleTypes.SNOWFLAKE, target.getX(), target.getY() + 1.1, target.getZ(), 65, 1.35, 1.2, 1.35, 0.12);
        serverLevel.sendParticles(ParticleTypes.SPLASH, target.getX(), target.getY() + 0.9, target.getZ(), 38, 1.2, 1.0, 1.2, 0.12);
        serverLevel.sendParticles(ParticleTypes.CLOUD, target.getX(), target.getY() + 1.0, target.getZ(), 20, 1.1, 0.9, 1.1, 0.05);
        for (int i = 0; i < 20; i++) {
            double a = (2.0 * Math.PI * i) / 20.0;
            double cx = target.getX() + Math.cos(a) * 1.75;
            double cz = target.getZ() + Math.sin(a) * 1.75;
            serverLevel.sendParticles(ParticleTypes.END_ROD, cx, target.getY() + 0.5 + (i % 3) * 0.7, cz, 1, 0.05, 0.08, 0.05, 0.02);
            serverLevel.sendParticles(ParticleTypes.GLOW, cx, target.getY() + 1.0, cz, 1, 0.08, 0.2, 0.08, 0.02);
        }

        player.getCooldowns().addCooldown(stack, 70); // CD 3.5 วิ
        return true;
    }

    private LivingEntity findAimedTarget(ServerLevel level, Player player, double maxRange) {
        AABB area = player.getBoundingBox().inflate(maxRange);
        List<LivingEntity> candidates = level.getEntitiesOfClass(
            LivingEntity.class, area,
            e -> e != player && e.isAlive() && !e.isSpectator() && e.distanceTo(player) <= maxRange
        );

        Vec3 eyePos = player.getEyePosition();
        Vec3 lookVec = player.getLookAngle().normalize();
        LivingEntity best = null;
        double bestDot = 0.82; // เล็งใกล้ๆ เป้าหมาย

        for (LivingEntity candidate : candidates) {
            Vec3 toTarget = candidate.getBoundingBox().getCenter().subtract(eyePos).normalize();
            double dot = lookVec.dot(toTarget);
            if (dot > bestDot) {
                bestDot = dot;
                best = candidate;
            }
        }
        return best;
    }

    // ==================== สกิล 2: ในน้ำ/ฝน + วิ่ง/ว่ายน้ำ + คลิกขวา Riptide Dash ดาเมจ 5.0D (CD 1.25 วิ) ====================
    private boolean castRiptideDash(ServerLevel serverLevel, Player player, ItemStack stack, double multiplier) {
        SkillAnimManager.play(player, SkillAnim.DASH_THRUST);
        ElementalVfx.playDashAfterimage(serverLevel, player, ElementalVfx.Theme.WATER);
        Vec3 lookDir = player.getLookAngle().normalize();
        double thrust = 1.25 * multiplier;
        float damage = (float) (5.0 * multiplier);

        Vec3 startPos = player.position().add(0, 1.0, 0);
        Set<LivingEntity> hitTargets = new HashSet<>();

        serverLevel.sendParticles(ParticleTypes.GUST, startPos.x, startPos.y, startPos.z, 2, 0.2, 0.2, 0.2, 0.02);
        Vec3 upVec = Math.abs(lookDir.y) > 0.9 ? new Vec3(1, 0, 0) : new Vec3(0, 1, 0);
        Vec3 rightVec = lookDir.cross(upVec).normalize();
        Vec3 perpVec = rightVec.cross(lookDir).normalize();
        for (double d = 0.4; d <= 3.2 * multiplier; d += 0.4) {
            Vec3 checkPos = startPos.add(lookDir.scale(d));
            double spiralA = d * 2.2;
            Vec3 off = rightVec.scale(Math.cos(spiralA) * 0.65).add(perpVec.scale(Math.sin(spiralA) * 0.65));
            Vec3 s1 = checkPos.add(off);
            Vec3 s2 = checkPos.subtract(off);
            serverLevel.sendParticles(ParticleTypes.BUBBLE_POP, s1.x, s1.y, s1.z, 4, 0.12, 0.12, 0.12, 0.05);
            serverLevel.sendParticles(ParticleTypes.SPLASH, s2.x, s2.y, s2.z, 5, 0.15, 0.15, 0.15, 0.08);
            serverLevel.sendParticles(ParticleTypes.GLOW, s1.x, s1.y, s1.z, 2, 0.08, 0.08, 0.08, 0.03);
            serverLevel.sendParticles(ParticleTypes.END_ROD, checkPos.x, checkPos.y, checkPos.z, 1, 0.08, 0.08, 0.08, 0.02);

            AABB hitBox = new AABB(checkPos.x - 1.0, checkPos.y - 1.0, checkPos.z - 1.0,
                checkPos.x + 1.0, checkPos.y + 1.0, checkPos.z + 1.0);
            for (LivingEntity target : serverLevel.getEntitiesOfClass(LivingEntity.class, hitBox, e -> e != player && e.isAlive())) {
                if (hitTargets.add(target)) {
                    target.hurtServer(serverLevel, serverLevel.damageSources().playerAttack(player), damage);
                    target.clearFire();
                }
            }
        }

        player.setDeltaMovement(lookDir.scale(thrust));
        player.syncVelocity = true;
        player.startAutoSpinAttack(10, 0.0f, stack);

        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.TRIDENT_RIPTIDE_1.value(), SoundSource.PLAYERS, 1.0f, 1.1f);

        player.getCooldowns().addCooldown(stack, 25);
        return true;
    }

    // ==================== สกิลชาร์จ: ระเบิดวารี — กดค้าง 2.5 วิ ระเบิดรอบตัว 8 บล็อก (CD 3 วิ) ====================
    private void castTidalBlast(ServerLevel serverLevel, Player player, ItemStack stack, double multiplier) {
        SkillAnimManager.play(player, SkillAnim.WATER_GRACE_SURGE);
        ElementalVfx.playWaterLotusWave(serverLevel, player.position(), 5.0);
        double radius = 8.0 * multiplier;
        float damage = (float) (8.0 * multiplier);
        int effectTicks = (int) Math.round(60 * multiplier);

        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.GENERIC_SPLASH, SoundSource.PLAYERS, 1.6f, 0.85f);
        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.CONDUIT_ATTACK_TARGET, SoundSource.PLAYERS, 1.2f, 1.1f);
        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.BUBBLE_COLUMN_UPWARDS_INSIDE, SoundSource.PLAYERS, 1.2f, 1.0f);

        serverLevel.sendParticles(ParticleTypes.GUST_EMITTER_LARGE, player.getX(), player.getY() + 1.0, player.getZ(), 3, 0.8, 0.4, 0.8, 0.0);
        serverLevel.sendParticles(ParticleTypes.NAUTILUS, player.getX(), player.getY() + 1.6, player.getZ(), 60, 2.2, 1.2, 2.2, 0.45);
        serverLevel.sendParticles(ParticleTypes.GLOW_SQUID_INK, player.getX(), player.getY() + 0.9, player.getZ(), 45, 2.0, 0.8, 2.0, 0.28);

        int points = 40;
        for (int i = 0; i < points; i++) {
            double angle = 2.0 * Math.PI * i / points;
            double dirX = Math.cos(angle);
            double dirZ = Math.sin(angle);

            serverLevel.sendParticles(ParticleTypes.GLOW, player.getX() + dirX, player.getY() + 0.9, player.getZ() + dirZ,
                0, dirX * 0.75, 0.22, dirZ * 0.75, 1.0);
            serverLevel.sendParticles(ParticleTypes.BUBBLE_POP, player.getX() + dirX * 1.4, player.getY() + 0.7, player.getZ() + dirZ * 1.4,
                0, dirX * 0.85, 0.26, dirZ * 0.85, 1.0);
            if (i % 2 == 0) {
                serverLevel.sendParticles(ParticleTypes.END_ROD, player.getX() + dirX * 1.2, player.getY() + 1.1, player.getZ() + dirZ * 1.2,
                    0, dirX * 0.65, 0.35, dirZ * 0.65, 1.0);
            }

            for (double r = 2.2; r <= radius; r += 1.9) {
                double px = player.getX() + dirX * r;
                double pz = player.getZ() + dirZ * r;
                double waveY = player.getY() + 0.45 + Math.sin((r / radius) * Math.PI) * 1.0;
                serverLevel.sendParticles(ParticleTypes.SPLASH, px, waveY, pz, 5, 0.3, 0.35, 0.3, 0.16);
                if (i % 2 == 0) {
                    serverLevel.sendParticles(ParticleTypes.GLOW, px, waveY + 0.35, pz, 2, 0.2, 0.3, 0.2, 0.06);
                    serverLevel.sendParticles(ParticleTypes.SNOWFLAKE, px, waveY + 0.1, pz, 2, 0.2, 0.2, 0.2, 0.05);
                }
            }
        }

        AABB area = player.getBoundingBox().inflate(radius);
        List<LivingEntity> targets = serverLevel.getEntitiesOfClass(
            LivingEntity.class,
            area,
            target -> target != player && target.isAlive() && target.distanceTo(player) <= radius
        );

        for (LivingEntity target : targets) {
            target.hurtServer(serverLevel, serverLevel.damageSources().playerAttack(player), damage);
            target.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, effectTicks, 1));
            target.addEffect(new MobEffectInstance(MobEffects.WITHER, effectTicks, 1));
            target.clearFire();

            Vec3 away = new Vec3(target.getX() - player.getX(), 0.0, target.getZ() - player.getZ());
            if (away.lengthSqr() < 1.0E-4) {
                away = player.getLookAngle();
            }
            away = away.normalize();
            target.setDeltaMovement(away.x * 1.15 * multiplier, 0.45 * multiplier, away.z * 1.15 * multiplier);
            target.syncVelocity = true;

            DROWNED_TICK_COUNT.remove(target.getUUID());
            DROWNED_DEADLINE_TICK.put(target.getUUID(), (long) serverLevel.getServer().getTickCount() + effectTicks);
        }

        player.getCooldowns().addCooldown(stack, 40);
    }

    // ==================== สกิล 4 (อัปเกรด): ย่อ + ก้มหน้า (>= 45°) + คลิกขวา -> ธาราชำระล้าง + ฮีล 2 หัวใจ + ผลักศัตรู ====================
    private void castSacredCleanse(ServerLevel serverLevel, Player player, ItemStack stack) {
        SkillAnimManager.play(player, SkillAnim.WATER_GRACE_SURGE);
        ElementalVfx.playWaterLotusWave(serverLevel, player.position(), 3.6);
        BlockPos pos = player.blockPosition();

        player.clearFire();
        player.heal(4.0F); // ฮีล 2 หัวใจ
        for (BlockPos checkPos : BlockPos.betweenClosed(pos.offset(-4, -1, -4), pos.offset(4, 2, 4))) {
            if (serverLevel.getBlockState(checkPos).is(Blocks.FIRE) || serverLevel.getBlockState(checkPos).is(Blocks.SOUL_FIRE)) {
                serverLevel.setBlockAndUpdate(checkPos, Blocks.AIR.defaultBlockState());
            }
        }

        // ล้างดีบัฟประเภท HARMFUL ทั้งหมด (รวมถึงจากม็อดอื่น) + Glowing
        List<Holder<MobEffect>> harmfulEffects = new ArrayList<>();
        for (MobEffectInstance inst : player.getActiveEffects()) {
            if (inst.getEffect().value().getCategory() == MobEffectCategory.HARMFUL) {
                harmfulEffects.add(inst.getEffect());
            }
        }
        for (Holder<MobEffect> debuff : harmfulEffects) {
            player.removeEffect(debuff);
        }
        player.removeEffect(MobEffects.GLOWING);

        // ผลักศัตรูประชิดรอบ 4.5 บล็อกออกเบาๆ
        AABB pushArea = player.getBoundingBox().inflate(4.5);
        List<LivingEntity> nearby = serverLevel.getEntitiesOfClass(
            LivingEntity.class, pushArea,
            e -> e != player && e.isAlive() && e.distanceTo(player) <= 4.5
        );
        for (LivingEntity target : nearby) {
            Vec3 away = new Vec3(target.getX() - player.getX(), 0.0, target.getZ() - player.getZ());
            Vec3 dir = away.lengthSqr() > 0.001 ? away.normalize() : player.getLookAngle();
            target.setDeltaMovement(dir.x * 0.85, 0.3, dir.z * 0.85);
            target.syncVelocity = true;
            target.clearFire();
        }

        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.CONDUIT_ACTIVATE, SoundSource.PLAYERS, 1.2f, 1.1f);
        serverLevel.sendParticles(ParticleTypes.NAUTILUS, player.getX(), player.getY() + 1.6, player.getZ(), 32, 1.3, 1.0, 1.3, 0.3);
        serverLevel.sendParticles(ParticleTypes.SPLASH, player.getX(), player.getY() + 0.9, player.getZ(), 85, 1.6, 0.9, 1.6, 0.18);
        serverLevel.sendParticles(ParticleTypes.GLOW, player.getX(), player.getY() + 1.1, player.getZ(), 55, 1.2, 1.0, 1.2, 0.1);
        // วงคลื่นชำระล้างแผ่ออก 4.5 บล็อก + เกลียวแสงศักดิ์สิทธิ์รอบตัว
        for (int i = 0; i < 28; i++) {
            double angle = (2.0 * Math.PI * i) / 28.0;
            double dx = Math.cos(angle);
            double dz = Math.sin(angle);
            serverLevel.sendParticles(ParticleTypes.END_ROD, player.getX() + dx * 0.9, player.getY() + 0.3 + (i % 4) * 0.45, player.getZ() + dz * 0.9,
                0, dx * 0.35, 0.22, dz * 0.35, 1.0);
            serverLevel.sendParticles(ParticleTypes.BUBBLE_POP, player.getX() + dx * 2.2, player.getY() + 0.5, player.getZ() + dz * 2.2,
                2, 0.15, 0.2, 0.15, 0.06);
            serverLevel.sendParticles(ParticleTypes.SPLASH, player.getX() + dx * 3.8, player.getY() + 0.4, player.getZ() + dz * 3.8,
                3, 0.2, 0.2, 0.2, 0.08);
        }

        player.getCooldowns().addCooldown(stack, 75);

        if (serverLevel.dimension() != Level.NETHER) {
            BlockPos waterPos = pos.above(2);
            if (!serverLevel.getBlockState(waterPos).canBeReplaced()) {
                waterPos = pos.above(1);
            }
            BlockState existing = serverLevel.getBlockState(waterPos);
            if (existing.canBeReplaced() && !existing.is(Blocks.WATER)) {
                serverLevel.setBlockAndUpdate(waterPos, Blocks.WATER.defaultBlockState());
                TEMP_WATERS.add(new TempWater(
                    serverLevel.dimension(),
                    waterPos.immutable(),
                    (long) serverLevel.getServer().getTickCount() + 10
                ));
            }
        }
    }

    // ==================== สกิล: หมอกวารีหักเหแสง — ล่องหน + Speed II 3 วิ (CD 3 วิ) ====================
    private boolean castMistVeil(ServerLevel serverLevel, Player player, ItemStack stack) {
        SkillAnimManager.play(player, SkillAnim.TELEPORT_SNAP);
        ElementalVfx.playTeleportSigil(serverLevel, player.position(), ElementalVfx.Theme.WATER);
        player.addEffect(new MobEffectInstance(MobEffects.INVISIBILITY, 60, 0, true, false, true));
        player.addEffect(new MobEffectInstance(MobEffects.SPEED, 60, 1, true, false, true));

        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.GENERIC_SPLASH, SoundSource.PLAYERS, 0.8f, 1.4f);
        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.BUBBLE_COLUMN_UPWARDS_AMBIENT, SoundSource.PLAYERS, 0.6f, 1.2f);

        serverLevel.sendParticles(ParticleTypes.CLOUD, player.getX(), player.getY() + 1.0, player.getZ(), 28, 0.9, 0.7, 0.9, 0.06);
        int points = 32;
        for (int i = 0; i < points; i++) {
            double angle = 2.0 * Math.PI * i / points;
            double dx = Math.cos(angle);
            double dz = Math.sin(angle);
            double px = player.getX() + dx * 1.45;
            double pz = player.getZ() + dz * 1.45;
            double spiralY = player.getY() + 0.25 + ((double) i / points) * 1.85;
            serverLevel.sendParticles(ParticleTypes.SPLASH, px, player.getY() + 0.55, pz, 4, 0.22, 0.28, 0.22, 0.08);
            serverLevel.sendParticles(ParticleTypes.CLOUD, px, spiralY, pz, 2, 0.18, 0.15, 0.18, 0.03);
            serverLevel.sendParticles(ParticleTypes.BUBBLE_POP, px, spiralY + 0.15, pz, 2, 0.18, 0.18, 0.18, 0.06);
            if (i % 2 == 0) {
                serverLevel.sendParticles(ParticleTypes.GLOW, px, spiralY, pz, 1, 0.1, 0.1, 0.1, 0.02);
                serverLevel.sendParticles(ParticleTypes.SNOWFLAKE, player.getX() + dx * 1.0, spiralY, player.getZ() + dz * 1.0, 1, 0.12, 0.12, 0.12, 0.03);
            }
        }

        player.getCooldowns().addCooldown(stack, 45);
        return true;
    }
}