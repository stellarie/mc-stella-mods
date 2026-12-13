package com.stella.tower;

import com.stella.tower.colosseum.GuardianKind;
import com.stella.tower.colosseum.Guardians;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;

/**
 * Shared deterministic encounter rig for Track 2 Boss Overhaul GameTests.
 * <p>
 * Mirrors {@link GuardianRig} on a disjoint coordinate band so overhaul suites never collide with existing colosseum
 * rigs. All callbacks run on framework ticks after the arena chunks are entity-ticking, all spawned subjects are
 * tracked by identity, and inventory snapshots stay isolated per test.
 */
final class OverhaulRig {
	static final int HALF = 22;
	static final int ARENA = 16;
	static final int FLOOR_Y = 200;
	static final int HEARTBEAT_TICKS = 5;
	private static final int RADIUS = 3;
	private static final double STURDY_HEALTH = 2000.0;
	private static final int HEADROOM = 14;
	private static final int HOLD_EVERY = 100;
	private static final long WAIT_FOR_TICKING = 300L;
	private static final int FIRST_X = 2_000_000;
	private static final int FIRST_Z = 2_000_000;
	private static final int SPACING = 128;

	final ServerLevel level;
	final BlockPos center;
	private final GameTestHelper helper;
	private final List<Mob> spawned = new ArrayList<>();
	private final List<UUID> subjectIds = new ArrayList<>();
	private final List<ServerPlayer> players = new ArrayList<>();
	private final List<Scheduled> later = new ArrayList<>();
	private final List<Runnable> perTick = new ArrayList<>();
	private Runnable scenario = () -> {
	};
	private boolean started;
	private long startedAt;

	private record Scheduled(long delay, Runnable action, boolean[] done) {
	}

	/** Isolated item-count snapshot for a player inventory or container. */
	static final class InventorySnapshot {
		private final Map<Identifier, Integer> counts;

		private InventorySnapshot(final Map<Identifier, Integer> counts) {
			this.counts = counts;
		}

		static InventorySnapshot of(final Container container) {
			Map<Identifier, Integer> map = new LinkedHashMap<>();
			for (int slot = 0; slot < container.getContainerSize(); slot++) {
				ItemStack stack = container.getItem(slot);
				if (!stack.isEmpty()) {
					Identifier id = BuiltInRegistries.ITEM.getKey(stack.getItem());
					map.merge(id, stack.getCount(), Integer::sum);
				}
			}
			return new InventorySnapshot(map);
		}

		int count(final Item item) {
			return this.counts.getOrDefault(BuiltInRegistries.ITEM.getKey(item), 0);
		}

		int totalItems() {
			int sum = 0;
			for (int value : this.counts.values()) {
				sum += value;
			}
			return sum;
		}
	}

	private OverhaulRig(final GameTestHelper helper, final BlockPos center) {
		this.helper = helper;
		this.level = helper.getLevel();
		this.center = center;
	}

	static OverhaulRig build(final GameTestHelper helper, final int slot) {
		BlockPos center = new BlockPos(((FIRST_X + slot * SPACING) >> 4 << 4) + 8, FLOOR_Y, (FIRST_Z >> 4 << 4) + 8);
		OverhaulRig rig = new OverhaulRig(helper, center);
		rig.hold();
		for (int dx = -RADIUS; dx <= RADIUS; dx++) {
			for (int dz = -RADIUS; dz <= RADIUS; dz++) {
				rig.level.getChunk((center.getX() >> 4) + dx, (center.getZ() >> 4) + dz);
			}
		}
		for (int dx = -HALF; dx <= HALF; dx++) {
			for (int dz = -HALF; dz <= HALF; dz++) {
				for (int dy = 1; dy <= HEADROOM; dy++) {
					BlockPos up = center.offset(dx, dy, dz);
					if (!rig.level.getBlockState(up).isAir()) {
						rig.level.setBlock(up, Blocks.AIR.defaultBlockState(), 2);
					}
				}
				rig.level.setBlock(center.offset(dx, 0, dz), Blocks.STONE.defaultBlockState(), 2);
			}
		}
		helper.onEachTick(rig::pump);
		helper.runBeforeTestEnd(rig::cleanup);
		return rig;
	}

	void ready(final Runnable scenario) {
		this.scenario = scenario;
	}

	void after(final long delay, final Runnable action) {
		this.later.add(new Scheduled(delay, action, new boolean[1]));
	}

	void each(final Runnable action) {
		this.perTick.add(action);
	}

	long elapsed() {
		return this.started ? this.helper.getTick() - this.startedAt : -1L;
	}

	List<UUID> subjectIds() {
		return List.copyOf(this.subjectIds);
	}

	private void pump() {
		long tick = this.helper.getTick();
		if (tick % HOLD_EVERY == 0) {
			hold();
		}
		if (!this.started) {
			this.helper.assertTrue(tick < WAIT_FOR_TICKING, "the overhaul rig's chunks never began to tick");
			if (ticking()) {
				this.started = true;
				this.startedAt = tick;
				for (Entity stale : this.level.getEntities(EntityTypeTest.forClass(Entity.class),
					new AABB(this.center).inflate(HALF + 8, HEADROOM + 20, HALF + 8), entity -> !(entity instanceof ServerPlayer))) {
					stale.discard();
				}
				logState("overhaulRig", "READY", "center=" + this.center + " readyAfter=" + tick);
				this.scenario.run();
			}
			return;
		}
		for (Runnable action : List.copyOf(this.perTick)) {
			action.run();
		}
		for (Scheduled each : List.copyOf(this.later)) {
			if (!each.done()[0] && tick - this.startedAt >= each.delay()) {
				each.done()[0] = true;
				each.action().run();
			}
		}
	}

	private boolean ticking() {
		for (int dx = -HALF; dx <= HALF; dx += HALF) {
			for (int dz = -HALF; dz <= HALF; dz += HALF) {
				if (!this.level.isPositionEntityTicking(this.center.offset(dx, 0, dz))) {
					return false;
				}
			}
		}
		return true;
	}

	private void hold() {
		this.level.getChunkSource().addTicketWithRadius(TicketType.PORTAL, ChunkPos.containing(this.center), RADIUS);
	}

	Guardians.Spawned spawnGuardian(final GuardianKind kind, final int dx, final int dz) {
		BlockPos post = this.center.offset(dx, 1, dz);
		Guardians.Spawned made = Guardians.spawn(this.level, kind, new Guardians.Home(this.center, ARENA, post));
		this.helper.assertTrue(made != null, "the " + kind + " guardian could not be spawned");
		track(made.rider());
		track(made.horse());
		return made;
	}

	Mob spawnEmberTyrant(final int floor, final TowerElement element, final int dx, final int dy, final int dz) {
		Mob blaze = EntityTypes.BLAZE.create(this.level, EntitySpawnReason.EVENT);
		this.helper.assertTrue(blaze != null, "the Ember Tyrant blaze could not be created");
		blaze.setPos(this.center.getX() + dx + 0.5, this.center.getY() + dy, this.center.getZ() + dz + 0.5);
		TowerBosses.settle(new TowerBosses.Raised(blaze, false), floor, element);
		this.level.addFreshEntity(blaze);
		track(blaze);
		return blaze;
	}

	Mob spawnFloorMob(final EntityType<? extends Mob> type, final int floor, final TowerElement element,
			final TowerRank rank, final int dx, final int dz) {
		Mob mob = type.create(this.level, EntitySpawnReason.EVENT);
		this.helper.assertTrue(mob != null, "the floor mob could not be created");
		mob.setPos(this.center.getX() + dx + 0.5, this.center.getY() + 2.0, this.center.getZ() + dz + 0.5);
		TowerMobs.makeTowerMob(mob, floor, element, rank);
		this.level.addFreshEntity(mob);
		track(mob);
		return mob;
	}

	private void track(final Mob mob) {
		this.spawned.add(mob);
		this.subjectIds.add(mob.getUUID());
	}

	ServerPlayer player(final int dx, final int dz, final float yaw) {
		ServerPlayer player = TowerTestSupport.join(this.helper, 1.5, 1.5);
		player.teleportTo(this.level, this.center.getX() + dx + 0.5, this.center.getY() + 1.0, this.center.getZ() + dz + 0.5, Set.of(), yaw, 0.0F, true);
		this.players.add(player);
		return player;
	}

	ServerPlayer sturdy(final ServerPlayer player) {
		player.getAttribute(Attributes.MAX_HEALTH).setBaseValue(STURDY_HEALTH);
		player.setHealth((float) STURDY_HEALTH);
		TowerTestSupport.vulnerable(player);
		return player;
	}

	static void logState(final String test, final String state, final String detail) {
		TowerTestSupport.LOG.info("[BEHAVIOR] test={} STATE {} {}", test, state, detail);
	}

	static void heartbeat(final String test, final long tick, final String detail) {
		if (tick >= 0 && tick % HEARTBEAT_TICKS == 0) {
			TowerTestSupport.LOG.info("[BEHAVIOR] test={} HEARTBEAT tick={} {}", test, tick, detail);
		}
	}

	static void result(final String test, final String outcome) {
		TowerTestSupport.result(test, outcome);
	}

	private void cleanup() {
		for (Mob mob : this.spawned) {
			mob.discard();
		}
		for (ServerPlayer player : this.players) {
			TowerTestSupport.leave(this.helper, player);
		}
	}
}
