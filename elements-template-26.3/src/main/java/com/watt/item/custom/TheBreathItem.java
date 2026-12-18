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
import java.util.function.Consumer;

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
import net.minecraft.world.entity.projectile.hurtingprojectile.windcharge.WindCharge;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUseAnimation;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

public class TheBreathItem extends Item {
    // สีหลอดชาร์จ (ธีมธาตุลม: ฟ้าอ่อน -> ขาวสว่าง (คมมีดวายุ) -> ฟ้าม่วงสว่าง (พายุหมุนพระพาย))
    private static final int COLOR_WIND_START = 0x55CCFF;
    private static final int COLOR_WIND_FULL = 0xFFFFFF;
    private static final int COLOR_TORNADO_FULL = 0xAA88FF;
    private static final int COLOR_DEFLECT_FULL = 0x80FFFF;
    private static final int COLOR_DEFLECT_LOW = 0x3377AA;

    private static final Map<Integer, Integer> LIVE_CHARGE_BAR_RATIO = Collections.synchronizedMap(new HashMap<>());
    private static final Map<Integer, Integer> LIVE_CHARGE_BAR_COLOR = Collections.synchronizedMap(new HashMap<>());

    // กันลูปหลังชาร์จ/ตั้งม่านลมจบ
    private static final Map<UUID, Long> HOLD_LOCK_CLIENT = new HashMap<>();
    private static final Map<UUID, Long> HOLD_LOCK_SERVER = new HashMap<>();

    // นับคอมโบฟัน 3 ฮิต (ฮิตที่ 3: กระโชกงัดเวหา งัดศัตรูลอยขึ้นฟ้า +3.0D เปิดจังหวะ Air Crit!)
    private static final Map<UUID, Integer> HIT_COMBO_COUNT = new HashMap<>();

    // นับจำนวนกระสุนที่ปัดได้ระหว่างตั้งม่านลม เพื่อเพิ่มความแรงตอนระเบิดสวนกลับ (Counter Burst)
    private static final Map<UUID, Integer> DEFLECT_COUNT = new HashMap<>();

    // สถานะกำลังดิ่งทุ่มกระแทกพื้น (Sonic Gale Drop -> ระเบิดคมมีดวายุ 8 ทิศ 360° ตอนลงพื้น)
    private record WindDropState(double startY, double multiplier, long expireTick) {}
    private static final Map<UUID, WindDropState> ACTIVE_WIND_DROPS = new HashMap<>();

    // พายุหมุนพระพาย (Tempest Tornado) เคลื่อนที่ไปข้างหน้า 12 บล็อก ดูดศัตรูลอยหมุนแล้วระเบิดปิดฉาก
    private static class ActiveTornado {
        final UUID ownerId;
        final ResourceKey<Level> dimension;
        Vec3 pos;
        final Vec3 stepVel;
        final double multiplier;
        final long startTick;
        final long endTick;

        ActiveTornado(UUID ownerId, ResourceKey<Level> dimension, Vec3 startPos, Vec3 stepVel,
                      double multiplier, long startTick, long endTick) {
            this.ownerId = ownerId;
            this.dimension = dimension;
            this.pos = startPos;
            this.stepVel = stepVel;
            this.multiplier = multiplier;
            this.startTick = startTick;
            this.endTick = endTick;
        }
    }
    private static final List<ActiveTornado> ACTIVE_TORNADOES = new ArrayList<>();

    // สกิล Passive คลิกซ้าย: คลื่นดาบลม/สุญญากาศแนวตัด (กว้าง 2 บล็อก สูง 1 บล็อก — ปกติ=ลม | Shift=สุญญากาศดูด+งัดลอย)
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
        final boolean vacuumMode;
        final double multiplier;
        final long expireTick;
        int ageTicks = 0;
        final Set<UUID> hitTargets = new HashSet<>();

        ActiveSlashWave(UUID ownerId, ResourceKey<Level> dimension, Vec3 startPos,
                        Vec3 forward, Vec3 right, boolean vacuumMode, double multiplier, long expireTick) {
            this.ownerId = ownerId;
            this.dimension = dimension;
            this.pos = startPos;
            this.forward = forward;
            this.right = right;
            this.vacuumMode = vacuumMode;
            this.multiplier = multiplier;
            this.expireTick = expireTick;
        }
    }
    private static final List<ActiveSlashWave> ACTIVE_SLASH_WAVES = new ArrayList<>();
    private static final Map<UUID, Long> SLASH_WAVE_COOLDOWN_UNTIL = new HashMap<>();
    private static final Map<UUID, Boolean> WAS_SWINGING = new HashMap<>();

    // ติดตามกระสุนวายุทะลวง (Cyclone Bolt) เพื่อวาดเกลียวลม + ระเบิดงัดศัตรูลอยเมื่อชนเป้า
    private static class TrackedCycloneBolt {
        final ResourceKey<Level> dimension;
        final UUID projectileId;
        final UUID ownerId;
        final double multiplier;
        final long expireTick;
        Vec3 lastPos;

        TrackedCycloneBolt(ResourceKey<Level> dimension, UUID projectileId, UUID ownerId,
                           double multiplier, long expireTick, Vec3 startPos) {
            this.dimension = dimension;
            this.projectileId = projectileId;
            this.ownerId = ownerId;
            this.multiplier = multiplier;
            this.expireTick = expireTick;
            this.lastPos = startPos;
        }
    }
    private static final List<TrackedCycloneBolt> ACTIVE_CYCLONE_BOLTS = new ArrayList<>();

    public TheBreathItem(Properties properties) {
        super(properties);
        ServerTickEvents.END_SERVER_TICK.register(TheBreathItem::onServerTick);
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            ACTIVE_SLASH_WAVES.clear();
            ACTIVE_CYCLONE_BOLTS.clear();
        });
    }

    // Passive กระแสลมต่อเนื่อง (Tailwind Momentum): เมื่อทำ Air Crit โดนศัตรูกลางอากาศ -> Speed II 3 วิ + ฮีล 0.5 หัวใจ
    private static void triggerTailwindMomentum(ServerLevel level, Player player) {
        if (player == null || !player.isAlive()) {
            return;
        }
        player.addEffect(new MobEffectInstance(MobEffects.SPEED, 60, 1, true, false, true));
        player.heal(1.0f);
        level.sendParticles(ParticleTypes.END_ROD, player.getX(), player.getY() + 1.0, player.getZ(), 8, 0.4, 0.45, 0.4, 0.06);
        level.sendParticles(ParticleTypes.CLOUD, player.getX(), player.getY() + 0.6, player.getZ(), 6, 0.35, 0.25, 0.35, 0.04);
    }

    // ระเบิดกระสุนวายุทะลวง (Cyclone Bolt) เมื่อชนเป้า/พื้น -> ดาเมจ 3.5D + งัดศัตรูรัศมี 3 บล็อกลอยขึ้นฟ้าเปิด Air Crit!
    private static void detonateCycloneBolt(ServerLevel level, Player owner, Vec3 pos, double multiplier) {
        double radius = 3.0 * multiplier;
        float baseDamage = (float) (3.5 * multiplier);

        level.playSound(null, pos.x, pos.y, pos.z,
            SoundEvents.BREEZE_WIND_CHARGE_BURST.value(), SoundSource.PLAYERS, 1.15f, 1.25f);
        level.sendParticles(ParticleTypes.GUST_EMITTER_SMALL, pos.x, pos.y + 0.25, pos.z, 2, 0.4, 0.25, 0.4, 0.0);
        level.sendParticles(ParticleTypes.CLOUD, pos.x, pos.y + 0.3, pos.z, 22, 0.85, 0.45, 0.85, 0.1);
        level.sendParticles(ParticleTypes.SWEEP_ATTACK, pos.x, pos.y + 0.4, pos.z, 3, 0.6, 0.3, 0.6, 0.0);
        level.sendParticles(ParticleTypes.END_ROD, pos.x, pos.y + 0.4, pos.z, 10, 0.5, 0.4, 0.5, 0.08);

        AABB area = AABB.ofSize(pos, radius * 2.0, 4.0, radius * 2.0);
        List<LivingEntity> victims = level.getEntitiesOfClass(
            LivingEntity.class, area,
            e -> e != owner && e.isAlive() && !e.isSpectator()
                && e.position().distanceToSqr(pos) <= radius * radius
        );
        for (LivingEntity target : victims) {
            boolean airCrit = !target.onGround();
            float finalDamage = airCrit ? baseDamage * 1.5f : baseDamage;
            var src = owner != null ? level.damageSources().playerAttack(owner) : level.damageSources().magic();
            target.hurtServer(level, src, finalDamage);

            Vec3 curVel = target.getDeltaMovement();
            target.setDeltaMovement(curVel.x * 0.5, Math.max(curVel.y, 0.72 * multiplier), curVel.z * 0.5);
            target.syncVelocity = true;

            if (airCrit) {
                triggerTailwindMomentum(level, owner);
                level.sendParticles(ParticleTypes.CRIT, target.getX(), target.getY() + 1.0, target.getZ(), 14, 0.4, 0.5, 0.4, 0.2);
                level.playSound(null, target.getX(), target.getY(), target.getZ(),
                    SoundEvents.MACE_SMASH_AIR, SoundSource.PLAYERS, 1.0f, 1.25f);
            }
        }
    }

    // ยิงคลื่นดาบลมแนวตัด (Passive คลิกซ้าย)
    private static void tryFireSlashWave(ServerLevel level, Player player) {
        long now = level.getServer().getTickCount();
        long cdUntil = SLASH_WAVE_COOLDOWN_UNTIL.getOrDefault(player.getUUID(), 0L);
        if (cdUntil > now) {
            return;
        }
        SLASH_WAVE_COOLDOWN_UNTIL.put(player.getUUID(), now + SLASH_WAVE_COOLDOWN_TICKS);

        boolean vacuumMode = player.isShiftKeyDown();
        double multiplier = !player.onGround() ? 1.15 : 1.0;
        Vec3 forward = player.getLookAngle().normalize();
        Vec3 flatRight = new Vec3(-forward.z, 0.0, forward.x);
        Vec3 right = flatRight.lengthSqr() > 1.0E-4 ? flatRight.normalize() : new Vec3(1.0, 0.0, 0.0);
        Vec3 startPos = player.getEyePosition().subtract(0.0, 0.25, 0.0).add(forward.scale(1.0));

        ACTIVE_SLASH_WAVES.add(new ActiveSlashWave(
            player.getUUID(), level.dimension(), startPos, forward, right, vacuumMode, multiplier, now + SLASH_WAVE_MAX_TICKS
        ));

        level.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.PLAYERS, 0.9f, vacuumMode ? 1.05f : 1.25f);
        if (vacuumMode) {
            level.playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.BREEZE_INHALE, SoundSource.PLAYERS, 0.85f, 1.25f);
            level.playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.BREEZE_WHIRL, SoundSource.PLAYERS, 0.65f, 1.4f);
        } else {
            level.playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.BREEZE_WIND_CHARGE_BURST.value(), SoundSource.PLAYERS, 0.65f, 1.45f);
        }
    }

    // ลบ Resistance III ทันทีเมื่อหยุดชาร์จ/ปล่อยสกิล
    private static void clearChargeResistance(Player player) {
        MobEffectInstance res = player.getEffect(MobEffects.RESISTANCE);
        if (res != null && res.getAmplifier() >= 2) {
            player.removeEffect(MobEffects.RESISTANCE);
        }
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

    private static void onServerTick(MinecraftServer server) {
        long now = server.getTickCount();

        if (now % 100L == 0L && !SLASH_WAVE_COOLDOWN_UNTIL.isEmpty()) {
            SLASH_WAVE_COOLDOWN_UNTIL.entrySet().removeIf(entry -> entry.getValue() <= now);
        }

        // อัปเดตคลื่นดาบลมแนวตัด (Passive คลิกซ้าย — กว้าง 2 สูง 1 บล็อก)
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
                    if (wave.vacuumMode) {
                        level.sendParticles(ParticleTypes.REVERSE_PORTAL, wave.pos.x, wave.pos.y, wave.pos.z, 10, 0.3, 0.2, 0.3, 0.05);
                        level.sendParticles(ParticleTypes.END_ROD, wave.pos.x, wave.pos.y, wave.pos.z, 4, 0.25, 0.2, 0.25, 0.04);
                    } else {
                        level.sendParticles(ParticleTypes.CLOUD, wave.pos.x, wave.pos.y, wave.pos.z, 8, 0.3, 0.2, 0.3, 0.05);
                    }
                    waveIt.remove();
                    continue;
                }

                for (int i = -4; i <= 4; i++) {
                    double t = i / 4.0;
                    double sideOffset = t * SLASH_WAVE_HALF_WIDTH;
                    double curveFwd = (1.0 - t * t) * 0.45;
                    Vec3 pt = wave.pos.add(wave.right.scale(sideOffset)).add(wave.forward.scale(curveFwd));

                    if (wave.vacuumMode) {
                        level.sendParticles(ParticleTypes.END_ROD, pt.x, pt.y, pt.z, 2, 0.05, 0.18, 0.05, 0.01);
                        if (Math.abs(i) <= 3) {
                            level.sendParticles(ParticleTypes.REVERSE_PORTAL, pt.x, pt.y, pt.z, 2, 0.08, 0.2, 0.08, 0.03);
                        }
                    } else {
                        level.sendParticles(ParticleTypes.CLOUD, pt.x, pt.y, pt.z, 2, 0.06, 0.22, 0.06, 0.02);
                        if (Math.abs(i) <= 2) {
                            level.sendParticles(ParticleTypes.END_ROD, pt.x, pt.y, pt.z, 1, 0.04, 0.15, 0.04, 0.01);
                        }
                    }
                }
                if (wave.ageTicks % 2 == 1) {
                    level.sendParticles(ParticleTypes.SWEEP_ATTACK, wave.pos.x, wave.pos.y, wave.pos.z, 1, 0.0, 0.0, 0.0, 0.0);
                    level.sendParticles(ParticleTypes.GUST, wave.pos.x, wave.pos.y, wave.pos.z, 1, 0.12, 0.12, 0.12, 0.01);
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

                        boolean airCrit = !target.onGround();
                        float dmg = (float) (SLASH_WAVE_DAMAGE * wave.multiplier * (airCrit ? 1.5f : 1.0f));
                        var src = owner != null ? level.damageSources().playerAttack(owner) : level.damageSources().magic();
                        target.setInvulnerableTime(0);
                        target.hurtServer(level, src, dmg);
                        if (airCrit) {
                            triggerTailwindMomentum(level, owner);
                        }

                        Vec3 curVel = target.getDeltaMovement();
                        if (wave.vacuumMode) {
                            // คลื่นสุญญากาศ: ดูดม็อบเข้าหาผู้เล่น + ยกลอยเบาๆ เปิดจังหวะ Air Crit!
                            Vec3 pullDir = owner != null
                                ? new Vec3(owner.getX() - target.getX(), 0.0, owner.getZ() - target.getZ())
                                : wave.forward.scale(-1.0);
                            Vec3 pullNorm = pullDir.lengthSqr() > 0.01 ? pullDir.normalize() : Vec3.ZERO;
                            target.setDeltaMovement(pullNorm.x * 0.45 * wave.multiplier, Math.max(curVel.y, 0.42 * wave.multiplier), pullNorm.z * 0.45 * wave.multiplier);
                            target.syncVelocity = true;
                            level.sendParticles(ParticleTypes.REVERSE_PORTAL, target.getX(), target.getY() + target.getBbHeight() * 0.5, target.getZ(), 14, 0.4, 0.45, 0.4, 0.06);
                            level.sendParticles(ParticleTypes.GUST, target.getX(), target.getY() + 0.5, target.getZ(), 2, 0.25, 0.25, 0.25, 0.02);
                        } else {
                            target.setDeltaMovement(curVel.x + wave.forward.x * 0.25, Math.max(curVel.y, 0.28), curVel.z + wave.forward.z * 0.25);
                            target.syncVelocity = true;
                        }
                    }
                }
            }
        }

        // อัปเดตกระสุนวายุทะลวง (Cyclone Bolt) กลางอากาศ -> วาดเกลียวลม -> ระเบิดงัดลอยเมื่อชนเป้า
        if (!ACTIVE_CYCLONE_BOLTS.isEmpty()) {
            var boltIt = ACTIVE_CYCLONE_BOLTS.iterator();
            while (boltIt.hasNext()) {
                TrackedCycloneBolt bolt = boltIt.next();
                ServerLevel level = server.getLevel(bolt.dimension);
                if (level == null) {
                    boltIt.remove();
                    continue;
                }
                Entity entity = level.getEntity(bolt.projectileId);
                if (entity != null && entity.isAlive() && now < bolt.expireTick) {
                    bolt.lastPos = entity.position();
                    double spin = now * 0.95;
                    double ox = Math.cos(spin) * 0.26;
                    double oz = Math.sin(spin) * 0.26;
                    level.sendParticles(ParticleTypes.CLOUD, bolt.lastPos.x + ox, bolt.lastPos.y, bolt.lastPos.z + oz, 2, 0.06, 0.06, 0.06, 0.02);
                    level.sendParticles(ParticleTypes.END_ROD, bolt.lastPos.x - ox, bolt.lastPos.y, bolt.lastPos.z - oz, 1, 0.04, 0.04, 0.04, 0.01);
                } else {
                    if (entity != null && entity.isAlive()) {
                        entity.discard();
                    }
                    ServerPlayer owner = server.getPlayerList().getPlayer(bolt.ownerId);
                    detonateCycloneBolt(level, owner, bolt.lastPos, bolt.multiplier);
                    boltIt.remove();
                }
            }
        }

        if (ACTIVE_TORNADOES.isEmpty()) {
            return;
        }
        var it = ACTIVE_TORNADOES.iterator();
        while (it.hasNext()) {
            ActiveTornado tornado = it.next();
            ServerLevel level = server.getLevel(tornado.dimension);
            if (level == null) {
                it.remove();
                continue;
            }

            ServerPlayer owner = server.getPlayerList().getPlayer(tornado.ownerId);
            long elapsed = now - tornado.startTick;

            if (now < tornado.endTick) {
                // เคลื่อนที่ไปข้างหน้าทีละนิด (50 ticks * 0.24 = ~12 บล็อก)
                tornado.pos = tornado.pos.add(tornado.stepVel);

                // วาดเสาพายุหมุนสูง 10 บล็อก บานออกด้านบนเป็นกรวย
                double spin = elapsed * 0.55;
                for (int h = 0; h <= 9; h++) {
                    double heightRatio = h / 9.0;
                    double funnelRadius = 0.7 + heightRatio * 2.8;
                    int ringPoints = 3;
                    for (int p = 0; p < ringPoints; p++) {
                        double angle = spin + h * 0.65 + (2.0 * Math.PI * p / ringPoints);
                        double px = tornado.pos.x + Math.cos(angle) * funnelRadius;
                        double py = tornado.pos.y + h * 1.05;
                        double pz = tornado.pos.z + Math.sin(angle) * funnelRadius;
                        level.sendParticles(ParticleTypes.CLOUD, px, py, pz, 1, 0.08, 0.08, 0.08, 0.02);
                        if (h % 2 == 0 && p == 0) {
                            level.sendParticles(ParticleTypes.GUST, px, py, pz, 1, 0.12, 0.1, 0.12, 0.02);
                        }
                    }
                }
                if (elapsed % 3 == 0) {
                    level.sendParticles(ParticleTypes.SWEEP_ATTACK,
                        tornado.pos.x, tornado.pos.y + 1.5 + (elapsed % 6), tornado.pos.z,
                        2, 1.2, 0.8, 1.2, 0.0);
                }

                if (elapsed % 8 == 0) {
                    level.playSound(null, tornado.pos.x, tornado.pos.y + 2.0, tornado.pos.z,
                        SoundEvents.BREEZE_WHIRL, SoundSource.PLAYERS, 1.2f, 0.9f);
                }

                // ดูดศัตรูในรัศมี 4.5 บล็อกให้ลอยหมุนขึ้นฟ้า
                double pullRadius = 4.5 * tornado.multiplier;
                AABB area = new AABB(
                    tornado.pos.x - pullRadius, tornado.pos.y - 1.0, tornado.pos.z - pullRadius,
                    tornado.pos.x + pullRadius, tornado.pos.y + 11.0, tornado.pos.z + pullRadius
                );
                List<LivingEntity> targets = level.getEntitiesOfClass(
                    LivingEntity.class, area,
                    e -> e != owner && e.isAlive() && !e.isSpectator()
                );

                for (LivingEntity target : targets) {
                    Vec3 toCenter = new Vec3(tornado.pos.x - target.getX(), 0.0, tornado.pos.z - target.getZ());
                    Vec3 pullDir = toCenter.lengthSqr() > 0.04 ? toCenter.normalize() : Vec3.ZERO;
                    Vec3 tangent = new Vec3(-pullDir.z, 0.0, pullDir.x);

                    Vec3 swirl = pullDir.scale(0.35).add(tangent.scale(0.45));
                    double liftY = target.getY() < tornado.pos.y + 6.5 ? 0.52 : 0.15;
                    target.setDeltaMovement(swirl.x, liftY, swirl.z);
                    target.syncVelocity = true;

                    if (elapsed % 10 == 0) {
                        var dmgSource = owner != null
                            ? level.damageSources().playerAttack(owner)
                            : level.damageSources().magic();
                        target.hurtServer(level, dmgSource, (float) (1.5 * tornado.multiplier));
                    }
                }
            } else {
                // ปิดฉากพายุหมุน: ระเบิด Sonic Boom เหวี่ยงศัตรูลงกระแทกพื้น (ติด Air Crit +50% ถ้าลอยอยู่!)
                level.playSound(null, tornado.pos.x, tornado.pos.y + 2.0, tornado.pos.z,
                    SoundEvents.WARDEN_SONIC_BOOM, SoundSource.PLAYERS, 1.3f, 1.15f);
                level.playSound(null, tornado.pos.x, tornado.pos.y + 2.0, tornado.pos.z,
                    SoundEvents.BREEZE_WIND_CHARGE_BURST.value(), SoundSource.PLAYERS, 1.4f, 0.85f);

                level.sendParticles(ParticleTypes.GUST_EMITTER_LARGE,
                    tornado.pos.x, tornado.pos.y + 2.5, tornado.pos.z, 3, 1.5, 1.5, 1.5, 0.0);
                level.sendParticles(ParticleTypes.SONIC_BOOM,
                    tornado.pos.x, tornado.pos.y + 3.0, tornado.pos.z, 5, 1.8, 1.8, 1.8, 0.0);

                double blastRadius = 5.5 * tornado.multiplier;
                AABB blastArea = new AABB(
                    tornado.pos.x - blastRadius, tornado.pos.y - 1.0, tornado.pos.z - blastRadius,
                    tornado.pos.x + blastRadius, tornado.pos.y + 12.0, tornado.pos.z + blastRadius
                );
                List<LivingEntity> victims = level.getEntitiesOfClass(
                    LivingEntity.class, blastArea,
                    e -> e != owner && e.isAlive() && !e.isSpectator()
                );

                for (LivingEntity target : victims) {
                    boolean airCrit = !target.onGround();
                    float finalDamage = (float) (6.0 * tornado.multiplier * (airCrit ? 1.5 : 1.0));
                    var dmgSource = owner != null
                        ? level.damageSources().playerAttack(owner)
                        : level.damageSources().magic();
                    target.hurtServer(level, dmgSource, finalDamage);

                    // เหวี่ยงลงพื้นแรงๆ
                    Vec3 away = new Vec3(target.getX() - tornado.pos.x, 0.0, target.getZ() - tornado.pos.z);
                    Vec3 dir = away.lengthSqr() > 0.01 ? away.normalize() : new Vec3(0, 0, 1);
                    target.setDeltaMovement(dir.x * 1.1, -0.85, dir.z * 1.1);
                    target.syncVelocity = true;

                    if (airCrit) {
                        triggerTailwindMomentum(level, owner);
                        level.sendParticles(ParticleTypes.CRIT,
                            target.getX(), target.getY() + 1.0, target.getZ(), 18, 0.4, 0.5, 0.4, 0.2);
                        level.playSound(null, target.getX(), target.getY(), target.getZ(),
                            SoundEvents.MACE_SMASH_AIR, SoundSource.PLAYERS, 1.0f, 1.2f);
                    }
                }
                it.remove();
            }
        }
    }

    // ==========================================
    // Passive โจมตีปกติ: คอมโบ 3 ฮิต — กระโชกงัดเวหา (ฮิตที่ 3 งัดศัตรูลอยฟ้า +3.0D)
    // ==========================================
    @Override
    public void hurtEnemy(ItemStack stack, LivingEntity target, LivingEntity attacker) {
        super.hurtEnemy(stack, target, attacker);

        if (!(attacker instanceof Player player) || !(attacker.level() instanceof ServerLevel serverLevel)) {
            return;
        }
        if (!ElementalFormManager.isTransformedAs(player, ElementalForm.WIND)) {
            return;
        }

        tryFireSlashWave(serverLevel, player);
        int hitCount = HIT_COMBO_COUNT.getOrDefault(player.getUUID(), 0) + 1;
        if (hitCount >= 3) {
            HIT_COMBO_COUNT.put(player.getUUID(), 0);
            double multiplier = !player.onGround() ? 1.15 : 1.0;
            float bonusDamage = (float) (3.0 * multiplier);

            target.hurtServer(serverLevel, serverLevel.damageSources().playerAttack(player), bonusDamage);
            Vec3 currentVel = target.getDeltaMovement();
            target.setDeltaMovement(currentVel.x * 0.4, 0.85 * multiplier, currentVel.z * 0.4);
            target.syncVelocity = true;

            serverLevel.sendParticles(ParticleTypes.GUST_EMITTER_SMALL, target.getX(), target.getY() + 0.5, target.getZ(), 2, 0.3, 0.2, 0.3, 0.0);
            serverLevel.sendParticles(ParticleTypes.CLOUD, target.getX(), target.getY() + 0.7, target.getZ(), 14, 0.45, 0.4, 0.45, 0.08);
            serverLevel.sendParticles(ParticleTypes.SWEEP_ATTACK, target.getX(), target.getY() + 1.0, target.getZ(), 2, 0.25, 0.25, 0.25, 0.0);
            serverLevel.playSound(null, target.getX(), target.getY(), target.getZ(),
                SoundEvents.BREEZE_WIND_CHARGE_BURST.value(), SoundSource.PLAYERS, 1.0f, 1.35f);
        } else {
            HIT_COMBO_COUNT.put(player.getUUID(), hitCount);
            serverLevel.sendParticles(ParticleTypes.CLOUD, target.getX(), target.getY() + 0.9, target.getZ(), 5, 0.25, 0.25, 0.25, 0.03);
            serverLevel.playSound(null, target.getX(), target.getY(), target.getZ(),
                SoundEvents.BREEZE_INHALE, SoundSource.PLAYERS, 0.45f, 1.1f + hitCount * 0.2f);
        }
    }

    // ==========================================
    // Tooltip คำอธิบายสกิล
    // ==========================================
    @SuppressWarnings("deprecation")
    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, TooltipDisplay displayComponent, Consumer<Component> textConsumer, TooltipFlag flag) {
        textConsumer.accept(Component.literal("✦ ธาตุลม (Wind Element)").withStyle(ChatFormatting.AQUA, ChatFormatting.BOLD));
        textConsumer.accept(Component.literal("• Passive บนพื้น: Regen I, Speed I, Jump Boost II (ขณะชาร์จได้ Resistance III)").withStyle(ChatFormatting.GRAY));
        textConsumer.accept(Component.literal("• Passive กลางอากาศ: Strength II + ไม่เจ็บตกที่สูง (+พลังสกิล 15%) | Air Crit ทุกครั้ง -> Speed II 3 วิ + ฮีล 0.5♥ (Tailwind)").withStyle(ChatFormatting.GRAY));
        textConsumer.accept(Component.literal("• คลิกซ้าย (Passive คลื่นดาบแนวตัด 2x1): ปกติ=คลื่นลม | Shift=คลื่นสุญญากาศ (ดูดเข้าหาตัว+ยกลอยเปิด Air Crit)").withStyle(ChatFormatting.AQUA));
        textConsumer.accept(Component.literal("• คอมโบ 3 ฮิต (กระโชกงัดเวหา): ฟันฮิตที่ 3 งัดศัตรูลอยฟ้า +3.0D เปิดจังหวะ Air Crit (+50%)").withStyle(ChatFormatting.YELLOW));
        textConsumer.accept(Component.literal(""));
        textConsumer.accept(Component.literal("• คลิกขวา (บนพื้น): กระสุนวายุทะลวง (Cyclone Bolt) ระเบิดงัดศัตรูลอย 3 บล็อก +3.5D (CD 1 วิ) / ก้มพื้น: วายุทะยานฟ้า").withStyle(ChatFormatting.WHITE));
        textConsumer.accept(Component.literal("• วิ่ง + คลิกขวา (ไม่ย่อ, สูง < 3 บล็อก): วายุพุ่งทะลวง 3.5D (Air Crit +50%) หลบหลีก+งัดลอย (CD 1.1 วิ) | สูง ≥ 3 บล็อก -> ดิ่งทุ่มกระแทกวายุ").withStyle(ChatFormatting.AQUA));
        textConsumer.accept(Component.literal("• คลิกขวา (กลางอากาศ มองตรง/เงย): Riptide Dash + Gust 4.0D (Air Crit 6.0D)").withStyle(ChatFormatting.AQUA));
        textConsumer.accept(Component.literal("• คลิกขวา (กลางอากาศ ก้มหน้า): ดิ่งทุ่มกระแทกระเบิดคมมีดวายุ 8 ทิศ 360° + Sonic Boom 6-8.5D (Air Crit +50%)").withStyle(ChatFormatting.AQUA));
        textConsumer.accept(Component.literal("• คลิกขวาค้าง (สูงสุด 3 วิ): ม่านลมสะท้อน ปัดกระสุน + ปล่อยมือระเบิดสวนกลับ 3.5-7D (+2D ต่อกระสุนที่ปัดได้)").withStyle(ChatFormatting.YELLOW));
        textConsumer.accept(Component.literal("• ย่อ + ก้มหน้า + คลิกขวา: ผลักศัตรู 4.5 บล็อก งัดลอย + 4.0D + Wither II (CD 3 วิ)").withStyle(ChatFormatting.GREEN));
        textConsumer.accept(Component.literal("• ย่อ + คลิกขวาปล่อยไว: บนพื้น=สุญญากาศรวบเวหา (+3.0D) | กลางอากาศ=ก้าววายุ (Double Jump + ฟาดคลื่นลมใต้เท้า 360°)").withStyle(ChatFormatting.GREEN));
        textConsumer.accept(Component.literal("• ย่อ + คลิกขวาค้าง (1.5 วิ แล้วปล่อย): คมมีดวายุ 3 แฉก รูปพัด 14 บล็อก ดาเมจ 6.0D (Air Crit 9.0D, CD 3 วิ)").withStyle(ChatFormatting.GOLD));
        textConsumer.accept(Component.literal("• ย่อ + คลิกขวาค้างเต็ม (2.5 วิ): พายุหมุนพระพาย สูง 10 บล็อก กวาดไปข้างหน้า 12 บล็อก ดูดลอยแล้วระเบิดปิดฉาก (CD 5 วิ)").withStyle(ChatFormatting.LIGHT_PURPLE));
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
            return LIVE_CHARGE_BAR_COLOR.getOrDefault(getChargeKey(stack), COLOR_WIND_FULL);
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
    // ตั้งค่าแอนิเมชันและ Passive Skills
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

        if (!ElementalFormManager.isTransformedAs(player, ElementalForm.WIND)) {
            WAS_SWINGING.remove(player.getUUID());
            return;
        }

        boolean isHolding = slot == EquipmentSlot.MAINHAND || slot == EquipmentSlot.OFFHAND;

        // ตรวจจับการฟาดคลิกซ้ายกลางอากาศ (ปล่อยคลื่นดาบลมแนวตัด)
        if (slot == EquipmentSlot.MAINHAND) {
            boolean swingingNow = player.isSwinging();
            boolean wasSwinging = Boolean.TRUE.equals(WAS_SWINGING.put(player.getUUID(), swingingNow));
            if (swingingNow && !wasSwinging && !player.isUsingItem() && !player.isSpectator()) {
                tryFireSlashWave(level, player);
            }
        }

        // ตรวจจับการดิ่งทุ่มกระแทกพื้นของสกิลดิ่งวายุ 8 ทิศ
        WindDropState drop = ACTIVE_WIND_DROPS.get(player.getUUID());
        if (drop != null) {
            player.resetFallDistance();
            level.sendParticles(ParticleTypes.GUST, player.getX(), player.getY() + 0.8, player.getZ(), 2, 0.35, 0.35, 0.35, 0.05);
            level.sendParticles(ParticleTypes.CLOUD, player.getX(), player.getY() + 0.8, player.getZ(), 4, 0.35, 0.35, 0.35, 0.04);
            if (level.getGameTime() % 2 == 0) {
                level.sendParticles(ParticleTypes.SWEEP_ATTACK, player.getX(), player.getY() + 0.7, player.getZ(), 1, 0.25, 0.25, 0.25, 0.0);
            }

            if (player.onGround() || player.isInWater() || level.getGameTime() >= drop.expireTick()) {
                ACTIVE_WIND_DROPS.remove(player.getUUID());
                if (player.isAutoSpinAttack()) {
                    player.startAutoSpinAttack(1, 0.0f, ItemStack.EMPTY);
                }
                if (player.onGround()) {
                    triggerAerialGaleDropImpact(level, player, drop.startY(), drop.multiplier());
                }
            }
        } else if (isHolding && player.isAutoSpinAttack()) {
            level.sendParticles(ParticleTypes.GUST, player.getX(), player.getY() + 1.0, player.getZ(), 2, 0.3, 0.3, 0.3, 0.05);
            level.sendParticles(ParticleTypes.CLOUD, player.getX(), player.getY() + 1.0, player.getZ(), 2, 0.25, 0.25, 0.25, 0.03);
            if (level.getGameTime() % 3 == 0) {
                level.sendParticles(ParticleTypes.SONIC_BOOM, player.getX(), player.getY() + 1.0, player.getZ(), 1, 0.2, 0.2, 0.2, 0.0);
            }
        }

        // ออร่าสายลมหมุนรอบเท้าเมื่อถือดาบ
        if (isHolding && !player.hasEffect(MobEffects.INVISIBILITY) && level.getGameTime() % 6 == 0) {
            double angle = (level.getGameTime() * 0.28) % (Math.PI * 2.0);
            double ox = Math.cos(angle) * 0.75;
            double oz = Math.sin(angle) * 0.75;
            level.sendParticles(ParticleTypes.CLOUD, player.getX() + ox, player.getY() + 0.25, player.getZ() + oz, 1, 0.04, 0.04, 0.04, 0.01);
            level.sendParticles(ParticleTypes.CLOUD, player.getX() - ox, player.getY() + 0.25, player.getZ() - oz, 1, 0.04, 0.04, 0.04, 0.01);
        }

        if (!player.onGround()) {
            player.resetFallDistance();
        }

        if (level.getGameTime() % 5 != 0) {
            return;
        }

        if (player.onGround()) {
            MobEffectInstance regen = player.getEffect(MobEffects.REGENERATION);
            if (regen == null || regen.getDuration() < 55) {
                player.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 100, 0, true, false, true));
            }
            player.addEffect(new MobEffectInstance(MobEffects.SPEED, 20, 0, true, false, true));
            player.addEffect(new MobEffectInstance(MobEffects.JUMP_BOOST, 20, 1, true, false, true));
        } else {
            player.addEffect(new MobEffectInstance(MobEffects.STRENGTH, 20, 1, true, false, true));
        }
    }

    // ==========================================
    // เริ่มกดใช้ & ระหว่างกดค้าง
    // ==========================================
    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        if (!ElementalFormManager.isTransformedAs(player, ElementalForm.WIND)) {
            return InteractionResult.PASS;
        }
        ItemStack stack = player.getItemInHand(hand);
        double multiplier = !player.onGround() ? 1.15 : 1.0;

        // สกิล 2 (อัปเกรด): ย่อ + ก้มหน้า (>= 45 องศา) + คลิกขวา -> ผลักศัตรู 4.5 บล็อก งัดลอย + 4.0D + Wither II ทันที
        if (player.isShiftKeyDown() && player.getXRot() >= 45.0F) {
            if (level instanceof ServerLevel serverLevel) {
                boolean success = castWindPush(serverLevel, player, stack, multiplier);
                return success ? InteractionResult.SUCCESS : InteractionResult.PASS;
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

        // สกิลวายุพุ่งทะลวง / ดิ่งทุ่มกระแทกวายุ: วิ่ง (sprinting) + คลิกขวา + ไม่ได้กดย่อ (!isShiftKeyDown)
        // กลางอากาศ + ก้มหน้า (>= 30°) หรือสูง >= 3 บล็อก -> ดิ่งทุ่มกระแทกวายุ 8 ทิศ (Aerial Gale Drop) ทันที
        // บนพื้น/ต่ำกว่า 3 บล็อก (และไม่ได้ก้มหน้า >= 30°) -> วายุพุ่งทะลวง (Wind Dash)
        if (player.isSprinting() && !player.isShiftKeyDown()) {
            boolean lookDownInAir = !player.onGround() && player.getXRot() >= 30.0F;
            boolean highInAir = isHighAboveGround(level, player, 3.0);
            if (lookDownInAir || highInAir) {
                if (level instanceof ServerLevel serverLevel) {
                    startAerialGaleDrop(serverLevel, player, stack, multiplier);
                }
                lockMap.put(player.getUUID(), now);
                return InteractionResult.SUCCESS;
            } else if (player.getXRot() < 30.0F) {
                if (level instanceof ServerLevel serverLevel) {
                    castWindDash(serverLevel, player, stack, multiplier);
                }
                lockMap.put(player.getUUID(), now);
                return InteractionResult.SUCCESS;
            }
        }

        if (!level.isClientSide()) {
            DEFLECT_COUNT.put(player.getUUID(), 0);
        }

        player.startUsingItem(hand);
        return InteractionResult.CONSUME;
    }

    @Override
    public void onUseTick(Level level, LivingEntity entity, ItemStack stack, int remainingUseDuration) {
        if (!(entity instanceof Player player)) {
            return;
        }
        if (!ElementalFormManager.isTransformedAs(player, ElementalForm.WIND)) {
            clearLiveCharge(stack);
            return;
        }

        int usedTicks = getUseDuration(stack, entity) - remainingUseDuration;
        Map<UUID, Long> lockMap = level.isClientSide() ? HOLD_LOCK_CLIENT : HOLD_LOCK_SERVER;
        double multiplier = !player.onGround() ? 1.15 : 1.0;

        // ระหว่างกดใช้/ชาร์จ -> ได้รับ Resistance III (amplifier 2)
        if (!level.isClientSide()) {
            player.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, 12, 2, true, false, true));
        }
        if (level instanceof ServerLevel chantSl && usedTicks >= 4 && usedTicks % 2 == 0) {
            ElementalVfx.playChantCircle(chantSl, player, ElementalVfx.Theme.WIND, usedTicks);
        }

        if (player.isShiftKeyDown()) {
            // ==================== ชาร์จ 2 ขั้น: 30 ticks (คมมีดวายุ) -> 50 ticks (พายุหมุนพระพาย) ====================
            if (usedTicks >= 5 && usedTicks < 50) {
                float ratio = usedTicks / 50.0F;
                int barColor = usedTicks < 30
                    ? lerpColor(COLOR_WIND_START, COLOR_WIND_FULL, usedTicks / 30.0F)
                    : lerpColor(COLOR_WIND_FULL, COLOR_TORNADO_FULL, (usedTicks - 30.0F) / 20.0F);
                setLiveCharge(stack, ratio, barColor);
            }

            if (level instanceof ServerLevel serverLevel && usedTicks >= 8 && usedTicks < 50) {
                if (usedTicks == 30) {
                    // เสียงแจ้งเตือนว่าพร้อมปล่อยคมมีดวายุแล้ว (หรือชาร์จต่อเพื่อพายุหมุน!)
                    serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
                        SoundEvents.BREEZE_WIND_CHARGE_BURST.value(), SoundSource.PLAYERS, 0.7f, 1.6f);
                    serverLevel.sendParticles(ParticleTypes.GUST, player.getX(), player.getY() + 1.0, player.getZ(), 6, 0.5, 0.4, 0.5, 0.05);
                } else if (usedTicks % 6 == 0) {
                    serverLevel.sendParticles(ParticleTypes.CLOUD, player.getX(), player.getY() + 1.0, player.getZ(), 5, 0.4, 0.3, 0.4, 0.03);
                    serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
                        SoundEvents.BREEZE_INHALE, SoundSource.PLAYERS, 0.5f, 1.0f + (usedTicks / 50.0f) * 0.6f);
                }
            }

            // ครบ 2.5 วิ (50 ticks) -> ปล่อยพายุหมุนพระพายอัตโนมัติ!
            if (usedTicks >= 50) {
                if (level instanceof ServerLevel serverLevel) {
                    clearChargeResistance(player);
                    castTempestTornado(serverLevel, player, stack, multiplier);
                }
                clearLiveCharge(stack);
                lockMap.put(player.getUUID(), level.getGameTime());
                player.stopUsingItem();
            }
        } else {
            // ==================== สกิล 3: คลิกขวาค้าง (สูงสุด 3 วิ / 60 ticks) -> ม่านลมสะท้อน ====================
            int maxDeflectTicks = 60;
            if (usedTicks >= 8 && usedTicks < maxDeflectTicks) {
                player.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING, 20, 0, true, false, true));
                float remainRatio = 1.0F - ((usedTicks - 8.0F) / (maxDeflectTicks - 8.0F));
                setLiveCharge(stack, remainRatio, lerpColor(COLOR_DEFLECT_LOW, COLOR_DEFLECT_FULL, remainRatio));

                if (level instanceof ServerLevel serverLevel) {
                    runWindDeflect(serverLevel, player, multiplier, usedTicks);
                }
            }

            if (usedTicks >= maxDeflectTicks) {
                if (level instanceof ServerLevel serverLevel) {
                    clearChargeResistance(player);
                    triggerWindDeflectBurst(serverLevel, player, multiplier, usedTicks);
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

        if (!ElementalFormManager.isTransformedAs(player, ElementalForm.WIND)) {
            DEFLECT_COUNT.remove(player.getUUID());
            return false;
        }

        int usedTicks = getUseDuration(stack, entity) - timeLeft;
        double multiplier = !player.onGround() ? 1.15 : 1.0;

        if (player.isShiftKeyDown()) {
            DEFLECT_COUNT.remove(player.getUUID());
            if (usedTicks < 12) {
                // ย่อ + คลิกขวาปล่อยไว: กลางอากาศ -> ก้าววายุ (Double Jump) | บนพื้น -> สุญญากาศรวบเวหา
                if (!player.onGround()) {
                    return castSkyStep(serverLevel, player, stack, multiplier);
                }
                return castVacuumLift(serverLevel, player, stack, multiplier);
            } else if (usedTicks >= 30 && usedTicks < 50) {
                // ปล่อยมือช่วง 1.5 - 2.4 วิ (30 - 49 ticks) -> คมมีดวายุ (Gale Slash)
                castGaleSlash(serverLevel, player, stack, multiplier);
                return true;
            }
        } else {
            if (usedTicks < 8) {
                DEFLECT_COUNT.remove(player.getUUID());
                if (!player.onGround()) {
                    // กลางอากาศ + ก้มหน้า (>= 30°) -> ดิ่งทุ่มกระแทกระเบิดคมมีดวายุ 8 ทิศ 360° (ติดเสมอแม้กด Sprinting ค้าง) / มองตรง-เงย -> Air Dash
                    if (player.getXRot() >= 30.0F) {
                        return startAerialGaleDrop(serverLevel, player, stack, multiplier);
                    }
                    return castAirDash(serverLevel, player, stack, multiplier);
                } else {
                    // บนพื้น + ก้มหน้าลงพื้น (>= 35°) -> วายุทะยานฟ้า (ระเบิดลมดีดตัว + เป่าศัตรูลอย)
                    Vec3 eyePos = player.getEyePosition();
                    Vec3 lookVec = player.getLookAngle().normalize();
                    BlockHitResult blockHit = serverLevel.clip(new ClipContext(
                        eyePos, eyePos.add(lookVec.scale(4.5)),
                        ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player
                    ));
                    if (player.getXRot() >= 35.0F && blockHit.getType() == HitResult.Type.BLOCK) {
                        return castUpdraftLaunch(serverLevel, player, stack, blockHit.getLocation(), lookVec, multiplier);
                    }
                    return castWindCharge(serverLevel, player, stack, multiplier);
                }
            } else {
                // ปล่อยมือจากม่านลมสะท้อน -> ระเบิดลมสวนกลับ (Counter Burst)!
                triggerWindDeflectBurst(serverLevel, player, multiplier, usedTicks);
                player.getCooldowns().addCooldown(stack, 30);
                return true;
            }
        }

        return false;
    }

    // ==================== สกิลวายุพุ่งทะลวง (วิ่ง + คลิกขวา ไม่ย่อ, สูง < 3 บล็อก — พุ่งไว หลบหลีกเก่ง + CD สั้น 1.1 วิ) ====================
    private boolean castWindDash(ServerLevel serverLevel, Player player, ItemStack stack, double multiplier) {
        SkillAnimManager.play(player, SkillAnim.DASH_THRUST);
        ElementalVfx.playDashAfterimage(serverLevel, player, ElementalVfx.Theme.WIND);
        Vec3 look = player.getLookAngle();
        Vec3 horizLook = new Vec3(look.x, 0.0, look.z);
        horizLook = horizLook.lengthSqr() > 1.0E-4 ? horizLook.normalize() : new Vec3(0, 0, 1);

        Vec3 startPos = player.position().add(0.0, 0.9, 0.0);
        float baseDamage = (float) (3.5 * multiplier);
        Set<LivingEntity> hitTargets = new HashSet<>();

        // เกลียวสายลมพุ่งทะลวงไกล 6.5 บล็อก + ตัดเฉือนศัตรูตามแนวพุ่ง
        Vec3 rightVec = new Vec3(-horizLook.z, 0.0, horizLook.x);
        for (double d = 0.5; d <= 6.5 * multiplier; d += 0.5) {
            Vec3 pt = startPos.add(horizLook.scale(d));
            double wing = Math.sin(d * 1.5) * 0.7;
            Vec3 p1 = pt.add(rightVec.scale(wing));
            Vec3 p2 = pt.subtract(rightVec.scale(wing));

            serverLevel.sendParticles(ParticleTypes.CLOUD, p1.x, p1.y, p1.z, 3, 0.14, 0.16, 0.14, 0.05);
            serverLevel.sendParticles(ParticleTypes.GUST, p2.x, p2.y, p2.z, 1, 0.12, 0.14, 0.12, 0.03);
            if (d % 1.5 < 0.5) {
                serverLevel.sendParticles(ParticleTypes.SWEEP_ATTACK, pt.x, pt.y + 0.1, pt.z, 1, 0.15, 0.15, 0.15, 0.0);
            }

            AABB hitBox = new AABB(pt.x - 1.15, pt.y - 1.0, pt.z - 1.15, pt.x + 1.15, pt.y + 1.2, pt.z + 1.15);
            for (LivingEntity target : serverLevel.getEntitiesOfClass(LivingEntity.class, hitBox, e -> e != player && e.isAlive())) {
                if (hitTargets.add(target)) {
                    boolean airCrit = !target.onGround();
                    float finalDamage = airCrit ? baseDamage * 1.5f : baseDamage;
                    target.hurtServer(serverLevel, serverLevel.damageSources().playerAttack(player), finalDamage);

                    // งัดศัตรูขึ้นเบาๆ เพื่อต่อคอมโบกลางอากาศ (Air Crit)
                    target.setDeltaMovement(horizLook.x * 0.45, 0.55 * multiplier, horizLook.z * 0.45);
                    target.syncVelocity = true;

                    if (airCrit) {
                        triggerTailwindMomentum(serverLevel, player);
                        serverLevel.sendParticles(ParticleTypes.CRIT, target.getX(), target.getY() + 1.0, target.getZ(), 16, 0.4, 0.5, 0.4, 0.2);
                        serverLevel.playSound(null, target.getX(), target.getY(), target.getZ(),
                            SoundEvents.MACE_SMASH_AIR, SoundSource.PLAYERS, 1.0f, 1.3f);
                    }
                }
            }
        }

        // พุ่งแรงและคล่องตัวกว่าธาตุไฟ + ช่วงพริบตาหลบหลีก (ล่องหน + ลดดาเมจชั่วครู่ + Speed II)
        player.setDeltaMovement(horizLook.x * 1.95 * multiplier, 0.32, horizLook.z * 1.95 * multiplier);
        player.syncVelocity = true;
        player.resetFallDistance();
        player.addEffect(new MobEffectInstance(MobEffects.SPEED, 50, 1, true, false, true));
        
        player.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, 8, 1, true, false, true));

        serverLevel.sendParticles(ParticleTypes.GUST_EMITTER_SMALL, startPos.x, startPos.y, startPos.z, 2, 0.3, 0.3, 0.3, 0.0);

        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.TRIDENT_RIPTIDE_1.value(), SoundSource.PLAYERS, 1.1f, 1.45f);
        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.BREEZE_WIND_CHARGE_BURST.value(), SoundSource.PLAYERS, 1.2f, 1.35f);
        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.PLAYERS, 1.0f, 1.3f);

        player.getCooldowns().addCooldown(stack, 22); // CD 1.1 วิ (ไวกว่า Flame Dash ที่ 1.75 วิ)
        return true;
    }

    // ==================== สกิลใหม่: ย่อ + คลิกขวาปล่อยไว -> สุญญากาศรวบเวหา (ดูดรวม + ยกลอยค้าง Setup Air Crit!) ====================
    private boolean castVacuumLift(ServerLevel serverLevel, Player player, ItemStack stack, double multiplier) {
        SkillAnimManager.play(player, SkillAnim.WIND_WHIRL_SPIN);
        ElementalVfx.playWindVortexCrown(serverLevel, player.position(), 3.6);
        Vec3 eyePos = player.getEyePosition();
        Vec3 look = player.getLookAngle().normalize();
        Vec3 horizLook = new Vec3(look.x, 0.0, look.z);
        horizLook = horizLook.lengthSqr() > 1.0E-4 ? horizLook.normalize() : new Vec3(0, 0, 1);

        Vec3 desiredCenter = player.position().add(horizLook.scale(4.5));
        BlockHitResult wallCheck = serverLevel.clip(new ClipContext(
            eyePos, eyePos.add(horizLook.scale(4.5)),
            ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player
        ));
        Vec3 center = wallCheck.getType() != HitResult.Type.MISS
            ? wallCheck.getLocation().subtract(horizLook.scale(0.8))
            : desiredCenter;

        double pullRadius = 8.5 * multiplier;
        float damage = (float) (3.0 * multiplier);

        serverLevel.playSound(null, center.x, center.y + 1.0, center.z,
            SoundEvents.BREEZE_INHALE, SoundSource.PLAYERS, 1.35f, 0.85f);
        serverLevel.playSound(null, center.x, center.y + 1.0, center.z,
            SoundEvents.BREEZE_WHIRL, SoundSource.PLAYERS, 1.2f, 1.15f);
        serverLevel.sendParticles(ParticleTypes.GUST_EMITTER_SMALL, center.x, center.y + 1.0, center.z, 3, 0.6, 0.5, 0.6, 0.0);

        // วงแหวนกระแสลมวนดูดเข้าศูนย์กลาง
        for (int i = 0; i < 20; i++) {
            double angle = (2.0 * Math.PI * i) / 20.0;
            double r = 3.2;
            double px = center.x + Math.cos(angle) * r;
            double pz = center.z + Math.sin(angle) * r;
            serverLevel.sendParticles(ParticleTypes.CLOUD, px, center.y + 0.6 + (i % 3) * 0.4, pz, 2, 0.15, 0.15, 0.15, 0.03);
            if (i % 4 == 0) {
                serverLevel.sendParticles(ParticleTypes.SWEEP_ATTACK, center.x + Math.cos(angle) * 1.4, center.y + 1.2, center.z + Math.sin(angle) * 1.4, 1, 0.1, 0.1, 0.1, 0.0);
            }
        }

        AABB area = new AABB(
            center.x - pullRadius, center.y - 3.0, center.z - pullRadius,
            center.x + pullRadius, center.y + 5.0, center.z + pullRadius
        );
        List<LivingEntity> targets = serverLevel.getEntitiesOfClass(
            LivingEntity.class, area,
            e -> e != player && e.isAlive() && !e.isSpectator()
        );

        for (LivingEntity target : targets) {
            Vec3 toCenter = new Vec3(center.x - target.getX(), 0.0, center.z - target.getZ());
            double dist = toCenter.length();
            Vec3 pull = dist > 0.3 ? toCenter.normalize().scale(Math.min(dist * 0.28, 1.35)) : Vec3.ZERO;

            target.hurtServer(serverLevel, serverLevel.damageSources().playerAttack(player), damage);
            target.setDeltaMovement(pull.x, 0.72 * multiplier, pull.z);
            target.syncVelocity = true;
            // ลอยค้างเบาๆ 0.8 วิ ให้ต่อคอมโบ Air Dash / คมมีดวายุ ติด Air Crit ได้ง่ายๆ
            target.addEffect(new MobEffectInstance(MobEffects.LEVITATION, 16, 0, true, false, true));
            serverLevel.sendParticles(ParticleTypes.GUST, target.getX(), target.getY() + 0.8, target.getZ(), 3, 0.25, 0.25, 0.25, 0.04);
        }

        player.getCooldowns().addCooldown(stack, 30); // CD 2.25 วิ
        return true;
    }

    // ==================== สกิลใหม่: บนพื้น + ก้มหน้าลงพื้น -> วายุทะยานฟ้า (ดีดตัวขึ้นสูง + เป่าศัตรูลอยตาม) ====================
    private boolean castUpdraftLaunch(ServerLevel serverLevel, Player player, ItemStack stack, Vec3 hitPos, Vec3 lookVec, double multiplier) {
        SkillAnimManager.play(player, SkillAnim.LEAP_LAUNCH);
        ElementalVfx.playLaunchRing(serverLevel, player, ElementalVfx.Theme.WIND);
        Vec3 opposite = lookVec.scale(-1.0);
        double horizontalBoost = 1.5 * multiplier;
        double verticalBoost = 1.85 * multiplier;

        player.setDeltaMovement(opposite.x * horizontalBoost, verticalBoost, opposite.z * horizontalBoost);
        player.syncVelocity = true;
        player.resetFallDistance();

        serverLevel.sendParticles(ParticleTypes.GUST_EMITTER_LARGE, hitPos.x, hitPos.y + 0.4, hitPos.z, 2, 0.4, 0.2, 0.4, 0.0);
        serverLevel.sendParticles(ParticleTypes.CLOUD, hitPos.x, hitPos.y + 0.35, hitPos.z, 24, 0.8, 0.35, 0.8, 0.12);
        serverLevel.sendParticles(ParticleTypes.GUST, hitPos.x, hitPos.y + 0.4, hitPos.z, 10, 0.7, 0.3, 0.7, 0.08);
        serverLevel.sendParticles(ParticleTypes.SWEEP_ATTACK, hitPos.x, hitPos.y + 0.5, hitPos.z, 4, 0.9, 0.2, 0.9, 0.0);

        serverLevel.playSound(null, hitPos.x, hitPos.y, hitPos.z,
            SoundEvents.BREEZE_WIND_CHARGE_BURST.value(), SoundSource.PLAYERS, 1.3f, 1.05f);
        serverLevel.playSound(null, hitPos.x, hitPos.y, hitPos.z,
            SoundEvents.BREEZE_WHIRL, SoundSource.PLAYERS, 1.1f, 1.2f);
        serverLevel.playSound(null, hitPos.x, hitPos.y, hitPos.z,
            SoundEvents.WIND_CHARGE_THROW, SoundSource.PLAYERS, 1.0f, 0.9f);

        // เป่าศัตรูรอบจุดดีดให้ลอยขึ้นฟ้าไปด้วยเพื่อไล่ฟัน Air Crit กลางอากาศ
        double radius = 4.0 * multiplier;
        float damage = (float) (3.5 * multiplier);
        AABB area = new AABB(
            hitPos.x - radius, hitPos.y - 1.5, hitPos.z - radius,
            hitPos.x + radius, hitPos.y + 2.5, hitPos.z + radius
        );
        List<LivingEntity> targets = serverLevel.getEntitiesOfClass(
            LivingEntity.class, area,
            target -> target != player && target.isAlive()
        );
        for (LivingEntity target : targets) {
            target.hurtServer(serverLevel, serverLevel.damageSources().playerAttack(player), damage);
            Vec3 away = new Vec3(target.getX() - hitPos.x, 0.0, target.getZ() - hitPos.z);
            Vec3 dir = away.lengthSqr() > 0.01 ? away.normalize() : Vec3.ZERO;
            target.setDeltaMovement(dir.x * 0.45, 1.05 * multiplier, dir.z * 0.45);
            target.syncVelocity = true;
        }

        // คูลดาวน์สั้น (0.7 วิ) เพื่อให้ต่อคอมโบกลางอากาศได้ทันที
        player.getCooldowns().addCooldown(stack, 15);
        return true;
    }

    // ==================== สกิลใหม่: กลางอากาศ + ก้มหน้า (>= 30°) หรือวิ่งสูง >= 3 บล็อก -> ดิ่งทุ่มกระแทกระเบิดคมมีดวายุ 8 ทิศ 360° (Air Crit +50%) ====================
    private boolean startAerialGaleDrop(ServerLevel serverLevel, Player player, ItemStack stack, double multiplier) {
        SkillAnimManager.play(player, SkillAnim.DIVE_HOLD);
        ElementalVfx.playDiveStart(serverLevel, player, ElementalVfx.Theme.WIND);
        Vec3 look = player.getLookAngle().normalize();
        double diveY = Math.min(look.y, -0.7);
        Vec3 diveDir = new Vec3(look.x, diveY, look.z).normalize();

        player.setDeltaMovement(diveDir.scale(2.05));
        player.syncVelocity = true;
        player.resetFallDistance();
        player.startAutoSpinAttack(12, 0.0f, stack);

        ACTIVE_WIND_DROPS.put(player.getUUID(), new WindDropState(
            player.getY(), multiplier, serverLevel.getGameTime() + 55
        ));

        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.BREEZE_WHIRL, SoundSource.PLAYERS, 1.2f, 1.25f);
        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.WIND_CHARGE_THROW, SoundSource.PLAYERS, 1.1f, 0.85f);

        player.getCooldowns().addCooldown(stack, 30); // CD 1.5 วิ
        return true;
    }

    private void triggerAerialGaleDropImpact(ServerLevel serverLevel, Player player, double startY, double multiplier) {
        SkillAnimManager.play(player, SkillAnim.SLAM_IMPACT);
        ElementalVfx.playSlamMandala(serverLevel, player.position(), ElementalVfx.Theme.WIND, 4.8);
        double dropHeight = Math.max(0.0, startY - player.getY());
        double heightRatio = Math.clamp(dropHeight / 12.0, 0.0, 1.0);
        double radius = 7.0 * multiplier;
        float baseDamage = (float) ((6.0 + heightRatio * 2.5) * multiplier); // 6.0D - 8.5D (Air Crit +50% -> 9.0D - 12.75D)

        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.WARDEN_SONIC_BOOM, SoundSource.PLAYERS, 1.2f, 1.25f);
        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.PLAYERS, 1.4f, 1.15f);
        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.BREEZE_WIND_CHARGE_BURST.value(), SoundSource.PLAYERS, 1.4f, 0.95f);
        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.MACE_SMASH_AIR, SoundSource.PLAYERS, 1.1f, 1.1f);

        serverLevel.sendParticles(ParticleTypes.GUST_EMITTER_LARGE, player.getX(), player.getY() + 0.6, player.getZ(), 2, 0.6, 0.3, 0.6, 0.0);
        serverLevel.sendParticles(ParticleTypes.SONIC_BOOM, player.getX(), player.getY() + 0.9, player.getZ(), 3, 0.8, 0.3, 0.8, 0.0);

        // ระเบิดเส้นคมมีดวายุพุ่งเฉือน 8 ทิศ 360° รอบจุดตกกระแทก
        int directions = 8;
        for (int dir = 0; dir < directions; dir++) {
            double angle = (2.0 * Math.PI * dir) / directions;
            double dx = Math.cos(angle);
            double dz = Math.sin(angle);
            for (double step = 1.4; step <= radius; step += 1.4) {
                double px = player.getX() + dx * step;
                double py = player.getY() + 0.65;
                double pz = player.getZ() + dz * step;
                serverLevel.sendParticles(ParticleTypes.SWEEP_ATTACK, px, py, pz, 1, 0.12, 0.12, 0.12, 0.0);
                serverLevel.sendParticles(ParticleTypes.CLOUD, px, py, pz, 2, 0.22, 0.15, 0.22, 0.04);
                if (step >= 2.8) {
                    serverLevel.sendParticles(ParticleTypes.GUST, px, py, pz, 1, 0.2, 0.15, 0.2, 0.03);
                }
            }
        }

        AABB area = player.getBoundingBox().inflate(radius, 4.0, radius);
        List<LivingEntity> targets = serverLevel.getEntitiesOfClass(
            LivingEntity.class, area,
            e -> e != player && e.isAlive() && e.distanceTo(player) <= radius + 0.5
        );

        for (LivingEntity target : targets) {
            boolean airCrit = !target.onGround();
            float finalDamage = airCrit ? baseDamage * 1.5f : baseDamage;
            target.hurtServer(serverLevel, serverLevel.damageSources().playerAttack(player), finalDamage);

            Vec3 away = target.position().subtract(player.position());
            Vec3 horiz = new Vec3(away.x, 0.0, away.z);
            Vec3 dir = horiz.lengthSqr() > 0.001 ? horiz.normalize() : player.getLookAngle();
            target.setDeltaMovement(dir.x * 1.05 * multiplier, 0.72, dir.z * 1.05 * multiplier);
            target.syncVelocity = true;

            if (airCrit) {
                triggerTailwindMomentum(serverLevel, player);
                serverLevel.sendParticles(ParticleTypes.CRIT, target.getX(), target.getY() + 1.0, target.getZ(), 18, 0.4, 0.5, 0.4, 0.2);
                serverLevel.playSound(null, target.getX(), target.getY(), target.getZ(),
                    SoundEvents.MACE_SMASH_AIR, SoundSource.PLAYERS, 1.1f, 1.25f);
            }
        }
    }

    // ==================== ระเบิดลมสวนกลับของสกิล 3 (Counter Burst 3.5-7D + โบนัสปัดกระสุน) ====================
    private void triggerWindDeflectBurst(ServerLevel serverLevel, Player player, double multiplier, int usedTicks) {
        SkillAnimManager.play(player, SkillAnim.CAST_THRUST);
        ElementalVfx.playWindVortexCrown(serverLevel, player.position(), 3.4);
        float holdRatio = Math.clamp((usedTicks - 8.0F) / 52.0F, 0.0F, 1.0F);
        int deflected = DEFLECT_COUNT.getOrDefault(player.getUUID(), 0);
        DEFLECT_COUNT.remove(player.getUUID());

        // ดาเมจ 3.5 - 7.0D ตามเวลาที่ตั้งม่าน + โบนัส +2.0D ต่อกระสุนที่ปัดได้ (สูงสุด 13.0D * multiplier)
        float baseDamage = (float) (Math.min(3.5F + (holdRatio * 3.5F) + (deflected * 2.0F), 13.0F) * multiplier);
        double radius = 5.5 * multiplier;

        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.BREEZE_WIND_CHARGE_BURST.value(), SoundSource.PLAYERS, 1.4f, 0.95f);
        if (deflected > 0 || holdRatio >= 0.7F) {
            serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.WARDEN_SONIC_BOOM, SoundSource.PLAYERS, 1.0f, 1.3f);
            serverLevel.sendParticles(ParticleTypes.SONIC_BOOM, player.getX(), player.getY() + 1.0, player.getZ(), 1, 0.4, 0.3, 0.4, 0.0);
        }

        serverLevel.sendParticles(ParticleTypes.GUST_EMITTER_LARGE, player.getX(), player.getY() + 1.0, player.getZ(), 1, 0.0, 0.0, 0.0, 0.0);

        int points = 24;
        for (int i = 0; i < points; i++) {
            double angle = 2 * Math.PI * i / points;
            double px = player.getX() + Math.cos(angle) * radius;
            double pz = player.getZ() + Math.sin(angle) * radius;
            serverLevel.sendParticles(ParticleTypes.CLOUD, px, player.getY() + 0.7, pz, 2, 0.2, 0.2, 0.2, 0.04);
            if (i % 2 == 0) {
                serverLevel.sendParticles(ParticleTypes.GUST, px, player.getY() + 0.7, pz, 1, 0.2, 0.2, 0.2, 0.03);
            }
        }

        AABB area = player.getBoundingBox().inflate(radius);
        List<LivingEntity> targets = serverLevel.getEntitiesOfClass(
            LivingEntity.class, area,
            e -> e != player && e.isAlive() && e.distanceTo(player) <= radius
        );
        for (LivingEntity target : targets) {
            boolean airCrit = !target.onGround();
            float finalDamage = airCrit ? baseDamage * 1.5f : baseDamage;
            target.hurtServer(serverLevel, serverLevel.damageSources().playerAttack(player), finalDamage);

            Vec3 away = target.position().subtract(player.position());
            Vec3 horiz = new Vec3(away.x, 0.0, away.z);
            Vec3 dir = horiz.lengthSqr() > 0.001 ? horiz.normalize() : player.getLookAngle();
            target.setDeltaMovement(dir.x * 1.35 * multiplier, 0.55, dir.z * 1.35 * multiplier);
            target.syncVelocity = true;

            if (airCrit) {
                triggerTailwindMomentum(serverLevel, player);
                serverLevel.sendParticles(ParticleTypes.CRIT, target.getX(), target.getY() + 1.0, target.getZ(), 16, 0.4, 0.5, 0.4, 0.2);
                serverLevel.playSound(null, target.getX(), target.getY(), target.getZ(),
                    SoundEvents.MACE_SMASH_AIR, SoundSource.PLAYERS, 1.0f, 1.25f);
            }
        }
    }

    // ==================== สกิลอัลติ: พายุหมุนพระพาย (ย่อ + ค้าง 2.5 วิ) ====================
    private void castTempestTornado(ServerLevel serverLevel, Player player, ItemStack stack, double multiplier) {
        SkillAnimManager.play(player, SkillAnim.WIND_WHIRL_SPIN);
        ElementalVfx.playWindVortexCrown(serverLevel, player.position(), 4.2);
        Vec3 look = player.getLookAngle();
        Vec3 horizLook = new Vec3(look.x, 0.0, look.z);
        horizLook = horizLook.lengthSqr() > 1.0E-4 ? horizLook.normalize() : new Vec3(0, 0, 1);

        Vec3 startPos = player.position().add(horizLook.scale(2.0));
        Vec3 stepVel = horizLook.scale(0.24 * multiplier); // วิ่งไปข้างหน้า ~12 บล็อกใน 50 ticks
        long now = serverLevel.getServer().getTickCount();

        ACTIVE_TORNADOES.add(new ActiveTornado(
            player.getUUID(), serverLevel.dimension(), startPos, stepVel, multiplier, now, now + 50
        ));

        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.BREEZE_WIND_CHARGE_BURST.value(), SoundSource.PLAYERS, 1.5f, 0.7f);
        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.BREEZE_WHIRL, SoundSource.PLAYERS, 1.4f, 0.85f);
        serverLevel.sendParticles(ParticleTypes.GUST_EMITTER_LARGE, startPos.x, startPos.y + 1.0, startPos.z, 2, 0.5, 0.5, 0.5, 0.0);

        player.getCooldowns().addCooldown(stack, 75); // CD 5 วิ
    }

    // ==================== สกิล 1 (อัปเกรด): กระสุนวายุทะลวง (Cyclone Bolt — ระเบิดงัดลอย 3 บล็อก, CD 1 วิ) ====================
    private boolean castWindCharge(ServerLevel serverLevel, Player player, ItemStack stack, double multiplier) {
        SkillAnimManager.play(player, SkillAnim.CAST_THRUST);
        ElementalVfx.playForwardArc(serverLevel, player, ElementalVfx.Theme.WIND);
        Vec3 startPos = new Vec3(player.getX(), player.getEyeY() - 0.1, player.getZ());
        WindCharge windCharge = new WindCharge(player, serverLevel, startPos.x, startPos.y, startPos.z);
        windCharge.shootFromRotation(player, player.getXRot(), player.getYRot(), 0.0f, 1.65f, 0.25f);
        serverLevel.addFreshEntity(windCharge);

        ACTIVE_CYCLONE_BOLTS.add(new TrackedCycloneBolt(
            serverLevel.dimension(), windCharge.getUUID(), player.getUUID(),
            multiplier, (long) serverLevel.getServer().getTickCount() + 60L, startPos
        ));

        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.WIND_CHARGE_THROW, SoundSource.PLAYERS, 1.1f, 1.15f);
        serverLevel.sendParticles(ParticleTypes.CLOUD, startPos.x, startPos.y, startPos.z, 8, 0.2, 0.2, 0.2, 0.04);

        player.getCooldowns().addCooldown(stack, 20);
        return true;
    }

    // ==================== สกิลใหม่: ย่อ + คลิกขวาปล่อยไว (กลางอากาศ) -> ก้าววายุ (Sky Step Double Jump + 360° ใต้เท้า) ====================
    private boolean castSkyStep(ServerLevel serverLevel, Player player, ItemStack stack, double multiplier) {
        SkillAnimManager.play(player, SkillAnim.LEAP_LAUNCH);
        ElementalVfx.playLaunchRing(serverLevel, player, ElementalVfx.Theme.WIND);
        Vec3 look = player.getLookAngle();
        Vec3 horizLook = new Vec3(look.x, 0.0, look.z);
        horizLook = horizLook.lengthSqr() > 1.0E-4 ? horizLook.normalize() : Vec3.ZERO;

        double px = player.getX();
        double py = player.getY();
        double pz = player.getZ();

        // ดีดตัวพุ่งขึ้นฟ้าอีกรอบ (Double Jump กลางอากาศ)
        player.setDeltaMovement(horizLook.x * 0.65 * multiplier, 1.35 * multiplier, horizLook.z * 0.65 * multiplier);
        player.syncVelocity = true;
        player.resetFallDistance();

        serverLevel.playSound(null, px, py, pz,
            SoundEvents.BREEZE_WIND_CHARGE_BURST.value(), SoundSource.PLAYERS, 1.25f, 1.25f);
        serverLevel.playSound(null, px, py, pz,
            SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.PLAYERS, 1.1f, 1.35f);
        serverLevel.playSound(null, px, py, pz,
            SoundEvents.TRIDENT_RIPTIDE_1.value(), SoundSource.PLAYERS, 0.9f, 1.45f);

        serverLevel.sendParticles(ParticleTypes.GUST_EMITTER_SMALL, px, py + 0.2, pz, 2, 0.4, 0.15, 0.4, 0.0);
        double radius = 4.0 * multiplier;
        for (int i = 0; i < 20; i++) {
            double angle = (2.0 * Math.PI * i) / 20.0;
            double dx = Math.cos(angle);
            double dz = Math.sin(angle);
            serverLevel.sendParticles(ParticleTypes.CLOUD, px + dx * 1.4, py + 0.15, pz + dz * 1.4, 2, 0.15, 0.1, 0.15, 0.04);
            if (i % 2 == 0) {
                serverLevel.sendParticles(ParticleTypes.END_ROD, px + dx * 1.2, py + 0.15, pz + dz * 1.2, 0, dx * 0.35, -0.08, dz * 0.35, 1.0);
            }
            if (i % 4 == 0) {
                serverLevel.sendParticles(ParticleTypes.SWEEP_ATTACK, px + dx * 2.2, py + 0.1, pz + dz * 2.2, 1, 0.1, 0.1, 0.1, 0.0);
            }
        }

        float baseDamage = (float) (3.5 * multiplier);
        AABB area = new AABB(px - radius, py - 3.5, pz - radius, px + radius, py + 1.5, pz + radius);
        for (LivingEntity target : serverLevel.getEntitiesOfClass(LivingEntity.class, area,
            e -> e != player && e.isAlive() && !e.isSpectator())) {
            boolean airCrit = !target.onGround();
            float finalDamage = airCrit ? baseDamage * 1.5f : baseDamage;
            target.hurtServer(serverLevel, serverLevel.damageSources().playerAttack(player), finalDamage);

            Vec3 away = new Vec3(target.getX() - px, 0.0, target.getZ() - pz);
            Vec3 dir = away.lengthSqr() > 0.001 ? away.normalize() : horizLook;
            target.setDeltaMovement(dir.x * 0.75 * multiplier, 0.45, dir.z * 0.75 * multiplier);
            target.syncVelocity = true;

            if (airCrit) {
                triggerTailwindMomentum(serverLevel, player);
                serverLevel.sendParticles(ParticleTypes.CRIT, target.getX(), target.getY() + 1.0, target.getZ(), 14, 0.4, 0.5, 0.4, 0.2);
                serverLevel.playSound(null, target.getX(), target.getY(), target.getZ(),
                    SoundEvents.MACE_SMASH_AIR, SoundSource.PLAYERS, 1.0f, 1.25f);
            }
        }

        player.getCooldowns().addCooldown(stack, 25); // CD 1.25 วิ
        return true;
    }

    // ==================== สกิล 2 (อัปเกรด): ย่อ + ก้มหน้า (>= 45°) + คลิกขวา ผลักศัตรู 4.5 บล็อก งัดลอย + 4.0D + Wither II ====================
    private boolean castWindPush(ServerLevel serverLevel, Player player, ItemStack stack, double multiplier) {
        double radius = 4.5 * multiplier;
        AABB area = player.getBoundingBox().inflate(radius);
        List<LivingEntity> targets = serverLevel.getEntitiesOfClass(
            LivingEntity.class,
            area,
            target -> target != player && target.isAlive() && target.distanceTo(player) <= radius
        );

        if (targets.isEmpty()) {
            return false;
        }

        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.BREEZE_WIND_CHARGE_BURST.value(), SoundSource.PLAYERS, 1.2f, 1.0f);
        SkillAnimManager.play(player, SkillAnim.WIND_WHIRL_SPIN);
        ElementalVfx.playWindVortexCrown(serverLevel, player.position(), 3.5);
        serverLevel.sendParticles(ParticleTypes.GUST_EMITTER_SMALL, player.getX(), player.getY() + 1.0, player.getZ(), 6, 1.5, 0.5, 1.5, 0.1);

        int witherTicks = (int) Math.round(40 * multiplier);
        double pushStrength = 1.4 * multiplier;
        float baseDamage = (float) (4.0 * multiplier);

        for (LivingEntity target : targets) {
            boolean airCrit = !target.onGround();
            float finalDamage = airCrit ? baseDamage * 1.5f : baseDamage;
            target.hurtServer(serverLevel, serverLevel.damageSources().playerAttack(player), finalDamage);

            Vec3 away = target.position().subtract(player.position());
            Vec3 horizontal = new Vec3(away.x, 0, away.z);
            Vec3 dir = horizontal.lengthSqr() > 0.001 ? horizontal.normalize() : player.getLookAngle();

            target.setDeltaMovement(dir.x * pushStrength, 0.65 * multiplier, dir.z * pushStrength);
            target.syncVelocity = true;
            target.addEffect(new MobEffectInstance(MobEffects.WITHER, witherTicks, 1));

            if (airCrit) {
                triggerTailwindMomentum(serverLevel, player);
                serverLevel.sendParticles(ParticleTypes.CRIT, target.getX(), target.getY() + 1.0, target.getZ(), 14, 0.4, 0.5, 0.4, 0.2);
                serverLevel.playSound(null, target.getX(), target.getY(), target.getZ(),
                    SoundEvents.MACE_SMASH_AIR, SoundSource.PLAYERS, 1.0f, 1.2f);
            }
        }

        player.getCooldowns().addCooldown(stack, 60);
        return true;
    }

    // ==================== สกิล 3: ม่านลมสะท้อน (ปัด/สะท้อนโปรเจกไทล์ทุกชนิด + สะสมแต้มสวนกลับ) ====================
    private void runWindDeflect(ServerLevel serverLevel, Player player, double multiplier, int usedTicks) {
        double radius = 3.0 * multiplier;

        if (usedTicks % 3 == 0) {
            int points = 8;
            double spin = usedTicks * 0.4;
            for (int i = 0; i < points; i++) {
                double angle = spin + (2 * Math.PI * i / points);
                double px = player.getX() + Math.cos(angle) * 1.4;
                double py = player.getY() + 1.0 + Math.sin(angle * 2) * 0.3;
                double pz = player.getZ() + Math.sin(angle) * 1.4;
                serverLevel.sendParticles(ParticleTypes.CLOUD, px, py, pz, 1, 0.05, 0.05, 0.05, 0.01);
                if (i % 2 == 0) {
                    serverLevel.sendParticles(ParticleTypes.GUST, px, py, pz, 1, 0.05, 0.05, 0.05, 0.01);
                }
            }
        }
        if (usedTicks % 9 == 0) {
            serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.BREEZE_WHIRL, SoundSource.PLAYERS, 0.6f, 1.2f);
        }

        AABB area = player.getBoundingBox().inflate(radius);
        List<Projectile> projectiles = serverLevel.getEntitiesOfClass(
            Projectile.class,
            area,
            proj -> proj.isAlive() && proj.getOwner() != player && !proj.onGround()
        );

        Vec3 reflectDir = player.getLookAngle().normalize();
        for (Projectile proj : projectiles) {
            double speed = Math.max(proj.getDeltaMovement().length() * 1.25, 1.5);
            proj.setOwner(player);
            proj.setDeltaMovement(reflectDir.scale(speed));
            proj.syncVelocity = true;

            DEFLECT_COUNT.put(player.getUUID(), DEFLECT_COUNT.getOrDefault(player.getUUID(), 0) + 1);

            serverLevel.playSound(null, proj.getX(), proj.getY(), proj.getZ(),
                SoundEvents.BREEZE_WIND_CHARGE_BURST.value(), SoundSource.PLAYERS, 1.0f, 1.6f);
            serverLevel.sendParticles(ParticleTypes.GUST, proj.getX(), proj.getY(), proj.getZ(), 4, 0.2, 0.2, 0.2, 0.05);
        }
    }

    // ==================== สกิล 4 (อัปเกรด): ย่อ + คลิกขวาค้าง 1.5 วิ แล้วปล่อย -> คมมีดวายุ 3 แฉก (Triple Gale Slash, Air Crit +50%) ====================
    private void castGaleSlash(ServerLevel serverLevel, Player player, ItemStack stack, double multiplier) {
        SkillAnimManager.play(player, SkillAnim.CAST_THRUST);
        ElementalVfx.playForwardArc(serverLevel, player, ElementalVfx.Theme.WIND);
        double maxRange = 14.0 * multiplier;
        float baseDamage = (float) (6.0 * multiplier);

        Vec3 startPos = player.getEyePosition().subtract(0, 0.2, 0);
        Vec3 lookVec = player.getLookAngle().normalize();

        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.PLAYERS, 1.45f, 1.2f);
        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.BREEZE_WIND_CHARGE_BURST.value(), SoundSource.PLAYERS, 1.3f, 1.3f);

        Set<LivingEntity> hitTargets = new HashSet<>();
        double[] yawOffsets = { -18.0, 0.0, 18.0 };

        for (double deg : yawOffsets) {
            double rad = Math.toRadians(deg);
            double cos = Math.cos(rad);
            double sin = Math.sin(rad);
            Vec3 rayDir = new Vec3(
                lookVec.x * cos - lookVec.z * sin,
                lookVec.y,
                lookVec.x * sin + lookVec.z * cos
            ).normalize();

            Vec3 endPos = startPos.add(rayDir.scale(maxRange));
            BlockHitResult blockHit = serverLevel.clip(new ClipContext(
                startPos, endPos, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
            double actualRange = blockHit.getType() != HitResult.Type.MISS
                ? startPos.distanceTo(blockHit.getLocation())
                : maxRange;

            for (double d = 1.0; d <= actualRange; d += 0.85) {
                Vec3 pos = startPos.add(rayDir.scale(d));

                if (d % 1.7 < 0.85) {
                    serverLevel.sendParticles(ParticleTypes.SWEEP_ATTACK, pos.x, pos.y, pos.z, 1, 0.12, 0.12, 0.12, 0.0);
                }
                serverLevel.sendParticles(ParticleTypes.GUST, pos.x, pos.y, pos.z, 1, 0.25, 0.18, 0.25, 0.02);
                serverLevel.sendParticles(ParticleTypes.CLOUD, pos.x, pos.y, pos.z, 2, 0.3, 0.15, 0.3, 0.03);
                if (deg == 0.0 && d % 2.55 < 0.85) {
                    serverLevel.sendParticles(ParticleTypes.END_ROD, pos.x, pos.y, pos.z, 1, 0.1, 0.1, 0.1, 0.02);
                }

                AABB hitBox = new AABB(pos.x - 1.15, pos.y - 1.0, pos.z - 1.15, pos.x + 1.15, pos.y + 1.0, pos.z + 1.15);
                for (LivingEntity target : serverLevel.getEntitiesOfClass(LivingEntity.class, hitBox, e -> e != player && e.isAlive())) {
                    if (hitTargets.add(target)) {
                        boolean airCrit = !target.onGround();
                        float finalDamage = airCrit ? baseDamage * 1.5f : baseDamage;
                        target.hurtServer(serverLevel, serverLevel.damageSources().playerAttack(player), finalDamage);
                        target.setDeltaMovement(rayDir.x * 1.1 * multiplier, 0.35, rayDir.z * 1.1 * multiplier);
                        target.syncVelocity = true;

                        if (airCrit) {
                            triggerTailwindMomentum(serverLevel, player);
                            serverLevel.sendParticles(ParticleTypes.CRIT, target.getX(), target.getY() + 1.0, target.getZ(), 18, 0.4, 0.5, 0.4, 0.2);
                            serverLevel.sendParticles(ParticleTypes.SONIC_BOOM, target.getX(), target.getY() + 1.0, target.getZ(), 1, 0.0, 0.0, 0.0, 0.0);
                            serverLevel.playSound(null, target.getX(), target.getY(), target.getZ(),
                                SoundEvents.MACE_SMASH_AIR, SoundSource.PLAYERS, 1.1f, 1.2f);
                        }
                    }
                }
            }
        }

        player.getCooldowns().addCooldown(stack, 60);
    }

    // ==================== สกิล 5: กลางอากาศ + คลิกขวา (มองตรง/เงย) Riptide Dash + Gust (Air Crit +50% ถ้าศัตรูลอย!) ====================
    private boolean castAirDash(ServerLevel serverLevel, Player player, ItemStack stack, double multiplier) {
        SkillAnimManager.play(player, SkillAnim.DASH_THRUST);
        ElementalVfx.playDashAfterimage(serverLevel, player, ElementalVfx.Theme.WIND);
        Vec3 lookDir = player.getLookAngle().normalize();
        double thrust = 1.5 * multiplier;

        Vec3 startPos = player.position().add(0, 1.0, 0);
        Set<LivingEntity> hitTargets = new HashSet<>();
        float baseDamage = (float) (4.0 * multiplier);

        for (double d = 0.5; d <= 3.0 * multiplier; d += 0.5) {
            Vec3 checkPos = startPos.add(lookDir.scale(d));
            serverLevel.sendParticles(ParticleTypes.GUST, checkPos.x, checkPos.y, checkPos.z, 1, 0.2, 0.2, 0.2, 0.02);

            AABB hitBox = new AABB(checkPos.x - 1.0, checkPos.y - 1.0, checkPos.z - 1.0,
                checkPos.x + 1.0, checkPos.y + 1.0, checkPos.z + 1.0);
            for (LivingEntity target : serverLevel.getEntitiesOfClass(LivingEntity.class, hitBox, e -> e != player && e.isAlive())) {
                if (hitTargets.add(target)) {
                    boolean airCrit = !target.onGround();
                    float finalDamage = airCrit ? baseDamage * 1.5f : baseDamage;
                    target.hurtServer(serverLevel, serverLevel.damageSources().playerAttack(player), finalDamage);

                    if (airCrit) {
                        triggerTailwindMomentum(serverLevel, player);
                        serverLevel.sendParticles(ParticleTypes.CRIT, target.getX(), target.getY() + 1.0, target.getZ(), 18, 0.4, 0.5, 0.4, 0.2);
                        serverLevel.playSound(null, target.getX(), target.getY(), target.getZ(),
                            SoundEvents.MACE_SMASH_AIR, SoundSource.PLAYERS, 1.1f, 1.25f);
                    }
                }
            }
        }

        player.setDeltaMovement(lookDir.scale(thrust));
        player.syncVelocity = true;
        player.startAutoSpinAttack(10, 0.0f, stack);
        player.addEffect(new MobEffectInstance(MobEffects.INVISIBILITY, 10, 1, true, false, true));

        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.WARDEN_SONIC_BOOM, SoundSource.PLAYERS, 1.0f, 1.3f);

        player.getCooldowns().addCooldown(stack, 25);
        return true;
    }
}