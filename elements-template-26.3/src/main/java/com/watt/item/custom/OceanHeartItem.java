package com.watt.item.custom;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUseAnimation;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public class OceanHeartItem extends Item {
    // สีหลอดชาร์จ (ธีมธาตุน้ำ: น้ำเงินเข้ม -> ฟ้าสว่าง / พิษวารี: น้ำเงิน -> ม่วงทะเล)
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

    public OceanHeartItem(Properties properties) {
        super(properties);
    }

    // ==========================================
    // Tooltip คำอธิบายสกิล
    // ==========================================
    @SuppressWarnings("deprecation")
    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, TooltipDisplay displayComponent, Consumer<Component> textConsumer, TooltipFlag flag) {
        textConsumer.accept(Component.literal("✦ ธาตุน้ำ (Water Element)").withStyle(ChatFormatting.BLUE, ChatFormatting.BOLD));
        textConsumer.accept(Component.literal("• Passive ในน้ำ/ฝน: Regen I, Dolphin II, Water Breathing, Strength II").withStyle(ChatFormatting.GRAY));
        textConsumer.accept(Component.literal("• Passive บนบก: Frost Walker I (พลังสกิลลดลง 15% เมื่อตัวแห้ง)").withStyle(ChatFormatting.GRAY));
        textConsumer.accept(Component.literal(""));
        textConsumer.accept(Component.literal("• คลิกขวา (ยืนปกติ): ระเบิดวารีรอบตัว 10 บล็อก ดาเมจ 3.5D + ดีดลอยทุกตัว (CD 1.5 วิ)").withStyle(ChatFormatting.AQUA));
        textConsumer.accept(Component.literal("• ในน้ำ/ฝน + วิ่ง/ว่ายน้ำ + คลิกขวา: Riptide Dash ดาเมจ 5.0D (CD 2 วิ)").withStyle(ChatFormatting.AQUA));
        textConsumer.accept(Component.literal("• คลิกขวาค้าง (1.5-6 วิ) + Aim: คลื่นโซนิกวารี 5-20 บล็อก ดาเมจ 5-16D").withStyle(ChatFormatting.BLUE));
        textConsumer.accept(Component.literal("• ย่อ + ก้มหน้า + คลิกขวา: ธาราชำระล้าง ล้างดีบัฟทุกชนิด + ดับไฟ (CD 5 วิ)").withStyle(ChatFormatting.GREEN));
        textConsumer.accept(Component.literal("• ย่อ + คลิกขวาค้าง (3 วิ): พิษวารีรอบตัว 7 บล็อก Wither II & Slow II (CD 4 วิ)").withStyle(ChatFormatting.DARK_PURPLE));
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
        }

        boolean isWet = player.isInWater() || player.isInWaterOrRain();
        boolean isHolding = slot == EquipmentSlot.MAINHAND || slot == EquipmentSlot.OFFHAND;

        if (isHolding && player.isAutoSpinAttack()) {
            level.sendParticles(ParticleTypes.BUBBLE_POP, player.getX(), player.getY() + 1.0, player.getZ(), 10, 0.4, 0.4, 0.4, 0.08);
            level.sendParticles(ParticleTypes.SPLASH, player.getX(), player.getY() + 1.0, player.getZ(), 5, 0.4, 0.4, 0.4, 0.02);
        }

        if (!isWet && player.onGround()) {
            applyFrostWalker(level, player);
        }

        if (level.getGameTime() % 5 != 0) {
            return;
        }

        if (isWet) {
            MobEffectInstance regen = player.getEffect(MobEffects.REGENERATION);
            if (regen == null || regen.getDuration() < 55) {
                player.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 100, 0, true, false, true));
            }
            player.addEffect(new MobEffectInstance(MobEffects.DOLPHINS_GRACE, 20, 1, true, false, true));
            player.addEffect(new MobEffectInstance(MobEffects.WATER_BREATHING, 20, 0, true, false, true));
            player.addEffect(new MobEffectInstance(MobEffects.STRENGTH, 20, 1, true, false, true));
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
        ItemStack stack = player.getItemInHand(hand);

        // สกิล 4: ย่อ + ก้มหน้า (>= 60 องศา) + คลิกขวา -> ธาราชำระล้าง
        if (player.isShiftKeyDown() && player.getXRot() >= 60.0F) {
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

        int usedTicks = getUseDuration(stack, entity) - remainingUseDuration;
        Map<UUID, Long> lockMap = level.isClientSide() ? HOLD_LOCK_CLIENT : HOLD_LOCK_SERVER;
        boolean isWet = player.isInWater() || player.isInWaterOrRain();
        double multiplier = isWet ? 1.0 : 0.85;

        if (player.isShiftKeyDown()) {
            // สกิล 1: ย่อ + คลิกขวาค้าง 3 วิ (60 ticks) -> พิษวารีรอบตัว 7 บล็อก
            if (usedTicks >= 5 && usedTicks < 60) {
                float ratio = usedTicks / 60.0F;
                setLiveCharge(stack, ratio, lerpColor(COLOR_TOXIC_START, COLOR_TOXIC_FULL, ratio));
            }

            if (level instanceof ServerLevel serverLevel && usedTicks >= 8 && usedTicks < 60 && usedTicks % 8 == 0) {
                serverLevel.sendParticles(ParticleTypes.BUBBLE_POP, player.getX(), player.getY() + 0.8, player.getZ(), 10, 1.0, 0.4, 1.0, 0.05);
                serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
                    SoundEvents.BUBBLE_COLUMN_WHIRLPOOL_AMBIENT, SoundSource.PLAYERS, 0.5f, 1.0f + (usedTicks / 60.0f) * 0.4f);
            }

            if (usedTicks >= 60) {
                if (level instanceof ServerLevel serverLevel) {
                    castToxicTide(serverLevel, player, stack, multiplier);
                }
                clearLiveCharge(stack);
                lockMap.put(player.getUUID(), level.getGameTime());
                player.stopUsingItem();
            }
        } else {
            // สกิล 3: คลิกขวาค้าง (Min 1.5 วิ / 30 ticks - Max 6 วิ / 120 ticks) -> คลื่นโซนิกวารี
            if (usedTicks >= 5 && usedTicks < 120) {
                float ratio = usedTicks / 120.0F;
                int barColor = usedTicks < 30
                    ? lerpColor(COLOR_SONIC_EMPTY, COLOR_SONIC_READY, usedTicks / 30.0F)
                    : lerpColor(COLOR_SONIC_READY, COLOR_SONIC_FULL, (usedTicks - 30.0F) / 90.0F);
                setLiveCharge(stack, ratio, barColor);
            }

            if (level instanceof ServerLevel serverLevel && usedTicks >= 10 && usedTicks < 120) {
                if (usedTicks == 30) {
                    serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
                        SoundEvents.RESPAWN_ANCHOR_CHARGE, SoundSource.PLAYERS, 0.6f, 1.3f);
                }
                if (usedTicks % 10 == 0) {
                    serverLevel.sendParticles(ParticleTypes.BUBBLE_POP, player.getX(), player.getY() + 1.0, player.getZ(), 6, 0.4, 0.4, 0.4, 0.05);
                    serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
                        SoundEvents.WARDEN_SONIC_CHARGE, SoundSource.PLAYERS, 0.15f, 1.0f + (usedTicks / 120.0f) * 0.5f);
                }
            }

            if (usedTicks >= 120) {
                if (level instanceof ServerLevel serverLevel) {
                    castSonicWaterWave(serverLevel, player, stack, multiplier, 120);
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
        boolean isWet = player.isInWater() || player.isInWaterOrRain();
        double multiplier = isWet ? 1.0 : 0.85;

        if (!player.isShiftKeyDown()) {
            if (usedTicks < 8) {
                if (player.isInWaterOrRain() && (player.isSwimming() || player.isSprinting())) {
                    return castRiptideDash(serverLevel, player, stack, multiplier);
                } else {
                    return castGeyserBurst(serverLevel, player, stack, multiplier);
                }
            } else if (usedTicks >= 30) {
                castSonicWaterWave(serverLevel, player, stack, multiplier, usedTicks);
                return true;
            }
        }

        return false;
    }

    // ==================== สกิล 1: พิษวารีรอบตัว 7 บล็อก (Wither II + Slow II 3 วิ, CD 4 วิ) ====================
    private void castToxicTide(ServerLevel serverLevel, Player player, ItemStack stack, double multiplier) {
        double radius = 7.0 * multiplier;
        int effectTicks = (int) Math.round(60 * multiplier);

        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.ELDER_GUARDIAN_CURSE, SoundSource.PLAYERS, 0.8f, 1.1f);
        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.GENERIC_SPLASH, SoundSource.PLAYERS, 1.4f, 0.8f);

        int points = 32;
        for (int i = 0; i < points; i++) {
            double angle = 2 * Math.PI * i / points;
            double px = player.getX() + Math.cos(angle) * radius;
            double py = player.getY() + 0.5;
            double pz = player.getZ() + Math.sin(angle) * radius;
            serverLevel.sendParticles(ParticleTypes.BUBBLE_POP, px, py, pz, 5, 0.2, 0.3, 0.2, 0.05);
            serverLevel.sendParticles(ParticleTypes.SPLASH, px, py, pz, 4, 0.2, 0.2, 0.2, 0.05);
        }

        AABB area = player.getBoundingBox().inflate(radius);
        List<LivingEntity> targets = serverLevel.getEntitiesOfClass(
            LivingEntity.class,
            area,
            target -> target != player && target.isAlive() && target.distanceTo(player) <= radius
        );

        for (LivingEntity target : targets) {
            target.addEffect(new MobEffectInstance(MobEffects.WITHER, effectTicks, 1));
            target.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, effectTicks, 1));
            target.clearFire();
        }

        player.getCooldowns().addCooldown(stack, 80);
    }

    // ==================== สกิล 2: ในน้ำ/ฝน + วิ่ง/ว่ายน้ำ + คลิกขวา Riptide Dash ดาเมจ 5.0D (CD 2 วิ) ====================
    private boolean castRiptideDash(ServerLevel serverLevel, Player player, ItemStack stack, double multiplier) {
        Vec3 lookDir = player.getLookAngle().normalize();
        double thrust = 1.25 * multiplier;
        float damage = (float) (5.0 * multiplier);

        Vec3 startPos = player.position().add(0, 1.0, 0);
        Set<LivingEntity> hitTargets = new HashSet<>();

        for (double d = 0.5; d <= 3.0 * multiplier; d += 0.5) {
            Vec3 checkPos = startPos.add(lookDir.scale(d));
            serverLevel.sendParticles(ParticleTypes.BUBBLE_POP, checkPos.x, checkPos.y, checkPos.z, 4, 0.25, 0.25, 0.25, 0.05);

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

        player.getCooldowns().addCooldown(stack, 40);
        return true;
    }

    // ==================== สกิล 3: คลิกขวาค้าง (1.5-6 วิ) + Aim -> คลื่นโซนิกวารี ====================
    private void castSonicWaterWave(ServerLevel serverLevel, Player player, ItemStack stack, double multiplier, int usedTicks) {
        double progress = Math.clamp((usedTicks - 30.0) / 90.0, 0.0, 1.0);

        double range = (5.0 + progress * 15.0) * multiplier;
        float damage = (float) ((5.0 + progress * 11.0) * multiplier);
        int cooldown = (int) Math.round(32 + progress * 98); // 1.6 วิ (32) - 6.5 วิ (130)

        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.WARDEN_SONIC_BOOM, SoundSource.PLAYERS, (float) (1.2 + progress * 1.3), 1.1f);

        Vec3 startPos = player.getEyePosition();
        Vec3 lookVec = player.getLookAngle().normalize();
        Set<LivingEntity> hitTargets = new HashSet<>();

        for (double d = 1.0; d <= range; d += 1.0) {
            Vec3 pos = startPos.add(lookVec.scale(d));
            serverLevel.sendParticles(ParticleTypes.SONIC_BOOM, pos.x, pos.y, pos.z, 1, 0.1, 0.1, 0.1, 0.0);
            serverLevel.sendParticles(ParticleTypes.BUBBLE_POP, pos.x, pos.y, pos.z, 6, 0.35, 0.35, 0.35, 0.05);
            serverLevel.sendParticles(ParticleTypes.SPLASH, pos.x, pos.y, pos.z, 6, 0.35, 0.35, 0.35, 0.05);

            AABB hitBox = new AABB(pos.x - 1.1, pos.y - 1.1, pos.z - 1.1, pos.x + 1.1, pos.y + 1.1, pos.z + 1.1);
            for (LivingEntity target : serverLevel.getEntitiesOfClass(LivingEntity.class, hitBox, e -> e != player && e.isAlive())) {
                if (hitTargets.add(target)) {
                    target.hurtServer(serverLevel, serverLevel.damageSources().sonicBoom(player), damage);
                    target.knockback(0.8 + progress * 0.8, -lookVec.x, -lookVec.z, serverLevel.damageSources().sonicBoom(player), damage);
                    target.clearFire();
                }
            }
        }

        player.getCooldowns().addCooldown(stack, cooldown);
    }

    // ==================== สกิล 4: ย่อ + ก้มหน้า + คลิกขวา -> ธาราชำระล้าง (ล้างดีบัฟ + ดับไฟ) ====================
    private void castSacredCleanse(ServerLevel serverLevel, Player player, ItemStack stack) {
        BlockPos pos = player.blockPosition();

        player.clearFire();
        for (BlockPos checkPos : BlockPos.betweenClosed(pos.offset(-4, -1, -4), pos.offset(4, 2, 4))) {
            if (serverLevel.getBlockState(checkPos).is(Blocks.FIRE) || serverLevel.getBlockState(checkPos).is(Blocks.SOUL_FIRE)) {
                serverLevel.setBlockAndUpdate(checkPos, Blocks.AIR.defaultBlockState());
            }
        }

        List<Holder<MobEffect>> debuffs = List.of(
            MobEffects.SLOWNESS, MobEffects.MINING_FATIGUE, MobEffects.NAUSEA,
            MobEffects.BLINDNESS, MobEffects.HUNGER, MobEffects.WEAKNESS,
            MobEffects.POISON, MobEffects.WITHER, MobEffects.LEVITATION,
            MobEffects.DARKNESS, MobEffects.GLOWING, MobEffects.OOZING
        );
        for (Holder<MobEffect> debuff : debuffs) {
            player.removeEffect(debuff);
        }

        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.CONDUIT_ACTIVATE, SoundSource.PLAYERS, 1.2f, 1.1f);
        serverLevel.sendParticles(ParticleTypes.SPLASH, player.getX(), player.getY() + 0.8, player.getZ(), 50, 1.2, 0.6, 1.2, 0.1);
        serverLevel.sendParticles(ParticleTypes.GLOW, player.getX(), player.getY() + 1.0, player.getZ(), 30, 0.8, 0.8, 0.8, 0.05);

        player.getCooldowns().addCooldown(stack, 100);
    }

    // ==================== สกิล 5: คลิกขวาปล่อยไว -> น้ำพุวารีรอบตัว 10 บล็อก (ดีดลอยทุกตัว!) ====================
    private boolean castGeyserBurst(ServerLevel serverLevel, Player player, ItemStack stack, double multiplier) {
        double radius = 10.0 * multiplier;
        AABB area = player.getBoundingBox().inflate(radius);
        List<LivingEntity> targets = serverLevel.getEntitiesOfClass(
            LivingEntity.class,
            area,
            target -> target != player && target.isAlive() && target.distanceTo(player) <= radius
        );

        if (targets.isEmpty()) {
            return false;
        }

        int points = 32;
        for (int i = 0; i < points; i++) {
            double angle = 2 * Math.PI * i / points;
            double px = player.getX() + Math.cos(angle) * radius;
            double py = player.getY() + 0.3;
            double pz = player.getZ() + Math.sin(angle) * radius;
            serverLevel.sendParticles(ParticleTypes.SPLASH, px, py, pz, 5, 0.2, 0.2, 0.2, 0.08);
            serverLevel.sendParticles(ParticleTypes.BUBBLE_POP, px, py, pz, 3, 0.2, 0.2, 0.2, 0.05);
        }

        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.BUBBLE_COLUMN_UPWARDS_INSIDE, SoundSource.PLAYERS, 1.3f, 1.1f);
        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.GENERIC_SPLASH, SoundSource.PLAYERS, 1.2f, 1.2f);

        float damage = (float) (3.5 * multiplier);

        for (LivingEntity target : targets) {
            target.hurtServer(serverLevel, serverLevel.damageSources().drown(), damage);

            Vec3 currentVel = target.getDeltaMovement();
            target.setDeltaMovement(currentVel.x * 0.4, 1.33 * multiplier, currentVel.z * 0.4);
            target.syncVelocity = true;
            target.clearFire();

            double tx = target.getX();
            double ty = target.getY();
            double tz = target.getZ();
            for (double y = 0.0; y <= 9.0 * multiplier; y += 0.5) {
                serverLevel.sendParticles(ParticleTypes.SPLASH, tx, ty + y, tz, 6, 0.25, 0.1, 0.25, 0.1);
                serverLevel.sendParticles(ParticleTypes.BUBBLE_POP, tx, ty + y, tz, 4, 0.25, 0.1, 0.25, 0.05);
                serverLevel.sendParticles(ParticleTypes.CLOUD, tx, ty + y, tz, 1, 0.15, 0.1, 0.15, 0.02);
            }
        }

        player.getCooldowns().addCooldown(stack, 30);
        return true;
    }
}