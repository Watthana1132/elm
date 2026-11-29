package com.watt.item.custom;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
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
import net.minecraft.world.entity.projectile.EvokerFangs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUseAnimation;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public class TerraCoreItem extends Item {
    // สีหลอดชาร์จ (ธีมธาตุดิน: เขียวเข้ม -> เขียวหยก -> ทอง -> แดง)
    private static final int COLOR_GRAY = 0x888888;
    private static final int COLOR_DARK_GREEN = 0x1E7A38;
    private static final int COLOR_GREEN = 0x55FF55;
    private static final int COLOR_GOLD = 0xFFAA00;
    private static final int COLOR_RED = 0xFF3333;

    // เก็บอัตราส่วนหลอดชาร์จ (0-100) และสีปัจจุบันแยกตาม ItemStack
    private static final Map<Integer, Integer> LIVE_CHARGE_BAR_RATIO = Collections.synchronizedMap(new HashMap<>());
    private static final Map<Integer, Integer> LIVE_CHARGE_BAR_COLOR = Collections.synchronizedMap(new HashMap<>());

    // เก็บเวลาล่าสุดที่ร่ายสกิลชาร์จจบ (แยก Client/Server) เพื่อกันไม่ให้กดค้างแล้ววนลูปร่ายซ้ำ
    private static final Map<UUID, Long> HOLD_LOCK_CLIENT = new HashMap<>();
    private static final Map<UUID, Long> HOLD_LOCK_SERVER = new HashMap<>();

    public TerraCoreItem(Properties properties) {
        super(properties);
    }


    @SuppressWarnings("deprecation")
    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, TooltipDisplay displayComponent, Consumer<Component> textConsumer, TooltipFlag flag) {
        textConsumer.accept(Component.literal("✦ ธาตุดิน (Earth Element)").withStyle(ChatFormatting.DARK_GREEN, ChatFormatting.BOLD));
        textConsumer.accept(Component.literal("• Passive: ตีนเหยียบบนพสุธา Regen II, Speed I, Resistance II, Strength I").withStyle(ChatFormatting.GRAY));
        textConsumer.accept(Component.literal(""));
        textConsumer.accept(Component.literal("• คลิกขวา: เสกอสูรธรณีรอบตัว 8 บล็อก + Slow I & Weakness II").withStyle(ChatFormatting.GREEN));
        textConsumer.accept(Component.literal("• คลิกขวาค้าง (1.5 วิ): ติดสัญลักษณ์ Glowing ทุกตัวในระยะ 15 บล็อก").withStyle(ChatFormatting.GREEN));
        textConsumer.accept(Component.literal("• ย่อ + คลิกขวา: สลับตำแหน่งกับเป้าหมายที่ติด Glowing (30 บล็อก)").withStyle(ChatFormatting.AQUA));
        textConsumer.accept(Component.literal("• ย่อ + คลิกขวาค้าง (0.6-4 วิ): อสูรแปดทิศ (1 / 4 / 8 ทิศทาง)").withStyle(ChatFormatting.GOLD));
        textConsumer.accept(Component.literal("⚠ จงยืนหยัด หนักแน่น").withStyle(ChatFormatting.DARK_GRAY, ChatFormatting.ITALIC));
    }







    // ==========================================
    // UI: ระบบหลอดชาร์จใต้ไอเทม (Reload Bar)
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
            return LIVE_CHARGE_BAR_COLOR.getOrDefault(getChargeKey(stack), COLOR_GREEN);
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

        // เคลียร์หลอดชาร์จทันทีเมื่อไม่ได้กดค้างไอเทมนี้
        if (!player.isUsingItem() || player.getUseItem() != stack) {
            clearLiveCharge(stack);
        }

        if (level.getGameTime() % 5 != 0) {
            return;
        }

        if (player.onGround() && !player.isInWater()) {
            MobEffectInstance regen = player.getEffect(MobEffects.REGENERATION);
            if (regen == null || regen.getDuration() < 55) {
                player.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 100, 1, true, false, true));
            }
            player.addEffect(new MobEffectInstance(MobEffects.SPEED, 20, 0, true, false, true));
            player.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, 20, 1, true, false, true));
            player.addEffect(new MobEffectInstance(MobEffects.STRENGTH, 20, 0, true, false, true));
        }
    }

    // ==========================================
    // เริ่มกดใช้ & ระหว่างกดชาร์จ
    // ==========================================
    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        Map<UUID, Long> lockMap = level.isClientSide() ? HOLD_LOCK_CLIENT : HOLD_LOCK_SERVER;
        long now = level.getGameTime();
        Long lastTick = lockMap.get(player.getUUID());
        if (lastTick != null && now - lastTick <= 7) {
            lockMap.put(player.getUUID(), now);
            return InteractionResult.PASS;
        }

        double multiplier = player.onGround() ? 1.0 : 0.85;

        if (!player.isShiftKeyDown()) {
            double checkRadius = 15.0 * multiplier;
            AABB area = player.getBoundingBox().inflate(checkRadius);
            List<LivingEntity> nearby = level.getEntitiesOfClass(
                LivingEntity.class,
                area,
                target -> target != player && target.isAlive() && target.distanceTo(player) <= checkRadius
            );

            if (nearby.isEmpty()) {
                return InteractionResult.PASS;
            }
        }

        player.startUsingItem(hand);
        return InteractionResult.CONSUME;
    }

    @Override
    public void onUseTick(Level level, LivingEntity entity, ItemStack stack, int remainingUseDuration) {
        if (!(entity instanceof Player player)) {
            return;
        }

        int usedTicks = getUseDuration(stack, entity) - remainingUseDuration;
        Map<UUID, Long> lockMap = level.isClientSide() ? HOLD_LOCK_CLIENT : HOLD_LOCK_SERVER;

        if (player.isShiftKeyDown()) {
            // อัปเดตหลอดชาร์จท่าไม้ตาย (0 - 80 ticks) ไล่สี เทา -> เขียว (12) -> ทอง (46) -> แดง (80)
            if (usedTicks >= 5 && usedTicks < 80) {
                float ratio = usedTicks / 80.0F;
                int barColor;
                if (usedTicks < 12) {
                    barColor = lerpColor(COLOR_GRAY, COLOR_GREEN, usedTicks / 12.0F);
                } else if (usedTicks < 46) {
                    barColor = lerpColor(COLOR_GREEN, COLOR_GOLD, (usedTicks - 12.0F) / 34.0F);
                } else {
                    barColor = lerpColor(COLOR_GOLD, COLOR_RED, (usedTicks - 46.0F) / 34.0F);
                }
                setLiveCharge(stack, ratio, barColor);
            }

            // เอฟเฟกต์ฝั่ง Server ระหว่างชาร์จ
            if (level instanceof ServerLevel serverLevel && usedTicks >= 10 && usedTicks < 80) {
                if (usedTicks % 5 == 0) {
                    BlockParticleOption mossParticle = new BlockParticleOption(ParticleTypes.BLOCK, Blocks.MOSS_BLOCK.defaultBlockState());
                    serverLevel.sendParticles(mossParticle, player.getX(), player.getY() + 0.5, player.getZ(), 8, 0.8, 0.3, 0.8, 0.05);
                }

                // พอเริ่มเข้าสู่การร่ายอสูรแปดทิศ (0.6 วิ / 12 ticks): สโลว์ II (5 วิ) ม็อบรอบตัว 10 บล็อก
                if (usedTicks == 12) {
                    serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
                        SoundEvents.WARDEN_HEARTBEAT, SoundSource.PLAYERS, 0.7f, 0.85f);

                    double multiplier = player.onGround() ? 1.0 : 0.85;
                    double slowRadius = 10.0 * multiplier;
                    AABB area = player.getBoundingBox().inflate(slowRadius);
                    List<LivingEntity> nearbyTargets = serverLevel.getEntitiesOfClass(
                        LivingEntity.class,
                        area,
                        target -> target != player && target.isAlive() && target.distanceTo(player) <= slowRadius
                    );

                    for (LivingEntity target : nearbyTargets) {
                        target.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 100, 1)); // Slowness II นาน 5 วิ
                    }
                } else if (usedTicks == 46) {
                    serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
                        SoundEvents.WARDEN_HEARTBEAT, SoundSource.PLAYERS, 0.9f, 1.2f);
                }
            }

            // ชาร์จครบ 4 วิเต็ม (80 ticks) -> ปล่อยระดับสูงสุด (8 ทิศ) + ล้างหลอด + ตัดแอนิเมชัน
            if (usedTicks >= 80) {
                if (level instanceof ServerLevel serverLevel) {
                    double multiplier = player.onGround() ? 1.0 : 0.85;
                    castUltimateFangs(serverLevel, player, stack, multiplier, 80);
                }
                clearLiveCharge(stack);
                lockMap.put(player.getUUID(), level.getGameTime());
                player.stopUsingItem();
            }
        } else {
            // อัปเดตหลอดชาร์จมาร์ก Glowing (0 - 30 ticks) ไล่สี เขียวเข้ม -> เขียวหยกสว่าง
            if (usedTicks >= 5 && usedTicks < 30) {
                float ratio = usedTicks / 30.0F;
                setLiveCharge(stack, ratio, lerpColor(COLOR_DARK_GREEN, COLOR_GREEN, ratio));
            }

            // กดค้างครบ 1.5 วิ (30 ticks) -> ร่ายสกิล Glowing + ล้างหลอด + ตัดแอนิเมชัน
            if (usedTicks >= 30) {
                if (level instanceof ServerLevel serverLevel) {
                    double multiplier = player.onGround() ? 1.0 : 0.85;
                    castMarkArea(serverLevel, player, multiplier);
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

        int usedTicks = getUseDuration(stack, entity) - timeLeft;
        double multiplier = player.onGround() ? 1.0 : 0.85;

        if (player.isShiftKeyDown()) {
            if (usedTicks < 10) {
                return castSwapTeleport(serverLevel, player, stack, multiplier);
            } else if (usedTicks >= 12) { // เดิม 30 --> แก้เป็น 12 (0.6 วิ)
                castUltimateFangs(serverLevel, player, stack, multiplier, usedTicks);
                return true;
            }
        
        } else {
            if (usedTicks < 10) {
                return castFangsRing(serverLevel, player, stack, multiplier);
            }
        }

        return false;
    }

    // ==================== สกิล 1: คลิกขวารอบตัว ====================
    private boolean castFangsRing(ServerLevel serverLevel, Player player, ItemStack stack, double multiplier) {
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

        int effectTicks = (int) Math.round(60 * multiplier);

        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.CREAKING_ATTACK, SoundSource.PLAYERS, 1.0f, 1.0f);

        BlockParticleOption mossParticle = new BlockParticleOption(ParticleTypes.BLOCK, Blocks.MOSS_BLOCK.defaultBlockState());
        int points = 32;
        for (int i = 0; i < points; i++) {
            double angle = 2 * Math.PI * i / points;
            double px = player.getX() + Math.cos(angle) * radius;
            double py = player.getY() + 0.3;
            double pz = player.getZ() + Math.sin(angle) * radius;

            serverLevel.sendParticles(ParticleTypes.ASH, px, py, pz, 1, 0.1, 0.2, 0.1, 0.05);
            serverLevel.sendParticles(mossParticle, px, py, pz, 20, 0.15, 0.1, 0.15, 0.08);
        }

        for (LivingEntity target : targets) {
            target.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, effectTicks, 0));
            target.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, effectTicks, 1));

            EvokerFangs fangs = new EvokerFangs(serverLevel, target.getX(), target.getY(), target.getZ(), 0.0f, 0, player);
            serverLevel.addFreshEntity(fangs);
        }

        player.getCooldowns().addCooldown(stack, 60);
        return true;
    }

    // ==================== สกิล 3: คลิกขวาค้าง 1.5 วิ มาร์ก Glowing ทุกตัวในระยะ 15 บล็อก ====================
    private boolean castMarkArea(ServerLevel serverLevel, Player player, double multiplier) {
        double radius = 15.0 * multiplier;

        AABB area = player.getBoundingBox().inflate(radius);
        List<LivingEntity> targets = serverLevel.getEntitiesOfClass(
            LivingEntity.class,
            area,
            target -> target != player && target.isAlive() && target.distanceTo(player) <= radius
        );

        if (targets.isEmpty()) {
            return false;
        }

        int glowDuration = (int) Math.round(140 * multiplier);

        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.RESPAWN_ANCHOR_DEPLETE, SoundSource.PLAYERS, 1.2f, 1.0f);

        for (LivingEntity target : targets) {
            target.addEffect(new MobEffectInstance(MobEffects.GLOWING, glowDuration, 0));
            target.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 60, 0));

            serverLevel.sendParticles(ParticleTypes.SMALL_FLAME,
                target.getX(), target.getY() + target.getBbHeight() / 2.0, target.getZ(),
                12, 0.4, 0.5, 0.4, 0.05);
        }

        return true;
    }

    // ==================== สกิล 2: ย่อ + คลิกขวา TP สลับกับตัวที่ติด Glowing ที่ใกล้ Aim ที่สุด ====================
    // ==================== สกิล 2: ย่อ + คลิกขวา TP สลับกับตัวที่ติด Glowing ที่ใกล้ Aim ที่สุด ====================
    private boolean castSwapTeleport(ServerLevel serverLevel, Player player, ItemStack stack, double multiplier) {
        // ผู้เล่นต้องเหยียบพื้นอยู่ (รวมพื้นใต้น้ำ) ถึงจะสลับตำแหน่งได้
        if (!player.onGround()) {
            return false;
        }

        double maxRange = 30.0 * multiplier;
        LivingEntity target = findClosestAimedGlowingEntity(serverLevel, player, maxRange);

        if (target == null) {
            return false;
        }
        // ... (โค้ดสลับตำแหน่งด้านล่างเหมือนเดิมทั้งหมด)

        double px = player.getX(), py = player.getY(), pz = player.getZ();
        double tx = target.getX(), ty = target.getY(), tz = target.getZ();

        player.teleportTo(tx, ty, tz);
        target.teleportTo(px, py, pz);

        target.removeEffect(MobEffects.GLOWING);

        int effectTicks = (int) Math.round(40 * multiplier);
        player.addEffect(new MobEffectInstance(MobEffects.SPEED, effectTicks, 1));
        target.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, effectTicks, 0));

        serverLevel.playSound(null, tx, ty, tz, SoundEvents.RESPAWN_ANCHOR_CHARGE, SoundSource.PLAYERS, 1.0f, 1.0f);
        serverLevel.playSound(null, px, py, pz, SoundEvents.RESPAWN_ANCHOR_CHARGE, SoundSource.PLAYERS, 1.0f, 1.0f);
        serverLevel.sendParticles(ParticleTypes.SONIC_BOOM, tx, ty + 1.0, tz, 25, 0.4, 0.8, 0.4, 0.1);
        serverLevel.sendParticles(ParticleTypes.SONIC_BOOM, px, py + 1.0, pz, 25, 0.4, 0.8, 0.4, 0.1);
        serverLevel.sendParticles(ParticleTypes.GUST, tx, ty + 1.0, tz, 25, 0.4, 0.8, 0.4, 0.1);
        serverLevel.sendParticles(ParticleTypes.GUST, px, py + 1.0, pz, 25, 0.4, 0.8, 0.4, 0.1);

        player.getCooldowns().addCooldown(stack, 30);
        return true;
    }

    // ==================== สกิล 5 (ท่าไม้ตาย): ย่อ + ค้าง 1.5-4 วิ (1 / 4 / 8 ทิศทาง, ระยะ 7-15 บล็อก) ====================
    // ==================== สกิล 5 (ท่าไม้ตาย): ย่อ + ค้าง 0.6-4 วิ (แนวเขี้ยว 1/4/8 ทิศ + ล็อกเป้าโดน 100%) ====================
    // ==================== สกิล 5 (ท่าไม้ตาย): ย่อ + ค้าง 0.6-4 วิ (เสกเขี้ยวล็อกเป้า + คลื่น 1/4/8 ทิศ กัดซ้ำ 2 รอบ!) ====================
    private void castUltimateFangs(ServerLevel serverLevel, Player player, ItemStack stack, double multiplier, int usedTicks) {
        double progress = Math.clamp((usedTicks - 12.0) / 68.0, 0.0, 1.0);

        int directions;
        if (usedTicks >= 80) {
            directions = 8; // 4.0 วิเต็ม
        } else if (usedTicks >= 46) {
            directions = 4; // 2.3 วิขึ้นไป
        } else {
            directions = 1; // 0.6 วิขึ้นไป
        }

        double baseDist = 7.0 + progress * (15.0 - 7.0);
        int maxDist = (int) Math.round(baseDist * multiplier);

        BlockParticleOption mossParticle = new BlockParticleOption(ParticleTypes.BLOCK, Blocks.MOSS_BLOCK.defaultBlockState());

        float volume = (float) (0.9 + progress * 0.6);
        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.CREAKING_DEATH, SoundSource.PLAYERS, volume, 0.8f);
        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.EVOKER_PREPARE_ATTACK, SoundSource.PLAYERS, volume, 0.9f);

        // รอบที่ 1: ล็อกเป้ารอบตัว 100% — เสก EvokerFangs งับใต้เท้าม็อบทุกตัวทันที (warmupDelay = 0)
        int effectTicks = (int) Math.round(60 * multiplier);
        AABB lockArea = player.getBoundingBox().inflate(maxDist);
        List<LivingEntity> lockTargets = serverLevel.getEntitiesOfClass(
            LivingEntity.class,
            lockArea,
            target -> target != player && target.isAlive() && target.distanceTo(player) <= maxDist
        );

        for (LivingEntity target : lockTargets) {
            target.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, effectTicks, 0));
            target.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, effectTicks, 1));

            EvokerFangs lockFangs = new EvokerFangs(serverLevel, target.getX(), target.getY(), target.getZ(), 0.0f, 0, player);
            serverLevel.addFreshEntity(lockFangs);

            serverLevel.sendParticles(mossParticle, target.getX(), target.getY() + 0.4, target.getZ(), 10, 0.3, 0.2, 0.3, 0.08);
        }

        // รอบที่ 2: คลื่นเขี้ยว 1 / 4 / 8 ทิศทางตามแนวเล็ง — หน่วง 12 + step ticks เพื่อพ้นอมตะและกัดซ้ำรอบที่ 2 เต็มๆ!
        double baseAngle = Math.toRadians(player.getYRot() + 90.0);
        double angleStep = (2.0 * Math.PI) / directions;

        for (int dir = 0; dir < directions; dir++) {
            double angle = baseAngle + dir * angleStep;
            double dx = Math.cos(angle);
            double dz = Math.sin(angle);

            for (int step = 1; step <= maxDist; step++) {
                double fx = player.getX() + dx * step;
                double fz = player.getZ() + dz * step;
                double fy = findGroundY(serverLevel, fx, player.getY(), fz);

                EvokerFangs waveFangs = new EvokerFangs(serverLevel, fx, fy, fz, (float) angle, 2 + step, player);
                serverLevel.addFreshEntity(waveFangs);

                serverLevel.sendParticles(mossParticle, fx, fy + 0.3, fz, 5, 0.2, 0.1, 0.2, 0.05);
            }
        }

        int cooldown = (int) Math.round(50 + progress * 30);
        player.getCooldowns().addCooldown(stack, cooldown);
    }

    private double findGroundY(ServerLevel level, double x, double startY, double z) {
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

    private LivingEntity findClosestAimedGlowingEntity(Level level, Player player, double maxRange) {
        AABB area = player.getBoundingBox().inflate(maxRange);
        List<LivingEntity> glowingTargets = level.getEntitiesOfClass(
            LivingEntity.class,
            area,
            target -> target != player
                && target.isAlive()
                && target.isCurrentlyGlowing()
                && target.onGround() // เป้าหมายต้องเหยียบพื้นอยู่ด้วย (รวมพื้นใต้น้ำ)
                && target.distanceTo(player) <= maxRange
        );
        // ... (โค้ดหาตัวที่ใกล้ Aim ด้านล่างเหมือนเดิมทั้งหมด)

        Vec3 eyePos = player.getEyePosition();
        Vec3 lookVec = player.getLookAngle().normalize();

        LivingEntity bestTarget = null;
        double bestDot = 0.5;

        for (LivingEntity candidate : glowingTargets) {
            Vec3 toCandidate = candidate.getBoundingBox().getCenter().subtract(eyePos).normalize();
            double dot = lookVec.dot(toCandidate);
            if (dot > bestDot) {
                bestDot = dot;
                bestTarget = candidate;
            }
        }

        return bestTarget;
    }
}