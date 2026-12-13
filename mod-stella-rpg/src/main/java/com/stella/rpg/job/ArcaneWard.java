package com.stella.rpg.job;

import com.stella.rpg.RpgSpells;
import com.stella.rpg.Stat;
import com.stella.rpg.StatBonuses;
import com.stella.rpg.StellaRpg;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;

/**
 * The Mage innate. The ward is an absorption shield of (MATK / 100) x {@link #SHIELD_SHARE} of max health. MATK is
 * the value of the Matk line on the stats screen. The ward refills {@link #REFILL_TICKS} ticks after the last hit.
 * When a hit breaks it, each hostile mob within {@link #BURST_RADIUS} blocks takes (MATK / 100) x {@link #BURST_SHARE}
 * of the max health of the mage, the same base as the shield. Small flames circle the feet while the shield holds.
 * The shield is the absorption of the player. A refill sets the absorption to the shield size and never lowers a
 * larger pool, so a ward neither stacks with the Absorption effect nor erases it.
 */
public final class ArcaneWard {
	public static final double SHIELD_SHARE = 0.10;
	public static final double BURST_SHARE = 0.05;
	public static final int REFILL_TICKS = 200;
	public static final double BURST_RADIUS = 3.0;
	public static final double MATK_PER_UNIT = 100.0;
	private static final int RING_TICKS = 4;
	private static final int HEX_VERTICES = 6;
	private static final double RING_RADIUS = 0.85;
	private static final double RING_TURN = 0.12;
	private static final int NOVA_RAYS = 12;
	private static final int PRUNE_TICKS = 200;
	private static final float EMPTY = 0.001F;
	private static final DustParticleOptions CELESTIAL_CYAN = new DustParticleOptions(0x5CE6FF, 0.85F);
	private static final DustParticleOptions MIDNIGHT_INDIGO = new DustParticleOptions(0x1B1D3A, 0.9F);
	private static final DustParticleOptions ASTRAL_VIOLET = new DustParticleOptions(0xA864FF, 1.0F);

	private static final class State {
		int sinceHit = REFILL_TICKS;
		boolean hit;
		boolean held;
		int age;
	}

	private static final Map<UUID, State> STATES = new ConcurrentHashMap<>();

	private ArcaneWard() {
	}

	static void register() {
		ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) -> {
			if (amount > 0.0F && entity instanceof ServerPlayer player && JobInnates.has(player, Innate.ARCANE_WARD)) {
				STATES.computeIfAbsent(player.getUUID(), id -> new State()).hit = true;
			}
			return true;
		});
		ServerTickEvents.END_SERVER_TICK.register(ArcaneWard::tick);
		ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer, newPlayer, alive) -> STATES.remove(newPlayer.getUUID()));
		ServerLifecycleEvents.SERVER_STOPPING.register(server -> STATES.clear());
	}

	/** The INT MATK with the percent bonus, divided by {@value #MATK_PER_UNIT}. Flat gear MATK does not count. */
	public static double matk(final ServerPlayer player) {
		double fromInt = RpgSpells.matkFromInt(StatBonuses.effective(player, Stat.INT));
		return fromInt * (1.0 + RpgSpells.matkPercent(player)) / MATK_PER_UNIT;
	}

	/** The size of the shield in health points, scaled by completed trials, or 0 for a player without the ward. */
	public static float capacity(final ServerPlayer player) {
		if (!JobInnates.has(player, Innate.ARCANE_WARD)) {
			return 0.0F;
		}
		return (float) (SHIELD_SHARE * matk(player) * player.getMaxHealth() * JobInnates.effectivenessMultiplier(player));
	}

	private static void tick(final MinecraftServer server) {
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			if (player.isAlive() && !player.isSpectator() && JobInnates.has(player, Innate.ARCANE_WARD)) {
				tick(player, STATES.computeIfAbsent(player.getUUID(), id -> new State()));
			} else {
				State removed = STATES.remove(player.getUUID());
				if (removed != null && removed.held) {
					WardVisualPayload.sendToNearby(player.level(), player, false, false);
				}
			}
		}
		if (server.getTickCount() % PRUNE_TICKS == 0) {
			STATES.keySet().removeIf(id -> server.getPlayerList().getPlayer(id) == null);
		}
	}

	private static void tick(final ServerPlayer player, final State state) {
		if (state.hit) {
			state.sinceHit = 0;
		} else if (state.sinceHit < REFILL_TICKS) {
			state.sinceHit++;
		}
		boolean wasHeld = state.held;
		boolean broke = false;
		float absorption = player.getAbsorptionAmount();
		if (state.held && absorption <= EMPTY && state.hit) {
			burst(player);
			broke = true;
		}
		state.hit = false;
		float capacity = capacity(player);
		if (capacity > 0.0F && state.sinceHit >= REFILL_TICKS && absorption + EMPTY < capacity) {
			player.setAbsorptionAmount(capacity);
			absorption = player.getAbsorptionAmount();
			renderHexWard(player.level(), player.position(), state.age * RING_TURN);
			WardVisualPayload.sendToNearby(player.level(), player, true, false);
			StellaRpg.LOGGER.info("[BEHAVIOR] mod={} event=arcane_ward_refill owner={} shield={}", StellaRpg.MOD_ID, player.getUUID(), absorption);
		}
		state.held = absorption > EMPTY;
		if (state.held && state.age % RING_TICKS == 0) {
			renderHexWard(player.level(), player.position(), state.age * RING_TURN);
			WardVisualPayload.sendToNearby(player.level(), player, true, false);
		} else if (wasHeld && !state.held && !broke) {
			WardVisualPayload.sendToNearby(player.level(), player, false, false);
		}
		state.age++;
	}

	private static void burst(final ServerPlayer player) {
		ServerLevel level = player.level();
		double matk = matk(player);
		if (matk <= 0.0) {
			WardVisualPayload.sendToNearby(level, player, false, true);
			return;
		}
		double damage = matk * BURST_SHARE * player.getMaxHealth();
		int hurt = 0;
		for (LivingEntity target : InnateTargets.around(player, BURST_RADIUS)) {
			if (InnateTargets.hostile(target) && InnateTargets.hurtBy(player, target, damage)) {
				hurt++;
			}
		}
		renderShatterNova(level, player);
		WardVisualPayload.sendToNearby(level, player, false, true);
		level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.GLASS_BREAK, SoundSource.PLAYERS, 0.8F, 1.4F);
		StellaRpg.LOGGER.info("[BEHAVIOR] mod={} event=arcane_ward_break owner={} matk={} hurt={}", StellaRpg.MOD_ID, player.getUUID(), matk, hurt);
	}

	private static void renderHexWard(final ServerLevel level, final net.minecraft.world.phys.Vec3 feet, final double phase) {
		JobInnates.ring(level, ParticleTypes.END_ROD, feet, RING_RADIUS, HEX_VERTICES, phase);
		JobInnates.ring(level, CELESTIAL_CYAN, feet, RING_RADIUS, HEX_VERTICES, phase + Math.PI / HEX_VERTICES);
		JobInnates.ring(level, MIDNIGHT_INDIGO, feet, RING_RADIUS * 0.92, HEX_VERTICES, phase + Math.PI / (HEX_VERTICES * 2.0));
	}

	private static void renderShatterNova(final ServerLevel level, final ServerPlayer player) {
		double cx = player.getX();
		double cy = player.getY(0.5);
		double cz = player.getZ();
		for (int ray = 0; ray < NOVA_RAYS; ray++) {
			double angle = ray * 2.0 * Math.PI / NOVA_RAYS;
			double dx = Math.cos(angle);
			double dz = Math.sin(angle);
			level.sendParticles(ParticleTypes.END_ROD, cx + dx * 0.4, cy, cz + dz * 0.4, 0, dx * 0.35, 0.08, dz * 0.35, 1.0);
			level.sendParticles(ray % 2 == 0 ? CELESTIAL_CYAN : ASTRAL_VIOLET, cx + dx * 0.7, cy, cz + dz * 0.7, 2, 0.15, 0.2, 0.15, 0.04);
		}
	}
}
