package com.watt.client.mixin;

import com.watt.transform.ElementalForm;
import com.watt.transform.ElementalFormManager;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.core.ClientAsset;
import net.minecraft.world.entity.player.PlayerModelType;
import net.minecraft.world.entity.player.PlayerSkin;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(AbstractClientPlayer.class)
public abstract class PlayerSkinMixin {

    @Inject(method = "getSkin", at = @At("RETURN"), cancellable = true)
    private void elements$overrideElementalSkin(CallbackInfoReturnable<PlayerSkin> cir) {
        AbstractClientPlayer player = (AbstractClientPlayer) (Object) this;
        ElementalForm form = ElementalFormManager.getForm(player);

        if (form != ElementalForm.NONE && form.getSkinTexture() != null) {
            PlayerSkin original = cir.getReturnValue();
            PlayerModelType model = form.isSlimArms() ? PlayerModelType.SLIM : PlayerModelType.WIDE;

            cir.setReturnValue(new PlayerSkin(
                    new ClientAsset.ResourceTexture(form.getSkinTexture()),
                    original.cape(),
                    original.elytra(),
                    model,
                    original.secure()
            ));
        }
    }
}