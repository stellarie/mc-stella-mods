package com.stella.rpg.job;

import com.stella.rpg.StellaRpg;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;

/** Syncs Arcane Ward active and shatter visual state to nearby clients. */
public record WardVisualPayload(int entityId, boolean active, boolean shatter) implements CustomPacketPayload {
	public static final CustomPacketPayload.Type<WardVisualPayload> TYPE =
		new CustomPacketPayload.Type<>(StellaRpg.id("ward_visual"));
	public static final StreamCodec<RegistryFriendlyByteBuf, WardVisualPayload> CODEC = StreamCodec.composite(
		ByteBufCodecs.VAR_INT, WardVisualPayload::entityId,
		ByteBufCodecs.BOOL, WardVisualPayload::active,
		ByteBufCodecs.BOOL, WardVisualPayload::shatter,
		WardVisualPayload::new
	);
	private static final double VIEW_RADIUS = 32.0;

	@Override
	public Type<WardVisualPayload> type() {
		return TYPE;
	}

	public static void sendToNearby(
		final ServerLevel level,
		final LivingEntity entity,
		final boolean active,
		final boolean shatter
	) {
		WardVisualPayload payload = new WardVisualPayload(entity.getId(), active, shatter);
		double maxDistSq = VIEW_RADIUS * VIEW_RADIUS;
		for (ServerPlayer viewer : level.players()) {
			if (viewer.distanceToSqr(entity) <= maxDistSq && ServerPlayNetworking.canSend(viewer, TYPE)) {
				ServerPlayNetworking.send(viewer, payload);
			}
		}
	}
}
