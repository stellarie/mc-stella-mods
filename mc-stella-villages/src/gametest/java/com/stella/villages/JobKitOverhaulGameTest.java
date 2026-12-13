package com.stella.villages;

import com.stella.villages.mission.JobKits;
import com.stella.villages.mission.JobTrainer;
import com.stella.villages.mission.RpgJobs;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiFunction;
import java.util.function.Function;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Game tests for Track 2 S06 JobKits overhaul (AC23-AC25):
 * Priest starter books belong exclusively to the Priest school,
 * Fighter confirmation grants one valid starter skillbook,
 * Archer and Mage kits remain unchanged, and missing optional integrations degrade safely.
 */
public final class JobKitOverhaulGameTest {
	private static final Identifier UNBREAKING = Identifier.parse("minecraft:unbreaking");
	private static final Set<Identifier> PRIEST_SCHOOL_IDS = Set.of(
		Identifier.fromNamespaceAndPath(JobKits.SPELLS, "holy_light"),
		Identifier.fromNamespaceAndPath(JobKits.SPELLS, "prayer_of_mending"),
		Identifier.fromNamespaceAndPath(JobKits.SPELLS, "renew"),
		Identifier.fromNamespaceAndPath(JobKits.SPELLS, "divine_shield"),
		Identifier.fromNamespaceAndPath(JobKits.SPELLS, "holy_arms"),
		Identifier.fromNamespaceAndPath(JobKits.SPELLS, "blessing_of_fortitude"),
		Identifier.fromNamespaceAndPath(JobKits.SPELLS, "smite"),
		Identifier.fromNamespaceAndPath(JobKits.SPELLS, "resurrection_ward"),
		Identifier.fromNamespaceAndPath(JobKits.SPELLS, "consecrate"),
		Identifier.fromNamespaceAndPath(JobKits.SPELLS, "guardian_angel"),
		Identifier.fromNamespaceAndPath(JobKits.SPELLS, "unbroken_vow"),
		Identifier.fromNamespaceAndPath(JobKits.SPELLS, "steadfast_prayer")
	);
	private static final Set<Identifier> FIGHTER_SCHOOL_IDS = Set.of(
		Identifier.fromNamespaceAndPath(JobKits.SPELLS, "cleave"),
		Identifier.fromNamespaceAndPath(JobKits.SPELLS, "leap_slam"),
		Identifier.fromNamespaceAndPath(JobKits.SPELLS, "whirlwind"),
		Identifier.fromNamespaceAndPath(JobKits.SPELLS, "shield_bash"),
		Identifier.fromNamespaceAndPath(JobKits.SPELLS, "charge"),
		Identifier.fromNamespaceAndPath(JobKits.SPELLS, "execute"),
		Identifier.fromNamespaceAndPath(JobKits.SPELLS, "war_cry"),
		Identifier.fromNamespaceAndPath(JobKits.SPELLS, "counter_stance"),
		Identifier.fromNamespaceAndPath(JobKits.SPELLS, "iron_skin"),
		Identifier.fromNamespaceAndPath(JobKits.SPELLS, "earthsplitter")
	);
	private static final Map<String, Item> JOB_ITEMS = Map.of(
		"archer", Items.BOW, "fighter", Items.IRON_SWORD, "mage", Items.DIAMOND_HELMET, "priest", Items.IRON_CHESTPLATE
	);
	private static final Map<Identifier, Item> STAND_IN_BOOKS = Map.of(
		JobKits.HEAL_BOOK, Items.GLOW_BERRIES,
		JobKits.BUFF_BOOK, Items.GOLDEN_APPLE,
		JobKits.FIGHTER_BOOK, Items.IRON_AXE
	);

	private static final class StandIn {
		private static final Map<UUID, String> JOBS = new ConcurrentHashMap<>();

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
			FabricLoader.getInstance().getObjectShare().put(RpgJobs.SHARE_KEY,
				Map.of("get", get, "choose", choose, "grantItems", grantItems));
			return previous;
		}

		static void restore(final Object previous) {
			if (previous == null) {
				FabricLoader.getInstance().getObjectShare().remove(RpgJobs.SHARE_KEY);
			} else {
				FabricLoader.getInstance().getObjectShare().put(RpgJobs.SHARE_KEY, previous);
			}
		}
	}

	@GameTest
	public void priestStarterBooksBelongToPriestSchool(final GameTestHelper helper) {
		ServerLevel level = helper.getLevel();
		JobKits.setItemLookup(id -> Optional.ofNullable(STAND_IN_BOOKS.get(id)));
		JobKits.setBookEnchantment(UNBREAKING);
		try {
			helper.assertTrue(PRIEST_SCHOOL_IDS.contains(JobKits.HEAL_BOOK),
				"HEAL_BOOK must belong to Priest school, got " + JobKits.HEAL_BOOK);
			helper.assertTrue(PRIEST_SCHOOL_IDS.contains(JobKits.BUFF_BOOK),
				"BUFF_BOOK must belong to Priest school, got " + JobKits.BUFF_BOOK);
			List<ItemStack> books = JobKits.books(level, "priest", level.getRandom());
			PatrolTestSupport.result("priestStarterBooksBelongToPriestSchool",
				"heal=" + JobKits.HEAL_BOOK + " buff=" + JobKits.BUFF_BOOK + " count=" + books.size());
			helper.assertTrue(books.size() == 2, "expected 2 priest books, got " + books.size());
			helper.assertTrue(books.get(0).is(Items.GLOW_BERRIES) && books.get(1).is(Items.GOLDEN_APPLE),
				"unexpected priest book items: " + books);
			helper.succeed();
		} finally {
			JobKits.setItemLookup(null);
			JobKits.setBookEnchantment(null);
		}
	}

	@GameTest
	public void fighterConfirmationGrantsOneStarterSkillbook(final GameTestHelper helper) {
		Object previous = StandIn.install();
		JobKits.setItemLookup(id -> Optional.ofNullable(STAND_IN_BOOKS.get(id)));
		JobKits.setBookEnchantment(UNBREAKING);
		try {
			helper.assertTrue(FIGHTER_SCHOOL_IDS.contains(JobKits.FIGHTER_BOOK),
				"FIGHTER_BOOK must belong to Fighter school, got " + JobKits.FIGHTER_BOOK);
			ServerPlayer player = helper.makeMockServerPlayerInLevel();
			player.experienceLevel = RpgJobs.MIN_LEVEL;
			boolean first = JobTrainer.choose(player, "fighter");
			boolean second = JobTrainer.choose(player, "fighter");
			int skillbooks = player.getInventory().countItem(Items.IRON_AXE);
			int jobItems = player.getInventory().countItem(Items.IRON_SWORD);
			PatrolTestSupport.result("fighterConfirmationGrantsOneStarterSkillbook",
				"book=" + JobKits.FIGHTER_BOOK + " first=" + first + " second=" + second
					+ " skillbooks=" + skillbooks + " jobItems=" + jobItems);
			helper.assertTrue(first, "first fighter confirmation must succeed");
			helper.assertTrue(!second, "second fighter confirmation must be refused");
			helper.assertTrue(skillbooks == 1, "expected 1 fighter skillbook, got " + skillbooks);
			helper.assertTrue(jobItems == 1, "expected 1 fighter job item, got " + jobItems);
			helper.succeed();
		} finally {
			JobKits.setItemLookup(null);
			JobKits.setBookEnchantment(null);
			StandIn.restore(previous);
		}
	}

	@GameTest
	public void archerAndMageUnchangedAndMissingIntegrationDegradesSafely(final GameTestHelper helper) {
		ServerLevel level = helper.getLevel();
		Object previous = StandIn.install();
		JobKits.setItemLookup(id -> Optional.ofNullable(STAND_IN_BOOKS.get(id)));
		JobKits.setBookEnchantment(UNBREAKING);
		try {
			List<ItemStack> archer = JobKits.books(level, "archer", level.getRandom());
			List<ItemStack> mage = JobKits.books(level, "mage", level.getRandom());
			helper.assertTrue(archer.isEmpty(), "archer kit must remain empty, got " + archer);
			helper.assertTrue(mage.isEmpty(), "mage kit must remain empty, got " + mage);

			JobKits.setItemLookup(id -> Optional.empty());
			ServerPlayer fighter = helper.makeMockServerPlayerInLevel();
			fighter.experienceLevel = RpgJobs.MIN_LEVEL;
			boolean accepted = JobTrainer.choose(fighter, "fighter");
			int jobItems = fighter.getInventory().countItem(Items.IRON_SWORD);
			int skillbooks = fighter.getInventory().countItem(Items.IRON_AXE);
			PatrolTestSupport.result("archerAndMageUnchangedAndMissingIntegrationDegradesSafely",
				"archer=" + archer.size() + " mage=" + mage.size() + " accepted=" + accepted
					+ " jobItems=" + jobItems + " skillbooks=" + skillbooks);
			helper.assertTrue(accepted, "job assignment must succeed when optional spells integration is absent");
			helper.assertTrue(jobItems == 1, "fighter must still receive job item when spells mod is absent");
			helper.assertTrue(skillbooks == 0, "no skillbook should be granted when spells mod is absent");
			helper.succeed();
		} finally {
			JobKits.setItemLookup(null);
			JobKits.setBookEnchantment(null);
			StandIn.restore(previous);
		}
	}
}
