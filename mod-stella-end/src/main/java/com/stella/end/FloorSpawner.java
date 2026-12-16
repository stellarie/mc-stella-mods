package com.stella.end;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.skeleton.WitherSkeleton;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import org.jspecify.annotations.Nullable;

/**
 * Keeps each floor near a player stocked with hostile mobs. The cap counts a recorded identity set that load and unload
 * events keep, not a box query, so a neighbour's mob never counts and a despawned one stops counting at once.
 */
public final class FloorSpawner {
	/** Hostiles a floor holds. */
	public static final int CAP = 24;
	public static final int INTERVAL = 40;
	public static final int ACTIVE_RANGE = 48;
	public static final double SAFE_DISTANCE = 10.0;
	public static final int BATCH = 4;
	/** The highest floor with a spawner: floor 6 belongs to the boss, which makes its own mobs. */
	public static final int TOP_FLOOR = EndCastle.FLOORS - 1;
	/** Courtyard vanguard Wither Knights: moderate pace, Lv. 100+, capped so the plaza stays tactical. */
	public static final String COURTYARD_KNIGHT_TAG = Factions.PREFIX + "courtyard_knight";
	public static final int COURTYARD_KNIGHT_CAP = 3;
	public static final int COURTYARD_KNIGHT_INTERVAL = 200;
	private static final int ATTEMPTS = 16;

	private static final Map<Integer, Set<UUID>> HOSTILES = new HashMap<>();
	private static final Set<UUID> COURTYARD_KNIGHTS = new LinkedHashSet<>();
	private static int ticks;

	private FloorSpawner() {
	}

	public static void register() {
		ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> record(entity, level, true));
		ServerEntityEvents.ENTITY_UNLOAD.register((entity, level) -> record(entity, level, false));
		ServerTickEvents.END_LEVEL_TICK.register(level -> {
			if (level.dimension().equals(Level.END)) {
				tick(level);
			}
		});
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> reset());
	}

	public static List<Mob> hostiles(final ServerLevel end, final int floor) {
		return live(end, HOSTILES.get(floor));
	}

	/** Forgets every record and restarts the clocks. A server stop does this; a test does it to start clean. */
	public static void reset() {
		HOSTILES.clear();
		COURTYARD_KNIGHTS.clear();
		ticks = 0;
	}

	public static List<Mob> courtyardKnights(final ServerLevel end) {
		return live(end, COURTYARD_KNIGHTS);
	}

	/** Whether a floor works now: a player lives within {@link #ACTIVE_RANGE} blocks of its volume. */
	static boolean active(final ServerLevel end, final int floor) {
		double minY = EndCastle.slabY(floor);
		double maxY = minY + EndCastle.FLOOR_HEIGHT;
		for (ServerPlayer player : end.players()) {
			if (!player.isAlive() || player.isSpectator()) {
				continue;
			}
			double dx = gap(player.getX(), EndCastle.MIN_X, EndCastle.MIN_X + EndCastle.SIZE);
			double dy = gap(player.getY(), minY, maxY);
			double dz = gap(player.getZ(), EndCastle.MIN_Z, EndCastle.MIN_Z + EndCastle.SIZE);
			if (dx * dx + dy * dy + dz * dz <= (double) ACTIVE_RANGE * ACTIVE_RANGE) {
				return true;
			}
		}
		return false;
	}

	private static double gap(final double value, final double low, final double high) {
		return value < low ? low - value : value > high ? value - high : 0.0;
	}

	private static void record(final Entity entity, final ServerLevel level, final boolean loaded) {
		if (!level.dimension().equals(Level.END) || !(entity instanceof Mob)) {
			return;
		}
		if (entity.entityTags().contains(COURTYARD_KNIGHT_TAG)) {
			if (loaded) {
				COURTYARD_KNIGHTS.add(entity.getUUID());
			} else {
				COURTYARD_KNIGHTS.remove(entity.getUUID());
			}
		}
		int floor = EndMobs.floorOf(entity);
		if (floor == 0) {
			return;
		}
		if (loaded) {
			HOSTILES.computeIfAbsent(floor, key -> new LinkedHashSet<>()).add(entity.getUUID());
		} else if (HOSTILES.containsKey(floor)) {
			HOSTILES.get(floor).remove(entity.getUUID());
		}
	}

	private static List<Mob> live(final ServerLevel end, final @Nullable Set<UUID> ids) {
		List<Mob> mobs = new ArrayList<>();
		if (ids != null) {
			for (UUID id : ids) {
				if (end.getEntity(id) instanceof Mob mob && mob.isAlive()) {
					mobs.add(mob);
				}
			}
		}
		return mobs;
	}

	// -- The clock -------------------------------------------------------------------------------------------------

	/** Counts the level's own ticks: the game clock barely moves in a test. */
	private static void tick(final ServerLevel end) {
		if (end.players().isEmpty()) {
			return;
		}
		ticks++;
		if (ticks % INTERVAL == 0) {
			topUp(end);
		}
		if (ticks % COURTYARD_KNIGHT_INTERVAL == 0) {
			topUpCourtyardKnights(end);
		}
	}

	/** Spawns Lv. 100+ Wither Knights at a moderate pace in the Castle Courtyard on floor 1. */
	private static void topUpCourtyardKnights(final ServerLevel end) {
		if (!EndCastles.state(end).built() || !castleLoaded(end) || !active(end, 1)) {
			return;
		}
		if (courtyardKnights(end).size() >= COURTYARD_KNIGHT_CAP) {
			return;
		}
		BlockPos spot = courtyardSpot(end);
		if (spot == null) {
			return;
		}
		WitherSkeleton knight = spawnCourtyardKnight(end, spot);
		if (knight != null) {
			BehaviorLog.info("[END] courtyardKnight spawned at={} level={} active={}", spot, EndLevels.COURTYARD_KNIGHT, courtyardKnights(end).size());
		}
	}

	private static @Nullable BlockPos courtyardSpot(final ServerLevel end) {
		CastleLayout.Rect yard = CastleLayout.COURTYARD;
		int spanX = yard.x1() - yard.x0() + 1;
		int spanZ = yard.z1() - yard.z0() + 1;
		for (int attempt = 0; attempt < ATTEMPTS; attempt++) {
			int lx = yard.x0() + end.getRandom().nextInt(spanX);
			int lz = yard.z0() + end.getRandom().nextInt(spanZ);
			BlockPos feet = new BlockPos(EndCastle.MIN_X + lx, EndCastle.standY(1), EndCastle.MIN_Z + lz);
			if (end.hasChunkAt(feet) && standable(end, feet, 3) && !nearAPlayer(end, feet) && vacant(end, feet)) {
				return feet;
			}
		}
		return null;
	}

	public static @Nullable WitherSkeleton spawnCourtyardKnight(final ServerLevel end, final BlockPos feet) {
		WitherSkeleton knight = EntityTypes.WITHER_SKELETON.create(end, EntitySpawnReason.SPAWNER);
		if (knight == null) {
			return null;
		}
		LevelBridge.claim(knight);
		knight.addTag(COURTYARD_KNIGHT_TAG);
		knight.addTag(EndMobs.FLOOR_TAG + 1);
		knight.setCustomName(Component.literal("Wither Knight"));
		knight.setCustomNameVisible(false);
		knight.snapTo(feet.getX() + 0.5, feet.getY(), feet.getZ() + 0.5, end.getRandom().nextFloat() * 360.0F, 0.0F);
		knight.setPersistenceRequired();
		var scale = knight.getAttribute(Attributes.SCALE);
		if (scale != null) {
			scale.setBaseValue(1.25);
		}
		knight.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.NETHERITE_SWORD));
		knight.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.SHIELD));
		knight.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.NETHERITE_HELMET));
		knight.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.NETHERITE_CHESTPLATE));
		knight.setItemSlot(EquipmentSlot.LEGS, new ItemStack(Items.NETHERITE_LEGGINGS));
		knight.setItemSlot(EquipmentSlot.FEET, new ItemStack(Items.NETHERITE_BOOTS));
		for (EquipmentSlot slot : EquipmentSlot.values()) {
			knight.setDropChance(slot, 0.0F);
		}
		LevelBridge.apply(knight, EndLevels.COURTYARD_KNIGHT);
		if (!end.addFreshEntity(knight)) {
			return null;
		}
		knight.getGoalSelector().addGoal(1, new TeleportChaseGoal(knight));
		knight.getGoalSelector().addGoal(1, new KnightSlashGoal(knight));
		return knight;
	}

	private static void topUp(final ServerLevel end) {
		// Mobs of a chunk that has not loaded yet are not on the record, and a top-up now would overshoot the cap.
		if (!EndCastles.state(end).built() || !castleLoaded(end)) {
			return;
		}
		CastleLayout layout = EndCastles.layout(end);
		for (int floor = 1; floor <= TOP_FLOOR; floor++) {
			if (!active(end, floor)) {
				continue;
			}
			CastleLayout.FloorPlan plan = layout.floor(floor);
			int have = hostiles(end, floor).size();
			int missing = Math.min(BATCH, CAP - have);
			int spawned = 0;
			for (int i = 0; i < missing; i++) {
				EndMobs.Kind kind = EndMobs.pick(floor, end.getRandom().nextInt(EndMobs.ROLLS));
				boolean mounted = kind == EndMobs.Kind.WITHER_SKELETON && EndMobs.rollMount(end.getRandom());
				BlockPos spot = kind == EndMobs.Kind.ARCHER ? ledgeSpot(end, floor, plan) : spot(end, floor, plan, height(kind, mounted));
				if (spot != null && EndMobs.spawn(end, floor, kind, spot, mounted) != null) {
					spawned++;
				}
			}
			if (missing > 0) {
				BehaviorLog.info("[END] topUp floor={} had={} wanted={} spawned={} nowRecorded={}", floor, have, missing, spawned, hostiles(end, floor).size());
			}
		}
	}

	private static boolean castleLoaded(final ServerLevel end) {
		for (int cx = EndCastle.MIN_X >> 4; cx <= (EndCastle.MIN_X + EndCastle.SIZE - 1) >> 4; cx++) {
			for (int cz = EndCastle.MIN_Z >> 4; cz <= (EndCastle.MIN_Z + EndCastle.SIZE - 1) >> 4; cz++) {
				if (!end.hasChunk(cx, cz)) {
					return false;
				}
			}
		}
		return true;
	}

	/** The clear height a spawn needs: a rider on a skeleton horse is nearly three blocks tall, and one block of air is kept over it. */
	private static int height(final EndMobs.Kind kind, final boolean mounted) {
		return switch (kind) {
			case WITHER_SKELETON -> mounted ? 4 : 2;
			case ARCHER -> 2;
			case SHULKER -> 1;
		};
	}

	/** A cell of a ledge of the floor, with the planks under it and clear air over it; null if none turns up. */
	private static @Nullable BlockPos ledgeSpot(final ServerLevel end, final int floor, final CastleLayout.FloorPlan plan) {
		List<CastleLayout.Ledge> ledges = plan.ledges();
		if (ledges.isEmpty()) {
			return null;
		}
		for (int attempt = 0; attempt < ATTEMPTS; attempt++) {
			CastleLayout.Ledge ledge = ledges.get(end.getRandom().nextInt(ledges.size()));
			int i = end.getRandom().nextInt(ledge.length());
			BlockPos feet = new BlockPos(EndCastle.MIN_X + ledge.x(i), EndCastle.standY(floor) + CastleLayout.Ledge.RISE, EndCastle.MIN_Z + ledge.z(i));
			if (end.hasChunkAt(feet) && standable(end, feet, 2) && !nearAPlayer(end, feet) && vacant(end, feet)) {
				return feet;
			}
		}
		return null;
	}

	/** Whether no creature already stands in the cell. */
	private static boolean vacant(final ServerLevel end, final BlockPos feet) {
		return end.getEntitiesOfClass(Mob.class, new net.minecraft.world.phys.AABB(feet).inflate(0.4, 0.0, 0.4).expandTowards(0.0, 1.0, 0.0), Mob::isAlive).isEmpty();
	}

	/** A random spawn cell of the plan with solid ground, clear air, and every player far enough away; null if none turns up. */
	private static @Nullable BlockPos spot(final ServerLevel end, final int floor, final CastleLayout.FloorPlan plan, final int clearance) {
		List<int[]> cells = plan.spawnCells();
		for (int attempt = 0; attempt < ATTEMPTS; attempt++) {
			int[] cell = cells.get(end.getRandom().nextInt(cells.size()));
			BlockPos feet = new BlockPos(EndCastle.MIN_X + cell[0], EndCastle.standY(floor), EndCastle.MIN_Z + cell[1]);
			if (end.hasChunkAt(feet) && standable(end, feet, clearance) && !nearAPlayer(end, feet) && vacant(end, feet)) {
				return feet;
			}
		}
		return null;
	}

	private static boolean standable(final ServerLevel end, final BlockPos feet, final int clearance) {
		if (!end.getBlockState(feet.below()).isFaceSturdy(end, feet.below(), Direction.UP)) {
			return false;
		}
		for (int i = 0; i < clearance; i++) {
			if (!end.getBlockState(feet.above(i)).isAir()) {
				return false;
			}
		}
		return true;
	}

	private static boolean nearAPlayer(final ServerLevel end, final BlockPos feet) {
		for (ServerPlayer player : end.players()) {
			if (player.distanceToSqr(feet.getX() + 0.5, feet.getY(), feet.getZ() + 0.5) < SAFE_DISTANCE * SAFE_DISTANCE) {
				return true;
			}
		}
		return false;
	}
}
