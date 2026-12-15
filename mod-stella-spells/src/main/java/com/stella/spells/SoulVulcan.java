package com.stella.spells;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Soul Vulcan: immediate celestial barrage launching 3 waves (6 when awakened) of 5 curving souls,
 * spaced 5 ticks apart. Each wave reacquires visible hostiles in a 120-degree forward cone out to 24 blocks.
 */
final class SoulVulcan {
	static final int BASE_WAVES = 3;
	static final int AWAKENED_WAVES = 6;
	static final int SOULS_PER_WAVE = 5;
	static final int WAVE_INTERVAL_TICKS = 5;
	static final double RANGE = 24.0;
	static final double FALLBACK_DISTANCE = 14.0;
	static final double CONE_COS = 0.5; // cos(60 deg) for 120-degree forward cone
	static final float SOUL_FLAT_DAMAGE = 0.45F;
	static final float RESONANCE_PER_HIT = 0.03F;
	static final int RESONANCE_MAX_STACKS = 15;
	static final int FINISHER_DEBUFF_TICKS = 60;
	static final int FINISHER_COLOR = 0xD8B4FF;
	static final int BASE_IMPACT_TICKS = 10;
	static final byte KIND_SOUL_ORB = 5;
	static final int SOUL_COLOR = 0xFFFDF2;

	private static final List<Barrage> BARRAGES = new CopyOnWriteArrayList<>();
	private static final List<ScheduledImpact> IMPACTS = new CopyOnWriteArrayList<>();

	private static final class Barrage {
		final ServerLevel level;
		final UUID casterId;
		final double power;
		final int totalSouls;
		final CastHits.PendingCredit credit;
		final Map<UUID, Integer> hitCounts = new HashMap<>();
		int soulsFired;
		int nextSoulTick;

		Barrage(
			final ServerLevel level, final UUID casterId, final double power, final int totalSouls,
			final int nextSoulTick, final CastHits.PendingCredit credit
		) {
			this.level = level;
			this.casterId = casterId;
			this.power = power;
			this.totalSouls = totalSouls;
			this.nextSoulTick = nextSoulTick;
			this.credit = credit;
		}
	}

	private static final class ScheduledImpact {
		final ServerLevel level;
		final UUID casterId;
		final LivingEntity target;
		final double power;
		final int launchTick;
		final int impactTick;
		final CastHits.PendingCredit credit;
		final Map<UUID, Integer> hitCounts;
		final boolean waveStart;
		final boolean waveFinisher;

		ScheduledImpact(
			final ServerLevel level, final UUID casterId, final LivingEntity target,
			final double power, final int launchTick, final int impactTick, final CastHits.PendingCredit credit,
			final Map<UUID, Integer> hitCounts, final boolean waveStart, final boolean waveFinisher
		) {
			this.level = level;
			this.casterId = casterId;
			this.target = target;
			this.power = power;
			this.launchTick = launchTick;
			this.impactTick = impactTick;
			this.credit = credit;
			this.hitCounts = hitCounts;
			this.waveStart = waveStart;
			this.waveFinisher = waveFinisher;
		}
	}

	private SoulVulcan() {
	}

	static void register() {
		ServerTickEvents.END_SERVER_TICK.register(SoulVulcan::tick);
		ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
			BARRAGES.clear();
			IMPACTS.clear();
		});
	}

	static boolean apply(final ServerPlayer caster, final Mob target, final Vec3 point, final SpellModifiers.CastModifiers modifiers) {
		if (!(caster.level() instanceof ServerLevel level)) {
			return false;
		}
		int now = level.getServer().getTickCount();
		int waves = modifiers.awakened() ? AWAKENED_WAVES : BASE_WAVES;
		int totalSouls = waves * SOULS_PER_WAVE;
		CastHits.PendingCredit credit = CastHits.deferred(caster);
		Barrage barrage = new Barrage(level, caster.getUUID(), modifiers.powerMultiplier(), totalSouls, now, credit);
		fireSingleSoul(caster, barrage, now);
		barrage.soulsFired = 1;
		barrage.nextSoulTick = now + 1;
		if (barrage.soulsFired < barrage.totalSouls) {
			BARRAGES.add(barrage);
		}
		return true;
	}

	/** Test seam: scheduled impacts still in flight. */
	static int pending() {
		return IMPACTS.size();
	}

	static boolean active(final ServerPlayer player) {
		UUID id = player.getUUID();
		for (Barrage barrage : BARRAGES) {
			if (barrage.casterId.equals(id)) {
				return true;
			}
		}
		return false;
	}

	/** Legacy staff-bolt hook retained as a no-op stub for compatibility. */
	static void follow(
		final ServerPlayer player, final ItemStack staff, final LivingEntity target, final float amount,
		final boolean full, final boolean certain
	) {
	}

	private static void fireSingleSoul(final ServerPlayer caster, final Barrage barrage, final int now) {
		ServerLevel level = barrage.level;
		Vec3 eye = caster.getEyePosition();
		Vec3 look = caster.getLookAngle().normalize();
		Vec3 origin = eye.add(look.scale(0.5));
		Vec3 fallbackAim = eye.add(look.scale(FALLBACK_DISTANCE));

		AABB searchBox = caster.getBoundingBox().inflate(RANGE);
		double rangeSq = RANGE * RANGE;
		List<LivingEntity> candidates = new ArrayList<>();
		for (LivingEntity entity : level.getEntitiesOfClass(LivingEntity.class, searchBox,
			e -> e.isAlive() && Friends.isFoe(e) && !StaffBolt.friendly(caster, e) && e.distanceToSqr(caster) <= rangeSq)) {
			Vec3 toTarget = entity.getBoundingBox().getCenter().subtract(eye);
			if (toTarget.lengthSqr() > 1.0E-6 && look.dot(toTarget.normalize()) >= CONE_COS && caster.hasLineOfSight(entity)) {
				candidates.add(entity);
			}
		}

		RandomSource random = level.getRandom();
		int idx = barrage.soulsFired;
		LivingEntity chosen = candidates.isEmpty() ? null : candidates.get(random.nextInt(candidates.size()));
		Vec3 impactPoint = chosen != null ? chosen.getBoundingBox().getCenter() : fallbackAim;
		int parity = idx % 2;
		int seed = (Math.abs(random.nextInt()) & ~1) | parity;
		int flightTicks = 18;
		SpellEffectPayload.sendToNearby(
			level, KIND_SOUL_ORB, "soul_vulcan", origin, impactPoint, 1.0F, SOUL_COLOR, flightTicks, seed
		);
		boolean waveStart = idx % SOULS_PER_WAVE == 0;
		if (waveStart) {
			SpellSounds.playTravel(level, origin, "soul_ascent");
		}
		boolean waveFinisher = (idx + 1) % SOULS_PER_WAVE == 0;
		if (chosen != null) {
			IMPACTS.add(new ScheduledImpact(
				level, barrage.casterId, chosen, barrage.power, now, now + flightTicks, barrage.credit,
				barrage.hitCounts, waveStart, waveFinisher
			));
		}
	}

	private static void tick(final MinecraftServer server) {
		int now = server.getTickCount();
		for (Barrage barrage : BARRAGES) {
			if (barrage.level.getServer() != server || barrage.soulsFired >= barrage.totalSouls) {
				BARRAGES.remove(barrage);
				continue;
			}
			if (now < barrage.nextSoulTick) {
				continue;
			}
			ServerPlayer caster = server.getPlayerList().getPlayer(barrage.casterId);
			if (caster == null || !caster.isAlive() || caster.isRemoved() || caster.level() != barrage.level) {
				BARRAGES.remove(barrage);
				continue;
			}
			fireSingleSoul(caster, barrage, now);
			barrage.soulsFired++;
			int delay = (barrage.soulsFired % SOULS_PER_WAVE == 0) ? 3 : 1;
			barrage.nextSoulTick = now + delay;
			if (barrage.soulsFired >= barrage.totalSouls) {
				BARRAGES.remove(barrage);
			}
		}

		for (ScheduledImpact impact : IMPACTS) {
			if (impact.level.getServer() != server) {
				IMPACTS.remove(impact);
				continue;
			}
			if (impact.waveStart && now == impact.launchTick + 10 && impact.target != null && impact.target.isAlive()) {
				SpellSounds.playTravel(impact.level, impact.target.getBoundingBox().getCenter(), "soul_dive");
			}
			if (now < impact.impactTick) {
				continue;
			}
			IMPACTS.remove(impact);
			ServerPlayer caster = server.getPlayerList().getPlayer(impact.casterId);
			LivingEntity victim = impact.target;
			if (caster == null || !caster.isAlive() || victim == null || !victim.isAlive() || victim.isRemoved()) {
				continue;
			}
			int priorHits = impact.hitCounts.getOrDefault(victim.getUUID(), 0);
			impact.hitCounts.put(victim.getUUID(), priorHits + 1);
			float resonance = 1.0F + Math.min(RESONANCE_MAX_STACKS, priorHits) * RESONANCE_PER_HIT;
			float damage = RpgBridge.damage(caster, SOUL_FLAT_DAMAGE, impact.power) * resonance;
			victim.damageCooldownTime = 0;
			if (victim.hurtServer(impact.level, SpellCasting.spellSource(caster), damage) && impact.credit != null) {
				impact.credit.fire(server);
			}
			if (impact.waveStart) {
				SpellSounds.playImpact(impact.level, victim.getBoundingBox().getCenter(), "soul_vulcan");
			}
			if (impact.waveFinisher && victim.isAlive()) {
				victim.addEffect(new MobEffectInstance(MobEffects.GLOWING, FINISHER_DEBUFF_TICKS, 0));
				victim.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, FINISHER_DEBUFF_TICKS, 0));
				Vec3 pos = victim.position();
				SpellEffectPayload.sendToNearby(
					impact.level, SpellEffectPayload.KIND_SHOCKWAVE, "soul_vulcan",
					pos, pos, 2.2F, FINISHER_COLOR, 12, victim.getId() ^ now
				);
				SpellSounds.playImpact(impact.level, pos, "soul_vulcan_finisher");
			}
		}
	}
}
