package com.stella.villages.mission;

import com.stella.villages.McStellaVillages;
import com.stella.villages.data.VillageProgression;
import com.stella.villages.data.VillageWorldData;
import com.stella.villages.data.VillageWorldData.VillageRecord;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Supply, Defense, and optional Ruins/Tower expedition contracts.
 * Enforces owner verification, objective completion, exact one-time supply consumption,
 * and idempotent standing/emerald rewards.
 */
public final class VillageContracts {
	public static final int SUPPLY_STANDING_REWARD = 20;
	public static final int DEFENSE_STANDING_REWARD = 30;
	public static final int RUINS_EXPEDITION_STANDING_REWARD = 35;
	public static final int TOWER_EXPEDITION_STANDING_REWARD = 40;

	public static final int SUPPLY_REWARD_EMERALDS = 16;
	public static final int DEFENSE_REWARD_EMERALDS = 24;
	public static final int EXPEDITION_REWARD_EMERALDS = 32;

	private VillageContracts() {
	}

	/** Contract categories offered by a village. */
	public enum ContractType {
		SUPPLY,
		DEFENSE,
		RUINS_EXPEDITION,
		TOWER_EXPEDITION
	}

	/** Outcome of attempting to claim a village contract. */
	public enum ClaimStatus {
		CLAIMED,
		UNKNOWN_CONTRACT,
		FOREIGN_OWNER,
		INCOMPLETE_OBJECTIVE,
		MISSING_SUPPLY_ITEMS,
		ALREADY_CLAIMED
	}

	/** Result of a contract claim attempt. */
	public record ClaimResult(
		ClaimStatus status,
		int standingAwarded,
		int emeraldsAwarded,
		int itemsConsumed
	) {
		public boolean succeeded() {
			return this.status == ClaimStatus.CLAIMED;
		}
	}

	/** Immutable contract state tracked alongside {@link VillageProgression.ContractRecord}. */
	public record ContractSpec(
		UUID id,
		UUID villageId,
		UUID ownerId,
		ContractType type,
		String objectiveKey,
		Optional<Item> supplyItem,
		int requiredCount,
		Optional<Identifier> expeditionStructureId,
		int standingReward,
		int emeraldReward,
		boolean defenseSucceeded,
		Set<UUID> verifiedDefenders,
		boolean expeditionCleared,
		boolean claimed
	) {
		public ContractSpec {
			if (id == null || villageId == null || ownerId == null || type == null) {
				throw new IllegalArgumentException("contract id, villageId, ownerId, and type are required");
			}
			requiredCount = Math.max(1, requiredCount);
			supplyItem = supplyItem == null ? Optional.empty() : supplyItem;
			expeditionStructureId = expeditionStructureId == null ? Optional.empty() : expeditionStructureId;
			verifiedDefenders = verifiedDefenders == null ? Set.of() : Set.copyOf(verifiedDefenders);
		}

		public ContractSpec withDefenseOutcome(final boolean succeeded, final Set<UUID> participants) {
			return new ContractSpec(
				this.id, this.villageId, this.ownerId, this.type, this.objectiveKey,
				this.supplyItem, this.requiredCount, this.expeditionStructureId,
				this.standingReward, this.emeraldReward, succeeded,
				participants == null ? Set.of() : Set.copyOf(participants),
				this.expeditionCleared, this.claimed
			);
		}

		public ContractSpec withExpeditionCleared(final boolean cleared) {
			return new ContractSpec(
				this.id, this.villageId, this.ownerId, this.type, this.objectiveKey,
				this.supplyItem, this.requiredCount, this.expeditionStructureId,
				this.standingReward, this.emeraldReward, this.defenseSucceeded,
				this.verifiedDefenders, cleared, this.claimed
			);
		}

		public ContractSpec markClaimed() {
			return new ContractSpec(
				this.id, this.villageId, this.ownerId, this.type, this.objectiveKey,
				this.supplyItem, this.requiredCount, this.expeditionStructureId,
				this.standingReward, this.emeraldReward, this.defenseSucceeded,
				this.verifiedDefenders, this.expeditionCleared, true
			);
		}
	}

	/** Contract types available for the live server's installed optional siblings. */
	public static Set<ContractType> availableContractTypes(final ServerLevel level) {
		return availableContractTypes(ExpeditionBridge.liveProbe(level));
	}

	/** Contract types available for the given sibling availability probe. */
	public static Set<ContractType> availableContractTypes(final ExpeditionBridge.StructureProbe probe) {
		EnumSet<ContractType> available = EnumSet.of(ContractType.SUPPLY, ContractType.DEFENSE);
		if (ExpeditionBridge.isAvailable(probe, ExpeditionBridge.TargetKind.RUINS)) {
			available.add(ContractType.RUINS_EXPEDITION);
		}
		if (ExpeditionBridge.isAvailable(probe, ExpeditionBridge.TargetKind.TOWER)) {
			available.add(ContractType.TOWER_EXPEDITION);
		}
		return Set.copyOf(available);
	}

	/** Creates and registers a supply contract requiring an exact item and count. */
	public static ContractSpec createSupplyContract(
		final VillageWorldData data,
		final VillageRecord village,
		final UUID ownerId,
		final Item item,
		final int requiredCount
	) {
		UUID id = UUID.randomUUID();
		int count = Math.max(1, requiredCount);
		String itemKey = BuiltInRegistries.ITEM.getKey(item).toString();
		String objectiveKey = "supply:" + itemKey;
		data.putContract(village, VillageProgression.ContractRecord.open(
			id, objectiveKey, count, SUPPLY_STANDING_REWARD
		));
		return new ContractSpec(
			id, village.id(), ownerId, ContractType.SUPPLY, objectiveKey,
			Optional.of(item), count, Optional.empty(),
			SUPPLY_STANDING_REWARD, SUPPLY_REWARD_EMERALDS,
			false, Set.of(), false, false
		);
	}

	/** Creates and registers a village defense contract requiring verified participation in a successful defense. */
	public static ContractSpec createDefenseContract(
		final VillageWorldData data,
		final VillageRecord village,
		final UUID ownerId
	) {
		UUID id = UUID.randomUUID();
		String objectiveKey = "defense:village";
		data.putContract(village, VillageProgression.ContractRecord.open(
			id, objectiveKey, 1, DEFENSE_STANDING_REWARD
		));
		return new ContractSpec(
			id, village.id(), ownerId, ContractType.DEFENSE, objectiveKey,
			Optional.empty(), 1, Optional.empty(),
			DEFENSE_STANDING_REWARD, DEFENSE_REWARD_EMERALDS,
			false, Set.of(), false, false
		);
	}

	/**
	 * Creates and registers an expedition contract for the requested sibling kind when available.
	 * Returns empty when the target sibling is absent or has no registered structure targets.
	 */
	public static Optional<ContractSpec> createExpeditionContract(
		final VillageWorldData data,
		final VillageRecord village,
		final UUID ownerId,
		final ExpeditionBridge.TargetKind kind,
		final ExpeditionBridge.StructureProbe probe,
		final RandomSource random
	) {
		Optional<ExpeditionBridge.ExpeditionTarget> resolved = ExpeditionBridge.resolveTarget(probe, kind, random);
		if (resolved.isEmpty()) {
			return Optional.empty();
		}
		ExpeditionBridge.ExpeditionTarget target = resolved.get();
		UUID id = UUID.randomUUID();
		ContractType type = kind == ExpeditionBridge.TargetKind.RUINS
			? ContractType.RUINS_EXPEDITION
			: ContractType.TOWER_EXPEDITION;
		int standing = kind == ExpeditionBridge.TargetKind.RUINS
			? RUINS_EXPEDITION_STANDING_REWARD
			: TOWER_EXPEDITION_STANDING_REWARD;
		String objectiveKey = "expedition:" + kind.key() + ":" + target.structureId();
		data.putContract(village, VillageProgression.ContractRecord.open(id, objectiveKey, 1, standing));
		return Optional.of(new ContractSpec(
			id, village.id(), ownerId, type, objectiveKey,
			Optional.empty(), 1, Optional.of(target.structureId()),
			standing, EXPEDITION_REWARD_EMERALDS,
			false, Set.of(), false, false
		));
	}

	/** Records the outcome of a village defense and the set of verified participating players. */
	public static ContractSpec recordDefenseOutcome(
		final VillageWorldData data,
		final VillageRecord village,
		final ContractSpec contract,
		final boolean defenseSucceeded,
		final Set<UUID> verifiedParticipants
	) {
		if (contract.type() != ContractType.DEFENSE) {
			return contract;
		}
		ContractSpec updated = contract.withDefenseOutcome(defenseSucceeded, verifiedParticipants);
		if (defenseSucceeded && updated.verifiedDefenders().contains(contract.ownerId())) {
			data.advanceContractProgress(village, contract.id(), 1);
		}
		return updated;
	}

	/** Records expedition objective completion for the contract owner. */
	public static ContractSpec recordExpeditionCleared(
		final VillageWorldData data,
		final VillageRecord village,
		final ContractSpec contract,
		final UUID actorId
	) {
		if ((contract.type() != ContractType.RUINS_EXPEDITION && contract.type() != ContractType.TOWER_EXPEDITION)
			|| !contract.ownerId().equals(actorId)) {
			return contract;
		}
		data.advanceContractProgress(village, contract.id(), 1);
		return contract.withExpeditionCleared(true);
	}

	/**
	 * Validates ownership, objective completion, and one-time claiming.
	 * For supply contracts, consumes the exact requested items once from {@code inventory}.
	 * Awards village standing once via {@link VillageWorldData#completeContract(VillageRecord, UUID)}
	 * and places emerald rewards into {@code inventory} when provided.
	 */
	public static ClaimResult claim(
		final VillageWorldData data,
		final VillageRecord village,
		final ContractSpec contract,
		final UUID claimantId,
		final Container inventory
	) {
		if (data == null || village == null || contract == null || claimantId == null) {
			return new ClaimResult(ClaimStatus.UNKNOWN_CONTRACT, 0, 0, 0);
		}
		if (!contract.villageId().equals(village.id()) || village.contract(contract.id()).isEmpty()) {
			return new ClaimResult(ClaimStatus.UNKNOWN_CONTRACT, 0, 0, 0);
		}
		if (!contract.ownerId().equals(claimantId)) {
			return new ClaimResult(ClaimStatus.FOREIGN_OWNER, 0, 0, 0);
		}
		if (contract.claimed() || village.completedContractIds().contains(contract.id())) {
			return new ClaimResult(ClaimStatus.ALREADY_CLAIMED, 0, 0, 0);
		}

		int consumed = 0;
		switch (contract.type()) {
			case SUPPLY -> {
				Item requiredItem = contract.supplyItem().orElse(null);
				if (requiredItem == null || inventory == null) {
					return new ClaimResult(ClaimStatus.MISSING_SUPPLY_ITEMS, 0, 0, 0);
				}
				if (countItem(inventory, requiredItem) < contract.requiredCount()) {
					return new ClaimResult(ClaimStatus.MISSING_SUPPLY_ITEMS, 0, 0, 0);
				}
				consumed = consumeExact(inventory, requiredItem, contract.requiredCount());
				data.advanceContractProgress(village, contract.id(), consumed);
			}
			case DEFENSE -> {
				if (!contract.defenseSucceeded() || !contract.verifiedDefenders().contains(claimantId)) {
					return new ClaimResult(ClaimStatus.INCOMPLETE_OBJECTIVE, 0, 0, 0);
				}
			}
			case RUINS_EXPEDITION, TOWER_EXPEDITION -> {
				if (!contract.expeditionCleared()) {
					return new ClaimResult(ClaimStatus.INCOMPLETE_OBJECTIVE, 0, 0, 0);
				}
			}
		}

		if (!data.completeContract(village, contract.id())) {
			return new ClaimResult(ClaimStatus.ALREADY_CLAIMED, 0, 0, 0);
		}
		if (inventory != null && contract.emeraldReward() > 0) {
			addEmeralds(inventory, contract.emeraldReward());
		}
		McStellaVillages.LOGGER.info(
			"[BEHAVIOR] mod={} event=contract_claimed type={} contract={} village={} owner={} standing={} emeralds={} consumed={}",
			McStellaVillages.MOD_ID,
			contract.type().name().toLowerCase(Locale.ROOT),
			contract.id(),
			village.id(),
			claimantId,
			contract.standingReward(),
			contract.emeraldReward(),
			consumed
		);
		return new ClaimResult(ClaimStatus.CLAIMED, contract.standingReward(), contract.emeraldReward(), consumed);
	}

	/** Counts how many stacks of {@code item} are in {@code inventory}. */
	public static int countItem(final Container inventory, final Item item) {
		int total = 0;
		for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
			ItemStack stack = inventory.getItem(slot);
			if (!stack.isEmpty() && stack.is(item)) {
				total += stack.getCount();
			}
		}
		return total;
	}

	private static int consumeExact(final Container inventory, final Item item, final int amount) {
		int remaining = amount;
		for (int slot = 0; slot < inventory.getContainerSize() && remaining > 0; slot++) {
			ItemStack stack = inventory.getItem(slot);
			if (stack.isEmpty() || !stack.is(item)) {
				continue;
			}
			int take = Math.min(remaining, stack.getCount());
			stack.shrink(take);
			if (stack.isEmpty()) {
				inventory.setItem(slot, ItemStack.EMPTY);
			}
			remaining -= take;
		}
		inventory.setChanged();
		return amount - remaining;
	}

	private static void addEmeralds(final Container inventory, final int amount) {
		int remaining = amount;
		List<Integer> emptySlots = new ArrayList<>();
		for (int slot = 0; slot < inventory.getContainerSize() && remaining > 0; slot++) {
			ItemStack stack = inventory.getItem(slot);
			if (stack.isEmpty()) {
				emptySlots.add(slot);
				continue;
			}
			if (stack.is(Items.EMERALD) && stack.getCount() < stack.getMaxStackSize()) {
				int add = Math.min(remaining, stack.getMaxStackSize() - stack.getCount());
				stack.grow(add);
				remaining -= add;
			}
		}
		for (int slot : emptySlots) {
			if (remaining <= 0) {
				break;
			}
			int add = Math.min(remaining, Items.EMERALD.getDefaultMaxStackSize());
			inventory.setItem(slot, new ItemStack(Items.EMERALD, add));
			remaining -= add;
		}
		inventory.setChanged();
		if (remaining > 0 && inventory instanceof Inventory playerInventory) {
			while (remaining > 0) {
				int dropCount = Math.min(remaining, Items.EMERALD.getDefaultMaxStackSize());
				playerInventory.player.level().addFreshEntity(new ItemEntity(
					playerInventory.player.level(),
					playerInventory.player.getX(),
					playerInventory.player.getY(),
					playerInventory.player.getZ(),
					new ItemStack(Items.EMERALD, dropCount)
				));
				remaining -= dropCount;
			}
		}
	}
}
