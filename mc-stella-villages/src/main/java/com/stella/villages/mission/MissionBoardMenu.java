package com.stella.villages.mission;

import com.stella.villages.McStellaVillages;
import com.stella.villages.data.VillageProgression;
import com.stella.villages.data.VillageWorldData;
import com.stella.villages.data.VillageWorldData.VillageRecord;
import com.stella.villages.patrol.Conversation;
import com.stella.villages.patrol.WitchShop;
import com.stella.villages.smith.SmithHardening;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Unified Village Mission Board: a three-row chest menu that any client can show without a mod.
 * Rows 0-1 hold the nine combat offers (Nemesis, Elite, Kill), SlayerContract (slot 0), and SlimeTrade (slots 8, 9, 13, 17).
 * Row 2 holds village progression, guard quest status, mob head turn-in, Supply/Defense/Ruins/Tower contracts,
 * and service hints for Mage Shop, Smith Upgrades, and War Horn controls.
 * Every action is revalidated server-side in {@link MissionService}, and no item ever leaves the menu.
 */
public final class MissionBoardMenu extends ChestMenu {
	/** The slot of each offer, in board order: Nemesis, then elite, then kill. */
	public static final int[] OFFER_SLOTS = {2, 4, 6, 10, 11, 12, 14, 15, 16};
	public static final int PROGRESSION_SLOT = 18;
	public static final int GUARD_STATUS_SLOT = 19;
	public static final int HEAD_TURN_IN_SLOT = 20;
	public static final int SUPPLY_CONTRACT_SLOT = 21;
	public static final int DEFENSE_CONTRACT_SLOT = 22;
	public static final int RUINS_CONTRACT_SLOT = 23;
	public static final int TOWER_CONTRACT_SLOT = 24;
	public static final int SERVICES_HINT_SLOT = 25;
	public static final int WAR_HORN_HINT_SLOT = 26;
	public static final String TITLE = "Village Missions";
	private static final int ROWS = 3;
	public static final int SIZE = ROWS * 9;

	/** Test seam: each offer a player chose from the board, and what the server answered. */
	public interface Recorder {
		default void chose(final ServerPlayer player, final UUID offerId, final boolean accepted, final String reason) {
		}
	}

	private static final Recorder SILENT = new Recorder() {
	};
	private static volatile Recorder recorder = SILENT;
	private final UUID boardKey;
	private final UUID villageId;
	private final @Nullable Mob head;
	private final @Nullable BlockPos boardPos;
	private final List<MissionService.MissionOffer> offers;

	private MissionBoardMenu(
		final int id,
		final Inventory inventory,
		final ServerPlayer viewer,
		final VillageRecord village,
		final @Nullable Mob head,
		final @Nullable BlockPos boardPos,
		final List<MissionService.MissionOffer> offers
	) {
		super(MenuType.GENERIC_9x3, id, inventory, board(viewer, village, offers), ROWS);
		this.boardKey = boardPos != null ? village.id() : head.getUUID();
		this.villageId = village.id();
		this.head = head;
		this.boardPos = boardPos;
		this.offers = List.copyOf(offers);
	}

	public static void setRecorder(final Recorder newRecorder) {
		recorder = newRecorder == null ? SILENT : newRecorder;
	}

	static void open(
		final ServerPlayer player,
		final VillageRecord village,
		final @Nullable Mob head,
		final @Nullable BlockPos boardPos,
		final List<MissionService.MissionOffer> offers
	) {
		if (player.openMenu(new SimpleMenuProvider(
			(id, inventory, opener) -> new MissionBoardMenu(id, inventory, player, village, head, boardPos, offers),
			Component.literal(TITLE)
		)).isPresent() && head != null) {
			Conversation.begin(head, player);
		}
	}

	@Override
	public void removed(final Player player) {
		super.removed(player);
		if (player instanceof ServerPlayer serverPlayer && this.head != null) {
			Conversation.linger(this.head, serverPlayer);
		}
	}

	public UUID headId() {
		return this.boardKey;
	}

	public UUID villageId() {
		return this.villageId;
	}

	public List<MissionService.MissionOffer> offers() {
		return this.offers;
	}

	/** The offer an icon slot shows, or -1 for glass and for any slot outside the board. */
	public static int offerIndex(final int slot) {
		for (int i = 0; i < OFFER_SLOTS.length; i++) {
			if (OFFER_SLOTS[i] == slot) {
				return i;
			}
		}
		return -1;
	}

	public static ItemStack icon(final MissionService.MissionOffer offer) {
		EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.getValue(offer.targetType());
		ItemStack icon = SpawnEggItem.byId(type).map(holder -> new ItemStack(holder)).orElseGet(() -> new ItemStack(Items.PAPER));
		Component name = type.getDescription();
		String distance = "Somewhere " + MissionService.MISSION_MIN_DISTANCE + " to " + MissionService.MISSION_MAX_DISTANCE + " blocks from the village";
		switch (offer.kind()) {
			case ELITE -> {
				icon.set(DataComponents.ITEM_NAME, Component.literal("Slay the Elite ").append(name));
				icon.set(DataComponents.LORE, new ItemLore(List.of(
					Component.literal("Elite contract: one elite and two " + plural(name) + " guard it"),
					Component.literal(distance),
					Component.literal("Reward: 64 emeralds and a haul that grows with the mob"),
					Component.literal("Click to accept")
				)));
			}
			case KILL -> {
				icon.set(DataComponents.ITEM_NAME, Component.literal("Kill " + offer.count() + " ").append(name));
				icon.set(DataComponents.LORE, new ItemLore(List.of(
					Component.literal("Kill contract: " + offer.count() + " of them"),
					Component.literal(distance),
					Component.literal("Reward at the last kill: a haul that grows with the mob"),
					Component.literal("Click to accept")
				)));
			}
			default -> {
				icon.set(DataComponents.ITEM_NAME, Component.literal("Hunt the Nemesis ").append(name));
				icon.set(DataComponents.LORE, new ItemLore(List.of(
					Component.literal("Nemesis contract"),
					Component.literal(distance),
					Component.literal("Accepting gives you a map to it"),
					Component.literal("Click to accept")
				)));
			}
		}
		return icon;
	}

	private static String plural(final Component name) {
		return name.getString() + "s";
	}

	private static SimpleContainer board(
		final ServerPlayer viewer,
		final VillageRecord village,
		final List<MissionService.MissionOffer> offers
	) {
		SimpleContainer board = new SimpleContainer(SIZE);
		ItemStack glass = new ItemStack(Items.STAINED_GLASS_PANE.gray());
		glass.set(DataComponents.ITEM_NAME, Component.literal(" "));
		for (int slot = 0; slot < 18; slot++) {
			int index = offerIndex(slot);
			int trade = SlimeTrade.tradeIndex(slot);
			board.setItem(slot, index >= 0 && index < offers.size() ? icon(offers.get(index))
				: trade >= 0 ? SlimeTrade.icon(trade).orElse(glass.copy()) : slot == SlayerContract.SLOT ? SlayerContract.icon() : glass.copy());
		}
		ServerLevel level = (ServerLevel) viewer.level();
		Set<VillageContracts.ContractType> available = MissionService.availableContracts(level);
		board.setItem(PROGRESSION_SLOT, progressionIcon(village));
		board.setItem(GUARD_STATUS_SLOT, guardStatusIcon(level, viewer, village));
		board.setItem(HEAD_TURN_IN_SLOT, headTurnInIcon());
		board.setItem(SUPPLY_CONTRACT_SLOT, contractIcon(viewer, village, VillageContracts.ContractType.SUPPLY));
		board.setItem(DEFENSE_CONTRACT_SLOT, contractIcon(viewer, village, VillageContracts.ContractType.DEFENSE));
		board.setItem(RUINS_CONTRACT_SLOT, available.contains(VillageContracts.ContractType.RUINS_EXPEDITION)
			? contractIcon(viewer, village, VillageContracts.ContractType.RUINS_EXPEDITION) : glass.copy());
		board.setItem(TOWER_CONTRACT_SLOT, available.contains(VillageContracts.ContractType.TOWER_EXPEDITION)
			? contractIcon(viewer, village, VillageContracts.ContractType.TOWER_EXPEDITION) : glass.copy());
		board.setItem(SERVICES_HINT_SLOT, servicesHintIcon(village));
		board.setItem(WAR_HORN_HINT_SLOT, warHornHintIcon());
		return board;
	}

	private static ItemStack panelIcon(final String title, final List<Component> lore) {
		ItemStack icon = new ItemStack(Items.STAINED_GLASS_PANE.gray());
		icon.set(DataComponents.ITEM_NAME, Component.literal(title));
		icon.set(DataComponents.LORE, new ItemLore(lore));
		return icon;
	}

	private static ItemStack progressionIcon(final VillageRecord village) {
		VillageProgression.Rank rank = village.rank();
		String nextText = rank.next()
			.map(next -> "Next tier: Tier " + next.tier() + " " + next.displayName() + " (" + village.standingToNextRank() + " standing needed)")
			.orElse("Max tier reached");
		return panelIcon("Village Standing", List.of(
			Component.literal(VillageProgression.progressSummary(village.specialty(), village.standing())),
			Component.literal("Specialty: " + village.specialty().displayName()),
			Component.literal("Rank: Tier " + rank.tier() + " " + rank.displayName() + " (" + village.standing() + " standing)"),
			Component.literal(nextText)
		));
	}

	private static ItemStack guardStatusIcon(final ServerLevel level, final ServerPlayer viewer, final VillageRecord village) {
		GuardQuests.GuardStatus status = GuardQuests.statusFor(level, viewer, village);
		String availability = status.availableGuards() > 0
			? status.availableGuards() + "/" + status.totalGuards() + " guards have a daily quest ready"
			: "No guard quests remaining today (" + status.totalGuards() + " guards)";
		String activeLine = status.hasActiveGuardQuest() ? "Active guard quest in progress" : "No active guard quest";
		return panelIcon("Guard Quest Status", List.of(
			Component.literal(availability),
			Component.literal(activeLine),
			Component.literal("Reward: " + QuestMissions.GUARD_REWARD_EMERALDS + " emeralds and a mob haul"),
			Component.literal("Click to request a guard quest")
		));
	}

	private static ItemStack headTurnInIcon() {
		return panelIcon("Mob Head Turn-In", List.of(
			Component.literal("Left-click: Standard mob head -> " + NemesisHead.STANDARD_BOOK_COUNT + " Enchanted Books"),
			Component.literal("Right/Shift-click: Authentic Nemesis Head ->"),
			Component.literal("  " + NemesisHead.HIGH_TIER_BOOK_COUNT + " max-level Books + " + NemesisHead.HIGH_TIER_DIAMONDS + " Diamonds"),
			Component.literal("Authentic Nemesis Heads are kept safe from standard trade")
		));
	}

	private static ItemStack contractIcon(
		final ServerPlayer viewer,
		final VillageRecord village,
		final VillageContracts.ContractType type
	) {
		Optional<VillageContracts.ContractSpec> active = MissionService.activeContract(
			(ServerLevel) viewer.level(), viewer.getUUID(), village.id(), type
		);
		return switch (type) {
			case SUPPLY -> panelIcon("Supply Contract", List.of(
				Component.literal("Objective: Deliver " + MissionService.DEFAULT_SUPPLY_COUNT + " "
					+ MissionService.DEFAULT_SUPPLY_ITEM.getName(new ItemStack(MissionService.DEFAULT_SUPPLY_ITEM)).getString()),
				Component.literal("Reward: +" + VillageContracts.SUPPLY_STANDING_REWARD + " Standing, "
					+ VillageContracts.SUPPLY_REWARD_EMERALDS + " Emeralds"),
				Component.literal(active.isPresent() ? "Status: Active (click to deliver & claim)" : "Status: Available (click to accept)")
			));
			case DEFENSE -> panelIcon("Defense Contract", List.of(
				Component.literal("Objective: Participate in a successful village defense"),
				Component.literal("Reward: +" + VillageContracts.DEFENSE_STANDING_REWARD + " Standing, "
					+ VillageContracts.DEFENSE_REWARD_EMERALDS + " Emeralds"),
				Component.literal(active.isPresent()
					? (active.get().defenseSucceeded() ? "Status: Ready to claim" : "Status: Active (awaiting verified defense)")
					: "Status: Available (click to accept)")
			));
			case RUINS_EXPEDITION -> panelIcon("Ruins Expedition Contract", List.of(
				Component.literal("Objective: Clear a nearby Ruins target"),
				Component.literal("Reward: +" + VillageContracts.RUINS_EXPEDITION_STANDING_REWARD + " Standing, "
					+ VillageContracts.EXPEDITION_REWARD_EMERALDS + " Emeralds"),
				Component.literal(active.isPresent()
					? (active.get().expeditionCleared() ? "Status: Ready to claim" : "Status: Active (awaiting clear)")
					: "Status: Available (click to accept)")
			));
			case TOWER_EXPEDITION -> panelIcon("Tower Expedition Contract", List.of(
				Component.literal("Objective: Clear a nearby Tower target"),
				Component.literal("Reward: +" + VillageContracts.TOWER_EXPEDITION_STANDING_REWARD + " Standing, "
					+ VillageContracts.EXPEDITION_REWARD_EMERALDS + " Emeralds"),
				Component.literal(active.isPresent()
					? (active.get().expeditionCleared() ? "Status: Ready to claim" : "Status: Active (awaiting clear)")
					: "Status: Available (click to accept)")
			));
		};
	}

	private static ItemStack servicesHintIcon(final VillageRecord village) {
		String forgeNote = village.specialty() == VillageProgression.Specialty.MASTER_FORGE
			? "Master Forge active: -" + SmithHardening.MASTER_FORGE_DISCOUNT + " emerald discount & +"
				+ SmithHardening.MASTER_FORGE_BONUS_LEVEL + " max level"
			: "Smith upgrades: sneak-use a village smith holding a weapon or armor (" + SmithHardening.COST_EMERALDS + " emeralds)";
		return panelIcon("Village Services: Mage Shop & Smith", List.of(
			Component.literal("Mage Shop: Talk to the Village Witch for enchanted books (reroll: " + WitchShop.REROLL_PRICE + " emeralds)"),
			Component.literal(forgeNote)
		));
	}

	private static ItemStack warHornHintIcon() {
		return panelIcon("Village Defense: War Horn", List.of(
			Component.literal("War Horn: Use near the village to rally defenders and control village defense"),
			Component.literal("Successful village defenses progress Defense Contracts and award standing")
		));
	}

	/** No click moves anything. Every actionable slot is revalidated server-side in {@link MissionService}. */
	@Override
	public void clicked(final int slot, final int button, final ContainerInput input, final Player player) {
		int index = offerIndex(slot);
		if (player instanceof ServerPlayer serverPlayer && index >= 0 && index < this.offers.size()
			&& (input == ContainerInput.PICKUP || input == ContainerInput.QUICK_MOVE)) {
			this.choose(serverPlayer, this.offers.get(index));
			return;
		}
		if (player instanceof ServerPlayer serverPlayer && slot == SlayerContract.SLOT
			&& (input == ContainerInput.PICKUP || input == ContainerInput.QUICK_MOVE)) {
			this.slayer(serverPlayer);
			return;
		}
		int trade = SlimeTrade.tradeIndex(slot);
		if (player instanceof ServerPlayer serverPlayer && trade >= 0
			&& (input == ContainerInput.PICKUP || input == ContainerInput.QUICK_MOVE)) {
			SlimeTrade.trade(serverPlayer, trade);
		}
		if (player instanceof ServerPlayer serverPlayer
			&& (input == ContainerInput.PICKUP || input == ContainerInput.QUICK_MOVE)) {
			this.handleUnifiedSlot(serverPlayer, slot, button, input);
		}

		// The client predicted a pickup, so it is told the board is unchanged.
		this.sendAllDataToRemote();
	}

	private void handleUnifiedSlot(
		final ServerPlayer player,
		final int slot,
		final int button,
		final ContainerInput input
	) {
		switch (slot) {
			case GUARD_STATUS_SLOT -> {
				String result = MissionService.handleBoardGuardAction(player, this.boardKey);
				if ("accepted".equals(result)) {
					player.closeContainer();
				}
			}
			case HEAD_TURN_IN_SLOT -> {
				boolean highTier = button == 1 || input == ContainerInput.QUICK_MOVE;
				if (highTier) {
					String result = MissionService.handleBoardHighTierHeadTurnIn(player, this.boardKey);
					player.sendSystemMessage(Component.literal("traded_high_tier".equals(result)
						? "Authentic Nemesis Head redeemed for " + NemesisHead.HIGH_TIER_BOOK_COUNT
							+ " max-level enchanted books and " + NemesisHead.HIGH_TIER_DIAMONDS + " diamonds."
						: "No authentic Nemesis Head found to redeem."));
				} else {
					String result = MissionService.handleBoardHeadTurnIn(player, this.boardKey);
					player.sendSystemMessage(Component.literal("traded".equals(result)
						? "Mob head turned in for 3 enchanted books."
						: "No valid mob head found to turn in."));
				}
			}
			case SUPPLY_CONTRACT_SLOT -> this.handleContractSlot(player, VillageContracts.ContractType.SUPPLY);
			case DEFENSE_CONTRACT_SLOT -> this.handleContractSlot(player, VillageContracts.ContractType.DEFENSE);
			case RUINS_CONTRACT_SLOT -> this.handleContractSlot(player, VillageContracts.ContractType.RUINS_EXPEDITION);
			case TOWER_CONTRACT_SLOT -> this.handleContractSlot(player, VillageContracts.ContractType.TOWER_EXPEDITION);
			default -> {
			}
		}
	}

	private void handleContractSlot(final ServerPlayer player, final VillageContracts.ContractType type) {
		String result = MissionService.handleBoardContractAction(player, this.boardKey, type);
		if ("accepted".equals(result)) {
			player.sendSystemMessage(Component.literal("Contract accepted: " + type.name().toLowerCase(java.util.Locale.ROOT).replace('_', ' ')));
		} else if ("claimed".equals(result)) {
			player.sendSystemMessage(Component.literal("Contract claimed! Standing and emeralds awarded."));
		} else {
			player.sendSystemMessage(Component.literal("Cannot update contract: " + reasonText(result)));
		}
		this.refreshContractSlots(player);
	}

	private void refreshContractSlots(final ServerPlayer player) {
		if (!(player.level() instanceof ServerLevel level)) {
			return;
		}
		Optional<VillageRecord> villageOpt = VillageWorldData.get(level).village(this.villageId);
		if (villageOpt.isEmpty()) {
			return;
		}
		VillageRecord village = villageOpt.get();
		Set<VillageContracts.ContractType> available = MissionService.availableContracts(level);
		ItemStack glass = new ItemStack(Items.STAINED_GLASS_PANE.gray());
		glass.set(DataComponents.ITEM_NAME, Component.literal(" "));
		this.getContainer().setItem(PROGRESSION_SLOT, progressionIcon(village));
		this.getContainer().setItem(SUPPLY_CONTRACT_SLOT, contractIcon(player, village, VillageContracts.ContractType.SUPPLY));
		this.getContainer().setItem(DEFENSE_CONTRACT_SLOT, contractIcon(player, village, VillageContracts.ContractType.DEFENSE));
		this.getContainer().setItem(RUINS_CONTRACT_SLOT, available.contains(VillageContracts.ContractType.RUINS_EXPEDITION)
			? contractIcon(player, village, VillageContracts.ContractType.RUINS_EXPEDITION) : glass.copy());
		this.getContainer().setItem(TOWER_CONTRACT_SLOT, available.contains(VillageContracts.ContractType.TOWER_EXPEDITION)
			? contractIcon(player, village, VillageContracts.ContractType.TOWER_EXPEDITION) : glass.copy());
	}

	private void choose(final ServerPlayer player, final MissionService.MissionOffer offer) {
		boolean accepted = MissionService.acceptOffer(player, this.headId(), offer.id());
		String reason = accepted ? "accepted" : MissionService.lastRejection(player.getUUID());
		recorder.chose(player, offer.id(), accepted, reason);
		McStellaVillages.LOGGER.info(
			"[BEHAVIOR] mod={} event=mission_board_choice owner={} offer={} accepted={} reason={}",
			McStellaVillages.MOD_ID, player.getUUID(), offer.id(), accepted, reason
		);
		player.closeContainer();
		if (accepted) {
			String buff = offer.kind() == VillageWorldData.MissionKind.NEMESIS
				? MissionService.lastAcceptedNemesisBuff(player.getUUID())
				: "";
			player.sendSystemMessage(Component.literal(buff.isEmpty()
				? "Mission accepted. Your map marks the target."
				: "Mission accepted. Your map marks the target. Nemesis Buff: " + buff + "."));
		} else {
			player.sendSystemMessage(Component.literal(
				"The village cannot give you that mission: " + reasonText(reason)
			));
		}
	}

	private void slayer(final ServerPlayer player) {
		String reason = MissionService.acceptSlayerContract(player, this.headId());
		McStellaVillages.LOGGER.info("[BEHAVIOR] mod={} event=slayer_board_choice owner={} accepted={} reason={}",
			McStellaVillages.MOD_ID, player.getUUID(), reason == null, reason == null ? "accepted" : reason);
		if (reason == null) {
			player.closeContainer();
			player.sendSystemMessage(Component.literal("Contract accepted. Your map marks the enraged red slime."));
			return;
		}
		player.sendSystemMessage(Component.literal("The duke cannot give you that contract: " + reasonText(reason)));
		this.sendAllDataToRemote();
	}

	static String reasonText(final String reason) {
		return switch (reason) {
			case "no_safe_target" -> "no safe place to find that target right now";
			case "slayer_active" -> "you already hunt the enraged red slime";
			case "head_missing_or_out_of_range" -> "you walked too far from the patrol head";
			case "stale_offer", "stale_or_foreign_head" -> "the board changed, so open it again";
			case "head_not_registered" -> "this village is not registered";
			case "contract_unavailable" -> "that contract is not available here";
			case "claim_missing_supply_items" -> "you do not have the required supply items";
			case "claim_incomplete_objective" -> "the contract objective is not complete yet";
			case "claim_already_claimed" -> "this contract has already been claimed";
			case "claim_foreign_owner" -> "this contract belongs to another player";
			case "claim_unknown_contract" -> "this contract is no longer active";
			default -> "something went wrong (" + reason + ")";
		};
	}

	@Override
	public ItemStack quickMoveStack(final Player player, final int slot) {
		return ItemStack.EMPTY;
	}

	@Override
	public boolean stillValid(final Player player) {
		double rangeSq = (double) MissionService.MISSION_MENU_RANGE * MissionService.MISSION_MENU_RANGE;
		if (this.boardPos != null) {
			return player.distanceToSqr(Vec3.atCenterOf(this.boardPos)) <= rangeSq;
		}
		return this.head != null && this.head.isAlive() && player.distanceToSqr(this.head) <= rangeSq;
	}
}
