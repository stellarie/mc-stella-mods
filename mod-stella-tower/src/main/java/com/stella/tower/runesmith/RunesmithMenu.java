package com.stella.tower.runesmith;

import com.stella.tower.RuneData;
import com.stella.tower.StellaTower;
import com.stella.tower.TowerItems;
import com.stella.tower.TowerRunes;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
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

	public static final MenuType<RunesmithMenu> TYPE = Registry.register(
		BuiltInRegistries.MENU,
		StellaTower.id("runesmith_table"),
		new MenuType<>(RunesmithMenu::new, FeatureFlags.VANILLA_SET)
	);

	private final ContainerLevelAccess access;
	private final SimpleContainer grid;
	private final SimpleContainer result = new SimpleContainer(1);
	private final ContainerData data;
	private boolean updating;

	public RunesmithMenu(final int containerId, final Inventory inventory) {
		this(containerId, inventory, ContainerLevelAccess.NULL, new SimpleContainerData(1));
	}

	public RunesmithMenu(final int containerId, final Inventory inventory, final ContainerLevelAccess access) {
		this(containerId, inventory, access, new SimpleContainerData(1));
	}

	private RunesmithMenu(
		final int containerId,
		final Inventory inventory,
		final ContainerLevelAccess access,
		final ContainerData data
	) {
		super(TYPE, containerId);
		this.access = access;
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
				RunesmithMenu.this.consumeInputs();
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
		return this.data.get(0);
	}

	public RunecraftGrade predictedGrade() {
		return RunecraftGrade.fromSyncedCode(this.data.get(0));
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
		List<RuneData> runes = new ArrayList<>();
		int totalFloor = 0;
		for (int i = 0; i < 9; i++) {
			ItemStack stack = this.grid.getItem(i);
			if (isTowerRune(stack)) {
				RuneData rune = stack.get(TowerItems.RUNE_DATA);
				if (rune != null) {
					runes.add(rune);
					totalFloor += Math.max(1, rune.floor());
				}
			}
		}

		if (runes.isEmpty()) {
			this.data.set(0, 0);
			this.result.setItem(0, ItemStack.EMPTY);
			return;
		}

		double avgFloor = (double) totalFloor / runes.size();
		RunecraftGrade grade = RunecraftGrade.fromAverageFloor(avgFloor);
		this.data.set(0, grade.syncedCode());

		ItemStack output = evaluateRecipe(runes, grade);
		this.result.setItem(0, output);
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
			if (stack.isEmpty() || isTowerRune(stack)) {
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
			if (stack.isEmpty() || isTowerRune(stack)) {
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

	private boolean onlyRunesOutsideCenter() {
		for (int i = 0; i < 9; i++) {
			if (i == CENTER_SLOT) {
				continue;
			}
			ItemStack stack = this.grid.getItem(i);
			if (!stack.isEmpty() && !isTowerRune(stack)) {
				return false;
			}
		}
		return true;
	}

	private Item matchFreshRunecraft() {
		int ingots = 0;
		int sticks = 0;
		int strings = 0;
		int leather = 0;
		int magicCores = 0;
		for (int i = 0; i < 9; i++) {
			ItemStack stack = this.grid.getItem(i);
			if (stack.isEmpty() || isTowerRune(stack)) {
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

		// Weapons & Staff
		if (magicCores >= 1 && sticks >= 1 && ingots == 0 && strings == 0 && leather == 0) {
			return RunesmithItems.RUNECRAFT_STAFF;
		}
		if (strings >= 1 && sticks >= 1 && ingots == 0 && leather == 0 && magicCores == 0) {
			return RunesmithItems.RUNECRAFT_BOW;
		}
		if (ingots == 1 && sticks >= 1 && strings == 0 && leather == 0 && magicCores == 0) {
			return RunesmithItems.RUNECRAFT_SWORD;
		}
		if (ingots >= 2 && sticks >= 1 && strings == 0 && leather == 0 && magicCores == 0) {
			return RunesmithItems.RUNECRAFT_GREATSWORD;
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
		if (center.is(Items.DIAMOND_AXE) || center.is(Items.NETHERITE_AXE)) {
			return RunesmithItems.RUNECRAFT_GREATSWORD;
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
