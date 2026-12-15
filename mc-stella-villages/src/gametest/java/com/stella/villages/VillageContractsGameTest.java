package com.stella.villages;

import com.stella.villages.data.VillageWorldData;
import com.stella.villages.data.VillageWorldData.VillageRecord;
import com.stella.villages.mission.ExpeditionBridge;
import com.stella.villages.mission.ExpeditionBridge.StructureProbe;
import com.stella.villages.mission.ExpeditionBridge.TargetKind;
import com.stella.villages.mission.VillageContracts;
import com.stella.villages.mission.VillageContracts.ClaimResult;
import com.stella.villages.mission.VillageContracts.ClaimStatus;
import com.stella.villages.mission.VillageContracts.ContractSpec;
import com.stella.villages.mission.VillageContracts.ContractType;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Headless server GameTests for Supply, Defense, and optional Ruins/Tower expedition contracts.
 * Covers sibling presence/absence matrix (AC9) and ownership, completion, exact consumption,
 * and idempotent claiming (AC10).
 */
public final class VillageContractsGameTest {
	@GameTest
	public void expeditionContractsRespectSiblingMatrix(final GameTestHelper helper) {
		ServerLevel level = helper.getLevel();
		VillageWorldData data = VillageWorldData.empty();
		VillageRecord village = data.findOrCreate(level.dimension(), new BlockPos(160, 64, 160));
		UUID owner = UUID.randomUUID();
		RandomSource random = RandomSource.create(20261213L);

		StructureProbe bothAbsent = ExpeditionBridge.forSiblings(false, false);
		Set<ContractType> absentTypes = VillageContracts.availableContractTypes(bothAbsent);
		helper.assertTrue(absentTypes.contains(ContractType.SUPPLY), "supply contract missing when siblings absent");
		helper.assertTrue(absentTypes.contains(ContractType.DEFENSE), "defense contract missing when siblings absent");
		helper.assertTrue(!absentTypes.contains(ContractType.RUINS_EXPEDITION), "ruins contract offered while ruins absent");
		helper.assertTrue(!absentTypes.contains(ContractType.TOWER_EXPEDITION), "tower contract offered while tower absent");
		helper.assertTrue(
			VillageContracts.createExpeditionContract(data, village, owner, TargetKind.RUINS, bothAbsent, random).isEmpty(),
			"ruins expedition created while ruins absent"
		);
		helper.assertTrue(
			VillageContracts.createExpeditionContract(data, village, owner, TargetKind.TOWER, bothAbsent, random).isEmpty(),
			"tower expedition created while tower absent"
		);

		StructureProbe ruinsOnly = ExpeditionBridge.forSiblings(true, false);
		Set<ContractType> ruinsOnlyTypes = VillageContracts.availableContractTypes(ruinsOnly);
		helper.assertTrue(ruinsOnlyTypes.contains(ContractType.RUINS_EXPEDITION), "ruins contract missing when ruins present");
		helper.assertTrue(!ruinsOnlyTypes.contains(ContractType.TOWER_EXPEDITION), "tower contract offered when only ruins present");
		Optional<ContractSpec> ruinsContract = VillageContracts.createExpeditionContract(data, village, owner, TargetKind.RUINS, ruinsOnly, random);
		helper.assertTrue(ruinsContract.isPresent(), "ruins expedition not created when ruins present");
		helper.assertTrue(
			ExpeditionBridge.RUINS_STRUCTURE_IDS.contains(ruinsContract.get().expeditionStructureId().orElse(null)),
			"ruins expedition did not resolve a ruins structure id"
		);

		StructureProbe towerOnly = ExpeditionBridge.forSiblings(false, true);
		Set<ContractType> towerOnlyTypes = VillageContracts.availableContractTypes(towerOnly);
		helper.assertTrue(!towerOnlyTypes.contains(ContractType.RUINS_EXPEDITION), "ruins contract offered when only tower present");
		helper.assertTrue(towerOnlyTypes.contains(ContractType.TOWER_EXPEDITION), "tower contract missing when tower present");
		Optional<ContractSpec> towerContract = VillageContracts.createExpeditionContract(data, village, owner, TargetKind.TOWER, towerOnly, random);
		helper.assertTrue(towerContract.isPresent(), "tower expedition not created when tower present");
		helper.assertTrue(
			ExpeditionBridge.TOWER_STRUCTURE_IDS.contains(towerContract.get().expeditionStructureId().orElse(null)),
			"tower expedition did not resolve a tower structure id"
		);

		StructureProbe bothPresent = ExpeditionBridge.forSiblings(true, true);
		Set<ContractType> bothTypes = VillageContracts.availableContractTypes(bothPresent);
		helper.assertTrue(bothTypes.contains(ContractType.RUINS_EXPEDITION), "ruins contract missing when both present");
		helper.assertTrue(bothTypes.contains(ContractType.TOWER_EXPEDITION), "tower contract missing when both present");

		PatrolTestSupport.result(
			"expeditionContractsRespectSiblingMatrix",
			"absent=" + absentTypes.size() + " ruinsOnly=" + ruinsOnlyTypes.size()
				+ " towerOnly=" + towerOnlyTypes.size() + " both=" + bothTypes.size()
		);
		helper.succeed();
	}

	@GameTest
	public void supplyContractConsumesExactItemsOnceAndRejectsInvalidClaims(final GameTestHelper helper) {
		ServerLevel level = helper.getLevel();
		VillageWorldData data = VillageWorldData.empty();
		VillageRecord village = data.findOrCreate(level.dimension(), new BlockPos(320, 64, 320));
		UUID owner = UUID.randomUUID();
		UUID stranger = UUID.randomUUID();

		int required = 12;
		ContractSpec contract = VillageContracts.createSupplyContract(data, village, owner, Items.IRON_INGOT, required);

		SimpleContainer strangerInv = new SimpleContainer(9);
		strangerInv.setItem(0, new ItemStack(Items.IRON_INGOT, 20));
		ClaimResult foreign = VillageContracts.claim(data, village, contract, stranger, strangerInv);
		helper.assertTrue(foreign.status() == ClaimStatus.FOREIGN_OWNER, "foreign claim status=" + foreign.status());
		helper.assertTrue(VillageContracts.countItem(strangerInv, Items.IRON_INGOT) == 20, "foreign claim consumed items");

		SimpleContainer ownerInv = new SimpleContainer(9);
		ownerInv.setItem(0, new ItemStack(Items.IRON_INGOT, required - 1));
		ClaimResult incomplete = VillageContracts.claim(data, village, contract, owner, ownerInv);
		helper.assertTrue(incomplete.status() == ClaimStatus.MISSING_SUPPLY_ITEMS, "incomplete supply status=" + incomplete.status());
		helper.assertTrue(VillageContracts.countItem(ownerInv, Items.IRON_INGOT) == required - 1, "incomplete claim consumed items");

		ownerInv.setItem(1, new ItemStack(Items.IRON_INGOT, 6)); // total 17 iron ingots
		ClaimResult claimed = VillageContracts.claim(data, village, contract, owner, ownerInv);
		helper.assertTrue(claimed.succeeded(), "valid supply claim failed: " + claimed.status());
		helper.assertTrue(claimed.itemsConsumed() == required, "consumed=" + claimed.itemsConsumed());
		helper.assertTrue(VillageContracts.countItem(ownerInv, Items.IRON_INGOT) == 5, "remaining iron should be 5");
		helper.assertTrue(village.standing() == VillageContracts.SUPPLY_STANDING_REWARD, "standing=" + village.standing());
		helper.assertTrue(
			VillageContracts.countItem(ownerInv, Items.EMERALD) == VillageContracts.SUPPLY_REWARD_EMERALDS,
			"emeralds=" + VillageContracts.countItem(ownerInv, Items.EMERALD)
		);

		ClaimResult repeated = VillageContracts.claim(data, village, contract, owner, ownerInv);
		helper.assertTrue(repeated.status() == ClaimStatus.ALREADY_CLAIMED, "repeated claim status=" + repeated.status());
		helper.assertTrue(VillageContracts.countItem(ownerInv, Items.IRON_INGOT) == 5, "repeated claim consumed extra items");
		helper.assertTrue(village.standing() == VillageContracts.SUPPLY_STANDING_REWARD, "repeated claim added standing");

		PatrolTestSupport.result(
			"supplyContractConsumesExactItemsOnceAndRejectsInvalidClaims",
			"consumed=" + claimed.itemsConsumed() + " standing=" + village.standing()
				+ " emeralds=" + VillageContracts.countItem(ownerInv, Items.EMERALD)
		);
		helper.succeed();
	}

	@GameTest
	public void defenseContractRequiresVerifiedParticipationAndSucceedsOnce(final GameTestHelper helper) {
		ServerLevel level = helper.getLevel();
		VillageWorldData data = VillageWorldData.empty();
		VillageRecord village = data.findOrCreate(level.dimension(), new BlockPos(480, 64, 480));
		UUID owner = UUID.randomUUID();
		UUID otherDefender = UUID.randomUUID();

		ContractSpec contract = VillageContracts.createDefenseContract(data, village, owner);
		SimpleContainer ownerInv = new SimpleContainer(9);

		ClaimResult beforeDefense = VillageContracts.claim(data, village, contract, owner, ownerInv);
		helper.assertTrue(beforeDefense.status() == ClaimStatus.INCOMPLETE_OBJECTIVE, "claimed before defense");

		ContractSpec failedDefense = VillageContracts.recordDefenseOutcome(data, village, contract, false, Set.of(owner));
		ClaimResult afterFailure = VillageContracts.claim(data, village, failedDefense, owner, ownerInv);
		helper.assertTrue(afterFailure.status() == ClaimStatus.INCOMPLETE_OBJECTIVE, "claimed after failed defense");

		ContractSpec withoutOwner = VillageContracts.recordDefenseOutcome(data, village, contract, true, Set.of(otherDefender));
		ClaimResult unverified = VillageContracts.claim(data, village, withoutOwner, owner, ownerInv);
		helper.assertTrue(unverified.status() == ClaimStatus.INCOMPLETE_OBJECTIVE, "claimed without verified participation");

		ContractSpec verified = VillageContracts.recordDefenseOutcome(data, village, contract, true, Set.of(owner, otherDefender));
		ClaimResult foreign = VillageContracts.claim(data, village, verified, otherDefender, ownerInv);
		helper.assertTrue(foreign.status() == ClaimStatus.FOREIGN_OWNER, "foreign defender claimed owner contract");

		ClaimResult claimed = VillageContracts.claim(data, village, verified, owner, ownerInv);
		helper.assertTrue(claimed.succeeded(), "verified defense claim failed: " + claimed.status());
		helper.assertTrue(village.standing() == VillageContracts.DEFENSE_STANDING_REWARD, "standing=" + village.standing());
		helper.assertTrue(
			VillageContracts.countItem(ownerInv, Items.EMERALD) == VillageContracts.DEFENSE_REWARD_EMERALDS,
			"emeralds=" + VillageContracts.countItem(ownerInv, Items.EMERALD)
		);

		ClaimResult repeated = VillageContracts.claim(data, village, verified, owner, ownerInv);
		helper.assertTrue(repeated.status() == ClaimStatus.ALREADY_CLAIMED, "repeated defense claim status=" + repeated.status());
		helper.assertTrue(village.standing() == VillageContracts.DEFENSE_STANDING_REWARD, "repeated defense claim added standing");

		PatrolTestSupport.result(
			"defenseContractRequiresVerifiedParticipationAndSucceedsOnce",
			"standing=" + village.standing() + " emeralds=" + VillageContracts.countItem(ownerInv, Items.EMERALD)
		);
		helper.succeed();
	}
}
