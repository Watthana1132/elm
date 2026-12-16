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

    // 1. ควบคุมท่าทางตัวละครทั้งหมด (สกิลแอคทีฟ 12 ท่าแบบละเอียด + ท่าพนมมือตอนกดค้าง)
    @Inject(method = "setupAnim(Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;)V", at = @At("TAIL"))
    private void elements$applySkillAnimations(AvatarRenderState state, CallbackInfo ci) {
        SkillAnimManager.ActiveAnim active = SkillAnimManager.getClientAnim(state.id);
        if (active != null) {
            float t = clamp01(active.progress(System.currentTimeMillis()));
            applyActiveSkillPose(state, active.anim(), t);
            return;
        }

        // ท่าพนมมือบริกรรมคาถาตอนกดคลิกขวาค้าง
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

    // 2A. ย้ายดาบให้ลอยแนวนอนกลางอกเฉพาะตอนพนมมือบริกรรมคาถา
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

    // 2B. ปรับมุม/การควงของตัวดาบในมือตามแต่ละสกิล (ทำงานหลังจัดตำแหน่งแขนเสร็จ)
    @Inject(
            method = "translateToHand(Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;Lnet/minecraft/world/entity/HumanoidArm;Lcom/mojang/blaze3d/vertex/PoseStack;)V",
            at = @At("TAIL")
    )
    private void elements$applySwordFlourish(AvatarRenderState state, HumanoidArm arm, PoseStack poseStack, CallbackInfo ci) {
        if (arm != state.mainArm) return;
        SkillAnimManager.ActiveAnim active = SkillAnimManager.getClientAnim(state.id);
        if (active == null) return;

        float t = clamp01(active.progress(System.currentTimeMillis()));
        switch (active.anim()) {
            case DASH_THRUST -> {
                // ชี้ปลายดาบพุ่งตรงไปข้างหน้าเหมือนหอกตอนพุ่งทะลวง
                float w = punchCurve(t, 0.20f);
                poseStack.mulPose(new Matrix4f().rotate(Axis.XP.rotationDegrees(-42.0f * w)));
            }
            case SLAM_IMPACT, EARTH_STOMP_SUMMON -> {
                // กดปลายดาบปักลงพื้นตอนจังหวะกระแทก
                float w = punchCurve(t, 0.24f);
                poseStack.mulPose(new Matrix4f().rotate(Axis.XP.rotationDegrees(-35.0f * w)));
            }
            case TRANSFORM_ASCEND -> {
                // ควงดาบ 360 องศาจังหวะชูขึ้นฟ้าตอนแปลงร่าง/อัลติ
                if (t >= 0.20f && t <= 0.65f) {
                    float spin = easeOutCubic((t - 0.20f) / 0.45f) * 360.0f;
                    poseStack.mulPose(new Matrix4f().rotate(Axis.XP.rotationDegrees(spin)));
                }
            }
            case WIND_WHIRL_SPIN -> {
                // ควงดาบหมุน 360 องศาตามแรงพายุลม
                float spin = easeInOut(t) * 360.0f;
                poseStack.mulPose(new Matrix4f().rotate(Axis.XP.rotationDegrees(spin)));
            }
            default -> {}
        }
    }

    // =========================================================================
    // ท่าแอนิเมชัน 12 แบบความละเอียดสูง (ง้าง -> ออกแรง -> กระแทก/สั่น -> คืนท่า)
    // =========================================================================
    private void applyActiveSkillPose(AvatarRenderState state, SkillAnim anim, float t) {
        boolean rightMain = (state.mainArm == HumanoidArm.RIGHT);
        ModelPart main = rightMain ? this.rightArm : this.leftArm;
        ModelPart off  = rightMain ? this.leftArm  : this.rightArm;
        float side = rightMain ? 1.0f : -1.0f; // +1 = มือขวา, -1 = มือซ้าย

        switch (anim) {
            case LEAP_LAUNCH -> {
                // เฟส 1 (0..0.18): ย่อตัวเก็บแรง | เฟส 2 (0.18..0.55): ดีดตัวทะยานชูแขน | เฟส 3: คืนท่ากลางอากาศ
                if (t < 0.18f) {
                    float w = easeOutCubic(t / 0.18f);
                    applyBodyDrop(1.5f * w);
                    this.body.xRot = lerp(this.body.xRot, 0.28f, w);
                    main.xRot = lerp(main.xRot,  0.45f, w);
                    off.xRot  = lerp(off.xRot,   0.45f, w);
                    this.head.xRot = lerp(this.head.xRot, 0.20f, w);
                } else {
                    float p = (t - 0.18f) / 0.82f;
                    float w = punchCurve(p, 0.22f);
                    applyBodyDrop(-0.9f * w);
                    this.body.xRot = lerp(this.body.xRot, -0.18f, w);
                    main.xRot = lerp(main.xRot, -2.55f, w);
                    main.zRot = lerp(main.zRot,  0.38f * side, w);
                    off.xRot  = lerp(off.xRot,  -2.15f, w);
                    off.zRot  = lerp(off.zRot,  -0.48f * side, w);
                    this.head.xRot = lerp(this.head.xRot, -0.38f, w);
                    this.rightLeg.xRot = lerp(this.rightLeg.xRot,  0.65f, w);
                    this.leftLeg.xRot  = lerp(this.leftLeg.xRot,  -0.42f, w);
                }
            }

            case DIVE_HOLD -> {
                // ดิ่งกลางอากาศ: ยกสองแขนง้างดาบสูงเหนือหัว + ตัวโน้มดิ่ง + แรงลมสั่นเบาๆ
                float w = easeOutCubic(clamp01(t / 0.14f));
                float windShake = (float) Math.sin(state.ageInTicks * 1.9f) * 0.035f * w;
                this.body.xRot = lerp(this.body.xRot, 0.20f, w);
                main.xRot = lerp(main.xRot, -2.92f + windShake, w);
                main.yRot = lerp(main.yRot, -0.22f * side, w);
                main.zRot = lerp(main.zRot, -0.24f * side, w);
                off.xRot  = lerp(off.xRot,  -2.82f - windShake, w);
                off.yRot  = lerp(off.yRot,   0.26f * side, w);
                off.zRot  = lerp(off.zRot,   0.24f * side, w);
                this.head.xRot = lerp(this.head.xRot, 0.50f, w);
                this.rightLeg.xRot = lerp(this.rightLeg.xRot, 0.52f, w);
                this.leftLeg.xRot  = lerp(this.leftLeg.xRot,  0.28f, w);
            }

            case SLAM_IMPACT -> {
                // เฟส 1 (0..0.18): ฟาดจากเหนือหัวลงพื้นสุดแรง
                // เฟส 2 (0.18..0.46): ย่อตัวรับแรงกระแทก + สั่นสะเทือน
                // เฟส 3 (0.46..1.00): ค่อยๆ ดันตัวกลับขึ้นอย่างมีน้ำหนัก
                float strike = clamp01(t / 0.18f);
                float holdAndRecover = t <= 0.44f ? 1.0f : (1.0f - easeInOut((t - 0.44f) / 0.56f));
                float armAngle = lerp(-2.75f, -0.35f, easeOutCubic(strike));
                float shock = (t >= 0.16f && t <= 0.42f)
                        ? (float) Math.sin((t - 0.16f) * 65.0f) * 0.055f * (1.0f - (t - 0.16f) / 0.26f)
                        : 0.0f;

                float crouchWeight = easeOutCubic(strike) * holdAndRecover;
                applyBodyDrop(2.1f * crouchWeight);
                applyTorsoTwist(-0.30f * side * crouchWeight);

                this.body.xRot = lerp(this.body.xRot, 0.42f + shock, crouchWeight);
                this.head.xRot = lerp(this.head.xRot, 0.42f, crouchWeight);

                main.xRot = lerp(main.xRot, armAngle + shock, holdAndRecover);
                main.yRot = lerp(main.yRot, -0.25f * side, holdAndRecover);
                main.zRot = lerp(main.zRot, -0.15f * side, holdAndRecover);

                off.xRot  = lerp(off.xRot,  -0.48f - shock, holdAndRecover);
                off.zRot  = lerp(off.zRot,  -0.42f * side, holdAndRecover);

                this.rightLeg.xRot = lerp(this.rightLeg.xRot, -0.32f, crouchWeight);
                this.leftLeg.xRot  = lerp(this.leftLeg.xRot,   0.38f, crouchWeight);
            }

            case DASH_THRUST -> {
                // บิดเอวแทงดาบพุ่งนำหน้า + แขนอีกข้างเหวี่ยงหลัง + ตัวโน้มลู่ลม
                float w = punchCurve(t, 0.18f);
                applyBodyDrop(0.8f * w);
                applyTorsoTwist(-0.42f * side * w);

                this.body.xRot = lerp(this.body.xRot, 0.36f, w);
                this.head.xRot = lerp(this.head.xRot, -0.15f, w);

                main.xRot = lerp(main.xRot, -1.58f, w);
                main.yRot = lerp(main.yRot, -0.12f * side, w);
                off.xRot  = lerp(off.xRot,   1.32f, w);
                off.zRot  = lerp(off.zRot,  -0.42f * side, w);

                this.rightLeg.xRot = lerp(this.rightLeg.xRot, 0.62f, w);
                this.leftLeg.xRot  = lerp(this.leftLeg.xRot,  0.22f, w);
            }

            case CAST_THRUST -> {
                // เฟส 1 (0..0.20): บิดไหล่ง้างดาบไปด้านหลัง | เฟส 2 (0.20..0.50): ตวัดฟัน/ผลักพลังออกไปข้างหน้า | เฟส 3: คืนท่า
                if (t < 0.20f) {
                    float w = easeOutCubic(t / 0.20f);
                    applyTorsoTwist(0.32f * side * w);
                    main.xRot = lerp(main.xRot, -1.05f, w);
                    main.yRot = lerp(main.yRot, -0.55f * side, w);
                    off.xRot  = lerp(off.xRot,  -0.65f, w);
                } else {
                    float p = (t - 0.20f) / 0.80f;
                    float w = punchCurve(p, 0.25f);
                    applyTorsoTwist(-0.38f * side * w);
                    main.xRot = lerp(main.xRot, -1.52f, w);
                    main.yRot = lerp(main.yRot,  0.48f * side, w);
                    main.zRot = lerp(main.zRot,  0.22f * side, w);
                    off.xRot  = lerp(off.xRot,   0.62f, w);
                    off.zRot  = lerp(off.zRot,  -0.30f * side, w);
                }
            }

            case EARTH_STOMP_SUMMON -> {
                // ธาตุดิน: ยกดาบขึ้นระดับอกแล้วกระแทกปักลงพื้นพร้อมแรงสั่นสะเทือน (เรียกเขี้ยว/มาร์ก)
                if (t < 0.22f) {
                    float w = easeOutCubic(t / 0.22f);
                    applyBodyDrop(-0.4f * w);
                    main.xRot = lerp(main.xRot, -2.25f, w);
                    main.zRot = lerp(main.zRot,  0.15f * side, w);
                    off.xRot  = lerp(off.xRot,  -1.45f, w);
                } else {
                    float p = (t - 0.22f) / 0.78f;
                    float plant = clamp01(p / 0.22f);
                    float recover = p <= 0.48f ? 1.0f : (1.0f - easeInOut((p - 0.48f) / 0.52f));
                    float w = easeOutCubic(plant) * recover;
                    float tremor = (p <= 0.45f) ? (float) Math.sin(p * 55.0f) * 0.045f * (1.0f - p / 0.45f) : 0.0f;

                    applyBodyDrop(1.6f * w);
                    this.body.xRot = lerp(this.body.xRot, 0.26f + tremor, w);
                    this.head.xRot = lerp(this.head.xRot, 0.28f, w);
                    main.xRot = lerp(main.xRot, lerp(-2.25f, -0.52f, easeOutCubic(plant)) + tremor, recover);
                    main.yRot = lerp(main.yRot, -0.22f * side, recover);
                    off.xRot  = lerp(off.xRot,  -0.65f, w);
                    off.zRot  = lerp(off.zRot,  -0.38f * side, w);
                    this.rightLeg.xRot = lerp(this.rightLeg.xRot, -0.22f, w);
                    this.leftLeg.xRot  = lerp(this.leftLeg.xRot,   0.28f, w);
                }
            }

            case FIRE_SKY_CALL -> {
                // ธาตุไฟ: รวบดาบขวางอกแล้วตวัดชูขึ้นฟ้าอย่างอหังการ + สั่นด้วยพลังเพลิง
                if (t < 0.20f) {
                    float w = easeOutCubic(t / 0.20f);
                    applyTorsoTwist(0.28f * side * w);
                    main.xRot = lerp(main.xRot, -0.85f, w);
                    main.yRot = lerp(main.yRot, -0.45f * side, w);
                    off.xRot  = lerp(off.xRot,  -0.95f, w);
                } else {
                    float p = (t - 0.20f) / 0.80f;
                    float w = punchCurve(p, 0.30f);
                    float tremor = (float) Math.sin(state.ageInTicks * 1.6f) * 0.05f * w;
                    applyTorsoTwist(-0.22f * side * w);
                    this.body.xRot = lerp(this.body.xRot, -0.18f, w);
                    this.head.xRot = lerp(this.head.xRot, -0.36f, w);
                    main.xRot = lerp(main.xRot, -2.95f + tremor, w);
                    main.zRot = lerp(main.zRot,  0.25f * side, w);
                    off.xRot  = lerp(off.xRot,  -1.95f - tremor, w);
                    off.zRot  = lerp(off.zRot,  -0.55f * side, w);
                }
            }

            case WATER_GRACE_SURGE -> {
                // ธาตุน้ำ: ร่ายรำวาดโค้งเกลียววารีสองแขนต่อเนื่องอย่างอ่อนช้อย
                float env = punchCurve(t, 0.38f);
                float wave = (float) Math.sin(t * Math.PI * 2.0);
                float arc  = (float) Math.cos(t * Math.PI * 1.5);

                applyTorsoTwist(0.32f * wave * env);
                this.body.xRot = lerp(this.body.xRot, -0.08f * arc, env);
                this.head.xRot = lerp(this.head.xRot, -0.14f, env);

                main.xRot = lerp(main.xRot, -1.65f + 0.55f * wave, env);
                main.yRot = lerp(main.yRot,  0.35f * side * arc, env);
                main.zRot = lerp(main.zRot,  (0.65f + 0.25f * wave) * side, env);

                off.xRot  = lerp(off.xRot,  -1.65f - 0.55f * wave, env);
                off.yRot  = lerp(off.yRot,  -0.35f * side * arc, env);
                off.zRot  = lerp(off.zRot, -(0.65f - 0.25f * wave) * side, env);
            }

            case WIND_WHIRL_SPIN -> {
                // ธาตุลม: บิดลำตัวสลับซ้าย-ขวาอย่างเร็ว + กางแขนตวัดคลื่นพายุ
                float env = punchCurve(t, 0.30f);
                float whip = (float) Math.sin(t * Math.PI * 2.5);

                applyTorsoTwist(0.50f * side * whip * env);
                applyBodyDrop(-0.5f * env);
                this.body.xRot = lerp(this.body.xRot, 0.14f, env);

                main.xRot = lerp(main.xRot, -1.48f, env);
                main.yRot = lerp(main.yRot,  0.45f * side * whip, env);
                main.zRot = lerp(main.zRot,  0.95f * side, env);

                off.xRot  = lerp(off.xRot,  -1.25f, env);
                off.yRot  = lerp(off.yRot,  -0.45f * side * whip, env);
                off.zRot  = lerp(off.zRot,  -0.95f * side, env);

                this.rightLeg.xRot = lerp(this.rightLeg.xRot,  0.35f * whip, env);
                this.leftLeg.xRot  = lerp(this.leftLeg.xRot,  -0.35f * whip, env);
            }

            case TELEPORT_SNAP -> {
                // ผนึกแขนไขว้กลางอกแล้วยืดสะบัดออกตอนวาร์ป
                if (t < 0.34f) {
                    float w = easeOutCubic(t / 0.34f);
                    applyBodyDrop(0.8f * w);
                    main.xRot = lerp(main.xRot, -1.18f, w);
                    main.yRot = lerp(main.yRot, -0.68f * side, w);
                    off.xRot  = lerp(off.xRot,  -1.18f, w);
                    off.yRot  = lerp(off.yRot,   0.68f * side, w);
                    this.head.xRot = lerp(this.head.xRot, 0.22f, w);
                } else {
                    float p = (t - 0.34f) / 0.66f;
                    float w = punchCurve(p, 0.22f);
                    main.xRot = lerp(main.xRot, -0.85f, w);
                    main.zRot = lerp(main.zRot,  0.72f * side, w);
                    off.xRot  = lerp(off.xRot,  -0.85f, w);
                    off.zRot  = lerp(off.zRot,  -0.72f * side, w);
                }
            }

            case TRANSFORM_ASCEND -> {
                // แปลงร่างเทพธาตุ & อัลติมหาภูตพิโรธ:
                // เฟส 1 (0..0.24): ย่อตัวไขว้แขนรวมพลัง | เฟส 2 (0.24..0.68): ระเบิดพลังชูดาบสู่ฟ้า | เฟส 3: คืนท่างามสง่า
                if (t < 0.24f) {
                    float w = easeOutCubic(t / 0.24f);
                    applyBodyDrop(1.7f * w);
                    this.body.xRot = lerp(this.body.xRot, 0.22f, w);
                    this.head.xRot = lerp(this.head.xRot, 0.34f, w);
                    main.xRot = lerp(main.xRot, -1.15f, w);
                    main.yRot = lerp(main.yRot, -0.62f * side, w);
                    off.xRot  = lerp(off.xRot,  -1.15f, w);
                    off.yRot  = lerp(off.yRot,   0.62f * side, w);
                } else {
                    float p = (t - 0.24f) / 0.76f;
                    float w = punchCurve(p, 0.28f);
                    float tremor = (float) Math.sin(state.ageInTicks * 1.8f) * 0.055f * w;
                    applyBodyDrop(-0.7f * w);
                    this.body.xRot = lerp(this.body.xRot, -0.22f, w);
                    this.head.xRot = lerp(this.head.xRot, -0.40f, w);
                    main.xRot = lerp(main.xRot, -2.95f + tremor, w);
                    main.zRot = lerp(main.zRot,  0.26f * side, w);
                    off.xRot  = lerp(off.xRot,  -1.65f - tremor, w);
                    off.zRot  = lerp(off.zRot,  -0.78f * side, w);
                    this.rightLeg.xRot = lerp(this.rightLeg.xRot, -0.18f, w);
                    this.leftLeg.xRot  = lerp(this.leftLeg.xRot,   0.18f, w);
                }
            }

            case DETRANSFORM_RELEASE -> {
                // คืนร่าง Default: รวบแขนเข้าหากลางอก + ก้มศีรษะสั้นๆ แล้วสะบัดแขนสลายออร่าออกด้านข้าง
                if (t < 0.34f) {
                    float w = easeOutCubic(t / 0.34f);
                    applyBodyDrop(0.6f * w);
                    main.xRot = lerp(main.xRot, -1.12f, w);
                    main.yRot = lerp(main.yRot, -0.58f * side, w);
                    main.zRot = lerp(main.zRot,  0.15f * side, w);
                    off.xRot  = lerp(off.xRot,  -1.12f, w);
                    off.yRot  = lerp(off.yRot,   0.58f * side, w);
                    off.zRot  = lerp(off.zRot,  -0.15f * side, w);
                    this.head.xRot = lerp(this.head.xRot, 0.30f, w);
                } else {
                    float p = (t - 0.34f) / 0.66f;
                    float spread = punchCurve(p, 0.26f);
                    float drop = 1.0f - easeInOut(p);
                    main.xRot = lerp(main.xRot, lerp(-1.12f,  0.25f, easeOutCubic(clamp01(p / 0.45f))), drop);
                    main.yRot = lerp(main.yRot,  0.18f * side, spread);
                    main.zRot = lerp(main.zRot,  0.88f * side, spread);
                    off.xRot  = lerp(off.xRot,  lerp(-1.12f,  0.25f, easeOutCubic(clamp01(p / 0.45f))), drop);
                    off.yRot  = lerp(off.yRot,  -0.18f * side, spread);
                    off.zRot  = lerp(off.zRot,  -0.88f * side, spread);
                    this.body.xRot = lerp(this.body.xRot, -0.10f, spread);
                    this.head.xRot = lerp(this.head.xRot, -0.12f, spread);
                }
            }

            default -> {}
        }
    }

    // ย่อ/ยืดลำตัวช่วงบนทั้งหมดพร้อมกัน (ค่าบวก = ย่อลง, ค่าลบ = ยืดขึ้น)
    private void applyBodyDrop(float dy) {
        this.head.y += dy;
        this.body.y += dy;
        this.rightArm.y += dy;
        this.leftArm.y += dy;
    }

    // บิดลำตัวพร้อมเลื่อนจุดหมุนหัวไหล่ให้ติดกับลำตัวเป๊ะ (แขนไม่หลุดจากตัว)
    private void applyTorsoTwist(float yRot) {
        this.body.yRot = yRot;
        float armOffset = Math.max(4.0f, Math.abs(this.rightArm.x));
        float cos = (float) Math.cos(yRot);
        float sin = (float) Math.sin(yRot);
        this.rightArm.x = -cos * armOffset;
        this.rightArm.z =  sin * armOffset;
        this.leftArm.x  =  cos * armOffset;
        this.leftArm.z  = -sin * armOffset;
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
