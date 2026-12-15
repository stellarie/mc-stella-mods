package com.stella.tower;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Server-side encounter controller for Floor Elites and ordinary Floor Bosses.
 * <p>
 * Tracks active encounters by entity UUID without whole-level scans, drives repeatable elemental
 * signature attacks for Floor Elites, and drives alternating A-B-A-B telegraphed attacks and
 * half-health escalation for ordinary Floor Bosses. Sovereigns and Ember Tyrants are excluded.
 */
public final class FloorCombat {
	public static final String TELEGRAPH_TAG = "mod-stella-tower.floor_boss_telegraph";
	public static final String ESCALATED_AURA_TAG = "mod-stella-tower.floor_boss_escalated";
	public static final String ELITE_TELEGRAPH_TAG = "mod-stella-tower.floor_elite_telegraph";
	public static final double ESCALATION_HEALTH_RATIO = 0.5;
	private static final int WARNING_INTERVAL_TICKS = 4;

	private static final Map<UUID, Encounter> ENCOUNTERS = new ConcurrentHashMap<>();
	private static boolean registered;

	private FloorCombat() {
	}

	/** Read-only view of an active encounter's state. */
	public record EncounterSnapshot(
		TowerRank rank,
		TowerElement element,
		boolean telegraphing,
		int telegraphTicks,
		@Nullable Vec3 lockedCenter,
		FloorAttacks.BossAttack nextBossAttack,
		FloorAttacks.@Nullable BossAttack activeBossAttack,
		List<FloorAttacks.BossAttack> completedBossAttacks,
		int completedEliteAttacks,
		boolean escalated
	) {
	}

	private static final class Encounter {
		final UUID id;
		final ResourceKey<Level> dimension;
		final TowerRank rank;
		TowerElement element;
		int cooldownTicks;
		int telegraphTicks;
		@Nullable Vec3 lockedCenter;
		FloorAttacks.BossAttack nextBossAttack = FloorAttacks.BossAttack.A;
		FloorAttacks.@Nullable BossAttack activeBossAttack;
		final List<FloorAttacks.BossAttack> completedBossAttacks = new ArrayList<>();
		int completedEliteAttacks;
		boolean escalated;

		Encounter(final UUID id, final ResourceKey<Level> dimension, final TowerRank rank, final TowerElement element) {
			this.id = id;
			this.dimension = dimension;
			this.rank = rank;
			this.element = element;
			this.cooldownTicks = FloorAttacks.BOSS_INITIAL_DELAY_TICKS;
		}

		EncounterSnapshot snapshot() {
			return new EncounterSnapshot(
				this.rank,
				this.element,
				this.telegraphTicks > 0,
				this.telegraphTicks,
				this.lockedCenter,
				this.nextBossAttack,
				this.activeBossAttack,
				List.copyOf(this.completedBossAttacks),
				this.completedEliteAttacks,
				this.escalated
			);
		}
	}

	public static void register() {
		if (registered) {
			return;
		}
		registered = true;
		ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> trackIfEligible(entity));
		ServerEntityEvents.ENTITY_UNLOAD.register((entity, level) -> untrack(entity));
		ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> untrack(entity));
		ServerTickEvents.END_SERVER_TICK.register(FloorCombat::tick);
		ServerLifecycleEvents.SERVER_STOPPING.register(server -> clearAll());
	}

	/** Whether a mob is governed by the ordinary floor combat controller (elites and ordinary bosses only). */
	public static boolean isEligible(final Mob mob) {
		TowerMobs.State state = TowerMobs.stateOf(mob);
		if (state == null || state.rank() == TowerRank.MOB) {
			return false;
		}
		if (state.rank() == TowerRank.BOSS && isExcludedBoss(mob)) {
			return false;
		}
		return state.rank() == TowerRank.ELITE || state.rank() == TowerRank.BOSS;
	}

	/** Sovereigns and Ember Tyrants run their own encounter logic and are excluded from this controller. */
	public static boolean isExcludedBoss(final Mob mob) {
		if (mob.entityTags().contains(TowerBosses.TYRANT_TAG)) {
			return true;
		}
		Identifier key = BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType());
		return "mod-stella-nether".equals(key.getNamespace()) || key.getPath().contains("sovereign");
	}

	/** Begins tracking an eligible mob if not already tracked. */
	public static boolean trackIfEligible(final Entity entity) {
		if (!(entity instanceof Mob mob) || !mob.isAlive() || !(mob.level() instanceof ServerLevel level)) {
			return false;
		}
		if (!isEligible(mob)) {
			return false;
		}
		TowerMobs.State state = TowerMobs.stateOf(mob);
		if (state == null) {
			return false;
		}
		ENCOUNTERS.computeIfAbsent(mob.getUUID(), id -> new Encounter(id, level.dimension(), state.rank(), state.element()));
		return true;
	}

	/** Removes encounter state for an entity and clears transient combat tags. */
	public static void untrack(final Entity entity) {
		ENCOUNTERS.remove(entity.getUUID());
		entity.removeTag(TELEGRAPH_TAG);
		entity.removeTag(ELITE_TELEGRAPH_TAG);
	}

	public static boolean isTracked(final Mob mob) {
		return ENCOUNTERS.containsKey(mob.getUUID());
	}

	public static int activeCount() {
		return ENCOUNTERS.size();
	}

	public static @Nullable EncounterSnapshot snapshotOf(final Mob mob) {
		Encounter encounter = ENCOUNTERS.get(mob.getUUID());
		return encounter == null ? null : encounter.snapshot();
	}

	/**
	 * Validated encounter creation for Challenge Entry without touching {@link GuardianData} or normal respawn rules.
	 */
	public static @Nullable Mob createChallengeEncounter(final ServerLevel level, final int floor, final BlockPos pos,
			final TowerRank rank, final @Nullable TowerElement element) {
		if (floor <= 0 || rank == TowerRank.MOB || !level.isLoaded(pos)) {
			return null;
		}
		List<EntityType<? extends Mob>> pool = TowerElites.guardianPool(floor);
		if (pool.isEmpty()) {
			return null;
		}
		RandomSource random = level.getRandom();
		EntityType<? extends Mob> kind = pool.get(random.nextInt(pool.size()));
		Mob mob = kind.create(level, EntitySpawnReason.EVENT);
		if (mob == null) {
			return null;
		}
		mob.snapTo(Vec3.atBottomCenterOf(pos));
		mob.finalizeSpawn(level, level.getCurrentDifficultyAt(pos), EntitySpawnReason.EVENT, null);
		TowerMobs.settle(mob);
		TowerElement resolved = element != null ? element : TowerElement.values()[random.nextInt(TowerElement.values().length)];
		TowerMobs.makeTowerMob(mob, floor, resolved, rank);
		if (!level.addFreshEntity(mob)) {
			mob.discard();
			return null;
		}
		trackIfEligible(mob);
		if (rank == TowerRank.BOSS) {
			TowerElites.showBar(mob);
		}
		return mob;
	}

	private static void clearAll() {
		ENCOUNTERS.clear();
	}

	private static void tick(final MinecraftServer server) {
		if (ENCOUNTERS.isEmpty()) {
			return;
		}
		for (Map.Entry<UUID, Encounter> entry : List.copyOf(ENCOUNTERS.entrySet())) {
			Encounter encounter = entry.getValue();
			ServerLevel level = server.getLevel(encounter.dimension);
			if (level == null) {
				ENCOUNTERS.remove(entry.getKey());
				continue;
			}
			Entity found = level.getEntity(encounter.id);
			if (!(found instanceof Mob mob) || !mob.isAlive() || mob.isRemoved() || !isEligible(mob)) {
				ENCOUNTERS.remove(entry.getKey());
				if (found != null) {
					found.removeTag(TELEGRAPH_TAG);
					found.removeTag(ELITE_TELEGRAPH_TAG);
				}
				continue;
			}
			TowerMobs.State state = TowerMobs.stateOf(mob);
			if (state != null) {
				encounter.element = state.element();
			}
			tickEncounter(level, mob, encounter);
		}
	}

	private static void tickEncounter(final ServerLevel level, final Mob mob, final Encounter encounter) {
		if (encounter.rank == TowerRank.BOSS) {
			boolean belowHalf = mob.getHealth() < mob.getMaxHealth() * ESCALATION_HEALTH_RATIO;
			if (belowHalf && !encounter.escalated) {
				encounter.escalated = true;
				mob.addTag(ESCALATED_AURA_TAG);
			} else if (!belowHalf && encounter.escalated) {
				encounter.escalated = false;
				mob.removeTag(ESCALATED_AURA_TAG);
			}
		}

		if (encounter.telegraphTicks > 0) {
			encounter.telegraphTicks--;
			Vec3 center = encounter.lockedCenter;
			if (center != null && encounter.telegraphTicks > 0 && encounter.telegraphTicks % WARNING_INTERVAL_TICKS == 0) {
				if (encounter.rank == TowerRank.ELITE) {
					FloorAttacks.EliteSignature sig = FloorAttacks.EliteSignature.forElement(encounter.element);
					FloorAttacks.emitWarning(level, center, sig.radius(), sig.warningParticle());
				} else if (encounter.activeBossAttack != null) {
					FloorAttacks.emitBossWarning(level, center, encounter.element, encounter.activeBossAttack);
				}
			}
			if (encounter.telegraphTicks == 0) {
				finishAttack(level, mob, encounter);
			}
			return;
		}

		if (encounter.cooldownTicks > 0) {
			encounter.cooldownTicks--;
			return;
		}

		LivingEntity target = mob.getTarget();
		if (target == null || !target.isAlive() || target.level() != level) {
			return;
		}
		double maxRange = encounter.rank == TowerRank.ELITE ? FloorAttacks.ELITE_RANGE : FloorAttacks.BOSS_RANGE;
		if (mob.distanceToSqr(target) > maxRange * maxRange) {
			return;
		}

		encounter.lockedCenter = target.position();
		if (encounter.rank == TowerRank.ELITE) {
			FloorAttacks.EliteSignature sig = FloorAttacks.EliteSignature.forElement(encounter.element);
			encounter.telegraphTicks = FloorAttacks.ELITE_TELEGRAPH_TICKS;
			mob.addTag(ELITE_TELEGRAPH_TAG);
			FloorAttacks.emitWarning(level, encounter.lockedCenter, sig.radius(), sig.warningParticle());
		} else {
			encounter.activeBossAttack = encounter.nextBossAttack;
			encounter.telegraphTicks = FloorAttacks.BOSS_TELEGRAPH_TICKS;
			mob.addTag(TELEGRAPH_TAG);
			FloorAttacks.emitBossWarning(level, encounter.lockedCenter, encounter.element, encounter.activeBossAttack);
		}
	}

	private static void finishAttack(final ServerLevel level, final Mob mob, final Encounter encounter) {
		Vec3 center = encounter.lockedCenter;
		encounter.lockedCenter = null;
		if (encounter.rank == TowerRank.ELITE) {
			mob.removeTag(ELITE_TELEGRAPH_TAG);
			if (center != null) {
				FloorAttacks.EliteSignature sig = FloorAttacks.EliteSignature.forElement(encounter.element);
				FloorAttacks.resolveEliteSignature(level, mob, center, sig);
			}
			encounter.completedEliteAttacks++;
			encounter.cooldownTicks = FloorAttacks.ELITE_COOLDOWN_TICKS;
			return;
		}

		mob.removeTag(TELEGRAPH_TAG);
		FloorAttacks.BossAttack completed = encounter.activeBossAttack != null ? encounter.activeBossAttack : encounter.nextBossAttack;
		encounter.activeBossAttack = null;
		if (center != null) {
			FloorAttacks.resolveBossAttack(level, mob, center, encounter.element, completed, encounter.escalated);
		}
		encounter.completedBossAttacks.add(completed);
		encounter.nextBossAttack = completed.next();
		encounter.cooldownTicks = encounter.escalated ? FloorAttacks.BOSS_ESCALATED_COOLDOWN_TICKS : FloorAttacks.BOSS_COOLDOWN_TICKS;
	}
}
