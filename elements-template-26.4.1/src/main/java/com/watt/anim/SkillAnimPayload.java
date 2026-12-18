package com.watt.anim;

import com.watt.Elements;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

public record SkillAnimPayload(int entityId, int animOrdinal, int durationTicks) implements CustomPacketPayload {
    public static final Type<SkillAnimPayload> TYPE =
            new Type<>(Elements.id("skill_anim"));

    public static final StreamCodec<RegistryFriendlyByteBuf, SkillAnimPayload> CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.VAR_INT, SkillAnimPayload::entityId,
                    ByteBufCodecs.VAR_INT, SkillAnimPayload::animOrdinal,
                    ByteBufCodecs.VAR_INT, SkillAnimPayload::durationTicks,
                    SkillAnimPayload::new
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}