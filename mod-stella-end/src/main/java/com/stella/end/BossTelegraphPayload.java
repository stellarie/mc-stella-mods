package com.stella.end;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/**
 * S2C payload instructing nearby clients to render a 3D diegetic void ground telegraph
 * (circular impact seal or directional slash/swoop corridor) for a boss attack windup.
 */
public record BossTelegraphPayload(
	int shape,
	double x,
	double y,
	double z,
	float radiusOrHalfWidth,
	float length,
	float yawDeg,
	int durationTicks,
	int color
) implements CustomPacketPayload {
	public static final int SHAPE_CIRCLE = 0;
	public static final int SHAPE_CORRIDOR = 1;
	public static final int SHAPE_PILLAR = 2;
	public static final int SHAPE_SHOCKWAVE = 3;
	public static final int SHAPE_SLASH = 4;
	private static final double BROADCAST_RANGE_SQR = 96.0 * 96.0;

	public static final Type<BossTelegraphPayload> TYPE = new Type<>(StellaEnd.id("boss_telegraph"));

	public static final StreamCodec<RegistryFriendlyByteBuf, BossTelegraphPayload> CODEC = StreamCodec.of(
		(buf, payload) -> {
			buf.writeVarInt(payload.shape);
			buf.writeDouble(payload.x);
			buf.writeDouble(payload.y);
			buf.writeDouble(payload.z);
			buf.writeFloat(payload.radiusOrHalfWidth);
			buf.writeFloat(payload.length);
			buf.writeFloat(payload.yawDeg);
			buf.writeVarInt(payload.durationTicks);
			buf.writeInt(payload.color);
		},
		buf -> new BossTelegraphPayload(
			buf.readVarInt(),
			buf.readDouble(),
			buf.readDouble(),
			buf.readDouble(),
			buf.readFloat(),
			buf.readFloat(),
			buf.readFloat(),
			buf.readVarInt(),
			buf.readInt()
		)
	);

	@Override
	public Type<BossTelegraphPayload> type() {
		return TYPE;
	}

	public static void register() {
		PayloadTypeRegistry.clientboundPlay().register(TYPE, CODEC);
	}

	public static void sendCircleToNearby(
		final ServerLevel level,
		final double x, final double y, final double z,
		final float radius,
		final int durationTicks,
		final int color
	) {
		sendToNearby(level, SHAPE_CIRCLE, x, y, z, radius, 0.0F, 0.0F, durationTicks, color);
	}

	public static void sendCorridorToNearby(
		final ServerLevel level,
		final double x, final double y, final double z,
		final float halfWidth,
		final float length,
		final float yawDeg,
		final int durationTicks,
		final int color
	) {
		sendToNearby(level, SHAPE_CORRIDOR, x, y, z, halfWidth, length, yawDeg, durationTicks, color);
	}

	public static void sendPillarToNearby(
		final ServerLevel level,
		final double x, final double y, final double z,
		final float radius,
		final float height,
		final int durationTicks,
		final int color
	) {
		sendToNearby(level, SHAPE_PILLAR, x, y, z, radius, height, 0.0F, durationTicks, color);
	}

	public static void sendShockwaveToNearby(
		final ServerLevel level,
		final double x, final double y, final double z,
		final float maxRadius,
		final int durationTicks,
		final int color
	) {
		sendToNearby(level, SHAPE_SHOCKWAVE, x, y, z, maxRadius, 0.0F, 0.0F, durationTicks, color);
	}

	public static void sendSlashToNearby(
		final ServerLevel level,
		final double x, final double y, final double z,
		final float radius,
		final float tiltDeg,
		final float yawDeg,
		final int durationTicks,
		final int color
	) {
		sendToNearby(level, SHAPE_SLASH, x, y, z, radius, tiltDeg, yawDeg, durationTicks, color);
	}

	public static void sendToNearby(
		final ServerLevel level,
		final int shape,
		final double x, final double y, final double z,
		final float radiusOrHalfWidth,
		final float length,
		final float yawDeg,
		final int durationTicks,
		final int color
	) {
		if (durationTicks <= 0 || radiusOrHalfWidth <= 0.0F) {
			return;
		}
		BossTelegraphPayload payload = new BossTelegraphPayload(
			shape, x, y, z, radiusOrHalfWidth, length, yawDeg, durationTicks, color
		);
		for (ServerPlayer player : level.players()) {
			if (player.distanceToSqr(x, y, z) <= BROADCAST_RANGE_SQR && ServerPlayNetworking.canSend(player, TYPE)) {
				ServerPlayNetworking.send(player, payload);
			}
		}
	}
}
