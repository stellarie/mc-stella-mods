package com.stella.ruins.site.fallenwatchtower;

import com.stella.ruins.StellaRuins;
import com.stella.ruins.world.Objective;
import com.stella.ruins.world.Progress;
import com.stella.ruins.world.RuinClock;
import com.stella.ruins.world.RuinMobKind;
import com.stella.ruins.world.RuinMobs;
import com.stella.ruins.world.SiteRun;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Kill the whole garrison. The objective spawns one mob at each marker of the tower: the markers decide how many,
 * because the tower has 4 to 6 floors and a breach that costs it posts. Each mob is tagged with the box of the
 * shaft's inside and its own post, so that it cannot be carried out through the breach.
 */
public final class GarrisonObjective implements Objective {
	/** Ticks a living lookout must see a player before it lights the signal. */
	public static final long SIGNAL_TICKS = 600L;
	/** Crossbowmen of the late squad. */
	public static final int LATE_SQUAD = 3;
	/** Reinforcements spawned on the roof when the lower floors clear. */
	public static final int COUNTERATTACK_SQUAD = 2;
	public static final String LOOKOUT_TAG = "mod-stella-ruins.lookout";

	private long seen;
	private long last = -1L;
	private boolean signalled;
	private boolean counterattacked;
	private int totalGarrison;
	private int baseY;
	private int roofY;

	@Override
	public void start(final SiteRun run) {
		this.seen = 0L;
		this.last = -1L;
		this.signalled = false;
		this.counterattacked = false;
		List<BlockPos> low = run.markers(WatchtowerMobs.BOUND_MIN);
		List<BlockPos> high = run.markers(WatchtowerMobs.BOUND_MAX);
		BlockPos a = low.isEmpty() || high.isEmpty() ? null : low.get(0);
		BlockPos b = a == null ? null : high.get(0);
		List<Mob> archers = spawnAll(run, WatchtowerPlan.ARCHER, WatchtowerMobs.WATCH_ARCHER, a, b);
		if (!archers.isEmpty()) {
			archers.get(0).addTag(LOOKOUT_TAG);
		}
		List<Mob> crossbows = spawnAll(run, WatchtowerPlan.CROSSBOW, WatchtowerMobs.TOWER_CROSSBOWMAN, a, b);
		List<Mob> captains = spawnAll(run, WatchtowerPlan.CAPTAIN, WatchtowerMobs.WATCH_CAPTAIN, a, b);
		this.totalGarrison = archers.size() + crossbows.size() + captains.size();
		List<BlockPos> capMarkers = run.markers(WatchtowerPlan.CAPTAIN);
		this.roofY = capMarkers.isEmpty() ? run.core().getY() : capMarkers.get(0).getY();
		int minY = this.roofY;
		for (String name : new String[] {WatchtowerPlan.ARCHER, WatchtowerPlan.CROSSBOW, WatchtowerPlan.CAPTAIN}) {
			for (BlockPos spot : run.markers(name)) {
				minY = Math.min(minY, spot.getY());
			}
		}
		this.baseY = minY;
	}

	private static List<Mob> spawnAll(final SiteRun run, final String marker, final RuinMobKind kind, final BlockPos low, final BlockPos high) {
		List<Mob> spawned = new ArrayList<>();
		for (BlockPos spot : run.markers(marker)) {
			Mob mob = run.spawn(kind, new Vec3(spot.getX() + 0.5, spot.getY(), spot.getZ() + 0.5));
			if (mob != null && low != null) {
				mob.addTag(WatchtowerMobs.garrisonTag(
					Math.min(low.getX(), high.getX()), Math.min(low.getZ(), high.getZ()),
					Math.max(low.getX(), high.getX()), Math.max(low.getZ(), high.getZ()),
					spot.getX(), spot.getY(), spot.getZ()));
			}
			if (mob != null) {
				spawned.add(mob);
			}
		}
		return spawned;
	}

	@Override
	public Progress tick(final SiteRun run) {
		watch(run);
		if (!this.counterattacked && run.alive() > 0 && lowerFloorAlive(run) == 0) {
			counterattack(run);
		}
		return run.alive() == 0 ? Progress.COMPLETE : Progress.RUNNING;
	}

	@Override
	public Hud hud(final SiteRun run) {
		int remaining = run.alive();
		int total = Math.max(this.totalGarrison, remaining);
		float progress = total > 0 ? Math.clamp(1.0F - (float) remaining / total, 0.0F, 1.0F) : 1.0F;
		int floors = occupiedFloors(run).size();
		Component title = Component.translatableWithFallback(
			"objective.mod-stella-ruins.fallen_watchtower.title",
			"Fallen Watchtower (%s garrison, %s floors)",
			remaining, floors);
		Component hint;
		if (this.counterattacked) {
			hint = Component.translatableWithFallback(
				"objective.mod-stella-ruins.fallen_watchtower.hint.counterattack",
				"Rooftop counterattack! Defeat %s remaining across %s floors",
				remaining, floors);
		} else if (remaining > 0 && lowerFloorAlive(run) == 0) {
			hint = Component.translatableWithFallback(
				"objective.mod-stella-ruins.fallen_watchtower.hint.roof",
				"Lower floors clear — take the roof (%s left)",
				remaining);
		} else {
			hint = Component.translatableWithFallback(
				"objective.mod-stella-ruins.fallen_watchtower.hint",
				"Clear %s garrison across %s occupied floors",
				remaining, floors);
		}
		return new Hud(title, hint, progress, remaining > 0);
	}

	private List<Mob> livingGarrison(final SiteRun run) {
		String core = RuinMobs.coreTag(run.core().getX(), run.core().getY(), run.core().getZ());
		return run.level().getEntitiesOfClass(Mob.class, new AABB(run.core()).inflate(WatchtowerPlan.SIZE_Y),
			mob -> mob.isAlive() && mob.entityTags().contains(core));
	}

	private int lowerFloorAlive(final SiteRun run) {
		int roofThreshold = this.roofY > 0 ? this.roofY - 1 : run.core().getY() - 1;
		int count = 0;
		for (Mob mob : livingGarrison(run)) {
			if (mob.blockPosition().getY() < roofThreshold) {
				count++;
			}
		}
		return count;
	}

	private Set<Integer> occupiedFloors(final SiteRun run) {
		Set<Integer> floors = new HashSet<>();
		int roofThreshold = this.roofY > 0 ? this.roofY - 1 : run.core().getY() - 1;
		for (Mob mob : livingGarrison(run)) {
			int y = mob.blockPosition().getY();
			if (y >= roofThreshold) {
				floors.add(-1);
			} else {
				floors.add(Math.max(0, Math.floorDiv(y - this.baseY, WatchtowerPlan.FLOOR_HEIGHT)));
			}
		}
		return floors;
	}

	/** Spawns a one-shot rooftop counterattack once all lower-floor defenders are cleared. */
	private void counterattack(final SiteRun run) {
		this.counterattacked = true;
		List<BlockPos> capMarkers = run.markers(WatchtowerPlan.CAPTAIN);
		BlockPos anchor = capMarkers.isEmpty() ? run.core() : capMarkers.get(0);
		List<BlockPos> low = run.markers(WatchtowerMobs.BOUND_MIN);
		List<BlockPos> high = run.markers(WatchtowerMobs.BOUND_MAX);
		BlockPos a = low.isEmpty() || high.isEmpty() ? null : low.get(0);
		BlockPos b = a == null ? null : high.get(0);
		int spawned = 0;
		for (int i = 0; i < COUNTERATTACK_SQUAD; i++) {
			RuinMobKind kind = (i & 1) == 0 ? WatchtowerMobs.TOWER_CROSSBOWMAN : WatchtowerMobs.WATCH_ARCHER;
			Mob mob = run.spawn(kind, new Vec3(anchor.getX() + 0.5, anchor.getY(), anchor.getZ() + 0.5));
			if (mob != null) {
				if (a != null) {
					mob.addTag(WatchtowerMobs.garrisonTag(
						Math.min(a.getX(), b.getX()), Math.min(a.getZ(), b.getZ()),
						Math.max(a.getX(), b.getX()), Math.max(a.getZ(), b.getZ()),
						anchor.getX(), anchor.getY(), anchor.getZ()));
				}
				spawned++;
			}
		}
		this.totalGarrison += spawned;
		for (ServerPlayer player : run.playersNear()) {
			player.sendOverlayMessage(Component.translatableWithFallback(
				"message.mod-stella-ruins.watchtower.counterattack",
				"The lower floors are clear — a counterattack rallies on the roof!"));
		}
		StellaRuins.LOGGER.info("[RUINS] watchtower core={} rooftop counterattack spawned={}", run.core().toShortString(), spawned);
	}

	/** Counts the ticks a living lookout has a player in sight. At {@link #SIGNAL_TICKS} it lights the signal once. */
	private void watch(final SiteRun run) {
		long now = RuinClock.now(run.level());
		long gone = this.last < 0L ? 0L : Math.max(0L, now - this.last);
		this.last = now;
		if (this.signalled || !lookoutAlive(run) || run.playersNear().isEmpty()) {
			return;
		}
		this.seen += gone;
		if (this.seen >= SIGNAL_TICKS) {
			signal(run);
		}
	}

	private static boolean lookoutAlive(final SiteRun run) {
		String core = RuinMobs.coreTag(run.core().getX(), run.core().getY(), run.core().getZ());
		return !run.level().getEntitiesOfClass(Mob.class, new AABB(run.core()).inflate(WatchtowerPlan.SIZE_Y),
			mob -> mob.isAlive() && mob.entityTags().contains(LOOKOUT_TAG) && mob.entityTags().contains(core)).isEmpty();
	}

	/** The signal fire burns on the roof and a squad of crossbowmen arrives at the foot of the tower. */
	private void signal(final SiteRun run) {
		this.signalled = true;
		for (BlockPos roof : run.markers(WatchtowerPlan.CAPTAIN)) {
			if (run.level().getBlockState(roof).isAir()) {
				run.level().setBlock(roof, Blocks.SOUL_CAMPFIRE.defaultBlockState(), 3);
			}
			break;
		}
		BlockPos core = run.core();
		for (int i = 0; i < LATE_SQUAD; i++) {
			double angle = i * Math.PI * 2.0 / LATE_SQUAD;
			run.spawn(WatchtowerMobs.TOWER_CROSSBOWMAN, new Vec3(core.getX() + 0.5 + Math.cos(angle) * 3.0, core.getY() + 1.0, core.getZ() + 0.5 + Math.sin(angle) * 3.0));
		}
		for (ServerPlayer player : run.playersNear()) {
			player.sendOverlayMessage(Component.translatableWithFallback("message.mod-stella-ruins.watchtower.signal", "A fire flares on the roof. A squad rides for the gate."));
		}
		StellaRuins.LOGGER.info("[RUINS] watchtower core={} signal lit, late squad {}", core.toShortString(), LATE_SQUAD);
	}

	@Override
	public CompoundTag save() {
		CompoundTag tag = new CompoundTag();
		tag.putLong("seen", this.seen);
		tag.putLong("last", this.last);
		tag.putBoolean("signalled", this.signalled);
		tag.putBoolean("counterattacked", this.counterattacked);
		tag.putInt("totalGarrison", this.totalGarrison);
		tag.putInt("baseY", this.baseY);
		tag.putInt("roofY", this.roofY);
		return tag;
	}

	@Override
	public void load(final CompoundTag tag) {
		this.seen = tag.getLongOr("seen", 0L);
		this.last = tag.getLongOr("last", -1L);
		this.signalled = tag.getBooleanOr("signalled", false);
		this.counterattacked = tag.getBooleanOr("counterattacked", false);
		this.totalGarrison = tag.getIntOr("totalGarrison", 0);
		this.baseY = tag.getIntOr("baseY", 0);
		this.roofY = tag.getIntOr("roofY", 0);
	}
}
