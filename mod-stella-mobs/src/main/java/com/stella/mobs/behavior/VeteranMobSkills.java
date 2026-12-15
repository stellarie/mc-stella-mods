package com.stella.mobs.behavior;

import com.stella.mobs.StellaMobs;
import com.stella.mobs.scaling.ThreatState;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.Function;
import java.util.function.ToIntFunction;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.arrow.Arrow;
import net.minecraft.world.entity.projectile.hurtingprojectile.SmallFireball;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Lv. 50+ Veteran Mob Signature Skills and Lv. 80+ Mob Defensive Skills.
 * Uses a per-level watch list rather than whole-level entity sweeps.
 */
public final class VeteranMobSkills {
	public static final String RPG_MOB_LEVEL_KEY = "mod-stella-rpg:mob_level";
	public static final int OFFENSIVE_MIN_LEVEL = 50;
	public static final int DEFENSIVE_MIN_LEVEL = 80;
	public static final int OFFENSIVE_COOLDOWN_MIN = 240;
	public static final int OFFENSIVE_COOLDOWN_EXTRA = 121;
	public static final int DEFENSIVE_COOLDOWN = 500;
	public static final float DEFENSIVE_HP_THRESHOLD = 0.55F;
	public static final double SQUAD_THROTTLE_RADIUS = 12.0;
	public static final int SQUAD_THROTTLE_MAX = 2;
	public static final double LEVEL_DAMAGE_STEP = 0.035;

	private static final int DEFAULT_TELEGRAPH_TICKS = 20;
	private static final int ENDERMAN_TELEGRAPH_TICKS = 16;
	private static final int BLAZE_TELEGRAPH_TICKS = 24;
	private static final int DEFENSIVE_TELEGRAPH_TICKS = 16;
	private static final int TELEGRAPH_PARTICLE_INTERVAL = 2;
	private static final int TELEGRAPH_RING_POINTS = 12;
	private static final int IDLE_CHECK_INTERVAL = 10;

	private static final Map<ServerLevel, Map<UUID, SkillState>> TRACKED = new WeakHashMap<>();

	private enum OffensiveSkill {
		GRAVE_SLAM,
		VOLLEY_BURST,
		VOLATILE_SURGE,
		SILK_SNARE,
		VOID_AMBUSH,
		SOLAR_NOVA,
		DREAD_CLEAVE,
		BREAKER_CHARGE,
		BLIGHT_SURGE,
		GILDED_TREMOR
	}

	private enum DefensiveArchetype {
		BRUISER,
		RANGED_CASTER,
		AGILE
	}

	private static final class SkillState {
		final Mob mob;
		final OffensiveSkill offensiveSkill;
		final DefensiveArchetype defensiveArchetype;
		int offensiveCooldown;
		int defensiveCooldown;
		int idleCheckCooldown;
		int telegraphRemaining;
		int telegraphTotal;
		boolean telegraphingDefensive;
		@Nullable Vec3 lockedPos;
		@Nullable Vec3 lockedDir;

		SkillState(final Mob mob, final OffensiveSkill offensiveSkill, final DefensiveArchetype defensiveArchetype) {
			this.mob = mob;
			this.offensiveSkill = offensiveSkill;
			this.defensiveArchetype = defensiveArchetype;
			this.offensiveCooldown = 60 + mob.getRandom().nextInt(60);
			this.defensiveCooldown = 0;
			this.idleCheckCooldown = mob.getRandom().nextInt(IDLE_CHECK_INTERVAL);
		}

		boolean isTelegraphing() {
			return this.telegraphRemaining > 0;
		}
	}

	private VeteranMobSkills() {
	}

	public static void register() {
		ServerEntityEvents.ENTITY_LOAD.register(VeteranMobSkills::onEntityLoad);
		ServerEntityEvents.ENTITY_UNLOAD.register(VeteranMobSkills::onEntityUnload);
		ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
			if (entity.level() instanceof ServerLevel level) {
				remove(level, entity.getUUID());
			}
		});
		ServerTickEvents.END_LEVEL_TICK.register(VeteranMobSkills::tickLevel);
	}

	public static double damageScale(final int mobLevel) {
		return 1.0 + Math.max(0, mobLevel - OFFENSIVE_MIN_LEVEL) * LEVEL_DAMAGE_STEP;
	}

	@SuppressWarnings("unchecked")
	public static int readMobLevel(final Mob mob) {
		Object share = FabricLoader.getInstance().getObjectShare().get(RPG_MOB_LEVEL_KEY);
		if (share != null) {
			try {
				if (share instanceof ToIntFunction<?> fn) {
					int val = ((ToIntFunction<Mob>) fn).applyAsInt(mob);
					if (val > 0) {
						return val;
					}
				} else if (share instanceof Function<?, ?> fn) {
					Object res = ((Function<Mob, Object>) fn).apply(mob);
					if (res instanceof Number num && num.intValue() > 0) {
						return num.intValue();
					}
				}
			} catch (ClassCastException ignored) {
				// Fall through to ThreatState.
			}
		}
		return ThreatState.level(mob);
	}

	private static void onEntityLoad(final Entity entity, final ServerLevel level) {
		if (!(entity instanceof Mob mob)) {
			return;
		}
		if (mob.entityTags().contains(StellaMobs.NO_BEHAVIOR_TAG)
			|| mob.entityTags().contains(StellaMobs.MODEL_DRIVEN_TAG)) {
			return;
		}
		OffensiveSkill offensive = offensiveFor(mob.getType());
		DefensiveArchetype defensive = defensiveFor(mob.getType());
		if (offensive == null || defensive == null) {
			return;
		}
		TRACKED.computeIfAbsent(level, ignored -> new HashMap<>())
			.put(mob.getUUID(), new SkillState(mob, offensive, defensive));
	}

	private static void onEntityUnload(final Entity entity, final ServerLevel level) {
		remove(level, entity.getUUID());
	}

	private static void remove(final ServerLevel level, final UUID id) {
		Map<UUID, SkillState> map = TRACKED.get(level);
		if (map != null) {
			map.remove(id);
		}
	}

	private static void tickLevel(final ServerLevel level) {
		Map<UUID, SkillState> states = TRACKED.get(level);
		if (states == null || states.isEmpty()) {
			return;
		}

		for (SkillState state : java.util.List.copyOf(states.values())) {
			Mob mob = state.mob;
			if (mob.isRemoved() || !mob.isAlive() || mob.level() != level) {
				states.remove(mob.getUUID());
				continue;
			}
			tickMob(level, state, states);
		}
	}

	private static void tickMob(final ServerLevel level, final SkillState state, final Map<UUID, SkillState> allStates) {
		if (state.offensiveCooldown > 0) {
			state.offensiveCooldown--;
		}
		if (state.defensiveCooldown > 0) {
			state.defensiveCooldown--;
		}

		Mob mob = state.mob;
		if (state.isTelegraphing()) {
			tickTelegraph(level, state);
			return;
		}

		if (state.idleCheckCooldown > 0) {
			state.idleCheckCooldown--;
			return;
		}
		state.idleCheckCooldown = IDLE_CHECK_INTERVAL;

		LivingEntity target = mob.getTarget();
		if (!isValidTarget(mob, target)) {
			return;
		}

		int mobLevel = readMobLevel(mob);
		if (mobLevel < OFFENSIVE_MIN_LEVEL) {
			return;
		}

		if (mobLevel >= DEFENSIVE_MIN_LEVEL
			&& state.defensiveCooldown <= 0
			&& mob.getHealth() <= mob.getMaxHealth() * DEFENSIVE_HP_THRESHOLD) {
			startDefensiveTelegraph(level, state, target);
			return;
		}

		if (state.offensiveCooldown <= 0
			&& canStartOffensive(mob, target, state.offensiveSkill)
			&& countNearbyTelegraphing(allStates, mob) < SQUAD_THROTTLE_MAX) {
			startOffensiveTelegraph(level, state, target);
		}
	}

	private static int countNearbyTelegraphing(final Map<UUID, SkillState> allStates, final Mob self) {
		double maxDistSqr = SQUAD_THROTTLE_RADIUS * SQUAD_THROTTLE_RADIUS;
		int count = 0;
		for (SkillState other : allStates.values()) {
			if (other.mob != self && other.isTelegraphing() && other.mob.distanceToSqr(self) <= maxDistSqr) {
				count++;
			}
		}
		return count;
	}

	private static boolean canStartOffensive(final Mob mob, final LivingEntity target, final OffensiveSkill skill) {
		double distSqr = mob.distanceToSqr(target);
		return switch (skill) {
			case GRAVE_SLAM -> distSqr <= 36.0;
			case VOLLEY_BURST -> distSqr <= 324.0 && mob.hasLineOfSight(target);
			case VOLATILE_SURGE -> mob.getHealth() <= mob.getMaxHealth() * 0.5F && distSqr <= 100.0;
			case SILK_SNARE -> distSqr <= 81.0 && mob.hasLineOfSight(target);
			case VOID_AMBUSH -> distSqr <= 256.0 && distSqr >= 9.0;
			case SOLAR_NOVA -> distSqr <= 256.0;
			case DREAD_CLEAVE -> distSqr <= 30.25;
			case BREAKER_CHARGE -> distSqr <= 100.0 && distSqr >= 4.0;
			case BLIGHT_SURGE -> distSqr <= 20.25;
			case GILDED_TREMOR -> distSqr <= 64.0;
		};
	}

	private static void startOffensiveTelegraph(final ServerLevel level, final SkillState state, final LivingEntity target) {
		Mob mob = state.mob;
		int ticks = switch (state.offensiveSkill) {
			case VOID_AMBUSH -> ENDERMAN_TELEGRAPH_TICKS;
			case SOLAR_NOVA -> BLAZE_TELEGRAPH_TICKS;
			default -> DEFAULT_TELEGRAPH_TICKS;
		};
		state.telegraphingDefensive = false;
		state.telegraphTotal = ticks;
		state.telegraphRemaining = ticks;

		Vec3 toTarget = target.position().subtract(mob.position());
		Vec3 flatDir = new Vec3(toTarget.x, 0.0, toTarget.z);
		state.lockedDir = flatDir.lengthSqr() > 1.0E-4 ? flatDir.normalize() : Vec3.directionFromRotation(0.0F, mob.getYRot());

		if (state.offensiveSkill == OffensiveSkill.VOID_AMBUSH) {
			Vec3 look = target.getLookAngle();
			Vec3 flatLook = new Vec3(look.x, 0.0, look.z);
			Vec3 behindDir = flatLook.lengthSqr() > 1.0E-4 ? flatLook.normalize().scale(-2.0) : state.lockedDir.scale(2.0);
			Vec3 desired = target.position().add(behindDir);
			Vec3 safe = findSafeStandingSpot(level, mob, desired.x, (int) Math.floor(target.getY()), desired.z);
			state.lockedPos = safe != null ? safe : target.position();
		} else {
			state.lockedPos = target.position();
		}

		mob.addEffect(new MobEffectInstance(MobEffects.GLOWING, ticks + 2, 0));
		playTelegraphSound(level, mob, state.offensiveSkill);
		spawnTelegraphParticles(level, state);
	}

	private static void startDefensiveTelegraph(final ServerLevel level, final SkillState state, final LivingEntity target) {
		Mob mob = state.mob;
		state.telegraphingDefensive = true;
		state.telegraphTotal = DEFENSIVE_TELEGRAPH_TICKS;
		state.telegraphRemaining = DEFENSIVE_TELEGRAPH_TICKS;
		state.lockedPos = target.position();
		state.lockedDir = null;

		mob.addEffect(new MobEffectInstance(MobEffects.GLOWING, DEFENSIVE_TELEGRAPH_TICKS + 2, 0));
		playDefensiveTelegraphSound(level, mob, state.defensiveArchetype);
		spawnTelegraphParticles(level, state);
	}

	private static void playDefensiveTelegraphSound(final ServerLevel level, final Mob mob, final DefensiveArchetype archetype) {
		switch (archetype) {
			case BRUISER -> level.playSound(null, mob.blockPosition(), SoundEvents.ANVIL_LAND, SoundSource.HOSTILE, 0.85F, 0.8F);
			case RANGED_CASTER -> level.playSound(null, mob.blockPosition(), SoundEvents.ENDERMAN_TELEPORT, SoundSource.HOSTILE, 1.0F, 0.8F);
			case AGILE -> level.playSound(null, mob.blockPosition(), SoundEvents.SHIELD_BLOCK.value(), SoundSource.HOSTILE, 1.0F, 0.9F);
		}
	}

	private static void playTelegraphSound(final ServerLevel level, final Mob mob, final OffensiveSkill skill) {
		switch (skill) {
			case GRAVE_SLAM -> level.playSound(null, mob.blockPosition(), SoundEvents.ZOMBIE_AMBIENT, SoundSource.HOSTILE, 1.1F, 0.65F);
			case VOLLEY_BURST -> level.playSound(null, mob.blockPosition(), SoundEvents.CROSSBOW_LOADING_MIDDLE.value(), SoundSource.HOSTILE, 1.0F, 0.9F);
			case VOLATILE_SURGE -> level.playSound(null, mob.blockPosition(), SoundEvents.CREEPER_PRIMED, SoundSource.HOSTILE, 1.0F, 1.3F);
			case SILK_SNARE -> level.playSound(null, mob.blockPosition(), SoundEvents.SPIDER_AMBIENT, SoundSource.HOSTILE, 1.0F, 1.25F);
			case VOID_AMBUSH -> level.playSound(null, mob.blockPosition(), SoundEvents.ENDERMAN_TELEPORT, SoundSource.HOSTILE, 1.0F, 0.75F);
			case SOLAR_NOVA -> level.playSound(null, mob.blockPosition(), SoundEvents.BLAZE_AMBIENT, SoundSource.HOSTILE, 1.1F, 1.2F);
			case DREAD_CLEAVE -> level.playSound(null, mob.blockPosition(), SoundEvents.WITHER_SKELETON_AMBIENT, SoundSource.HOSTILE, 1.1F, 0.7F);
			case BREAKER_CHARGE -> level.playSound(null, mob.blockPosition(), SoundEvents.VINDICATOR_AMBIENT, SoundSource.HOSTILE, 1.1F, 0.8F);
			case BLIGHT_SURGE -> level.playSound(null, mob.blockPosition(), SoundEvents.WITCH_AMBIENT, SoundSource.HOSTILE, 1.1F, 0.85F);
			case GILDED_TREMOR -> level.playSound(null, mob.blockPosition(), SoundEvents.PIGLIN_BRUTE_ANGRY, SoundSource.HOSTILE, 1.1F, 0.75F);
		}
	}

	private static void tickTelegraph(final ServerLevel level, final SkillState state) {
		Mob mob = state.mob;
		state.telegraphRemaining--;

		if (state.telegraphRemaining > 0 && state.telegraphRemaining % TELEGRAPH_PARTICLE_INTERVAL == 0) {
			spawnTelegraphParticles(level, state);
		}

		if (state.telegraphRemaining <= 0) {
			if (state.telegraphingDefensive) {
				triggerDefensiveSkill(level, state, mob.getTarget());
				state.defensiveCooldown = DEFENSIVE_COOLDOWN;
				state.telegraphingDefensive = false;
			} else {
				int mobLevel = readMobLevel(mob);
				double scale = damageScale(mobLevel);
				executeOffensiveSkill(level, state, scale);
				state.offensiveCooldown = OFFENSIVE_COOLDOWN_MIN + mob.getRandom().nextInt(OFFENSIVE_COOLDOWN_EXTRA);
			}
			state.lockedPos = null;
			state.lockedDir = null;
		}
	}

	private static void spawnTelegraphParticles(final ServerLevel level, final SkillState state) {
		Mob mob = state.mob;
		Vec3 pos = mob.position();
		double progress = 1.0 - ((double) state.telegraphRemaining / Math.max(1, state.telegraphTotal));

		if (state.telegraphingDefensive) {
			ParticleOptions accent = defensiveParticleFor(state.defensiveArchetype);
			double radius = Math.max(0.45, 2.8 * (1.0 - progress * 0.72));
			spawnRing(level, accent, pos.x, pos.y + 0.15, pos.z, radius, TELEGRAPH_RING_POINTS);
			spawnRisingColumn(level, mob, accent, progress);
			return;
		}

		ParticleOptions accent = offensiveParticleFor(mob, state.offensiveSkill);
		Vec3 ringCenter = (state.offensiveSkill == OffensiveSkill.SILK_SNARE || state.offensiveSkill == OffensiveSkill.VOID_AMBUSH)
			&& state.lockedPos != null
			? state.lockedPos
			: pos;
		double maxRadius = switch (state.offensiveSkill) {
			case GRAVE_SLAM -> 3.5;
			case SILK_SNARE -> 2.5;
			case BLIGHT_SURGE -> 4.0;
			case VOID_AMBUSH -> 2.4;
			default -> 3.0;
		};
		double ringRadius = Math.max(0.45, maxRadius * (1.0 - progress * 0.72));
		spawnRing(level, accent, ringCenter.x, ringCenter.y + 0.15, ringCenter.z, ringRadius, TELEGRAPH_RING_POINTS);
		spawnRisingColumn(level, mob, accent, progress);

		if (state.offensiveSkill == OffensiveSkill.GILDED_TREMOR) {
			Vec3 dir = state.lockedDir != null ? state.lockedDir : new Vec3(0.0, 0.0, 1.0);
			for (int i = 1; i <= 6; i++) {
				Vec3 pt = pos.add(dir.scale(i));
				level.sendParticles(ParticleTypes.FLAME, pt.x, pos.y + 0.25, pt.z, 3, 0.2, 0.1, 0.2, 0.01);
			}
		}
	}

	private static ParticleOptions offensiveParticleFor(final Mob mob, final OffensiveSkill skill) {
		return switch (skill) {
			case GRAVE_SLAM -> mob.getType() == EntityTypes.DROWNED ? ParticleTypes.SPLASH : ParticleTypes.CRIT;
			case VOLLEY_BURST -> mob.getType() == EntityTypes.STRAY ? ParticleTypes.SNOWFLAKE
				: mob.getType() == EntityTypes.BOGGED ? ParticleTypes.ITEM_SLIME : ParticleTypes.CRIT;
			case VOLATILE_SURGE -> ParticleTypes.ELECTRIC_SPARK;
			case SILK_SNARE -> ParticleTypes.CLOUD;
			case VOID_AMBUSH -> ParticleTypes.REVERSE_PORTAL;
			case SOLAR_NOVA -> ParticleTypes.FLAME;
			case DREAD_CLEAVE -> ParticleTypes.SOUL_FIRE_FLAME;
			case BREAKER_CHARGE -> ParticleTypes.CRIT;
			case BLIGHT_SURGE -> ParticleTypes.WITCH;
			case GILDED_TREMOR -> ParticleTypes.FLAME;
		};
	}

	private static ParticleOptions defensiveParticleFor(final DefensiveArchetype archetype) {
		return switch (archetype) {
			case BRUISER -> ParticleTypes.TOTEM_OF_UNDYING;
			case RANGED_CASTER -> ParticleTypes.REVERSE_PORTAL;
			case AGILE -> ParticleTypes.ELECTRIC_SPARK;
		};
	}

	private static void spawnRisingColumn(
		final ServerLevel level,
		final Mob mob,
		final ParticleOptions accent,
		final double progress
	) {
		double baseY = mob.getY() + mob.getBbHeight() + 0.2;
		double span = 0.6 + progress * 2.2;
		for (int i = 0; i < 3; i++) {
			double y = baseY + (span * i) / 2.0;
			level.sendParticles(ParticleTypes.END_ROD, mob.getX(), y, mob.getZ(), 1, 0.12, 0.05, 0.12, 0.02);
			level.sendParticles(accent, mob.getX(), y, mob.getZ(), 2, 0.18, 0.08, 0.18, 0.03);
		}
	}

	private static void executeOffensiveSkill(final ServerLevel level, final SkillState state, final double scale) {
		Mob mob = state.mob;
		LivingEntity target = mob.getTarget();
		switch (state.offensiveSkill) {
			case GRAVE_SLAM -> executeGraveSlam(level, mob, scale);
			case VOLLEY_BURST -> executeVolleyBurst(level, mob, target, scale);
			case VOLATILE_SURGE -> executeVolatileSurge(level, mob, state.lockedDir);
			case SILK_SNARE -> executeSilkSnare(level, mob, state.lockedPos != null ? state.lockedPos : mob.position(), scale);
			case VOID_AMBUSH -> executeVoidAmbush(level, mob, target, state.lockedPos, scale);
			case SOLAR_NOVA -> executeSolarNova(level, mob, scale);
			case DREAD_CLEAVE -> executeDreadCleave(level, mob, state.lockedDir, scale);
			case BREAKER_CHARGE -> executeBreakerCharge(level, mob, target, state.lockedDir, scale);
			case BLIGHT_SURGE -> executeBlightSurge(level, mob, scale);
			case GILDED_TREMOR -> executeGildedTremor(level, mob, state.lockedDir, scale);
		}
	}

	private static void executeGraveSlam(final ServerLevel level, final Mob mob, final double scale) {
		Vec3 center = mob.position();
		float damage = (float) (5.0 * scale);
		boolean isHusk = mob.getType() == EntityTypes.HUSK;
		boolean isDrowned = mob.getType() == EntityTypes.DROWNED;

		level.playSound(null, mob.blockPosition(), SoundEvents.GENERIC_EXPLODE.value(), SoundSource.HOSTILE, 0.85F, 0.75F);
		spawnRing(level, isDrowned ? ParticleTypes.SPLASH : ParticleTypes.EXPLOSION, center.x, center.y + 0.25, center.z, 3.5, 18);

		for (LivingEntity victim : collectTargets(level, mob, center, 3.5, 2.0)) {
			victim.hurtServer(level, mob.damageSources().mobAttack(mob), damage);
			victim.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 60, 1));
			if (isHusk) {
				victim.addEffect(new MobEffectInstance(MobEffects.HUNGER, 80, 1));
			}
			if (isDrowned) {
				Vec3 pull = center.subtract(victim.position());
				Vec3 flat = new Vec3(pull.x, 0.0, pull.z);
				if (flat.lengthSqr() > 1.0E-4) {
					Vec3 vel = flat.normalize().scale(0.45);
					victim.setDeltaMovement(victim.getDeltaMovement().add(vel.x, 0.12, vel.z));
					victim.needsSync = true;
				}
			}
		}
	}

	private static void executeVolleyBurst(final ServerLevel level, final Mob mob, final @Nullable LivingEntity target, final double scale) {
		if (!isValidTarget(mob, target)) {
			return;
		}
		Vec3 origin = new Vec3(mob.getX(), mob.getEyeY() - 0.1, mob.getZ());
		Vec3 baseAim = target.getEyePosition().subtract(origin);
		if (baseAim.lengthSqr() < 1.0E-4) {
			return;
		}

		boolean isStray = mob.getType() == EntityTypes.STRAY;
		boolean isBogged = mob.getType() == EntityTypes.BOGGED;
		double[] angles = { -0.21, 0.0, 0.21 };
		for (double angle : angles) {
			Vec3 rotated = rotateY(baseAim, angle).normalize();
			ItemStack arrowStack = new ItemStack(Items.ARROW);
			Arrow arrow = new Arrow(level, mob, arrowStack, null);
			arrow.setBaseDamage(2.5 * scale);
			if (isStray) {
				arrow.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 80, 1));
			} else if (isBogged) {
				arrow.addEffect(new MobEffectInstance(MobEffects.POISON, 60, 0));
			}
			Projectile.spawnProjectileUsingShoot(arrow, level, arrowStack, rotated.x, rotated.y + 0.06, rotated.z, 1.65F, 1.5F);
		}
		level.playSound(null, mob.blockPosition(), SoundEvents.SKELETON_SHOOT, SoundSource.HOSTILE, 1.0F, 0.9F);

		if (isBogged) {
			Vec3 puff = target.position();
			level.sendParticles(ParticleTypes.ITEM_SLIME, puff.x, puff.y + 0.6, puff.z, 18, 1.1, 0.4, 1.1, 0.04);
			for (LivingEntity victim : collectTargets(level, mob, puff, 2.5, 2.0)) {
				victim.addEffect(new MobEffectInstance(MobEffects.POISON, 60, 0));
			}
		}
	}

	private static void executeVolatileSurge(final ServerLevel level, final Mob mob, final @Nullable Vec3 lockedDir) {
		Vec3 dir = lockedDir != null ? lockedDir : Vec3.directionFromRotation(0.0F, mob.getYRot());
		mob.setDeltaMovement(dir.x * 1.15, 0.22, dir.z * 1.15);
		mob.needsSync = true;
		mob.addEffect(new MobEffectInstance(MobEffects.SPEED, 80, 1));
		level.sendParticles(ParticleTypes.ELECTRIC_SPARK, mob.getX(), mob.getY() + 0.8, mob.getZ(), 24, 0.6, 0.6, 0.6, 0.12);
		level.playSound(null, mob.blockPosition(), SoundEvents.FIREWORK_ROCKET_LAUNCH, SoundSource.HOSTILE, 0.9F, 1.3F);
	}

	private static void executeSilkSnare(final ServerLevel level, final Mob mob, final Vec3 center, final double scale) {
		float damage = (float) (3.5 * scale);
		level.sendParticles(ParticleTypes.CLOUD, center.x, center.y + 0.3, center.z, 24, 1.2, 0.3, 1.2, 0.03);
		level.playSound(null, BlockPos.containing(center), SoundEvents.COBWEB_PLACE, SoundSource.HOSTILE, 1.1F, 0.85F);
		for (LivingEntity victim : collectTargets(level, mob, center, 2.5, 2.0)) {
			victim.hurtServer(level, mob.damageSources().mobAttack(mob), damage);
			victim.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 50, 3));
		}
	}

	private static void executeVoidAmbush(
		final ServerLevel level,
		final Mob mob,
		final @Nullable LivingEntity target,
		final @Nullable Vec3 riftPos,
		final double scale
	) {
		Vec3 dest = riftPos != null ? riftPos : mob.position();
		level.sendParticles(ParticleTypes.PORTAL, mob.getX(), mob.getY() + 1.0, mob.getZ(), 18, 0.4, 0.8, 0.4, 0.05);
		mob.teleportTo(dest.x, dest.y, dest.z);
		level.sendParticles(ParticleTypes.REVERSE_PORTAL, dest.x, dest.y + 1.0, dest.z, 22, 0.4, 0.8, 0.4, 0.06);
		level.playSound(null, mob.blockPosition(), SoundEvents.ENDERMAN_TELEPORT, SoundSource.HOSTILE, 1.1F, 1.0F);

		if (isValidTarget(mob, target) && mob.distanceToSqr(target) <= 12.25) {
			float damage = (float) (6.5 * scale);
			target.hurtServer(level, mob.damageSources().mobAttack(mob), damage);
			level.sendParticles(ParticleTypes.SWEEP_ATTACK, target.getX(), target.getY() + 1.0, target.getZ(), 4, 0.3, 0.2, 0.3, 0.0);
		}
	}

	private static void executeSolarNova(final ServerLevel level, final Mob mob, final double scale) {
		level.playSound(null, mob.blockPosition(), SoundEvents.BLAZE_SHOOT, SoundSource.HOSTILE, 1.2F, 0.85F);
		for (int i = 0; i < 6; i++) {
			double angle = (Math.PI * 2.0 * i) / 6.0;
			Vec3 dir = new Vec3(Math.cos(angle), -0.05, Math.sin(angle));
			SmallFireball ball = new SmallFireball(level, mob, dir);
			ball.setPos(mob.getX(), mob.getY(0.5) + 0.3, mob.getZ());
			level.addFreshEntity(ball);
		}
		float damage = (float) (4.0 * scale);
		for (LivingEntity victim : collectTargets(level, mob, mob.position(), 3.5, 2.5)) {
			victim.hurtServer(level, mob.damageSources().mobAttack(mob), damage);
			victim.igniteForSeconds(3.0F);
		}
	}

	private static void executeDreadCleave(final ServerLevel level, final Mob mob, final @Nullable Vec3 lockedDir, final double scale) {
		Vec3 dir = lockedDir != null ? lockedDir : Vec3.directionFromRotation(0.0F, mob.getYRot());
		Vec3 origin = mob.position();
		float damage = (float) (6.0 * scale);

		level.playSound(null, mob.blockPosition(), SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.HOSTILE, 1.2F, 0.65F);
		Vec3 sweepPos = origin.add(dir.scale(2.0));
		level.sendParticles(ParticleTypes.SWEEP_ATTACK, sweepPos.x, origin.y + 1.1, sweepPos.z, 5, 0.7, 0.2, 0.7, 0.0);
		level.sendParticles(ParticleTypes.SMOKE, sweepPos.x, origin.y + 1.0, sweepPos.z, 16, 0.8, 0.4, 0.8, 0.04);

		for (LivingEntity victim : collectTargets(level, mob, origin, 4.5, 2.0)) {
			Vec3 toVictim = victim.position().subtract(origin);
			Vec3 flat = new Vec3(toVictim.x, 0.0, toVictim.z);
			if (flat.lengthSqr() > 1.0E-4 && flat.normalize().dot(dir) < 0.35) {
				continue;
			}
			if (victim instanceof ServerPlayer player && player.isBlocking()) {
				player.getCooldowns().addCooldown(player.getUseItem(), 60);
				player.stopUsingItem();
				level.playSound(null, player.blockPosition(), SoundEvents.SHIELD_BREAK.value(), SoundSource.HOSTILE, 1.0F, 0.9F);
			}
			victim.hurtServer(level, mob.damageSources().mobAttack(mob), damage);
			victim.addEffect(new MobEffectInstance(MobEffects.WITHER, 80, 1));
		}
	}

	private static void executeBreakerCharge(
		final ServerLevel level,
		final Mob mob,
		final @Nullable LivingEntity target,
		final @Nullable Vec3 lockedDir,
		final double scale
	) {
		Vec3 dir = lockedDir != null ? lockedDir : Vec3.directionFromRotation(0.0F, mob.getYRot());
		mob.setDeltaMovement(dir.x * 1.35, 0.2, dir.z * 1.35);
		mob.needsSync = true;
		level.playSound(null, mob.blockPosition(), SoundEvents.RAVAGER_ATTACK, SoundSource.HOSTILE, 0.9F, 1.1F);

		if (mob.getType() == EntityTypes.VINDICATOR) {
			float damage = (float) (6.0 * scale);
			Vec3 strikeCenter = mob.position().add(dir.scale(2.0));
			level.sendParticles(ParticleTypes.SWEEP_ATTACK, strikeCenter.x, mob.getY() + 1.0, strikeCenter.z, 4, 0.5, 0.2, 0.5, 0.0);
			for (LivingEntity victim : collectTargets(level, mob, strikeCenter, 3.5, 2.0)) {
				victim.hurtServer(level, mob.damageSources().mobAttack(mob), damage);
			}
		} else if (isValidTarget(mob, target)) {
			Vec3 origin = new Vec3(mob.getX(), mob.getEyeY() - 0.1, mob.getZ());
			Vec3 aim = target.getEyePosition().subtract(origin).normalize();
			ItemStack arrowStack = new ItemStack(Items.ARROW);
			Arrow arrow = new Arrow(level, mob, arrowStack, null);
			arrow.setBaseDamage(4.0 * scale);
			arrow.setCritArrow(true);
			Projectile.spawnProjectileUsingShoot(arrow, level, arrowStack, aim.x, aim.y + 0.04, aim.z, 2.0F, 0.5F);
			level.playSound(null, mob.blockPosition(), SoundEvents.CROSSBOW_SHOOT, SoundSource.HOSTILE, 1.0F, 1.0F);
		}
	}

	private static void executeBlightSurge(final ServerLevel level, final Mob mob, final double scale) {
		Vec3 center = mob.position();
		float damage = (float) (4.5 * scale);
		level.playSound(null, mob.blockPosition(), SoundEvents.SPLASH_POTION_BREAK, SoundSource.HOSTILE, 1.1F, 0.8F);
		spawnRing(level, ParticleTypes.WITCH, center.x, center.y + 0.6, center.z, 4.0, 22);

		for (LivingEntity victim : collectTargets(level, mob, center, 4.0, 2.0)) {
			victim.hurtServer(level, mob.damageSources().magic(), damage);
			victim.addEffect(new MobEffectInstance(MobEffects.POISON, 60, 0));
			Vec3 away = victim.position().subtract(center);
			Vec3 flat = new Vec3(away.x, 0.0, away.z);
			if (flat.lengthSqr() > 1.0E-4) {
				Vec3 push = flat.normalize().scale(0.85);
				victim.setDeltaMovement(victim.getDeltaMovement().add(push.x, 0.3, push.z));
				victim.needsSync = true;
			}
		}
	}

	private static void executeGildedTremor(final ServerLevel level, final Mob mob, final @Nullable Vec3 lockedDir, final double scale) {
		Vec3 dir = lockedDir != null ? lockedDir : Vec3.directionFromRotation(0.0F, mob.getYRot());
		Vec3 origin = mob.position();
		float damage = (float) (5.5 * scale);
		Set<LivingEntity> hit = new LinkedHashSet<>();

		level.playSound(null, mob.blockPosition(), SoundEvents.GENERIC_EXPLODE.value(), SoundSource.HOSTILE, 0.9F, 0.7F);
		for (int i = 1; i <= 6; i++) {
			Vec3 pt = origin.add(dir.scale(i));
			level.sendParticles(ParticleTypes.EXPLOSION, pt.x, origin.y + 0.3, pt.z, 1, 0.1, 0.1, 0.1, 0.0);
			level.sendParticles(ParticleTypes.FLAME, pt.x, origin.y + 0.25, pt.z, 6, 0.35, 0.15, 0.35, 0.03);
			hit.addAll(collectTargets(level, mob, pt, 1.6, 2.0));
		}

		for (LivingEntity victim : hit) {
			victim.hurtServer(level, mob.damageSources().mobAttack(mob), damage);
			victim.setDeltaMovement(victim.getDeltaMovement().add(0.0, 0.35, 0.0));
			victim.needsSync = true;
		}
	}

	private static void triggerDefensiveSkill(final ServerLevel level, final SkillState state, final @Nullable LivingEntity target) {
		Mob mob = state.mob;
		mob.addEffect(new MobEffectInstance(MobEffects.GLOWING, 40, 0));

		switch (state.defensiveArchetype) {
			case BRUISER -> {
				mob.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, 80, 1));
				mob.addEffect(new MobEffectInstance(MobEffects.ABSORPTION, 80, 1));
				level.sendParticles(ParticleTypes.TOTEM_OF_UNDYING, mob.getX(), mob.getY() + 1.0, mob.getZ(), 18, 0.5, 0.7, 0.5, 0.08);
				level.playSound(null, mob.blockPosition(), SoundEvents.ANVIL_LAND, SoundSource.HOSTILE, 0.65F, 1.35F);
			}
			case RANGED_CASTER -> {
				mob.addEffect(new MobEffectInstance(MobEffects.ABSORPTION, 60, 1));
				Vec3 threatPos = target != null ? target.position() : state.lockedPos;
				Vec3 away = threatPos != null ? mob.position().subtract(threatPos) : Vec3.ZERO;
				Vec3 flat = new Vec3(away.x, 0.0, away.z);
				Vec3 dir = flat.lengthSqr() > 1.0E-4 ? flat.normalize() : Vec3.directionFromRotation(0.0F, mob.getYRot()).scale(-1.0);
				Vec3 desired = mob.position().add(dir.scale(5.0));
				Vec3 safe = findSafeStandingSpot(level, mob, desired.x, mob.getBlockY(), desired.z);
				level.sendParticles(ParticleTypes.REVERSE_PORTAL, mob.getX(), mob.getY() + 1.0, mob.getZ(), 20, 0.4, 0.7, 0.4, 0.05);
				if (safe != null) {
					mob.teleportTo(safe.x, safe.y, safe.z);
					level.sendParticles(ParticleTypes.REVERSE_PORTAL, safe.x, safe.y + 1.0, safe.z, 20, 0.4, 0.7, 0.4, 0.05);
				} else {
					mob.setDeltaMovement(dir.x * 1.05, 0.35, dir.z * 1.05);
					mob.needsSync = true;
				}
				level.playSound(null, mob.blockPosition(), SoundEvents.ENDERMAN_TELEPORT, SoundSource.HOSTILE, 1.0F, 1.25F);
			}
			case AGILE -> {
				mob.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, 60, 1));
				mob.addEffect(new MobEffectInstance(MobEffects.SPEED, 60, 1));
				level.sendParticles(ParticleTypes.ELECTRIC_SPARK, mob.getX(), mob.getY() + 0.8, mob.getZ(), 20, 0.5, 0.6, 0.5, 0.1);
				level.playSound(null, mob.blockPosition(), SoundEvents.SHIELD_BLOCK.value(), SoundSource.HOSTILE, 0.9F, 1.35F);
			}
		}
	}

	private static @Nullable OffensiveSkill offensiveFor(final EntityType<?> type) {
		if (type == EntityTypes.ZOMBIE || type == EntityTypes.HUSK || type == EntityTypes.DROWNED) {
			return OffensiveSkill.GRAVE_SLAM;
		}
		if (type == EntityTypes.SKELETON || type == EntityTypes.STRAY || type == EntityTypes.BOGGED) {
			return OffensiveSkill.VOLLEY_BURST;
		}
		if (type == EntityTypes.CREEPER) {
			return OffensiveSkill.VOLATILE_SURGE;
		}
		if (type == EntityTypes.SPIDER || type == EntityTypes.CAVE_SPIDER) {
			return OffensiveSkill.SILK_SNARE;
		}
		if (type == EntityTypes.ENDERMAN) {
			return OffensiveSkill.VOID_AMBUSH;
		}
		if (type == EntityTypes.BLAZE) {
			return OffensiveSkill.SOLAR_NOVA;
		}
		if (type == EntityTypes.WITHER_SKELETON) {
			return OffensiveSkill.DREAD_CLEAVE;
		}
		if (type == EntityTypes.PILLAGER || type == EntityTypes.VINDICATOR) {
			return OffensiveSkill.BREAKER_CHARGE;
		}
		if (type == EntityTypes.WITCH) {
			return OffensiveSkill.BLIGHT_SURGE;
		}
		if (type == EntityTypes.PIGLIN || type == EntityTypes.PIGLIN_BRUTE) {
			return OffensiveSkill.GILDED_TREMOR;
		}
		return null;
	}

	private static @Nullable DefensiveArchetype defensiveFor(final EntityType<?> type) {
		if (type == EntityTypes.ZOMBIE || type == EntityTypes.HUSK || type == EntityTypes.DROWNED
			|| type == EntityTypes.WITHER_SKELETON || type == EntityTypes.PIGLIN
			|| type == EntityTypes.PIGLIN_BRUTE || type == EntityTypes.VINDICATOR) {
			return DefensiveArchetype.BRUISER;
		}
		if (type == EntityTypes.SKELETON || type == EntityTypes.STRAY || type == EntityTypes.BOGGED
			|| type == EntityTypes.PILLAGER || type == EntityTypes.WITCH || type == EntityTypes.BLAZE) {
			return DefensiveArchetype.RANGED_CASTER;
		}
		if (type == EntityTypes.SPIDER || type == EntityTypes.CAVE_SPIDER
			|| type == EntityTypes.ENDERMAN || type == EntityTypes.CREEPER) {
			return DefensiveArchetype.AGILE;
		}
		return null;
	}

	private static boolean isValidTarget(final Mob attacker, final @Nullable LivingEntity target) {
		if (target == null || target == attacker || !target.isAlive() || target.isRemoved()) {
			return false;
		}
		if (target.level() != attacker.level() || !target.isAttackable()) {
			return false;
		}
		if (target instanceof ServerPlayer player && (player.isSpectator() || player.isCreative())) {
			return false;
		}
		return true;
	}

	private static Set<LivingEntity> collectTargets(
		final ServerLevel level,
		final Mob attacker,
		final Vec3 center,
		final double radius,
		final double verticalTolerance
	) {
		Set<LivingEntity> targets = new LinkedHashSet<>();
		double radiusSqr = radius * radius;
		AABB box = new AABB(
			center.x - radius, center.y - verticalTolerance, center.z - radius,
			center.x + radius, center.y + verticalTolerance, center.z + radius
		);
		for (LivingEntity entity : level.getEntitiesOfClass(LivingEntity.class, box, e -> isValidTarget(attacker, e))) {
			if (entity.distanceToSqr(center) <= radiusSqr) {
				targets.add(entity);
			}
		}
		for (ServerPlayer player : level.players()) {
			if (isValidTarget(attacker, player)
				&& Math.abs(player.getY() - center.y) <= verticalTolerance
				&& player.distanceToSqr(center) <= radiusSqr) {
				targets.add(player);
			}
		}
		return targets;
	}

	private static void spawnRing(
		final ServerLevel level,
		final ParticleOptions particle,
		final double cx,
		final double cy,
		final double cz,
		final double radius,
		final int points
	) {
		for (int i = 0; i < points; i++) {
			double angle = (Math.PI * 2.0 * i) / points;
			double px = cx + Math.cos(angle) * radius;
			double pz = cz + Math.sin(angle) * radius;
			level.sendParticles(particle, px, cy, pz, 1, 0.05, 0.05, 0.05, 0.01);
		}
	}

	private static Vec3 rotateY(final Vec3 v, final double radians) {
		double cos = Math.cos(radians);
		double sin = Math.sin(radians);
		return new Vec3(v.x * cos - v.z * sin, v.y, v.x * sin + v.z * cos);
	}

	private static @Nullable Vec3 findSafeStandingSpot(
		final ServerLevel level,
		final Mob mob,
		final double x,
		final int y,
		final double z
	) {
		for (int dy = 2; dy >= -2; dy--) {
			BlockPos feet = BlockPos.containing(x, y + dy, z);
			if (!level.getBlockState(feet.below()).isFaceSturdy(level, feet.below(), Direction.UP)) {
				continue;
			}
			Vec3 at = Vec3.atBottomCenterOf(feet);
			AABB box = mob.getDimensions(mob.getPose()).makeBoundingBox(at);
			if (level.noCollision(mob, box) && !level.containsAnyLiquid(box)) {
				return at;
			}
		}
		return null;
	}
}
