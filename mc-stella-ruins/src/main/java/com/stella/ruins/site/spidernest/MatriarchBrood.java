package com.stella.ruins.site.spidernest;

import com.stella.ruins.world.BossAttackCycle;
import com.stella.ruins.world.RuinData;
import com.stella.ruins.world.RuinMobs;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Combat controller for the Nest Matriarch's telegraphed destructible egg sacs and leap attack.
 *
 * <p>Reuses {@link EggSacBlock} for temporary encounter sacs placed only at valid, unoccupied
 * positions. Because {@link SacBreaks} only counts positions listed in the core's
 * {@link NestMarkers#SAC} markers, temporary sacs never alter unrelated nest objectives.
 */
public final class MatriarchBrood {
	/** Telegraph duration for brood sac placement (within the 18-25 tick window). */
	public static final int BROOD_TELEGRAPH_TICKS = BossAttackCycle.DEFAULT_TELEGRAPH_TICKS;
	/** Recovery duration after placing brood sacs. */
	public static final int BROOD_RECOVERY_TICKS = BossAttackCycle.DEFAULT_RECOVERY_TICKS;
	/** Telegraph duration for the Matriarch's leap (within the 18-25 tick window). */
	public static final int LEAP_TELEGRAPH_TICKS = BossAttackCycle.DEFAULT_TELEGRAPH_TICKS;
	/** Recovery duration after landing from a leap. */
	public static final int LEAP_RECOVERY_TICKS = 25;
	/** Ticks an intact temporary egg sac incubates before hatching once. */
	public static final int INCUBATION_TICKS = 60;
	/** Temporary sacs placed per brood placement attack. */
	public static final int SAC_COUNT = NestMobs.BROOD_SIZE;
	/** Maximum simultaneous temporary sacs owned by one Matriarch. */
	public static final int MAX_ACTIVE_SACS = 4;
	/** Minimum ticks between brood sac placements for one Matriarch. */
	public static final int BROOD_COOLDOWN_TICKS = 140;
	/** Minimum ticks between leap attacks for one Matriarch. */
	public static final int LEAP_COOLDOWN_TICKS = 100;
	/** Minimum horizontal distance to target to initiate a leap. */
	public static final double LEAP_MIN_RANGE = 3.5;
	/** Maximum horizontal distance to target to initiate a leap. */
	public static final double LEAP_MAX_RANGE = 14.0;
	/** Radius of the marked leap landing impact area. */
	public static final double LEAP_IMPACT_RADIUS = 2.5;
	/** Damage dealt to targets inside the marked leap landing impact area. */
	public static final float LEAP_DAMAGE = 8.0F;

	public static final String ATTACK_BROOD_SAC = "matriarch_brood_sac";
	public static final String ATTACK_LEAP = "matriarch_leap";

	public static final BossAttackCycle.TelegraphCue BROOD_CUE = new BossAttackCycle.TelegraphCue(
		ParticleTypes.ITEM_SLIME,
		SoundEvents.SPIDER_AMBIENT,
		1.4F,
		0.65F,
		1.5
	);

	public static final BossAttackCycle.TelegraphCue LEAP_CUE = new BossAttackCycle.TelegraphCue(
		ParticleTypes.CRIT,
		SoundEvents.SPIDER_HURT,
		1.4F,
		0.7F,
		LEAP_IMPACT_RADIUS
	);

	public static final BossAttackCycle.AttackSpec BROOD_SPEC = BossAttackCycle.AttackSpec.of(
		ATTACK_BROOD_SAC,
		BROOD_TELEGRAPH_TICKS,
		BROOD_RECOVERY_TICKS,
		BROOD_CUE
	);

	public static final BossAttackCycle.AttackSpec LEAP_SPEC = BossAttackCycle.AttackSpec.of(
		ATTACK_LEAP,
		LEAP_TELEGRAPH_TICKS,
		LEAP_RECOVERY_TICKS,
		LEAP_CUE
	);

	/** One temporary egg sac owned by a specific Matriarch. */
	public record TemporarySac(UUID ownerId, BlockPos pos, int placedTick, int hatchTick) {
	}

	private static final int[][] SAC_OFFSETS = {
		{ 2, 0 }, { -2, 0 }, { 0, 2 }, { 0, -2 },
		{ 2, 2 }, { -2, 2 }, { 2, -2 }, { -2, -2 },
		{ 3, 0 }, { -3, 0 }, { 0, 3 }, { 0, -3 }
	};

	private static final BossAttackCycle CYCLE = new BossAttackCycle();
	private static final Map<UUID, Map<BlockPos, TemporarySac>> SACS_BY_OWNER = new ConcurrentHashMap<>();
	private static final Map<BlockPos, UUID> OWNER_BY_SAC = new ConcurrentHashMap<>();
	private static final Map<UUID, Set<UUID>> HATCHLINGS_BY_OWNER = new ConcurrentHashMap<>();
	private static final Map<UUID, Vec3> LOCKED_LEAP_TARGETS = new ConcurrentHashMap<>();
	private static final Map<UUID, Integer> LAST_BROOD_TICK = new ConcurrentHashMap<>();
	private static final Map<UUID, Integer> LAST_LEAP_TICK = new ConcurrentHashMap<>();

	static {
		BossAttackCycle.registerCleanupListener(id -> {
			Map<BlockPos, TemporarySac> owned = SACS_BY_OWNER.remove(id);
			if (owned != null) {
				for (BlockPos pos : owned.keySet()) {
					OWNER_BY_SAC.remove(pos, id);
				}
			}
			HATCHLINGS_BY_OWNER.remove(id);
			LOCKED_LEAP_TARGETS.remove(id);
			LAST_BROOD_TICK.remove(id);
			LAST_LEAP_TICK.remove(id);
		});
	}
	private static final AtomicBoolean REGISTERED = new AtomicBoolean(false);

	private MatriarchBrood() {
	}

	/** Registers death and unload cleanup listeners for Nest Matriarchs. Safe to call multiple times. */
	public static void register() {
		if (!REGISTERED.compareAndSet(false, true)) {
			return;
		}
		ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
			if (entity instanceof Mob mob && mob.level() instanceof ServerLevel level && RuinMobs.kindOf(mob) == NestMobs.NEST_MATRIARCH) {
				cleanup(level, mob.getUUID());
			}
		});
		ServerEntityEvents.ENTITY_UNLOAD.register((entity, level) -> {
			if (entity instanceof Mob mob && RuinMobs.kindOf(mob) == NestMobs.NEST_MATRIARCH) {
				cleanup(level, mob.getUUID());
			}
		});
	}

	/** Shared attack cycle state machine for Matriarch specials. */
	public static BossAttackCycle cycle() {
		return CYCLE;
	}

	/** Current attack cycle state of {@code mother}. */
	public static BossAttackCycle.State stateOf(final Mob mother) {
		return CYCLE.stateOf(mother);
	}

	/** Current attack cycle state of {@code ownerId}. */
	public static BossAttackCycle.State stateOf(final UUID ownerId) {
		return CYCLE.stateOf(ownerId);
	}

	/** Active temporary egg sac positions owned by {@code ownerId}. */
	public static List<BlockPos> sacsOf(final UUID ownerId) {
		Map<BlockPos, TemporarySac> owned = SACS_BY_OWNER.get(ownerId);
		if (owned == null || owned.isEmpty()) {
			return List.of();
		}
		return List.copyOf(owned.keySet());
	}

	/** Owning Matriarch UUID of a temporary sac at {@code pos}, or {@code null} if not tracked. */
	public static @Nullable UUID ownerOfSac(final BlockPos pos) {
		return OWNER_BY_SAC.get(pos.immutable());
	}

	/** Recorded UUIDs of hatchlings actually spawned from temporary sacs owned by {@code ownerId}. */
	public static Set<UUID> hatchlingsOf(final UUID ownerId) {
		Set<UUID> spawned = HATCHLINGS_BY_OWNER.get(ownerId);
		if (spawned == null || spawned.isEmpty()) {
			return Set.of();
		}
		return Set.copyOf(spawned);
	}

	/** Locked leap landing position for {@code ownerId} while telegraphing a leap, or {@code null}. */
	public static @Nullable Vec3 lockedLeapLanding(final UUID ownerId) {
		return LOCKED_LEAP_TARGETS.get(ownerId);
	}

	/** True when {@code pos} is inside world bounds, unoccupied air, untracked, and has solid support below. */
	public static boolean isValidSacPosition(final ServerLevel level, final BlockPos pos) {
		if (!level.isInWorldBounds(pos)) {
			return false;
		}
		if (!level.getBlockState(pos).isAir()) {
			return false;
		}
		if (OWNER_BY_SAC.containsKey(pos.immutable())) {
			return false;
		}
		return !level.getBlockState(pos.below()).getCollisionShape(level, pos.below()).isEmpty();
	}

	/** Advances temporary sac incubation, active attacks, and combat decision-making for {@code mother}. */
	public static void tick(final Mob mother, final ServerLevel level) {
		UUID ownerId = mother.getUUID();
		if (!mother.isAlive() || mother.isRemoved()) {
			cleanup(level, ownerId);
			return;
		}
		tickSacs(mother, level);
		BossAttackCycle.State state = CYCLE.tick(mother, level);
		if (state != BossAttackCycle.State.IDLE) {
			return;
		}
		LOCKED_LEAP_TARGETS.remove(ownerId);

		LivingEntity target = mother.getTarget();
		if (target != null && target.isAlive() && !target.isRemoved()) {
			double dist = mother.position().distanceTo(target.position());
			if (canLeap(ownerId, mother.tickCount) && dist >= LEAP_MIN_RANGE && dist <= LEAP_MAX_RANGE) {
				beginLeap(mother, level, target.position());
				return;
			}
			if (canPlaceBrood(ownerId, mother.tickCount)
				&& sacsOf(ownerId).size() < MAX_ACTIVE_SACS
				&& NestMobs.crawlersNear(level, mother.position()) < NestMobs.CRAWLER_CAP) {
				beginBroodSac(mother, level);
			}
			return;
		}

		if (mother.tickCount >= NestMobs.BROOD_TICKS && mother.tickCount % NestMobs.BROOD_TICKS < RuinMobs.ABILITY_TICKS) {
			NestMobs.brood(mother, level);
		}
	}

	/** Begins a telegraphed brood egg-sac placement attack for {@code mother}. */
	public static boolean beginBroodSac(final Mob mother, final ServerLevel level) {
		UUID ownerId = mother.getUUID();
		boolean started = CYCLE.begin(
			mother,
			level,
			BROOD_SPEC,
			mother.position(),
			(m, lvl, anchor) -> placeBroodSacs(m, lvl, SAC_COUNT)
		);
		if (started) {
			LAST_BROOD_TICK.put(ownerId, mother.tickCount);
		}
		return started;
	}

	/** Locks {@code landingTarget} before launch and begins a telegraphed leap attack for {@code mother}. */
	public static boolean beginLeap(final Mob mother, final ServerLevel level, final Vec3 landingTarget) {
		UUID ownerId = mother.getUUID();
		LOCKED_LEAP_TARGETS.put(ownerId, landingTarget);
		boolean started = CYCLE.begin(
			mother,
			level,
			LEAP_SPEC,
			landingTarget,
			MatriarchBrood::resolveLeap
		);
		if (started) {
			LAST_LEAP_TICK.put(ownerId, mother.tickCount);
		} else {
			LOCKED_LEAP_TARGETS.remove(ownerId);
		}
		return started;
	}

	/**
	 * Places up to {@code count} destructible temporary egg sacs owned by {@code mother} at valid,
	 * unoccupied positions. Returns the positions actually placed.
	 */
	public static List<BlockPos> placeBroodSacs(final Mob mother, final ServerLevel level, final int count) {
		UUID ownerId = mother.getUUID();
		Map<BlockPos, TemporarySac> owned = SACS_BY_OWNER.computeIfAbsent(ownerId, ignored -> new ConcurrentHashMap<>());
		int room = Math.min(count, Math.max(0, MAX_ACTIVE_SACS - owned.size()));
		if (room <= 0) {
			return List.of();
		}
		BlockPos origin = mother.blockPosition();
		List<BlockPos> placed = new ArrayList<>(room);
		int startIndex = level.getRandom().nextInt(SAC_OFFSETS.length);
		for (int i = 0; i < SAC_OFFSETS.length && placed.size() < room; i++) {
			int[] offset = SAC_OFFSETS[(startIndex + i) % SAC_OFFSETS.length];
			BlockPos candidate = findValidSpot(level, origin.offset(offset[0], 0, offset[1]));
			if (candidate == null) {
				continue;
			}
			BlockPos immutable = candidate.immutable();
			level.setBlockAndUpdate(immutable, EggSacBlock.BLOCK.defaultBlockState());
			TemporarySac sac = new TemporarySac(ownerId, immutable, mother.tickCount, mother.tickCount + INCUBATION_TICKS);
			owned.put(immutable, sac);
			OWNER_BY_SAC.put(immutable, ownerId);
			placed.add(immutable);
			level.sendParticles(ParticleTypes.ITEM_SLIME, immutable.getX() + 0.5, immutable.getY() + 0.5, immutable.getZ() + 0.5, 8, 0.25, 0.25, 0.25, 0.04);
		}
		if (!placed.isEmpty()) {
			level.playSound(null, origin, SoundEvents.SLIME_BLOCK_PLACE, SoundSource.HOSTILE, 1.2F, 0.7F);
		}
		return List.copyOf(placed);
	}

	/**
	 * Checks all temporary sacs owned by {@code mother}: removes destroyed sacs without hatching,
	 * and hatches intact sacs once after {@link #INCUBATION_TICKS}.
	 */
	public static int tickSacs(final Mob mother, final ServerLevel level) {
		UUID ownerId = mother.getUUID();
		Map<BlockPos, TemporarySac> owned = SACS_BY_OWNER.get(ownerId);
		if (owned == null || owned.isEmpty()) {
			return 0;
		}
		int hatched = 0;
		for (TemporarySac sac : List.copyOf(owned.values())) {
			BlockPos pos = sac.pos();
			if (!level.getBlockState(pos).is(EggSacBlock.BLOCK)) {
				owned.remove(pos);
				OWNER_BY_SAC.remove(pos, ownerId);
				continue;
			}
			if (mother.tickCount < sac.hatchTick()) {
				continue;
			}
			owned.remove(pos);
			OWNER_BY_SAC.remove(pos, ownerId);
			level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
			level.sendParticles(ParticleTypes.ITEM_SLIME, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, 12, 0.3, 0.3, 0.3, 0.05);
			level.playSound(null, pos, SoundEvents.SLIME_BLOCK_BREAK, SoundSource.HOSTILE, 1.2F, 0.7F);
			if (NestMobs.crawlersNear(level, mother.position()) >= NestMobs.CRAWLER_CAP) {
				continue;
			}
			Mob crawler = NestMobs.BROOD_CRAWLER.spawn(level, Vec3.atBottomCenterOf(pos));
			if (crawler != null && !crawler.isRemoved()) {
				RuinMobs.markSummoned(crawler);
				HATCHLINGS_BY_OWNER.computeIfAbsent(ownerId, ignored -> ConcurrentHashMap.newKeySet()).add(crawler.getUUID());
				attachToCore(level, mother, crawler);
				hatched++;
			}
		}
		if (owned.isEmpty()) {
			SACS_BY_OWNER.remove(ownerId, owned);
		}
		return hatched;
	}

	/**
	 * Removes all temporary encounter egg sacs and attack state owned by {@code ownerId}
	 * without modifying unrelated nest objectives or blocks.
	 */
	public static int cleanup(final ServerLevel level, final UUID ownerId) {
		int removed = 0;
		Map<BlockPos, TemporarySac> owned = SACS_BY_OWNER.remove(ownerId);
		if (owned != null) {
			for (BlockPos pos : owned.keySet()) {
				OWNER_BY_SAC.remove(pos, ownerId);
				if (level.getBlockState(pos).is(EggSacBlock.BLOCK)) {
					level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
					removed++;
				}
			}
		}
		CYCLE.release(ownerId);
		HATCHLINGS_BY_OWNER.remove(ownerId);
		LOCKED_LEAP_TARGETS.remove(ownerId);
		LAST_BROOD_TICK.remove(ownerId);
		LAST_LEAP_TICK.remove(ownerId);
		return removed;
	}

	/** Clears all in-memory tracking tables. Intended for test isolation. */
	public static void clearAll() {
		CYCLE.clear();
		SACS_BY_OWNER.clear();
		OWNER_BY_SAC.clear();
		HATCHLINGS_BY_OWNER.clear();
		LOCKED_LEAP_TARGETS.clear();
		LAST_BROOD_TICK.clear();
		LAST_LEAP_TICK.clear();
	}

	private static void resolveLeap(final Mob mother, final ServerLevel level, final Vec3 lockedLanding) {
		LOCKED_LEAP_TARGETS.remove(mother.getUUID());
		AABB landingBox = mother.getBoundingBox().move(
			lockedLanding.x - mother.getX(),
			lockedLanding.y - mother.getY(),
			lockedLanding.z - mother.getZ()
		);
		if (!level.noCollision(mother, landingBox)) {
			mother.setDeltaMovement(Vec3.ZERO);
			return;
		}
		mother.setPos(lockedLanding.x, lockedLanding.y, lockedLanding.z);
		mother.setDeltaMovement(Vec3.ZERO);
		level.sendParticles(ParticleTypes.CLOUD, lockedLanding.x, lockedLanding.y + 0.2, lockedLanding.z, 16, 0.8, 0.15, 0.8, 0.05);
		level.playSound(null, BlockPos.containing(lockedLanding), SoundEvents.HOSTILE_BIG_FALL, SoundSource.HOSTILE, 1.4F, 0.7F);

		double radiusSqr = LEAP_IMPACT_RADIUS * LEAP_IMPACT_RADIUS;
		AABB area = new AABB(lockedLanding, lockedLanding).inflate(LEAP_IMPACT_RADIUS);
		List<LivingEntity> targets = level.getEntitiesOfClass(
			LivingEntity.class,
			area,
			entity -> entity != mother
				&& entity.isAlive()
				&& !entity.isRemoved()
				&& !RuinMobs.isFoe(entity)
				&& entity.position().distanceToSqr(lockedLanding) <= radiusSqr
		);
		for (LivingEntity victim : targets) {
			victim.hurtServer(level, level.damageSources().mobAttack(mother), LEAP_DAMAGE);
		}
	}

	private static @Nullable BlockPos findValidSpot(final ServerLevel level, final BlockPos base) {
		if (isValidSacPosition(level, base)) {
			return base;
		}
		if (isValidSacPosition(level, base.above())) {
			return base.above();
		}
		if (isValidSacPosition(level, base.below())) {
			return base.below();
		}
		return null;
	}

	private static boolean canPlaceBrood(final UUID ownerId, final int nowTick) {
		Integer last = LAST_BROOD_TICK.get(ownerId);
		return last == null || nowTick < last || nowTick - last >= BROOD_COOLDOWN_TICKS;
	}

	private static boolean canLeap(final UUID ownerId, final int nowTick) {
		Integer last = LAST_LEAP_TICK.get(ownerId);
		return last == null || nowTick < last || nowTick - last >= LEAP_COOLDOWN_TICKS;
	}

	private static void attachToCore(final ServerLevel level, final Mob mother, final Mob crawler) {
		RuinData data = RuinData.get(level);
		BlockPos core = data.coreOf(mother.getUUID());
		RuinData.Entry entry = core == null ? null : data.entry(core);
		if (entry != null) {
			entry.addMob(crawler.getUUID());
		}
	}
}
