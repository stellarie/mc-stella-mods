package com.stella.villages;

import com.stella.villages.data.VillageWorldData;
import com.stella.villages.data.VillageWorldData.MissionKind;
import com.stella.villages.data.VillageWorldData.MissionRecord;
import com.stella.villages.data.VillageWorldData.MissionStatus;
import com.stella.villages.item.ApprenticeChestplate;
import com.stella.villages.mission.SlayerChoreography;
import com.stella.villages.mission.SlayerChoreography.Phase;
import com.stella.villages.mission.SlayerContract;
import com.stella.villages.mission.SlayerState;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Headless server-side tests for the Slayer contract Red Slime overhaul:
 * choreography order, landing shockwave and punish window, persistent half-health split,
 * mini-slime exclusions, and duplicate Apprentice's Chestplate recycling.
 */
public final class SlayerOverhaulGameTest {
	@GameTest(maxTicks = 200)
	public void choreographyOrderAndPunishWindow(final GameTestHelper helper) {
		ServerLevel level = helper.getLevel();
		BlockPos origin = helper.absolutePos(new BlockPos(2, 2, 2));
		MissionRecord mission = new MissionRecord(
			UUID.randomUUID(), UUID.randomUUID(), SlayerContract.TARGET, origin,
			Optional.empty(), MissionStatus.TARGET_PENDING, Optional.empty(), level.dimension(), MissionKind.SLAYER, 1, List.of()
		);
		VillageWorldData.get(level).addMission(mission);
		Mob boss = SlayerContract.spawnTarget(level, mission);
		helper.assertTrue(boss != null, "contracted red slime did not spawn");

		EntityType<?> redSlimeType = BuiltInRegistries.ENTITY_TYPE.get(SlayerContract.TARGET).map(h -> h.value()).orElse(null);
		Mob ordinary = redSlimeType != null && redSlimeType.create(level, EntitySpawnReason.EVENT) instanceof Mob mob ? mob : null;
		helper.assertTrue(ordinary != null, "ordinary red slime did not create");
		ordinary.snapTo(Vec3.atBottomCenterOf(origin.east(3)), 0.0F, 0.0F);
		level.addFreshEntity(ordinary);

		Zombie opponent = helper.spawnWithNoFreeWill(EntityTypes.ZOMBIE, new Vec3(3.5, 2.0, 2.5));
		float opponentInitialHealth = opponent.getHealth();
		boss.setTarget(opponent);

		List<Phase> observed = new ArrayList<>();
		int[] maxPunishRemaining = {0};
		boolean[] finished = {false};

		helper.onEachTick(() -> {
			if (finished[0]) {
				return;
			}
			boss.setTarget(opponent);
			SlayerChoreography.tick(level);
			Phase current = SlayerChoreography.phaseOf(boss.getUUID());
			if (current != null && (observed.isEmpty() || observed.getLast() != current)) {
				observed.add(current);
			}
			if (SlayerChoreography.isInPunishWindow(boss)) {
				maxPunishRemaining[0] = Math.max(maxPunishRemaining[0], SlayerChoreography.punishTicksRemaining(boss.getUUID()));
			}
			if (observed.contains(Phase.RECOVERY)) {
				finished[0] = true;
				int shockwaves = SlayerChoreography.shockwaveCount(boss.getUUID());
				boolean ordinaryUntouched = SlayerChoreography.phaseOf(ordinary.getUUID()) == null;
				boolean opponentDamaged = opponent.getHealth() < opponentInitialHealth;
				PatrolTestSupport.result(
					"slayerChoreographyOrder",
					"phases=" + observed + " shockwaves=" + shockwaves + " punishRemaining=" + maxPunishRemaining[0]
						+ " opponentDamaged=" + opponentDamaged + " ordinaryUntouched=" + ordinaryUntouched
				);
				VillageWorldData.get(level).removeMission(mission.id());
				SlayerChoreography.clearRuntime(boss.getUUID());
				boss.discard();
				ordinary.discard();
				opponent.discard();

				List<Phase> expected = List.of(Phase.SQUASH, Phase.LEAP, Phase.SHOCKWAVE, Phase.JELLY_WOBBLE, Phase.RECOVERY);
				helper.assertTrue(observed.equals(expected), "expected phases " + expected + " but got " + observed);
				helper.assertTrue(shockwaves == 1, "expected 1 shockwave per landing, got " + shockwaves);
				helper.assertTrue(maxPunishRemaining[0] > 0, "punish window had no measurable remaining ticks");
				helper.assertTrue(ordinaryUntouched, "ordinary red slime should not enter boss choreography");
				helper.succeed();
			}
		});
	}

	@GameTest(maxTicks = 40)
	public void halfHealthSplitPersistsAcrossReload(final GameTestHelper helper) {
		ServerLevel level = helper.getLevel();
		BlockPos origin = helper.absolutePos(new BlockPos(2, 2, 2));
		MissionRecord mission = new MissionRecord(
			UUID.randomUUID(), UUID.randomUUID(), SlayerContract.TARGET, origin,
			Optional.empty(), MissionStatus.TARGET_PENDING, Optional.empty(), level.dimension(), MissionKind.SLAYER, 1, List.of()
		);
		VillageWorldData.get(level).addMission(mission);
		Mob boss = SlayerContract.spawnTarget(level, mission);
		helper.assertTrue(boss != null, "contracted red slime did not spawn");

		boss.setHealth(boss.getMaxHealth() * SlayerChoreography.SPLIT_HEALTH_RATIO);
		SlayerChoreography.tick(level);

		SlayerState afterSplit = SlayerState.get(boss);
		helper.assertTrue(afterSplit != null && afterSplit.splitTriggered(), "split flag was not set at 50% health");
		List<UUID> firstMinis = SlayerState.miniSlimeIds(boss);
		helper.assertTrue(firstMinis.size() == SlayerChoreography.SPLIT_MINI_COUNT,
			"expected " + SlayerChoreography.SPLIT_MINI_COUNT + " mini-slimes, got " + firstMinis.size());

		// Round-trip persistent attachment codec to verify reload persistence.
		Tag encoded = SlayerState.CODEC.encodeStart(NbtOps.INSTANCE, afterSplit).getOrThrow();
		SlayerState decoded = SlayerState.CODEC.parse(NbtOps.INSTANCE, encoded).getOrThrow();
		helper.assertTrue(decoded.splitTriggered() && decoded.miniSlimeIds().equals(firstMinis),
			"persisted SlayerState did not round-trip split flag and mini-slime UUIDs");

		// Simulate unload/reload of runtime state and tick again at low health.
		SlayerChoreography.clearRuntime(boss.getUUID());
		boss.setHealth(boss.getMaxHealth() * 0.25F);
		SlayerChoreography.tick(level);
		List<UUID> secondMinis = SlayerState.miniSlimeIds(boss);

		PatrolTestSupport.result("slayerHalfHealthSplit", "firstMinis=" + firstMinis.size() + " afterReloadMinis=" + secondMinis.size());
		helper.assertTrue(secondMinis.equals(firstMinis), "reloading repeated the half-health split");

		for (UUID miniId : firstMinis) {
			Entity mini = level.getEntity(miniId);
			if (mini != null) {
				mini.discard();
			}
		}
		VillageWorldData.get(level).removeMission(mission.id());
		SlayerChoreography.clearRuntime(boss.getUUID());
		boss.discard();
		helper.succeed();
	}

	@GameTest(maxTicks = 40)
	public void miniSlimesExcludedFromCompletionRewardAndRecursiveSplit(final GameTestHelper helper) {
		ServerLevel level = helper.getLevel();
		BlockPos origin = helper.absolutePos(new BlockPos(2, 2, 2));
		MissionRecord mission = new MissionRecord(
			UUID.randomUUID(), UUID.randomUUID(), SlayerContract.TARGET, origin,
			Optional.empty(), MissionStatus.TARGET_PENDING, Optional.empty(), level.dimension(), MissionKind.SLAYER, 1, List.of()
		);
		VillageWorldData.get(level).addMission(mission);
		Mob boss = SlayerContract.spawnTarget(level, mission);
		helper.assertTrue(boss != null, "contracted red slime did not spawn");

		boss.setHealth(boss.getMaxHealth() * SlayerChoreography.SPLIT_HEALTH_RATIO);
		SlayerChoreography.tick(level);

		List<UUID> miniIds = SlayerState.miniSlimeIds(boss);
		helper.assertTrue(!miniIds.isEmpty(), "no mini-slimes spawned");
		Entity firstEntity = level.getEntity(miniIds.getFirst());
		helper.assertTrue(firstEntity instanceof Mob, "recorded mini-slime UUID is not a mob");
		Mob mini = (Mob) firstEntity;

		// Mini-slime at <=50% health must not split recursively.
		mini.setHealth(mini.getMaxHealth() * 0.25F);
		boolean miniSplit = SlayerChoreography.checkHalfHealthSplit(level, mission, mini);
		helper.assertTrue(!miniSplit && SlayerState.miniSlimeIds(mini).isEmpty(), "mini-slime split recursively");

		// Killing a mini-slime must not complete the mission or drop the boss reward.
		mini.hurtServer(level, level.damageSources().genericKill(), 1000.0F);
		boolean missionStillActive = VillageWorldData.get(level).mission(mission.id()).isPresent();
		List<ItemEntity> chestplateDrops = level.getEntitiesOfClass(
			ItemEntity.class,
			new AABB(origin).inflate(8.0),
			item -> item.getItem().is(ApprenticeChestplate.ITEM)
		);
		PatrolTestSupport.result(
			"slayerMiniExclusion",
			"miniSplit=" + miniSplit + " missionStillActive=" + missionStillActive + " chestplateDrops=" + chestplateDrops.size()
		);
		helper.assertTrue(missionStillActive, "killing a mini-slime completed the slayer mission");
		helper.assertTrue(chestplateDrops.isEmpty(), "killing a mini-slime granted the boss chestplate reward");

		for (UUID miniId : miniIds) {
			Entity entity = level.getEntity(miniId);
			if (entity != null) {
				entity.discard();
			}
		}
		VillageWorldData.get(level).removeMission(mission.id());
		SlayerChoreography.clearRuntime(boss.getUUID());
		boss.discard();
		helper.succeed();
	}

	@GameTest(maxTicks = 20)
	public void firstCompletionGrantsChestplateAndDuplicateRecyclesWithoutConsuming(final GameTestHelper helper) {
		ServerPlayer player = helper.makeMockServerPlayerInLevel();
		player.getInventory().clearContent();
		player.setItemSlot(EquipmentSlot.CHEST, ItemStack.EMPTY);

		ItemStack firstReward = ApprenticeChestplate.rewardFor(player);
		helper.assertTrue(firstReward.is(ApprenticeChestplate.ITEM), "first completion did not grant Apprentice's Chestplate");

		// Equipped chestplate: duplicate reward recycles to emeralds without consuming equipped armor.
		player.setItemSlot(EquipmentSlot.CHEST, firstReward);
		ItemStack equippedDuplicate = ApprenticeChestplate.rewardFor(player);
		boolean equippedIntact = player.getItemBySlot(EquipmentSlot.CHEST).is(ApprenticeChestplate.ITEM);
		helper.assertTrue(equippedDuplicate.is(Items.EMERALD) && equippedDuplicate.getCount() == ApprenticeChestplate.DUPLICATE_RECYCLE_EMERALDS,
			"equipped duplicate reward was " + equippedDuplicate);
		helper.assertTrue(equippedIntact, "equipped chestplate was consumed during duplicate recycling");

		// Carried chestplate in inventory: duplicate reward also recycles without consuming carried item.
		player.setItemSlot(EquipmentSlot.CHEST, ItemStack.EMPTY);
		player.getInventory().setItem(0, new ItemStack(ApprenticeChestplate.ITEM));
		ItemStack carriedDuplicate = ApprenticeChestplate.rewardFor(player);
		boolean carriedIntact = player.getInventory().getItem(0).is(ApprenticeChestplate.ITEM);
		PatrolTestSupport.result(
			"slayerDuplicateRecycle",
			"first=" + firstReward.getItem() + " equippedDup=" + equippedDuplicate.getCount() + "x" + equippedDuplicate.getItem()
				+ " carriedDup=" + carriedDuplicate.getCount() + "x" + carriedDuplicate.getItem()
				+ " equippedIntact=" + equippedIntact + " carriedIntact=" + carriedIntact
		);
		helper.assertTrue(carriedDuplicate.is(Items.EMERALD) && carriedDuplicate.getCount() == ApprenticeChestplate.DUPLICATE_RECYCLE_EMERALDS,
			"carried duplicate reward was " + carriedDuplicate);
		helper.assertTrue(carriedIntact, "carried chestplate was consumed during duplicate recycling");
		helper.succeed();
	}
}
