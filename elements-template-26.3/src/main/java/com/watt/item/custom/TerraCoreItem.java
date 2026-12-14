package com.watt.item.custom;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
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
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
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

    // คิวเสกฝุ่นขี้เถ้า Basalt Deltas ให้ตรงจังหวะที่เขี้ยวแต่ละตัวพุ่งขึ้นจากพื้น
    private record PendingFangDust(ResourceKey<Level> dimension, double x, double y, double z, long triggerTick) {}
    private static final List<PendingFangDust> PENDING_FANG_DUST = new ArrayList<>();

    // คิวคลื่นวงแหวนคมเขี้ยวแบบหยดน้ำ (แผ่เป็นวงกลมทีละชั้น ทำดาเมจ 4.0D + เอฟเฟกต์วงแหวน + เสกเขี้ยวตามจังหวะ)
    private record PendingFangRippleRing(
        UUID ownerId,
        ResourceKey<Level> dimension,
        double centerX,
        double centerY,
        double centerZ,
        double radius,
        int fangCount,
        double angleOffset,
        float damage,
        double multiplier,
        boolean spawnFangsOnTrigger,
        long triggerTick
    ) {}
    private static final List<PendingFangRippleRing> PENDING_RIPPLE_RINGS = new ArrayList<>();

    // สถานะกำลังดิ่งกระแทกพื้นสำหรับสกิล: ธรณีพิโรธ (Earthquake Drop)
    private record EarthquakeDropState(double startY, double multiplier, long expireTick) {}
    private static final Map<UUID, EarthquakeDropState> ACTIVE_EARTHQUAKE_DROPS = new HashMap<>();

    public TerraCoreItem(Properties properties) {
        super(properties);
        ServerTickEvents.END_SERVER_TICK.register(TerraCoreItem::onServerTick);
    }

    private static void onServerTick(MinecraftServer server) {
        long now = server.getTickCount();

        // 1. คิวฝุ่นขี้เถ้า Basalt Deltas ตอนเขี้ยวพุ่งขึ้นจากพื้น
        if (!PENDING_FANG_DUST.isEmpty()) {
            var dustIt = PENDING_FANG_DUST.iterator();
            while (dustIt.hasNext()) {
                PendingFangDust dust = dustIt.next();
                if (dust.triggerTick() <= now) {
                    ServerLevel level = server.getLevel(dust.dimension());
                    if (level != null) {
                        spawnFangAshBurst(level, dust.x(), dust.y(), dust.z());
                    }
                    dustIt.remove();
                }
            }
        }

        // 2. คิวคลื่นวงแหวนคมเขี้ยวแบบหยดน้ำ (แผ่เป็นวงกลมทีละชั้น)
        if (!PENDING_RIPPLE_RINGS.isEmpty()) {
            var ringIt = PENDING_RIPPLE_RINGS.iterator();
            while (ringIt.hasNext()) {
                PendingFangRippleRing ring = ringIt.next();
                if (ring.triggerTick() <= now) {
                    ServerLevel level = server.getLevel(ring.dimension());
                    if (level != null) {
                        Player owner = server.getPlayerList().getPlayer(ring.ownerId());
                        triggerRippleRingPulse(level, owner, ring.centerX(), ring.centerY(), ring.centerZ(),
                            ring.radius(), ring.fangCount(), ring.angleOffset(),
                            ring.damage(), ring.multiplier(), ring.spawnFangsOnTrigger());
                    }
                    ringIt.remove();
                }
            }
        }
    }

    // ปล่อยพาร์ติเคิลวงแหวน + เสกเขี้ยว (กรณีดีเลย์) + ดาเมจ 4.0D ตรงจังหวะที่คลื่นวงกลมชั้นนั้นแผ่ไปถึง
    private static void triggerRippleRingPulse(
        ServerLevel level, Player owner,
        double cx, double cy, double cz,
        double radius, int fangCount, double angleOffset,
        float damage, double multiplier, boolean spawnFangs
    ) {
        BlockParticleOption mossParticle = new BlockParticleOption(ParticleTypes.BLOCK, Blocks.MOSS_BLOCK.defaultBlockState());
        for (int i = 0; i < fangCount; i++) {
            double angle = angleOffset + (2.0 * Math.PI * i) / fangCount;
            double px = cx + Math.cos(angle) * radius;
            double pz = cz + Math.sin(angle) * radius;
            double py = findGroundY(level, px, cy, pz);

            if (spawnFangs && owner != null && owner.isAlive()) {
                level.addFreshEntity(new EvokerFangs(level, px, py, pz, (float) angle, 0, owner));
            }

            level.sendParticles(mossParticle, px, py + 0.3, pz, 3, 0.18, 0.1, 0.18, 0.05);
            level.sendParticles(ParticleTypes.WHITE_ASH, px, py + 0.55, pz, 2, 0.18, 0.2, 0.18, 0.02);
        }

        level.playSound(null, cx, cy, cz,
            SoundEvents.GRAVEL_STEP, SoundSource.PLAYERS, 0.85f, (float) (0.75 + radius * 0.05));

        if (owner == null || !owner.isAlive()) {
            return;
        }

        double outerR = radius + 0.85;
        double innerR = Math.max(0.0, radius - 0.85);
        AABB box = new AABB(cx - outerR, cy - 2.0, cz - outerR, cx + outerR, cy + 3.0, cz + outerR);
        List<LivingEntity> targets = level.getEntitiesOfClass(
            LivingEntity.class,
            box,
            target -> target != owner && target.isAlive()
        );

        for (LivingEntity target : targets) {
            double dx = target.getX() - cx;
            double dz = target.getZ() - cz;
            double dist = Math.sqrt(dx * dx + dz * dz);
            if (dist >= innerR && dist <= outerR) {
                target.hurtServer(level, level.damageSources().playerAttack(owner), damage);
                target.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 30, 0));
                triggerShatterMark(level, owner, target, multiplier);
            }
        }
    }

    // เสกฝุ่นขี้เถ้า Basalt Deltas (WHITE_ASH + ASH) ฟุ้งรอบตัวเขี้ยวตอนพุ่งจากพื้น
    private static void spawnFangAshBurst(ServerLevel level, double x, double y, double z) {
        level.sendParticles(ParticleTypes.WHITE_ASH, x, y + 0.6, z, 12, 0.35, 0.45, 0.35, 0.04);
        level.sendParticles(ParticleTypes.ASH, x, y + 0.5, z, 6, 0.3, 0.35, 0.3, 0.03);
    }

    // คอมโบระเบิดมาร์ก (Shatter Mark): ถ้าศัตรูติด Glowing อยู่แล้ว -> แตกมาร์กทำโบนัสดาเมจ +5.0D + Slow III 2 วิ
    private static boolean triggerShatterMark(ServerLevel serverLevel, Player player, LivingEntity target, double multiplier) {
        if (!target.isCurrentlyGlowing()) {
            return false;
        }
        target.removeEffect(MobEffects.GLOWING);
        float bonusDamage = (float) (5.0 * multiplier);
        target.hurtServer(serverLevel, serverLevel.damageSources().playerAttack(player), bonusDamage);
        target.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 40, 2)); // Slow III 2 วิ (ชะงัก)

        BlockParticleOption mossParticle = new BlockParticleOption(ParticleTypes.BLOCK, Blocks.MOSS_BLOCK.defaultBlockState());
        serverLevel.sendParticles(ParticleTypes.EXPLOSION, target.getX(), target.getY() + 0.9, target.getZ(), 1, 0.1, 0.1, 0.1, 0.0);
        serverLevel.sendParticles(mossParticle, target.getX(), target.getY() + 0.8, target.getZ(), 24, 0.45, 0.5, 0.45, 0.12);
        serverLevel.sendParticles(ParticleTypes.WHITE_ASH, target.getX(), target.getY() + 1.0, target.getZ(), 18, 0.4, 0.5, 0.4, 0.08);
        serverLevel.playSound(null, target.getX(), target.getY(), target.getZ(),
            SoundEvents.MACE_SMASH_GROUND_HEAVY, SoundSource.PLAYERS, 1.0f, 1.15f);
        return true;
    }

    @SuppressWarnings("deprecation")
    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, TooltipDisplay displayComponent, Consumer<Component> textConsumer, TooltipFlag flag) {
        textConsumer.accept(Component.literal("✦ ธาตุดิน (Earth Element)").withStyle(ChatFormatting.DARK_GREEN, ChatFormatting.BOLD));
        textConsumer.accept(Component.literal("• Passive: ตีนเหยียบบนพสุธา Regen II, Speed I, Resistance II, Strength I").withStyle(ChatFormatting.GRAY));
        textConsumer.accept(Component.literal("• คอมโบ Shatter Mark: ใช้เขี้ยว/ธรณีพิโรธโดนศัตรูติด Glowing -> ระเบิดมาร์กโบนัส +5.0D + Slow III").withStyle(ChatFormatting.AQUA));
        textConsumer.accept(Component.literal(""));
        textConsumer.accept(Component.literal("• คลิกขวา (บนพื้น): เสกอสูรธรณีรอบตัว 8 บล็อก + Slow I & Weakness II").withStyle(ChatFormatting.GREEN));
        textConsumer.accept(Component.literal("• คลิกขวา + ก้มหน้าลงพื้น: ระเบิดพสุธาดีดตัว + คลื่นวงแหวนคมเขี้ยวรอบจุดดีด (1-2 บล็อก) ต่อคอมโบธรณีพิโรธได้ทันที").withStyle(ChatFormatting.YELLOW));
        textConsumer.accept(Component.literal("• คลิกขวา (กลางอากาศ): ธรณีพิโรธ ดิ่งกระแทกพื้นเด้งศัตรู 6 บล็อก + เขี้ยว 2 ชั้น (CD 1.25 วิ)").withStyle(ChatFormatting.DARK_GREEN));
        textConsumer.accept(Component.literal("• คลิกขวา + Aim (เป้าหมายติด Glowing): สลับตำแหน่ง (30 บล็อก)").withStyle(ChatFormatting.AQUA));
        textConsumer.accept(Component.literal("• คลิกขวาค้าง (1.5 วิ): ติดสัญลักษณ์ Glowing ทุกตัวในระยะ 15 บล็อก").withStyle(ChatFormatting.GREEN));
        textConsumer.accept(Component.literal("• ย่อ + คลิกขวาปล่อยไว: คลื่นวงแหวนคมเขี้ยวแบบหยดน้ำ (แผ่รอบตัว 1-6 บล็อก วงละ 4.0D)").withStyle(ChatFormatting.YELLOW));
        textConsumer.accept(Component.literal("• ย่อ + คลิกขวาค้าง (0.6-4 วิ): อสูรแปดทิศ (1 / 4 / 8 ทิศ) + ซ้ำด้วยคลื่นหยดน้ำคมเขี้ยว (ความถี่เพิ่มตามระดับทิศ)").withStyle(ChatFormatting.GOLD));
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

        if (!player.isUsingItem() || player.getUseItem() != stack) {
            clearLiveCharge(stack);
        }

        boolean isHolding = slot == EquipmentSlot.MAINHAND || slot == EquipmentSlot.OFFHAND;

        // ตรวจจับการตกกระทบพื้นของสกิล: ธรณีพิโรธ (Earthquake Drop)
        EarthquakeDropState drop = ACTIVE_EARTHQUAKE_DROPS.get(player.getUUID());
        if (drop != null) {
            player.resetFallDistance();
            BlockParticleOption mossParticle = new BlockParticleOption(ParticleTypes.BLOCK, Blocks.MOSS_BLOCK.defaultBlockState());
            level.sendParticles(mossParticle, player.getX(), player.getY() + 0.6, player.getZ(), 10, 0.4, 0.4, 0.4, 0.08);
            level.sendParticles(ParticleTypes.WHITE_ASH, player.getX(), player.getY() + 0.8, player.getZ(), 8, 0.35, 0.35, 0.35, 0.04);

            if (player.onGround() || player.isInWater() || level.getGameTime() >= drop.expireTick()) {
                ACTIVE_EARTHQUAKE_DROPS.remove(player.getUUID());
                if (player.isAutoSpinAttack()) {
                    player.startAutoSpinAttack(1, 0.0f, ItemStack.EMPTY);
                }
                if (player.onGround()) {
                    triggerEarthquakeDropImpact(level, player, drop.startY(), drop.multiplier());
                }
            }
        }

        // ออร่าธาตุดินหมุนรอบเท้าเมื่อถือดาบ
        if (isHolding && player.onGround() && level.getGameTime() % 6 == 0) {
            double angle = (level.getGameTime() * 0.22) % (Math.PI * 2.0);
            double ox = Math.cos(angle) * 0.75;
            double oz = Math.sin(angle) * 0.75;
            BlockParticleOption mossParticle = new BlockParticleOption(ParticleTypes.BLOCK, Blocks.MOSS_BLOCK.defaultBlockState());
            level.sendParticles(mossParticle, player.getX() + ox, player.getY() + 0.15, player.getZ() + oz, 2, 0.05, 0.05, 0.05, 0.02);
            level.sendParticles(ParticleTypes.WHITE_ASH, player.getX() - ox, player.getY() + 0.25, player.getZ() - oz, 2, 0.06, 0.06, 0.06, 0.01);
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
            player.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, 20, 2, true, false, true));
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

        // อยู่กลางอากาศ หรือ ก้มหน้าลงพื้นเพื่อระเบิดดีดตัว -> อนุญาตให้กดใช้ได้ทันทีไม่ต้องรอศัตรูใกล้ตัว
        if (!player.isShiftKeyDown() && player.onGround()) {
            boolean isLookingAtGround = false;
            if (player.getXRot() >= 35.0F) {
                Vec3 eyePos = player.getEyePosition();
                Vec3 lookVec = player.getLookAngle().normalize();
                BlockHitResult blockHit = level.clip(new ClipContext(
                    eyePos, eyePos.add(lookVec.scale(4.5)),
                    ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player
                ));
                isLookingAtGround = blockHit.getType() == HitResult.Type.BLOCK;
            }

            if (!isLookingAtGround) {
                boolean hasGlowingAim = findClosestAimedGlowingEntity(level, player, 30.0 * multiplier) != null;

                double checkRadius = 15.0 * multiplier;
                AABB area = player.getBoundingBox().inflate(checkRadius);
                List<LivingEntity> nearby = level.getEntitiesOfClass(
                    LivingEntity.class,
                    area,
                    target -> target != player && target.isAlive() && target.distanceTo(player) <= checkRadius
                );

                if (!hasGlowingAim && nearby.isEmpty()) {
                    return InteractionResult.PASS;
                }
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
            // อัปเดตหลอดชาร์จท่าไม้ตาย (0 - 80 ticks)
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

            if (level instanceof ServerLevel serverLevel && usedTicks >= 10 && usedTicks < 80) {
                if (usedTicks % 5 == 0) {
                    BlockParticleOption mossParticle = new BlockParticleOption(ParticleTypes.BLOCK, Blocks.MOSS_BLOCK.defaultBlockState());
                    serverLevel.sendParticles(mossParticle, player.getX(), player.getY() + 0.5, player.getZ(), 8, 0.8, 0.3, 0.8, 0.05);
                }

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
                        target.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 100, 1));
                    }
                } else if (usedTicks == 46) {
                    serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
                        SoundEvents.WARDEN_HEARTBEAT, SoundSource.PLAYERS, 0.9f, 1.2f);
                }
            }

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
            // อัปเดตหลอดชาร์จมาร์ก Glowing (0 - 30 ticks)
            if (usedTicks >= 5 && usedTicks < 30) {
                float ratio = usedTicks / 30.0F;
                setLiveCharge(stack, ratio, lerpColor(COLOR_DARK_GREEN, COLOR_GREEN, ratio));
            }

            // เอฟเฟกต์ชาร์จมาร์ก Glowing ระหว่างกดค้าง
            if (level instanceof ServerLevel serverLevel && usedTicks >= 8 && usedTicks < 30) {
                if (usedTicks % 5 == 0) {
                    double spin = usedTicks * 0.4;
                    double r = 1.1;
                    BlockParticleOption mossParticle = new BlockParticleOption(ParticleTypes.BLOCK, Blocks.MOSS_BLOCK.defaultBlockState());
                    serverLevel.sendParticles(ParticleTypes.SMALL_FLAME,
                        player.getX() + Math.cos(spin) * r, player.getY() + 1.0, player.getZ() + Math.sin(spin) * r,
                        4, 0.15, 0.2, 0.15, 0.03);
                    serverLevel.sendParticles(ParticleTypes.WHITE_ASH,
                        player.getX() - Math.cos(spin) * r, player.getY() + 0.9, player.getZ() - Math.sin(spin) * r,
                        6, 0.25, 0.25, 0.25, 0.03);
                    serverLevel.sendParticles(mossParticle,
                        player.getX(), player.getY() + 0.4, player.getZ(),
                        5, 0.6, 0.2, 0.6, 0.04);
                }
                if (usedTicks == 10 || usedTicks == 20) {
                    serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
                        SoundEvents.RESPAWN_ANCHOR_CHARGE, SoundSource.PLAYERS, 0.4f, 0.9f + (usedTicks / 30.0f) * 0.5f);
                }
            }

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
                // ย่อ + คลิกขวาปล่อยไว -> คลื่นวงแหวนคมเขี้ยวแบบหยดน้ำ (แผ่เป็นวงกลม 1-6 บล็อก วงละ 4.0D)
                return castFangRippleWave(serverLevel, player, stack, multiplier);
            } else if (usedTicks >= 12) {
                castUltimateFangs(serverLevel, player, stack, multiplier, usedTicks);
                return true;
            }
        } else {
            if (usedTicks < 10) {
                // กลางอากาศ + คลิกขวาปล่อยไว -> ธรณีพิโรธ (Earthquake Drop)
                if (!player.onGround()) {
                    return startEarthquakeDrop(serverLevel, player, stack, multiplier);
                }

                // บนพื้น + ก้มหน้าลงพื้น -> ระเบิดพสุธาดีดตัว + คลื่นวงแหวนคมเขี้ยวรอบจุดดีด (1-2 บล็อก)
                Vec3 eyePos = player.getEyePosition();
                Vec3 lookVec = player.getLookAngle().normalize();
                BlockHitResult blockHit = serverLevel.clip(new ClipContext(
                    eyePos, eyePos.add(lookVec.scale(4.5)),
                    ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player
                ));
                if (player.getXRot() >= 35.0F && blockHit.getType() == HitResult.Type.BLOCK) {
                    return castEarthLaunch(serverLevel, player, stack, blockHit.getLocation(), lookVec, multiplier);
                }

                // บนพื้น + เล็งโดนม็อบติด Glowing -> TP สลับตำแหน่ง / ถ้าไม่มี -> เสกเขี้ยวรอบตัว
                if (castSwapTeleport(serverLevel, player, stack, multiplier)) {
                    return true;
                }
                return castFangsRing(serverLevel, player, stack, multiplier);
            }
        }

        return false;
    }

    // ==================== สกิลใหม่: ก้มหน้าลงพื้น + คลิกขวา -> ระเบิดพสุธาดีดตัว + คลื่นวงแหวนเขี้ยว 1-2 บล็อก (ต่อคอมโบธรณีพิโรธ) ====================
    private boolean castEarthLaunch(ServerLevel serverLevel, Player player, ItemStack stack, Vec3 hitPos, Vec3 lookVec, double multiplier) {
        Vec3 opposite = lookVec.scale(-1.0);
        // ความสูงและแรงส่งต่ำกว่าธาตุไฟเล็กน้อย (1.45 เทียบกับ 2.00) เพื่อให้กะจังหวะคอมโบดิ่งธรณีพิโรธได้พอดี
        double horizontalBoost = 1.45 * multiplier;
        double verticalBoost = 1.45 * multiplier;

        player.setDeltaMovement(opposite.x * horizontalBoost, verticalBoost, opposite.z * horizontalBoost);
        player.syncVelocity = true;
        player.resetFallDistance();

        BlockParticleOption mossParticle = new BlockParticleOption(ParticleTypes.BLOCK, Blocks.MOSS_BLOCK.defaultBlockState());
        BlockParticleOption stoneParticle = new BlockParticleOption(ParticleTypes.BLOCK, Blocks.MOSSY_COBBLESTONE.defaultBlockState());

        // พาร์ติเคิลระเบิดคล้ายธาตุไฟแต่เปลี่ยนเป็นธีมพสุธา (ระเบิด + เศษมอส + หินตะไคร่ + ขี้เถ้า + ควันฝุ่น)
        serverLevel.sendParticles(ParticleTypes.EXPLOSION, hitPos.x, hitPos.y + 0.3, hitPos.z, 2, 0.35, 0.2, 0.35, 0.0);
        serverLevel.sendParticles(mossParticle, hitPos.x, hitPos.y + 0.35, hitPos.z, 28, 0.65, 0.35, 0.65, 0.14);
        serverLevel.sendParticles(stoneParticle, hitPos.x, hitPos.y + 0.35, hitPos.z, 22, 0.6, 0.3, 0.6, 0.12);
        serverLevel.sendParticles(ParticleTypes.WHITE_ASH, hitPos.x, hitPos.y + 0.35, hitPos.z, 20, 0.55, 0.3, 0.55, 0.08);
        serverLevel.sendParticles(ParticleTypes.POOF, hitPos.x, hitPos.y + 0.3, hitPos.z, 15, 0.5, 0.25, 0.5, 0.08);

        serverLevel.playSound(null, hitPos.x, hitPos.y, hitPos.z,
            SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS, 0.85f, 0.9f);
        serverLevel.playSound(null, hitPos.x, hitPos.y, hitPos.z,
            SoundEvents.ANVIL_LAND, SoundSource.PLAYERS, 0.75f, 0.7f);
        serverLevel.playSound(null, hitPos.x, hitPos.y, hitPos.z,
            SoundEvents.CREAKING_ATTACK, SoundSource.PLAYERS, 1.1f, 0.95f);
        serverLevel.playSound(null, hitPos.x, hitPos.y, hitPos.z,
            SoundEvents.BREEZE_WIND_CHARGE_BURST.value(), SoundSource.PLAYERS, 0.9f, 0.85f);

        // คลื่นวงแหวนคมเขี้ยวรอบจุดดีดตัวแบบหยดน้ำ (วง 1 บล็อก = 6 เขี้ยว -> วง 2 บล็อก = 8 เขี้ยว)
        long baseTick = serverLevel.getServer().getTickCount();
        float fangDamage = (float) (4.0 * multiplier);
        int[] ringCounts = { 6, 8 };

        for (int idx = 0; idx < ringCounts.length; idx++) {
            double radius = idx + 1.0;
            int count = ringCounts[idx];
            int delay = idx * 3;

            for (int i = 0; i < count; i++) {
                double angle = (2.0 * Math.PI * i) / count;
                double fx = hitPos.x + Math.cos(angle) * radius;
                double fz = hitPos.z + Math.sin(angle) * radius;
                double fy = findGroundY(serverLevel, fx, hitPos.y, fz);

                serverLevel.addFreshEntity(new EvokerFangs(serverLevel, fx, fy, fz, (float) angle, delay, player));
                if (delay == 0) {
                    spawnFangAshBurst(serverLevel, fx, fy, fz);
                } else {
                    PENDING_FANG_DUST.add(new PendingFangDust(serverLevel.dimension(), fx, fy, fz, baseTick + delay));
                }
            }
        }

        // ดาเมจระเบิดจุดดีดตัว + Slow I + เช็ก Shatter Mark
        double blastRadius = 2.6 * multiplier;
        AABB area = new AABB(
            hitPos.x - blastRadius, hitPos.y - 1.5, hitPos.z - blastRadius,
            hitPos.x + blastRadius, hitPos.y + 2.5, hitPos.z + blastRadius
        );
        List<LivingEntity> targets = serverLevel.getEntitiesOfClass(
            LivingEntity.class,
            area,
            target -> target != player && target.isAlive()
        );
        for (LivingEntity target : targets) {
            target.hurtServer(serverLevel, serverLevel.damageSources().playerAttack(player), fangDamage);
            target.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 40, 0));
            triggerShatterMark(serverLevel, player, target, multiplier);
        }

        // คูลดาวน์สั้น (0.6 วิ) เพื่อกดคลิกขวากลางอากาศต่อคอมโบธรณีพิโรธได้ทันทีตอนลอยถึงจุดสูงสุด
        player.getCooldowns().addCooldown(stack, 12);
        return true;
    }

    // ==================== สกิล: ธรณีพิโรธ (Earthquake Drop — กลางอากาศ + คลิกขวา ดิ่งกระแทกพื้น + เขี้ยว 2 ชั้น) ====================
    private boolean startEarthquakeDrop(ServerLevel serverLevel, Player player, ItemStack stack, double multiplier) {
        Vec3 look = player.getLookAngle().normalize();
        double diveY = Math.min(look.y, -0.65);
        Vec3 diveDir = new Vec3(look.x, diveY, look.z).normalize();

        player.setDeltaMovement(diveDir.scale(1.85));
        player.syncVelocity = true;
        player.resetFallDistance();
        player.startAutoSpinAttack(60, 0.0f, stack);

        ACTIVE_EARTHQUAKE_DROPS.put(player.getUUID(), new EarthquakeDropState(
            player.getY(), multiplier, serverLevel.getGameTime() + 45
        ));

        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.CREAKING_ATTACK, SoundSource.PLAYERS, 1.2f, 0.7f);

        player.getCooldowns().addCooldown(stack, 25); // CD 1.25 วิ
        return true;
    }

    private void triggerEarthquakeDropImpact(ServerLevel serverLevel, Player player, double startY, double multiplier) {
        double dropHeight = Math.max(0.0, startY - player.getY());
        double heightRatio = Math.clamp(dropHeight / 12.0, 0.0, 1.0);
        float damage = (float) ((6.0 + heightRatio * 4.0) * multiplier); // 6.0D - 10.0D
        double radius = 6.0 * multiplier;

        // เสียงแผ่นดินไหวหนักหน่วง
        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.ANVIL_LAND, SoundSource.PLAYERS, 1.2f, 0.65f);
        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.CREAKING_DEATH, SoundSource.PLAYERS, 1.3f, 0.8f);
        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS, 1.0f, 0.75f);

        BlockParticleOption mossParticle = new BlockParticleOption(ParticleTypes.BLOCK, Blocks.MOSS_BLOCK.defaultBlockState());
        BlockParticleOption stoneParticle = new BlockParticleOption(ParticleTypes.BLOCK, Blocks.MOSSY_COBBLESTONE.defaultBlockState());

        serverLevel.sendParticles(ParticleTypes.EXPLOSION, player.getX(), player.getY() + 0.5, player.getZ(), 6, 1.5, 0.4, 1.5, 0.0);
        serverLevel.sendParticles(mossParticle, player.getX(), player.getY() + 0.5, player.getZ(), 50, 2.2, 0.6, 2.2, 0.15);
        serverLevel.sendParticles(stoneParticle, player.getX(), player.getY() + 0.4, player.getZ(), 40, 2.0, 0.5, 2.0, 0.14);
        serverLevel.sendParticles(ParticleTypes.POOF, player.getX(), player.getY() + 0.3, player.getZ(), 20, 1.8, 0.25, 1.8, 0.08);

        // ดาเมจ + งัดศัตรูรอบ 6 บล็อกขึ้นฟ้า + Slow III + เช็กคอมโบ Shatter Mark
        AABB area = player.getBoundingBox().inflate(radius);
        List<LivingEntity> targets = serverLevel.getEntitiesOfClass(
            LivingEntity.class,
            area,
            target -> target != player && target.isAlive() && target.distanceTo(player) <= radius
        );

        for (LivingEntity target : targets) {
            boolean wasGlowing = target.isCurrentlyGlowing();
            float totalDamage = damage + (wasGlowing ? (float) (5.0 * multiplier) : 0.0f);
            target.hurtServer(serverLevel, serverLevel.damageSources().playerAttack(player), totalDamage);
            target.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 40, 2)); // Slow III 2 วิ

            if (wasGlowing) {
                target.removeEffect(MobEffects.GLOWING);
                serverLevel.sendParticles(ParticleTypes.EXPLOSION, target.getX(), target.getY() + 0.9, target.getZ(), 1, 0.1, 0.1, 0.1, 0.0);
                serverLevel.sendParticles(ParticleTypes.WHITE_ASH, target.getX(), target.getY() + 1.0, target.getZ(), 18, 0.4, 0.5, 0.4, 0.08);
            }

            Vec3 away = target.position().subtract(player.position());
            Vec3 horiz = new Vec3(away.x, 0.0, away.z);
            Vec3 dir = horiz.lengthSqr() > 0.001 ? horiz.normalize() : player.getLookAngle();
            target.setDeltaMovement(dir.x * 0.7, 0.65, dir.z * 0.7);
            target.syncVelocity = true;
        }

        // เสกเขี้ยว EvokerFangs ล้อมเป็นวงแหวน 2 ชั้น (ชั้นใน 8 ตัว / ชั้นนอก 12 ตัว ดีเลย์ 4 ticks)
        long baseTick = serverLevel.getServer().getTickCount();
        for (int i = 0; i < 8; i++) {
            double angle = (2.0 * Math.PI * i) / 8.0;
            double fx = player.getX() + Math.cos(angle) * 2.5;
            double fz = player.getZ() + Math.sin(angle) * 2.5;
            double fy = findGroundY(serverLevel, fx, player.getY(), fz);
            serverLevel.addFreshEntity(new EvokerFangs(serverLevel, fx, fy, fz, (float) angle, 0, player));
            spawnFangAshBurst(serverLevel, fx, fy, fz);
        }
        for (int i = 0; i < 12; i++) {
            double angle = (2.0 * Math.PI * i) / 12.0;
            double fx = player.getX() + Math.cos(angle) * 5.0;
            double fz = player.getZ() + Math.sin(angle) * 5.0;
            double fy = findGroundY(serverLevel, fx, player.getY(), fz);
            serverLevel.addFreshEntity(new EvokerFangs(serverLevel, fx, fy, fz, (float) angle, 4, player));
            PENDING_FANG_DUST.add(new PendingFangDust(serverLevel.dimension(), fx, fy, fz, baseTick + 4));
        }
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

            // คอมโบ Shatter Mark: ถ้าติด Glowing อยู่แล้ว -> ระเบิดมาร์กโบนัส +5.0D!
            triggerShatterMark(serverLevel, player, target, multiplier);

            EvokerFangs fangs = new EvokerFangs(serverLevel, target.getX(), target.getY(), target.getZ(), 0.0f, 0, player);
            serverLevel.addFreshEntity(fangs);
            spawnFangAshBurst(serverLevel, target.getX(), target.getY(), target.getZ());
        }

        player.getCooldowns().addCooldown(stack, 25);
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

    // ==================== สกิล 2: คลิกขวา + Aim (ไม่ต้องกด Shift) TP สลับกับตัวที่ติด Glowing ====================
    private boolean castSwapTeleport(ServerLevel serverLevel, Player player, ItemStack stack, double multiplier) {
        if (!player.onGround()) {
            return false;
        }

        double maxRange = 30.0 * multiplier;
        LivingEntity target = findClosestAimedGlowingEntity(serverLevel, player, maxRange);

        if (target == null) {
            return false;
        }

        double px = player.getX(), py = player.getY(), pz = player.getZ();
        double tx = target.getX(), ty = target.getY(), tz = target.getZ();

        player.teleportTo(tx, ty, tz);
        target.teleportTo(px, py, pz);

        target.removeEffect(MobEffects.GLOWING);

        int effectTicks = (int) Math.round(40 * multiplier);
        player.addEffect(new MobEffectInstance(MobEffects.SPEED, effectTicks, 1));
        target.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, effectTicks, 0));

        BlockParticleOption mossParticle = new BlockParticleOption(ParticleTypes.BLOCK, Blocks.MOSS_BLOCK.defaultBlockState());
        serverLevel.playSound(null, tx, ty, tz, SoundEvents.RESPAWN_ANCHOR_CHARGE, SoundSource.PLAYERS, 1.0f, 1.0f);
        serverLevel.playSound(null, px, py, pz, SoundEvents.RESPAWN_ANCHOR_CHARGE, SoundSource.PLAYERS, 1.0f, 1.0f);
        serverLevel.sendParticles(ParticleTypes.SONIC_BOOM, tx, ty + 1.0, tz, 2, 0.3, 0.5, 0.3, 0.0);
        serverLevel.sendParticles(ParticleTypes.SONIC_BOOM, px, py + 1.0, pz, 2, 0.3, 0.5, 0.3, 0.0);
        serverLevel.sendParticles(ParticleTypes.GUST, tx, ty + 1.0, tz, 6, 0.4, 0.6, 0.4, 0.05);
        serverLevel.sendParticles(ParticleTypes.GUST, px, py + 1.0, pz, 6, 0.4, 0.6, 0.4, 0.05);
        serverLevel.sendParticles(mossParticle, tx, ty + 0.8, tz, 18, 0.4, 0.6, 0.4, 0.1);
        serverLevel.sendParticles(mossParticle, px, py + 0.8, pz, 18, 0.4, 0.6, 0.4, 0.1);
        serverLevel.sendParticles(ParticleTypes.WHITE_ASH, tx, ty + 1.0, tz, 16, 0.4, 0.6, 0.4, 0.05);
        serverLevel.sendParticles(ParticleTypes.WHITE_ASH, px, py + 1.0, pz, 16, 0.4, 0.6, 0.4, 0.05);

        player.getCooldowns().addCooldown(stack, 30);
        return true;
    }

    // ==================== สกิล 5 (ท่าไม้ตาย): ย่อ + ค้าง 0.6-4 วิ (เสกเขี้ยวล็อกเป้า + Shatter Mark + คลื่น 1/4/8 ทิศ + ซ้ำด้วยคลื่นหยดน้ำ) ====================
    private void castUltimateFangs(ServerLevel serverLevel, Player player, ItemStack stack, double multiplier, int usedTicks) {
        double progress = Math.clamp((usedTicks - 12.0) / 68.0, 0.0, 1.0);

        int directions;
        if (usedTicks >= 80) {
            directions = 8;
        } else if (usedTicks >= 46) {
            directions = 4;
        } else {
            directions = 1;
        }

        double baseDist = 7.0 + progress * (15.0 - 7.0);
        int maxDist = (int) Math.round(baseDist * multiplier);

        double cx = player.getX();
        double cy = player.getY();
        double cz = player.getZ();
        long baseTick = serverLevel.getServer().getTickCount();

        BlockParticleOption mossParticle = new BlockParticleOption(ParticleTypes.BLOCK, Blocks.MOSS_BLOCK.defaultBlockState());

        float volume = (float) (0.9 + progress * 0.6);
        serverLevel.playSound(null, cx, cy, cz,
            SoundEvents.CREAKING_DEATH, SoundSource.PLAYERS, volume, 0.8f);
        serverLevel.playSound(null, cx, cy, cz,
            SoundEvents.EVOKER_PREPARE_ATTACK, SoundSource.PLAYERS, volume, 0.9f);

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

            // คอมโบ Shatter Mark: ถ้าติด Glowing อยู่แล้ว -> ระเบิดมาร์กโบนัส +5.0D!
            triggerShatterMark(serverLevel, player, target, multiplier);

            EvokerFangs lockFangs = new EvokerFangs(serverLevel, target.getX(), target.getY(), target.getZ(), 0.0f, 0, player);
            serverLevel.addFreshEntity(lockFangs);
            spawnFangAshBurst(serverLevel, target.getX(), target.getY(), target.getZ());

            serverLevel.sendParticles(mossParticle, target.getX(), target.getY() + 0.4, target.getZ(), 10, 0.3, 0.2, 0.3, 0.08);
        }

        // รอบแรก: คลื่นเส้นตรง 1 / 4 / 8 ทิศ
        double baseAngle = Math.toRadians(player.getYRot() + 90.0);
        double angleStep = (2.0 * Math.PI) / directions;

        for (int dir = 0; dir < directions; dir++) {
            double angle = baseAngle + dir * angleStep;
            double dx = Math.cos(angle);
            double dz = Math.sin(angle);

            for (int step = 1; step <= maxDist; step++) {
                double fx = cx + dx * step;
                double fz = cz + dz * step;
                double fy = findGroundY(serverLevel, fx, cy, fz);

                int delay = 2 + step;
                EvokerFangs waveFangs = new EvokerFangs(serverLevel, fx, fy, fz, (float) angle, delay, player);
                serverLevel.addFreshEntity(waveFangs);

                PENDING_FANG_DUST.add(new PendingFangDust(
                    serverLevel.dimension(), fx, fy, fz,
                    baseTick + delay
                ));

                serverLevel.sendParticles(mossParticle, fx, fy + 0.3, fz, 5, 0.2, 0.1, 0.2, 0.05);
            }
        }

        // รอบสอง (ซ้ำหลังรอบแรกจบ 0.1 วิ = 2 ticks): คลื่นวงแหวนเขี้ยวหยดน้ำ ความถี่เพิ่มขึ้นตามระดับ 1 / 4 / 8 ทิศ
        int rippleStartDelay = (2 + maxDist) + 2; // 0.1 วิ หลังเขี้ยวเส้นตรงตัวสุดท้ายผุด
        double ringStep;
        double fangSpacing;
        int ringDelayStep;
        double rippleMaxRadius;

        if (directions == 8) {
            // ระดับ 8 ทิศ (ชาร์จเต็ม): แผ่ทุก 1.5 บล็อก สูงสุด 9 บล็อก (คมชัด ไม่รกตา)
            ringStep = 1.5;
            fangSpacing = 2.0;
            ringDelayStep = 2;
            rippleMaxRadius = Math.min(maxDist, 9.0);
        } else if (directions == 4) {
            // ระดับ 4 ทิศ: ความถี่ระดับกลาง แผ่ทุก 2.0 บล็อก สูงสุด 8 บล็อก
            ringStep = 2.0;
            fangSpacing = 2.5;
            ringDelayStep = 2;
            rippleMaxRadius = Math.min(maxDist, 8.0);
        } else {
            // ระดับ 1 ทิศ: ความถี่เริ่มต้น แผ่ทุก 2.5 บล็อก สูงสุด 7.5 บล็อก
            ringStep = 2.5;
            fangSpacing = 3.2;
            ringDelayStep = 3;
            rippleMaxRadius = Math.min(maxDist, 7.5);
        }

        float ringDamage = (float) (4.0 * multiplier);
        int ringIdx = 0;
        for (double r = ringStep; r <= rippleMaxRadius + 0.01; r += ringStep) {
            int fangCount = Math.max(6, (int) Math.round((2.0 * Math.PI * r) / fangSpacing));
            double angleOffset = ringIdx * 0.2;
            long triggerTick = baseTick + rippleStartDelay + ((long) ringIdx * ringDelayStep);

            PENDING_RIPPLE_RINGS.add(new PendingFangRippleRing(
                player.getUUID(), serverLevel.dimension(),
                cx, cy, cz, r, fangCount, angleOffset,
                ringDamage, multiplier, true, triggerTick
            ));
            ringIdx++;
        }

        int cooldown = (int) Math.round(50 + progress * 30);
        player.getCooldowns().addCooldown(stack, cooldown);
    }

    // ==================== สกิล 6: ย่อ + คลิกขวาปล่อยไว -> คลื่นวงแหวนคมเขี้ยวแบบหยดน้ำ (แผ่เป็นวงกลม 1-6 บล็อก วงละ 4.0D) ====================
    private boolean castFangRippleWave(ServerLevel serverLevel, Player player, ItemStack stack, double multiplier) {
        double cx = player.getX();
        double cy = player.getY();
        double cz = player.getZ();
        float ringDamage = (float) (4.0 * multiplier);

        BlockParticleOption mossParticle = new BlockParticleOption(ParticleTypes.BLOCK, Blocks.MOSS_BLOCK.defaultBlockState());
        serverLevel.playSound(null, cx, cy, cz,
            SoundEvents.CREAKING_ATTACK, SoundSource.PLAYERS, 1.15f, 0.85f);
        serverLevel.playSound(null, cx, cy, cz,
            SoundEvents.EVOKER_PREPARE_ATTACK, SoundSource.PLAYERS, 1.0f, 1.05f);
        serverLevel.sendParticles(mossParticle, cx, cy + 0.35, cz, 24, 0.8, 0.2, 0.8, 0.1);

        long baseTick = serverLevel.getServer().getTickCount();
        // จำนวนเขี้ยวขยายตามเส้นรอบวงแต่ละชั้น (1 -> 6 บล็อก) แบบพอดีตา ไม่รก
        int[] fangCountsPerRing = { 6, 8, 10, 12, 16, 18 };

        for (int idx = 0; idx < fangCountsPerRing.length; idx++) {
            double radius = idx + 1.0;
            int count = fangCountsPerRing[idx];
            int delay = idx * 3; // แผ่ออกทีละวง (0, 3, 6, 9, 12, 15 ticks)
            double angleOffset = idx * 0.2;

            if (delay == 0) {
                triggerRippleRingPulse(serverLevel, player, cx, cy, cz, radius, count, angleOffset, ringDamage, multiplier, true);
            } else {
                PENDING_RIPPLE_RINGS.add(new PendingFangRippleRing(
                    player.getUUID(), serverLevel.dimension(),
                    cx, cy, cz, radius, count, angleOffset,
                    ringDamage, multiplier, true, baseTick + delay
                ));
            }
        }

        player.getCooldowns().addCooldown(stack, 40); // CD 2 วิ
        return true;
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

    private LivingEntity findClosestAimedGlowingEntity(Level level, Player player, double maxRange) {
        AABB area = player.getBoundingBox().inflate(maxRange);
        List<LivingEntity> glowingTargets = level.getEntitiesOfClass(
            LivingEntity.class,
            area,
            target -> target != player
                && target.isAlive()
                && target.isCurrentlyGlowing()
                && target.onGround()
                && target.distanceTo(player) <= maxRange
        );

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