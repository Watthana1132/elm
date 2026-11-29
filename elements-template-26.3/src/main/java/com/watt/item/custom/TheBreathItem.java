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
    // สีหลอดชาร์จ (ธีมธาตุลม: ฟ้าอ่อน -> ขาวสว่าง / ม่านลมสีฟ้าเรืองแสง)
    private static final int COLOR_WIND_START = 0x55CCFF;
    private static final int COLOR_WIND_FULL = 0xFFFFFF;
    private static final int COLOR_DEFLECT_FULL = 0x80FFFF;
    private static final int COLOR_DEFLECT_LOW = 0x3377AA;

    private static final Map<Integer, Integer> LIVE_CHARGE_BAR_RATIO = Collections.synchronizedMap(new HashMap<>());
    private static final Map<Integer, Integer> LIVE_CHARGE_BAR_COLOR = Collections.synchronizedMap(new HashMap<>());

    // กันลูปหลังชาร์จ/ตั้งม่านลมจบ
    private static final Map<UUID, Long> HOLD_LOCK_CLIENT = new HashMap<>();
    private static final Map<UUID, Long> HOLD_LOCK_SERVER = new HashMap<>();

    public TheBreathItem(Properties properties) {
        super(properties);
    }

    // ==========================================
    // Tooltip คำอธิบายสกิล
    // ==========================================
    @SuppressWarnings("deprecation")
    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, TooltipDisplay displayComponent, Consumer<Component> textConsumer, TooltipFlag flag) {
        textConsumer.accept(Component.literal("✦ ธาตุลม (Wind Element)").withStyle(ChatFormatting.AQUA, ChatFormatting.BOLD));
        textConsumer.accept(Component.literal("• Passive บนพื้น: Regen I, Speed I, Jump Boost II").withStyle(ChatFormatting.GRAY));
        textConsumer.accept(Component.literal("• Passive กลางอากาศ: Slow Falling I, Strength II (+พลังสกิล 15%)").withStyle(ChatFormatting.GRAY));
        textConsumer.accept(Component.literal(""));
        textConsumer.accept(Component.literal("• คลิกขวา (บนพื้น): ยิง Wind Charge (CD 1 วิ)").withStyle(ChatFormatting.WHITE));
        textConsumer.accept(Component.literal("• คลิกขวา (กลางอากาศ): Riptide Dash + Gust ดาเมจ 4.0D").withStyle(ChatFormatting.AQUA));
        textConsumer.accept(Component.literal("• คลิกขวาค้าง (สูงสุด 3 วิ): ม่านลมสะท้อน ปัด/สะท้อนกระสุนทุกชนิด").withStyle(ChatFormatting.YELLOW));
        textConsumer.accept(Component.literal("• ย่อ + ก้มหน้า + คลิกขวา: ผลักศัตรู 4 บล็อก + พิษวาโย Wither II (CD 3 วิ)").withStyle(ChatFormatting.GREEN));
        textConsumer.accept(Component.literal("• ย่อ + คลิกขวาค้าง (1.5 วิ): คมมีดวายุ ทะลุ 14 บล็อก ดาเมจ 6.0D (CD 3 วิ)").withStyle(ChatFormatting.GOLD));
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
        }

        boolean isHolding = slot == EquipmentSlot.MAINHAND || slot == EquipmentSlot.OFFHAND;
        if (isHolding && player.isAutoSpinAttack()) {
            level.sendParticles(ParticleTypes.GUST, player.getX(), player.getY() + 1.0, player.getZ(), 2, 0.3, 0.3, 0.3, 0.05);
            level.sendParticles(ParticleTypes.SONIC_BOOM, player.getX(), player.getY() + 1.0, player.getZ(), 5, 0.3, 0.3, 0.3, 0.05);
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
        ItemStack stack = player.getItemInHand(hand);
        double multiplier = !player.onGround() ? 1.15 : 1.0;

        // สกิล 2: ย่อ + ก้มหน้าลงพื้น (>= 60 องศา) + คลิกขวา -> ผลักศัตรู 4 บล็อก + Wither II ทันที
        if (player.isShiftKeyDown() && player.getXRot() >= 60.0F) {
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
        double multiplier = !player.onGround() ? 1.15 : 1.0;

        if (player.isShiftKeyDown()) {
            // ==================== สกิล 4: ย่อ + คลิกขวาค้าง 1.5 วิ (30 ticks) -> คมมีดวายุ ====================
            if (usedTicks >= 5 && usedTicks < 30) {
                float ratio = usedTicks / 30.0F;
                setLiveCharge(stack, ratio, lerpColor(COLOR_WIND_START, COLOR_WIND_FULL, ratio));
            }

            if (level instanceof ServerLevel serverLevel && usedTicks >= 8 && usedTicks < 30 && usedTicks % 6 == 0) {
                serverLevel.sendParticles(ParticleTypes.CLOUD, player.getX(), player.getY() + 1.0, player.getZ(), 5, 0.4, 0.3, 0.4, 0.03);
                serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
                    SoundEvents.BREEZE_INHALE, SoundSource.PLAYERS, 0.5f, 1.1f + (usedTicks / 30.0f) * 0.5f);
            }

            if (usedTicks >= 30) {
                if (level instanceof ServerLevel serverLevel) {
                    castGaleSlash(serverLevel, player, stack, multiplier);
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

            // ครบเวลาสูงสุด 3 วิ -> ปิดม่านลม + ติด CD 1.5 วิ + กันลูป
            if (usedTicks >= maxDeflectTicks) {
                if (level instanceof ServerLevel) {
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

        int usedTicks = getUseDuration(stack, entity) - timeLeft;
        double multiplier = !player.onGround() ? 1.15 : 1.0;

        if (!player.isShiftKeyDown()) {
            if (usedTicks < 8) {
                // ปล่อยไว -> สกิล 1 (บนพื้น: Wind Charge) หรือ สกิล 5 (กลางอากาศ: Air Dash)
                if (!player.onGround()) {
                    return castAirDash(serverLevel, player, stack, multiplier);
                } else {
                    return castWindCharge(serverLevel, player, stack);
                }
            } else {
                // ปล่อยหลังตั้งม่านลมสะท้อน -> ติดคูลดาวน์สั้นๆ 1.5 วิ (30 ticks)
                player.getCooldowns().addCooldown(stack, 30);
                return true;
            }
        }

        return false;
    }

    // ==================== สกิล 1: ยิง Wind Charge (CD 1 วิ) ====================
    private boolean castWindCharge(ServerLevel serverLevel, Player player, ItemStack stack) {
        WindCharge windCharge = new WindCharge(player, serverLevel, player.getX(), player.getEyeY() - 0.1, player.getZ());
        windCharge.shootFromRotation(player, player.getXRot(), player.getYRot(), 0.0f, 1.5f, 0.5f);
        serverLevel.addFreshEntity(windCharge);

        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.WIND_CHARGE_THROW, SoundSource.PLAYERS, 1.0f, 1.0f);

        player.getCooldowns().addCooldown(stack, 20);
        return true;
    }

    // ==================== สกิล 2: ย่อ + ก้มหน้า + คลิกขวา ผลักศัตรู 4 บล็อก + Wither II (2 วิ) ====================
    private boolean castWindPush(ServerLevel serverLevel, Player player, ItemStack stack, double multiplier) {
        double radius = 4.0 * multiplier;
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
        serverLevel.sendParticles(ParticleTypes.GUST_EMITTER_SMALL, player.getX(), player.getY() + 1.0, player.getZ(), 6, 1.5, 0.5, 1.5, 0.1);

        int witherTicks = (int) Math.round(40 * multiplier);
        double pushStrength = 1.4 * multiplier;

        for (LivingEntity target : targets) {
            Vec3 away = target.position().subtract(player.position());
            Vec3 horizontal = new Vec3(away.x, 0, away.z);
            Vec3 dir = horizontal.lengthSqr() > 0.001 ? horizontal.normalize() : player.getLookAngle();

            target.setDeltaMovement(dir.x * pushStrength, 0.45 * multiplier, dir.z * pushStrength);
            target.syncVelocity = true;
            target.addEffect(new MobEffectInstance(MobEffects.WITHER, witherTicks, 1));
        }

        player.getCooldowns().addCooldown(stack, 60);
        return true;
    }

    // ==================== สกิล 3: ม่านลมสะท้อน (ปัด/สะท้อนโปรเจกไทล์ทุกชนิด) ====================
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
                serverLevel.sendParticles(ParticleTypes.CLOUD, px, py, pz, 2, 0.05, 0.05, 0.05, 0.01);
                serverLevel.sendParticles(ParticleTypes.GUST, px, py, pz, 5, 0.05, 0.05, 0.05, 0.01);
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

            serverLevel.playSound(null, proj.getX(), proj.getY(), proj.getZ(),
                SoundEvents.BREEZE_WIND_CHARGE_BURST.value(), SoundSource.PLAYERS, 1.0f, 1.6f);
            serverLevel.sendParticles(ParticleTypes.GUST, proj.getX(), proj.getY(), proj.getZ(), 4, 0.2, 0.2, 0.2, 0.05);
        }
    }

    // ==================== สกิล 4: ย่อ + คลิกขวาค้าง 1.5 วิ -> คมมีดวายุ (ทะลุ 14 บล็อก ดาเมจ 6.0D) ====================
    private void castGaleSlash(ServerLevel serverLevel, Player player, ItemStack stack, double multiplier) {
        double maxRange = 14.0 * multiplier;
        float damage = (float) (6.0 * multiplier);

        Vec3 startPos = player.getEyePosition().subtract(0, 0.2, 0);
        Vec3 lookVec = player.getLookAngle().normalize();
        Vec3 endPos = startPos.add(lookVec.scale(maxRange));

        BlockHitResult blockHit = serverLevel.clip(new ClipContext(
            startPos, endPos, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        double actualRange = blockHit.getType() != HitResult.Type.MISS
            ? startPos.distanceTo(blockHit.getLocation())
            : maxRange;

        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.PLAYERS, 1.4f, 1.2f);
        serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.BREEZE_WIND_CHARGE_BURST.value(), SoundSource.PLAYERS, 1.2f, 1.3f);

        Set<LivingEntity> hitTargets = new HashSet<>();

        for (double d = 1.0; d <= actualRange; d += 0.8) {
            Vec3 pos = startPos.add(lookVec.scale(d));

            if (d % 1.6 < 0.8) {
                serverLevel.sendParticles(ParticleTypes.SWEEP_ATTACK, pos.x, pos.y, pos.z, 5, 0.05, 0.05, 0.5, 0.0);
            }
            serverLevel.sendParticles(ParticleTypes.GUST, pos.x, pos.y, pos.z, 4, 0.35, 0.2, 0.35, 0.02);
            serverLevel.sendParticles(ParticleTypes.CLOUD, pos.x, pos.y, pos.z, 3, 0.4, 0.15, 0.4, 0.03);
            

            AABB hitBox = new AABB(pos.x - 1.2, pos.y - 1.0, pos.z - 1.2, pos.x + 1.2, pos.y + 1.0, pos.z + 1.2);
            for (LivingEntity target : serverLevel.getEntitiesOfClass(LivingEntity.class, hitBox, e -> e != player && e.isAlive())) {
                if (hitTargets.add(target)) {
                    target.hurtServer(serverLevel, serverLevel.damageSources().playerAttack(player), damage);
                    target.setDeltaMovement(lookVec.x * 1.1 * multiplier, 0.35, lookVec.z * 1.1 * multiplier);
                    target.syncVelocity = true;
                }
            }
        }

        player.getCooldowns().addCooldown(stack, 60);
    }

    // ==================== สกิล 5: กลางอากาศ + คลิกขวา Riptide Dash + Gust (ดาเมจ 4.0D) ====================
    private boolean castAirDash(ServerLevel serverLevel, Player player, ItemStack stack, double multiplier) {
        Vec3 lookDir = player.getLookAngle().normalize();
        double thrust = 1.5 * multiplier;

        Vec3 startPos = player.position().add(0, 1.0, 0);
        Set<LivingEntity> hitTargets = new HashSet<>();
        float damage = (float) (4.0 * multiplier);

        for (double d = 0.5; d <= 3.0 * multiplier; d += 0.5) {
            Vec3 checkPos = startPos.add(lookDir.scale(d));
            serverLevel.sendParticles(ParticleTypes.GUST, checkPos.x, checkPos.y, checkPos.z, 1, 0.2, 0.2, 0.2, 0.02);

            AABB hitBox = new AABB(checkPos.x - 1.0, checkPos.y - 1.0, checkPos.z - 1.0,
                checkPos.x + 1.0, checkPos.y + 1.0, checkPos.z + 1.0);
            for (LivingEntity target : serverLevel.getEntitiesOfClass(LivingEntity.class, hitBox, e -> e != player && e.isAlive())) {
                if (hitTargets.add(target)) {
                    target.hurtServer(serverLevel, serverLevel.damageSources().playerAttack(player), damage);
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