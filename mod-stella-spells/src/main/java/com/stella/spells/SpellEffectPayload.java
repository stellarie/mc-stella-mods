package com.stella.spells;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/** S2C payload instructing clients to render a transient 3D spell VFX (beam, chain, flare, pillar, shockwave, soul orb, or crescent). */
public record SpellEffectPayload(
	byte kind,
	String spellId,
	double startX,
	double startY,
	double startZ,
	double endX,
	double endY,
	double endZ,
	float radius,
	int color,
	int durationTicks,
	int seed
) implements CustomPacketPayload {
	public static final byte KIND_BEAM = 0;
	public static final byte KIND_CHAIN = 1;
	public static final byte KIND_FLARE = 2;
	public static final byte KIND_PILLAR = 3;
	public static final byte KIND_SHOCKWAVE = 4;
	public static final byte KIND_SOUL_ORB = 5;
	public static final byte KIND_CRESCENT = 6;
	public static final byte KIND_SILENT_DOME = 7;
	public static final byte KIND_NEGATIVE_FIELD = 8;
	public static final byte KIND_SHIELD_PLATES = 9;
	public static final byte KIND_VORTEX_RIBBONS = 10;
	public static final byte KIND_RAIN_STREAKS = 11;
	public static final byte KIND_HALO_RINGS = 12;

	private static final double RANGE_SQ = 32.0 * 32.0;

	public static final Type<SpellEffectPayload> TYPE = new Type<>(
		Identifier.fromNamespaceAndPath(Spellbooks.MOD_ID, "spell_vfx")
	);

	public static final StreamCodec<RegistryFriendlyByteBuf, SpellEffectPayload> CODEC = StreamCodec.of(
		SpellEffectPayload::write,
		SpellEffectPayload::read
	);

	private static void write(final RegistryFriendlyByteBuf buf, final SpellEffectPayload payload) {
		buf.writeByte(payload.kind);
		buf.writeUtf(payload.spellId);
		buf.writeDouble(payload.startX);
		buf.writeDouble(payload.startY);
		buf.writeDouble(payload.startZ);
		buf.writeDouble(payload.endX);
		buf.writeDouble(payload.endY);
		buf.writeDouble(payload.endZ);
		buf.writeFloat(payload.radius);
		buf.writeInt(payload.color);
		buf.writeInt(payload.durationTicks);
		buf.writeInt(payload.seed);
	}

	private static SpellEffectPayload read(final RegistryFriendlyByteBuf buf) {
		byte kind = buf.readByte();
		String spellId = buf.readUtf();
		double startX = buf.readDouble();
		double startY = buf.readDouble();
		double startZ = buf.readDouble();
		double endX = buf.readDouble();
		double endY = buf.readDouble();
		double endZ = buf.readDouble();
		float radius = buf.readFloat();
		int color = buf.readInt();
		int durationTicks = buf.readInt();
		int seed = buf.readInt();
		return new SpellEffectPayload(
			kind, spellId, startX, startY, startZ, endX, endY, endZ, radius, color, durationTicks, seed
		);
	}

	static void register() {
		PayloadTypeRegistry.clientboundPlay().register(TYPE, CODEC);
	}

	/** Sends a spell VFX packet to all live players within 32 blocks of either endpoint who support the payload. */
	public static void sendToNearby(
		final ServerLevel level,
		final byte kind,
		final String spellId,
		final Vec3 start,
		final Vec3 end,
		final float radius,
		final int color,
		final int durationTicks,
		final int seed
	) {
		SpellEffectPayload payload = new SpellEffectPayload(
			kind, spellId, start.x, start.y, start.z, end.x, end.y, end.z, radius, color, durationTicks, seed
		);
		for (ServerPlayer player : level.players()) {
			if (player.isRemoved() || !player.isAlive()) {
				continue;
			}
			Vec3 pos = player.position();
			if (pos.distanceToSqr(start) > RANGE_SQ && pos.distanceToSqr(end) > RANGE_SQ) {
				continue;
			}
			if (ServerPlayNetworking.canSend(player, TYPE)) {
				ServerPlayNetworking.send(player, payload);
			}
		}
	}

	@Override
	public Type<SpellEffectPayload> type() {
		return TYPE;
	}
}
