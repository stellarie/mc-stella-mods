package com.stella.tower.runesmith;

import com.stella.tower.RuneData;
import com.stella.tower.StellaTower;
import com.stella.tower.TowerItems;
import com.stella.tower.TowerRunes;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Prediction;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * 3x3 crafting grid (slots 0..8) + result slot (slot 9) + player inventory (slots 10..45)
 * with synced ContainerData for live predicted equipment grade (0 = none, 1..4 = LOW..MYTH).
 */
public final class RunesmithMenu extends AbstractContainerMenu {
	public static final int GRID_START = 0;
	public static final int GRID_END = 9;
	public static final int CENTER_SLOT = 4;
	public static final int RESULT_SLOT = 9;
	private static final int INVENTORY_START = 10;
	private static final int INVENTORY_END = 46;

	private static final Identifier BLAZE_CORE_ID = Identifier.parse("mod-stella-nether:blaze_core");
	private static final Identifier RUNE_DUST_ID = StellaTower.id("rune_dust");
	private static final Identifier AETHERIAL_CATALYST_ID = StellaTower.id("aetherial_catalyst");
	private static final Identifier DEEPSTONE_CATALYST_ID = StellaTower.id("deepstone_catalyst");
	private static final Identifier STARFORGE_CATALYST_ID = StellaTower.id("starforge_catalyst");
	private static final String EQUIPS_NAMESPACE = "mod-stella-equips-enchants";

	private static final int DATA_PREDICTED_GRADE = 0;
	private static final int DATA_ASCENSION_LEVEL = 1;
	private static final int DATA_ASCENSION_CHANCE = 2;
	private static final int DATA_ASCENSION_COST = 3;
	private static final int DATA_COUNT = 4;

	public static final MenuType<RunesmithMenu> TYPE = Registry.register(
		BuiltInRegistries.MENU,
		StellaTower.id("runesmith_table"),
		new MenuType<>(RunesmithMenu::new, FeatureFlags.VANILLA_SET)
	);

	private final ContainerLevelAccess access;
	private final Inventory playerInventory;
	private final SimpleContainer grid;
	private final SimpleContainer result = new SimpleContainer(1);
	private final ContainerData data;
	private boolean updating;

	public RunesmithMenu(final int containerId, final Inventory inventory) {
		this(containerId, inventory, ContainerLevelAccess.NULL, new SimpleContainerData(DATA_COUNT));
	}

	public RunesmithMenu(final int containerId, final Inventory inventory, final ContainerLevelAccess access) {
		this(containerId, inventory, access, new SimpleContainerData(DATA_COUNT));
	}

	private RunesmithMenu(
		final int containerId,
		final Inventory inventory,
		final ContainerLevelAccess access,
		final ContainerData data
	) {
		super(TYPE, containerId);
		this.access = access;
		this.playerInventory = inventory;
		this.data = data;
		this.grid = new SimpleContainer(9) {
			@Override
			public void setChanged() {
				super.setChanged();
				RunesmithMenu.this.slotsChanged(this);
			}
		};

		// 3x3 crafting grid: slots 0..8
		for (int row = 0; row < 3; row++) {
			for (int col = 0; col < 3; col++) {
				int index = col + row * 3;
				this.addSlot(new Slot(this.grid, index, 30 + col * 18, 17 + row * 18));
			}
		}

		// Result slot: slot 9
		this.addSlot(new Slot(this.result, 0, 124, 35) {
			@Override
			public boolean mayPlace(final ItemStack stack) {
				return false;
			}

			@Override
			public void onTake(final Player player, final ItemStack stack) {
				if (RunesmithMenu.this.isAscensionMode()) {
					RunesmithMenu.this.performAscension(player, stack);
				} else {
					RunesmithMenu.this.consumeInputs();
				}
				super.onTake(player, stack);
			}
		});

		// Player inventory: slots 10..45
		this.addStandardInventorySlots(inventory, 8, 84);
		this.addDataSlots(this.data);
	}

	public static void register() {
	}

	/** Synced predicted grade code: 0 = none, 1 = LOW, 2 = MID, 3 = HIGH, 4 = MYTH. */
	public int predictedGradeCode() {
		return this.data.get(DATA_PREDICTED_GRADE);
	}

	public RunecraftGrade predictedGrade() {
		return RunecraftGrade.fromSyncedCode(this.data.get(DATA_PREDICTED_GRADE));
	}

	/** True when the 3x3 grid is configured for +11..+20 Ascension Refinement. */
	public boolean isAscensionMode() {
		return this.data.get(DATA_ASCENSION_LEVEL) >= RunecraftData.ASCENSION_MIN_LEVEL;
	}

	/** Current refine level (10..19) of the item being ascended, or 0 if not in Ascension mode. */
	public int ascensionCurrentLevel() {
		return this.data.get(DATA_ASCENSION_LEVEL);
	}

	/** Synced Ascension success chance percentage (0..100). */
	public int ascensionChancePercent() {
		return this.data.get(DATA_ASCENSION_CHANCE);
	}

	/** Synced Ascension Rune Dust cost. */
	public int ascensionDustCost() {
		return this.data.get(DATA_ASCENSION_COST);
	}

	@Override
	public void slotsChanged(final Container container) {
		if (!this.updating) {
			this.updateResult();
		}
	}

	@Override
	public boolean stillValid(final Player player) {
		return stillValid(this.access, player, RunesmithTableBlock.BLOCK);
	}

	@Override
	public boolean canTakeItemForPickAll(final ItemStack carried, final Slot target) {
		return target.container != this.result && super.canTakeItemForPickAll(carried, target);
	}

	@Override
	public void removed(final Player player) {
		super.removed(player);
		this.result.clearContent();
		this.access.execute((level, pos) -> this.clearContainer(player, this.grid));
	}

	@Override
	public ItemStack quickMoveStack(final Player player, final int slotIndex) {
		Slot slot = this.slots.get(slotIndex);
		if (!slot.hasItem()) {
			return ItemStack.EMPTY;
		}
		ItemStack stack = slot.getItem();
		ItemStack original = stack.copy();
		if (slotIndex == RESULT_SLOT) {
			if (this.isAscensionMode()) {
				return ItemStack.EMPTY;
			}
			if (!this.moveItemStackTo(stack, INVENTORY_START, INVENTORY_END, true)) {
				return ItemStack.EMPTY;
			}
			slot.onQuickCraft(stack, original);
		} else if (slotIndex >= GRID_START && slotIndex < GRID_END) {
			if (!this.moveItemStackTo(stack, INVENTORY_START, INVENTORY_END, false)) {
				return ItemStack.EMPTY;
			}
		} else if (!this.moveItemStackTo(stack, GRID_START, GRID_END, false)) {
			return ItemStack.EMPTY;
		}
		if (stack.isEmpty()) {
			slot.setByPlayer(ItemStack.EMPTY);
		} else {
			slot.setChanged();
		}
		if (stack.getCount() == original.getCount()) {
			return ItemStack.EMPTY;
		}
		slot.onTake(player, slotIndex == RESULT_SLOT ? original : stack);
		if (slotIndex == RESULT_SLOT) {
			player.drop(stack, false, Prediction.PREDICTED);
		}
		return original;
	}

	private void consumeInputs() {
		this.updating = true;
		try {
			for (int i = 0; i < 9; i++) {
				ItemStack stack = this.grid.getItem(i);
				if (!stack.isEmpty()) {
					stack.shrink(1);
					if (stack.isEmpty()) {
						this.grid.setItem(i, ItemStack.EMPTY);
					}
				}
			}
		} finally {
			this.updating = false;
		}
		this.updateResult();
	}

	private void updateResult() {
		// Check +11..+20 Ascension mode first
		AscensionPlan plan = detectAscension();
		if (plan != null) {
			this.data.set(DATA_PREDICTED_GRADE, 0);
			this.data.set(DATA_ASCENSION_LEVEL, plan.currentLevel());
			this.data.set(DATA_ASCENSION_CHANCE, (int) Math.round(plan.chance() * 100.0));
			this.data.set(DATA_ASCENSION_COST, plan.dustCost());
			if (plan.availableDust() >= plan.dustCost()) {
				ItemStack preview = this.grid.getItem(plan.gearSlot()).copyWithCount(1);
				RunecraftData.applyAscension(preview, plan.targetLevel());
				this.result.setItem(0, preview);
			} else {
				this.result.setItem(0, ItemStack.EMPTY);
			}
			return;
		}

		this.data.set(DATA_ASCENSION_LEVEL, 0);
		this.data.set(DATA_ASCENSION_CHANCE, 0);
		this.data.set(DATA_ASCENSION_COST, 0);

		List<RuneData> runes = new ArrayList<>();
		int totalFloor = 0;
		boolean hasAetherialCatalyst = false;
		for (int i = 0; i < 9; i++) {
			ItemStack stack = this.grid.getItem(i);
			if (isTowerRune(stack)) {
				RuneData rune = stack.get(TowerItems.RUNE_DATA);
				if (rune != null) {
					runes.add(rune);
					totalFloor += Math.max(1, rune.floor());
				}
			} else if (isAetherialCatalyst(stack)) {
				hasAetherialCatalyst = true;
			}
		}

		if (runes.isEmpty()) {
			this.data.set(DATA_PREDICTED_GRADE, 0);
			this.result.setItem(0, ItemStack.EMPTY);
			return;
		}

		double avgFloor = (double) totalFloor / runes.size();
		if (hasAetherialCatalyst) {
			avgFloor += 15.0;
		}
		RunecraftGrade grade = RunecraftGrade.fromAverageFloor(avgFloor);
		this.data.set(DATA_PREDICTED_GRADE, grade.syncedCode());

		ItemStack output = evaluateRecipe(runes, grade);
		this.result.setItem(0, output);
	}

	private record AscensionPlan(
		int gearSlot,
		int currentLevel,
		int targetLevel,
		int dustCost,
		int availableDust,
		double chance,
		boolean protectDurability
	) {
	}

	private AscensionPlan detectAscension() {
		int gearSlot = -1;
		boolean hasGridDust = false;
		int gridDust = 0;
		boolean hasWhetstone = false;
		boolean hasDeepstone = false;
		boolean hasStarforge = false;
		boolean hasDiamondBlock = false;

		for (int i = 0; i < 9; i++) {
			ItemStack stack = this.grid.getItem(i);
			if (stack.isEmpty()) {
				continue;
			}
			if (isRuneDust(stack)) {
				hasGridDust = true;
				gridDust += stack.getCount();
			} else if (isWhetstone(stack)) {
				hasWhetstone = true;
			} else if (isDeepstoneCatalyst(stack)) {
				hasDeepstone = true;
			} else if (isStarforgeCatalyst(stack)) {
				hasStarforge = true;
			} else if (stack.is(Items.DIAMOND_BLOCK)) {
				hasDiamondBlock = true;
			} else if (isAscendableGear(stack)) {
				if (gearSlot != -1) {
					return null;
				}
				gearSlot = i;
			} else {
				return null;
			}
		}

		if (gearSlot == -1 || !hasGridDust) {
			return null;
		}

		ItemStack gear = this.grid.getItem(gearSlot);
		int currentLevel = RunecraftData.getRefineLevel(gear);
		if (currentLevel < RunecraftData.ASCENSION_MIN_LEVEL || currentLevel >= RunecraftData.ASCENSION_MAX_LEVEL) {
			return null;
		}

		int targetLevel = currentLevel + 1;
		int dustCost = RunecraftData.ascensionDustCost(targetLevel);
		int invDust = countInventoryRuneDust();
		double chance = RunecraftData.ascensionBaseChance(targetLevel);
		if (hasWhetstone) {
			chance += targetLevel == RunecraftData.ASCENSION_MAX_LEVEL ? 0.10 : 0.25;
		}
		if (hasDeepstone) {
			chance += 0.15;
		}
		if (hasStarforge) {
			chance += 0.10;
		}
		if (hasDiamondBlock) {
			chance += 0.08;
		}
		chance = Math.max(0.0, Math.min(1.0, chance));
		boolean protectDurability = hasWhetstone || hasStarforge;

		return new AscensionPlan(gearSlot, currentLevel, targetLevel, dustCost, gridDust + invDust, chance, protectDurability);
	}

	private void performAscension(final Player player, final ItemStack takenStack) {
		AscensionPlan plan = detectAscension();
		if (plan == null || plan.availableDust() < plan.dustCost()) {
			takenStack.setCount(0);
			this.updateResult();
			return;
		}

		this.updating = true;
		try {
			// Consume required Rune Dust from grid first, then player inventory
			int remaining = plan.dustCost();
			for (int i = 0; i < 9 && remaining > 0; i++) {
				ItemStack stack = this.grid.getItem(i);
				if (isRuneDust(stack)) {
					int take = Math.min(remaining, stack.getCount());
					stack.shrink(take);
					remaining -= take;
					if (stack.isEmpty()) {
						this.grid.setItem(i, ItemStack.EMPTY);
					}
				}
			}
			for (int i = 0; i < this.playerInventory.getContainerSize() && remaining > 0; i++) {
				ItemStack stack = this.playerInventory.getItem(i);
				if (isRuneDust(stack)) {
					int take = Math.min(remaining, stack.getCount());
					stack.shrink(take);
					remaining -= take;
				}
			}

			// Consume 1 of each booster item in the grid
			for (int i = 0; i < 9; i++) {
				ItemStack stack = this.grid.getItem(i);
				if (isWhetstone(stack) || isDeepstoneCatalyst(stack) || isStarforgeCatalyst(stack) || stack.is(Items.DIAMOND_BLOCK)) {
					stack.shrink(1);
					if (stack.isEmpty()) {
						this.grid.setItem(i, ItemStack.EMPTY);
					}
				}
			}

			if (!player.level().isClientSide()) {
				boolean succeeded = player.getRandom().nextDouble() < plan.chance();
				if (succeeded) {
					this.grid.setItem(plan.gearSlot(), ItemStack.EMPTY);
					RunecraftData.applyAscension(takenStack, plan.targetLevel());
					player.level().playSound(
						null,
						player.blockPosition(),
						SoundEvents.PLAYER_LEVELUP,
						SoundSource.PLAYERS,
						0.8F,
						1.2F
					);
					String msg = "[Ascension] Success! Gear ascended to +" + plan.targetLevel()
						+ (plan.targetLevel() == RunecraftData.ASCENSION_MAX_LEVEL ? " [SOVEREIGN MASTERY]" : "");
					if (player instanceof net.minecraft.server.level.ServerPlayer sp) {
						sp.sendSystemMessage(Component.literal(msg).withStyle(ChatFormatting.GOLD), true);
					}
				} else {
					// Keep item in grid at current refine level; apply 15% durability damage unless protected
					ItemStack source = this.grid.getItem(plan.gearSlot());
					if (!plan.protectDurability() && source.isDamageableItem()) {
						int maxDamage = source.getMaxDamage();
						int penalty = Math.max(1, (int) Math.round(maxDamage * 0.15));
						int nextDamage = Math.min(maxDamage - 1, source.getDamageValue() + penalty);
						source.setDamageValue(nextDamage);
					}
					takenStack.setCount(0);
					player.level().playSound(
						null,
						player.blockPosition(),
						SoundEvents.ANVIL_LAND,
						SoundSource.PLAYERS,
						0.7F,
						0.8F
					);
					String msg = "[Ascension] Failed +" + plan.currentLevel() + "->+" + plan.targetLevel()
						+ (plan.protectDurability() ? " (Durability Protected)" : " (-15% Durability)");
					if (player instanceof net.minecraft.server.level.ServerPlayer sp) {
						sp.sendSystemMessage(Component.literal(msg).withStyle(ChatFormatting.RED), true);
					}
				}
			}
		} finally {
			this.updating = false;
		}
		this.updateResult();
	}

	private int countInventoryRuneDust() {
		int total = 0;
		for (int i = 0; i < this.playerInventory.getContainerSize(); i++) {
			ItemStack stack = this.playerInventory.getItem(i);
			if (isRuneDust(stack)) {
				total += stack.getCount();
			}
		}
		return total;
	}

	private ItemStack evaluateRecipe(final List<RuneData> runes, final RunecraftGrade grade) {
		ItemStack center = this.grid.getItem(CENTER_SLOT);

		// 1. Tri-Realm Convergence Upgrade: existing Tri-Realm Mythic in center + realm mats + 1+ rune
		if (RunesmithItems.isTriRealm(center)) {
			ItemStack upgraded = tryTriRealmConvergenceUpgrade(center, runes, grade);
			if (!upgraded.isEmpty()) {
				return upgraded;
			}
		}

		// 1b. Diamond-Cut Rune Dust Synthesis: 4 Diamond + 1 Tower Rune -> 16 Rune Dust
		if (runes.size() == 1 && isDiamondCutDustRecipe()) {
			return new ItemStack(RunesmithItems.RUNE_DUST, 16);
		}

		// All other recipes require at least 2 Tower Runes.
		if (runes.size() < 2) {
			return ItemStack.EMPTY;
		}

		// 2. Tri-Realm Mythic Forging: Overworld + Nether + End mats + 2+ Runes
		ItemStack triRealm = tryTriRealmForge(runes, grade);
		if (!triRealm.isEmpty()) {
			return triRealm;
		}

		// 3. Diamond/Netherite Upgrade: center slot has vanilla Diamond/Netherite gear + 2+ Runes
		Item upgradeTarget = upgradeTargetFor(center);
		if (upgradeTarget != null && onlyRunesOutsideCenter()) {
			ItemStack upgraded = center.transmuteCopy(upgradeTarget, 1);
			RunecraftData.applyToStack(upgraded, grade, RunecraftData.STAGE_NONE);
			return applyRunes(upgraded, runes);
		}

		// 3b. Runecraft Offhand Relics: 2+ Runes + relic materials (+optional Aetherial Catalyst)
		Item relicTarget = matchOffhandRelic();
		if (relicTarget != null) {
			ItemStack forged = new ItemStack(relicTarget);
			RunecraftData.applyToStack(forged, grade, RunecraftData.STAGE_NONE);
			return applyRunes(forged, runes);
		}

		// 4. Fresh Runecraft Gear: 2+ Runes + core materials
		Item freshTarget = matchFreshRunecraft();
		if (freshTarget != null) {
			ItemStack forged = new ItemStack(freshTarget);
			RunecraftData.applyToStack(forged, grade, RunecraftData.STAGE_NONE);
			return applyRunes(forged, runes);
		}

		return ItemStack.EMPTY;
	}

	private ItemStack tryTriRealmConvergenceUpgrade(
		final ItemStack center,
		final List<RuneData> runes,
		final RunecraftGrade grade
	) {
		RunecraftData existing = center.get(RunecraftData.TYPE);
		int currentStage = existing != null ? existing.convergenceStage() : RunecraftData.STAGE_CONVERGED;
		if (currentStage >= RunecraftData.STAGE_ASCENDANT) {
			return ItemStack.EMPTY;
		}
		if (!hasTriRealmMaterials(CENTER_SLOT)) {
			return ItemStack.EMPTY;
		}
		int nextStage = currentStage + 1;
		int requiredFloor = nextStage == RunecraftData.STAGE_AWAKENED ? 50 : 90;
		boolean hasHighEnoughRune = false;
		for (RuneData rune : runes) {
			if (rune.floor() >= requiredFloor) {
				hasHighEnoughRune = true;
				break;
			}
		}
		if (!hasHighEnoughRune) {
			return ItemStack.EMPTY;
		}

		ItemStack upgraded = center.copyWithCount(1);
		RunecraftGrade finalGrade = existing != null && existing.grade().ordinal() > grade.ordinal()
			? existing.grade()
			: grade;
		RunecraftData.applyToStack(upgraded, finalGrade, nextStage);
		return applyRunes(upgraded, runes);
	}

	private ItemStack tryTriRealmForge(final List<RuneData> runes, final RunecraftGrade grade) {
		if (!hasTriRealmMaterials(-1)) {
			return ItemStack.EMPTY;
		}
		Item target = null;
		int blazeRods = 0;
		boolean hasIngot = false;
		for (int i = 0; i < 9; i++) {
			ItemStack stack = this.grid.getItem(i);
			if (stack.isEmpty() || isTowerRune(stack) || isAetherialCatalyst(stack)) {
				continue;
			}
			if (stack.is(Items.NETHERITE_SWORD) || stack.is(Items.DIAMOND_SWORD)
				|| stack.is(RunesmithItems.RUNECRAFT_SWORD) || stack.is(RunesmithItems.RUNECRAFT_GREATSWORD)) {
				target = RunesmithItems.TRIREALM_WORLDCLEAVER;
			} else if (stack.is(Items.BOW) || stack.is(RunesmithItems.RUNECRAFT_BOW)) {
				target = RunesmithItems.TRIREALM_ECLIPSE_BOW;
			} else if (stack.is(Items.GOLDEN_HELMET) || stack.is(Items.DIAMOND_HELMET)
				|| stack.is(Items.NETHERITE_HELMET) || stack.is(RunesmithItems.RUNECRAFT_HELMET)) {
				target = RunesmithItems.TRIREALM_CROWN;
			} else if (stack.is(Items.AMETHYST_SHARD) || stack.is(RunesmithItems.RUNECRAFT_STAFF)) {
				target = RunesmithItems.TRIREALM_CONVERGENCE_STAFF;
			} else if (stack.is(Items.BLAZE_ROD)) {
				blazeRods++;
			} else if (stack.is(Items.DIAMOND) || stack.is(Items.NETHERITE_INGOT)) {
				hasIngot = true;
			}
		}
		if (target == null) {
			if (blazeRods >= 2) {
				target = RunesmithItems.TRIREALM_CONVERGENCE_STAFF;
			} else if (hasIngot) {
				target = RunesmithItems.TRIREALM_WORLDCLEAVER;
			} else {
				return ItemStack.EMPTY;
			}
		}
		ItemStack forged = new ItemStack(target);
		RunecraftData.applyToStack(forged, grade, RunecraftData.STAGE_CONVERGED);
		return applyRunes(forged, runes);
	}

	private boolean hasTriRealmMaterials(final int ignoreSlot) {
		boolean overworld = false;
		boolean nether = false;
		boolean end = false;
		for (int i = 0; i < 9; i++) {
			if (i == ignoreSlot) {
				continue;
			}
			ItemStack stack = this.grid.getItem(i);
			if (stack.isEmpty() || isTowerRune(stack) || isAetherialCatalyst(stack)) {
				continue;
			}
			if (isOverworldMat(stack)) {
				overworld = true;
			} else if (isNetherMat(stack)) {
				nether = true;
			} else if (isEndMat(stack)) {
				end = true;
			}
		}
		return overworld && nether && end;
	}

	private boolean isDiamondCutDustRecipe() {
		int diamonds = 0;
		int runeSlots = 0;
		for (int i = 0; i < 9; i++) {
			ItemStack stack = this.grid.getItem(i);
			if (stack.isEmpty()) {
				continue;
			}
			if (stack.is(Items.DIAMOND)) {
				diamonds++;
			} else if (isTowerRune(stack)) {
				runeSlots++;
			} else {
				return false;
			}
		}
		return diamonds == 4 && runeSlots == 1;
	}

	private boolean onlyRunesOutsideCenter() {
		for (int i = 0; i < 9; i++) {
			if (i == CENTER_SLOT) {
				continue;
			}
			ItemStack stack = this.grid.getItem(i);
			if (!stack.isEmpty() && !isTowerRune(stack) && !isAetherialCatalyst(stack)) {
				return false;
			}
		}
		return true;
	}

	private Item matchOffhandRelic() {
		int shields = 0;
		int books = 0;
		int arcaneGems = 0;
		int feathers = 0;
		int emeralds = 0;
		int lanternCores = 0;
		int glowstoneDust = 0;
		for (int i = 0; i < 9; i++) {
			ItemStack stack = this.grid.getItem(i);
			if (stack.isEmpty() || isTowerRune(stack) || isAetherialCatalyst(stack)) {
				continue;
			}
			if (stack.is(Items.SHIELD)) {
				shields++;
			} else if (stack.is(Items.BOOK)) {
				books++;
			} else if (stack.is(Items.AMETHYST_SHARD) || stack.is(Items.LAPIS_LAZULI)) {
				arcaneGems++;
			} else if (stack.is(Items.FEATHER)) {
				feathers++;
			} else if (stack.is(Items.EMERALD)) {
				emeralds++;
			} else if (stack.is(Items.LANTERN) || stack.is(Items.SOUL_LANTERN) || stack.is(Items.DIAMOND)) {
				lanternCores++;
			} else if (stack.is(Items.GLOWSTONE_DUST)) {
				glowstoneDust++;
			} else {
				return null;
			}
		}

		int total = shields + books + arcaneGems + feathers + emeralds + lanternCores + glowstoneDust;
		if (shields == 1 && total == 1) {
			return RunesmithItems.RUNECRAFT_AEGIS_CREST;
		}
		if (books == 1 && arcaneGems == 1 && total == 2) {
			return RunesmithItems.RUNECRAFT_GRIMOIRE_FOCUS;
		}
		if (feathers == 1 && emeralds == 1 && total == 2) {
			return RunesmithItems.RUNECRAFT_QUIVER_CHARM;
		}
		if (lanternCores == 1 && glowstoneDust == 1 && total == 2) {
			return RunesmithItems.RUNECRAFT_PROSPECTOR_LANTERN;
		}
		return null;
	}

	private Item matchFreshRunecraft() {
		int ingots = 0;
		int sticks = 0;
		int strings = 0;
		int leather = 0;
		int magicCores = 0;
		for (int i = 0; i < 9; i++) {
			ItemStack stack = this.grid.getItem(i);
			if (stack.isEmpty() || isTowerRune(stack) || isAetherialCatalyst(stack)) {
				continue;
			}
			if (stack.is(Items.DIAMOND) || stack.is(Items.NETHERITE_INGOT)) {
				ingots++;
			} else if (stack.is(Items.STICK)) {
				sticks++;
			} else if (stack.is(Items.STRING)) {
				strings++;
			} else if (stack.is(Items.LEATHER)) {
				leather++;
			} else if (stack.is(Items.BLAZE_ROD) || stack.is(Items.AMETHYST_SHARD)) {
				magicCores++;
			} else {
				return null;
			}
		}

		// Weapons, Staff & Runeforged Tools
		if (magicCores >= 1 && sticks >= 1 && ingots == 0 && strings == 0 && leather == 0) {
			return RunesmithItems.RUNECRAFT_STAFF;
		}
		if (strings >= 1 && sticks >= 1 && ingots == 0 && leather == 0 && magicCores == 0) {
			return RunesmithItems.RUNECRAFT_BOW;
		}
		if (sticks == 1 && strings == 0 && leather == 0 && magicCores == 0) {
			if (ingots == 1) {
				return RunesmithItems.RUNECRAFT_SWORD;
			}
			if (ingots >= 2) {
				return RunesmithItems.RUNECRAFT_GREATSWORD;
			}
		}
		if (sticks >= 2 && strings == 0 && leather == 0 && magicCores == 0) {
			if (ingots == 1) {
				return RunesmithItems.RUNECRAFT_SHOVEL;
			}
			if (ingots == 2) {
				return RunesmithItems.RUNECRAFT_HOE;
			}
			if (ingots == 3) {
				return RunesmithItems.RUNECRAFT_PICKAXE;
			}
			if (ingots >= 4) {
				return RunesmithItems.RUNECRAFT_AXE;
			}
		}

		// Armor (1+ ingot + leather count selects piece)
		if (ingots >= 1 && leather >= 1 && sticks == 0 && strings == 0 && magicCores == 0) {
			return switch (leather) {
				case 1 -> RunesmithItems.RUNECRAFT_BOOTS;
				case 2 -> RunesmithItems.RUNECRAFT_HELMET;
				case 3 -> RunesmithItems.RUNECRAFT_LEGGINGS;
				default -> RunesmithItems.RUNECRAFT_CHESTPLATE;
			};
		}

		return null;
	}

	private static Item upgradeTargetFor(final ItemStack center) {
		if (center.is(Items.DIAMOND_SWORD) || center.is(Items.NETHERITE_SWORD)) {
			return RunesmithItems.RUNECRAFT_SWORD;
		}
		if (center.is(Items.DIAMOND_PICKAXE) || center.is(Items.NETHERITE_PICKAXE)) {
			return RunesmithItems.RUNECRAFT_PICKAXE;
		}
		if (center.is(Items.DIAMOND_AXE) || center.is(Items.NETHERITE_AXE)) {
			return RunesmithItems.RUNECRAFT_AXE;
		}
		if (center.is(Items.DIAMOND_SHOVEL) || center.is(Items.NETHERITE_SHOVEL)) {
			return RunesmithItems.RUNECRAFT_SHOVEL;
		}
		if (center.is(Items.DIAMOND_HOE) || center.is(Items.NETHERITE_HOE)) {
			return RunesmithItems.RUNECRAFT_HOE;
		}
		if (center.is(Items.BOW)) {
			return RunesmithItems.RUNECRAFT_BOW;
		}
		if (center.is(Items.DIAMOND_HELMET) || center.is(Items.NETHERITE_HELMET)) {
			return RunesmithItems.RUNECRAFT_HELMET;
		}
		if (center.is(Items.DIAMOND_CHESTPLATE) || center.is(Items.NETHERITE_CHESTPLATE)) {
			return RunesmithItems.RUNECRAFT_CHESTPLATE;
		}
		if (center.is(Items.DIAMOND_LEGGINGS) || center.is(Items.NETHERITE_LEGGINGS)) {
			return RunesmithItems.RUNECRAFT_LEGGINGS;
		}
		if (center.is(Items.DIAMOND_BOOTS) || center.is(Items.NETHERITE_BOOTS)) {
			return RunesmithItems.RUNECRAFT_BOOTS;
		}
		return null;
	}

	private static ItemStack applyRunes(final ItemStack gear, final List<RuneData> runes) {
		ItemStack current = gear;
		for (RuneData rune : runes) {
			ItemStack next = TowerRunes.apply(current, rune);
			if (!next.isEmpty()) {
				current = next;
			}
		}
		return current;
	}

	private static boolean isTowerRune(final ItemStack stack) {
		return stack.is(TowerItems.RUNE) || stack.is(RunesmithItems.RUNES_TAG);
	}

	private static boolean isAscendableGear(final ItemStack stack) {
		return RunesmithItems.isAscendable(stack)
			|| stack.has(RunecraftData.TYPE);
	}

	private static boolean isRuneDust(final ItemStack stack) {
		return !stack.isEmpty() && BuiltInRegistries.ITEM.getKey(stack.getItem()).equals(RUNE_DUST_ID);
	}

	private static boolean isAetherialCatalyst(final ItemStack stack) {
		return !stack.isEmpty() && BuiltInRegistries.ITEM.getKey(stack.getItem()).equals(AETHERIAL_CATALYST_ID);
	}

	private static boolean isDeepstoneCatalyst(final ItemStack stack) {
		return !stack.isEmpty() && BuiltInRegistries.ITEM.getKey(stack.getItem()).equals(DEEPSTONE_CATALYST_ID);
	}

	private static boolean isStarforgeCatalyst(final ItemStack stack) {
		return !stack.isEmpty() && BuiltInRegistries.ITEM.getKey(stack.getItem()).equals(STARFORGE_CATALYST_ID);
	}

	private static boolean isWhetstone(final ItemStack stack) {
		if (stack.isEmpty()) {
			return false;
		}
		Identifier id = BuiltInRegistries.ITEM.getKey(stack.getItem());
		return id.getNamespace().equals(EQUIPS_NAMESPACE)
			&& (id.getPath().contains("whetstone") || id.getPath().contains("refine_catalyst"));
	}

	private static boolean isOverworldMat(final ItemStack stack) {
		return stack.is(Items.DIAMOND_BLOCK) || stack.is(Items.EMERALD_BLOCK);
	}

	private static boolean isNetherMat(final ItemStack stack) {
		if (stack.is(Items.BLAZE_ROD) || stack.is(Items.NETHER_STAR)) {
			return true;
		}
		return BuiltInRegistries.ITEM.getKey(stack.getItem()).equals(BLAZE_CORE_ID);
	}

	private static boolean isEndMat(final ItemStack stack) {
		return stack.is(Items.DRAGON_BREATH) || stack.is(Items.ENDER_EYE);
	}
}
