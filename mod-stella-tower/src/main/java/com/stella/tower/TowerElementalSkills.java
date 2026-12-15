package com.stella.tower;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemCooldowns;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Custom elemental offensive and defensive skills for Tower mobs.
 * <p>
 * Tracks eligible Tower mobs per level via {@code ENTITY_LOAD}/{@code ENTITY_UNLOAD}/{@code AFTER_DEATH}
 * without whole-level entity sweeps. Each {@link TowerElement} maps to one of five elemental skill
 * families (Fire, Ice, Lightning, Earth, Shadow).
 */
public final class TowerElementalSkills {
	public static final int OFFENSIVE_MIN_COOLDOWN_TICKS = 280; // 14s
	public static final int OFFENSIVE_MAX_COOLDOWN_TICKS = 400; // 20s
	public static final int OFFENSIVE_TELEGRAPH_TICKS = 20;     // 1s
	public static final int DEFENSIVE_COOLDOWN_TICKS = 500;     // 25s
	public static final int DEFENSIVE_TELEGRAPH_TICKS = 20;     // 1s
	public static final double DEFENSIVE_HP_THRESHOLD = 0.5;
	public static final int SELF_BUFF_MIN_LEVEL = 100;
	public static final int SELF_BUFF_COOLDOWN_TICKS = 600;     // 30s
	public static final int SELF_BUFF_TELEGRAPH_TICKS = 20;     // 1s
	public static final int SELF_BUFF_DURATION_TICKS = 160;     // 8s
	public static final double SQUAD_THROTTLE_RADIUS = 12.0;
	public static final int SQUAD_THROTTLE_MAX = 2;
	public static final double SKILL_RANGE = 14.0;

	private static final int TELEGRAPH_PULSE_INTERVAL = 2;
	private static final int SQUAD_RETRY_DELAY = 10;

	private static final int FIRE_HAZARD_TICKS = 60;            // 3s
	private static final double FIRE_HAZARD_RADIUS = 2.5;
	private static final int FIRE_ARMOR_SHRED_TICKS = 120;      // 6s
	private static final double FIRE_ARMOR_SHRED_AMOUNT = -0.20;
	private static final int FIRE_ATK_BUFF_TICKS = 100;         // 5s
	private static final double FIRE_ATK_BUFF_AMOUNT = 0.30;
	private static final int CINDER_COUNTER_TICKS = 80;         // 4s
	private static final float CINDER_COUNTER_REDUCTION = 0.30F;
	private static final double CINDER_COUNTER_RANGE = 3.0;

	private static final int CRYO_ROOT_TICKS = 30;              // 1.5s
	private static final int CRYO_SLOWNESS_TICKS = 80;          // 4s
	private static final int ICE_OFFENSIVE_BUFF_TICKS = 100;    // 5s
	private static final double ICE_OFFENSIVE_SPEED_AMOUNT = 0.20;
	private static final double ICE_OFFENSIVE_ARMOR_AMOUNT = 6.0;
	private static final int GLACIAL_SHELL_MAX_TICKS = 200;     // 10s
	private static final float GLACIAL_SHELL_RATIO = 0.25F;
	private static final double GLACIAL_WAVE_RADIUS = 4.0;

	private static final double VOLTAIC_CHAIN_RADIUS = 6.0;
	private static final int VOLTAIC_CHAIN_MAX = 3;
	private static final int VOLTAIC_COOLDOWN_ADD_TICKS = 30;   // 1.5s
	private static final int LIGHTNING_SPEED_BUFF_TICKS = 100;  // 5s
	private static final double LIGHTNING_SPEED_BUFF_AMOUNT = 0.35;
	private static final double STORM_BLINK_DISTANCE = 6.0;
	private static final int STATIC_HAZARD_TICKS = 80;          // 4s
	private static final double STATIC_HAZARD_RADIUS = 2.5;

	private static final int EARTH_ARMOR_SHRED_TICKS = 100;     // 5s
	private static final double EARTH_ARMOR_SHRED_AMOUNT = -0.25;
	private static final int EARTH_KB_BUFF_TICKS = 80;          // 4s
	private static final int MONOLITH_STANCE_TICKS = 80;        // 4s
	private static final float MONOLITH_STANCE_REDUCTION = 0.50F;

	private static final int ABYSSAL_HEX_TICKS = 100;           // 5s
	private static final double ABYSSAL_HEX_DAMAGE_REDUCTION = -0.20;
	private static final float ABYSSAL_HEX_HEAL_RATIO = 0.12F;
	private static final int ECLIPSE_DODGE_CHARGES = 2;
	private static final int ECLIPSE_PHASE_MAX_TICKS = 120;     // 6s

	private static final double FIRE_BUFF_DAMAGE = 0.35;
	private static final double FIRE_BUFF_SPEED = 0.20;
	private static final double ICE_BUFF_ARMOR = 8.0;
	private static final double ICE_BUFF_TOUGHNESS = 6.0;
	private static final double LIGHTNING_BUFF_SPEED = 0.35;
	private static final double LIGHTNING_BUFF_DAMAGE = 0.25;
	private static final float EARTH_BUFF_HEAL_RATIO = 0.05F;
	private static final double EARTH_BUFF_DAMAGE = 0.25;
	private static final double EARTH_BUFF_KB_RESIST = 1.0;
	private static final double SHADOW_BUFF_DAMAGE = 0.30;
	private static final float SHADOW_BUFF_LIFESTEAL = 0.25F;

	private static final Identifier ARMOR_SHRED_ID = StellaTower.id("elemental_armor_shred");
	private static final Identifier ABYSSAL_HEX_ID = StellaTower.id("abyssal_hex_damage_down");
	private static final Identifier OFFENSIVE_BUFF_DAMAGE_ID = StellaTower.id("elemental_offensive_buff_damage");
	private static final Identifier OFFENSIVE_BUFF_SPEED_ID = StellaTower.id("elemental_offensive_buff_speed");
	private static final Identifier OFFENSIVE_BUFF_ARMOR_ID = StellaTower.id("elemental_offensive_buff_armor");
	private static final Identifier OFFENSIVE_BUFF_KB_ID = StellaTower.id("elemental_offensive_buff_knockback");
	private static final Identifier MONOLITH_KB_ID = StellaTower.id("monolith_knockback_immunity");
	private static final Identifier SELF_BUFF_DAMAGE_ID = StellaTower.id("elemental_self_buff_damage");
	private static final Identifier SELF_BUFF_SPEED_ID = StellaTower.id("elemental_self_buff_speed");
	private static final Identifier SELF_BUFF_ARMOR_ID = StellaTower.id("elemental_self_buff_armor");
	private static final Identifier SELF_BUFF_TOUGHNESS_ID = StellaTower.id("elemental_self_buff_toughness");
	private static final Identifier SELF_BUFF_KB_ID = StellaTower.id("elemental_self_buff_knockback");

	/** The five elemental skill families covering all {@link TowerElement} values. */
	public enum SkillFamily {
		FIRE,
		ICE,
		LIGHTNING,
		EARTH,
		SHADOW
	}

	private enum HazardKind {
		MAGMA,
		STATIC
	}

	private static final class MobSkillState {
		final UUID mobId;
		final SkillFamily family;
		final int mobLevel;
		int offensiveCooldown;
		int defensiveCooldown;
		int defensiveTelegraphTicks;
		int selfBuffCooldown;
		int selfBuffTelegraphTicks;
		int selfBuffTicks;
		int offensiveBuffTicks;
		int telegraphTicks;
		@Nullable UUID telegraphTarget;
		@Nullable Vec3 lockedPos;

		// Defensive buff states
		int cinderCounterTicks;
		float glacialBarrier;
		int glacialBarrierTicks;
		int monolithStanceTicks;
		int eclipseDodges;
		int eclipsePhaseTicks;

		MobSkillState(final UUID mobId, final SkillFamily family, final int mobLevel, final RandomSource random) {
			this.mobId = mobId;
			this.family = family;
			this.mobLevel = mobLevel;
			this.offensiveCooldown = 60 + random.nextInt(81);
			this.defensiveCooldown = 40;
			this.selfBuffCooldown = 80 + random.nextInt(61);
		}
	}

	private static final class GroundHazard {
		final UUID ownerId;
		final HazardKind kind;
		final Vec3 center;
		final double radius;
		int remainingTicks;

		GroundHazard(final UUID ownerId, final HazardKind kind, final Vec3 center, final double radius, final int ticks) {
			this.ownerId = ownerId;
			this.kind = kind;
			this.center = center;
			this.radius = radius;
			this.remainingTicks = ticks;
		}
	}

	private static final Map<ResourceKey<Level>, Map<UUID, MobSkillState>> WATCHED = new ConcurrentHashMap<>();
	private static final Map<ResourceKey<Level>, List<GroundHazard>> HAZARDS = new ConcurrentHashMap<>();
	private static final Map<UUID, Integer> ROOTED_TARGETS = new ConcurrentHashMap<>();
	private static final Map<UUID, Integer> ARMOR_SHREDS = new ConcurrentHashMap<>();
	private static final Map<UUID, Integer> ABYSSAL_HEXES = new ConcurrentHashMap<>();
	private static final Set<UUID> DAMAGE_REENTRY_GUARD = ConcurrentHashMap.newKeySet();

	private static boolean registered;

	private TowerElementalSkills() {
	}

	public static void register() {
		if (registered) {
			return;
		}
		registered = true;
		ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> trackIfEligible(entity, level));
		ServerEntityEvents.ENTITY_UNLOAD.register((entity, level) -> untrack(entity, level));
		ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
			if (entity.level() instanceof ServerLevel level) {
				untrack(entity, level);
			}
			ROOTED_TARGETS.remove(entity.getUUID());
			removeArmorShred(entity);
			removeAbyssalHex(entity);
		});
		ServerLivingEntityEvents.ALLOW_DAMAGE.register(TowerElementalSkills::allowDamage);
		ServerLivingEntityEvents.AFTER_DAMAGE.register(TowerElementalSkills::afterDamage);
		ServerTickEvents.END_SERVER_TICK.register(TowerElementalSkills::tick);
		ServerLifecycleEvents.SERVER_STOPPING.register(server -> clearAll());
	}

	/** Maps every {@link TowerElement} cleanly to one of the five skill families. */
	public static SkillFamily familyOf(final TowerElement element) {
		return switch (element) {
			case FIRE -> SkillFamily.FIRE;
			case ICE, WATER -> SkillFamily.ICE;
			case LIGHTNING, WIND -> SkillFamily.LIGHTNING;
			case HOLY -> SkillFamily.EARTH;
			case VOID, DARK -> SkillFamily.SHADOW;
		};
	}

	/** Registers a Tower mob in the per-level watch list if it carries a {@link TowerMobs.State}. */
	public static boolean trackIfEligible(final Entity entity, final ServerLevel level) {
		if (!(entity instanceof Mob mob) || !mob.isAlive()) {
			return false;
		}
		TowerMobs.State towerState = TowerMobs.stateOf(mob);
		if (towerState == null) {
			return false;
		}
		Map<UUID, MobSkillState> levelMap = WATCHED.computeIfAbsent(level.dimension(), key -> new ConcurrentHashMap<>());
		int mobLevel = TowerMobs.levelOf(towerState.floor());
		levelMap.computeIfAbsent(mob.getUUID(), id -> new MobSkillState(id, familyOf(towerState.element()), mobLevel, mob.getRandom()));
		return true;
	}

	public static void untrack(final Entity entity, final ServerLevel level) {
		Map<UUID, MobSkillState> levelMap = WATCHED.get(level.dimension());
		if (levelMap != null) {
			levelMap.remove(entity.getUUID());
		}
		if (entity instanceof LivingEntity living) {
			removeMonolithKnockback(living);
			removeSelfBuffModifiers(living);
			removeOffensiveBuffModifiers(living);
		}
	}

	private static void clearAll() {
		WATCHED.clear();
		HAZARDS.clear();
		ROOTED_TARGETS.clear();
		ARMOR_SHREDS.clear();
		ABYSSAL_HEXES.clear();
		DAMAGE_REENTRY_GUARD.clear();
	}

	private static void tick(final MinecraftServer server) {
		for (ServerLevel level : server.getAllLevels()) {
			tickLevelMobs(level);
			tickLevelHazards(level);
		}
		tickRootedTargets(server);
		tickArmorShreds(server);
		tickAbyssalHexes(server);
	}

	private static void tickLevelMobs(final ServerLevel level) {
		Map<UUID, MobSkillState> levelMap = WATCHED.get(level.dimension());
		if (levelMap == null || levelMap.isEmpty()) {
			return;
		}
		List<UUID> stale = null;
		for (MobSkillState state : List.copyOf(levelMap.values())) {
			Entity entity = level.getEntity(state.mobId);
			if (!(entity instanceof Mob mob) || !mob.isAlive() || mob.isRemoved()) {
				if (stale == null) {
					stale = new ArrayList<>();
				}
				stale.add(state.mobId);
				continue;
			}
			tickMobState(level, mob, state, levelMap);
		}
		if (stale != null) {
			for (UUID id : stale) {
				levelMap.remove(id);
			}
		}
	}

	private static void tickMobState(final ServerLevel level, final Mob mob, final MobSkillState state,
			final Map<UUID, MobSkillState> levelMap) {
		// Tick active defensive buffs
		if (state.cinderCounterTicks > 0) {
			state.cinderCounterTicks--;
			if (state.cinderCounterTicks % 6 == 0) {
				level.sendParticles(ParticleTypes.FLAME, mob.getX(), mob.getY() + mob.getBbHeight() * 0.5, mob.getZ(),
					4, 0.4, 0.4, 0.4, 0.02);
			}
		}
		if (state.glacialBarrierTicks > 0) {
			state.glacialBarrierTicks--;
			if (state.glacialBarrierTicks == 0) {
				state.glacialBarrier = 0.0F;
			} else if (state.glacialBarrier > 0.0F && state.glacialBarrierTicks % 6 == 0) {
				level.sendParticles(ParticleTypes.SNOWFLAKE, mob.getX(), mob.getY() + mob.getBbHeight() * 0.5, mob.getZ(),
					4, 0.45, 0.45, 0.45, 0.01);
			}
		}
		if (state.monolithStanceTicks > 0) {
			state.monolithStanceTicks--;
			if (state.monolithStanceTicks == 0) {
				removeMonolithKnockback(mob);
			} else if (state.monolithStanceTicks % 6 == 0) {
				level.sendParticles(ParticleTypes.CRIT, mob.getX(), mob.getY() + mob.getBbHeight() * 0.5, mob.getZ(),
					4, 0.4, 0.4, 0.4, 0.02);
			}
		}
		if (state.eclipsePhaseTicks > 0) {
			state.eclipsePhaseTicks--;
			if (state.eclipsePhaseTicks == 0) {
				state.eclipseDodges = 0;
			} else if (state.eclipseDodges > 0 && state.eclipsePhaseTicks % 5 == 0) {
				level.sendParticles(ParticleTypes.PORTAL, mob.getX(), mob.getY() + mob.getBbHeight() * 0.5, mob.getZ(),
					5, 0.4, 0.5, 0.4, 0.04);
			}
		}

		// Tick active Lv. 100+ Elemental Self-Buff
		if (state.selfBuffTicks > 0) {
			state.selfBuffTicks--;
			if (state.selfBuffTicks == 0) {
				removeSelfBuffModifiers(mob);
			} else if (state.selfBuffTicks % 5 == 0) {
				emitSelfBuffAura(level, mob, state.family);
			}
		}

		// Tick active offensive skill self-buff
		if (state.offensiveBuffTicks > 0) {
			state.offensiveBuffTicks--;
			if (state.offensiveBuffTicks == 0) {
				removeOffensiveBuffModifiers(mob);
			}
		}

		// Tick cooldowns
		if (state.offensiveCooldown > 0) {
			state.offensiveCooldown--;
		}
		if (state.defensiveCooldown > 0) {
			state.defensiveCooldown--;
		}
		if (state.selfBuffCooldown > 0) {
			state.selfBuffCooldown--;
		}

		LivingEntity target = mob.getTarget();
		if (target == null || !target.isAlive() || target.isSpectator()
				|| (target instanceof Player player && player.isCreative())) {
			if (state.telegraphTicks > 0) {
				state.telegraphTicks = 0;
				state.telegraphTarget = null;
				state.lockedPos = null;
			}
			if (state.selfBuffTelegraphTicks > 0) {
				state.selfBuffTelegraphTicks = 0;
			}
			if (state.defensiveTelegraphTicks > 0) {
				state.defensiveTelegraphTicks = 0;
			}
			return;
		}

		// Lv. 100+ Elemental Self-Buff telegraph in progress
		if (state.selfBuffTelegraphTicks > 0) {
			state.selfBuffTelegraphTicks--;
			if (state.selfBuffTelegraphTicks % TELEGRAPH_PULSE_INTERVAL == 0) {
				emitWindupTelegraph(level, mob, mob.position(), state.family, state.selfBuffTelegraphTicks, SELF_BUFF_TELEGRAPH_TICKS);
			}
			if (state.selfBuffTelegraphTicks == 0) {
				activateSelfBuff(level, mob, state);
				state.selfBuffCooldown = SELF_BUFF_COOLDOWN_TICKS;
			}
			return;
		}

		// Start Lv. 100+ Elemental Self-Buff telegraph if ready
		if (state.mobLevel >= SELF_BUFF_MIN_LEVEL && state.selfBuffCooldown == 0 && state.selfBuffTicks == 0
				&& state.telegraphTicks == 0 && state.defensiveTelegraphTicks == 0) {
			state.selfBuffTelegraphTicks = SELF_BUFF_TELEGRAPH_TICKS;
			mob.addEffect(new MobEffectInstance(MobEffects.GLOWING, SELF_BUFF_TELEGRAPH_TICKS, 0, false, false));
			emitSelfBuffTelegraphStart(level, mob, state.family);
			return;
		}

		// Defensive skill telegraph in progress
		if (state.defensiveTelegraphTicks > 0) {
			state.defensiveTelegraphTicks--;
			if (state.defensiveTelegraphTicks % TELEGRAPH_PULSE_INTERVAL == 0) {
				emitWindupTelegraph(level, mob, mob.position(), state.family, state.defensiveTelegraphTicks, DEFENSIVE_TELEGRAPH_TICKS);
			}
			if (state.defensiveTelegraphTicks == 0) {
				triggerDefensiveSkill(level, mob, target, state);
				state.defensiveCooldown = DEFENSIVE_COOLDOWN_TICKS;
			}
			return;
		}

		// Defensive skill check (below 50% HP, 25s CD)
		if (state.defensiveCooldown == 0 && state.telegraphTicks == 0
				&& mob.getHealth() < mob.getMaxHealth() * DEFENSIVE_HP_THRESHOLD) {
			state.defensiveTelegraphTicks = DEFENSIVE_TELEGRAPH_TICKS;
			mob.addEffect(new MobEffectInstance(MobEffects.GLOWING, DEFENSIVE_TELEGRAPH_TICKS, 0, false, false));
			emitDefensiveTelegraphStart(level, mob, state.family);
			return;
		}

		// Offensive skill telegraph in progress
		if (state.telegraphTicks > 0) {
			state.telegraphTicks--;
			if (state.telegraphTicks % TELEGRAPH_PULSE_INTERVAL == 0) {
				emitOffensiveTelegraph(level, mob, state);
			}
			if (state.telegraphTicks == 0) {
				LivingEntity resolvedTarget = resolveTarget(level, state.telegraphTarget, target);
				Vec3 impactPos = state.lockedPos != null ? state.lockedPos : resolvedTarget.position();
				executeOffensiveSkill(level, mob, resolvedTarget, impactPos, state);
				state.telegraphTarget = null;
				state.lockedPos = null;
				state.offensiveCooldown = nextOffensiveCooldown(mob.getRandom());
			}
			return;
		}

		// Start offensive skill telegraph if ready and in range
		if (state.offensiveCooldown == 0 && mob.distanceToSqr(target) <= SKILL_RANGE * SKILL_RANGE) {
			if (countNearbyTelegraphing(level, mob, levelMap) >= SQUAD_THROTTLE_MAX) {
				state.offensiveCooldown = SQUAD_RETRY_DELAY;
				return;
			}
			state.telegraphTicks = OFFENSIVE_TELEGRAPH_TICKS;
			state.telegraphTarget = target.getUUID();
			state.lockedPos = target.position();
			mob.addEffect(new MobEffectInstance(MobEffects.GLOWING, OFFENSIVE_TELEGRAPH_TICKS, 0, false, false));
			emitOffensiveTelegraphStart(level, mob, state);
		}
	}

	private static int countNearbyTelegraphing(final ServerLevel level, final Mob self,
			final Map<UUID, MobSkillState> levelMap) {
		double maxDistSq = SQUAD_THROTTLE_RADIUS * SQUAD_THROTTLE_RADIUS;
		int count = 0;
		for (MobSkillState other : levelMap.values()) {
			if (other.mobId.equals(self.getUUID()) || other.telegraphTicks <= 0) {
				continue;
			}
			Entity entity = level.getEntity(other.mobId);
			if (entity != null && entity.isAlive() && entity.distanceToSqr(self) <= maxDistSq) {
				count++;
				if (count >= SQUAD_THROTTLE_MAX) {
					return count;
				}
			}
		}
		return count;
	}

	private static int nextOffensiveCooldown(final RandomSource random) {
		return OFFENSIVE_MIN_COOLDOWN_TICKS + random.nextInt(OFFENSIVE_MAX_COOLDOWN_TICKS - OFFENSIVE_MIN_COOLDOWN_TICKS + 1);
	}

	private static LivingEntity resolveTarget(final ServerLevel level, final @Nullable UUID targetId, final LivingEntity fallback) {
		if (targetId != null && level.getEntity(targetId) instanceof LivingEntity living && living.isAlive()) {
			return living;
		}
		return fallback;
	}

	private static void emitOffensiveTelegraphStart(final ServerLevel level, final Mob mob, final MobSkillState state) {
		SoundEvent cue = switch (state.family) {
			case FIRE -> SoundEvents.BLAZE_AMBIENT;
			case ICE -> SoundEvents.POWDER_SNOW_BREAK;
			case LIGHTNING -> SoundEvents.AMETHYST_BLOCK_CHIME;
			case EARTH -> SoundEvents.ANVIL_LAND;
			case SHADOW -> SoundEvents.EVOKER_PREPARE_ATTACK;
		};
		level.playSound(null, mob.blockPosition(), cue, SoundSource.HOSTILE, 1.0F, 1.15F);
		emitOffensiveTelegraph(level, mob, state);
	}

	private static void emitOffensiveTelegraph(final ServerLevel level, final Mob mob, final MobSkillState state) {
		Vec3 pos = state.lockedPos != null ? state.lockedPos : mob.position();
		emitWindupTelegraph(level, mob, pos, state.family, state.telegraphTicks, OFFENSIVE_TELEGRAPH_TICKS);
	}

	private static void emitDefensiveTelegraphStart(final ServerLevel level, final Mob mob, final SkillFamily family) {
		SoundEvent cue = switch (family) {
			case FIRE -> SoundEvents.BLAZE_AMBIENT;
			case ICE -> SoundEvents.AMETHYST_BLOCK_RESONATE;
			case LIGHTNING -> SoundEvents.AMETHYST_BLOCK_CHIME;
			case EARTH -> SoundEvents.IRON_GOLEM_REPAIR;
			case SHADOW -> SoundEvents.EVOKER_PREPARE_ATTACK;
		};
		level.playSound(null, mob.blockPosition(), cue, SoundSource.HOSTILE, 1.0F, 1.1F);
		emitWindupTelegraph(level, mob, mob.position(), family, DEFENSIVE_TELEGRAPH_TICKS, DEFENSIVE_TELEGRAPH_TICKS);
	}

	private static void emitWindupTelegraph(final ServerLevel level, final Mob mob, final Vec3 ringCenter,
			final SkillFamily family, final int remainingTicks, final int totalTicks) {
		ParticleOptions primary = windupPrimaryParticleOf(family);
		ParticleOptions secondary = windupSecondaryParticleOf(family);
		double progress = 1.0 - (Math.max(0, remainingTicks) / (double) Math.max(1, totalTicks));
		double radius = 2.6 - 2.0 * progress;
		int points = 14;
		for (int i = 0; i < points; i++) {
			double angle = (Math.PI * 2.0 * i) / points;
			double px = ringCenter.x + Math.cos(angle) * radius;
			double pz = ringCenter.z + Math.sin(angle) * radius;
			level.sendParticles(primary, px, ringCenter.y + 0.15, pz, 2, 0.03, 0.03, 0.03, 0.01);
			if (i % 2 == 0) {
				level.sendParticles(secondary, px, ringCenter.y + 0.25, pz, 1, 0.02, 0.04, 0.02, 0.01);
			}
		}
		double baseY = mob.getY() + mob.getBbHeight() + 0.2;
		double pillarHeight = 0.8 + progress * 2.0;
		for (int step = 0; step < 4; step++) {
			double y = baseY + (pillarHeight * step) / 3.0;
			level.sendParticles(primary, mob.getX(), y, mob.getZ(), 2, 0.12, 0.08, 0.12, 0.02);
			level.sendParticles(secondary, mob.getX(), y + 0.1, mob.getZ(), 1, 0.15, 0.08, 0.15, 0.01);
		}
	}

	private static ParticleOptions windupPrimaryParticleOf(final SkillFamily family) {
		return switch (family) {
			case FIRE -> ParticleTypes.FLAME;
			case ICE -> ParticleTypes.SNOWFLAKE;
			case LIGHTNING -> ParticleTypes.ELECTRIC_SPARK;
			case EARTH -> ParticleTypes.CAMPFIRE_COSY_SMOKE;
			case SHADOW -> ParticleTypes.REVERSE_PORTAL;
		};
	}

	private static ParticleOptions windupSecondaryParticleOf(final SkillFamily family) {
		return switch (family) {
			case FIRE -> ParticleTypes.LAVA;
			case ICE -> ParticleTypes.END_ROD;
			case LIGHTNING -> ParticleTypes.WAX_ON;
			case EARTH -> ParticleTypes.CRIT;
			case SHADOW -> ParticleTypes.SCULK_SOUL;
		};
	}

	private static void executeOffensiveSkill(final ServerLevel level, final Mob mob, final LivingEntity target,
			final Vec3 impactPos, final MobSkillState state) {
		switch (state.family) {
			case FIRE -> executeSearingBrand(level, mob, target, impactPos, state);
			case ICE -> executePermafrostBind(level, mob, target, state);
			case LIGHTNING -> executeStaticOverload(level, mob, target, state);
			case EARTH -> executeTectonicStagger(level, mob, target, state);
			case SHADOW -> executeAbyssalHex(level, mob, target);
		}
	}

	/** Fire Offensive: Searing Brand (-20% Armor Shred 6s + 3s ignite + +30% mob ATK 5s + 3s magma hazard). */
	private static void executeSearingBrand(final ServerLevel level, final Mob mob, final LivingEntity target,
			final Vec3 center, final MobSkillState state) {
		level.playSound(null, BlockPos.containing(center), SoundEvents.FIRECHARGE_USE, SoundSource.HOSTILE, 1.0F, 0.85F);
		level.sendParticles(ParticleTypes.LAVA, center.x, center.y + 0.4, center.z, 14, 0.8, 0.3, 0.8, 0.08);
		level.sendParticles(ParticleTypes.FLAME, center.x, center.y + 0.3, center.z, 20, 1.0, 0.25, 1.0, 0.06);

		if (target.distanceToSqr(center) <= (FIRE_HAZARD_RADIUS + 1.0) * (FIRE_HAZARD_RADIUS + 1.0)) {
			applyArmorShred(target, FIRE_ARMOR_SHRED_AMOUNT, FIRE_ARMOR_SHRED_TICKS);
			target.igniteForSeconds(3);
		}
		removeOffensiveBuffModifiers(mob);
		addTransient(mob, Attributes.ATTACK_DAMAGE, OFFENSIVE_BUFF_DAMAGE_ID, FIRE_ATK_BUFF_AMOUNT, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
		state.offensiveBuffTicks = FIRE_ATK_BUFF_TICKS;
		addHazard(level, new GroundHazard(mob.getUUID(), HazardKind.MAGMA, center, FIRE_HAZARD_RADIUS, FIRE_HAZARD_TICKS));
	}

	/** Ice Offensive: Permafrost Bind (1.5s true root + Slowness III 4s + brief frost speed/armor boost on mob). */
	private static void executePermafrostBind(final ServerLevel level, final Mob mob, final LivingEntity target,
			final MobSkillState state) {
		level.playSound(null, target.blockPosition(), SoundEvents.GLASS_BREAK, SoundSource.HOSTILE, 0.9F, 1.15F);
		level.sendParticles(ParticleTypes.SNOWFLAKE, target.getX(), target.getY() + 0.8, target.getZ(), 22, 0.6, 0.5, 0.6, 0.06);

		ROOTED_TARGETS.put(target.getUUID(), CRYO_ROOT_TICKS);
		Vec3 vel = target.getDeltaMovement();
		target.setDeltaMovement(0.0, vel.y, 0.0);
		target.needsSync = true;
		target.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, CRYO_SLOWNESS_TICKS, 2));

		removeOffensiveBuffModifiers(mob);
		addTransient(mob, Attributes.MOVEMENT_SPEED, OFFENSIVE_BUFF_SPEED_ID, ICE_OFFENSIVE_SPEED_AMOUNT, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
		addTransient(mob, Attributes.ARMOR, OFFENSIVE_BUFF_ARMOR_ID, ICE_OFFENSIVE_ARMOR_AMOUNT, AttributeModifier.Operation.ADD_VALUE);
		state.offensiveBuffTicks = ICE_OFFENSIVE_BUFF_TICKS;
	}

	/** Lightning Offensive: Static Overload (+1.5s item cooldowns + +35% mob Speed 5s + visual spark chain-arcs). */
	private static void executeStaticOverload(final ServerLevel level, final Mob mob, final LivingEntity primary,
			final MobSkillState state) {
		level.playSound(null, primary.blockPosition(), SoundEvents.LIGHTNING_BOLT_IMPACT, SoundSource.HOSTILE, 0.6F, 1.5F);
		emitBeam(level, mob.getEyePosition(), primary.getEyePosition(), ParticleTypes.ELECTRIC_SPARK);
		if (primary instanceof ServerPlayer player) {
			extendPlayerCooldowns(player, VOLTAIC_COOLDOWN_ADD_TICKS);
		}

		removeOffensiveBuffModifiers(mob);
		addTransient(mob, Attributes.MOVEMENT_SPEED, OFFENSIVE_BUFF_SPEED_ID, LIGHTNING_SPEED_BUFF_AMOUNT, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
		state.offensiveBuffTicks = LIGHTNING_SPEED_BUFF_TICKS;

		AABB box = primary.getBoundingBox().inflate(VOLTAIC_CHAIN_RADIUS);
		List<LivingEntity> candidates = level.getEntitiesOfClass(LivingEntity.class, box, entity ->
			entity != mob && entity != primary && entity.isAlive() && !entity.isSpectator()
				&& !(entity instanceof Player p && p.isCreative())
				&& TowerMobs.stateOf(entity) == null
		);
		int bounced = 0;
		Vec3 from = primary.getEyePosition();
		for (LivingEntity bounceTarget : candidates) {
			if (bounced >= VOLTAIC_CHAIN_MAX) {
				break;
			}
			emitBeam(level, from, bounceTarget.getEyePosition(), ParticleTypes.ELECTRIC_SPARK);
			if (bounceTarget instanceof ServerPlayer player) {
				extendPlayerCooldowns(player, VOLTAIC_COOLDOWN_ADD_TICKS);
			}
			from = bounceTarget.getEyePosition();
			bounced++;
		}
	}

	private static void extendPlayerCooldowns(final ServerPlayer player, final int extraTicks) {
		ItemCooldowns cooldowns = player.getCooldowns();
		ItemStack main = player.getMainHandItem();
		if (!main.isEmpty() && !cooldowns.isOnCooldown(main)) {
			cooldowns.addCooldown(main, extraTicks);
		}
		ItemStack off = player.getOffhandItem();
		if (!off.isEmpty() && !cooldowns.isOnCooldown(off)) {
			cooldowns.addCooldown(off, extraTicks);
		}
		for (int slot = 0; slot < 9; slot++) {
			ItemStack stack = player.getInventory().getItem(slot);
			if (!stack.isEmpty() && cooldowns.isOnCooldown(stack)) {
				float pct = cooldowns.getCooldownPercent(stack, 0.0F);
				if (pct < 0.5F) {
					cooldowns.addCooldown(stack, extraTicks);
				}
			}
		}
	}

	/** Earth Offensive: Tectonic Stagger (upward launch + -25% Armor Shred 5s + brief knockback immunity on mob). */
	private static void executeTectonicStagger(final ServerLevel level, final Mob mob, final LivingEntity target,
			final MobSkillState state) {
		level.playSound(null, target.blockPosition(), SoundEvents.GENERIC_EXPLODE.value(), SoundSource.HOSTILE, 0.8F, 0.75F);
		level.sendParticles(ParticleTypes.EXPLOSION, target.getX(), target.getY() + 0.3, target.getZ(), 3, 0.4, 0.1, 0.4, 0.04);

		Vec3 vel = target.getDeltaMovement();
		target.setDeltaMovement(vel.x * 0.4, 0.85, vel.z * 0.4);
		target.needsSync = true;

		applyArmorShred(target, EARTH_ARMOR_SHRED_AMOUNT, EARTH_ARMOR_SHRED_TICKS);

		removeOffensiveBuffModifiers(mob);
		addTransient(mob, Attributes.KNOCKBACK_RESISTANCE, OFFENSIVE_BUFF_KB_ID, 1.0, AttributeModifier.Operation.ADD_VALUE);
		state.offensiveBuffTicks = EARTH_KB_BUFF_TICKS;
	}

	/** Shadow Offensive: Abyssal Hex (Weakness II / -20% outgoing damage 5s + heals mob for 12% Max HP). */
	private static void executeAbyssalHex(final ServerLevel level, final Mob mob, final LivingEntity target) {
		level.playSound(null, mob.blockPosition(), SoundEvents.WITHER_SHOOT, SoundSource.HOSTILE, 0.75F, 1.25F);
		emitBeam(level, target.getEyePosition(), mob.getEyePosition(), ParticleTypes.REVERSE_PORTAL);
		level.sendParticles(ParticleTypes.SCULK_SOUL, target.getX(), target.getY() + 0.9, target.getZ(), 10, 0.4, 0.4, 0.4, 0.04);

		target.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, ABYSSAL_HEX_TICKS, 1));
		applyAbyssalHex(target);

		float healAmount = mob.getMaxHealth() * ABYSSAL_HEX_HEAL_RATIO;
		if (healAmount > 0.0F) {
			mob.heal(healAmount);
			level.sendParticles(ParticleTypes.HEART, mob.getX(), mob.getY() + mob.getBbHeight() + 0.2, mob.getZ(), 3, 0.3, 0.2, 0.3, 0.02);
		}
	}

	private static void triggerDefensiveSkill(final ServerLevel level, final Mob mob, final LivingEntity target,
			final MobSkillState state) {
		mob.addEffect(new MobEffectInstance(MobEffects.GLOWING, 80, 0, false, false));
		switch (state.family) {
			case FIRE -> {
				state.cinderCounterTicks = CINDER_COUNTER_TICKS;
				level.playSound(null, mob.blockPosition(), SoundEvents.BLAZE_SHOOT, SoundSource.HOSTILE, 0.9F, 0.8F);
				emitRing(level, mob.position(), 2.2, ParticleTypes.FLAME);
			}
			case ICE -> {
				state.glacialBarrier = Math.max(4.0F, mob.getMaxHealth() * GLACIAL_SHELL_RATIO);
				state.glacialBarrierTicks = GLACIAL_SHELL_MAX_TICKS;
				level.playSound(null, mob.blockPosition(), SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.HOSTILE, 1.0F, 1.4F);
				emitRing(level, mob.position(), 2.2, ParticleTypes.SNOWFLAKE);
			}
			case LIGHTNING -> {
				Vec3 oldPos = mob.position();
				Vec3 away = oldPos.subtract(target.position());
				Vec3 dir = away.horizontalDistanceSqr() > 1.0E-4 ? new Vec3(away.x, 0.0, away.z).normalize() : new Vec3(1.0, 0.0, 0.0);
				Vec3 dest = findSafeBlinkPos(level, mob, oldPos.add(dir.scale(STORM_BLINK_DISTANCE)));
				level.playSound(null, mob.blockPosition(), SoundEvents.ENDERMAN_TELEPORT, SoundSource.HOSTILE, 0.9F, 1.4F);
				level.sendParticles(ParticleTypes.ELECTRIC_SPARK, oldPos.x, oldPos.y + 0.8, oldPos.z, 18, 0.5, 0.5, 0.5, 0.08);
				mob.teleportTo(level, dest.x, dest.y, dest.z, Set.of(), mob.getYRot(), mob.getXRot(), true);
				level.sendParticles(ParticleTypes.ELECTRIC_SPARK, dest.x, dest.y + 0.8, dest.z, 14, 0.4, 0.5, 0.4, 0.06);
				addHazard(level, new GroundHazard(mob.getUUID(), HazardKind.STATIC, oldPos, STATIC_HAZARD_RADIUS, STATIC_HAZARD_TICKS));
			}
			case EARTH -> {
				state.monolithStanceTicks = MONOLITH_STANCE_TICKS;
				applyMonolithKnockback(mob);
				level.playSound(null, mob.blockPosition(), SoundEvents.IRON_GOLEM_REPAIR, SoundSource.HOSTILE, 1.0F, 0.75F);
				emitRing(level, mob.position(), 2.2, ParticleTypes.CRIT);
			}
			case SHADOW -> {
				state.eclipseDodges = ECLIPSE_DODGE_CHARGES;
				state.eclipsePhaseTicks = ECLIPSE_PHASE_MAX_TICKS;
				level.playSound(null, mob.blockPosition(), SoundEvents.ILLUSIONER_MIRROR_MOVE, SoundSource.HOSTILE, 0.9F, 0.9F);
				emitRing(level, mob.position(), 2.2, ParticleTypes.PORTAL);
			}
		}
	}

	private static boolean allowDamage(final LivingEntity entity, final DamageSource source, final float amount) {
		if (amount <= 0.0F || source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
			return true;
		}
		if (!(entity instanceof Mob mob) || !(mob.level() instanceof ServerLevel level)) {
			return true;
		}
		if (DAMAGE_REENTRY_GUARD.contains(mob.getUUID())) {
			return true;
		}
		Map<UUID, MobSkillState> levelMap = WATCHED.get(level.dimension());
		if (levelMap == null) {
			return true;
		}
		MobSkillState state = levelMap.get(mob.getUUID());
		if (state == null) {
			return true;
		}

		// Shadow: Eclipse Phase dodges next 2 hits + blinks behind attacker
		if (state.eclipseDodges > 0 && state.eclipsePhaseTicks > 0) {
			state.eclipseDodges--;
			if (state.eclipseDodges == 0) {
				state.eclipsePhaseTicks = 0;
			}
			blinkBehindAttacker(level, mob, source.getEntity());
			return false;
		}

		// Ice: Glacial Shell absorbs damage up to barrier and bursts in a 4b frost wave when broken
		if (state.glacialBarrier > 0.0F && state.glacialBarrierTicks > 0) {
			if (amount < state.glacialBarrier) {
				state.glacialBarrier -= amount;
				level.sendParticles(ParticleTypes.SNOWFLAKE, mob.getX(), mob.getY() + 1.0, mob.getZ(), 8, 0.4, 0.4, 0.4, 0.04);
				level.playSound(null, mob.blockPosition(), SoundEvents.GLASS_HIT, SoundSource.HOSTILE, 0.7F, 1.4F);
				return false;
			}
			float overflow = amount - state.glacialBarrier;
			state.glacialBarrier = 0.0F;
			state.glacialBarrierTicks = 0;
			triggerGlacialBurst(level, mob);
			if (overflow > 0.0F) {
				applyReducedDamage(level, mob, source, overflow);
			}
			return false;
		}

		// Fire: Cinder Counter (30% DR + melee knockback and ignite at attackers within 3b)
		if (state.cinderCounterTicks > 0) {
			if (source.getEntity() instanceof LivingEntity attacker && attacker != mob
					&& attacker.distanceToSqr(mob) <= CINDER_COUNTER_RANGE * CINDER_COUNTER_RANGE) {
				Vec3 push = attacker.position().subtract(mob.position());
				Vec3 dir = push.horizontalDistanceSqr() > 1.0E-4 ? new Vec3(push.x, 0.0, push.z).normalize() : new Vec3(1.0, 0.0, 0.0);
				attacker.setDeltaMovement(dir.x * 0.75, 0.28, dir.z * 0.75);
				attacker.needsSync = true;
				attacker.igniteForSeconds(2);
				level.sendParticles(ParticleTypes.FLAME, attacker.getX(), attacker.getY() + 0.8, attacker.getZ(), 12, 0.4, 0.4, 0.4, 0.06);
				level.playSound(null, mob.blockPosition(), SoundEvents.FIRECHARGE_USE, SoundSource.HOSTILE, 0.8F, 1.2F);
			}
			applyReducedDamage(level, mob, source, amount * (1.0F - CINDER_COUNTER_REDUCTION));
			return false;
		}

		// Earth: Monolith Stance (50% DR)
		if (state.monolithStanceTicks > 0) {
			applyReducedDamage(level, mob, source, amount * (1.0F - MONOLITH_STANCE_REDUCTION));
			return false;
		}

		return true;
	}

	private static void applyReducedDamage(final ServerLevel level, final Mob mob, final DamageSource source, final float reduced) {
		if (reduced <= 0.0F) {
			return;
		}
		DAMAGE_REENTRY_GUARD.add(mob.getUUID());
		try {
			mob.hurtServer(level, source, reduced);
		} finally {
			DAMAGE_REENTRY_GUARD.remove(mob.getUUID());
		}
	}

	private static void triggerGlacialBurst(final ServerLevel level, final Mob mob) {
		level.playSound(null, mob.blockPosition(), SoundEvents.GLASS_BREAK, SoundSource.HOSTILE, 1.0F, 0.8F);
		emitRing(level, mob.position(), GLACIAL_WAVE_RADIUS, ParticleTypes.SNOWFLAKE);
		AABB box = mob.getBoundingBox().inflate(GLACIAL_WAVE_RADIUS);
		List<LivingEntity> nearby = level.getEntitiesOfClass(LivingEntity.class, box, entity ->
			entity != mob && entity.isAlive() && !entity.isSpectator()
				&& !(entity instanceof Player p && p.isCreative())
				&& TowerMobs.stateOf(entity) == null
		);
		for (LivingEntity victim : nearby) {
			Vec3 push = victim.position().subtract(mob.position());
			Vec3 dir = push.horizontalDistanceSqr() > 1.0E-4 ? new Vec3(push.x, 0.0, push.z).normalize() : new Vec3(1.0, 0.0, 0.0);
			victim.setDeltaMovement(dir.x * 0.9, 0.35, dir.z * 0.9);
			victim.needsSync = true;
			victim.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 40, 1));
		}
	}

	private static void blinkBehindAttacker(final ServerLevel level, final Mob mob, final @Nullable Entity attacker) {
		Vec3 dest;
		if (attacker != null && attacker.isAlive()) {
			Vec3 look = attacker.getLookAngle();
			Vec3 back = new Vec3(-look.x, 0.0, -look.z);
			Vec3 dir = back.lengthSqr() > 1.0E-4 ? back.normalize() : new Vec3(0.0, 0.0, 1.0);
			dest = findSafeBlinkPos(level, mob, attacker.position().add(dir.scale(1.8)));
		} else {
			dest = mob.position();
		}
		level.sendParticles(ParticleTypes.PORTAL, mob.getX(), mob.getY() + 0.8, mob.getZ(), 14, 0.4, 0.5, 0.4, 0.08);
		level.playSound(null, mob.blockPosition(), SoundEvents.ENDERMAN_TELEPORT, SoundSource.HOSTILE, 0.85F, 1.3F);
		mob.teleportTo(level, dest.x, dest.y, dest.z, Set.of(), mob.getYRot(), mob.getXRot(), true);
		level.sendParticles(ParticleTypes.PORTAL, dest.x, dest.y + 0.8, dest.z, 14, 0.4, 0.5, 0.4, 0.08);
	}

	private static Vec3 findSafeBlinkPos(final ServerLevel level, final Mob mob, final Vec3 desired) {
		BlockPos base = BlockPos.containing(desired);
		for (int dy = 0; dy <= 2; dy++) {
			BlockPos candidate = base.above(dy);
			if (level.getBlockState(candidate).getCollisionShape(level, candidate).isEmpty()
					&& level.getBlockState(candidate.above()).getCollisionShape(level, candidate.above()).isEmpty()) {
				return Vec3.atBottomCenterOf(candidate);
			}
		}
		return mob.position();
	}

	private static void addHazard(final ServerLevel level, final GroundHazard hazard) {
		HAZARDS.computeIfAbsent(level.dimension(), key -> new ArrayList<>()).add(hazard);
	}

	private static void tickLevelHazards(final ServerLevel level) {
		List<GroundHazard> list = HAZARDS.get(level.dimension());
		if (list == null || list.isEmpty()) {
			return;
		}
		Iterator<GroundHazard> it = list.iterator();
		while (it.hasNext()) {
			GroundHazard hazard = it.next();
			hazard.remainingTicks--;
			if (hazard.remainingTicks <= 0) {
				it.remove();
				continue;
			}
			if (hazard.remainingTicks % 10 != 0) {
				continue;
			}
			ParticleOptions particle = hazard.kind == HazardKind.MAGMA ? ParticleTypes.FLAME : ParticleTypes.ELECTRIC_SPARK;
			emitRing(level, hazard.center, hazard.radius, particle);
			AABB box = new AABB(
				hazard.center.x - hazard.radius, hazard.center.y - 0.5, hazard.center.z - hazard.radius,
				hazard.center.x + hazard.radius, hazard.center.y + 2.0, hazard.center.z + hazard.radius
			);
			List<LivingEntity> victims = level.getEntitiesOfClass(LivingEntity.class, box, entity ->
				entity.isAlive() && !entity.isSpectator()
					&& !(entity instanceof Player p && p.isCreative())
					&& TowerMobs.stateOf(entity) == null
					&& entity.position().distanceToSqr(hazard.center) <= hazard.radius * hazard.radius + 1.0
			);
			for (LivingEntity victim : victims) {
				if (hazard.kind == HazardKind.MAGMA) {
					victim.igniteForSeconds(2);
					victim.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 30, 0));
				} else {
					victim.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 30, 1));
					level.sendParticles(ParticleTypes.ELECTRIC_SPARK, victim.getX(), victim.getY() + 0.8, victim.getZ(), 8, 0.3, 0.4, 0.3, 0.05);
				}
			}
		}
	}

	private static void tickRootedTargets(final MinecraftServer server) {
		if (ROOTED_TARGETS.isEmpty()) {
			return;
		}
		Iterator<Map.Entry<UUID, Integer>> it = ROOTED_TARGETS.entrySet().iterator();
		while (it.hasNext()) {
			Map.Entry<UUID, Integer> entry = it.next();
			int left = entry.getValue() - 1;
			if (left <= 0) {
				it.remove();
				continue;
			}
			entry.setValue(left);
			LivingEntity entity = findLiving(server, entry.getKey());
			if (entity == null || !entity.isAlive()) {
				it.remove();
				continue;
			}
			Vec3 vel = entity.getDeltaMovement();
			entity.setDeltaMovement(0.0, Math.min(0.0, vel.y), 0.0);
			entity.needsSync = true;
			if (left % 5 == 0 && entity.level() instanceof ServerLevel level) {
				level.sendParticles(ParticleTypes.SNOWFLAKE, entity.getX(), entity.getY() + 0.3, entity.getZ(), 4, 0.3, 0.2, 0.3, 0.01);
			}
		}
	}

	private static void applyArmorShred(final LivingEntity target, final double amount, final int durationTicks) {
		AttributeInstance armor = target.getAttribute(Attributes.ARMOR);
		if (armor == null) {
			return;
		}
		armor.removeModifier(ARMOR_SHRED_ID);
		armor.addTransientModifier(new AttributeModifier(ARMOR_SHRED_ID, amount, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
		ARMOR_SHREDS.put(target.getUUID(), durationTicks);
	}

	private static void removeArmorShred(final LivingEntity target) {
		ARMOR_SHREDS.remove(target.getUUID());
		AttributeInstance armor = target.getAttribute(Attributes.ARMOR);
		if (armor != null) {
			armor.removeModifier(ARMOR_SHRED_ID);
		}
	}

	private static void tickArmorShreds(final MinecraftServer server) {
		if (ARMOR_SHREDS.isEmpty()) {
			return;
		}
		Iterator<Map.Entry<UUID, Integer>> it = ARMOR_SHREDS.entrySet().iterator();
		while (it.hasNext()) {
			Map.Entry<UUID, Integer> entry = it.next();
			int left = entry.getValue() - 1;
			if (left <= 0) {
				LivingEntity entity = findLiving(server, entry.getKey());
				if (entity != null) {
					AttributeInstance armor = entity.getAttribute(Attributes.ARMOR);
					if (armor != null) {
						armor.removeModifier(ARMOR_SHRED_ID);
					}
				}
				it.remove();
			} else {
				entry.setValue(left);
			}
		}
	}

	private static void applyAbyssalHex(final LivingEntity target) {
		AttributeInstance atk = target.getAttribute(Attributes.ATTACK_DAMAGE);
		if (atk == null) {
			return;
		}
		atk.removeModifier(ABYSSAL_HEX_ID);
		atk.addTransientModifier(new AttributeModifier(ABYSSAL_HEX_ID, ABYSSAL_HEX_DAMAGE_REDUCTION, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
		ABYSSAL_HEXES.put(target.getUUID(), ABYSSAL_HEX_TICKS);
	}

	private static void removeAbyssalHex(final LivingEntity target) {
		ABYSSAL_HEXES.remove(target.getUUID());
		AttributeInstance atk = target.getAttribute(Attributes.ATTACK_DAMAGE);
		if (atk != null) {
			atk.removeModifier(ABYSSAL_HEX_ID);
		}
	}

	private static void tickAbyssalHexes(final MinecraftServer server) {
		if (ABYSSAL_HEXES.isEmpty()) {
			return;
		}
		Iterator<Map.Entry<UUID, Integer>> it = ABYSSAL_HEXES.entrySet().iterator();
		while (it.hasNext()) {
			Map.Entry<UUID, Integer> entry = it.next();
			int left = entry.getValue() - 1;
			if (left <= 0) {
				LivingEntity entity = findLiving(server, entry.getKey());
				if (entity != null) {
					AttributeInstance atk = entity.getAttribute(Attributes.ATTACK_DAMAGE);
					if (atk != null) {
						atk.removeModifier(ABYSSAL_HEX_ID);
					}
				}
				it.remove();
			} else {
				entry.setValue(left);
			}
		}
	}

	private static void afterDamage(final LivingEntity entity, final DamageSource source, final float baseDamageTaken,
			final float damageTaken, final boolean blocked) {
		if (blocked || damageTaken <= 0.0F) {
			return;
		}
		if (!(source.getDirectEntity() instanceof Mob attacker) || !(attacker.level() instanceof ServerLevel level)) {
			return;
		}
		Map<UUID, MobSkillState> levelMap = WATCHED.get(level.dimension());
		if (levelMap == null) {
			return;
		}
		MobSkillState state = levelMap.get(attacker.getUUID());
		if (state == null || state.family != SkillFamily.SHADOW || state.selfBuffTicks <= 0) {
			return;
		}
		float heal = damageTaken * SHADOW_BUFF_LIFESTEAL;
		if (heal > 0.0F && attacker.isAlive()) {
			attacker.heal(heal);
			level.sendParticles(ParticleTypes.REVERSE_PORTAL, attacker.getX(), attacker.getY() + attacker.getBbHeight() * 0.6,
				attacker.getZ(), 5, 0.3, 0.3, 0.3, 0.03);
		}
	}

	private static void emitSelfBuffTelegraphStart(final ServerLevel level, final Mob mob, final SkillFamily family) {
		SoundEvent cue = switch (family) {
			case FIRE -> SoundEvents.BLAZE_AMBIENT;
			case ICE -> SoundEvents.AMETHYST_BLOCK_CHIME;
			case LIGHTNING -> SoundEvents.LIGHTNING_BOLT_IMPACT;
			case EARTH -> SoundEvents.IRON_GOLEM_REPAIR;
			case SHADOW -> SoundEvents.WITHER_AMBIENT;
		};
		level.playSound(null, mob.blockPosition(), cue, SoundSource.HOSTILE, 1.0F, 1.2F);
		emitWindupTelegraph(level, mob, mob.position(), family, SELF_BUFF_TELEGRAPH_TICKS, SELF_BUFF_TELEGRAPH_TICKS);
	}

	private static void activateSelfBuff(final ServerLevel level, final Mob mob, final MobSkillState state) {
		removeSelfBuffModifiers(mob);
		state.selfBuffTicks = SELF_BUFF_DURATION_TICKS;
		switch (state.family) {
			case FIRE -> {
				addTransient(mob, Attributes.ATTACK_DAMAGE, SELF_BUFF_DAMAGE_ID, FIRE_BUFF_DAMAGE, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
				addTransient(mob, Attributes.MOVEMENT_SPEED, SELF_BUFF_SPEED_ID, FIRE_BUFF_SPEED, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
				level.playSound(null, mob.blockPosition(), SoundEvents.BLAZE_SHOOT, SoundSource.HOSTILE, 1.0F, 0.9F);
			}
			case ICE -> {
				addTransient(mob, Attributes.ARMOR, SELF_BUFF_ARMOR_ID, ICE_BUFF_ARMOR, AttributeModifier.Operation.ADD_VALUE);
				addTransient(mob, Attributes.ARMOR_TOUGHNESS, SELF_BUFF_TOUGHNESS_ID, ICE_BUFF_TOUGHNESS, AttributeModifier.Operation.ADD_VALUE);
				level.playSound(null, mob.blockPosition(), SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.HOSTILE, 1.0F, 1.3F);
			}
			case LIGHTNING -> {
				addTransient(mob, Attributes.MOVEMENT_SPEED, SELF_BUFF_SPEED_ID, LIGHTNING_BUFF_SPEED, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
				addTransient(mob, Attributes.ATTACK_DAMAGE, SELF_BUFF_DAMAGE_ID, LIGHTNING_BUFF_DAMAGE, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
				level.playSound(null, mob.blockPosition(), SoundEvents.LIGHTNING_BOLT_IMPACT, SoundSource.HOSTILE, 0.7F, 1.4F);
			}
			case EARTH -> {
				mob.heal(mob.getMaxHealth() * EARTH_BUFF_HEAL_RATIO);
				addTransient(mob, Attributes.ATTACK_DAMAGE, SELF_BUFF_DAMAGE_ID, EARTH_BUFF_DAMAGE, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
				addTransient(mob, Attributes.KNOCKBACK_RESISTANCE, SELF_BUFF_KB_ID, EARTH_BUFF_KB_RESIST, AttributeModifier.Operation.ADD_VALUE);
				level.playSound(null, mob.blockPosition(), SoundEvents.ANVIL_USE, SoundSource.HOSTILE, 0.9F, 0.8F);
			}
			case SHADOW -> {
				addTransient(mob, Attributes.ATTACK_DAMAGE, SELF_BUFF_DAMAGE_ID, SHADOW_BUFF_DAMAGE, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
				level.playSound(null, mob.blockPosition(), SoundEvents.WITHER_SPAWN, SoundSource.HOSTILE, 0.5F, 1.5F);
			}
		}
		emitRing(level, mob.position(), 2.2, selfBuffParticleOf(state.family));
	}

	private static void addTransient(final LivingEntity mob, final net.minecraft.core.Holder<net.minecraft.world.entity.ai.attributes.Attribute> attr,
			final Identifier id, final double amount, final AttributeModifier.Operation op) {
		AttributeInstance instance = mob.getAttribute(attr);
		if (instance != null) {
			instance.removeModifier(id);
			instance.addTransientModifier(new AttributeModifier(id, amount, op));
		}
	}

	private static void removeSelfBuffModifiers(final LivingEntity mob) {
		removeModifier(mob, Attributes.ATTACK_DAMAGE, SELF_BUFF_DAMAGE_ID);
		removeModifier(mob, Attributes.MOVEMENT_SPEED, SELF_BUFF_SPEED_ID);
		removeModifier(mob, Attributes.ARMOR, SELF_BUFF_ARMOR_ID);
		removeModifier(mob, Attributes.ARMOR_TOUGHNESS, SELF_BUFF_TOUGHNESS_ID);
		removeModifier(mob, Attributes.KNOCKBACK_RESISTANCE, SELF_BUFF_KB_ID);
	}

	private static void removeOffensiveBuffModifiers(final LivingEntity mob) {
		removeModifier(mob, Attributes.ATTACK_DAMAGE, OFFENSIVE_BUFF_DAMAGE_ID);
		removeModifier(mob, Attributes.MOVEMENT_SPEED, OFFENSIVE_BUFF_SPEED_ID);
		removeModifier(mob, Attributes.ARMOR, OFFENSIVE_BUFF_ARMOR_ID);
		removeModifier(mob, Attributes.KNOCKBACK_RESISTANCE, OFFENSIVE_BUFF_KB_ID);
	}

	private static void removeModifier(final LivingEntity mob, final net.minecraft.core.Holder<net.minecraft.world.entity.ai.attributes.Attribute> attr,
			final Identifier id) {
		AttributeInstance instance = mob.getAttribute(attr);
		if (instance != null) {
			instance.removeModifier(id);
		}
	}

	private static void emitSelfBuffAura(final ServerLevel level, final Mob mob, final SkillFamily family) {
		ParticleOptions particle = selfBuffParticleOf(family);
		level.sendParticles(particle, mob.getX(), mob.getY() + mob.getBbHeight() * 0.5, mob.getZ(),
			5, 0.45, 0.5, 0.45, 0.03);
	}

	private static ParticleOptions selfBuffParticleOf(final SkillFamily family) {
		return switch (family) {
			case FIRE -> ParticleTypes.FLAME;
			case ICE -> ParticleTypes.SNOWFLAKE;
			case LIGHTNING -> ParticleTypes.ELECTRIC_SPARK;
			case EARTH -> ParticleTypes.WAX_ON;
			case SHADOW -> ParticleTypes.REVERSE_PORTAL;
		};
	}

	private static void applyMonolithKnockback(final LivingEntity mob) {
		AttributeInstance kb = mob.getAttribute(Attributes.KNOCKBACK_RESISTANCE);
		if (kb != null) {
			kb.removeModifier(MONOLITH_KB_ID);
			kb.addTransientModifier(new AttributeModifier(MONOLITH_KB_ID, 1.0, AttributeModifier.Operation.ADD_VALUE));
		}
	}

	private static void removeMonolithKnockback(final LivingEntity mob) {
		AttributeInstance kb = mob.getAttribute(Attributes.KNOCKBACK_RESISTANCE);
		if (kb != null) {
			kb.removeModifier(MONOLITH_KB_ID);
		}
	}

	private static @Nullable LivingEntity findLiving(final MinecraftServer server, final UUID id) {
		for (ServerLevel level : server.getAllLevels()) {
			Entity entity = level.getEntity(id);
			if (entity instanceof LivingEntity living) {
				return living;
			}
		}
		return null;
	}

	private static ParticleOptions particleOf(final SkillFamily family) {
		return switch (family) {
			case FIRE -> ParticleTypes.FLAME;
			case ICE -> ParticleTypes.SNOWFLAKE;
			case LIGHTNING -> ParticleTypes.ELECTRIC_SPARK;
			case EARTH -> ParticleTypes.CRIT;
			case SHADOW -> ParticleTypes.PORTAL;
		};
	}

	private static void emitRing(final ServerLevel level, final Vec3 center, final double radius, final ParticleOptions particle) {
		int points = 12;
		for (int i = 0; i < points; i++) {
			double angle = (Math.PI * 2.0 * i) / points;
			double px = center.x + Math.cos(angle) * radius;
			double pz = center.z + Math.sin(angle) * radius;
			level.sendParticles(particle, px, center.y + 0.15, pz, 1, 0.04, 0.04, 0.04, 0.01);
		}
	}

	private static void emitBeam(final ServerLevel level, final Vec3 from, final Vec3 to, final ParticleOptions particle) {
		int steps = 8;
		for (int i = 1; i < steps; i++) {
			double t = i / (double) steps;
			double x = from.x + (to.x - from.x) * t;
			double y = from.y + (to.y - from.y) * t;
			double z = from.z + (to.z - from.z) * t;
			level.sendParticles(particle, x, y, z, 2, 0.05, 0.05, 0.05, 0.01);
		}
	}
}
