package com.stella.ruins;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/** S2C payload instructing clients to render a 3D diegetic boss AoE telegraph on the ground. */
public record BossTelegraphPayload(
	byte shape,
	double x,
	double y,
	double z,
	float yawDeg,
	float radiusOrLength,
	float width,
	int color,
	int windupTicks,
	int sourceEntityId
) implements CustomPacketPayload {
	public static final byte SHAPE_ASTROLABE = 0;
	public static final byte SHAPE_CIRCLE = 1;
	public static final byte SHAPE_CORRIDOR = 2;
	public static final byte SHAPE_COMET = 3;
	public static final byte SHAPE_PILLAR = 4;
	public static final byte SHAPE_SHOCKWAVE = 5;
	public static final int NO_SOURCE = -1;

	private static final double RANGE_SQ = 48.0 * 48.0;

	public static final Type<BossTelegraphPayload> TYPE = new Type<>(StellaRuins.id("boss_telegraph"));

	public static final StreamCodec<RegistryFriendlyByteBuf, BossTelegraphPayload> CODEC = StreamCodec.of(
		(buf, payload) -> {
			buf.writeByte(payload.shape);
			buf.writeDouble(payload.x);
			buf.writeDouble(payload.y);
			buf.writeDouble(payload.z);
			buf.writeFloat(payload.yawDeg);
			buf.writeFloat(payload.radiusOrLength);
			buf.writeFloat(payload.width);
			buf.writeInt(payload.color);
			buf.writeVarInt(payload.windupTicks);
			buf.writeVarInt(payload.sourceEntityId);
		},
		buf -> new BossTelegraphPayload(
			buf.readByte(),
			buf.readDouble(),
			buf.readDouble(),
			buf.readDouble(),
			buf.readFloat(),
			buf.readFloat(),
			buf.readFloat(),
			buf.readInt(),
			buf.readVarInt(),
			buf.readVarInt()
		)
	);

	static void register() {
		PayloadTypeRegistry.clientboundPlay().register(TYPE, CODEC);
	}

	/** Sends a boss telegraph render packet to all live players within 48 blocks who support the payload. */
	public static void sendToNearby(
		final ServerLevel level,
		final byte shape,
		final Vec3 origin,
		final float yawDeg,
		final float radiusOrLength,
		final float width,
		final int color,
		final int windupTicks,
		final int sourceEntityId
	) {
		BossTelegraphPayload payload = new BossTelegraphPayload(
			shape,
			origin.x,
			origin.y,
			origin.z,
			yawDeg,
			radiusOrLength,
			width,
			color,
			windupTicks,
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
