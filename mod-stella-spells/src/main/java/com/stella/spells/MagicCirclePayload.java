package com.stella.spells;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/** S2C payload instructing clients to render a 3D illuminated magic circle at a cast location. */
public record MagicCirclePayload(
	String spellId,
	double x,
	double y,
	double z,
	float radius,
	int color,
	int durationTicks,
	int anchorEntityId
) implements CustomPacketPayload {
	public static final int NO_ANCHOR = -1;
	private static final double RANGE_SQ = 32.0 * 32.0;

	public static final Type<MagicCirclePayload> TYPE = new Type<>(
		Identifier.fromNamespaceAndPath(Spellbooks.MOD_ID, "magic_circle")
	);

	public static final StreamCodec<RegistryFriendlyByteBuf, MagicCirclePayload> CODEC = StreamCodec.composite(
		ByteBufCodecs.STRING_UTF8, MagicCirclePayload::spellId,
		ByteBufCodecs.DOUBLE, MagicCirclePayload::x,
		ByteBufCodecs.DOUBLE, MagicCirclePayload::y,
		ByteBufCodecs.DOUBLE, MagicCirclePayload::z,
		ByteBufCodecs.FLOAT, MagicCirclePayload::radius,
		ByteBufCodecs.INT, MagicCirclePayload::color,
		ByteBufCodecs.INT, MagicCirclePayload::durationTicks,
		ByteBufCodecs.INT, MagicCirclePayload::anchorEntityId,
		MagicCirclePayload::new
	);

	static void register() {
		PayloadTypeRegistry.clientboundPlay().register(TYPE, CODEC);
	}

	/** Sends a magic circle render packet to all live players within 32 blocks who support the payload. */
	public static void sendToNearby(
		final ServerLevel level,
		final String spellId,
		final Vec3 center,
		final float radius,
		final int color,
		final int durationTicks,
		final int anchorEntityId
	) {
		MagicCirclePayload payload = new MagicCirclePayload(
			spellId, center.x, center.y, center.z, radius, color, durationTicks, anchorEntityId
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
	public Type<MagicCirclePayload> type() {
		return TYPE;
	}
}
