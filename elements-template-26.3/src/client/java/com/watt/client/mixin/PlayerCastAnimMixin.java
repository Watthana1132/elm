package com.watt.client.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.watt.anim.SkillAnim;
import com.watt.anim.SkillAnimManager;
import com.watt.item.custom.MahabhutaItem;
import com.watt.item.custom.OceanHeartItem;
import com.watt.item.custom.SolarLampItem;
import com.watt.item.custom.TerraCoreItem;
import com.watt.item.custom.TheBreathItem;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PlayerModel.class)
public abstract class PlayerCastAnimMixin extends HumanoidModel<AvatarRenderState> {

    protected PlayerCastAnimMixin(ModelPart root) {
        super(root);
    }

    // 1. ควบคุมท่าทางตัวละครทั้งหมด (สกิลแอคทีฟ 7 ท่า + ท่าพนมมือตอนกดค้าง)
    @Inject(method = "setupAnim(Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;)V", at = @At("TAIL"))
    private void elements$applySkillAnimations(AvatarRenderState state, CallbackInfo ci) {
        // เช็กก่อนว่ามีสกิลที่กำลังเล่นแอนิเมชันอยู่ไหม
        SkillAnimManager.ActiveAnim active = SkillAnimManager.getClientAnim(state.id);
        if (active != null) {
            float t = clamp01(active.progress(System.currentTimeMillis()));
            applyActiveSkillPose(state, active.anim(), t);
            return;
        }

        // ถ้าไม่มีสกิลแอคทีฟ ให้เล่นท่าพนมมือบริกรรมคาถาตอนกดคลิกขวาค้างเหมือนเดิม
        if (!isCastingElementalSword(state)) return;

        float breathe = (float) Math.sin(state.ageInTicks * 0.22f) * 0.03f;

        this.rightArm.x += 1.15f;
        this.leftArm.x -= 1.15f;
        this.rightArm.z -= 0.6f;
        this.leftArm.z -= 0.6f;

        this.rightArm.xRot = -1.12f + breathe;
        this.rightArm.yRot = -0.58f;
        this.rightArm.zRot = 0.26f;

        this.leftArm.xRot = -1.12f + breathe;
        this.leftArm.yRot = 0.58f;
        this.leftArm.zRot = -0.26f;

        this.head.xRot = Math.max(this.head.xRot, 0.26f);
    }

    // 2. ย้ายดาบให้ลอยแนวนอนกลางอกเฉพาะตอนพนมมือบริกรรมคาถา
    @Inject(
            method = "translateToHand(Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;Lnet/minecraft/world/entity/HumanoidArm;Lcom/mojang/blaze3d/vertex/PoseStack;)V",
            at = @At("HEAD"),
            cancellable = true
    )
    private void elements$levitateSwordHorizontally(AvatarRenderState state, HumanoidArm arm, PoseStack poseStack, CallbackInfo ci) {
        if (SkillAnimManager.getClientAnim(state.id) != null) return;
        if (!isCastingElementalSword(state)) return;

        HumanoidArm usingArm = (state.useItemHand == InteractionHand.MAIN_HAND)
                ? state.mainArm
                : state.mainArm.getOpposite();
        if (arm != usingArm) return;

        ci.cancel();

        float floatBob = (float) Math.sin(state.ageInTicks * 0.22f) * 0.025f;

        if (arm == HumanoidArm.RIGHT) {
            poseStack.translate(0.4219f, -0.4025f + floatBob, -0.5425f);
            poseStack.mulPose(new Matrix4f().rotate(Axis.YP.rotationDegrees(90.0f)));
        } else {
            poseStack.translate(0.5625f, -0.2619f + floatBob, -0.5425f);
            poseStack.mulPose(new Matrix4f().rotate(Axis.ZP.rotationDegrees(90.0f)));
            poseStack.mulPose(new Matrix4f().rotate(Axis.YP.rotationDegrees(-90.0f)));
        }
    }

    // =========================================================================
    // ท่าแอนิเมชันทั้ง 7 แบบสำหรับสกิลทั้งหมดของดาบ 5 เล่ม
    // =========================================================================
    private void applyActiveSkillPose(AvatarRenderState state, SkillAnim anim, float t) {
        boolean rightMain = (state.mainArm == HumanoidArm.RIGHT);
        ModelPart main = rightMain ? this.rightArm : this.leftArm;
        ModelPart off  = rightMain ? this.leftArm  : this.rightArm;
        float side = rightMain ? 1.0f : -1.0f; // +1 = มือขวา, -1 = มือซ้าย

        switch (anim) {
            case LEAP_LAUNCH -> {
                // ดีดตัวขึ้นฟ้า: ชูแขนเหวี่ยงขึ้น + งอขากลางอากาศ + เงยหน้า
                float w = punchCurve(t, 0.22f);
                main.xRot = lerp(main.xRot, -2.45f, w);
                main.zRot = lerp(main.zRot,  0.35f * side, w);
                off.xRot  = lerp(off.xRot,  -2.05f, w);
                off.zRot  = lerp(off.zRot,  -0.45f * side, w);
                this.head.xRot = lerp(this.head.xRot, -0.35f, w);
                this.rightLeg.xRot = lerp(this.rightLeg.xRot,  0.55f, w);
                this.leftLeg.xRot  = lerp(this.leftLeg.xRot,  -0.35f, w);
            }
            case DIVE_HOLD -> {
                // ดิ่งกลางอากาศ: ยกสองแขนง้างดาบขึ้นเหนือหัว เตรียมทุบพื้น
                float w = easeOutCubic(clamp01(t / 0.14f));
                main.xRot = lerp(main.xRot, -2.85f, w);
                main.yRot = lerp(main.yRot, -0.20f * side, w);
                main.zRot = lerp(main.zRot, -0.22f * side, w);
                off.xRot  = lerp(off.xRot,  -2.75f, w);
                off.yRot  = lerp(off.yRot,   0.25f * side, w);
                off.zRot  = lerp(off.zRot,   0.22f * side, w);
                this.head.xRot = lerp(this.head.xRot, 0.45f, w);
                this.rightLeg.xRot = lerp(this.rightLeg.xRot, 0.45f, w);
                this.leftLeg.xRot  = lerp(this.leftLeg.xRot,  0.25f, w);
            }
            case SLAM_IMPACT -> {
                // ฟาดดาบทุบพื้น / ปักดาบ: ฟาดจากบนลงล่างสุดแรงแล้วค่อยๆ ดึงตัวกลับ
                float strike = clamp01(t / 0.22f);
                float recover = t <= 0.22f ? 1.0f : (1.0f - easeInOut((t - 0.22f) / 0.78f));
                float armAngle = lerp(-2.60f, -0.42f, easeOutCubic(strike));

                main.xRot = lerp(main.xRot, armAngle, recover);
                main.yRot = lerp(main.yRot, -0.28f * side, recover);
                main.zRot = lerp(main.zRot, -0.18f * side, recover);

                off.xRot  = lerp(off.xRot,  -0.55f, recover);
                off.zRot  = lerp(off.zRot,  -0.35f * side, recover);

                this.body.xRot = lerp(this.body.xRot, 0.32f, recover);
                this.head.xRot = lerp(this.head.xRot, 0.38f, recover);
            }
            case DASH_THRUST -> {
                // พุ่งทะลวง / Air Dash: เอนตัวไปข้างหน้า แทงดาบนำหน้า + แขนอีกข้างเหวี่ยงหลัง
                float w = punchCurve(t, 0.20f);
                main.xRot = lerp(main.xRot, -1.55f, w);
                main.yRot = lerp(main.yRot, -0.15f * side, w);
                off.xRot  = lerp(off.xRot,   1.15f, w);
                off.zRot  = lerp(off.zRot,  -0.35f * side, w);
                this.body.xRot = lerp(this.body.xRot, 0.30f, w);
                this.rightLeg.xRot = lerp(this.rightLeg.xRot, 0.55f, w);
                this.leftLeg.xRot  = lerp(this.leftLeg.xRot,  0.25f, w);
            }
            case SUMMON_RAISE -> {
                // ชูดาบ / ตวัดแขนอัญเชิญ (เรียกเขี้ยว / ฝนอุกกาบาต / พายุ / อัลติ / แปลงร่าง)
                float w = punchCurve(t, 0.28f);
                float tremor = (float) Math.sin(state.ageInTicks * 1.4f) * 0.05f * w;
                main.xRot = lerp(main.xRot, -2.75f + tremor, w);
                main.zRot = lerp(main.zRot,  0.22f * side, w);
                off.xRot  = lerp(off.xRot,  -1.85f - tremor, w);
                off.zRot  = lerp(off.zRot,  -0.42f * side, w);
                this.head.xRot = lerp(this.head.xRot, -0.25f, w);
            }
            case CAST_THRUST -> {
                // ยิงพลัง / ตวัดคลื่นไปข้างหน้า
                float w = punchCurve(t, 0.24f);
                main.xRot = lerp(main.xRot, -1.48f, w);
                main.yRot = lerp(main.yRot,  0.35f * side, w);
                off.xRot  = lerp(off.xRot,   0.50f, w);
                off.zRot  = lerp(off.zRot,  -0.25f * side, w);
            }
            case TELEPORT_SNAP -> {
                // วาร์ป / สลับตำแหน่ง: ไขว้แขนหน้าอกแล้วดีดออกสั้นๆ
                float w = punchCurve(t, 0.35f);
                main.xRot = lerp(main.xRot, -1.15f, w);
                main.yRot = lerp(main.yRot, -0.65f * side, w);
                off.xRot  = lerp(off.xRot,  -1.15f, w);
                off.yRot  = lerp(off.yRot,   0.65f * side, w);
            }
            default -> {}
        }
    }

    private static float clamp01(float v) {
        return Math.max(0.0f, Math.min(1.0f, v));
    }

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }

    private static float easeOutCubic(float t) {
        float inv = 1.0f - t;
        return 1.0f - inv * inv * inv;
    }

    private static float easeInOut(float t) {
        return t * t * (3.0f - 2.0f * t);
    }

    private static float punchCurve(float t, float peakAt) {
        if (t < peakAt) {
            return easeOutCubic(t / peakAt);
        }
        return 1.0f - easeInOut((t - peakAt) / (1.0f - peakAt));
    }

    private static boolean isCastingElementalSword(AvatarRenderState state) {
        if (!state.isUsingItem) return false;
        HumanoidArm usingArm = (state.useItemHand == InteractionHand.MAIN_HAND)
                ? state.mainArm
                : state.mainArm.getOpposite();
        ItemStack usingStack = state.getUseItemStackForArm(usingArm);
        if (usingStack.isEmpty()) return false;
        Item item = usingStack.getItem();
        return item instanceof SolarLampItem
                || item instanceof OceanHeartItem
                || item instanceof TerraCoreItem
                || item instanceof TheBreathItem
                || item instanceof MahabhutaItem;
    }
}