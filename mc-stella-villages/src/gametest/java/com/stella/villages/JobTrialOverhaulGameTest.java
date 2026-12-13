package com.stella.villages;

import com.stella.mobs.behavior.EliteState;
import com.stella.villages.data.VillageWorldData;
import com.stella.villages.data.VillageWorldData.MissionKind;
import com.stella.villages.data.VillageWorldData.MissionRecord;
import com.stella.villages.data.VillageWorldData.MissionStatus;
import com.stella.villages.mission.JobTrials;
import com.stella.villages.mission.PendingTrialRewards;
import com.stella.villages.mission.RpgJobs;
import com.stella.villages.mission.TrialExamination;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiFunction;
import java.util.function.Function;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.GameType;

/**
 * Headless GameTests for S04 Job Trial Overhaul:
 * AC13 (offline trial completion persistence), AC14 (reload survival & single delivery to owner),
 * AC15 (retryable grant failure retention), AC16 (environmental death unpaid & retakeable),
 * AC17 (distinct server-side examination cues per job), and read-only next-trial query.
 */
public final class JobTrialOverhaulGameTest {
	private static final class TestRpgShare {
		private final Map<UUID, String> jobs = new ConcurrentHashMap<>();
		private final Map<UUID, Set<Integer>> trials = new ConcurrentHashMap<>();
		private final AtomicBoolean failGrant = new AtomicBoolean(false);

		void install() {
			Function<ServerPlayer, String> get = player -> this.jobs.getOrDefault(player.getUUID(), RpgJobs.NONE);
			BiFunction<ServerPlayer, String, Boolean> choose = (player, job) -> {
				this.jobs.put(player.getUUID(), job);
				return true;
			};
			Function<ServerPlayer, Boolean> grantItems = player -> true;
			BiFunction<ServerPlayer, Integer, Boolean> grantTrial = (player, level) -> {
				if (this.failGrant.get()) {
					return false;
				}
				return !get.apply(player).equals(RpgJobs.NONE)
					&& RpgJobs.isTrialLevel(level)
					&& done(player.getUUID()).add(level);
			};
			Function<ServerPlayer, Set<Integer>> trialsDone = player -> Set.copyOf(done(player.getUUID()));
			FabricLoader.getInstance().getObjectShare().put(
				RpgJobs.SHARE_KEY,
				Map.of("get", get, "choose", choose, "grantItems", grantItems, "grantTrial", grantTrial, "trialsDone", trialsDone)
			);
		}

		void uninstall() {
			FabricLoader.getInstance().getObjectShare().remove(RpgJobs.SHARE_KEY);
		}

		void setJob(final UUID playerId, final String job) {
			this.jobs.put(playerId, job);
		}

		Set<Integer> done(final UUID playerId) {
			return this.trials.computeIfAbsent(playerId, key -> ConcurrentHashMap.newKeySet());
		}

		void setFailGrant(final boolean fail) {
			this.failGrant.set(fail);
		}
	}

	private static void killBoss(final GameTestHelper helper, final Mob boss, final net.minecraft.world.damagesource.DamageSource source) {
		EliteState.setSecondPhaseUsed(boss, true);
		boss.hurtServer(helper.getLevel(), source, 1000000.0F);
	}

	@GameTest(maxTicks = 100, padding = PatrolTestSupport.VILLAGE_PADDING)
	public void offlineEligibleKillPersistsPendingRewardBeforeMissionRemoval(final GameTestHelper helper) {
		String test = "offlineEligibleKillPersistsPendingRewardBeforeMissionRemoval";
		ServerLevel level = helper.getLevel();
		level.getServer().setDifficulty(Difficulty.NORMAL, true);
		JobTrials.register();
		UUID offlineOwnerId = UUID.randomUUID();
		UUID missionId = UUID.randomUUID();
		ServerPlayer killer = helper.makeMockServerPlayerInLevel();
		killer.setGameMode(GameType.SURVIVAL);

		Mob boss = helper.spawn(EntityTypes.SKELETON, 4, 2, 4);
		boss.setNoAi(true);
		BlockPos pos = boss.blockPosition();
		MissionRecord mission = new MissionRecord(
			missionId,
			offlineOwnerId,
			Identifier.parse("minecraft:skeleton"),
			pos,
			Optional.of(boss.getUUID()),
			MissionStatus.ACTIVE,
			Optional.empty(),
			level.dimension(),
			MissionKind.TRIAL,
			RpgJobs.FIRST_TRIAL_LEVEL,
			List.of(boss.getUUID())
		);
		VillageWorldData data = VillageWorldData.get(level);
		data.addMission(mission);

		killBoss(helper, boss, level.damageSources().playerAttack(killer));

		PendingTrialRewards pending = PendingTrialRewards.get(level);
		helper.assertTrue(data.mission(missionId).isEmpty(), "active trial mission should be removed after boss death");
		helper.assertTrue(pending.isPending(missionId), "eligible offline trial completion must persist in PendingTrialRewards");
		List<PendingTrialRewards.Entry> entries = pending.pendingFor(offlineOwnerId);
		helper.assertValueEqual(Integer.valueOf(entries.size()), Integer.valueOf(1), "pending entry count for offline owner");
		PendingTrialRewards.Entry entry = entries.getFirst();
		helper.assertValueEqual(entry.ownerId(), offlineOwnerId, "pending owner UUID");
		helper.assertValueEqual(entry.missionId(), missionId, "pending mission UUID");
		helper.assertValueEqual(Integer.valueOf(entry.trialLevel()), Integer.valueOf(RpgJobs.FIRST_TRIAL_LEVEL), "pending trial level");
		PatrolTestSupport.result(test, "mission=" + missionId + " pending=" + pending.isPending(missionId) + " level=" + entry.trialLevel());
		helper.succeed();
	}

	@GameTest(maxTicks = 100, padding = PatrolTestSupport.VILLAGE_PADDING)
	public void pendingTrialRewardsSurviveReloadAndPayOwnerExactlyOnce(final GameTestHelper helper) {
		String test = "pendingTrialRewardsSurviveReloadAndPayOwnerExactlyOnce";
		ServerLevel level = helper.getLevel();
		TestRpgShare rpg = new TestRpgShare();
		rpg.install();
		try {
			ServerPlayer owner = helper.makeMockServerPlayerInLevel();
			ServerPlayer stranger = helper.makeMockServerPlayerInLevel();
			owner.experienceLevel = RpgJobs.FIRST_TRIAL_LEVEL;
			stranger.experienceLevel = RpgJobs.FIRST_TRIAL_LEVEL;
			rpg.setJob(owner.getUUID(), "fighter");
			rpg.setJob(stranger.getUUID(), "archer");

			UUID missionId = UUID.randomUUID();
			PendingTrialRewards.Entry entry = new PendingTrialRewards.Entry(
				owner.getUUID(), missionId, RpgJobs.FIRST_TRIAL_LEVEL, "fighter"
			);

			// Verify serialization round-trip survives reload.
			PendingTrialRewards scratch = PendingTrialRewards.empty();
			helper.assertTrue(scratch.add(entry), "initial add should succeed");
			CompoundTag saved = scratch.serializeState();
			PendingTrialRewards reloaded = PendingTrialRewards.deserializeState(saved);
			helper.assertTrue(reloaded.isPending(missionId), "pending entry must survive serialize/deserialize");
			PendingTrialRewards.Entry reloadedEntry = reloaded.pendingFor(owner.getUUID()).getFirst();
			helper.assertValueEqual(reloadedEntry.job(), "fighter", "reloaded job identity");
			helper.assertValueEqual(Integer.valueOf(reloadedEntry.trialLevel()), Integer.valueOf(RpgJobs.FIRST_TRIAL_LEVEL), "reloaded trial level");

			// Verify delivery reaches only the owner, exactly once.
			PendingTrialRewards store = PendingTrialRewards.get(level);
			helper.assertTrue(store.add(entry), "store add should succeed");
			helper.assertValueEqual(Integer.valueOf(JobTrials.payPending(stranger)), Integer.valueOf(0), "stranger must not receive owner's reward");
			helper.assertTrue(store.isPending(missionId), "entry must remain pending after stranger login");

			helper.assertValueEqual(Integer.valueOf(JobTrials.payPending(owner)), Integer.valueOf(1), "owner must receive reward once");
			helper.assertTrue(RpgJobs.trialsDone(owner).contains(RpgJobs.FIRST_TRIAL_LEVEL), "owner trial level should be granted");
			helper.assertTrue(!store.isPending(missionId), "entry must be removed after confirmed delivery");
			helper.assertTrue(store.isCompleted(missionId), "mission UUID must be recorded as completed");
			helper.assertTrue(!store.add(entry), "completed mission UUID must be deduplicated");
			helper.assertValueEqual(Integer.valueOf(JobTrials.payPending(owner)), Integer.valueOf(0), "repeat delivery must pay nothing");

			PatrolTestSupport.result(test, "mission=" + missionId + " completed=" + store.isCompleted(missionId));
			helper.succeed();
		} finally {
			rpg.uninstall();
		}
	}

	@GameTest(maxTicks = 100, padding = PatrolTestSupport.VILLAGE_PADDING)
	public void temporaryGrantFailureRetainsPendingRewardForRetry(final GameTestHelper helper) {
		String test = "temporaryGrantFailureRetainsPendingRewardForRetry";
		ServerLevel level = helper.getLevel();
		TestRpgShare rpg = new TestRpgShare();
		ServerPlayer owner = helper.makeMockServerPlayerInLevel();
		owner.experienceLevel = RpgJobs.FIRST_TRIAL_LEVEL;
		UUID missionId = UUID.randomUUID();
		PendingTrialRewards store = PendingTrialRewards.get(level);
		PendingTrialRewards.Entry entry = new PendingTrialRewards.Entry(
			owner.getUUID(), missionId, RpgJobs.FIRST_TRIAL_LEVEL, "mage"
		);
		helper.assertTrue(store.add(entry), "pending entry should be queued");

		try {
			// Case 1: optional RPG integration unavailable.
			rpg.uninstall();
			helper.assertValueEqual(Integer.valueOf(JobTrials.payPending(owner)), Integer.valueOf(0), "unavailable RPG must not grant");
			helper.assertTrue(store.isPending(missionId), "entry must be retained when RPG integration is unavailable");

			// Case 2: RPG integration returns false (temporary grant failure).
			rpg.install();
			rpg.setJob(owner.getUUID(), "mage");
			rpg.setFailGrant(true);
			helper.assertValueEqual(Integer.valueOf(JobTrials.payPending(owner)), Integer.valueOf(0), "failed grant must not remove entry");
			helper.assertTrue(store.isPending(missionId), "entry must be retained after temporary grant failure");

			// Case 3: retry succeeds once RPG grant recovers.
			rpg.setFailGrant(false);
			helper.assertValueEqual(Integer.valueOf(JobTrials.payPending(owner)), Integer.valueOf(1), "retry must deliver reward");
			helper.assertTrue(!store.isPending(missionId), "entry must be removed after confirmed retry delivery");
			helper.assertTrue(RpgJobs.trialsDone(owner).contains(RpgJobs.FIRST_TRIAL_LEVEL), "owner trial must be marked done");

			PatrolTestSupport.result(test, "mission=" + missionId + " retried=true");
			helper.succeed();
		} finally {
			rpg.uninstall();
		}
	}

	@GameTest(maxTicks = 100, padding = PatrolTestSupport.VILLAGE_PADDING)
	public void environmentalTrialDeathRemainsUnpaidAndAllowsRetake(final GameTestHelper helper) {
		String test = "environmentalTrialDeathRemainsUnpaidAndAllowsRetake";
		ServerLevel level = helper.getLevel();
		level.getServer().setDifficulty(Difficulty.NORMAL, true);
		TestRpgShare rpg = new TestRpgShare();
		rpg.install();
		try {
			ServerPlayer owner = helper.makeMockServerPlayerInLevel();
			owner.experienceLevel = RpgJobs.FIRST_TRIAL_LEVEL;
			rpg.setJob(owner.getUUID(), "priest");

			UUID missionId = UUID.randomUUID();
			Mob boss = helper.spawn(EntityTypes.SKELETON, 4, 2, 4);
			boss.setNoAi(true);
			MissionRecord mission = new MissionRecord(
				missionId,
				owner.getUUID(),
				Identifier.parse("minecraft:skeleton"),
				boss.blockPosition(),
				Optional.of(boss.getUUID()),
				MissionStatus.ACTIVE,
				Optional.empty(),
				level.dimension(),
				MissionKind.TRIAL,
				RpgJobs.FIRST_TRIAL_LEVEL,
				List.of(boss.getUUID())
			);
			VillageWorldData data = VillageWorldData.get(level);
			data.addMission(mission);

			// Environmental death (fall damage, no player attacker).
			killBoss(helper, boss, level.damageSources().fall());

			PendingTrialRewards store = PendingTrialRewards.get(level);
			helper.assertTrue(data.mission(missionId).isEmpty(), "mission should be removed after environmental death");
			helper.assertTrue(!store.isPending(missionId), "environmental death must not persist a pending reward");
			helper.assertTrue(!RpgJobs.trialsDone(owner).contains(RpgJobs.FIRST_TRIAL_LEVEL), "environmental death must not pay trial");
			helper.assertValueEqual(JobTrials.offer(owner), OptionalInt.of(RpgJobs.FIRST_TRIAL_LEVEL), "trial must remain offerable for retake");

			PatrolTestSupport.result(test, "mission=" + missionId + " unpaid=true retakeable=true");
			helper.succeed();
		} finally {
			rpg.uninstall();
		}
	}

	@GameTest(maxTicks = 100, padding = PatrolTestSupport.VILLAGE_PADDING)
	public void eachJobExaminationEmitsDistinctServerSideCuesScopedToEncounter(final GameTestHelper helper) {
		String test = "eachJobExaminationEmitsDistinctServerSideCuesScopedToEncounter";
		ServerLevel level = helper.getLevel();
		ServerPlayer owner = helper.makeMockServerPlayerInLevel();
		List<TrialExamination.EmittedCue> emitted = new ArrayList<>();
		TrialExamination.setRecorder(emitted::add);
		try {
			Set<String> instructions = new HashSet<>();
			Set<Identifier> sounds = new HashSet<>();
			Set<Identifier> particles = new HashSet<>();
			for (String job : RpgJobs.JOBS) {
				Mob boss = helper.spawn(EntityTypes.SKELETON, 4, 2, 4);
				boss.setNoAi(true);
				UUID missionId = UUID.randomUUID();
				MissionRecord mission = new MissionRecord(
					missionId,
					owner.getUUID(),
					Identifier.parse("minecraft:skeleton"),
					boss.blockPosition(),
					Optional.of(boss.getUUID()),
					MissionStatus.ACTIVE,
					Optional.empty(),
					level.dimension(),
					MissionKind.TRIAL,
					RpgJobs.FIRST_TRIAL_LEVEL,
					List.of(boss.getUUID())
				);
				TrialExamination.EmittedCue cue = TrialExamination.emit(level, mission, boss, job, owner);
				helper.assertValueEqual(cue.missionId(), missionId, "cue mission scope");
				helper.assertValueEqual(cue.encounterEntityId(), boss.getUUID(), "cue entity scope");
				helper.assertValueEqual(cue.ownerId(), owner.getUUID(), "cue owner scope");
				helper.assertValueEqual(cue.job(), job, "cue job");
				instructions.add(cue.instruction());
				sounds.add(cue.soundId());
				particles.add(cue.particleId());
				boss.discard();
			}
			int expected = RpgJobs.JOBS.size();
			helper.assertValueEqual(Integer.valueOf(emitted.size()), Integer.valueOf(expected), "emitted cue count");
			helper.assertValueEqual(Integer.valueOf(instructions.size()), Integer.valueOf(expected), "distinct examination instructions");
			helper.assertValueEqual(Integer.valueOf(sounds.size()), Integer.valueOf(expected), "distinct examination sounds");
			helper.assertValueEqual(Integer.valueOf(particles.size()), Integer.valueOf(expected), "distinct examination particles");
			PatrolTestSupport.result(test, "jobs=" + expected + " distinctInstructions=" + instructions.size()
				+ " distinctSounds=" + sounds.size() + " distinctParticles=" + particles.size());
			helper.succeed();
		} finally {
			TrialExamination.setRecorder(null);
		}
	}

	@GameTest(maxTicks = 100, padding = PatrolTestSupport.VILLAGE_PADDING)
	public void nextTrialLevelQueryIsReadOnly(final GameTestHelper helper) {
		String test = "nextTrialLevelQueryIsReadOnly";
		TestRpgShare rpg = new TestRpgShare();
		rpg.install();
		try {
			ServerPlayer player = helper.makeMockServerPlayerInLevel();
			player.experienceLevel = RpgJobs.MIN_LEVEL;
			rpg.setJob(player.getUUID(), "archer");

			helper.assertValueEqual(JobTrials.offer(player), OptionalInt.empty(), "player below level 40 has no offerable trial");
			helper.assertValueEqual(JobTrials.nextTrialLevel(player), OptionalInt.of(RpgJobs.FIRST_TRIAL_LEVEL), "nextTrialLevel returns 40");

			rpg.done(player.getUUID()).add(RpgJobs.FIRST_TRIAL_LEVEL);
			int expectedNext = RpgJobs.FIRST_TRIAL_LEVEL + RpgJobs.TRIAL_STEP;
			helper.assertValueEqual(JobTrials.nextTrialLevel(player), OptionalInt.of(expectedNext), "nextTrialLevel advances to 70");

			PatrolTestSupport.result(test, "nextAfter40=" + expectedNext);
			helper.succeed();
		} finally {
			rpg.uninstall();
		}
	}
}
