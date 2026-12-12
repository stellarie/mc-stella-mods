package com.stella.villages.raid;

import com.stella.villages.McStellaVillages;
import com.stella.villages.data.VillageWorldData;
import com.stella.villages.data.VillageWorldData.VillageRecord;
import com.stella.villages.mission.MissionService;
import com.stella.villages.mission.QuestRewards;
import com.stella.villages.mission.VillageContracts;
import com.stella.villages.patrol.BellRally;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.BossEvent;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.raid.Raider;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Player-triggered village sieges started by sounding a War Horn (goat horn) near a village bell.
 * Runs bounded waves with a bossbar, tracks spawned raider identities and participating players,
 * awards victory rewards and defense credit once, and cleans up on defeat, timeout, or server shutdown.
 */
public final class SiegeWaves {
	public static final double WAR_HORN_BELL_RANGE = 16.0;
	public static final double PARTICIPANT_RANGE = VillageRaids.ATTENDANCE_RANGE;
	public static final int DEFAULT_TOTAL_WAVES = 3;
	public static final int MAX_WAVES = 5;
	public static final int DEFAULT_TIMEOUT_TICKS = 6000;
	public static final int DEFEAT_GRACE_TICKS = 100;
	public static final int VICTORY_STANDING_REWARD = 40;
	public static final int VICTORY_EMERALDS = 16;

	private static final int SPAWN_RING_RADIUS = 10;
	private static final AtomicBoolean REGISTERED = new AtomicBoolean(false);
	private static final Map<UUID, SiegeState> ACTIVE_SIEGES = new ConcurrentHashMap<>();

	private SiegeWaves() {
	}

	/** Terminal outcome of a village siege. */
	public enum Outcome {
		VICTORY,
		DEFEAT,
		TIMEOUT,
		SHUTDOWN
	}

	/** Result status of attempting to trigger a siege with a War Horn. */
	public enum TriggerStatus {
		STARTED,
		ALREADY_ACTIVE,
		NO_BELL_NEARBY,
		NO_VILLAGE,
		NOT_WAR_HORN,
		INVALID_PLAYER
	}

	/** Outcome of a siege trigger attempt. */
	public record TriggerResult(TriggerStatus status, @Nullable SiegeState siege) {
		public boolean started() {
			return this.status == TriggerStatus.STARTED && this.siege != null;
		}
	}

	/** Live and completed state for a single village siege. */
	public static final class SiegeState {
		private final UUID villageId;
		private final ResourceKey<Level> dimension;
		private final BlockPos center;
		private final int totalWaves;
		private final int maxDurationTicks;
		private final ServerBossEvent bossEvent;
		private final Set<UUID> spawnedRaiders = new LinkedHashSet<>();
		private final Set<UUID> waveRaiders = new LinkedHashSet<>();
		private final Set<UUID> participants = new LinkedHashSet<>();
		private final Set<UUID> rewardedPlayers = new LinkedHashSet<>();

		private int currentWave;
		private int currentWaveSpawnCount;
		private int elapsedTicks;
		private int unattendedTicks;
		private boolean active = true;
		private boolean standingAwarded;
		private @Nullable Outcome outcome;

		private SiegeState(
			final UUID villageId,
			final ResourceKey<Level> dimension,
			final BlockPos center,
			final int totalWaves,
			final int maxDurationTicks
		) {
			this.villageId = villageId;
			this.dimension = dimension;
			this.center = center.immutable();
			this.totalWaves = Math.max(1, Math.min(MAX_WAVES, totalWaves));
			this.maxDurationTicks = Math.max(1, maxDurationTicks);
			this.bossEvent = new ServerBossEvent(
				UUID.randomUUID(),
				Component.literal("Village Siege - Wave 1/" + this.totalWaves),
				BossEvent.BossBarColor.RED,
				BossEvent.BossBarOverlay.PROGRESS
			);
			this.bossEvent.setVisible(true);
			this.bossEvent.setProgress(1.0F);
		}

		public UUID villageId() {
			return this.villageId;
		}

		public ResourceKey<Level> dimension() {
			return this.dimension;
		}

		public BlockPos center() {
			return this.center;
		}

		public int totalWaves() {
			return this.totalWaves;
		}

		public int currentWave() {
			return this.currentWave;
		}

		public int elapsedTicks() {
			return this.elapsedTicks;
		}

		public boolean isActive() {
			return this.active;
		}

		public @Nullable Outcome outcome() {
			return this.outcome;
		}

		public Set<UUID> spawnedRaiders() {
			return Collections.unmodifiableSet(new LinkedHashSet<>(this.spawnedRaiders));
		}

		public Set<UUID> waveRaiders() {
			return Collections.unmodifiableSet(new LinkedHashSet<>(this.waveRaiders));
		}

		public Set<UUID> participants() {
			return Collections.unmodifiableSet(new LinkedHashSet<>(this.participants));
		}

		public Set<UUID> rewardedPlayers() {
			return Collections.unmodifiableSet(new LinkedHashSet<>(this.rewardedPlayers));
		}

		public ServerBossEvent bossEvent() {
			return this.bossEvent;
		}
	}

	public static void register() {
		if (!REGISTERED.compareAndSet(false, true)) {
			return;
		}
		UseItemCallback.EVENT.register(SiegeWaves::onUseItem);
		UseBlockCallback.EVENT.register(SiegeWaves::onUseBlock);
		ServerTickEvents.END_LEVEL_TICK.register(SiegeWaves::onLevelTick);
		ServerLifecycleEvents.SERVER_STOPPING.register(SiegeWaves::shutdownAll);
	}

	/** Returns the active siege for a village, if any. */
	public static Optional<SiegeState> activeSiege(final UUID villageId) {
		return Optional.ofNullable(ACTIVE_SIEGES.get(villageId));
	}

	/** Returns the number of currently active sieges across all villages. */
	public static int activeCount() {
		return ACTIVE_SIEGES.size();
	}

	/**
	 * Attempts to trigger a siege when a player uses a War Horn (goat horn) near a village bell.
	 */
	public static TriggerResult tryTriggerWithWarHorn(final ServerPlayer player, final InteractionHand hand) {
		return tryTriggerWithWarHorn(player, hand, null, DEFAULT_TOTAL_WAVES, DEFAULT_TIMEOUT_TICKS);
	}

	/**
	 * Attempts to trigger a siege with a War Horn near a village bell, with explicit wave and timeout bounds.
	 */
	public static TriggerResult tryTriggerWithWarHorn(
		final ServerPlayer player,
		final InteractionHand hand,
		final @Nullable BlockPos clickedBell,
		final int totalWaves,
		final int maxDurationTicks
	) {
		if (player == null || !player.isAlive() || player.isSpectator()) {
			return new TriggerResult(TriggerStatus.INVALID_PLAYER, null);
		}
		ItemStack held = player.getItemInHand(hand);
		if (!held.is(Items.GOAT_HORN)) {
			return new TriggerResult(TriggerStatus.NOT_WAR_HORN, null);
		}
		ServerLevel level = player.level();
		BlockPos bell = clickedBell != null && level.getBlockState(clickedBell).is(Blocks.BELL)
			? clickedBell
			: findNearbyBell(level, player.blockPosition(), (int) WAR_HORN_BELL_RANGE);
		if (bell == null) {
			return new TriggerResult(TriggerStatus.NO_BELL_NEARBY, null);
		}
		Optional<VillageRecord> village = VillageWorldData.get(level)
			.findNearest(level.dimension(), bell)
			.filter(record -> record.anchor().closerThan(bell, BellRally.RALLY_RANGE));
		if (village.isEmpty()) {
			return new TriggerResult(TriggerStatus.NO_VILLAGE, null);
		}
		return trigger(level, village.get(), player, totalWaves, maxDurationTicks);
	}

	/**
	 * Starts a bounded siege at the given village unless one is already active there.
	 */
	public static TriggerResult trigger(
		final ServerLevel level,
		final VillageRecord village,
		final @Nullable ServerPlayer initiator,
		final int totalWaves,
		final int maxDurationTicks
	) {
		SiegeState created = new SiegeState(
			village.id(),
			level.dimension(),
			village.anchor(),
			totalWaves,
			maxDurationTicks
		);
		SiegeState existing = ACTIVE_SIEGES.putIfAbsent(village.id(), created);
		if (existing != null) {
			created.bossEvent.removeAllPlayers();
			created.bossEvent.setVisible(false);
			if (initiator != null) {
				initiator.sendSystemMessage(
					Component.literal("A village siege is already underway here.").withStyle(ChatFormatting.RED),
					true
				);
			}
			return new TriggerResult(TriggerStatus.ALREADY_ACTIVE, existing);
		}

		if (initiator != null && initiator.isAlive() && !initiator.isSpectator()) {
			created.participants.add(initiator.getUUID());
			created.bossEvent.addPlayer(initiator);
		}
		syncParticipants(level, created);
		spawnWave(level, created, 1);
		updateBossBar(level, created);

		McStellaVillages.LOGGER.info(
			"[BEHAVIOR] mod={} event=siege_started village={} center={} waves={} raiders={} initiator={}",
			McStellaVillages.MOD_ID,
			village.id(),
			village.anchor(),
			created.totalWaves,
			created.currentWaveSpawnCount,
			initiator == null ? "none" : initiator.getUUID()
		);
		return new TriggerResult(TriggerStatus.STARTED, created);
	}

	/** Applies a completed siege's verified defense outcome and participants to a defense contract. */
	public static VillageContracts.ContractSpec applyDefenseCredit(
		final VillageWorldData data,
		final VillageRecord village,
		final VillageContracts.ContractSpec contract,
		final SiegeState siege
	) {
		boolean succeeded = siege != null && !siege.isActive() && siege.outcome() == Outcome.VICTORY;
		Set<UUID> verified = succeeded ? siege.participants() : Set.of();
		return VillageContracts.recordDefenseOutcome(data, village, contract, succeeded, verified);
	}

	/** Explicitly ticks a siege once; used by the server tick hook and deterministic tests. */
	public static void tickSiege(final ServerLevel level, final SiegeState state) {
		if (state == null || !state.active || !level.dimension().equals(state.dimension)) {
			return;
		}
		state.elapsedTicks++;
		int nearbyParticipants = syncParticipants(level, state);

		if (state.elapsedTicks >= state.maxDurationTicks) {
			endSiege(level, state, Outcome.TIMEOUT);
			return;
		}

		if (nearbyParticipants == 0) {
			state.unattendedTicks++;
			if (state.unattendedTicks >= DEFEAT_GRACE_TICKS) {
				endSiege(level, state, Outcome.DEFEAT);
				return;
			}
		} else {
			state.unattendedTicks = 0;
		}

		int alive = countAliveWaveRaiders(level, state);
		if (alive == 0) {
			if (state.currentWave < state.totalWaves) {
				spawnWave(level, state, state.currentWave + 1);
				updateBossBar(level, state);
			} else {
				endSiege(level, state, Outcome.VICTORY);
			}
			return;
		}
		updateBossBar(level, state);
	}

	/** Immediately ends an active siege with the given outcome and cleans up state, raiders, and bossbar. */
	public static void endSiege(final ServerLevel level, final SiegeState state, final Outcome outcome) {
		if (state == null || !state.active) {
			return;
		}
		state.active = false;
		state.outcome = outcome;
		ACTIVE_SIEGES.remove(state.villageId, state);

		if (outcome == Outcome.VICTORY) {
			awardVictory(level, state);
		} else {
			discardTrackedRaiders(level, state);
		}

		state.bossEvent.removeAllPlayers();
		state.bossEvent.setVisible(false);

		McStellaVillages.LOGGER.info(
			"[BEHAVIOR] mod={} event=siege_ended village={} outcome={} wave={}/{} participants={} rewarded={}",
			McStellaVillages.MOD_ID,
			state.villageId,
			outcome.name().toLowerCase(Locale.ROOT),
			state.currentWave,
			state.totalWaves,
			state.participants.size(),
			state.rewardedPlayers.size()
		);
	}

	/** Clears all active sieges, discards their raiders, and removes all bossbars on server shutdown. */
	public static void shutdownAll(final @Nullable MinecraftServer server) {
		for (SiegeState state : List.copyOf(ACTIVE_SIEGES.values())) {
			ServerLevel level = server == null ? null : server.getLevel(state.dimension);
			if (level != null) {
				endSiege(level, state, Outcome.SHUTDOWN);
			} else {
				state.active = false;
				state.outcome = Outcome.SHUTDOWN;
				ACTIVE_SIEGES.remove(state.villageId, state);
				state.bossEvent.removeAllPlayers();
				state.bossEvent.setVisible(false);
			}
		}
		ACTIVE_SIEGES.clear();
	}

	private static InteractionResult onUseItem(final Player player, final Level world, final InteractionHand hand) {
		if (!(world instanceof ServerLevel) || !(player instanceof ServerPlayer serverPlayer)) {
			return InteractionResult.PASS;
		}
		if (!player.getItemInHand(hand).is(Items.GOAT_HORN)) {
			return InteractionResult.PASS;
		}
		tryTriggerWithWarHorn(serverPlayer, hand);
		return InteractionResult.PASS;
	}

	private static InteractionResult onUseBlock(
		final Player player,
		final Level world,
		final InteractionHand hand,
		final BlockHitResult hit
	) {
		if (!(world instanceof ServerLevel level) || !(player instanceof ServerPlayer serverPlayer)) {
			return InteractionResult.PASS;
		}
		if (!player.getItemInHand(hand).is(Items.GOAT_HORN)) {
			return InteractionResult.PASS;
		}
		BlockPos pos = hit.getBlockPos();
		if (!level.getBlockState(pos).is(Blocks.BELL)) {
			return InteractionResult.PASS;
		}
		tryTriggerWithWarHorn(serverPlayer, hand, pos, DEFAULT_TOTAL_WAVES, DEFAULT_TIMEOUT_TICKS);
		return InteractionResult.PASS;
	}

	private static void onLevelTick(final ServerLevel level) {
		if (ACTIVE_SIEGES.isEmpty()) {
			return;
		}
		for (SiegeState state : List.copyOf(ACTIVE_SIEGES.values())) {
			if (level.dimension().equals(state.dimension)) {
				tickSiege(level, state);
			}
		}
	}

	private static @Nullable BlockPos findNearbyBell(final ServerLevel level, final BlockPos origin, final int radius) {
		BlockPos nearest = null;
		double bestDistSqr = Double.MAX_VALUE;
		for (int dx = -radius; dx <= radius; dx++) {
			for (int dy = -4; dy <= 4; dy++) {
				for (int dz = -radius; dz <= radius; dz++) {
					BlockPos candidate = origin.offset(dx, dy, dz);
					if (!level.hasChunkAt(candidate) || !level.getBlockState(candidate).is(Blocks.BELL)) {
						continue;
					}
					double distSqr = candidate.distSqr(origin);
					if (distSqr <= (double) radius * radius && distSqr < bestDistSqr) {
						bestDistSqr = distSqr;
						nearest = candidate.immutable();
					}
				}
			}
		}
		return nearest;
	}

	private static int syncParticipants(final ServerLevel level, final SiegeState state) {
		Vec3 anchor = Vec3.atBottomCenterOf(state.center);
		double maxDistSqr = PARTICIPANT_RANGE * PARTICIPANT_RANGE;
		Set<ServerPlayer> inRange = new LinkedHashSet<>();
		for (ServerPlayer player : level.players()) {
			if (player.isAlive() && !player.isSpectator() && player.position().distanceToSqr(anchor) <= maxDistSqr) {
				inRange.add(player);
				state.participants.add(player.getUUID());
				state.bossEvent.addPlayer(player);
			}
		}
		for (ServerPlayer viewer : List.copyOf(state.bossEvent.getPlayers())) {
			if (!inRange.contains(viewer)) {
				state.bossEvent.removePlayer(viewer);
			}
		}
		return inRange.size();
	}

	private static void spawnWave(final ServerLevel level, final SiegeState state, final int wave) {
		state.currentWave = wave;
		state.waveRaiders.clear();

		int pillagers = 3;
		int vindicators = Math.max(0, wave - 1);
		List<Raider> planned = new ArrayList<>(pillagers + vindicators);
		for (int i = 0; i < pillagers; i++) {
			Raider raider = EntityTypes.PILLAGER.create(level, EntitySpawnReason.EVENT);
			if (raider != null) {
				planned.add(raider);
			}
		}
		for (int i = 0; i < vindicators; i++) {
			Raider raider = EntityTypes.VINDICATOR.create(level, EntitySpawnReason.EVENT);
			if (raider != null) {
				planned.add(raider);
			}
		}

		int spawned = 0;
		for (int i = 0; i < planned.size(); i++) {
			Raider raider = planned.get(i);
			double angle = (2.0 * Math.PI * i) / Math.max(1, planned.size());
			double x = state.center.getX() + 0.5 + Math.cos(angle) * SPAWN_RING_RADIUS;
			double y = state.center.getY() + 2.0;
			double z = state.center.getZ() + 0.5 + Math.sin(angle) * SPAWN_RING_RADIUS;
			raider.setPos(x, y, z);
			raider.addTag(McStellaVillages.NO_SPAWN_ROLL_TAG);
			raider.finalizeSpawn(level, level.getCurrentDifficultyAt(raider.blockPosition()), EntitySpawnReason.EVENT, null);
			raider.setCanJoinRaid(false);
			if (level.addFreshEntity(raider)) {
				UUID id = raider.getUUID();
				state.spawnedRaiders.add(id);
				state.waveRaiders.add(id);
				spawned++;
			}
		}
		state.currentWaveSpawnCount = spawned;
	}

	private static int countAliveWaveRaiders(final ServerLevel level, final SiegeState state) {
		int alive = 0;
		for (UUID id : state.waveRaiders) {
			Entity entity = level.getEntity(id);
			if (entity != null && entity.isAlive()) {
				alive++;
			}
		}
		return alive;
	}

	private static void updateBossBar(final ServerLevel level, final SiegeState state) {
		int alive = countAliveWaveRaiders(level, state);
		float progress = state.currentWaveSpawnCount <= 0
			? 0.0F
			: Math.max(0.0F, Math.min(1.0F, (float) alive / state.currentWaveSpawnCount));
		state.bossEvent.setName(Component.literal(
			"Village Siege - Wave " + state.currentWave + "/" + state.totalWaves + " (" + alive + " left)"
		));
		state.bossEvent.setProgress(progress);
	}

	private static void awardVictory(final ServerLevel level, final SiegeState state) {
		VillageWorldData data = VillageWorldData.get(level);
		Optional<VillageRecord> villageOpt = data.village(state.villageId);
		if (!state.standingAwarded && villageOpt.isPresent()) {
			data.addStanding(villageOpt.get(), VICTORY_STANDING_REWARD);
			state.standingAwarded = true;
		}

		for (UUID participantId : state.participants) {
			if (villageOpt.isPresent()) {
				Optional<VillageContracts.ContractSpec> activeDefense = MissionService.activeContract(
					level, participantId, state.villageId, VillageContracts.ContractType.DEFENSE
				);
				if (activeDefense.isPresent()) {
					VillageContracts.ContractSpec credited = applyDefenseCredit(
						data, villageOpt.get(), activeDefense.get(), state
					);
					MissionService.registerActiveContract(level, credited);
				}
			}
			if (!state.rewardedPlayers.add(participantId)) {
				continue;
			}
			ServerPlayer player = level.getServer().getPlayerList().getPlayer(participantId);
			if (player == null) {
				continue;
			}
			grantStack(player, new ItemStack(Items.EMERALD, VICTORY_EMERALDS));
			if (villageOpt.isPresent()) {
				VillageRecord village = villageOpt.get();
				List<ItemStack> loot = QuestRewards.roll(
					level,
					EntityTypes.PILLAGER,
					true,
					0,
					village.rank(),
					village.specialty(),
					level.getRandom()
				);
				for (ItemStack stack : loot) {
					grantStack(player, stack);
				}
			}
			player.sendSystemMessage(
				Component.literal("Village siege repelled! Victory rewards granted.").withStyle(ChatFormatting.GOLD),
				true
			);
		}
	}

	private static void grantStack(final ServerPlayer player, final ItemStack stack) {
		if (stack.isEmpty()) {
			return;
		}
		ItemStack copy = stack.copy();
		if (!player.getInventory().add(copy) && !copy.isEmpty()) {
			player.level().addFreshEntity(new ItemEntity(player.level(), player.getX(), player.getY(), player.getZ(), copy));
		}
	}

	private static void discardTrackedRaiders(final ServerLevel level, final SiegeState state) {
		for (UUID id : state.spawnedRaiders) {
			Entity entity = level.getEntity(id);
			if (entity != null && entity.isAlive()) {
				entity.discard();
			}
		}
	}
}
