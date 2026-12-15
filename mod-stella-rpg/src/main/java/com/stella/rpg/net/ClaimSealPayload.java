package com.stella.rpg.net;

import com.stella.rpg.StellaRpg;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Client-to-server request to claim a Seal of Ascension at Lv. 45+ from the Stats screen. */
public record ClaimSealPayload() implements CustomPacketPayload {
	public static final Type<ClaimSealPayload> TYPE = new Type<>(StellaRpg.id("claim_seal"));
	public static final StreamCodec<RegistryFriendlyByteBuf, ClaimSealPayload> CODEC = StreamCodec.unit(new ClaimSealPayload());

	@Override
	public Type<ClaimSealPayload> type() {
		return TYPE;
	}
}
