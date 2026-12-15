package com.stella.spells;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.EntityTypeTags;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * The 24 Tier-2 Arcane & Divine Exclusive Spells: 12 Archmage (MAGE Tier-2) and 12 Seraph (PRIEST Tier-2).
 */
public final class Tier2ArcaneSpells {
	public static final List<String> ARCHMAGE_IDS = List.of(
		"astral_singularity",
		"prismatic_ray",
		"chrono_stasis",
		"meteor_cataclysm",
		"arcane_nova",
		"mirror_mirage",
		"void_chains",
		"starlight_conduit",
		"dimensional_rift",
		"frostbite_domain",
		"aether_overload",
		"supernova_collapse"
	);

	public static final List<String> SERAPH_IDS = List.of(
		"judgment_pillar",
		"resurrection_vow",
		"radiant_choir",
		"seraphic_wings",
		"holy_lance",
		"sanctified_ward",
		"purging_flame",
		"halo_of_retribution",
		"celestial_bell",
		"divine_tether",
		"dawnbreaker",
		"apotheosis"
	);

	public static final List<String> ALL_IDS = java.util.stream.Stream.concat(
		ARCHMAGE_IDS.stream(), SERAPH_IDS.stream()
	).toList();

	private static final String TIER2_REQUIRED_MSG =
		"Requires a Tier-2 class (Lv. 45 Promotion) to use this spell.";

	private Tier2ArcaneSpells() {
	}

	private static boolean requireTier2(final ServerPlayer caster) {
		if (RpgBridge.jobTier(caster) < 2) {
			caster.sendSystemMessage(Component.literal(TIER2_REQUIRED_MSG), true);
			return false;
		}
		return true;
	}

	// =========================================================================
	// 12 ARCHMAGE SPELLS (MAGE Tier-2)
	// =========================================================================

	/** Untargeted 7-block gravity well pulling foes toward point + heavy MATK detonation. */
	public static boolean applyAstralSingularity(
		final ServerPlayer caster, final Mob target, final Vec3 point, final SpellModifiers.CastModifiers modifiers
	) {
		if (!requireTier2(caster)) {
			return false;
		}
		ServerLevel level = caster.level();
		Vec3 center = resolvePoint(caster, target, point, 8.0);
		double radius = 7.0 * modifiers.radiusMultiplier();
		float damage = matkDamage(caster, 11.0F, modifiers);
		for (Mob foe : MoreSpells.hostiles(level, center, radius)) {
			Vec3 pull = center.subtract(foe.position());
			double dist = pull.length();
			if (dist > 0.25) {
				Vec3 vel = pull.normalize().scale(Math.min(1.4, dist * 0.35));
				foe.setDeltaMovement(vel.x, Math.max(0.15, vel.y), vel.z);
				foe.needsSync = true;
			}
			MoreSpells.hurt(caster, foe, damage);
		}
		int seed = level.getRandom().nextInt();
		SpellEffectPayload.sendToNearby(
			level, SpellEffectPayload.KIND_NEGATIVE_FIELD, "astral_singularity",
			center, center, (float) radius, 0x5B2EFF, 24, seed
		);
		SpellEffectPayload.sendToNearby(
			level, SpellEffectPayload.KIND_VORTEX_RIBBONS, "astral_singularity",
			center, center, (float) radius, 0xB37CFF, 20, seed
		);
		SpellEffectPayload.sendToNearby(
			level, SpellEffectPayload.KIND_FLARE, "astral_singularity",
			center, center.add(0.0, 2.0, 0.0), (float) (radius * 0.6), 0xE0C3FF, 16, seed
		);
		playSound(level, center, SoundEvents.WARDEN_SONIC_BOOM, 1.0F, 0.85F);
		return true;
	}

	/** 16-block piercing multi-hue beam dealing heavy MATK damage to all foes in line. */
	public static boolean applyPrismaticRay(
		final ServerPlayer caster, final Mob target, final Vec3 point, final SpellModifiers.CastModifiers modifiers
	) {
		if (!requireTier2(caster)) {
			return false;
		}
		ServerLevel level = caster.level();
		Vec3 eye = caster.getEyePosition();
		double range = 16.0 * modifiers.radiusMultiplier();
		Vec3 dir = target != null ? target.getEyePosition().subtract(eye).normalize() : caster.getLookAngle().normalize();
		Vec3 from = eye.add(dir.scale(0.6)).add(0.0, -0.22, 0.0);
		Vec3 to = eye.add(dir.scale(range));
		double width = modifiers.awakened() ? 2.2 : 1.6;
		float damage = matkDamage(caster, 12.0F, modifiers);
		for (Mob foe : foesAlongSegment(level, eye, to, width)) {
			MoreSpells.hurt(caster, foe, damage);
		}
		for (double d = 1.0; d <= range; d += 0.75) {
			Vec3 p = from.add(dir.scale(d));
			level.sendParticles(net.minecraft.core.particles.ParticleTypes.END_ROD, p.x, p.y, p.z, 1, 0.08, 0.08, 0.08, 0.01);
			level.sendParticles(net.minecraft.core.particles.ParticleTypes.WITCH, p.x, p.y, p.z, 1, 0.12, 0.12, 0.12, 0.01);
		}
		int seed = level.getRandom().nextInt();
		SpellEffectPayload.sendToNearby(
			level, SpellEffectPayload.KIND_BEAM, "prismatic_ray",
			from, to, 0.65F, 0xFF5CE6, 16, seed
		);
		SpellEffectPayload.sendToNearby(
			level, SpellEffectPayload.KIND_BEAM, "prismatic_ray",
			from, to, 0.35F, 0x5CE6FF, 16, seed + 1
		);
		playSound(level, from, SoundEvents.BEACON_ACTIVATE, 1.0F, 1.4F);
		return true;
	}

	/** 6-block time-freeze zone (SLOWNESS VI + MINING_FATIGUE III for 3.5s) + SPEED II / HASTE II to caster. */
	public static boolean applyChronoStasis(
		final ServerPlayer caster, final Mob target, final Vec3 point, final SpellModifiers.CastModifiers modifiers
	) {
		if (!requireTier2(caster)) {
			return false;
		}
		ServerLevel level = caster.level();
		Vec3 center = resolvePoint(caster, target, point, 6.0);
		double radius = 6.0 * modifiers.radiusMultiplier();
		int ccTicks = Math.max(70, (int) Math.round(70 * modifiers.durationMultiplier()));
		int buffTicks = Math.max(100, (int) Math.round(100 * modifiers.durationMultiplier()));
		for (Mob foe : MoreSpells.hostiles(level, center, radius)) {
			foe.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, ccTicks, 5), caster);
			foe.addEffect(new MobEffectInstance(MobEffects.MINING_FATIGUE, ccTicks, 2), caster);
		}
		caster.addEffect(new MobEffectInstance(MobEffects.SPEED, buffTicks, 1), caster);
		caster.addEffect(new MobEffectInstance(MobEffects.HASTE, buffTicks, 1), caster);
		int seed = level.getRandom().nextInt();
		SpellEffectPayload.sendToNearby(
			level, SpellEffectPayload.KIND_SILENT_DOME, "chrono_stasis",
			center, center, (float) radius, 0xC89BFF, 30, seed
		);
		SpellEffectPayload.sendToNearby(
			level, SpellEffectPayload.KIND_VORTEX_RIBBONS, "chrono_stasis",
			center, center, (float) radius, 0x7CEBFF, 20, seed
		);
		playSound(level, center, SoundEvents.CONDUIT_ACTIVATE, 1.0F, 1.25F);
		return true;
	}

	/** Calls down a massive 7-block fiery meteor blast at point (heavy MATK + ignite + knockback). */
	public static boolean applyMeteorCataclysm(
		final ServerPlayer caster, final Mob target, final Vec3 point, final SpellModifiers.CastModifiers modifiers
	) {
		if (!requireTier2(caster)) {
			return false;
		}
		ServerLevel level = caster.level();
		Vec3 center = resolvePoint(caster, target, point, 10.0);
		double radius = 7.0 * modifiers.radiusMultiplier();
		float damage = matkDamage(caster, 14.0F, modifiers);
		for (Mob foe : MoreSpells.hostiles(level, center, radius)) {
			MoreSpells.hurt(caster, foe, damage);
			foe.igniteForSeconds(6.0F);
			pushAway(foe, center, 1.15, 0.55);
		}
		int seed = level.getRandom().nextInt();
		SpellEffectPayload.sendToNearby(
			level, SpellEffectPayload.KIND_PILLAR, "meteor_cataclysm",
			center.add(0.0, 14.0, 0.0), center, 2.5F, 0xFF5A1F, 18, seed
		);
		SpellEffectPayload.sendToNearby(
			level, SpellEffectPayload.KIND_SHOCKWAVE, "meteor_cataclysm",
			center, center, (float) radius, 0xFF8C2E, 18, seed
		);
		SpellEffectPayload.sendToNearby(
			level, SpellEffectPayload.KIND_FLARE, "meteor_cataclysm",
			center, center.add(0.0, 3.0, 0.0), (float) radius, 0xFFD066, 16, seed
		);
		playSound(level, center, SoundEvents.DRAGON_FIREBALL_EXPLODE, 1.2F, 0.75F);
		return true;
	}

	/** Instant 8-block radial astral blast around caster with knockback + ABSORPTION I. */
	public static boolean applyArcaneNova(
		final ServerPlayer caster, final Mob target, final Vec3 point, final SpellModifiers.CastModifiers modifiers
	) {
		if (!requireTier2(caster)) {
			return false;
		}
		ServerLevel level = caster.level();
		Vec3 center = caster.position();
		double radius = 8.0 * modifiers.radiusMultiplier();
		float damage = matkDamage(caster, 10.0F, modifiers);
		for (Mob foe : MoreSpells.hostiles(level, center, radius)) {
			MoreSpells.hurt(caster, foe, damage);
			pushAway(foe, center, 1.3, 0.45);
		}
		int shieldTicks = Math.max(120, (int) Math.round(120 * modifiers.durationMultiplier()));
		caster.addEffect(new MobEffectInstance(MobEffects.ABSORPTION, shieldTicks, 0), caster);
		int seed = level.getRandom().nextInt();
		SpellEffectPayload.sendToNearby(
			level, SpellEffectPayload.KIND_SHOCKWAVE, "arcane_nova",
			center, center, (float) radius, 0x8F6BFF, 16, seed
		);
		SpellEffectPayload.sendToNearby(
			level, SpellEffectPayload.KIND_FLARE, "arcane_nova",
			center, center.add(0.0, 2.0, 0.0), (float) (radius * 0.5), 0xD7C4FF, 14, seed
		);
		playSound(level, center, SoundEvents.EVOKER_CAST_SPELL, 1.0F, 1.1F);
		return true;
	}

	/** Grants INVISIBILITY (4s) + SPEED II and unleashes an astral decoy burst (6b) around departure point. */
	public static boolean applyMirrorMirage(
		final ServerPlayer caster, final Mob target, final Vec3 point, final SpellModifiers.CastModifiers modifiers
	) {
		if (!requireTier2(caster)) {
			return false;
		}
		ServerLevel level = caster.level();
		Vec3 departure = caster.position();
		double radius = 6.0 * modifiers.radiusMultiplier();
		float damage = matkDamage(caster, 8.0F, modifiers);
		int ticks = Math.max(80, (int) Math.round(80 * modifiers.durationMultiplier()));
		caster.addEffect(new MobEffectInstance(MobEffects.INVISIBILITY, ticks, 0), caster);
		caster.addEffect(new MobEffectInstance(MobEffects.SPEED, ticks, 1), caster);
		for (Mob foe : MoreSpells.hostiles(level, departure, radius)) {
			MoreSpells.hurt(caster, foe, damage);
			pushAway(foe, departure, 0.85, 0.3);
		}
		int seed = level.getRandom().nextInt();
		SpellEffectPayload.sendToNearby(
			level, SpellEffectPayload.KIND_SOUL_ORB, "mirror_mirage",
			departure.add(0.0, 1.0, 0.0), departure.add(0.0, 1.0, 0.0), 1.4F, 0xB8A6FF, 20, seed
		);
		SpellEffectPayload.sendToNearby(
			level, SpellEffectPayload.KIND_SHOCKWAVE, "mirror_mirage",
			departure, departure, (float) radius, 0x8C78FF, 14, seed
		);
		playSound(level, departure, SoundEvents.ILLUSIONER_MIRROR_MOVE, 1.0F, 1.2F);
		return true;
	}

	/** Roots up to 4 foes within 12 blocks (SLOWNESS VI + WITHER II for 3.5s + KIND_BEAM tethers). */
	public static boolean applyVoidChains(
		final ServerPlayer caster, final Mob target, final Vec3 point, final SpellModifiers.CastModifiers modifiers
	) {
		if (!requireTier2(caster)) {
			return false;
		}
		ServerLevel level = caster.level();
		Vec3 origin = caster.getBoundingBox().getCenter();
		double radius = 12.0 * modifiers.radiusMultiplier();
		int maxTargets = modifiers.awakened() ? 6 : 4;
		int ccTicks = Math.max(70, (int) Math.round(70 * modifiers.durationMultiplier()));
		float damage = matkDamage(caster, 7.5F, modifiers);
		List<Mob> candidates = new ArrayList<>(MoreSpells.hostiles(level, caster.position(), radius));
		if (target != null) {
			candidates.remove(target);
		}
		candidates.sort(Comparator.comparingDouble((Mob c) -> c.position().distanceToSqr(caster.position()))
			.thenComparingInt(Mob::getId));
		if (target != null && target.isAlive() && Friends.isFoe(target)) {
			candidates.add(0, target);
		}
		int count = Math.min(maxTargets, candidates.size());
		int seed = level.getRandom().nextInt();
		for (int i = 0; i < count; i++) {
			Mob foe = candidates.get(i);
			MoreSpells.hurt(caster, foe, damage);
			foe.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, ccTicks, 5), caster);
			foe.addEffect(new MobEffectInstance(MobEffects.WITHER, ccTicks, 1), caster);
			SpellEffectPayload.sendToNearby(
				level, SpellEffectPayload.KIND_BEAM, "void_chains",
				origin, foe.getBoundingBox().getCenter(), 0.35F, 0x6B1FA8, 22, seed + i
			);
		}
		playSound(level, origin, SoundEvents.EVOKER_CAST_SPELL, 1.0F, 0.7F);
		return true;
	}

	/** 7-block arcane lightning conduit at point zapping all foes inside with chain MATK bolts. */
	public static boolean applyStarlightConduit(
		final ServerPlayer caster, final Mob target, final Vec3 point, final SpellModifiers.CastModifiers modifiers
	) {
		if (!requireTier2(caster)) {
			return false;
		}
		ServerLevel level = caster.level();
		Vec3 center = resolvePoint(caster, target, point, 10.0);
		double radius = 7.0 * modifiers.radiusMultiplier();
		float damage = matkDamage(caster, 10.5F, modifiers);
		Vec3 skyNode = center.add(0.0, 5.0, 0.0);
		int seed = level.getRandom().nextInt();
		SpellEffectPayload.sendToNearby(
			level, SpellEffectPayload.KIND_PILLAR, "starlight_conduit",
			center, skyNode, (float) (radius * 0.45), 0x8CE6FF, 20, seed
		);
		int idx = 0;
		for (Mob foe : MoreSpells.hostiles(level, center, radius)) {
			MoreSpells.hurt(caster, foe, damage);
			SpellEffectPayload.sendToNearby(
				level, SpellEffectPayload.KIND_CHAIN, "starlight_conduit",
				skyNode, foe.getBoundingBox().getCenter(), 0.4F, 0xD6F6FF, 14, seed + (++idx)
			);
		}
		playSound(level, center, SoundEvents.LIGHTNING_BOLT_THUNDER, 0.9F, 1.35F);
		return true;
	}

	/** 14-block untargeted blink toward point leaving exploding 4.5-block void tears at both departure and arrival. */
	public static boolean applyDimensionalRift(
		final ServerPlayer caster, final Mob target, final Vec3 point, final SpellModifiers.CastModifiers modifiers
	) {
		if (!requireTier2(caster)) {
			return false;
		}
		ServerLevel level = caster.level();
		Vec3 departure = caster.position();
		double maxRange = 14.0 * modifiers.radiusMultiplier();
		Vec3 desired = point != null ? point : departure.add(caster.getLookAngle().scale(maxRange));
		Vec3 delta = desired.subtract(departure);
		Vec3 arrival = delta.length() > maxRange
			? departure.add(delta.normalize().scale(maxRange))
			: desired;
		double tearRadius = 4.5 * modifiers.radiusMultiplier();
		float damage = matkDamage(caster, 9.0F, modifiers);
		for (Mob foe : MoreSpells.hostiles(level, departure, tearRadius)) {
			MoreSpells.hurt(caster, foe, damage);
		}
		caster.teleportTo(arrival.x, arrival.y, arrival.z);
		for (Mob foe : MoreSpells.hostiles(level, arrival, tearRadius)) {
			MoreSpells.hurt(caster, foe, damage);
		}
		int seed = level.getRandom().nextInt();
		SpellEffectPayload.sendToNearby(
			level, SpellEffectPayload.KIND_SHOCKWAVE, "dimensional_rift",
			departure, departure, (float) tearRadius, 0x8438FF, 16, seed
		);
		SpellEffectPayload.sendToNearby(
			level, SpellEffectPayload.KIND_SHOCKWAVE, "dimensional_rift",
			arrival, arrival, (float) tearRadius, 0xC678FF, 16, seed + 1
		);
		SpellEffectPayload.sendToNearby(
			level, SpellEffectPayload.KIND_BEAM, "dimensional_rift",
			departure.add(0.0, 1.0, 0.0), arrival.add(0.0, 1.0, 0.0), 0.35F, 0x9F5CFF, 12, seed + 2
		);
		playSound(level, arrival, SoundEvents.ENDERMAN_TELEPORT, 1.0F, 1.0F);
		return true;
	}

	/** 7-block blizzard zone at point (SLOWNESS IV + WEAKNESS I + freeze ticks + heavy MATK). */
	public static boolean applyFrostbiteDomain(
		final ServerPlayer caster, final Mob target, final Vec3 point, final SpellModifiers.CastModifiers modifiers
	) {
		if (!requireTier2(caster)) {
			return false;
		}
		ServerLevel level = caster.level();
		Vec3 center = resolvePoint(caster, target, point, 8.0);
		double radius = 7.0 * modifiers.radiusMultiplier();
		float damage = matkDamage(caster, 11.0F, modifiers);
		int ccTicks = Math.max(80, (int) Math.round(80 * modifiers.durationMultiplier()));
		for (Mob foe : MoreSpells.hostiles(level, center, radius)) {
			MoreSpells.hurt(caster, foe, damage);
			foe.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, ccTicks, 3), caster);
			foe.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, ccTicks, 0), caster);
			MoreSpells.freeze(foe, ccTicks);
		}
		int seed = level.getRandom().nextInt();
		SpellEffectPayload.sendToNearby(
			level, SpellEffectPayload.KIND_SILENT_DOME, "frostbite_domain",
			center, center, (float) radius, 0x74D7FF, 26, seed
		);
		SpellEffectPayload.sendToNearby(
			level, SpellEffectPayload.KIND_RAIN_STREAKS, "frostbite_domain",
			center, center, (float) radius, 0xC7F2FF, 22, seed
		);
		playSound(level, center, SoundEvents.PLAYER_HURT_FREEZE, 1.1F, 0.85F);
		return true;
	}

	/** 8s overcharge (STRENGTH II, SPEED I, REGENERATION I + immediate 6-block astral splash). */
	public static boolean applyAetherOverload(
		final ServerPlayer caster, final Mob target, final Vec3 point, final SpellModifiers.CastModifiers modifiers
	) {
		if (!requireTier2(caster)) {
			return false;
		}
		ServerLevel level = caster.level();
		Vec3 center = caster.position();
		double radius = 6.0 * modifiers.radiusMultiplier();
		int buffTicks = Math.max(160, (int) Math.round(160 * modifiers.durationMultiplier()));
		caster.addEffect(new MobEffectInstance(MobEffects.STRENGTH, buffTicks, 1), caster);
		caster.addEffect(new MobEffectInstance(MobEffects.SPEED, buffTicks, 0), caster);
		caster.addEffect(new MobEffectInstance(MobEffects.REGENERATION, buffTicks, 0), caster);
		float damage = matkDamage(caster, 8.5F, modifiers);
		for (Mob foe : MoreSpells.hostiles(level, center, radius)) {
			MoreSpells.hurt(caster, foe, damage);
		}
		int seed = level.getRandom().nextInt();
		SpellEffectPayload.sendToNearby(
			level, SpellEffectPayload.KIND_FLARE, "aether_overload",
			center, center.add(0.0, 2.5, 0.0), (float) radius, 0x7AE6FF, 18, seed
		);
		SpellEffectPayload.sendToNearby(
			level, SpellEffectPayload.KIND_SHOCKWAVE, "aether_overload",
			center, center, (float) radius, 0xB88CFF, 16, seed
		);
		playSound(level, center, SoundEvents.BEACON_POWER_SELECT, 1.0F, 1.3F);
		return true;
	}

	/** Massive 10-block star-burst nuke at point dealing huge MATK damage + GLOWING + knockback. */
	public static boolean applySupernovaCollapse(
		final ServerPlayer caster, final Mob target, final Vec3 point, final SpellModifiers.CastModifiers modifiers
	) {
		if (!requireTier2(caster)) {
			return false;
		}
		ServerLevel level = caster.level();
		Vec3 center = resolvePoint(caster, target, point, 10.0);
		double radius = 10.0 * modifiers.radiusMultiplier();
		float damage = matkDamage(caster, 9.5F, modifiers);
		int glowTicks = Math.max(120, (int) Math.round(120 * modifiers.durationMultiplier()));
		for (Mob foe : MoreSpells.hostiles(level, center, radius)) {
			MoreSpells.hurt(caster, foe, damage);
			foe.addEffect(new MobEffectInstance(MobEffects.GLOWING, glowTicks, 0), caster);
			pushAway(foe, center, 1.5, 0.6);
		}
		int seed = level.getRandom().nextInt();
		SpellEffectPayload.sendToNearby(
			level, SpellEffectPayload.KIND_RAIN_STREAKS, "supernova_collapse",
			center, center, (float) radius, 0xFFF099, 24, seed
		);
		SpellEffectPayload.sendToNearby(
			level, SpellEffectPayload.KIND_FLARE, "supernova_collapse",
			center, center.add(0.0, 4.0, 0.0), (float) radius, 0xFF9E44, 20, seed
		);
		SpellEffectPayload.sendToNearby(
			level, SpellEffectPayload.KIND_PILLAR, "supernova_collapse",
			center, center.add(0.0, 12.0, 0.0), 3.0F, 0xFFFFFF, 18, seed
		);
		playSound(level, center, SoundEvents.WARDEN_SONIC_BOOM, 1.2F, 0.7F);
		return true;
	}

	// =========================================================================
	// 12 SERAPH SPELLS (PRIEST Tier-2)
	// =========================================================================

	/** Untargeted 5-block golden pillar of light at point smiting foes (extra vs undead) & healing allies inside. */
	public static boolean applyJudgmentPillar(
		final ServerPlayer caster, final Mob target, final Vec3 point, final SpellModifiers.CastModifiers modifiers
	) {
		if (!requireTier2(caster)) {
			return false;
		}
		ServerLevel level = caster.level();
		Vec3 center = resolvePoint(caster, target, point, 8.0);
		double radius = 5.0 * modifiers.radiusMultiplier();
		float baseDamage = priestPower(caster, SpellNumbers.JUDGMENT_PILLAR.damage(), modifiers);
		float healAmount = priestPower(caster, SpellNumbers.JUDGMENT_PILLAR.heal(), modifiers);
		for (Mob foe : MoreSpells.hostiles(level, center, radius)) {
			float dmg = foe.is(EntityTypeTags.UNDEAD) ? baseDamage * 1.6F : baseDamage;
			MoreSpells.hurt(caster, foe, dmg);
		}
		for (LivingEntity ally : alliesAround(level, center, radius)) {
			CastHits.heal(caster, ally, healAmount);
		}
		int seed = level.getRandom().nextInt();
		SpellEffectPayload.sendToNearby(
			level, SpellEffectPayload.KIND_PILLAR, "judgment_pillar",
			center, center.add(0.0, 10.0, 0.0), (float) radius, 0xFFE37A, 22, seed
		);
		SpellEffectPayload.sendToNearby(
			level, SpellEffectPayload.KIND_SHOCKWAVE, "judgment_pillar",
			center, center, (float) radius, 0xFFF4B8, 16, seed
		);
		playSound(level, center, SoundEvents.BEACON_ACTIVATE, 1.0F, 1.2F);
		return true;
	}

	/** 20s radiant covenant (ABSORPTION IV + RESISTANCE II + REGENERATION II to caster & nearby allies within 8b). */
	public static boolean applyResurrectionVow(
		final ServerPlayer caster, final Mob target, final Vec3 point, final SpellModifiers.CastModifiers modifiers
	) {
		if (!requireTier2(caster)) {
			return false;
		}
		ServerLevel level = caster.level();
		Vec3 center = caster.position();
		double radius = 8.0 * modifiers.radiusMultiplier();
		int ticks = Math.max(400, (int) Math.round(400 * modifiers.durationMultiplier()));
		int absAmp = RpgBridge.scaledAmplifier(caster, 3);
		for (LivingEntity ally : alliesIncludingCaster(level, caster, radius)) {
			ally.addEffect(new MobEffectInstance(MobEffects.ABSORPTION, ticks, absAmp), caster);
			ally.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, ticks, 1), caster);
			ally.addEffect(new MobEffectInstance(MobEffects.REGENERATION, ticks, 1), caster);
		}
		int seed = level.getRandom().nextInt();
		SpellEffectPayload.sendToNearby(
			level, SpellEffectPayload.KIND_SHOCKWAVE, "resurrection_vow",
			center, center, (float) radius, 0xFFE680, 22, seed
		);
		SpellEffectPayload.sendToNearby(
			level, SpellEffectPayload.KIND_FLARE, "resurrection_vow",
			center, center.add(0.0, 3.0, 0.0), 2.5F, 0xFFF8D6, 20, seed
		);
		playSound(level, center, SoundEvents.TOTEM_USE, 0.85F, 1.15F);
		return true;
	}

	/** 8-block consecrated aura: cleanses negative effects, heals allies, and grants STRENGTH II + REGENERATION II (10s). */
	public static boolean applyRadiantChoir(
		final ServerPlayer caster, final Mob target, final Vec3 point, final SpellModifiers.CastModifiers modifiers
	) {
		if (!requireTier2(caster)) {
			return false;
		}
		ServerLevel level = caster.level();
		Vec3 center = caster.position();
		double radius = 8.0 * modifiers.radiusMultiplier();
		int ticks = Math.max(200, (int) Math.round(200 * modifiers.durationMultiplier()));
		float healAmount = priestPower(caster, SpellNumbers.RADIANT_CHOIR.heal(), modifiers);
		for (LivingEntity ally : alliesIncludingCaster(level, caster, radius)) {
			cleanseHarmful(ally);
			CastHits.heal(caster, ally, healAmount);
			ally.addEffect(new MobEffectInstance(MobEffects.STRENGTH, ticks, 1), caster);
			ally.addEffect(new MobEffectInstance(MobEffects.REGENERATION, ticks, 1), caster);
		}
		int seed = level.getRandom().nextInt();
		SpellEffectPayload.sendToNearby(
			level, SpellEffectPayload.KIND_HALO_RINGS, "radiant_choir",
			center, center, (float) radius, 0xFFF2A6, 22, seed
		);
		playSound(level, center, SoundEvents.AMETHYST_BLOCK_CHIME, 1.2F, 1.1F);
		return true;
	}

	/** Launches caster upward with SLOW_FALLING (6s) + SPEED II + heals nearby allies. */
	public static boolean applySeraphicWings(
		final ServerPlayer caster, final Mob target, final Vec3 point, final SpellModifiers.CastModifiers modifiers
	) {
		if (!requireTier2(caster)) {
			return false;
		}
		ServerLevel level = caster.level();
		Vec3 center = caster.position();
		double radius = 8.0 * modifiers.radiusMultiplier();
		int ticks = Math.max(120, (int) Math.round(120 * modifiers.durationMultiplier()));
		Vec3 look = caster.getLookAngle();
		caster.setDeltaMovement(look.x * 0.45, 1.15, look.z * 0.45);
		caster.needsSync = true;
		caster.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING, ticks, 0), caster);
		caster.addEffect(new MobEffectInstance(MobEffects.SPEED, ticks, 1), caster);
		float healAmount = priestPower(caster, SpellNumbers.SERAPHIC_WINGS.heal(), modifiers);
		for (LivingEntity ally : alliesIncludingCaster(level, caster, radius)) {
			CastHits.heal(caster, ally, healAmount);
		}
		int seed = level.getRandom().nextInt();
		SpellEffectPayload.sendToNearby(
			level, SpellEffectPayload.KIND_FLARE, "seraphic_wings",
			center, center.add(0.0, 3.0, 0.0), 3.0F, 0xFFF9D9, 18, seed
		);
		SpellEffectPayload.sendToNearby(
			level, SpellEffectPayload.KIND_HALO_RINGS, "seraphic_wings",
			center, center, (float) radius, 0xFFE58F, 20, seed
		);
		playSound(level, center, SoundEvents.BEACON_POWER_SELECT, 1.0F, 1.4F);
		return true;
	}

	/** 18-block piercing golden light beam searing foes & healing allies in line. */
	public static boolean applyHolyLance(
		final ServerPlayer caster, final Mob target, final Vec3 point, final SpellModifiers.CastModifiers modifiers
	) {
		if (!requireTier2(caster)) {
			return false;
		}
		ServerLevel level = caster.level();
		Vec3 from = caster.getEyePosition();
		double range = 18.0 * modifiers.radiusMultiplier();
		Vec3 dir = target != null ? target.getEyePosition().subtract(from).normalize() : caster.getLookAngle().normalize();
		Vec3 to = from.add(dir.scale(range));
		double width = modifiers.awakened() ? 1.8 : 1.3;
		float damage = priestPower(caster, SpellNumbers.HOLY_LANCE.damage(), modifiers);
		float healAmount = priestPower(caster, SpellNumbers.HOLY_LANCE.heal(), modifiers);
		for (Mob foe : foesAlongSegment(level, from, to, width)) {
			float dmg = foe.is(EntityTypeTags.UNDEAD) ? damage * 1.5F : damage;
			MoreSpells.hurt(caster, foe, dmg);
		}
		for (LivingEntity ally : alliesAlongSegment(level, caster, from, to, width)) {
			CastHits.heal(caster, ally, healAmount);
		}
		int seed = level.getRandom().nextInt();
		SpellEffectPayload.sendToNearby(
			level, SpellEffectPayload.KIND_BEAM, "holy_lance",
			from, to, 0.55F, 0xFFE678, 16, seed
		);
		playSound(level, from, SoundEvents.BEACON_ACTIVATE, 1.0F, 1.5F);
		return true;
	}

	/** Grants caster & allies within 8 blocks ABSORPTION IV + RESISTANCE I (10s). */
	public static boolean applySanctifiedWard(
		final ServerPlayer caster, final Mob target, final Vec3 point, final SpellModifiers.CastModifiers modifiers
	) {
		if (!requireTier2(caster)) {
			return false;
		}
		ServerLevel level = caster.level();
		Vec3 center = caster.position();
		double radius = 8.0 * modifiers.radiusMultiplier();
		int ticks = Math.max(200, (int) Math.round(200 * modifiers.durationMultiplier()));
		int absAmp = RpgBridge.scaledAmplifier(caster, 3);
		for (LivingEntity ally : alliesIncludingCaster(level, caster, radius)) {
			ally.addEffect(new MobEffectInstance(MobEffects.ABSORPTION, ticks, absAmp), caster);
			ally.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, ticks, 0), caster);
		}
		int seed = level.getRandom().nextInt();
		SpellEffectPayload.sendToNearby(
			level, SpellEffectPayload.KIND_SHIELD_PLATES, "sanctified_ward",
			center, center, (float) radius, 0xFFE88C, 24, seed
		);
		playSound(level, center, SoundEvents.ENCHANTMENT_TABLE_USE, 1.0F, 1.2F);
		return true;
	}

	/** 7-block sacred fire ring at point burning foes (heavy MATK vs undead/witches) & clearing positive mob buffs. */
	public static boolean applyPurgingFlame(
		final ServerPlayer caster, final Mob target, final Vec3 point, final SpellModifiers.CastModifiers modifiers
	) {
		if (!requireTier2(caster)) {
			return false;
		}
		ServerLevel level = caster.level();
		Vec3 center = resolvePoint(caster, target, point, 8.0);
		double radius = 7.0 * modifiers.radiusMultiplier();
		float baseDamage = priestPower(caster, SpellNumbers.PURGING_FLAME.damage(), modifiers);
		for (Mob foe : MoreSpells.hostiles(level, center, radius)) {
			boolean unholy = foe.is(EntityTypeTags.UNDEAD) || "witch".equals(foe.getType().toShortString());
			MoreSpells.hurt(caster, foe, unholy ? baseDamage * 1.75F : baseDamage);
			foe.igniteForSeconds(5.0F);
			clearBeneficial(foe);
		}
		int seed = level.getRandom().nextInt();
		SpellEffectPayload.sendToNearby(
			level, SpellEffectPayload.KIND_SHOCKWAVE, "purging_flame",
			center, center, (float) radius, 0xFFCC4D, 18, seed
		);
		SpellEffectPayload.sendToNearby(
			level, SpellEffectPayload.KIND_FLARE, "purging_flame",
			center, center.add(0.0, 2.5, 0.0), (float) (radius * 0.7), 0xFFF3B0, 16, seed
		);
		playSound(level, center, SoundEvents.FIRECHARGE_USE, 1.1F, 1.1F);
		return true;
	}

	/** 10s golden halo (RESISTANCE I + REGENERATION I + immediate 7-block radiant smite to nearby foes). */
	public static boolean applyHaloOfRetribution(
		final ServerPlayer caster, final Mob target, final Vec3 point, final SpellModifiers.CastModifiers modifiers
	) {
		if (!requireTier2(caster)) {
			return false;
		}
		ServerLevel level = caster.level();
		Vec3 center = caster.position();
		double radius = 7.0 * modifiers.radiusMultiplier();
		int ticks = Math.max(200, (int) Math.round(200 * modifiers.durationMultiplier()));
		caster.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, ticks, 0), caster);
		caster.addEffect(new MobEffectInstance(MobEffects.REGENERATION, ticks, 0), caster);
		float damage = priestPower(caster, SpellNumbers.HALO_OF_RETRIBUTION.damage(), modifiers);
		for (Mob foe : MoreSpells.hostiles(level, center, radius)) {
			MoreSpells.hurt(caster, foe, damage);
		}
		int seed = level.getRandom().nextInt();
		SpellEffectPayload.sendToNearby(
			level, SpellEffectPayload.KIND_SHOCKWAVE, "halo_of_retribution",
			center, center, (float) radius, 0xFFD966, 18, seed
		);
		SpellEffectPayload.sendToNearby(
			level, SpellEffectPayload.KIND_CRESCENT, "halo_of_retribution",
			center.add(0.0, 1.8, 0.0), center.add(0.0, 1.8, 0.0), 2.0F, 0xFFF5C2, 20, seed
		);
		playSound(level, center, SoundEvents.BELL_BLOCK, 1.0F, 1.25F);
		return true;
	}

	/** 9-block resonant wave stunning (SLOWNESS V + WEAKNESS II) foes & healing allies. */
	public static boolean applyCelestialBell(
		final ServerPlayer caster, final Mob target, final Vec3 point, final SpellModifiers.CastModifiers modifiers
	) {
		if (!requireTier2(caster)) {
			return false;
		}
		ServerLevel level = caster.level();
		Vec3 center = caster.position();
		double radius = 9.0 * modifiers.radiusMultiplier();
		int ccTicks = Math.max(80, (int) Math.round(80 * modifiers.durationMultiplier()));
		float damage = priestPower(caster, SpellNumbers.CELESTIAL_BELL.damage(), modifiers);
		float healAmount = priestPower(caster, SpellNumbers.CELESTIAL_BELL.heal(), modifiers);
		for (Mob foe : MoreSpells.hostiles(level, center, radius)) {
			MoreSpells.hurt(caster, foe, damage);
			foe.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, ccTicks, 4), caster);
			foe.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, ccTicks, 1), caster);
		}
		for (LivingEntity ally : alliesIncludingCaster(level, caster, radius)) {
			CastHits.heal(caster, ally, healAmount);
		}
		int seed = level.getRandom().nextInt();
		SpellEffectPayload.sendToNearby(
			level, SpellEffectPayload.KIND_HALO_RINGS, "celestial_bell",
			center, center, (float) radius, 0xFFE699, 22, seed
		);
		playSound(level, center, SoundEvents.BELL_BLOCK, 1.2F, 0.9F);
		return true;
	}

	/** Links caster & allies within 10 blocks: heals all + grants RESISTANCE II & REGENERATION II (10s). */
	public static boolean applyDivineTether(
		final ServerPlayer caster, final Mob target, final Vec3 point, final SpellModifiers.CastModifiers modifiers
	) {
		if (!requireTier2(caster)) {
			return false;
		}
		ServerLevel level = caster.level();
		Vec3 origin = caster.getBoundingBox().getCenter();
		double radius = 10.0 * modifiers.radiusMultiplier();
		int ticks = Math.max(200, (int) Math.round(200 * modifiers.durationMultiplier()));
		float healAmount = priestPower(caster, SpellNumbers.DIVINE_TETHER.heal(), modifiers);
		int seed = level.getRandom().nextInt();
		int idx = 0;
		for (LivingEntity ally : alliesIncludingCaster(level, caster, radius)) {
			CastHits.heal(caster, ally, healAmount);
			ally.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, ticks, 1), caster);
			ally.addEffect(new MobEffectInstance(MobEffects.REGENERATION, ticks, 1), caster);
			if (ally != caster) {
				SpellEffectPayload.sendToNearby(
					level, SpellEffectPayload.KIND_BEAM, "divine_tether",
					origin, ally.getBoundingBox().getCenter(), 0.3F, 0xFFE98A, 22, seed + (++idx)
				);
			}
		}
		SpellEffectPayload.sendToNearby(
			level, SpellEffectPayload.KIND_SHOCKWAVE, "divine_tether",
			caster.position(), caster.position(), (float) radius, 0xFFF4BD, 16, seed
		);
		playSound(level, origin, SoundEvents.AMETHYST_BLOCK_CHIME, 1.1F, 1.3F);
		return true;
	}

	/** 7-block rising sun blast at point blinding foes (BLINDNESS + GLOWING) & dealing heavy holy MATK. */
	public static boolean applyDawnbreaker(
		final ServerPlayer caster, final Mob target, final Vec3 point, final SpellModifiers.CastModifiers modifiers
	) {
		if (!requireTier2(caster)) {
			return false;
		}
		ServerLevel level = caster.level();
		Vec3 center = resolvePoint(caster, target, point, 8.0);
		double radius = 7.0 * modifiers.radiusMultiplier();
		float damage = priestPower(caster, SpellNumbers.DAWNBREAKER.damage(), modifiers);
		int ccTicks = Math.max(80, (int) Math.round(80 * modifiers.durationMultiplier()));
		for (Mob foe : MoreSpells.hostiles(level, center, radius)) {
			float dmg = foe.is(EntityTypeTags.UNDEAD) ? damage * 1.5F : damage;
			MoreSpells.hurt(caster, foe, dmg);
			foe.addEffect(new MobEffectInstance(MobEffects.BLINDNESS, ccTicks, 0), caster);
			foe.addEffect(new MobEffectInstance(MobEffects.GLOWING, ccTicks, 0), caster);
		}
		int seed = level.getRandom().nextInt();
		SpellEffectPayload.sendToNearby(
			level, SpellEffectPayload.KIND_FLARE, "dawnbreaker",
			center, center.add(0.0, 4.0, 0.0), (float) radius, 0xFFD24C, 20, seed
		);
		SpellEffectPayload.sendToNearby(
			level, SpellEffectPayload.KIND_HALO_RINGS, "dawnbreaker",
			center, center, (float) radius, 0xFFF5B8, 22, seed
		);
		playSound(level, center, SoundEvents.BEACON_ACTIVATE, 1.1F, 1.1F);
		return true;
	}

	/** 10s ascended form (REGENERATION III, ABSORPTION III, STRENGTH II, RESISTANCE II + golden burst). */
	public static boolean applyApotheosis(
		final ServerPlayer caster, final Mob target, final Vec3 point, final SpellModifiers.CastModifiers modifiers
	) {
		if (!requireTier2(caster)) {
			return false;
		}
		ServerLevel level = caster.level();
		Vec3 center = caster.position();
		int ticks = Math.max(200, (int) Math.round(200 * modifiers.durationMultiplier()));
		int absAmp = RpgBridge.scaledAmplifier(caster, 2);
		caster.addEffect(new MobEffectInstance(MobEffects.REGENERATION, ticks, 2), caster);
		caster.addEffect(new MobEffectInstance(MobEffects.ABSORPTION, ticks, absAmp), caster);
		caster.addEffect(new MobEffectInstance(MobEffects.STRENGTH, ticks, 1), caster);
		caster.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, ticks, 1), caster);
		int seed = level.getRandom().nextInt();
		SpellEffectPayload.sendToNearby(
			level, SpellEffectPayload.KIND_PILLAR, "apotheosis",
			center, center.add(0.0, 8.0, 0.0), 2.5F, 0xFFE87C, 24, seed
		);
		SpellEffectPayload.sendToNearby(
			level, SpellEffectPayload.KIND_FLARE, "apotheosis",
			center, center.add(0.0, 3.0, 0.0), 4.0F, 0xFFF9D6, 22, seed
		);
		SpellEffectPayload.sendToNearby(
			level, SpellEffectPayload.KIND_HALO_RINGS, "apotheosis",
			center, center, 4.5F, 0xFFE87C, 24, seed
		);
		playSound(level, center, SoundEvents.TOTEM_USE, 1.0F, 1.0F);
		return true;
	}

	// =========================================================================
	// HELPERS
	// =========================================================================

	private static float matkDamage(
		final ServerPlayer caster, final float baseFlat, final SpellModifiers.CastModifiers modifiers
	) {
		return RpgBridge.damage(caster, baseFlat, modifiers.powerMultiplier());
	}

	private static float priestPower(
		final ServerPlayer caster, final float baseFlat, final SpellModifiers.CastModifiers modifiers
	) {
		return RpgBridge.skillHeal(caster, School.PRIEST, baseFlat, modifiers.powerMultiplier());
	}

	private static Vec3 resolvePoint(
		final ServerPlayer caster, final Mob target, final Vec3 point, final double fallbackDistance
	) {
		if (point != null) {
			return point;
		}
		if (target != null) {
			return target.position();
		}
		return caster.position().add(caster.getLookAngle().scale(fallbackDistance));
	}

	private static Vec3 resolveDirection(
		final ServerPlayer caster, final Mob target, final Vec3 point, final Vec3 from
	) {
		Vec3 aim = target != null ? target.getBoundingBox().getCenter() : point;
		if (aim != null) {
			Vec3 toward = aim.subtract(from);
			if (toward.lengthSqr() >= 1.0e-6) {
				return toward.normalize();
			}
		}
		return caster.getLookAngle().normalize();
	}

	private static List<Mob> foesAlongSegment(
		final ServerLevel level, final Vec3 from, final Vec3 to, final double width
	) {
		return level.getEntitiesOfClass(
			Mob.class,
			new AABB(from, to).inflate(width),
			candidate -> candidate.isAlive() && Friends.isFoe(candidate)
				&& distanceToSegment(candidate.getBoundingBox().getCenter(), from, to) <= width + candidate.getBbWidth() / 2.0
		);
	}

	private static List<LivingEntity> alliesAlongSegment(
		final ServerLevel level, final ServerPlayer caster, final Vec3 from, final Vec3 to, final double width
	) {
		return level.getEntitiesOfClass(
			LivingEntity.class,
			new AABB(from, to).inflate(width),
			candidate -> candidate != caster && MoreSpells.isAlly(candidate)
				&& distanceToSegment(candidate.getBoundingBox().getCenter(), from, to) <= width + candidate.getBbWidth() / 2.0
		);
	}

	private static List<LivingEntity> alliesAround(
		final ServerLevel level, final Vec3 center, final double radius
	) {
		return level.getEntitiesOfClass(
			LivingEntity.class,
			new AABB(center, center).inflate(radius),
			candidate -> MoreSpells.isAlly(candidate) && candidate.position().distanceToSqr(center) <= radius * radius
		);
	}

	private static List<LivingEntity> alliesIncludingCaster(
		final ServerLevel level, final ServerPlayer caster, final double radius
	) {
		List<LivingEntity> list = new ArrayList<>(alliesAround(level, caster.position(), radius));
		if (!list.contains(caster)) {
			list.add(caster);
		}
		return list;
	}

	private static double distanceToSegment(final Vec3 point, final Vec3 from, final Vec3 to) {
		Vec3 line = to.subtract(from);
		double lenSq = line.lengthSqr();
		if (lenSq < 1.0e-6) {
			return point.distanceTo(from);
		}
		double t = Math.max(0.0, Math.min(1.0, point.subtract(from).dot(line) / lenSq));
		return point.distanceTo(from.add(line.scale(t)));
	}

	private static void pushAway(
		final Mob foe, final Vec3 center, final double horizontal, final double vertical
	) {
		Vec3 away = foe.position().subtract(center);
		Vec3 flat = new Vec3(away.x, 0.0, away.z);
		Vec3 dir = flat.lengthSqr() > 1.0e-6 ? flat.normalize() : new Vec3(0.0, 0.0, 1.0);
		foe.setDeltaMovement(dir.x * horizontal, vertical, dir.z * horizontal);
		foe.needsSync = true;
	}

	private static void cleanseHarmful(final LivingEntity entity) {
		List<Holder<MobEffect>> harmful = entity.getActiveEffects().stream()
			.map(MobEffectInstance::getEffect)
			.filter(effect -> effect.value().getCategory() == MobEffectCategory.HARMFUL)
			.toList();
		harmful.forEach(entity::removeEffect);
	}

	private static void clearBeneficial(final LivingEntity entity) {
		List<Holder<MobEffect>> beneficial = entity.getActiveEffects().stream()
			.map(MobEffectInstance::getEffect)
			.filter(effect -> effect.value().getCategory() == MobEffectCategory.BENEFICIAL)
			.toList();
		beneficial.forEach(entity::removeEffect);
	}

	private static void playSound(
		final ServerLevel level, final Vec3 pos, final SoundEvent sound, final float volume, final float pitch
	) {
		level.playSound(null, pos.x, pos.y, pos.z, sound, SoundSource.PLAYERS, volume, pitch);
	}
}
