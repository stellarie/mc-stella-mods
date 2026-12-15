package com.stella.villages;

import com.stella.villages.mission.JobTrainer;
import com.stella.villages.mission.RpgJobs;
import com.stella.villages.mission.TrainerMenu;
import com.stella.villages.patrol.PatrolState;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiFunction;
import java.util.function.Function;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/**
 * Game tests for Track 1 Trainer menu overhaul (AC18-AC22):
 * always-visible job icons, below-level-10 preview, two-click confirmation,
 * Next Trial progression slot, and shipping Arcane Ward tooltip text.
 */
public final class TrainerOverhaulGameTest {
	private static final List<Item> EXPECTED_JOB_ICONS = List.of(
		Items.BOW, Items.IRON_SWORD, Items.ENCHANTED_BOOK, Items.GOLDEN_APPLE
	);
	private static final Map<String, Item> JOB_ITEMS = Map.of(
		"archer", Items.BOW, "fighter", Items.IRON_SWORD, "mage", Items.DIAMOND_HELMET, "priest", Items.IRON_CHESTPLATE
	);

	private static final class StandIn {
		private static final Map<UUID, String> JOBS = new ConcurrentHashMap<>();
		private static final Map<UUID, Set<Integer>> TRIALS = new ConcurrentHashMap<>();

		static Object install() {
			Object previous = FabricLoader.getInstance().getObjectShare().get(RpgJobs.SHARE_KEY);
			Function<ServerPlayer, String> get = player -> JOBS.getOrDefault(player.getUUID(), RpgJobs.NONE);
			BiFunction<ServerPlayer, String, Boolean> choose = (player, job) -> {
				if (player.experienceLevel < RpgJobs.MIN_LEVEL || !RpgJobs.NONE.equals(get.apply(player)) || !JOB_ITEMS.containsKey(job)) {
					return false;
				}
				JOBS.put(player.getUUID(), job);
				return true;
			};
			Function<ServerPlayer, Boolean> grantItems = player -> {
				Item item = JOB_ITEMS.get(get.apply(player));
				return item != null && player.getInventory().add(new ItemStack(item));
			};
			BiFunction<ServerPlayer, Integer, Boolean> grantTrial = (player, level) ->
				!RpgJobs.NONE.equals(get.apply(player)) && RpgJobs.isTrialLevel(level)
					&& TRIALS.computeIfAbsent(player.getUUID(), key -> ConcurrentHashMap.newKeySet()).add(level);
			Function<ServerPlayer, Set<Integer>> trialsDone = player ->
				Set.copyOf(TRIALS.computeIfAbsent(player.getUUID(), key -> ConcurrentHashMap.newKeySet()));
			FabricLoader.getInstance().getObjectShare().put(RpgJobs.SHARE_KEY,
				Map.of("get", get, "choose", choose, "grantItems", grantItems, "grantTrial", grantTrial, "trialsDone", trialsDone));
			return previous;
		}

		static void restore(final Object previous) {
			if (previous == null) {
				FabricLoader.getInstance().getObjectShare().remove(RpgJobs.SHARE_KEY);
			} else {
				FabricLoader.getInstance().getObjectShare().put(RpgJobs.SHARE_KEY, previous);
			}
		}

		static String job(final ServerPlayer player) {
			return JOBS.getOrDefault(player.getUUID(), RpgJobs.NONE);
		}

		static void setJob(final ServerPlayer player, final String job) {
			JOBS.put(player.getUUID(), job);
		}

		static void markTrialDone(final ServerPlayer player, final int level) {
			TRIALS.computeIfAbsent(player.getUUID(), key -> ConcurrentHashMap.newKeySet()).add(level);
		}
	}

	private static Mob spawnTrainer(final GameTestHelper helper) {
		Mob trainer = helper.spawn(EntityTypes.PILLAGER, 4, 2, 4);
		trainer.setNoAi(true);
		trainer.setPersistenceRequired();
		PatrolState.attach(trainer, UUID.randomUUID(), PatrolState.Role.TRAINER);
		return trainer;
	}

	private static ServerPlayer spawnPlayer(final GameTestHelper helper, final Mob trainer, final int level) {
		ServerPlayer player = helper.makeMockServerPlayerInLevel();
		Vec3 at = trainer.position().add(1.0, 0.0, 0.0);
		player.connection.teleport(at.x, at.y, at.z, 0.0F, 0.0F);
		if (player.level() instanceof ServerLevel world) {
			world.getChunkSource().move(player);
		}
		player.experienceLevel = level;
		return player;
	}

	private static TrainerMenu openMenu(final GameTestHelper helper, final Mob trainer, final ServerPlayer player) {
		InteractionResult result = UseEntityCallback.EVENT.invoker().interact(player, helper.getLevel(), InteractionHand.MAIN_HAND, trainer, null);
		helper.assertTrue(result == InteractionResult.SUCCESS && player.containerMenu instanceof TrainerMenu,
			"expected TrainerMenu, got " + player.containerMenu);
		return (TrainerMenu) player.containerMenu;
	}

	private static List<String> loreLines(final ItemStack stack) {
		List<String> lines = new ArrayList<>();
		if (stack.get(DataComponents.LORE) != null) {
			for (Component line : stack.get(DataComponents.LORE).lines()) {
				lines.add(line.getString());
			}
		}
		return lines;
	}

	private static int inventoryCount(final ServerPlayer player) {
		int count = 0;
		for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
			if (!player.getInventory().getItem(i).isEmpty()) {
				count++;
			}
		}
		return count;
	}

	private static void assertAllFourIconsPresent(final GameTestHelper helper, final TrainerMenu menu, final String context) {
		for (int i = 0; i < TrainerMenu.JOB_SLOTS.length; i++) {
			ItemStack icon = menu.getContainer().getItem(TrainerMenu.JOB_SLOTS[i]);
			helper.assertTrue(icon.is(EXPECTED_JOB_ICONS.get(i)),
				context + ": slot " + TrainerMenu.JOB_SLOTS[i] + " had " + icon.getItem() + ", expected " + EXPECTED_JOB_ICONS.get(i));
		}
	}

	@GameTest(maxTicks = 40, padding = PatrolTestSupport.VILLAGE_PADDING)
	public void allFourJobIconsAlwaysDisplayed(final GameTestHelper helper) {
		Object previous = StandIn.install();
		try {
			Mob trainer = spawnTrainer(helper);
			ServerPlayer below = spawnPlayer(helper, trainer, RpgJobs.MIN_LEVEL - 1);
			TrainerMenu belowMenu = openMenu(helper, trainer, below);
			assertAllFourIconsPresent(helper, belowMenu, "below level 10");
			below.closeContainer();

			ServerPlayer eligible = spawnPlayer(helper, trainer, RpgJobs.MIN_LEVEL);
			TrainerMenu eligibleMenu = openMenu(helper, trainer, eligible);
			assertAllFourIconsPresent(helper, eligibleMenu, "eligible level 10");
			eligible.closeContainer();

			ServerPlayer assigned = spawnPlayer(helper, trainer, RpgJobs.MIN_LEVEL + 5);
			StandIn.setJob(assigned, "archer");
			TrainerMenu assignedMenu = openMenu(helper, trainer, assigned);
			assertAllFourIconsPresent(helper, assignedMenu, "already has job");
			assigned.closeContainer();

			PatrolTestSupport.result("allFourJobIconsAlwaysDisplayed", "verified=below,eligible,assigned");
			below.discard();
			eligible.discard();
			assigned.discard();
			trainer.discard();
		} finally {
			StandIn.restore(previous);
		}
		helper.succeed();
	}

	@GameTest(maxTicks = 40, padding = PatrolTestSupport.VILLAGE_PADDING)
	public void belowLevelTenPreviewCannotChangeProgressionOrInventory(final GameTestHelper helper) {
		Object previous = StandIn.install();
		try {
			Mob trainer = spawnTrainer(helper);
			ServerPlayer player = spawnPlayer(helper, trainer, RpgJobs.MIN_LEVEL - 1);
			TrainerMenu menu = openMenu(helper, trainer, player);

			ItemStack archerIcon = menu.getContainer().getItem(TrainerMenu.JOB_SLOTS[0]);
			String lore = String.join(" ", loreLines(archerIcon));
			helper.assertTrue(lore.contains("Requires: level " + RpgJobs.MIN_LEVEL), "missing unlock requirement: " + lore);
			helper.assertTrue(lore.contains("Preview"), "missing preview notice: " + lore);

			menu.clicked(TrainerMenu.JOB_SLOTS[0], 0, ContainerInput.PICKUP, player);
			menu.clicked(TrainerMenu.JOB_SLOTS[0], 0, ContainerInput.PICKUP, player);
			menu.clicked(TrainerMenu.JOB_SLOTS[0], 0, ContainerInput.QUICK_MOVE, player);

			helper.assertTrue(RpgJobs.NONE.equals(StandIn.job(player)), "job changed below level 10: " + StandIn.job(player));
			helper.assertValueEqual(Integer.valueOf(inventoryCount(player)), Integer.valueOf(0), "inventory count");
			helper.assertTrue(menu.getCarried().isEmpty(), "carried stack was not empty");
			helper.assertTrue(menu.pendingJob() == null, "pendingJob was set below level 10: " + menu.pendingJob());
			helper.assertTrue(player.containerMenu == menu, "menu closed on preview click");

			PatrolTestSupport.result("belowLevelTenPreviewCannotChangeProgressionOrInventory",
				"job=" + StandIn.job(player) + " items=" + inventoryCount(player) + " pending=" + menu.pendingJob());
			player.closeContainer();
			player.discard();
			trainer.discard();
		} finally {
			StandIn.restore(previous);
		}
		helper.succeed();
	}

	@GameTest(maxTicks = 40, padding = PatrolTestSupport.VILLAGE_PADDING)
	public void twoMatchingClicksConfirmOnceAndSwitchAndCloseClearPending(final GameTestHelper helper) {
		Object previous = StandIn.install();
		try {
			Mob trainer = spawnTrainer(helper);
			ServerPlayer player = spawnPlayer(helper, trainer, RpgJobs.MIN_LEVEL);
			TrainerMenu menu = openMenu(helper, trainer, player);

			// First click selects archer without assigning.
			menu.clicked(TrainerMenu.JOB_SLOTS[0], 0, ContainerInput.PICKUP, player);
			helper.assertTrue("archer".equals(menu.pendingJob()), "expected pending archer, got " + menu.pendingJob());
			helper.assertTrue(RpgJobs.NONE.equals(StandIn.job(player)), "first click assigned job");
			String infoTitle = menu.getContainer().getItem(TrainerMenu.INFO_SLOT).get(DataComponents.ITEM_NAME).getString();
			helper.assertTrue(infoTitle.contains("archer"), "info slot did not show confirmation for archer: " + infoTitle);

			// Clicking a different job switches pending selection.
			menu.clicked(TrainerMenu.JOB_SLOTS[1], 0, ContainerInput.PICKUP, player);
			helper.assertTrue("fighter".equals(menu.pendingJob()), "expected pending fighter, got " + menu.pendingJob());
			helper.assertTrue(RpgJobs.NONE.equals(StandIn.job(player)), "switching selection assigned job");

			// Closing the menu clears pending selection.
			player.closeContainer();
			helper.assertTrue(menu.pendingJob() == null, "closing menu did not clear pendingJob");

			// Revalidation before committing: if level drops below 10 before second click, commit is refused.
			TrainerMenu revalMenu = openMenu(helper, trainer, player);
			revalMenu.clicked(TrainerMenu.JOB_SLOTS[2], 0, ContainerInput.PICKUP, player);
			helper.assertTrue("mage".equals(revalMenu.pendingJob()), "expected pending mage");
			player.experienceLevel = RpgJobs.MIN_LEVEL - 1;
			revalMenu.clicked(TrainerMenu.JOB_SLOTS[2], 0, ContainerInput.PICKUP, player);
			helper.assertTrue(RpgJobs.NONE.equals(StandIn.job(player)), "revalidation failed to block under-level commit");
			helper.assertTrue(revalMenu.pendingJob() == null, "failed revalidation did not clear pendingJob");
			player.closeContainer();

			// Two matching clicks in an eligible session confirm once.
			player.experienceLevel = RpgJobs.MIN_LEVEL;
			TrainerMenu confirmMenu = openMenu(helper, trainer, player);
			confirmMenu.clicked(TrainerMenu.JOB_SLOTS[2], 0, ContainerInput.PICKUP, player);
			confirmMenu.clicked(TrainerMenu.JOB_SLOTS[2], 0, ContainerInput.PICKUP, player);
			helper.assertTrue("mage".equals(StandIn.job(player)), "expected mage after two clicks, got " + StandIn.job(player));
			helper.assertValueEqual(Integer.valueOf(player.getInventory().countItem(Items.DIAMOND_HELMET)), Integer.valueOf(1), "mage job item count");
			helper.assertTrue(player.containerMenu == player.inventoryMenu, "menu did not close after confirmation");

			PatrolTestSupport.result("twoMatchingClicksConfirmOnceAndSwitchAndCloseClearPending",
				"job=" + StandIn.job(player) + " items=" + inventoryCount(player));
			player.discard();
			trainer.discard();
		} finally {
			StandIn.restore(previous);
		}
		helper.succeed();
	}

	@GameTest(maxTicks = 40, padding = PatrolTestSupport.VILLAGE_PADDING)
	public void nextTrialSlotReportsProgressionAndEnforcesEligibility(final GameTestHelper helper) {
		Object previous = StandIn.install();
		try {
			Mob trainer = spawnTrainer(helper);

			// No job -> locked Next Trial at level 40.
			ServerPlayer noJob = spawnPlayer(helper, trainer, 50);
			TrainerMenu noJobMenu = openMenu(helper, trainer, noJob);
			ItemStack noJobTrial = noJobMenu.getContainer().getItem(TrainerMenu.TRIAL_SLOT);
			helper.assertTrue(noJobTrial.is(Items.IRON_BARS), "expected locked trial icon without job, got " + noJobTrial.getItem());
			noJobMenu.clicked(TrainerMenu.TRIAL_SLOT, 0, ContainerInput.PICKUP, noJob);
			helper.assertTrue(noJobMenu.getCarried().isEmpty() && noJob.containerMenu == noJobMenu, "locked trial slot was extractable or closed");
			noJob.closeContainer();

			// Has job, level 39 -> locked Next Trial at level 40.
			ServerPlayer belowTrial = spawnPlayer(helper, trainer, RpgJobs.FIRST_TRIAL_LEVEL - 1);
			StandIn.setJob(belowTrial, "fighter");
			TrainerMenu belowMenu = openMenu(helper, trainer, belowTrial);
			ItemStack belowIcon = belowMenu.getContainer().getItem(TrainerMenu.TRIAL_SLOT);
			String belowName = belowIcon.get(DataComponents.ITEM_NAME).getString();
			helper.assertTrue(belowIcon.is(Items.IRON_BARS) && belowName.contains(String.valueOf(RpgJobs.FIRST_TRIAL_LEVEL)),
				"expected locked level 40 trial, got " + belowIcon.getItem() + " '" + belowName + "'");
			belowMenu.clicked(TrainerMenu.TRIAL_SLOT, 0, ContainerInput.QUICK_MOVE, belowTrial);
			helper.assertTrue(belowMenu.getCarried().isEmpty() && belowTrial.containerMenu == belowMenu, "locked trial slot allowed quick move");
			belowTrial.closeContainer();

			// Has job, level 40 -> eligible Boss Trial at level 40.
			belowTrial.experienceLevel = RpgJobs.FIRST_TRIAL_LEVEL;
			TrainerMenu readyMenu = openMenu(helper, trainer, belowTrial);
			ItemStack readyIcon = readyMenu.getContainer().getItem(TrainerMenu.TRIAL_SLOT);
			helper.assertTrue(readyIcon.is(Items.SKELETON_SKULL)
				&& readyIcon.get(DataComponents.ITEM_NAME).getString().contains(String.valueOf(RpgJobs.FIRST_TRIAL_LEVEL)),
				"expected eligible level 40 trial skull, got " + readyIcon.getItem());
			readyMenu.clicked(TrainerMenu.TRIAL_SLOT, 0, ContainerInput.PICKUP, belowTrial);
			// Trainer is unregistered in this fixture, so accept refuses cleanly without extracting.
			helper.assertTrue(readyMenu.getCarried().isEmpty(), "trial skull was extractable");
			belowTrial.closeContainer();

			// After completing level 40 trial, at level 40 -> locked Next Trial at level 70.
			StandIn.markTrialDone(belowTrial, RpgJobs.FIRST_TRIAL_LEVEL);
			TrainerMenu nextMenu = openMenu(helper, trainer, belowTrial);
			ItemStack nextIcon = nextMenu.getContainer().getItem(TrainerMenu.TRIAL_SLOT);
			int nextExpected = RpgJobs.FIRST_TRIAL_LEVEL + RpgJobs.TRIAL_STEP;
			String nextName = nextIcon.get(DataComponents.ITEM_NAME).getString();
			helper.assertTrue(nextIcon.is(Items.IRON_BARS) && nextName.contains(String.valueOf(nextExpected)),
				"expected locked level " + nextExpected + " trial, got " + nextIcon.getItem() + " '" + nextName + "'");
			nextMenu.clicked(TrainerMenu.TRIAL_SLOT, 0, ContainerInput.PICKUP, belowTrial);
			helper.assertTrue(nextMenu.getCarried().isEmpty() && belowTrial.containerMenu == nextMenu, "locked level 70 trial was extractable");
			belowTrial.closeContainer();

			PatrolTestSupport.result("nextTrialSlotReportsProgressionAndEnforcesEligibility",
				"first=" + RpgJobs.FIRST_TRIAL_LEVEL + " next=" + nextExpected);
			noJob.discard();
			belowTrial.discard();
			trainer.discard();
		} finally {
			StandIn.restore(previous);
		}
		helper.succeed();
	}

	@GameTest(maxTicks = 40, padding = PatrolTestSupport.VILLAGE_PADDING)
	public void arcaneWardTooltipMatchesShippingMechanics(final GameTestHelper helper) {
		Object previous = StandIn.install();
		try {
			Mob trainer = spawnTrainer(helper);
			ServerPlayer player = spawnPlayer(helper, trainer, RpgJobs.MIN_LEVEL);
			TrainerMenu menu = openMenu(helper, trainer, player);

			ItemStack mageIcon = menu.getContainer().getItem(TrainerMenu.JOB_SLOTS[2]);
			List<String> lines = loreLines(mageIcon);
			String all = String.join(" ", lines);
			for (String line : lines) {
				helper.assertTrue(line.length() <= DescriptionLines.MAX_CHARS,
					"mage lore line too long (" + line.length() + "): '" + line + "'");
			}
			for (String expected : List.of("Arcane Ward", "MATK/300 x 10% max health", "15 s unhit", "3 blocks", "MATK/300 x 5% max health")) {
				helper.assertTrue(all.contains(expected), "mage tooltip missing '" + expected + "': " + lines);
			}
			helper.assertFalse(all.contains("MATK/100"), "mage tooltip still has stale MATK/100: " + lines);

			PatrolTestSupport.result("arcaneWardTooltipMatchesShippingMechanics", "lines=" + lines.size());
			player.closeContainer();
			player.discard();
			trainer.discard();
		} finally {
			StandIn.restore(previous);
		}
		helper.succeed();
	}
}
