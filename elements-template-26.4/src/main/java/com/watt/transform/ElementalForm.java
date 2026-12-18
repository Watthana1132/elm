package com.watt.transform;

import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.Identifier;

public enum ElementalForm {
    NONE(null, false, null),
    FIRE("entity/skins/phra_akkani", false, ParticleTypes.FLAME),
    WATER("entity/skins/phra_mae_khongkha", true, ParticleTypes.SPLASH),
    EARTH("entity/skins/phra_mae_thorani", true, ParticleTypes.HAPPY_VILLAGER),
    WIND("entity/skins/phra_phai", false, ParticleTypes.CLOUD),
    MAHABHUTA("entity/skins/mahabhuta", false, ParticleTypes.END_ROD);

    private final Identifier skinTexture;
    private final boolean slimArms;
    private final ParticleOptions auraParticle;

    ElementalForm(String texturePath, boolean slimArms, ParticleOptions auraParticle) {
        this.skinTexture = texturePath != null ? Identifier.fromNamespaceAndPath("elements", texturePath) : null;
        this.slimArms = slimArms;
        this.auraParticle = auraParticle;
    }

    public Identifier getSkinTexture() {
        return skinTexture;
    }

    public boolean isSlimArms() {
        return slimArms;
    }

    public ParticleOptions getAuraParticle() {
        return auraParticle;
    }
}