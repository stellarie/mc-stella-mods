package com.stella.villages.network;

import com.stella.villages.McStellaVillages;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/** S2C payload instructing clients to render a 3D diegetic ground AoE telegraph for boss attacks. */
public record BossTelegraphPayload(
	byte shape,
	double x,
	double y,
	double z,
	float radius,
	int color,
	int durationTicks,
	int anchorEntityId
) implements CustomPacketPayload {
	public static final byte SHAPE_CIRCLE = 0;
	public static final byte SHAPE_SHOCKWAVE = 1;
	public static final byte SHAPE_PILLAR = 2;
	public static final int NO_ANCHOR = -1;
	private static final double RANGE_SQ = 48.0 * 48.0;

	public static final Type<BossTelegraphPayload> TYPE = new Type<>(
		Identifier.fromNamespaceAndPath(McStellaVillages.MOD_ID, "boss_telegraph")
	);

	public static final StreamCodec<RegistryFriendlyByteBuf, BossTelegraphPayload> CODEC = StreamCodec.of(
		(buf, payload) -> {
			buf.writeByte(payload.shape);
			buf.writeDouble(payload.x);
			buf.writeDouble(payload.y);
			buf.writeDouble(payload.z);
			buf.writeFloat(payload.radius);
			buf.writeInt(payload.color);
			buf.writeVarInt(payload.durationTicks);
			buf.writeVarInt(payload.anchorEntityId);
		},
		buf -> new BossTelegraphPayload(
			buf.readByte(),
			buf.readDouble(),
			buf.readDouble(),
			buf.readDouble(),
			buf.readFloat(),
			buf.readInt(),
			buf.readVarInt(),
			buf.readVarInt()
		)
	);

	public static void register() {
		PayloadTypeRegistry.clientboundPlay().register(TYPE, CODEC);
	}

	/** Sends a stationary boss telegraph packet to all live players within 48 blocks who support the payload. */
	public static void sendToNearby(
		final ServerLevel level,
		final Vec3 center,
		final float radius,
		final int color,
		final int durationTicks
	) {
		sendToNearby(level, SHAPE_CIRCLE, center, radius, color, durationTicks, NO_ANCHOR);
	}

	/** Sends a boss telegraph packet (optionally entity-anchored) to all live players within 48 blocks. */
	public static void sendToNearby(
		final ServerLevel level,
		final Vec3 center,
		final float radius,
		final int color,
		final int durationTicks,
		final int anchorEntityId
	) {
		sendToNearby(level, SHAPE_CIRCLE, center, radius, color, durationTicks, anchorEntityId);
	}

	/** Sends a shaped boss telegraph or 3D VFX packet to all live players within 48 blocks. */
	public static void sendToNearby(
		final ServerLevel level,
		final byte shape,
		final Vec3 center,
		final float radius,
		final int color,
		final int durationTicks,
		final int anchorEntityId
	) {
		BossTelegraphPayload payload = new BossTelegraphPayload(
			shape, center.x, center.y, center.z, radius, color, durationTicks, anchorEntityId
		);
		for (ServerPlayer player : level.players()) {
			if (player.isRemoved() || !player.isAlive() || player.position().distanceToSqr(center) > RANGE_SQ) {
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
