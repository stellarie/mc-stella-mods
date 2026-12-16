package com.stella.nether;

import com.stella.mobs.StellaMobs;
import com.stella.mobs.scaling.SpawnScaling;
import com.stella.mobs.scaling.ThreatState;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.AABB;
import org.jspecify.annotations.Nullable;

/**
 * Allied garrison spawns for The Ashen Dominion:
 *   - Spawns Lv. 75+ Wither Skeletons and Lv. 70+ Blazes in quick succession (2-4 every 45-60 ticks).
 *   - 5% elite chance (never boss-tier reinforcements).
 *   - Cap of 16 active garrison mobs per raid area.
 *   - Shared {@link #RAID_ALLY_TAG} and {@link ServerLivingEntityEvents#ALLOW_DAMAGE} hook ensure
 *     raid allies (garrison mobs and the Blaze Sovereign) never damage or target each other.
 */
public final class RaidSpawns {
	public static final String RAID_ALLY_TAG = "stella_nether_raid_ally";
	public static final String ELITE_GARRISON_TAG = "stella_nether_elite_garrison";

	public static final int MIN_INTERVAL_TICKS = 45;
	public static final int MAX_INTERVAL_TICKS = 60;
	public static final int SPAWN_EVERY_TICKS = MIN_INTERVAL_TICKS;
	public static final int BATCH_MIN = 2;
	public static final int BATCH_MAX = 4;
	public static final int GARRISON_CAP = 16;
	public static final int LOCAL_CAP = GARRISON_CAP;
	public static final double CAP_RANGE = 64.0;
	public static final double ELITE_CHANCE = 0.05;
	public static final int WITHER_MIN_LEVEL = 75;
	public static final int BLAZE_MIN_LEVEL = 70;

	/** A spawn lands this far from the player, never nearer. */
	public static final int MIN_DISTANCE = 14;
	public static final int MAX_DISTANCE = 36;
	/** Columns tried per mob in a batch, and vertical search bounds. */
	public static final int COLUMN_TRIES = 12;
	public static final int SEARCH_UP = 12;
	public static final int SEARCH_DOWN = 24;

	private static int nextSpawnTick = 0;

	private RaidSpawns() {
	}

	public static void register() {
		ServerTickEvents.END_SERVER_TICK.register(RaidSpawns::tick);
		// Zero friendly fire between all raid allies (garrison mobs + Blaze Sovereign), including fireballs, explosions, melee, and AoE.
		ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) -> {
			if (!isRaidAlly(entity)) {
				return true;
			}
			Entity attacker = source.getEntity();
			if (isRaidAlly(attacker)) {
				return false;
			}
			Entity direct = source.getDirectEntity();
			if (isRaidAlly(direct)) {
				return false;
			}
			if (direct instanceof Projectile proj && isRaidAlly(proj.getOwner())) {
				return false;
			}
			return true;
		});
	}

	/** Whether an entity belongs to the allied Ashen Dominion garrison (including the Blaze Sovereign). */
	public static boolean isRaidAlly(final @Nullable Entity entity) {
		if (entity == null) {
			return false;
		}
		return entity.entityTags().contains(RAID_ALLY_TAG) || BlazeSovereign.isSovereign(entity);
	}

	private static void tick(final MinecraftServer server) {
		ServerLevel raid = server.getLevel(RaidTravel.RAID);
		if (raid == null) {
			return;
		}
		int now = server.getTickCount();
		// Periodically clear any accidental raid-ally-on-raid-ally aggro targets.
		if (now % 10 == 0) {
			for (Entity entity : raid.getAllEntities()) {
				if (entity instanceof Mob mob && isRaidAlly(mob) && isRaidAlly(mob.getTarget())) {
					mob.setTarget(null);
				}
			}
		}
		if (now < nextSpawnTick) {
			return;
		}
		RandomSource random = raid.getRandom();
		nextSpawnTick = now + MIN_INTERVAL_TICKS + random.nextInt(MAX_INTERVAL_TICKS - MIN_INTERVAL_TICKS + 1);
		for (ServerPlayer player : List.copyOf(raid.players())) {
			RaidState state = RaidInstance.stateAt(raid, player.blockPosition());
			if (state.active() && !player.isSpectator()) {
				attempt(raid, player.blockPosition(), state.mode(), random);
			}
		}
	}

	/**
	 * Spawns a quick-succession garrison wave (2-4 mobs: Lv. 75+ Wither Skeletons and Lv. 70+ Blazes)
	 * up to {@link #GARRISON_CAP} active garrison mobs, with a 5% elite chance and zero boss-tier rolls.
	 */
	public static List<Mob> attempt(final ServerLevel raid, final BlockPos around, final RaidMode mode, final RandomSource random) {
		List<Mob> spawned = new ArrayList<>();
		int active = countActiveGarrison(raid, around);
		int slots = GARRISON_CAP - active;
		if (slots <= 0) {
			return spawned;
		}
		int batchSize = Math.min(slots, BATCH_MIN + random.nextInt(BATCH_MAX - BATCH_MIN + 1));
		int raidLevel = RaidInstance.mobLevel(mode, RaidInstance.playersOf(raid, mode));
		int run = RaidInstance.state(raid.getServer(), mode).run();

		for (int n = 0; n < batchSize; n++) {
			boolean spawnWither = random.nextBoolean();
			Mob mob = null;
			for (int i = 0; i < COLUMN_TRIES; i++) {
				BlockPos col = column(around, random);
				mob = spawnWither ? spawnGarrisonWither(raid, col, raidLevel, run, random)
					: spawnGarrisonBlaze(raid, col, raidLevel, run, random);
				if (mob != null) {
					break;
				}
			}
			if (mob != null) {
				spawned.add(mob);
			}
		}
		return spawned;
	}

	public static boolean spawnsWithers(final RaidMode mode) {
		return true;
	}

	/** Counts active allied garrison mobs (Wither Skeletons & Blazes) within {@link #CAP_RANGE}. */
	public static int countActiveGarrison(final ServerLevel raid, final BlockPos around) {
		AABB box = new AABB(around).inflate(CAP_RANGE);
		int count = 0;
		for (Mob mob : raid.getEntitiesOfClass(Mob.class, box, m -> m.isAlive() && m.entityTags().contains(RAID_ALLY_TAG) && !BlazeSovereign.isSovereign(m))) {
			count++;
		}
		return count;
	}

	private static @Nullable Mob spawnGarrisonWither(
		final ServerLevel raid,
		final BlockPos column,
		final int raidLevel,
		final int run,
		final RandomSource random
	) {
		BlockPos spot = findFloorSpot(raid, column, SEARCH_UP, SEARCH_DOWN, 3);
		if (spot == null) {
			return null;
		}
		Mob mob = EntityTypes.WITHER_SKELETON.create(raid, EntitySpawnReason.NATURAL);
		if (mob == null) {
			return null;
		}
		configureGarrisonMob(mob, Math.max(WITHER_MIN_LEVEL, raidLevel), run, random);
		mob.snapTo(spot.getX() + 0.5, spot.getY(), spot.getZ() + 0.5, random.nextFloat() * 360.0F, 0.0F);
		return raid.addFreshEntity(mob) ? mob : null;
	}

	private static @Nullable Mob spawnGarrisonBlaze(
		final ServerLevel raid,
		final BlockPos column,
		final int raidLevel,
		final int run,
		final RandomSource random
	) {
		BlockPos spot = findBlazeSpot(raid, column, SEARCH_UP, SEARCH_DOWN);
		if (spot == null) {
			return null;
		}
		Mob mob = EntityTypes.BLAZE.create(raid, EntitySpawnReason.NATURAL);
		if (mob == null) {
			return null;
		}
		configureGarrisonMob(mob, Math.max(BLAZE_MIN_LEVEL, raidLevel), run, random);
		mob.snapTo(spot.getX() + 0.5, spot.getY(), spot.getZ() + 0.5, random.nextFloat() * 360.0F, 0.0F);
		return raid.addFreshEntity(mob) ? mob : null;
	}

	/** Configures level, ally tag, no-boss-roll guard, and optional 5% elite upgrade before entity insertion. */
	private static void configureGarrisonMob(final Mob mob, final int level, final int run, final RandomSource random) {
		// Prevent mod-stella-mobs from rolling boss-tier reinforcements on garrison spawns.
		mob.addTag(StellaMobs.NO_SPAWN_ROLL_TAG);
		mob.addTag(RAID_ALLY_TAG);
		mob.setAttached(ThreatState.TYPE, new ThreatState(level, 0));
		SpawnScaling.apply(mob);
		mob.setAttached(RaidInstance.MOB_LEVELLED, run);

		if (random.nextDouble() < ELITE_CHANCE) {
			mob.addTag(ELITE_GARRISON_TAG);
			AttributeInstance hp = mob.getAttribute(Attributes.MAX_HEALTH);
			if (hp != null) {
				hp.setBaseValue(hp.getBaseValue() * 1.35);
				mob.setHealth(mob.getMaxHealth());
			}
			mob.addEffect(new MobEffectInstance(MobEffects.SPEED, MobEffectInstance.INFINITE_DURATION, 0, false, true));
			mob.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, MobEffectInstance.INFINITE_DURATION, 0, false, true));
		}
	}

	/** A blaze out of the highest lava surface in this column, open air above it; nothing if the column holds none. */
	public static @Nullable Mob blazeAt(final ServerLevel raid, final BlockPos column) {
		return blazeAt(raid, column, SEARCH_UP, SEARCH_DOWN);
	}

	static @Nullable Mob blazeAt(final ServerLevel raid, final BlockPos column, final int up, final int down) {
		for (int dy = up; dy >= -down; dy--) {
			BlockPos lava = column.above(dy);
			if (raid.isLoaded(lava) && raid.getFluidState(lava).is(FluidTags.LAVA) && raid.getFluidState(lava).isSource()
				&& open(raid, lava.above(), 2)) {
				Mob blaze = EntityTypes.BLAZE.create(raid, EntitySpawnReason.NATURAL);
				if (blaze == null) {
					return null;
				}
				blaze.addTag(RAID_ALLY_TAG);
				blaze.snapTo(lava.getX() + 0.5, lava.getY() + 1.0, lava.getZ() + 0.5, 0.0F, 0.0F);
				return raid.addFreshEntity(blaze) ? blaze : null;
			}
		}
		return null;
	}

	/** A wither skeleton on the highest sturdy, dry floor in this column with three blocks of room. */
	public static @Nullable Mob witherAt(final ServerLevel raid, final BlockPos column) {
		return witherAt(raid, column, SEARCH_UP, SEARCH_DOWN);
	}

	static @Nullable Mob witherAt(final ServerLevel raid, final BlockPos column, final int up, final int down) {
		BlockPos spot = findFloorSpot(raid, column, up, down, 3);
		if (spot == null) {
			return null;
		}
		Mob skeleton = EntityTypes.WITHER_SKELETON.create(raid, EntitySpawnReason.NATURAL);
		if (skeleton == null) {
			return null;
		}
		skeleton.addTag(RAID_ALLY_TAG);
		skeleton.snapTo(spot.getX() + 0.5, spot.getY(), spot.getZ() + 0.5, 0.0F, 0.0F);
		return raid.addFreshEntity(skeleton) ? skeleton : null;
	}

	private static @Nullable BlockPos findFloorSpot(final ServerLevel raid, final BlockPos column, final int up, final int down, final int height) {
		for (int dy = up; dy >= -down; dy--) {
			BlockPos floor = column.above(dy);
			if (raid.isLoaded(floor) && raid.getBlockState(floor).isFaceSturdy(raid, floor, Direction.UP) && open(raid, floor.above(), height)) {
				return floor.above();
			}
		}
		return null;
	}

	private static @Nullable BlockPos findBlazeSpot(final ServerLevel raid, final BlockPos column, final int up, final int down) {
		for (int dy = up; dy >= -down; dy--) {
			BlockPos base = column.above(dy);
			if (!raid.isLoaded(base)) {
				continue;
			}
			boolean lava = raid.getFluidState(base).is(FluidTags.LAVA) && raid.getFluidState(base).isSource();
			boolean solid = raid.getBlockState(base).isFaceSturdy(raid, base, Direction.UP);
			if ((lava || solid) && open(raid, base.above(), 2)) {
				return base.above();
			}
		}
		return null;
	}

	private static boolean open(final ServerLevel raid, final BlockPos from, final int height) {
		for (int up = 0; up < height; up++) {
			BlockPos at = from.above(up);
			if (!raid.getBlockState(at).getCollisionShape(raid, at).isEmpty() || !raid.getFluidState(at).isEmpty()) {
				return false;
			}
		}
		return true;
	}

	private static BlockPos column(final BlockPos around, final RandomSource random) {
		double angle = random.nextDouble() * 2.0 * Math.PI;
		double distance = MIN_DISTANCE + random.nextDouble() * (MAX_DISTANCE - MIN_DISTANCE);
		return around.offset((int) Math.round(Math.cos(angle) * distance), 0, (int) Math.round(Math.sin(angle) * distance));
	}
}
