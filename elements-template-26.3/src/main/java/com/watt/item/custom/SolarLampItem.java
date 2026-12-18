package com.watt.item.custom;



import com.watt.vfx.ElementalVfx;
import com.watt.anim.SkillAnim;
import com.watt.anim.SkillAnimManager;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

import com.watt.transform.ElementalForm;
import com.watt.transform.ElementalFormManager;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.hurtingprojectile.SmallFireball;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUseAnimation;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;


public class SolarLampItem extends Item {
    // สีหลอดชาร์จ (ธีมธาตุไฟ: อาณาเขตเพลิงส้ม -> แดง / ฝนอุกกาบาตเหลือง -> แดงเข้ม)
    private static final int COLOR_FIRE_FULL = 0xFF9900;
    private static final int COLOR_FIRE_LOW = 0xCC2200;
    private static final int COLOR_RAIN_START = 0xFFCC00;
    private static final int COLOR_RAIN_FULL = 0xFF2200;

    private static final Map<Integer, Integer> LIVE_CHARGE_BAR_RATIO = Collections.synchronizedMap(new HashMap<>());
    private static final Map<Integer, Integer> LIVE_CHARGE_BAR_COLOR = Collections.synchronizedMap(new HashMap<>());

    // กันลูปหลังชาร์จ/ใช้อาณาเขตจบ
    private static final Map<UUID, Long> HOLD_LOCK_CLIENT = new HashMap<>();
    private static final Map<UUID, Long> HOLD_LOCK_SERVER = new HashMap<>();

    // ตัวนับคอมโบฟัน 3 ฮิต (เพลิงสุริยะปะทุ — Solar Combustion)
    private static final Map<UUID, Integer> HIT_COMBO_COUNT = new HashMap<>();

    // รอยไหม้สุริยะ (Solar Burn) — ใช้เช็กสถานะติดไฟได้แม้กับม็อบที่กันไฟอย่าง Warden หรือม็อบ Nether
    private static final Map<UUID, Long> SOLAR_BURN_UNTIL = new HashMap<>();

    // นับจำนวนกระสุนที่ปัดได้ระหว่างกางอาณาเขตเพลิง เพื่อเพิ่มความแรงตอนระเบิดสวนกลับ (Counter Burst)
    private static final Map<UUID, Integer> AURA_DEFLECT_COUNT = new HashMap<>();

    // เก็บพิกัด Magma Block ชั่วคราวที่แปลงมาจากลาวา (คืนกลับเป็นลาวาหลังผ่านไป 3 วิ)
    private record LavaBlockKey(ResourceKey<Level> dimension, BlockPos pos) {}
    private static final Map<LavaBlockKey, Long> TEMP_MAGMA_BLOCKS = new HashMap<>();

    // จำเวลาที่ผู้เล่นเพิ่งสัมผัสไฟ/ลาวา (นาน 5 วิ) เพื่อกระตุ้น Passive แม้จะดับไฟบนตัวทันทีไม่ให้บังจอ
    private static final Map<UUID, Long> FIRE_BOOST_UNTIL = new HashMap<>();

    // คิวลูกไฟตกจากฟ้าสำหรับสกิล 4: ฝนอุกกาบาต (ทั้งแบบล็อคเป้า + แบบสุ่มปูพรม)
    private record PendingMeteor(
            UUID ownerId,
            ResourceKey<Level> dimension,
            double spawnX, double spawnY, double spawnZ,
            double targetX, double targetY, double targetZ,
            double multiplier,
            boolean isLockOn,
            long spawnTick
    ) {}
    private static final List<PendingMeteor> PENDING_METEORS = new ArrayList<>();

    // ติดตามลูกไฟอุกกาบาตกลางอากาศ เพื่อสั่งระเบิด + Slow II/Wither II + โบนัสระเบิดไฟตอนตกกระทบ
    private static class TrackedMeteor {
        final ResourceKey<Level> dimension;
        final UUID fireballId;
        final UUID ownerId;
        final double multiplier;
        final long expireTick;
        Vec3 lastPos;

        TrackedMeteor(ResourceKey<Level> dimension, UUID fireballId, UUID ownerId,
                      double multiplier, long expireTick, Vec3 startPos) {
            this.dimension = dimension;
            this.fireballId = fireballId;
            this.ownerId = ownerId;
            this.multiplier = multiplier;
            this.expireTick = expireTick;
            this.lastPos = startPos;
        }
    }
    private static final List<TrackedMeteor> ACTIVE_METEORS = new ArrayList<>();

    // ติดตามลูกไฟสุริยะจากคลิกขวา (Solar Orb) เพื่อวาดหางไฟอลังการ + ระเบิด AOE 2.5 บล็อกตอนชนเป้า
    private static class TrackedSolarOrb {
        final ResourceKey<Level> dimension;
        final UUID fireballId;
        final UUID ownerId;
        final double multiplier;
        final long expireTick;
        Vec3 lastPos;

        TrackedSolarOrb(ResourceKey<Level> dimension, UUID fireballId, UUID ownerId,
                        double multiplier, long expireTick, Vec3 startPos) {
            this.dimension = dimension;
            this.fireballId = fireballId;
            this.ownerId = ownerId;
            this.multiplier = multiplier;
            this.expireTick = expireTick;
            this.lastPos = startPos;
        }
    }
    private static final List<TrackedSolarOrb> ACTIVE_SOLAR_ORBS = new ArrayList<>();

    // สถานะกำลังพุ่งดิ่งสำหรับสกิล 5: อุกกาบาตอัคนี (Meteor Slam)
    private record MeteorSlamState(double startY, double multiplier, long expireTick) {}
    private static final Map<UUID, MeteorSlamState> ACTIVE_METEOR_SLAMS = new HashMap<>();

    // สกิล Passive คลิกซ้าย: คลื่นดาบไฟ/เพลิงวิญญาณแนวตัด (กว้าง 2 บล็อก สูง 1 บล็อก — ปกติ=ไฟ | Shift=เพลิงวิญญาณ)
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
        final boolean soulMode;
        final double multiplier;
        final long expireTick;
        int ageTicks = 0;
        final Set<UUID> hitTargets = new HashSet<>();

        ActiveSlashWave(UUID ownerId, ResourceKey<Level> dimension, Vec3 startPos,
                        Vec3 forward, Vec3 right, boolean soulMode, double multiplier, long expireTick) {
            this.ownerId = ownerId;
            this.dimension = dimension;
            this.pos = startPos;
            this.forward = forward;
            this.right = right;
            this.soulMode = soulMode;
            this.multiplier = multiplier;
            this.expireTick = expireTick;
        }
    }
    private static final List<ActiveSlashWave> ACTIVE_SLASH_WAVES = new ArrayList<>();
    private static final Map<UUID, Long> SLASH_WAVE_COOLDOWN_UNTIL = new HashMap<>();
    private static final Map<UUID, Boolean> WAS_SWINGING = new HashMap<>();

    public SolarLampItem(Properties properties) {
        super(properties);
        ServerTickEvents.END_SERVER_TICK.register(SolarLampItem::onServerTick);
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> ACTIVE_SLASH_WAVES.clear());
    }

    // ยิงคลื่นดาบไฟแนวตัด (Passive คลิกซ้าย)
    private void tryFireSlashWave(ServerLevel level, Player player) {
        if (player.isInWater()) {
            return;
        }
        long now = level.getServer().getTickCount();
        long cdUntil = SLASH_WAVE_COOLDOWN_UNTIL.getOrDefault(player.getUUID(), 0L);
        if (cdUntil > now) {
            return;
        }
        SLASH_WAVE_COOLDOWN_UNTIL.put(player.getUUID(), now + SLASH_WAVE_COOLDOWN_TICKS);

        boolean soulMode = player.isShiftKeyDown();
        double multiplier = getPowerMultiplier(level, player);
        Vec3 forward = player.getLookAngle().normalize();
        Vec3 flatRight = new Vec3(-forward.z, 0.0, forward.x);
        Vec3 right = flatRight.lengthSqr() > 1.0E-4 ? flatRight.normalize() : new Vec3(1.0, 0.0, 0.0);
        Vec3 startPos = player.getEyePosition().subtract(0.0, 0.25, 0.0).add(forward.scale(1.0));

        ACTIVE_SLASH_WAVES.add(new ActiveSlashWave(
            player.getUUID(), level.dimension(), startPos, forward, right, soulMode, multiplier, now + SLASH_WAVE_MAX_TICKS
        ));

        level.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.PLAYERS, 0.9f, soulMode ? 1.0f : 1.25f);
        if (soulMode) {
            level.playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.WITHER_SHOOT, SoundSource.PLAYERS, 0.55f, 1.35f);
            level.playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.FIRECHARGE_USE, SoundSource.PLAYERS, 0.55f, 0.85f);
        } else {
            level.playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.FIRECHARGE_USE, SoundSource.PLAYERS, 0.55f, 1.35f);
        }
    }

    // ลบ Resistance III ทันทีเมื่อหยุดชาร์จ/ปล่อยสกิล
    private static void clearChargeResistance(Player player) {
        MobEffectInstance res = player.getEffect(MobEffects.RESISTANCE);
        if (res != null && res.getAmplifier() >= 2) {
            player.removeEffect(MobEffects.RESISTANCE);
        }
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

    // คอมโบฟันปกติ: เพลิงสุริยะปะทุ (Solar Combustion +4.5D เป้าหลัก + 3.0D AOE 2.5 บล็อกรอบเป้า)
    private static void triggerSolarCombustion(ServerLevel serverLevel, Player player, LivingEntity target, double multiplier) {
        float mainDamage = (float) (4.5 * multiplier);
        float splashDamage = (float) (3.0 * multiplier);

        target.hurtServer(serverLevel, serverLevel.damageSources().explosion(player, player), mainDamage);
        markSolarBurn(serverLevel, target, 4.5f);

        Vec3 away = target.position().subtract(player.position());
        Vec3 horiz = new Vec3(away.x, 0.0, away.z);
        Vec3 pushDir = horiz.lengthSqr() > 0.001 ? horiz.normalize() : player.getLookAngle();
        target.setDeltaMovement(pushDir.x * 0.55, 0.28, pushDir.z * 0.55);
        target.syncVelocity = true;

        // ระเบิดไฟกระจายรอบตัวเป้าหมายรัศมี 2.5 บล็อก
        double splashRadius = 2.5 * multiplier;
        AABB splashBox = target.getBoundingBox().inflate(splashRadius);
        List<LivingEntity> nearby = serverLevel.getEntitiesOfClass(
            LivingEntity.class, splashBox,
            e -> e != player && e != target && e.isAlive() && !e.isSpectator() && e.distanceTo(target) <= splashRadius
        );
        for (LivingEntity other : nearby) {
            other.hurtServer(serverLevel, serverLevel.damageSources().explosion(player, player), splashDamage);
            markSolarBurn(serverLevel, other, 3.5f);
        }

        double tx = target.getX();
        double ty = target.getY() + 0.9;
        double tz = target.getZ();

        serverLevel.playSound(null, tx, ty, tz,
            SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS, 0.95f, 1.3f);
        serverLevel.playSound(null, tx, ty, tz,
            SoundEvents.FIRECHARGE_USE, SoundSource.PLAYERS, 1.15f, 1.05f);
        serverLevel.playSound(null, tx, ty, tz,
            SoundEvents.BLAZE_SHOOT, SoundSource.PLAYERS, 0.9f, 1.25f);

        serverLevel.sendParticles(ParticleTypes.EXPLOSION, tx, ty, tz, 2, 0.3, 0.3, 0.3, 0.0);
        serverLevel.sendParticles(ParticleTypes.LAVA, tx, ty, tz, 14, 0.55, 0.5, 0.55, 0.12);
        serverLevel.sendParticles(ParticleTypes.FLAME, tx, ty, tz, 34, 0.6, 0.55, 0.6, 0.16);
        serverLevel.sendParticles(ParticleTypes.END_ROD, tx, ty + 0.1, tz, 12, 0.35, 0.4, 0.35, 0.12);
        for (int i = 0; i < 16; i++) {
            double angle = (2.0 * Math.PI * i) / 16.0;
            double dx = Math.cos(angle);
            double dz = Math.sin(angle);
            serverLevel.sendParticles(ParticleTypes.FLAME, tx + dx * 0.4, ty, tz + dz * 0.4, 0, dx * 0.38, 0.14, dz * 0.38, 1.0);
            if (i % 2 == 0) {
                serverLevel.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, tx + dx * 0.35, ty + 0.1, tz + dz * 0.35, 0, dx * 0.3, 0.18, dz * 0.3, 1.0);
            }
        }
    }

    private static void onServerTick(MinecraftServer server) {
        long now = server.getTickCount();

        if (now % 100L == 0L) {
            if (!SOLAR_BURN_UNTIL.isEmpty()) {
                SOLAR_BURN_UNTIL.entrySet().removeIf(entry -> entry.getValue() <= now);
            }
            if (!SLASH_WAVE_COOLDOWN_UNTIL.isEmpty()) {
                SLASH_WAVE_COOLDOWN_UNTIL.entrySet().removeIf(entry -> entry.getValue() <= now);
            }
        }

        // 1. คืน Magma Block จาก Lava Walker กลับเป็นลาวา
        if (!TEMP_MAGMA_BLOCKS.isEmpty()) {
            var it = TEMP_MAGMA_BLOCKS.entrySet().iterator();
            while (it.hasNext()) {
                var entry = it.next();
                if (entry.getValue() <= now) {
                    LavaBlockKey key = entry.getKey();
                    ServerLevel level = server.getLevel(key.dimension());
                    if (level == null || !level.getBlockState(key.pos()).is(Blocks.MAGMA_BLOCK)) {
                        it.remove();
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
                            3, 0.25, 0.1, 0.25, 0.03);
                        it.remove();
                    }
                }
            }
        }

        // 2. คิวโปรยลูกไฟจากฟ้าของสกิล 4: ฝนอุกกาบาต (Inferno Rain)
        if (!PENDING_METEORS.isEmpty()) {
            var meteorIt = PENDING_METEORS.iterator();
            while (meteorIt.hasNext()) {
                PendingMeteor m = meteorIt.next();
                if (m.spawnTick() <= now) {
                    ServerLevel level = server.getLevel(m.dimension());
                    ServerPlayer owner = server.getPlayerList().getPlayer(m.ownerId());
                    if (level != null && owner != null && owner.isAlive()) {
                        Vec3 dir = new Vec3(m.targetX() - m.spawnX(), m.targetY() - m.spawnY(), m.targetZ() - m.spawnZ()).normalize();
                        SmallFireball meteor = new SmallFireball(level, owner, dir);
                        meteor.setPos(m.spawnX(), m.spawnY(), m.spawnZ());
                        meteor.setDeltaMovement(dir.scale(1.65));
                        level.addFreshEntity(meteor);

                        ACTIVE_METEORS.add(new TrackedMeteor(
                            m.dimension(), meteor.getUUID(), m.ownerId(),
                            m.multiplier(), now + 100L, new Vec3(m.spawnX(), m.spawnY(), m.spawnZ())
                        ));

                        // เอฟเฟกต์ลูกไฟพุ่งลงจากฟ้า
                        level.sendParticles(ParticleTypes.FLAME, m.spawnX(), m.spawnY(), m.spawnZ(), 22, 0.6, 0.6, 0.6, 0.1);
                        level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, m.spawnX(), m.spawnY(), m.spawnZ(), 8, 0.45, 0.45, 0.45, 0.08);
                        level.sendParticles(ParticleTypes.LAVA, m.spawnX(), m.spawnY(), m.spawnZ(), 10, 0.5, 0.5, 0.5, 0.06);
                        level.sendParticles(ParticleTypes.END_ROD, m.spawnX(), m.spawnY(), m.spawnZ(), 5, 0.35, 0.35, 0.35, 0.05);
                        level.sendParticles(ParticleTypes.LARGE_SMOKE, m.spawnX(), m.spawnY(), m.spawnZ(), 8, 0.4, 0.4, 0.4, 0.04);
                        level.playSound(null, m.targetX(), m.targetY(), m.targetZ(),
                            SoundEvents.FIRECHARGE_USE, SoundSource.PLAYERS, 1.05f, m.isLockOn() ? 0.7f : 0.9f);
                    }
                    meteorIt.remove();
                }
            }
        }

        // 3. ติดตามลูกไฟอุกกาบาตกลางอากาศ -> วาดหางไฟอลังการ -> ระเบิดเมื่อตกกระทบ
        if (!ACTIVE_METEORS.isEmpty()) {
            var activeIt = ACTIVE_METEORS.iterator();
            while (activeIt.hasNext()) {
                TrackedMeteor tracked = activeIt.next();
                ServerLevel level = server.getLevel(tracked.dimension);
                if (level == null) {
                    activeIt.remove();
                    continue;
                }

                Entity entity = level.getEntity(tracked.fireballId);
                if (entity != null && entity.isAlive() && now < tracked.expireTick) {
                    tracked.lastPos = entity.position();
                    level.sendParticles(ParticleTypes.FLAME,
                        tracked.lastPos.x, tracked.lastPos.y, tracked.lastPos.z, 6, 0.22, 0.22, 0.22, 0.04);
                    level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME,
                        tracked.lastPos.x, tracked.lastPos.y, tracked.lastPos.z, 2, 0.16, 0.16, 0.16, 0.03);
                    level.sendParticles(ParticleTypes.LARGE_SMOKE,
                        tracked.lastPos.x, tracked.lastPos.y, tracked.lastPos.z, 2, 0.14, 0.14, 0.14, 0.02);
                    if (now % 2L == 0L) {
                        level.sendParticles(ParticleTypes.LAVA,
                            tracked.lastPos.x, tracked.lastPos.y, tracked.lastPos.z, 2, 0.14, 0.14, 0.14, 0.02);
                        level.sendParticles(ParticleTypes.END_ROD,
                            tracked.lastPos.x, tracked.lastPos.y, tracked.lastPos.z, 1, 0.1, 0.1, 0.1, 0.02);
                    }
                } else {
                    if (entity != null && entity.isAlive()) {
                        entity.discard();
                    }
                    ServerPlayer owner = server.getPlayerList().getPlayer(tracked.ownerId);
                    detonateMeteorImpact(level, owner, tracked.lastPos, tracked.multiplier);
                    activeIt.remove();
                }
            }
        }

        // 3.5 อัปเดตคลื่นดาบไฟแนวตัด (Passive คลิกซ้าย — กว้าง 2 สูง 1 บล็อก)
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
                    if (wave.soulMode) {
                        level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, wave.pos.x, wave.pos.y, wave.pos.z, 10, 0.3, 0.2, 0.3, 0.05);
                        level.sendParticles(ParticleTypes.LARGE_SMOKE, wave.pos.x, wave.pos.y, wave.pos.z, 4, 0.25, 0.2, 0.25, 0.03);
                    } else {
                        level.sendParticles(ParticleTypes.FLAME, wave.pos.x, wave.pos.y, wave.pos.z, 8, 0.3, 0.2, 0.3, 0.05);
                    }
                    waveIt.remove();
                    continue;
                }

                for (int i = -4; i <= 4; i++) {
                    double t = i / 4.0;
                    double sideOffset = t * SLASH_WAVE_HALF_WIDTH;
                    double curveFwd = (1.0 - t * t) * 0.45;
                    Vec3 pt = wave.pos.add(wave.right.scale(sideOffset)).add(wave.forward.scale(curveFwd));

                    if (wave.soulMode) {
                        level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, pt.x, pt.y, pt.z, 3, 0.06, 0.22, 0.06, 0.02);
                        if (Math.abs(i) <= 2) {
                            level.sendParticles(ParticleTypes.SMOKE, pt.x, pt.y, pt.z, 1, 0.05, 0.16, 0.05, 0.01);
                        }
                        if (i == 0) {
                            level.sendParticles(ParticleTypes.END_ROD, pt.x, pt.y, pt.z, 1, 0.05, 0.14, 0.05, 0.01);
                        }
                    } else {
                        level.sendParticles(ParticleTypes.FLAME, pt.x, pt.y, pt.z, 2, 0.06, 0.22, 0.06, 0.02);
                        if (Math.abs(i) <= 2) {
                            level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, pt.x, pt.y, pt.z, 1, 0.04, 0.16, 0.04, 0.01);
                        }
                        if (Math.abs(i) == 4) {
                            level.sendParticles(ParticleTypes.LAVA, pt.x, pt.y, pt.z, 1, 0.05, 0.12, 0.05, 0.02);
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

                        if (wave.soulMode) {
                            float dmg = (float) ((SLASH_WAVE_DAMAGE + 0.75f + (isSolarBurning(level, target) ? 1.5f : 0.0f)) * wave.multiplier);
                            target.setInvulnerableTime(0);
                            target.hurtServer(level, level.damageSources().magic(), dmg);
                            target.addEffect(new MobEffectInstance(MobEffects.WITHER, 50, 0));
                            markSolarBurn(level, target, 3.0f);
                            level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, target.getX(), target.getY() + target.getBbHeight() * 0.5, target.getZ(), 14, 0.4, 0.45, 0.4, 0.06);
                            level.sendParticles(ParticleTypes.SMOKE, target.getX(), target.getY() + target.getBbHeight() * 0.5, target.getZ(), 6, 0.35, 0.4, 0.35, 0.03);
                        } else {
                            float dmg = (float) ((SLASH_WAVE_DAMAGE + (isSolarBurning(level, target) ? 1.5f : 0.0f)) * wave.multiplier);
                            var src = owner != null ? level.damageSources().playerAttack(owner) : level.damageSources().magic();
                            target.setInvulnerableTime(0);
                            target.hurtServer(level, src, dmg);
                            markSolarBurn(level, target, 3.0f);
                        }
                    }
                }
            }
        }

        // 4. ติดตามลูกไฟสุริยะจากคลิกขวา (Solar Orb) -> หางเพลิงเกลียว -> ระเบิด AOE 2.5 บล็อก
        if (!ACTIVE_SOLAR_ORBS.isEmpty()) {
            var orbIt = ACTIVE_SOLAR_ORBS.iterator();
            while (orbIt.hasNext()) {
                TrackedSolarOrb orb = orbIt.next();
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
                    level.sendParticles(ParticleTypes.FLAME,
                        orb.lastPos.x + ox, orb.lastPos.y, orb.lastPos.z + oz, 4, 0.08, 0.08, 0.08, 0.02);
                    level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME,
                        orb.lastPos.x - ox, orb.lastPos.y, orb.lastPos.z - oz, 2, 0.06, 0.06, 0.06, 0.02);
                    level.sendParticles(ParticleTypes.END_ROD,
                        orb.lastPos.x, orb.lastPos.y, orb.lastPos.z, 1, 0.04, 0.04, 0.04, 0.01);
                    if (now % 2L == 0L) {
                        level.sendParticles(ParticleTypes.LAVA,
                            orb.lastPos.x, orb.lastPos.y, orb.lastPos.z, 1, 0.08, 0.08, 0.08, 0.01);
                    }
                } else {
                    if (entity != null && entity.isAlive()) {
                        entity.discard();
                    }
                    ServerPlayer owner = server.getPlayerList().getPlayer(orb.ownerId);
                    detonateSolarOrb(level, owner, orb.lastPos, orb.multiplier);
                    orbIt.remove();
                }
            }
        }
    }

    // ==========================================
    // Passive โจมตีปกติ: คอมโบเพลิงสุริยะปะทุ (Solar Combustion)
    // ==========================================
    @Override
    public void hurtEnemy(ItemStack stack, LivingEntity target, LivingEntity attacker) {
        super.hurtEnemy(stack, target, attacker);

        if (!(attacker instanceof Player player) || !(attacker.level() instanceof ServerLevel serverLevel)) {
            return;
        }
        if (!ElementalFormManager.isTransformedAs(player, ElementalForm.FIRE)) {
            return;
        }
        if (player.isInWater()) {
            return;
        }

        tryFireSlashWave(serverLevel, player);
        double multiplier = getPowerMultiplier(serverLevel, player);
        int hitCount = HIT_COMBO_COUNT.getOrDefault(player.getUUID(), 0) + 1;

        if (isSolarBurning(serverLevel, target) || hitCount >= 3) {
            HIT_COMBO_COUNT.put(player.getUUID(), 0);
            triggerSolarCombustion(serverLevel, player, target, multiplier);
        } else {
            HIT_COMBO_COUNT.put(player.getUUID(), hitCount);
            markSolarBurn(serverLevel, target, 3.5f);

            serverLevel.sendParticles(ParticleTypes.FLAME, target.getX(), target.getY() + 0.9, target.getZ(), 14, 0.4, 0.4, 0.4, 0.08);
            serverLevel.sendParticles(ParticleTypes.SMALL_FLAME, target.getX(), target.getY() + 0.9, target.getZ(), 10, 0.35, 0.35, 0.35, 0.06);
            serverLevel.sendParticles(ParticleTypes.LAVA, target.getX(), target.getY() + 0.8, target.getZ(), 4, 0.3, 0.3, 0.3, 0.05);
            serverLevel.sendParticles(ParticleTypes.END_ROD, target.getX(), target.getY() + 1.0, target.getZ(), 3, 0.25, 0.25, 0.25, 0.04);
            serverLevel.playSound(null, target.getX(), target.getY(), target.getZ(),
                SoundEvents.FIRECHARGE_USE, SoundSource.PLAYERS, 0.7f, 1.35f);
        }
    }

    // ==========================================
    // Tooltip คำอธิบายสกิล
    // ==========================================
    @SuppressWarnings("deprecation")
    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, TooltipDisplay displayComponent, Consumer<Component> textConsumer, TooltipFlag flag) {
        textConsumer.accept(Component.literal("✦ ธาตุไฟ (Fire Element)").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
        textConsumer.accept(Component.literal("• Passive ติดตัว: Fire Resistance + เดิน/ว่ายลาวาได้ (กด Shift เพื่อลงลาวา, ชาร์จได้ Resistance III)").withStyle(ChatFormatting.GRAY));
        textConsumer.accept(Component.literal("• Passive แสงอาทิตย์/แสงระดับ 7+/Nether/โดนไฟ: Regen II, Speed I").withStyle(ChatFormatting.GRAY));
        textConsumer.accept(Component.literal("• คลิกซ้าย (Passive คลื่นดาบแนวตัด 2x1): ปกติ=คลื่นไฟ | Shift=คลื่นเพลิงวิญญาณ (ทะลุเกราะ/กันไฟ + Wither I)").withStyle(ChatFormatting.GOLD));
        textConsumer.accept(Component.literal("• คอมโบ Solar Combustion: ฟันติดไฟ 3.5 วิ — ฮิตที่ 3 / ฟันศัตรูติดไฟ -> ระเบิดเพลิง +4.5D + AOE 2.5 บล็อก").withStyle(ChatFormatting.YELLOW));
        textConsumer.accept(Component.literal(""));
        textConsumer.accept(Component.literal("• คลิกขวา: ยิงลูกไฟสุริยะระเบิด 2.5 บล็อก 4.5D (+2.5D ถ้าติดไฟ) / ก้มเล็งพื้นเพื่อระเบิดดีดตัว").withStyle(ChatFormatting.RED));
        textConsumer.accept(Component.literal("• วิ่ง + คลิกขวา (ไม่ย่อ, สูง < 3 บล็อก): พุ่งทะลวงเพลิง 4.0D ทิ้งแนวไฟและเผาศัตรู (CD 1.75 วิ) | สูง ≥ 3 บล็อก -> อุกกาบาตอัคนี").withStyle(ChatFormatting.GOLD));
        textConsumer.accept(Component.literal("• คลิกขวาค้าง (3.5 วิ): อาณาเขตรัศมีเพลิง — ปัดกระสุน, ผลักม็อบ + ปล่อยมือระเบิดสวนกลับ 4-8D (+2D ต่อกระสุนที่ปัดได้)").withStyle(ChatFormatting.GOLD));
        textConsumer.accept(Component.literal("• ย่อ + คลิกขวา (บนพื้น): เพลิงปะทุ เผารอบตัว 8 บล็อก + ระเบิดโบนัส 5.0D").withStyle(ChatFormatting.YELLOW));
        textConsumer.accept(Component.literal("• คลิกขวา (กลางอากาศ): อุกกาบาตอัคนี พุ่งหมุนดิ่งกระแทกพื้นระเบิด 5 บล็อก ดาเมจ 6-10D (CD 1.5 วิ)").withStyle(ChatFormatting.RED));
        textConsumer.accept(Component.literal("• ย่อ + คลิกขวาค้าง (2.5 วิ): ฝนอุกกาบาต ล็อคศัตรู+สุ่มปูพรม 12 บล็อก ติด Slow II & Wither II 3 วิ + ระเบิดโบนัสถ้าติดไฟ (CD 5 วิ)").withStyle(ChatFormatting.DARK_RED));
        textConsumer.accept(Component.literal("⚠ กลางคืน/ที่มืด: พลัง -15% | กลางสายฝน: พลัง -30% | จมน้ำ: ใช้สกิลไม่ได้").withStyle(ChatFormatting.DARK_GRAY, ChatFormatting.ITALIC));
    }

    // ==========================================
    // UI: ระบบหลอดสีส้มใต้ไอเทม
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
            return LIVE_CHARGE_BAR_COLOR.getOrDefault(getChargeKey(stack), COLOR_FIRE_FULL);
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

        if (!ElementalFormManager.isTransformedAs(player, ElementalForm.FIRE)) {
            WAS_SWINGING.remove(player.getUUID());
            return;
        }

        boolean isHolding = slot == EquipmentSlot.MAINHAND || slot == EquipmentSlot.OFFHAND;

        // ตรวจจับการฟาดคลิกซ้ายกลางอากาศ (ปล่อยคลื่นดาบไฟแนวตัด)
        if (slot == EquipmentSlot.MAINHAND) {
            boolean swingingNow = player.isSwinging();
            boolean wasSwinging = Boolean.TRUE.equals(WAS_SWINGING.put(player.getUUID(), swingingNow));
            if (swingingNow && !wasSwinging && !player.isUsingItem() && !player.isSpectator()) {
                tryFireSlashWave(level, player);
            }
        }

        // ดับเปลวไฟบนตัวทันทีทุก tick เพื่อไม่ให้ไฟขึ้นบังหน้าจอ
        if (player.isOnFire() || player.isInLava()) {
            FIRE_BOOST_UNTIL.put(player.getUUID(), level.getGameTime() + 100);
            player.clearFire();
        }

        // ตรวจจับการตกกระทบพื้นของสกิล 5: อุกกาบาตอัคนี (Meteor Slam)
        MeteorSlamState slam = ACTIVE_METEOR_SLAMS.get(player.getUUID());
        if (slam != null) {
            player.resetFallDistance();
            double diveSpin = level.getGameTime() * 0.75;
            for (int k = 0; k < 2; k++) {
                double a = diveSpin + k * Math.PI;
                double rx = player.getX() + Math.cos(a) * 0.95;
                double rz = player.getZ() + Math.sin(a) * 0.95;
                level.sendParticles(ParticleTypes.FLAME, rx, player.getY() + 0.85, rz, 6, 0.18, 0.22, 0.18, 0.06);
                level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, rx, player.getY() + 0.9, rz, 3, 0.15, 0.18, 0.15, 0.05);
                level.sendParticles(ParticleTypes.END_ROD, rx, player.getY() + 1.0, rz, 1, 0.06, 0.06, 0.06, 0.02);
            }
            level.sendParticles(ParticleTypes.LAVA, player.getX(), player.getY() + 0.6, player.getZ(), 5, 0.35, 0.3, 0.35, 0.06);
            level.sendParticles(ParticleTypes.LARGE_SMOKE, player.getX(), player.getY() + 0.9, player.getZ(), 3, 0.3, 0.3, 0.3, 0.03);
            if (level.getGameTime() % 4 == 0) {
                level.playSound(null, player.getX(), player.getY(), player.getZ(),
                    SoundEvents.FIRE_AMBIENT, SoundSource.PLAYERS, 0.85f, 1.4f);
            }

            if (player.onGround() || player.isInWater() || level.getGameTime() >= slam.expireTick()) {
                ACTIVE_METEOR_SLAMS.remove(player.getUUID());
                if (player.isAutoSpinAttack()) {
                    player.startAutoSpinAttack(1, 0.0f, ItemStack.EMPTY);
                }
                if (player.onGround()) {
                    triggerMeteorSlamImpact(level, player, slam.startY(), slam.multiplier());
                }
            }
        }

        // เดินบนลาวา (Lava Walker รัศมี 3 บล็อก)
        if (player.onGround() && !player.isInLava() && !player.isShiftKeyDown()) {
            applyLavaWalker(level, player);
        }

        // Passive ว่ายลาวาเร็ว
        if (player.isInLava()) {
            if (player.isSprinting()) {
                Vec3 look = player.getLookAngle().normalize();
                player.setDeltaMovement(look.scale(0.55));
                player.syncVelocity = true;
            } else if (!player.isShiftKeyDown()) {
                Vec3 vel = player.getDeltaMovement();
                if (vel.y < -0.02) {
                    player.setDeltaMovement(vel.x, 0.02, vel.z);
                    player.syncVelocity = true;
                }
            }
        }

        // ออร่าเปลวไฟเกลียวคู่หมุนรอบเท้าเมื่อถือดาบ (มีไอน้ำฟุ้งตอนฝนตก)
        if (isHolding && !player.isInWater() && level.getGameTime() % 4 == 0) {
            double angle = (level.getGameTime() * 0.28) % (Math.PI * 2.0);
            double ox = Math.cos(angle) * 0.85;
            double oz = Math.sin(angle) * 0.85;
            if (player.isInWaterOrRain()) {
                level.sendParticles(ParticleTypes.CLOUD, player.getX() + ox, player.getY() + 0.3, player.getZ() + oz, 1, 0.08, 0.08, 0.08, 0.02);
                level.sendParticles(ParticleTypes.SMALL_FLAME, player.getX() - ox, player.getY() + 0.25, player.getZ() - oz, 1, 0.05, 0.05, 0.05, 0.01);
            } else {
                level.sendParticles(ParticleTypes.SMALL_FLAME, player.getX() + ox, player.getY() + 0.28, player.getZ() + oz, 2, 0.06, 0.06, 0.06, 0.01);
                level.sendParticles(ParticleTypes.FLAME, player.getX() + ox, player.getY() + 0.2, player.getZ() + oz, 1, 0.05, 0.05, 0.05, 0.01);
                level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, player.getX() - ox, player.getY() + 0.26, player.getZ() - oz, 2, 0.06, 0.06, 0.06, 0.01);
                if (level.getGameTime() % 8 == 0) {
                    level.sendParticles(ParticleTypes.END_ROD, player.getX() - ox, player.getY() + 0.35, player.getZ() - oz, 1, 0.05, 0.05, 0.05, 0.01);
                }
            }
        }

        if (level.getGameTime() % 5 != 0) {
            return;
        }

        // 1. ติดตัวตลอดเวลา: Fire Resistance
        player.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE, 60, 0, true, false, true));

        // 2. เช็กเงื่อนไขพื้นที่: แสงอาทิตย์ / แสงไฟ >= 7 / Nether / โดนไฟหรือลาวา
        boolean inNether = level.dimension() == Level.NETHER;
        boolean inSunlight = level.isBrightOutside()
            && level.canSeeSky(player.blockPosition())
            && !level.isRainingAt(player.blockPosition());
        long nowTick = level.getGameTime();
        boolean fireTriggered = player.isInLava() || FIRE_BOOST_UNTIL.getOrDefault(player.getUUID(), 0L) > nowTick;
        boolean brightLight = level.getBrightness(LightLayer.BLOCK, player.blockPosition()) >= 7;

        boolean passiveActive = (!player.isInWater() && !player.isInWaterOrRain() && (inSunlight || brightLight))
            || inNether
            || fireTriggered;

        if (passiveActive) {
            MobEffectInstance regen = player.getEffect(MobEffects.REGENERATION);
            if (regen == null || regen.getDuration() < 55) {
                player.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 100, 1, true, false, true));
            }
            player.addEffect(new MobEffectInstance(MobEffects.SPEED, 60, 0, true, false, true));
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
        if (!ElementalFormManager.isTransformedAs(player, ElementalForm.FIRE)) {
            return InteractionResult.PASS;
        }
        // ล็อกสกิลเฉพาะตอนจมน้ำ (ตอนฝนตกยังใช้ได้ด้วยพลัง 70%)
        if (player.isInWater()) {
            return InteractionResult.PASS;
        }

        Map<UUID, Long> lockMap = level.isClientSide() ? HOLD_LOCK_CLIENT : HOLD_LOCK_SERVER;
        long now = level.getGameTime();
        Long lastTick = lockMap.get(player.getUUID());
        if (lastTick != null && now - lastTick <= 7) {
            lockMap.put(player.getUUID(), now);
            return InteractionResult.PASS;
        }

        // สกิลพุ่งทะลวงเพลิง / อุกกาบาตอัคนี: คลิกขวา + วิ่ง (sprinting) + ไม่ได้กดย่อ (!isShiftKeyDown)
        // ต้องทำงานทันทีใน use() ก่อน startUsingItem() จะไปยกเลิกสถานะ sprinting ของผู้เล่น
        // สูง < 3 บล็อก -> พุ่งทะลวงเพลิง (Flame Dash) | สูง >= 3 บล็อก -> อุกกาบาตอัคนี (Meteor Slam)
        if (player.isSprinting() && !(player.getXRot() >= 35.0F)) {
            boolean highInAir = isHighAboveGround(level, player, 3.0);
            if (level instanceof ServerLevel serverLevel) {
                ItemStack stack = player.getItemInHand(hand);
                double multiplier = getPowerMultiplier(serverLevel, player);
                if (highInAir) {
                    startMeteorSlam(serverLevel, player, stack, multiplier);
                } else if (!player.isShiftKeyDown()) {
                    castFlameDash(serverLevel, player, stack, multiplier);
                }
            }
            lockMap.put(player.getUUID(), now);
            return InteractionResult.SUCCESS;
        }

        if (!level.isClientSide()) {
            AURA_DEFLECT_COUNT.put(player.getUUID(), 0);
        }

        player.startUsingItem(hand);
        return InteractionResult.CONSUME;
    }

    @Override
    public void onUseTick(Level level, LivingEntity entity, ItemStack stack, int remainingUseDuration) {
        if (!(entity instanceof Player player)) {
            return;
        }
        if (!ElementalFormManager.isTransformedAs(player, ElementalForm.FIRE)) {
            clearLiveCharge(stack);
            return;
        }

        int usedTicks = getUseDuration(stack, entity) - remainingUseDuration;
        Map<UUID, Long> lockMap = level.isClientSide() ? HOLD_LOCK_CLIENT : HOLD_LOCK_SERVER;

        // ระหว่างกดใช้/ชาร์จ -> ได้รับ Resistance III (amplifier 2)
        if (!level.isClientSide()) {
            player.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, 12, 2, true, false, true));
        }
        if (level instanceof ServerLevel chantSl && usedTicks >= 4 && usedTicks % 2 == 0) {
            ElementalVfx.playChantCircle(chantSl, player, ElementalVfx.Theme.FIRE, usedTicks);
        }

        if (player.isShiftKeyDown()) {
            // ==================== สกิล 4: ฝนอุกกาบาต (ย่อ + ค้าง 2.5 วิ / 50 ticks) ====================
            int maxChargeTicks = 50;
            if (usedTicks >= 5 && usedTicks < maxChargeTicks) {
                float ratio = usedTicks / (float) maxChargeTicks;
                setLiveCharge(stack, ratio, lerpColor(COLOR_RAIN_START, COLOR_RAIN_FULL, ratio));
            }

            if (level instanceof ServerLevel serverLevel && usedTicks >= 6 && usedTicks < maxChargeTicks && usedTicks % 4 == 0) {
                float ratio = usedTicks / (float) maxChargeTicks;
                double chargeR = 1.1 + ratio * 1.3;
                double spin = usedTicks * 0.45;
                for (int i = 0; i < 6; i++) {
                    double a = spin + (2.0 * Math.PI * i / 6.0);
                    double px = player.getX() + Math.cos(a) * chargeR;
                    double py = player.getY() + 0.35 + ratio * 1.4;
                    double pz = player.getZ() + Math.sin(a) * chargeR;
                    serverLevel.sendParticles(ParticleTypes.FLAME, px, py, pz, 2, 0.08, 0.08, 0.08, 0.03);
                    if (i % 2 == 0) {
                        serverLevel.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, px, py + 0.1, pz, 1, 0.06, 0.06, 0.06, 0.02);
                    }
                }
                serverLevel.sendParticles(ParticleTypes.LAVA, player.getX(), player.getY() + 1.5, player.getZ(), 5, 0.6, 0.4, 0.6, 0.05);
                if (ratio >= 0.65F) {
                    serverLevel.sendParticles(ParticleTypes.END_ROD, player.getX(), player.getY() + 1.3, player.getZ(), 4, 0.5, 0.5, 0.5, 0.06);
                }
                if (usedTicks % 8 == 0) {
                    serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
                        SoundEvents.BLAZE_AMBIENT, SoundSource.PLAYERS, 0.7f, 0.9f + ratio * 0.55f);
                    serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
                        SoundEvents.BLASTFURNACE_FIRE_CRACKLE, SoundSource.PLAYERS, 0.8f, 1.0f + ratio * 0.3f);
                }
            }

            if (usedTicks >= maxChargeTicks) {
                if (level instanceof ServerLevel serverLevel) {
                    clearChargeResistance(player);
                    double multiplier = getPowerMultiplier(serverLevel, player);
                    castInfernoRain(serverLevel, player, stack, multiplier);
                }
                clearLiveCharge(stack);
                lockMap.put(player.getUUID(), level.getGameTime());
                player.stopUsingItem();
            }
        } else {
            // ==================== สกิล 2: อาณาเขตรัศมีเพลิง (คลิกขวาค้าง 3.5 วิ / 78 ticks) ====================
            int maxAuraTicks = 78;
            if (usedTicks >= 8 && usedTicks < maxAuraTicks) {
                float remainRatio = 1.0F - ((usedTicks - 8.0F) / (maxAuraTicks - 8.0F));
                setLiveCharge(stack, remainRatio, lerpColor(COLOR_FIRE_LOW, COLOR_FIRE_FULL, remainRatio));

                if (!player.onGround()) {
                    player.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING, 20, 0, true, false, true));
                    player.resetFallDistance();
                }

                if (level instanceof ServerLevel serverLevel) {
                    double multiplier = getPowerMultiplier(serverLevel, player);
                    runFlameAura(serverLevel, player, multiplier, usedTicks);
                }
            }

            if (usedTicks >= maxAuraTicks) {
                if (level instanceof ServerLevel serverLevel) {
                    clearChargeResistance(player);
                    double multiplier = getPowerMultiplier(serverLevel, player);
                    triggerFlameAuraBurst(serverLevel, player, multiplier, usedTicks);
                    player.getCooldowns().addCooldown(stack, 40);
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

        if (!ElementalFormManager.isTransformedAs(player, ElementalForm.FIRE)) {
            AURA_DEFLECT_COUNT.remove(player.getUUID());
            return false;
        }

        if (player.isInWater()) {
            AURA_DEFLECT_COUNT.remove(player.getUUID());
            return false;
        }

        int usedTicks = getUseDuration(stack, entity) - timeLeft;
        double multiplier = getPowerMultiplier(serverLevel, player);

        if (player.isShiftKeyDown()) {
            AURA_DEFLECT_COUNT.remove(player.getUUID());

            if (usedTicks < 8) {
                // สกิล 3: ย่อ + คลิกขวา -> เพลิงปะทุ (เผารอบตัว 8 บล็อก + ระเบิดโบนัส 5.0D)
                return castIgniteDetonate(serverLevel, player, stack, multiplier);
            }
        } else {
            if (usedTicks < 8) {
                AURA_DEFLECT_COUNT.remove(player.getUUID());
                // สกิล 5: กลางอากาศ + คลิกขวา -> อุกกาบาตอัคนี (Meteor Slam)
                if (!player.onGround()) {
                    return startMeteorSlam(serverLevel, player, stack, multiplier);
                }

                // สกิล 1: คลิกขวาปล่อยไว -> ก้มเล็งพื้นดีดตัว / ยิงลูกไฟสุริยะระเบิด
                Vec3 eyePos = player.getEyePosition();
                Vec3 lookVec = player.getLookAngle().normalize();
                BlockHitResult blockHit = serverLevel.clip(new ClipContext(
                    eyePos,
                    eyePos.add(lookVec.scale(4.5)),
                    ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.NONE,
                    player
                ));

                if (player.getXRot() >= 35.0F && blockHit.getType() == HitResult.Type.BLOCK) {
                    castFireballJump(serverLevel, player, stack, blockHit.getLocation(), lookVec, multiplier);
                } else {
                    castFireballShot(serverLevel, player, stack, lookVec, multiplier);
                }
                return true;
            } else {
                // ปล่อยมือจากสกิล 2 (อาณาเขตรัศมีเพลิง) -> ระเบิดเพลิงสวนกลับ (Counter Burst)!
                triggerFlameAuraBurst(serverLevel, player, multiplier, usedTicks);
                player.getCooldowns().addCooldown(stack, 40);
                return true;
            }
        }

        return false;
    }

    // ==================== ระเบิดเพลิงสวนกลับของสกิล 2 (Counter Burst 4-8D + โบนัสปัดกระสุน) ====================
    private void triggerFlameAuraBurst(ServerLevel serverLevel, Player player, double multiplier, int usedTicks) {
        SkillAnimManager.play(player, SkillAnim.CAST_THRUST);
        ElementalVfx.playSlamMandala(serverLevel, player.position(), ElementalVfx.Theme.FIRE, 4.2);
        float holdRatio = Math.clamp((usedTicks - 8.0F) / 70.0F, 0.0F, 1.0F);
        int deflected = AURA_DEFLECT_COUNT.getOrDefault(player.getUUID(), 0);
        AURA_DEFLECT_COUNT.remove(player.getUUID());

        // ดาเมจ 4.0 - 8.0D ตามเวลาที่กางอาณาเขต + โบนัส +2.0D ต่อกระสุนที่ปัดได้ (สูงสุด 14.0D * multiplier)
        float burstDamage = (float) (Math.min(4.0F + (holdRatio * 4.0F) + (deflected * 2.0F), 14.0F) * multiplier);
        double radius = 5.5 * multiplier;

        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS, 1.35f, 0.95f);
        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.FIRECHARGE_USE, SoundSource.PLAYERS, 1.4f, 0.8f);
        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.BLAZE_SHOOT, SoundSource.PLAYERS, 1.2f, 0.9f);

        if (deflected > 0 || holdRatio >= 0.6F) {
            serverLevel.sendParticles(ParticleTypes.EXPLOSION_EMITTER, player.getX(), player.getY() + 1.0, player.getZ(), 2, 0.6, 0.3, 0.6, 0.0);
        } else {
            serverLevel.sendParticles(ParticleTypes.EXPLOSION, player.getX(), player.getY() + 1.0, player.getZ(), 6, 1.2, 0.6, 1.2, 0.0);
        }
        serverLevel.sendParticles(ParticleTypes.LAVA, player.getX(), player.getY() + 0.9, player.getZ(), 32, 1.6, 0.7, 1.6, 0.14);
        serverLevel.sendParticles(ParticleTypes.LARGE_SMOKE, player.getX(), player.getY() + 0.8, player.getZ(), 22, 1.5, 0.6, 1.5, 0.1);

        int points = 36;
        for (int i = 0; i < points; i++) {
            double angle = 2.0 * Math.PI * i / points;
            double dirX = Math.cos(angle);
            double dirZ = Math.sin(angle);
            double px = player.getX() + dirX * radius;
            double pz = player.getZ() + dirZ * radius;

            // คลื่นเพลิงพุ่งกระจายออกจากตัว + วงแหวนขอบนอก
            serverLevel.sendParticles(ParticleTypes.FLAME, player.getX() + dirX * 1.2, player.getY() + 0.85, player.getZ() + dirZ * 1.2,
                0, dirX * 0.75, 0.22, dirZ * 0.75, 1.0);
            serverLevel.sendParticles(ParticleTypes.FLAME, px, player.getY() + 0.55, pz, 5, 0.25, 0.3, 0.25, 0.1);
            if (i % 2 == 0) {
                serverLevel.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, px, player.getY() + 0.75, pz, 3, 0.2, 0.25, 0.2, 0.06);
                serverLevel.sendParticles(ParticleTypes.END_ROD, player.getX() + dirX * 1.0, player.getY() + 1.0, player.getZ() + dirZ * 1.0,
                    0, dirX * 0.6, 0.32, dirZ * 0.6, 1.0);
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

            Vec3 away = target.position().subtract(player.position());
            Vec3 horiz = new Vec3(away.x, 0.0, away.z);
            Vec3 dir = horiz.lengthSqr() > 0.001 ? horiz.normalize() : player.getLookAngle();
            target.setDeltaMovement(dir.x * 1.3 * multiplier, 0.45, dir.z * 1.3 * multiplier);
            target.syncVelocity = true;
        }
    }

    // ==================== สกิล 2: อาณาเขตรัศมีเพลิง ====================
    private void runFlameAura(ServerLevel serverLevel, Player player, double multiplier, int usedTicks) {
        if (usedTicks % 2 == 0) {
            int points = 12;
            double spin = usedTicks * 0.38;
            for (int i = 0; i < points; i++) {
                double angle = spin + (2.0 * Math.PI * i / points);
                double px = player.getX() + Math.cos(angle) * 1.75;
                double py = player.getY() + 1.0 + Math.sin(angle * 2.0) * 0.45;
                double pz = player.getZ() + Math.sin(angle) * 1.75;
                serverLevel.sendParticles(ParticleTypes.FLAME, px, py, pz, 2, 0.08, 0.08, 0.08, 0.03);
                serverLevel.sendParticles(ParticleTypes.SMALL_FLAME, px, py, pz, 2, 0.1, 0.1, 0.1, 0.02);

                double soulAngle = -spin + (2.0 * Math.PI * i / points);
                double sx = player.getX() + Math.cos(soulAngle) * 2.05;
                double sy = player.getY() + 1.0 - Math.sin(soulAngle * 2.0) * 0.45;
                double sz = player.getZ() + Math.sin(soulAngle) * 2.05;
                serverLevel.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, sx, sy, sz, 2, 0.06, 0.06, 0.06, 0.02);

                if (i % 3 == 0) {
                    serverLevel.sendParticles(ParticleTypes.LAVA, px, py, pz, 1, 0.1, 0.1, 0.1, 0.02);
                    serverLevel.sendParticles(ParticleTypes.END_ROD, sx, player.getY() + 2.15, sz, 1, 0.05, 0.05, 0.05, 0.01);
                }
            }
        }
        if (usedTicks == 8) {
            serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.FIRECHARGE_USE, SoundSource.PLAYERS, 1.2f, 0.85f);
            serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.BLAZE_SHOOT, SoundSource.PLAYERS, 1.0f, 1.0f);
        }
        if (usedTicks % 10 == 0) {
            serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.BLASTFURNACE_FIRE_CRACKLE, SoundSource.PLAYERS, 1.3f, 1.0f);
            serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.FIRE_AMBIENT, SoundSource.PLAYERS, 1.0f, 1.1f);
        }

        if (player.onGround() && usedTicks % 6 == 0) {
            BlockPos center = player.blockPosition();
            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    int distSq = dx * dx + dz * dz;
                    if (distSq >= 2 && distSq <= 5) {
                        BlockPos firePos = center.offset(dx, 0, dz);
                        BlockPos belowPos = firePos.below();
                        if (serverLevel.getBlockState(firePos).isAir()
                            && !serverLevel.getBlockState(belowPos).getCollisionShape(serverLevel, belowPos).isEmpty()) {
                            serverLevel.setBlockAndUpdate(firePos, Blocks.FIRE.defaultBlockState());
                        }
                    }
                }
            }
        }

        double deflectRadius = 3.0 * multiplier;
        AABB deflectArea = player.getBoundingBox().inflate(deflectRadius);
        List<Projectile> projectiles = serverLevel.getEntitiesOfClass(
            Projectile.class,
            deflectArea,
            proj -> proj.isAlive() && proj.getOwner() != player && !proj.onGround()
        );

        Vec3 reflectDir = player.getLookAngle().normalize();
        for (Projectile proj : projectiles) {
            double speed = Math.max(proj.getDeltaMovement().length() * 1.25, 1.5);
            proj.setOwner(player);
            proj.setDeltaMovement(reflectDir.scale(speed));
            proj.syncVelocity = true;
            proj.igniteForSeconds(5.0f);

            AURA_DEFLECT_COUNT.put(player.getUUID(), AURA_DEFLECT_COUNT.getOrDefault(player.getUUID(), 0) + 1);

            serverLevel.playSound(null, proj.getX(), proj.getY(), proj.getZ(),
                SoundEvents.FIRECHARGE_USE, SoundSource.PLAYERS, 1.15f, 1.4f);
            serverLevel.playSound(null, proj.getX(), proj.getY(), proj.getZ(),
                SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS, 0.7f, 1.6f);
            serverLevel.sendParticles(ParticleTypes.EXPLOSION, proj.getX(), proj.getY(), proj.getZ(), 1, 0.1, 0.1, 0.1, 0.0);
            serverLevel.sendParticles(ParticleTypes.FLAME, proj.getX(), proj.getY(), proj.getZ(), 16, 0.28, 0.28, 0.28, 0.12);
            serverLevel.sendParticles(ParticleTypes.END_ROD, proj.getX(), proj.getY(), proj.getZ(), 8, 0.2, 0.2, 0.2, 0.1);
            serverLevel.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, proj.getX(), proj.getY(), proj.getZ(), 8, 0.22, 0.22, 0.22, 0.08);
        }

        double pushRadius = 2.3;
        AABB pushArea = player.getBoundingBox().inflate(pushRadius);
        List<LivingEntity> closeMobs = serverLevel.getEntitiesOfClass(
            LivingEntity.class,
            pushArea,
            target -> target != player && target.isAlive() && target.distanceTo(player) <= pushRadius
        );

        for (LivingEntity target : closeMobs) {
            Vec3 away = target.position().subtract(player.position());
            Vec3 horizontal = new Vec3(away.x, 0.0, away.z);
            Vec3 dir = horizontal.lengthSqr() > 0.001 ? horizontal.normalize() : player.getLookAngle();

            target.setDeltaMovement(dir.x * 1.15 * multiplier, 0.35, dir.z * 1.15 * multiplier);
            target.syncVelocity = true;
            markSolarBurn(serverLevel, target, 2.0f);

            serverLevel.sendParticles(ParticleTypes.FLAME,
                target.getX(), target.getY() + 0.8, target.getZ(), 14, 0.3, 0.35, 0.3, 0.08);
            serverLevel.sendParticles(ParticleTypes.LAVA,
                target.getX(), target.getY() + 0.8, target.getZ(), 5, 0.25, 0.25, 0.25, 0.05);
        }
    }

    // ==================== สกิล 3: เพลิงปะทุ (ย่อ + คลิกขวาบนพื้น — เผารอบตัว 8 บล็อก + ระเบิดโบนัส 5.0D ถ้าติดไฟอยู่แล้ว) ====================
    private boolean castIgniteDetonate(ServerLevel serverLevel, Player player, ItemStack stack, double multiplier) {
        double radius = 8.0 * multiplier;
        AABB area = player.getBoundingBox().inflate(radius);
        List<LivingEntity> targets = serverLevel.getEntitiesOfClass(
            LivingEntity.class,
            area,
            target -> target != player && target.isAlive() && target.distanceTo(player) <= radius
        );

        if (targets.isEmpty()) {
            return false;
        }

        // เสียง + วงแหวนเพลิงขยายออก 2 ชั้น
        SkillAnimManager.play(player, SkillAnim.FIRE_SKY_CALL);
        ElementalVfx.playSolarSkyPillar(serverLevel, player.position(), 3.6);
        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.BLAZE_SHOOT, SoundSource.PLAYERS, 1.4f, 0.85f);
        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.FIRECHARGE_USE, SoundSource.PLAYERS, 1.35f, 0.95f);
        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.BLASTFURNACE_FIRE_CRACKLE, SoundSource.PLAYERS, 1.3f, 0.9f);

        int points = 40;
        for (int i = 0; i < points; i++) {
            double angle = 2.0 * Math.PI * i / points;
            double dx = Math.cos(angle);
            double dz = Math.sin(angle);
            // คลื่นพุ่งออก + ขอบวง 8 บล็อก
            serverLevel.sendParticles(ParticleTypes.FLAME, player.getX() + dx * 1.4, player.getY() + 0.6, player.getZ() + dz * 1.4,
                0, dx * 0.8, 0.15, dz * 0.8, 1.0);
            double px = player.getX() + dx * radius;
            double pz = player.getZ() + dz * radius;
            serverLevel.sendParticles(ParticleTypes.FLAME, px, player.getY() + 0.55, pz, 5, 0.25, 0.3, 0.25, 0.08);
            if (i % 2 == 0) {
                serverLevel.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, px, player.getY() + 0.75, pz, 3, 0.2, 0.25, 0.2, 0.06);
                serverLevel.sendParticles(ParticleTypes.LAVA, player.getX() + dx * (radius * 0.5), player.getY() + 0.4, player.getZ() + dz * (radius * 0.5),
                    2, 0.2, 0.2, 0.2, 0.05);
            }
        }

        float detonateDamage = (float) (5.0 * multiplier);
        boolean anyDetonated = false;

        for (LivingEntity target : targets) {
            if (isSolarBurning(serverLevel, target)) {
                // ติดไฟ/รอยไหม้สุริยะอยู่แล้ว -> เสาเพลิงปะทุโบนัสดาเมจ 5.0D ทันที (ทะลุกันไฟของ Warden/Nether Mobs)
                target.hurtServer(serverLevel, serverLevel.damageSources().explosion(player, player), detonateDamage);
                serverLevel.sendParticles(ParticleTypes.EXPLOSION_EMITTER, target.getX(), target.getY() + 0.9, target.getZ(), 1, 0.0, 0.0, 0.0, 0.0);
                serverLevel.sendParticles(ParticleTypes.LAVA, target.getX(), target.getY() + 0.9, target.getZ(), 18, 0.5, 0.6, 0.5, 0.12);
                serverLevel.sendParticles(ParticleTypes.FLAME, target.getX(), target.getY() + 0.9, target.getZ(), 32, 0.55, 0.7, 0.55, 0.16);
                serverLevel.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, target.getX(), target.getY() + 1.0, target.getZ(), 16, 0.45, 0.6, 0.45, 0.12);
                serverLevel.sendParticles(ParticleTypes.END_ROD, target.getX(), target.getY() + 1.1, target.getZ(), 10, 0.35, 0.6, 0.35, 0.1);
                anyDetonated = true;
            }

            // เผาศัตรูทุกตัวในระยะ 8 บล็อก + วางไฟใต้เท้า
            markSolarBurn(serverLevel, target, 5.0f);
            BlockPos footPos = target.blockPosition();
            if (serverLevel.getBlockState(footPos).isAir()
                && !serverLevel.getBlockState(footPos.below()).getCollisionShape(serverLevel, footPos.below()).isEmpty()) {
                serverLevel.setBlockAndUpdate(footPos, Blocks.FIRE.defaultBlockState());
            }
            serverLevel.sendParticles(ParticleTypes.FLAME, target.getX(), target.getY() + 0.7, target.getZ(), 16, 0.35, 0.45, 0.35, 0.08);
        }

        if (anyDetonated) {
            serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS, 1.3f, 1.15f);
        }

        player.getCooldowns().addCooldown(stack, 60); // CD 3 วินาที
        return true;
    }

    // ==================== สกิลเสริม: วิ่ง + คลิกขวา (ไม่ย่อ) -> พุ่งทะลวงเพลิง (Flame Dash) ====================
    private boolean castFlameDash(ServerLevel serverLevel, Player player, ItemStack stack, double multiplier) {
        SkillAnimManager.play(player, SkillAnim.DASH_THRUST);
        ElementalVfx.playDashAfterimage(serverLevel, player, ElementalVfx.Theme.FIRE);
        Vec3 look = player.getLookAngle();
        Vec3 horizLook = new Vec3(look.x, 0.0, look.z);
        horizLook = horizLook.lengthSqr() > 1.0E-4 ? horizLook.normalize() : new Vec3(0, 0, 1);

        Vec3 startPos = player.position().add(0.0, 0.9, 0.0);
        float damage = (float) (4.0 * multiplier);
        Set<LivingEntity> hitTargets = new HashSet<>();

        // เกลียวไฟพุ่งทะลวงด้านหน้า + ทิ้งแนวไฟบนพื้น
        Vec3 rightVec = new Vec3(-horizLook.z, 0.0, horizLook.x);
        for (double d = 0.5; d <= 5.5 * multiplier; d += 0.5) {
            Vec3 pt = startPos.add(horizLook.scale(d));
            double wing = Math.sin(d * 1.4) * 0.65;
            Vec3 p1 = pt.add(rightVec.scale(wing));
            Vec3 p2 = pt.subtract(rightVec.scale(wing));
            serverLevel.sendParticles(ParticleTypes.FLAME, p1.x, p1.y, p1.z, 5, 0.16, 0.2, 0.16, 0.06);
            serverLevel.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, p2.x, p2.y, p2.z, 3, 0.14, 0.18, 0.14, 0.05);
            serverLevel.sendParticles(ParticleTypes.LAVA, pt.x, pt.y - 0.3, pt.z, 2, 0.15, 0.15, 0.15, 0.04);
            serverLevel.sendParticles(ParticleTypes.END_ROD, pt.x, pt.y + 0.1, pt.z, 1, 0.1, 0.1, 0.1, 0.02);

            BlockPos groundFire = BlockPos.containing(pt.x, player.getY(), pt.z);
            if (serverLevel.getBlockState(groundFire).isAir()
                && !serverLevel.getBlockState(groundFire.below()).getCollisionShape(serverLevel, groundFire.below()).isEmpty()) {
                serverLevel.setBlockAndUpdate(groundFire, Blocks.FIRE.defaultBlockState());
            }

            AABB hitBox = new AABB(pt.x - 1.1, pt.y - 1.0, pt.z - 1.1, pt.x + 1.1, pt.y + 1.2, pt.z + 1.1);
            for (LivingEntity target : serverLevel.getEntitiesOfClass(LivingEntity.class, hitBox, e -> e != player && e.isAlive())) {
                if (hitTargets.add(target)) {
                    target.hurtServer(serverLevel, serverLevel.damageSources().explosion(player, player), damage);
                    markSolarBurn(serverLevel, target, 4.0f);
                }
            }
        }

        player.setDeltaMovement(horizLook.x * 1.65 * multiplier, 0.28, horizLook.z * 1.65 * multiplier);
        player.syncVelocity = true;
        player.resetFallDistance();
        player.addEffect(new MobEffectInstance(MobEffects.SPEED, 40, 1, true, false, true));

        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.TRIDENT_RIPTIDE_1.value(), SoundSource.PLAYERS, 1.1f, 1.25f);
        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.BLAZE_SHOOT, SoundSource.PLAYERS, 1.3f, 1.05f);
        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.FIRECHARGE_USE, SoundSource.PLAYERS, 1.2f, 1.1f);

        player.getCooldowns().addCooldown(stack, 35); // CD 1.75 วิ
        return true;
    }

    // ==================== สกิล 4: ฝนอุกกาบาต (ย่อ + ค้าง 2.5 วิ — ล็อคเป้าศัตรู + สุ่มปูพรม + Slow II/Wither II 3 วิ + โบนัสระเบิดไฟ) ====================
    private void castInfernoRain(ServerLevel serverLevel, Player player, ItemStack stack, double multiplier) {
        SkillAnimManager.play(player, SkillAnim.FIRE_SKY_CALL);
        ElementalVfx.playSolarSkyPillar(serverLevel, player.position(), 4.0);
        int maxLockTargets = 8;     // ล็อคศัตรูสูงสุดกี่ตัว
        int meteorsPerTarget = 2;   // ลงใส่ศัตรูที่ล็อคตัวละกี่ลูก
        int randomMeteorCount = 20; // ลูกไฟสุ่มปูพรมกี่ลูก

        Vec3 look = player.getLookAngle();
        Vec3 horizLook = new Vec3(look.x, 0.0, look.z);
        horizLook = horizLook.lengthSqr() > 1.0E-4 ? horizLook.normalize() : new Vec3(0, 0, 1);

        double centerX = player.getX() + horizLook.x * 7.0 * multiplier;
        double centerZ = player.getZ() + horizLook.z * 7.0 * multiplier;
        double groundY = player.getY();

        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.GHAST_SHOOT, SoundSource.PLAYERS, 1.5f, 0.7f);
        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.BLAZE_SHOOT, SoundSource.PLAYERS, 1.35f, 0.75f);
        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.WITHER_SHOOT, SoundSource.PLAYERS, 1.0f, 0.75f);

        // เสาแสงสุริยะตอนอัญเชิญฝนอุกกาบาต
        serverLevel.sendParticles(ParticleTypes.LAVA, player.getX(), player.getY() + 1.6, player.getZ(), 32, 1.2, 1.0, 1.2, 0.14);
        serverLevel.sendParticles(ParticleTypes.FLAME, player.getX(), player.getY() + 1.3, player.getZ(), 50, 1.5, 0.8, 1.5, 0.14);
        serverLevel.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, player.getX(), player.getY() + 1.3, player.getZ(), 28, 1.1, 0.7, 1.1, 0.1);
        for (double h = 0.5; h <= 5.0; h += 0.6) {
            serverLevel.sendParticles(ParticleTypes.END_ROD, player.getX(), player.getY() + h, player.getZ(), 3, 0.45, 0.15, 0.45, 0.04);
        }

        long baseTick = serverLevel.getServer().getTickCount();
        var random = serverLevel.getRandom();
        double spread = 6.0 * multiplier;

        // 1) ล็อคเป้าศัตรูในรัศมีโซนถล่ม (ตัวละ 2 ลูกติดกัน)
        AABB scanBox = AABB.ofSize(new Vec3(centerX, groundY, centerZ), 14.0 * multiplier, 10.0, 14.0 * multiplier);
        List<LivingEntity> targets = serverLevel.getEntitiesOfClass(
            LivingEntity.class,
            scanBox,
            e -> e != player && e.isAlive() && !e.isSpectator()
        );
        int lockCount = Math.min(targets.size(), maxLockTargets);
        for (int i = 0; i < lockCount; i++) {
            LivingEntity target = targets.get(i);
            double tx = target.getX();
            double ty = target.getY() + 0.5;
            double tz = target.getZ();

            for (int wave = 0; wave < meteorsPerTarget; wave++) {
                double sx = tx - horizLook.x * 2.5 + (random.nextDouble() - 0.5) * 2.5;
                double sy = ty + 15.0 + random.nextDouble() * 4.0;
                double sz = tz - horizLook.z * 2.5 + (random.nextDouble() - 0.5) * 2.5;

                PENDING_METEORS.add(new PendingMeteor(
                    player.getUUID(), serverLevel.dimension(),
                    sx, sy, sz, tx, ty, tz,
                    multiplier, true,
                    baseTick + (long) i * 2 + (long) wave * 10
                ));
            }

            // วงเวทย์ไฟวิญญาณ + ประกายทองเตือนใต้เท้าศัตรูที่ถูกล็อคเป้า
            for (int p = 0; p < 16; p++) {
                double angle = (2.0 * Math.PI * p) / 16.0;
                serverLevel.sendParticles(ParticleTypes.SOUL_FIRE_FLAME,
                    target.getX() + Math.cos(angle) * 1.1,
                    target.getY() + 0.18,
                    target.getZ() + Math.sin(angle) * 1.1,
                    1, 0.0, 0.08, 0.0, 0.02);
                if (p % 2 == 0) {
                    serverLevel.sendParticles(ParticleTypes.END_ROD,
                        target.getX() + Math.cos(angle) * 0.85,
                        target.getY() + 0.25,
                        target.getZ() + Math.sin(angle) * 0.85,
                        1, 0.0, 0.06, 0.0, 0.02);
                }
            }
        }

        // 2) สุ่มปูพรม 20 ลูก ทั่วพื้นที่ด้านหน้า (รัวทุก 2 ticks)
        for (int i = 0; i < randomMeteorCount; i++) {
            double offsetX = (random.nextDouble() * 2.0 - 1.0) * spread;
            double offsetZ = (random.nextDouble() * 2.0 - 1.0) * spread;
            double tx = centerX + offsetX;
            double tz = centerZ + offsetZ;

            double sx = tx - horizLook.x * 4.0 + (random.nextDouble() - 0.5) * 2.0;
            double sy = groundY + 15.0 + random.nextDouble() * 5.0;
            double sz = tz - horizLook.z * 4.0 + (random.nextDouble() - 0.5) * 2.0;

            PENDING_METEORS.add(new PendingMeteor(
                player.getUUID(), serverLevel.dimension(),
                sx, sy, sz, tx, groundY, tz,
                multiplier, false,
                baseTick + 2L + (long) i * 2
            ));
        }

        player.getCooldowns().addCooldown(stack, 100);
    }

    private static void detonateMeteorImpact(ServerLevel serverLevel, Player owner, Vec3 pos, double multiplier) {
        serverLevel.sendParticles(ParticleTypes.EXPLOSION, pos.x, pos.y + 0.4, pos.z, 3, 0.6, 0.35, 0.6, 0.0);
        serverLevel.sendParticles(ParticleTypes.LAVA, pos.x, pos.y + 0.35, pos.z, 22, 1.1, 0.5, 1.1, 0.08);
        serverLevel.sendParticles(ParticleTypes.FLAME, pos.x, pos.y + 0.45, pos.z, 38, 1.3, 0.6, 1.3, 0.16);
        serverLevel.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, pos.x, pos.y + 0.5, pos.z, 14, 0.9, 0.45, 0.9, 0.1);
        serverLevel.sendParticles(ParticleTypes.END_ROD, pos.x, pos.y + 0.6, pos.z, 8, 0.7, 0.4, 0.7, 0.08);
        serverLevel.sendParticles(ParticleTypes.LARGE_SMOKE, pos.x, pos.y + 0.55, pos.z, 14, 0.9, 0.45, 0.9, 0.05);

        serverLevel.playSound(null, pos.x, pos.y, pos.z,
            SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS, 0.95f, 1.1f);
        serverLevel.playSound(null, pos.x, pos.y, pos.z,
            SoundEvents.FIRECHARGE_USE, SoundSource.PLAYERS, 0.85f, 0.9f);

        double blastRadius = 3.5 * multiplier;
        AABB blastBox = AABB.ofSize(pos, blastRadius * 2.0, 5.0, blastRadius * 2.0);
        List<LivingEntity> victims = serverLevel.getEntitiesOfClass(
            LivingEntity.class,
            blastBox,
            e -> e != owner && e.isAlive() && !e.isSpectator()
                && e.position().distanceToSqr(pos) <= blastRadius * blastRadius
        );

        boolean anyDetonated = false;
        for (LivingEntity target : victims) {
            boolean alreadyOnFire = isSolarBurning(serverLevel, target);
            float totalDamage = (float) ((4.0 + (alreadyOnFire ? 5.0 : 0.0)) * multiplier);
            var damageSource = owner != null
                ? serverLevel.damageSources().explosion(owner, owner)
                : serverLevel.damageSources().explosion(null, null);

            target.hurtServer(serverLevel, damageSource, totalDamage);
            target.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 60, 1));
            target.addEffect(new MobEffectInstance(MobEffects.WITHER, 60, 1));
            markSolarBurn(serverLevel, target, 5.0f);

            if (alreadyOnFire) {
                anyDetonated = true;
                serverLevel.sendParticles(ParticleTypes.EXPLOSION_EMITTER,
                    target.getX(), target.getY() + 0.8, target.getZ(), 1, 0.0, 0.0, 0.0, 0.0);
                serverLevel.sendParticles(ParticleTypes.SOUL_FIRE_FLAME,
                    target.getX(), target.getY() + 0.8, target.getZ(), 24, 0.6, 0.6, 0.6, 0.16);
                serverLevel.sendParticles(ParticleTypes.END_ROD,
                    target.getX(), target.getY() + 0.9, target.getZ(), 12, 0.45, 0.5, 0.45, 0.12);
                Vec3 push = target.getDeltaMovement().add(0.0, 0.35, 0.0);
                target.setDeltaMovement(push);
                target.syncVelocity = true;
            }
        }

        if (anyDetonated) {
            serverLevel.playSound(null, pos.x, pos.y, pos.z,
                SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS, 1.3f, 0.75f);
        }

        BlockPos centerBlock = BlockPos.containing(pos);
        for (int i = 0; i < 3; i++) {
            BlockPos firePos = centerBlock.offset(
                serverLevel.getRandom().nextInt(3) - 1,
                0,
                serverLevel.getRandom().nextInt(3) - 1
            );
            BlockPos belowPos = firePos.below();
            if (serverLevel.getBlockState(firePos).isAir()
                && !serverLevel.getBlockState(belowPos).getCollisionShape(serverLevel, belowPos).isEmpty()) {
                serverLevel.setBlockAndUpdate(firePos, Blocks.FIRE.defaultBlockState());
            }
        }
    }

    // ==================== สกิล 5: อุกกาบาตอัคนี (กลางอากาศ + คลิกขวา — พุ่งหมุนดิ่ง 45 ticks กระแทกพื้นระเบิด 6-10D) ====================
    private boolean startMeteorSlam(ServerLevel serverLevel, Player player, ItemStack stack, double multiplier) {
        SkillAnimManager.play(player, SkillAnim.DIVE_HOLD);
        ElementalVfx.playDiveStart(serverLevel, player, ElementalVfx.Theme.FIRE);
        Vec3 look = player.getLookAngle().normalize();
        double diveY = Math.min(look.y, -0.55);
        Vec3 diveDir = new Vec3(look.x, diveY, look.z).normalize();

        player.setDeltaMovement(diveDir.scale(1.9 * multiplier));
        player.syncVelocity = true;
        player.resetFallDistance();
        player.startAutoSpinAttack(45, 0.0f, stack);

        ACTIVE_METEOR_SLAMS.put(player.getUUID(), new MeteorSlamState(
            player.getY(), multiplier, serverLevel.getGameTime() + 45
        ));

        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.TRIDENT_RIPTIDE_1.value(), SoundSource.PLAYERS, 1.25f, 0.8f);
        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.FIRECHARGE_USE, SoundSource.PLAYERS, 1.3f, 0.85f);
        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.BLAZE_SHOOT, SoundSource.PLAYERS, 1.1f, 0.9f);

        player.getCooldowns().addCooldown(stack, 30); // CD 1.5 วินาที
        return true;
    }

    // ระเบิดวงไฟ 5 บล็อกทันทีเมื่อผู้เล่นดิ่งอุกกาบาตแตะพื้น (ดาเมจ 6-10D ตามความสูงที่ตก — ใช้ explosion เพื่อให้เข้า Warden & ม็อบกันไฟได้เต็ม)
    private void triggerMeteorSlamImpact(ServerLevel serverLevel, Player player, double startY, double multiplier) {
        SkillAnimManager.play(player, SkillAnim.SLAM_IMPACT);
        ElementalVfx.playSlamMandala(serverLevel, player.position(), ElementalVfx.Theme.FIRE, 4.8);
        double dropHeight = Math.max(0.0, startY - player.getY());
        double heightRatio = Math.clamp(dropHeight / 12.0, 0.0, 1.0);
        float damage = (float) ((6.0 + heightRatio * 4.0) * multiplier); // 6.0D - 10.0D
        double radius = 5.0 * multiplier;

        // เสียงระเบิดอุกกาบาตกระแทกพื้นแบบจัดเต็ม
        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS, 1.55f, 0.8f);
        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.FIRECHARGE_USE, SoundSource.PLAYERS, 1.4f, 0.75f);
        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.BREEZE_WIND_CHARGE_BURST.value(), SoundSource.PLAYERS, 1.2f, 0.85f);
        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.BLAZE_SHOOT, SoundSource.PLAYERS, 1.2f, 0.8f);

        // Particle ระเบิดชุดใหญ่ + มงกุฎลาวา + วงแหวนเพลิง 3 ชั้น
        serverLevel.sendParticles(ParticleTypes.EXPLOSION_EMITTER, player.getX(), player.getY() + 0.6, player.getZ(), 2, 0.6, 0.3, 0.6, 0.0);
        serverLevel.sendParticles(ParticleTypes.EXPLOSION, player.getX(), player.getY() + 0.6, player.getZ(), 16, 2.0, 0.7, 2.0, 0.0);
        serverLevel.sendParticles(ParticleTypes.LARGE_SMOKE, player.getX(), player.getY() + 0.6, player.getZ(), 45, 2.0, 0.9, 2.0, 0.16);
        serverLevel.sendParticles(ParticleTypes.LAVA, player.getX(), player.getY() + 0.6, player.getZ(), 40, 1.8, 0.7, 1.8, 0.16);
        serverLevel.sendParticles(ParticleTypes.POOF, player.getX(), player.getY() + 0.3, player.getZ(), 24, 1.6, 0.25, 1.6, 0.12);

        int points = 40;
        for (int i = 0; i < points; i++) {
            double angle = 2.0 * Math.PI * i / points;
            double dirX = Math.cos(angle);
            double dirZ = Math.sin(angle);
            double px = player.getX() + dirX * radius;
            double pz = player.getZ() + dirZ * radius;

            // คลื่นเปลวไฟพุ่งกระจาย + ยอดมงกุฎสุริยะ
            serverLevel.sendParticles(ParticleTypes.FLAME, player.getX() + dirX * 1.1, player.getY() + 0.7, player.getZ() + dirZ * 1.1,
                0, dirX * 0.8, 0.28, dirZ * 0.8, 1.0);
            serverLevel.sendParticles(ParticleTypes.FLAME, px, player.getY() + 0.45, pz, 6, 0.25, 0.3, 0.25, 0.1);
            serverLevel.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, player.getX() + dirX * (radius * 0.55), player.getY() + 0.6, player.getZ() + dirZ * (radius * 0.55),
                3, 0.2, 0.25, 0.2, 0.06);
            if (i % 2 == 0) {
                serverLevel.sendParticles(ParticleTypes.END_ROD, player.getX() + dirX * 1.0, player.getY() + 0.9, player.getZ() + dirZ * 1.0,
                    0, dirX * 0.55, 0.4, dirZ * 0.55, 1.0);
            }
            if (i % 4 == 0) {
                serverLevel.sendParticles(ParticleTypes.EXPLOSION,
                    player.getX() + dirX * (radius * 0.65), player.getY() + 0.5, player.getZ() + dirZ * (radius * 0.65),
                    1, 0.2, 0.2, 0.2, 0.0);
                serverLevel.sendParticles(ParticleTypes.LARGE_SMOKE,
                    px, player.getY() + 0.4, pz,
                    4, 0.35, 0.35, 0.35, 0.07);
            }
        }

        // จุดไฟวงรอบจุดตก (เว้นช่องที่ผู้เล่นยืน)
        BlockPos center = player.blockPosition();
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                int distSq = dx * dx + dz * dz;
                if (distSq >= 4 && distSq <= 10 && serverLevel.getRandom().nextFloat() < 0.45f) {
                    BlockPos firePos = center.offset(dx, 0, dz);
                    if (serverLevel.getBlockState(firePos).isAir()
                        && !serverLevel.getBlockState(firePos.below()).getCollisionShape(serverLevel, firePos.below()).isEmpty()) {
                        serverLevel.setBlockAndUpdate(firePos, Blocks.FIRE.defaultBlockState());
                    }
                }
            }
        }

        // ดาเมจ 6-10D + ผลักกระเด็น + เผา 4 วิ รอบวง 5 บล็อก
        AABB area = player.getBoundingBox().inflate(radius);
        List<LivingEntity> targets = serverLevel.getEntitiesOfClass(
            LivingEntity.class,
            area,
            target -> target != player && target.isAlive() && target.distanceTo(player) <= radius
        );

        for (LivingEntity target : targets) {
            target.hurtServer(serverLevel, serverLevel.damageSources().explosion(player, player), damage);
            markSolarBurn(serverLevel, target, 4.0f);

            Vec3 away = target.position().subtract(player.position());
            Vec3 horiz = new Vec3(away.x, 0.0, away.z);
            Vec3 dir = horiz.lengthSqr() > 0.001 ? horiz.normalize() : player.getLookAngle();
            target.setDeltaMovement(dir.x * 1.1, 0.5, dir.z * 1.1);
            target.syncVelocity = true;
        }
    }

    // ==================== สกิล 1 (อัปเกรด): ยิงลูกไฟสุริยะระเบิด 2.5 บล็อก / ยิงพื้นดีดตัว ====================
    private void castFireballShot(ServerLevel serverLevel, Player player, ItemStack stack, Vec3 lookVec, double multiplier) {
        SkillAnimManager.play(player, SkillAnim.CAST_THRUST);
        ElementalVfx.playForwardArc(serverLevel, player, ElementalVfx.Theme.FIRE);
        double sx = player.getX() + lookVec.x * 0.7;
        double sy = player.getEyeY() - 0.1 + lookVec.y * 0.7;
        double sz = player.getZ() + lookVec.z * 0.7;

        SmallFireball fireball = new SmallFireball(serverLevel, player, lookVec);
        fireball.setPos(sx, sy, sz);
        fireball.setDeltaMovement(lookVec.scale(1.65));
        serverLevel.addFreshEntity(fireball);

        ACTIVE_SOLAR_ORBS.add(new TrackedSolarOrb(
            serverLevel.dimension(), fireball.getUUID(), player.getUUID(),
            multiplier, (long) serverLevel.getServer().getTickCount() + 80L, new Vec3(sx, sy, sz)
        ));

        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.FIRECHARGE_USE, SoundSource.PLAYERS, 1.2f, 0.95f);
        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.BLAZE_SHOOT, SoundSource.PLAYERS, 1.0f, 1.15f);

        serverLevel.sendParticles(ParticleTypes.FLAME, sx, sy, sz, 16, 0.25, 0.25, 0.25, 0.08);
        serverLevel.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, sx, sy, sz, 6, 0.2, 0.2, 0.2, 0.05);
        serverLevel.sendParticles(ParticleTypes.END_ROD, sx, sy, sz, 5, 0.15, 0.15, 0.15, 0.06);
        serverLevel.sendParticles(ParticleTypes.SMOKE, sx, sy, sz, 8, 0.2, 0.2, 0.2, 0.04);

        player.getCooldowns().addCooldown(stack, 18);
    }

    private static void detonateSolarOrb(ServerLevel serverLevel, Player owner, Vec3 pos, double multiplier) {
        double radius = 2.5 * multiplier;
        serverLevel.playSound(null, pos.x, pos.y, pos.z,
            SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS, 0.9f, 1.25f);
        serverLevel.playSound(null, pos.x, pos.y, pos.z,
            SoundEvents.FIRECHARGE_USE, SoundSource.PLAYERS, 0.9f, 1.1f);

        serverLevel.sendParticles(ParticleTypes.EXPLOSION, pos.x, pos.y + 0.2, pos.z, 2, 0.35, 0.25, 0.35, 0.0);
        serverLevel.sendParticles(ParticleTypes.FLAME, pos.x, pos.y + 0.2, pos.z, 26, 0.75, 0.45, 0.75, 0.14);
        serverLevel.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, pos.x, pos.y + 0.25, pos.z, 10, 0.55, 0.35, 0.55, 0.09);
        serverLevel.sendParticles(ParticleTypes.LAVA, pos.x, pos.y + 0.2, pos.z, 12, 0.6, 0.35, 0.6, 0.08);
        serverLevel.sendParticles(ParticleTypes.END_ROD, pos.x, pos.y + 0.3, pos.z, 8, 0.45, 0.3, 0.45, 0.08);

        AABB blastBox = AABB.ofSize(pos, radius * 2.0, 4.0, radius * 2.0);
        List<LivingEntity> victims = serverLevel.getEntitiesOfClass(
            LivingEntity.class, blastBox,
            e -> e != owner && e.isAlive() && !e.isSpectator()
                && e.position().distanceToSqr(pos) <= radius * radius
        );
        for (LivingEntity target : victims) {
            boolean alreadyOnFire = isSolarBurning(serverLevel, target);
            float dmg = (float) ((4.5 + (alreadyOnFire ? 2.5 : 0.0)) * multiplier);
            var source = owner != null
                ? serverLevel.damageSources().explosion(owner, owner)
                : serverLevel.damageSources().explosion(null, null);
            target.hurtServer(serverLevel, source, dmg);
            markSolarBurn(serverLevel, target, 4.0f);
        }
    }

    private void castFireballJump(ServerLevel serverLevel, Player player, ItemStack stack, Vec3 hitPos, Vec3 lookVec, double multiplier) {
        SkillAnimManager.play(player, SkillAnim.LEAP_LAUNCH);
        ElementalVfx.playLaunchRing(serverLevel, player, ElementalVfx.Theme.FIRE);
        Vec3 opposite = lookVec.scale(-1.0);
        double horizontalBoost = 2.00 * multiplier;
        double verticalBoost = 2.00 * multiplier;

        player.setDeltaMovement(opposite.x * horizontalBoost, verticalBoost, opposite.z * horizontalBoost);
        player.syncVelocity = true;
        player.resetFallDistance();

        serverLevel.sendParticles(ParticleTypes.EXPLOSION_EMITTER, hitPos.x, hitPos.y + 0.4, hitPos.z, 1, 0.0, 0.0, 0.0, 0.0);
        serverLevel.sendParticles(ParticleTypes.LAVA, hitPos.x, hitPos.y + 0.4, hitPos.z, 24, 0.8, 0.4, 0.8, 0.14);
        serverLevel.sendParticles(ParticleTypes.LARGE_SMOKE, hitPos.x, hitPos.y + 0.4, hitPos.z, 20, 0.7, 0.4, 0.7, 0.1);
        serverLevel.sendParticles(ParticleTypes.POOF, hitPos.x, hitPos.y + 0.3, hitPos.z, 18, 0.6, 0.3, 0.6, 0.1);
        // วงแหวนเพลิงดีดตัว + เสาไฟพุ่งขึ้นฟ้า
        for (int i = 0; i < 24; i++) {
            double angle = (2.0 * Math.PI * i) / 24.0;
            double dx = Math.cos(angle);
            double dz = Math.sin(angle);
            serverLevel.sendParticles(ParticleTypes.FLAME, hitPos.x + dx * 0.7, hitPos.y + 0.35, hitPos.z + dz * 0.7,
                0, dx * 0.5, 0.22, dz * 0.5, 1.0);
            if (i % 2 == 0) {
                serverLevel.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, hitPos.x + dx * 0.5, hitPos.y + 0.4, hitPos.z + dz * 0.5,
                    0, dx * 0.35, 0.32, dz * 0.35, 1.0);
                serverLevel.sendParticles(ParticleTypes.END_ROD, hitPos.x + dx * 0.4, hitPos.y + 0.5, hitPos.z + dz * 0.4,
                    0, dx * 0.25, 0.42, dz * 0.25, 1.0);
            }
        }

        serverLevel.playSound(null, hitPos.x, hitPos.y, hitPos.z,
            SoundEvents.FIRECHARGE_USE, SoundSource.PLAYERS, 1.25f, 0.9f);
        serverLevel.playSound(null, hitPos.x, hitPos.y, hitPos.z,
            SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS, 1.0f, 1.15f);
        serverLevel.playSound(null, hitPos.x, hitPos.y, hitPos.z,
            SoundEvents.BREEZE_WIND_CHARGE_BURST.value(), SoundSource.PLAYERS, 1.2f, 0.95f);

        double blastRadius = 3.0 * multiplier;
        float damage = (float) (4.0 * multiplier);
        AABB area = new AABB(hitPos.x - blastRadius, hitPos.y - 1.5, hitPos.z - blastRadius,
            hitPos.x + blastRadius, hitPos.y + 2.5, hitPos.z + blastRadius);
        List<LivingEntity> targets = serverLevel.getEntitiesOfClass(
            LivingEntity.class,
            area,
            target -> target != player && target.isAlive()
        );
        for (LivingEntity target : targets) {
            target.hurtServer(serverLevel, serverLevel.damageSources().explosion(player, player), damage);
            markSolarBurn(serverLevel, target, 3.0f);
        }

        player.getCooldowns().addCooldown(stack, 20);
    }

    // เช็กความสูงจากพื้นใต้เท้า (คืนค่า true เมื่ออยู่กลางอากาศสูง >= minHeight บล็อก)
    private boolean isHighAboveGround(Level level, Player player, double minHeight) {
        if (player.onGround()) {
            return false;
        }
        Vec3 start = player.position();
        Vec3 end = start.add(0.0, -minHeight, 0.0);
        BlockHitResult hit = level.clip(new ClipContext(
            start, end,
            ClipContext.Block.COLLIDER,
            ClipContext.Fluid.NONE,
            player
        ));
        if (hit.getType() == HitResult.Type.MISS) {
            return true;
        }
        return (start.y - hit.getLocation().y) >= minHeight;
    }

    // ==========================================
    // Helper เงื่อนไขพื้นที่ (ฝนตก -30%, กลางคืน/ที่มืด -15%)
    // ==========================================
    protected double getPowerMultiplier(ServerLevel level, Player player) {
        if (player.isInWaterOrRain() && !player.isInWater()) {
            return 0.70;
        }
        boolean inNether = level.dimension() == Level.NETHER;
        boolean inSunlight = level.isBrightOutside()
            && level.canSeeSky(player.blockPosition())
            && !level.isRainingAt(player.blockPosition());
        boolean brightLight = level.getBrightness(LightLayer.BLOCK, player.blockPosition()) >= 7;
        long nowTick = level.getGameTime();
        boolean fireBoost = player.isInLava()
            || FIRE_BOOST_UNTIL.getOrDefault(player.getUUID(), 0L) > nowTick
            || hasNearbyFire(level, player, 5);

        return (inNether || inSunlight || brightLight || fireBoost) ? 1.0 : 0.85;
    }

    private boolean hasNearbyFire(ServerLevel level, Player player, int radius) {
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
}