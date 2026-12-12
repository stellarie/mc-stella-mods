package com.stella.nether;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.NetherPortalBlock;
import net.minecraft.world.level.block.WallBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.structure.BuiltinStructures;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureStart;

/**
 * Verifies the ruined blackstone gateway built at each fresh raid arrival in both NORMAL and HARD modes:
 * broken pillars, hanging chains, retaining walls, overhead shelter, portal integrity, walkable exits,
 * unchanged raid site proximity, and preservation on repeated entry.
 */
public class RuinedGatewayGameTest {
	private static final int SCAN_RADIUS = 8;
	private static final int SCAN_HEIGHT = 9;
	private static final Set<Block> BLACKSTONE_FAMILY = Set.of(
		Blocks.BLACKSTONE,
		Blocks.POLISHED_BLACKSTONE,
		Blocks.POLISHED_BLACKSTONE_BRICKS,
		Blocks.CRACKED_POLISHED_BLACKSTONE_BRICKS,
		Blocks.CHISELED_POLISHED_BLACKSTONE,
		Blocks.GILDED_BLACKSTONE,
		Blocks.BLACKSTONE_WALL,
		Blocks.POLISHED_BLACKSTONE_WALL,
		Blocks.POLISHED_BLACKSTONE_BRICK_WALL,
		Blocks.BLACKSTONE_SLAB,
		Blocks.POLISHED_BLACKSTONE_SLAB,
		Blocks.POLISHED_BLACKSTONE_BRICK_SLAB,
		Blocks.BLACKSTONE_STAIRS,
		Blocks.POLISHED_BLACKSTONE_STAIRS,
		Blocks.POLISHED_BLACKSTONE_BRICK_STAIRS
	);

	private static boolean isBlackstoneFamily(final BlockState state) {
		return BLACKSTONE_FAMILY.contains(state.getBlock());
	}

	private static boolean isPortalFrameColumn(final BlockPos exit, final int x, final int z) {
		return z == exit.getZ() && x >= exit.getX() - 1 && x <= exit.getX() + 2;
	}

	private static boolean isPassable(final ServerLevel level, final BlockPos pos) {
		BlockState state = level.getBlockState(pos);
		return state.getFluidState().isEmpty() && state.getCollisionShape(level, pos).isEmpty();
	}

	private record RuinMetrics(int pillars, int distinctHeights, int supportedChains, int unsupportedChains, int retainingWalls) {
		boolean valid() {
			return this.pillars >= 2 && this.distinctHeights >= 2 && this.supportedChains >= 1
				&& this.unsupportedChains == 0 && this.retainingWalls >= 4;
		}
	}

	private static RuinMetrics measureRuins(final ServerLevel raid, final BlockPos arrival, final BlockPos exit) {
		int pillars = 0;
		Set<Integer> heights = new HashSet<>();
		int retainingWalls = 0;
		for (int dx = -SCAN_RADIUS; dx <= SCAN_RADIUS; dx++) {
			for (int dz = -SCAN_RADIUS; dz <= SCAN_RADIUS; dz++) {
				int x = arrival.getX() + dx;
				int z = arrival.getZ() + dz;
				if (isPortalFrameColumn(exit, x, z)) {
					continue;
				}
				int run = 0;
				for (int dy = 0; dy <= SCAN_HEIGHT; dy++) {
					BlockState state = raid.getBlockState(new BlockPos(x, arrival.getY() + dy, z));
					if (isBlackstoneFamily(state)) {
						run++;
					} else {
						break;
					}
				}
				if (run >= 2) {
					pillars++;
					heights.add(run);
				}
				if (Math.abs(dx) >= 2 || Math.abs(dz) >= 2) {
					BlockState low = raid.getBlockState(new BlockPos(x, arrival.getY(), z));
					if (isBlackstoneFamily(low) && (low.getBlock() instanceof WallBlock || run == 1 || run == 2)) {
						retainingWalls++;
					}
				}
			}
		}

		int supportedChains = 0;
		int unsupportedChains = 0;
		for (int dx = -SCAN_RADIUS; dx <= SCAN_RADIUS; dx++) {
			for (int dz = -SCAN_RADIUS; dz <= SCAN_RADIUS; dz++) {
				for (int dy = 0; dy <= SCAN_HEIGHT; dy++) {
					BlockPos pos = new BlockPos(arrival.getX() + dx, arrival.getY() + dy, arrival.getZ() + dz);
					if (!raid.getBlockState(pos).is(Blocks.IRON_CHAIN)) {
						continue;
					}
					BlockPos top = pos;
					while (raid.getBlockState(top.above()).is(Blocks.IRON_CHAIN)) {
						top = top.above();
					}
					BlockPos anchor = top.above();
					BlockState anchorState = raid.getBlockState(anchor);
					boolean supported = !anchorState.isAir() && anchorState.getFluidState().isEmpty()
						&& !anchorState.getCollisionShape(raid, anchor).isEmpty();
					if (supported) {
						supportedChains++;
					} else {
						unsupportedChains++;
					}
				}
			}
		}
		return new RuinMetrics(pillars, heights.size(), supportedChains, unsupportedChains, retainingWalls);
	}

	private record ShelterMetrics(boolean sturdyFloor, boolean clearHeadroom, boolean overheadCanopy, int canopyColumns) {
		boolean valid() {
			return this.sturdyFloor && this.clearHeadroom && this.overheadCanopy && this.canopyColumns >= 5;
		}
	}

	private static ShelterMetrics measureShelter(final ServerLevel raid, final BlockPos arrival) {
		BlockPos floorPos = arrival.below();
		boolean sturdyFloor = raid.getBlockState(floorPos).isFaceSturdy(raid, floorPos, Direction.UP);
		boolean clearHeadroom = raid.getBlockState(arrival).isAir() && raid.getBlockState(arrival.above()).isAir()
			&& isPassable(raid, arrival) && isPassable(raid, arrival.above());
		boolean overheadCanopy = hasBlackstoneCanopyAbove(raid, arrival.getX(), arrival.getY(), arrival.getZ());
		int canopyColumns = 0;
		for (int dx = -1; dx <= 1; dx++) {
			for (int dz = -1; dz <= 1; dz++) {
				if (hasBlackstoneCanopyAbove(raid, arrival.getX() + dx, arrival.getY(), arrival.getZ() + dz)) {
					canopyColumns++;
				}
			}
		}
		return new ShelterMetrics(sturdyFloor, clearHeadroom, overheadCanopy, canopyColumns);
	}

	private static boolean hasBlackstoneCanopyAbove(final ServerLevel raid, final int x, final int arrivalY, final int z) {
		for (int dy = 3; dy <= SCAN_HEIGHT; dy++) {
			BlockPos pos = new BlockPos(x, arrivalY + dy, z);
			BlockState state = raid.getBlockState(pos);
			if (isBlackstoneFamily(state) && state.getFluidState().isEmpty() && !state.getCollisionShape(raid, pos).isEmpty()) {
				return true;
			}
		}
		return false;
	}

	private record PortalMetrics(boolean exitMatches, int obsidianFrame, int activeXPortals, boolean walkableToPortal, boolean returnedToNether) {
		boolean valid() {
			return this.exitMatches && this.obsidianFrame == 14 && this.activeXPortals == 6
				&& this.walkableToPortal && this.returnedToNether;
		}
	}

	private static PortalMetrics measurePortal(final GameTestHelper helper, final ServerPlayer player, final RaidMode mode) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerLevel raid = NetherTestSupport.raid(helper);
		BlockPos arrival = RaidInstance.arrival(server, mode);
		BlockPos exit = RaidInstance.exitPortal(server, mode);
		boolean exitMatches = exit.equals(arrival.offset(0, 1, -5));
		int obsidianFrame = 0;
		int activeXPortals = 0;
		for (int x = -1; x <= 2; x++) {
			for (int y = 0; y <= 4; y++) {
				boolean edge = x == -1 || x == 2 || y == 0 || y == 4;
				BlockPos pos = new BlockPos(exit.getX() + x, exit.getY() - 1 + y, exit.getZ());
				BlockState state = raid.getBlockState(pos);
				if (edge) {
					if (state.is(Blocks.OBSIDIAN)) {
						obsidianFrame++;
					}
				} else if (state.is(Blocks.NETHER_PORTAL) && state.getValue(NetherPortalBlock.AXIS) == Direction.Axis.X) {
					activeXPortals++;
				}
			}
		}
		boolean walkableToPortal = true;
		for (int z = arrival.getZ(); z >= exit.getZ() + 1; z--) {
			BlockPos step = new BlockPos(arrival.getX(), arrival.getY(), z);
			boolean floorSturdy = raid.getBlockState(step.below()).isFaceSturdy(raid, step.below(), Direction.UP);
			if (!floorSturdy || !isPassable(raid, step) || !isPassable(raid, step.above())) {
				walkableToPortal = false;
				break;
			}
		}
		NetherTestSupport.leaveByPortal(helper, player, mode);
		boolean returnedToNether = player.level().dimension().equals(Level.NETHER);
		return new PortalMetrics(exitMatches, obsidianFrame, activeXPortals, walkableToPortal, returnedToNether);
	}

	private static int countWalkableExits(final ServerLevel raid, final BlockPos arrival) {
		Direction[] outward = {Direction.EAST, Direction.WEST, Direction.SOUTH};
		int[] maxDist = {3, 3, 2};
		int open = 0;
		for (int i = 0; i < outward.length; i++) {
			Direction dir = outward[i];
			boolean clear = true;
			for (int dist = 1; dist <= maxDist[i]; dist++) {
				BlockPos step = arrival.relative(dir, dist);
				boolean floorSturdy = raid.getBlockState(step.below()).isFaceSturdy(raid, step.below(), Direction.UP);
				if (!floorSturdy || !isPassable(raid, step) || !isPassable(raid, step.above())) {
					clear = false;
					break;
				}
			}
			if (clear) {
				open++;
			}
		}
		return open;
	}

	private static double nearestStartWithin(
		final ServerLevel raid,
		final ResourceKey<Structure> key,
		final BlockPos from,
		final int maxBlocks
	) {
		Structure structure = raid.registryAccess().lookupOrThrow(Registries.STRUCTURE).getOrThrow(key).value();
		int reach = maxBlocks / 16 + 1;
		double best = Double.POSITIVE_INFINITY;
		for (int dx = -reach; dx <= reach; dx++) {
			for (int dz = -reach; dz <= reach; dz++) {
				int cx = (from.getX() >> 4) + dx;
				int cz = (from.getZ() >> 4) + dz;
				ChunkAccess chunk = raid.getChunk(cx, cz, ChunkStatus.STRUCTURE_STARTS);
				StructureStart start = chunk.getStartForStructure(structure);
				if (start != null && start.isValid()) {
					double x = (cx << 4) + 8 - from.getX();
					double z = (cz << 4) + 8 - from.getZ();
					best = Math.min(best, Math.sqrt(x * x + z * z));
				}
			}
		}
		return best;
	}

	@GameTest(environment = "mod-stella-nether-test:gateway_ruins", maxTicks = 100)
	public void freshNormalAndHardArrivalsBuildRuinedBlackstoneGateway(final GameTestHelper helper) {
		NetherTestSupport.fresh(helper);
		List<ServerPlayer> players = new ArrayList<>();
		try {
			ServerPlayer normalPlayer = NetherTestSupport.enter(helper, RaidMode.NORMAL);
			players.add(normalPlayer);
			ServerPlayer hardPlayer = NetherTestSupport.enter(helper, RaidMode.HARD);
			players.add(hardPlayer);

			MinecraftServer server = helper.getLevel().getServer();
			ServerLevel raid = NetherTestSupport.raid(helper);
			RuinMetrics normal = measureRuins(raid, RaidInstance.arrival(server, RaidMode.NORMAL), RaidInstance.exitPortal(server, RaidMode.NORMAL));
			RuinMetrics hard = measureRuins(raid, RaidInstance.arrival(server, RaidMode.HARD), RaidInstance.exitPortal(server, RaidMode.HARD));

			NetherTestSupport.result("gatewayRuins",
				"normalPillars=" + normal.pillars() + " normalHeights=" + normal.distinctHeights()
					+ " normalChains=" + normal.supportedChains() + "/" + normal.unsupportedChains()
					+ " normalWalls=" + normal.retainingWalls()
					+ " hardPillars=" + hard.pillars() + " hardHeights=" + hard.distinctHeights()
					+ " hardChains=" + hard.supportedChains() + "/" + hard.unsupportedChains()
					+ " hardWalls=" + hard.retainingWalls());
			helper.assertTrue(normal.valid(), "NORMAL gateway ruins incomplete: " + normal);
			helper.assertTrue(hard.valid(), "HARD gateway ruins incomplete: " + hard);
		} finally {
			for (ServerPlayer player : players) {
				NetherTestSupport.leave(helper, player);
			}
		}
		helper.succeed();
	}

	@GameTest(environment = "mod-stella-nether-test:gateway_shelter", maxTicks = 100)
	public void arrivalHasOverheadCanopySafeFootingAndClearHeadroom(final GameTestHelper helper) {
		NetherTestSupport.fresh(helper);
		List<ServerPlayer> players = new ArrayList<>();
		try {
			ServerPlayer normalPlayer = NetherTestSupport.enter(helper, RaidMode.NORMAL);
			players.add(normalPlayer);
			ServerPlayer hardPlayer = NetherTestSupport.enter(helper, RaidMode.HARD);
			players.add(hardPlayer);

			MinecraftServer server = helper.getLevel().getServer();
			ServerLevel raid = NetherTestSupport.raid(helper);
			ShelterMetrics normal = measureShelter(raid, RaidInstance.arrival(server, RaidMode.NORMAL));
			ShelterMetrics hard = measureShelter(raid, RaidInstance.arrival(server, RaidMode.HARD));

			NetherTestSupport.result("gatewayShelter",
				"normalFloor=" + normal.sturdyFloor() + " normalClear=" + normal.clearHeadroom()
					+ " normalCanopy=" + normal.overheadCanopy() + " normalCols=" + normal.canopyColumns()
					+ " hardFloor=" + hard.sturdyFloor() + " hardClear=" + hard.clearHeadroom()
					+ " hardCanopy=" + hard.overheadCanopy() + " hardCols=" + hard.canopyColumns());
			helper.assertTrue(normal.valid(), "NORMAL arrival shelter incomplete: " + normal);
			helper.assertTrue(hard.valid(), "HARD arrival shelter incomplete: " + hard);
		} finally {
			for (ServerPlayer player : players) {
				NetherTestSupport.leave(helper, player);
			}
		}
		helper.succeed();
	}

	@GameTest(environment = "mod-stella-nether-test:gateway_portal", maxTicks = 100)
	public void bothModesKeepExitPortalFrameActiveBlocksWalkablePathAndReturn(final GameTestHelper helper) {
		NetherTestSupport.fresh(helper);
		List<ServerPlayer> players = new ArrayList<>();
		try {
			ServerPlayer normalPlayer = NetherTestSupport.enter(helper, RaidMode.NORMAL);
			players.add(normalPlayer);
			ServerPlayer hardPlayer = NetherTestSupport.enter(helper, RaidMode.HARD);
			players.add(hardPlayer);

			PortalMetrics normal = measurePortal(helper, normalPlayer, RaidMode.NORMAL);
			PortalMetrics hard = measurePortal(helper, hardPlayer, RaidMode.HARD);

			NetherTestSupport.result("gatewayPortal",
				"normalFrame=" + normal.obsidianFrame() + " normalPortals=" + normal.activeXPortals()
					+ " normalWalk=" + normal.walkableToPortal() + " normalReturn=" + normal.returnedToNether()
					+ " hardFrame=" + hard.obsidianFrame() + " hardPortals=" + hard.activeXPortals()
					+ " hardWalk=" + hard.walkableToPortal() + " hardReturn=" + hard.returnedToNether());
			helper.assertTrue(normal.valid(), "NORMAL exit portal check failed: " + normal);
			helper.assertTrue(hard.valid(), "HARD exit portal check failed: " + hard);
		} finally {
			for (ServerPlayer player : players) {
				NetherTestSupport.leave(helper, player);
			}
		}
		helper.succeed();
	}

	@GameTest(environment = "mod-stella-nether-test:gateway_access", maxTicks = 100)
	public void gatewayProvidesWalkableExitsAndPreservesRaidSites(final GameTestHelper helper) {
		NetherTestSupport.fresh(helper);
		List<ServerPlayer> players = new ArrayList<>();
		try {
			ServerPlayer normalPlayer = NetherTestSupport.enter(helper, RaidMode.NORMAL);
			players.add(normalPlayer);
			ServerPlayer hardPlayer = NetherTestSupport.enter(helper, RaidMode.HARD);
			players.add(hardPlayer);

			MinecraftServer server = helper.getLevel().getServer();
			ServerLevel raid = NetherTestSupport.raid(helper);

			BlockPos normalArrival = RaidInstance.arrival(server, RaidMode.NORMAL);
			BlockPos hardArrival = RaidInstance.arrival(server, RaidMode.HARD);
			int normalExits = countWalkableExits(raid, normalArrival);
			int hardExits = countWalkableExits(raid, hardArrival);

			int maxBastionDist = RaidSites.MAX_PAIR_GAP - RaidSites.ARRIVAL_STANDOFF + 1;
			double normalFortress = RaidSiteGameTest.nearestStart(raid, BuiltinStructures.FORTRESS, normalArrival);
			double hardFortress = RaidSiteGameTest.nearestStart(raid, BuiltinStructures.FORTRESS, hardArrival);
			double normalBastion = nearestStartWithin(raid, BuiltinStructures.BASTION_REMNANT, normalArrival, maxBastionDist);
			double hardBastion = nearestStartWithin(raid, BuiltinStructures.BASTION_REMNANT, hardArrival, maxBastionDist);

			boolean normalSiteOk = normalArrival.getY() == RaidInstance.ARRIVAL_Y
				&& RaidInstance.modeAt(normalArrival) == RaidMode.NORMAL
				&& normalFortress <= RaidInstance.FORTRESS_REACH
				&& Double.isFinite(normalBastion)
				&& normalBastion <= maxBastionDist;
			boolean hardSiteOk = hardArrival.getY() == RaidInstance.ARRIVAL_Y
				&& RaidInstance.modeAt(hardArrival) == RaidMode.HARD
				&& hardFortress <= RaidInstance.FORTRESS_REACH
				&& Double.isFinite(hardBastion)
				&& hardBastion <= maxBastionDist;

			NetherTestSupport.result("gatewayAccess",
				String.format("normalExits=%d normalFortress=%.1f normalBastion=%.1f hardExits=%d hardFortress=%.1f hardBastion=%.1f",
					normalExits, normalFortress, normalBastion, hardExits, hardFortress, hardBastion));
			helper.assertTrue(normalExits == 3 && hardExits == 3, "walkable exits normal=" + normalExits + " hard=" + hardExits);
			helper.assertTrue(normalSiteOk, "NORMAL site check failed fortress=" + normalFortress + " bastion=" + normalBastion);
			helper.assertTrue(hardSiteOk, "HARD site check failed fortress=" + hardFortress + " bastion=" + hardBastion);
		} finally {
			for (ServerPlayer player : players) {
				NetherTestSupport.leave(helper, player);
			}
		}
		helper.succeed();
	}

	@GameTest(environment = "mod-stella-nether-test:gateway_repeat", maxTicks = 100)
	public void repeatedEntryPreservesExistingGatewayAndPlayerModifications(final GameTestHelper helper) {
		NetherTestSupport.fresh(helper);
		List<ServerPlayer> players = new ArrayList<>();
		ServerLevel raid = NetherTestSupport.raid(helper);
		BlockPos normalMarker = null;
		BlockPos hardMarker = null;
		BlockState normalOriginal = null;
		BlockState hardOriginal = null;
		try {
			ServerPlayer normalHost = NetherTestSupport.enter(helper, RaidMode.NORMAL);
			players.add(normalHost);
			ServerPlayer hardHost = NetherTestSupport.enter(helper, RaidMode.HARD);
			players.add(hardHost);

			MinecraftServer server = helper.getLevel().getServer();
			BlockPos normalArrival = RaidInstance.arrival(server, RaidMode.NORMAL);
			BlockPos hardArrival = RaidInstance.arrival(server, RaidMode.HARD);
			normalMarker = normalArrival.offset(2, 0, -1);
			hardMarker = hardArrival.offset(2, 0, -1);
			normalOriginal = raid.getBlockState(normalMarker);
			hardOriginal = raid.getBlockState(hardMarker);
			helper.assertTrue(isBlackstoneFamily(normalOriginal), "expected NORMAL gateway pillar block at " + normalMarker + " but found " + normalOriginal);
			helper.assertTrue(isBlackstoneFamily(hardOriginal), "expected HARD gateway pillar block at " + hardMarker + " but found " + hardOriginal);

			raid.setBlock(normalMarker, Blocks.GOLD_BLOCK.defaultBlockState(), Block.UPDATE_CLIENTS);
			raid.setBlock(hardMarker, Blocks.GOLD_BLOCK.defaultBlockState(), Block.UPDATE_CLIENTS);

			ServerPlayer normalGuest = NetherTestSupport.enter(helper, RaidMode.NORMAL);
			players.add(normalGuest);
			ServerPlayer hardGuest = NetherTestSupport.enter(helper, RaidMode.HARD);
			players.add(hardGuest);

			boolean normalKept = raid.getBlockState(normalMarker).is(Blocks.GOLD_BLOCK)
				&& raid.getBlockState(RaidInstance.exitPortal(server, RaidMode.NORMAL)).is(Blocks.NETHER_PORTAL);
			boolean hardKept = raid.getBlockState(hardMarker).is(Blocks.GOLD_BLOCK)
				&& raid.getBlockState(RaidInstance.exitPortal(server, RaidMode.HARD)).is(Blocks.NETHER_PORTAL);
			boolean independent = !normalArrival.equals(hardArrival)
				&& RaidInstance.modeAt(normalArrival) == RaidMode.NORMAL
				&& RaidInstance.modeAt(hardArrival) == RaidMode.HARD;

			NetherTestSupport.result("gatewayRepeat",
				"normalKept=" + normalKept + " hardKept=" + hardKept + " independent=" + independent);
			helper.assertTrue(normalKept, "repeated NORMAL entry overwrote player modification or exit portal");
			helper.assertTrue(hardKept, "repeated HARD entry overwrote player modification or exit portal");
			helper.assertTrue(independent, "NORMAL and HARD arrivals were not independent");
		} finally {
			if (normalMarker != null && normalOriginal != null) {
				raid.setBlock(normalMarker, normalOriginal, Block.UPDATE_CLIENTS);
			}
			if (hardMarker != null && hardOriginal != null) {
				raid.setBlock(hardMarker, hardOriginal, Block.UPDATE_CLIENTS);
			}
			for (ServerPlayer player : players) {
				NetherTestSupport.leave(helper, player);
			}
		}
		helper.succeed();
	}
}
