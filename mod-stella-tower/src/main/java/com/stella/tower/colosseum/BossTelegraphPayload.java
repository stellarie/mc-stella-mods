package com.stella.tower.colosseum;

import com.stella.tower.StellaTower;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/** S2C payload instructing clients to render a 3D diegetic ground telegraph for a boss AoE windup. */
public record BossTelegraphPayload(
	byte shape,
	double x,
	double y,
	double z,
	float yawDeg,
	float radiusOrLength,
	float widthOrHalfAngle,
	int color,
	int windupTicks,
	int activeTicks,
	int sourceEntityId
) implements CustomPacketPayload {
	public static final byte SHAPE_CIRCLE = 0;
	public static final byte SHAPE_CORRIDOR = 1;
	public static final byte SHAPE_SECTOR = 2;
	public static final byte SHAPE_DESTINATION = 3;
	public static final byte SHAPE_PILLAR = 4;
	public static final byte SHAPE_SHOCKWAVE = 5;
	public static final byte SHAPE_SLASH = 6;
	public static final byte SHAPE_BURST = 7;
	public static final int NO_SOURCE = -1;

	private static final double RANGE_SQ = 64.0 * 64.0;

	public static final Type<BossTelegraphPayload> TYPE = new Type<>(StellaTower.id("boss_telegraph"));

	public static final StreamCodec<RegistryFriendlyByteBuf, BossTelegraphPayload> CODEC = StreamCodec.of(
		BossTelegraphPayload::encode,
		BossTelegraphPayload::decode
	);

	private static void encode(final RegistryFriendlyByteBuf buf, final BossTelegraphPayload payload) {
		buf.writeByte(payload.shape);
		buf.writeDouble(payload.x);
		buf.writeDouble(payload.y);
		buf.writeDouble(payload.z);
		buf.writeFloat(payload.yawDeg);
		buf.writeFloat(payload.radiusOrLength);
		buf.writeFloat(payload.widthOrHalfAngle);
		buf.writeInt(payload.color);
		buf.writeInt(payload.windupTicks);
		buf.writeInt(payload.activeTicks);
		buf.writeInt(payload.sourceEntityId);
	}

	private static BossTelegraphPayload decode(final RegistryFriendlyByteBuf buf) {
		return new BossTelegraphPayload(
			buf.readByte(),
			buf.readDouble(),
			buf.readDouble(),
			buf.readDouble(),
			buf.readFloat(),
			buf.readFloat(),
			buf.readFloat(),
			buf.readInt(),
			buf.readInt(),
			buf.readInt(),
			buf.readInt()
		);
	}

	public static void register() {
		PayloadTypeRegistry.clientboundPlay().register(TYPE, CODEC);
	}

	/** Converts a horizontal direction vector into the renderer's Y-rotation angle in degrees. */
	public static float yawFromDirection(final Vec3 direction) {
		return (float) Math.toDegrees(Math.atan2(direction.x, direction.z));
	}

	/** Sends a boss telegraph packet to all live players within 64 blocks who support the payload. */
	public static void sendToNearby(
		final ServerLevel level,
		final byte shape,
		final Vec3 origin,
		final float yawDeg,
		final float radiusOrLength,
		final float widthOrHalfAngle,
		final int color,
		final int windupTicks,
		final int activeTicks,
		final int sourceEntityId
	) {
		BossTelegraphPayload payload = new BossTelegraphPayload(
			shape,
			origin.x,
			origin.y,
			origin.z,
			yawDeg,
			radiusOrLength,
			widthOrHalfAngle,
			color,
			Math.max(1, windupTicks),
			Math.max(0, activeTicks),
			sourceEntityId
		);
		for (ServerPlayer player : level.players()) {
			if (player.isRemoved() || !player.isAlive() || player.position().distanceToSqr(origin) > RANGE_SQ) {
				continue;
			}
			if (ServerPlayNetworking.canSend(player, TYPE)) {
				ServerPlayNetworking.send(player, payload);
			}
		}
	}

	@Override
	public Type<BossTelegraphPayload> type() {
		return TYPE;
	}
}
