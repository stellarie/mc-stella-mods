package com.stella.villages;

import com.stella.villages.data.VillageProgression;
import com.stella.villages.data.VillageWorldData;
import com.stella.villages.patrol.BellRally;
import com.stella.villages.patrol.VillageAura;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.UUID;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Surprise, villages: ringing a village's bell rallies its whole patrol, once a minute, and a bell that
 * belongs to no village rallies nobody.
 */
public class BellRallyGameTest {
	private static final Map<BlockPos, List<List<UUID>>> RALLIES = new ConcurrentHashMap<>();
	private static final Map<BlockPos, List<String>> REFUSALS = new ConcurrentHashMap<>();
	private static final Map<BlockPos, List<String>> FEEDBACK = new ConcurrentHashMap<>();
	private static final Map<BlockPos, List<AuraPulse>> AURAS = new ConcurrentHashMap<>();

	private record AuraPulse(VillageAura.AuraSpec spec, List<UUID> recipients) {
	}

	static {
		BellRally.setRecorder(new BellRally.Recorder() {
			@Override
			public void rallied(final BlockPos bell, final UUID villageId, final List<UUID> members) {
				RALLIES.computeIfAbsent(bell, key -> new CopyOnWriteArrayList<>()).add(List.copyOf(members));
			}

			@Override
			public void refused(final BlockPos bell, final UUID villageId, final String reason) {
				REFUSALS.computeIfAbsent(bell, key -> new CopyOnWriteArrayList<>()).add(reason);
			}

			@Override
			public void feedback(final BlockPos bell, final UUID villageId, final String summary) {
				FEEDBACK.computeIfAbsent(bell, key -> new CopyOnWriteArrayList<>()).add(summary);
			}

			@Override
			public void auraApplied(
				final BlockPos bell,
				final UUID villageId,
				final VillageAura.AuraSpec spec,
				final List<UUID> recipients
			) {
				AURAS.computeIfAbsent(bell, key -> new CopyOnWriteArrayList<>()).add(new AuraPulse(spec, List.copyOf(recipients)));
			}
		});
	}

	@GameTest(maxTicks = 200, padding = PatrolTestSupport.VILLAGE_PADDING)
	public void ringingTheVillageBellRalliesTheWholePatrol(final GameTestHelper helper) {
		String test = "ringingTheVillageBellRalliesTheWholePatrol";
		if (!PatrolTestSupport.loadVillage(helper, test, false)) {
			return;
		}

		BlockPos bell = PatrolTestSupport.anchor(helper);
		List<Mob> patrol = PatrolTestSupport.patrols(helper);
		// The scatter is random, so one member is set down beyond the radius for the rally to fetch.
		int radius = com.stella.villages.patrol.PatrolService.HEAD_BELL_RADIUS;
		Mob straggler = patrol.stream().filter(mob -> com.stella.villages.patrol.PatrolState.role(mob)
			!= com.stella.villages.patrol.PatrolState.Role.HEAD).findFirst().orElse(null);
		helper.assertTrue(straggler != null, "the patrol has no member besides the head");
		BlockPos far = bell.offset(2 * radius, 0, 0);
		helper.getLevel().setBlockAndUpdate(far.below(), net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
		helper.getLevel().setBlockAndUpdate(far, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
		helper.getLevel().setBlockAndUpdate(far.above(), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
		straggler.teleportTo(far.getX() + 0.5, far.getY(), far.getZ() + 0.5);
		double farthestBefore = patrol.stream().mapToDouble(mob -> mob.distanceToSqr(Vec3.atCenterOf(bell))).max().orElse(0.0);
		helper.assertTrue(farthestBefore > radius * radius, "no patrol member started beyond the bell guard radius");
		ring(helper, bell);
		List<List<UUID>> rallies = RALLIES.getOrDefault(bell, List.of());
		helper.assertTrue(rallies.size() == 1, "the bell made " + rallies.size() + " rallies");
		Set<UUID> rallied = Set.copyOf(rallies.get(0));
		helper.assertTrue(!patrol.isEmpty() && patrol.stream().allMatch(mob -> rallied.contains(mob.getUUID())), "the rally left out patrol members: " + patrol.size() + " vs " + rallied.size());
		for (Mob member : patrol) {
			MobEffectInstance speed = member.getEffect(MobEffects.SPEED);
			MobEffectInstance strength = member.getEffect(MobEffects.STRENGTH);
			helper.assertTrue(speed != null && strength != null && speed.getAmplifier() == 1 && strength.getAmplifier() == 1
				&& speed.getDuration() >= 6000 && strength.getDuration() >= 6000
				&& member.distanceToSqr(Vec3.atCenterOf(bell)) <= radius * radius,
				PatrolTestSupport.typeId(member) + " was not teleported and strengthened: " + speed + " " + strength);
		}
		PatrolTestSupport.result(test, "rallied=" + rallied.size() + " patrol=" + patrol.size());
		helper.succeed();
	}

	@GameTest(maxTicks = 200, padding = PatrolTestSupport.VILLAGE_PADDING)
	public void aSecondRingRefreshesThePatrol(final GameTestHelper helper) {
		String test = "aSecondRingRefreshesThePatrol";
		if (!PatrolTestSupport.loadVillage(helper, test, false)) {
			return;
		}

		BlockPos bell = PatrolTestSupport.anchor(helper);
		ring(helper, bell);
		ring(helper, bell);
		helper.assertTrue(RALLIES.getOrDefault(bell, List.of()).size() == 2,
			"two rings made " + RALLIES.getOrDefault(bell, List.of()).size() + " rallies");
		PatrolTestSupport.result(test, "rallies=2 refusals=" + REFUSALS.get(bell));
		helper.succeed();
	}

	// Padded like the village tests, so a neighbour's village anchor is always past the rally range.
	@GameTest(maxTicks = 60, padding = PatrolTestSupport.VILLAGE_PADDING)
	public void aBellWithNoVillageRalliesNobody(final GameTestHelper helper) {
		helper.setBlock(2, 0, 2, Blocks.STONE);
		helper.setBlock(2, 1, 2, Blocks.BELL);
		BlockPos bell = helper.absolutePos(new BlockPos(2, 1, 2));
		ring(helper, bell);
		helper.assertTrue(!RALLIES.containsKey(bell), "a bell outside any village rallied a patrol");
		PatrolTestSupport.result("aBellWithNoVillageRalliesNobody", "rallies=0");
		helper.succeed();
	}

	@GameTest(maxTicks = 200, padding = PatrolTestSupport.VILLAGE_PADDING)
	public void ringingBellReportsSpecialtyStandingAndRankProgress(final GameTestHelper helper) {
		String test = "ringingBellReportsSpecialtyStandingAndRankProgress";
		if (!PatrolTestSupport.loadVillage(helper, test, false)) {
			return;
		}

		BlockPos bell = PatrolTestSupport.anchor(helper);
		VillageWorldData data = VillageWorldData.get(helper.getLevel());
		VillageWorldData.VillageRecord village = data.findNearest(helper.getLevel().dimension(), bell).orElseThrow();
		data.setSpecialty(village, VillageProgression.Specialty.MASTER_FORGE);
		data.setStanding(village, 120);

		ring(helper, bell);
		List<String> summaries = FEEDBACK.getOrDefault(bell, List.of());
		helper.assertTrue(!summaries.isEmpty(), "expected progression feedback when ringing the village bell");
		String summary = summaries.get(summaries.size() - 1);
		helper.assertTrue(summary.equals(village.progressSummary()),
			"expected summary " + village.progressSummary() + " but got " + summary);
		helper.assertTrue(summary.contains(VillageProgression.Specialty.MASTER_FORGE.displayName())
			&& summary.contains(VillageProgression.Rank.SETTLEMENT.displayName())
			&& summary.contains("120/" + VillageProgression.Rank.STRONGHOLD.minStanding()),
			"summary missed specialty, rank, or next-tier progress: " + summary);
		PatrolTestSupport.result(test, "summary=" + summary);
		helper.succeed();
	}

	@GameTest(maxTicks = 200, padding = PatrolTestSupport.VILLAGE_PADDING)
	public void specialtyAurasGrantDistinctEffectsAndScaleWithRank(final GameTestHelper helper) {
		String test = "specialtyAurasGrantDistinctEffectsAndScaleWithRank";
		if (!PatrolTestSupport.loadVillage(helper, test, false)) {
			return;
		}

		BlockPos bell = PatrolTestSupport.anchor(helper);
		VillageWorldData data = VillageWorldData.get(helper.getLevel());
		VillageWorldData.VillageRecord village = data.findNearest(helper.getLevel().dimension(), bell).orElseThrow();
		Set<Holder<MobEffect>> seenEffects = new HashSet<>();

		for (VillageProgression.Specialty specialty : VillageProgression.Specialty.values()) {
			data.setSpecialty(village, specialty);
			data.setStanding(village, VillageProgression.Rank.OUTPOST.minStanding());
			ServerPlayer tier1Player = ring(helper, bell);
			VillageAura.AuraSpec tier1Spec = VillageAura.specFor(specialty, VillageProgression.Rank.OUTPOST);
			MobEffectInstance tier1Effect = tier1Player.getEffect(tier1Spec.effect());
			helper.assertTrue(tier1Effect != null
				&& tier1Effect.getAmplifier() == tier1Spec.amplifier()
				&& tier1Effect.getDuration() >= tier1Spec.durationTicks() - 2,
				"missing Tier 1 aura for " + specialty + ": " + tier1Effect);
			seenEffects.add(tier1Spec.effect());

			data.setStanding(village, VillageProgression.Rank.CITADEL.minStanding());
			ServerPlayer tier5Player = ring(helper, bell);
			VillageAura.AuraSpec tier5Spec = VillageAura.specFor(specialty, VillageProgression.Rank.CITADEL);
			MobEffectInstance tier5Effect = tier5Player.getEffect(tier5Spec.effect());
			helper.assertTrue(tier5Effect != null
				&& tier5Effect.getAmplifier() == tier5Spec.amplifier()
				&& tier5Effect.getDuration() >= tier5Spec.durationTicks() - 2,
				"missing Tier 5 aura for " + specialty + ": " + tier5Effect);
			helper.assertTrue(tier5Spec.amplifier() > tier1Spec.amplifier()
				&& tier5Spec.durationTicks() > tier1Spec.durationTicks()
				&& tier5Spec.radius() > tier1Spec.radius(),
				"Tier 5 aura did not scale above Tier 1 for " + specialty);
		}

		helper.assertTrue(seenEffects.size() == VillageProgression.Specialty.values().length,
			"expected distinct aura effects per specialty, saw " + seenEffects.size());
		PatrolTestSupport.result(test, "specialties=" + seenEffects.size());
		helper.succeed();
	}

	@GameTest(maxTicks = 200, padding = PatrolTestSupport.VILLAGE_PADDING)
	public void bellAuraRespectsRadiusAndEligibility(final GameTestHelper helper) {
		String test = "bellAuraRespectsRadiusAndEligibility";
		if (!PatrolTestSupport.loadVillage(helper, test, false)) {
			return;
		}

		BlockPos bell = PatrolTestSupport.anchor(helper);
		VillageWorldData data = VillageWorldData.get(helper.getLevel());
		VillageWorldData.VillageRecord village = data.findNearest(helper.getLevel().dimension(), bell).orElseThrow();
		data.setSpecialty(village, VillageProgression.Specialty.FRONTIER_GARRISON);
		data.setStanding(village, VillageProgression.Rank.OUTPOST.minStanding());

		VillageAura.AuraSpec spec = VillageAura.specFor(village.specialty(), village.rank());
		ServerPlayer inside = helper.makeMockServerPlayerInLevel();
		Vec3 nearPos = Vec3.atBottomCenterOf(bell.east(2));
		inside.setPos(nearPos.x, nearPos.y, nearPos.z);

		ServerPlayer outside = helper.makeMockServerPlayerInLevel();
		int outsideOffset = (int) Math.ceil(spec.radius()) + 4;
		Vec3 farPos = Vec3.atBottomCenterOf(bell.east(outsideOffset));
		outside.setPos(farPos.x, farPos.y, farPos.z);

		ServerPlayer threatened = helper.makeMockServerPlayerInLevel();
		Vec3 threatPos = Vec3.atBottomCenterOf(bell.west(2));
		threatened.setPos(threatPos.x, threatPos.y, threatPos.z);
		data.startThreat(village, threatened.getUUID());

		ring(helper, bell);

		helper.assertTrue(inside.hasEffect(spec.effect()), "eligible player inside radius did not receive aura");
		helper.assertTrue(!outside.hasEffect(spec.effect()), "player outside configured radius should not receive aura");
		helper.assertTrue(!threatened.hasEffect(spec.effect()), "threatened player should not receive village aura");
		PatrolTestSupport.result(test, "radius=" + spec.radius() + " eligible=true outside=false threatened=false");
		helper.succeed();
	}

	@GameTest(maxTicks = 200, padding = PatrolTestSupport.VILLAGE_PADDING)
	public void bellAuraExpiresAfterConfiguredDuration(final GameTestHelper helper) {
		String test = "bellAuraExpiresAfterConfiguredDuration";
		if (!PatrolTestSupport.loadVillage(helper, test, false)) {
			return;
		}

		BlockPos bell = PatrolTestSupport.anchor(helper);
		VillageWorldData data = VillageWorldData.get(helper.getLevel());
		VillageWorldData.VillageRecord village = data.findNearest(helper.getLevel().dimension(), bell).orElseThrow();
		data.setSpecialty(village, VillageProgression.Specialty.HUNTERS_LODGE);
		data.setStanding(village, VillageProgression.Rank.OUTPOST.minStanding());

		VillageAura.AuraSpec spec = VillageAura.specFor(village.specialty(), village.rank());
		ServerPlayer recipient = ring(helper, bell);
		helper.assertTrue(recipient.hasEffect(spec.effect()), "expected aura to be active immediately after bell ring");
		helper.onEachTick(recipient::doTick);

		helper.runAfterDelay(spec.durationTicks() + 5, () -> {
			helper.assertTrue(!recipient.hasEffect(spec.effect()), "expected aura to expire after " + spec.durationTicks() + " ticks");
			PatrolTestSupport.result(test, "expiredAfter=" + spec.durationTicks());
			helper.succeed();
		});
	}

	private static ServerPlayer ring(final GameTestHelper helper, final BlockPos bell) {
		ServerPlayer ringer = helper.makeMockServerPlayerInLevel();
		Vec3 at = Vec3.atBottomCenterOf(bell.north());
		ringer.setPos(at.x, at.y, at.z);
		UseBlockCallback.EVENT.invoker().interact(
			ringer, helper.getLevel(), InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(bell), Direction.NORTH, bell, false)
		);
		return ringer;
	}
}
