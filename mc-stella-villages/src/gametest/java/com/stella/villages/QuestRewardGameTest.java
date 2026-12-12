package com.stella.villages;

import com.stella.villages.data.VillageProgression;
import com.stella.villages.data.VillageWorldData;
import com.stella.villages.mission.MissionService;
import com.stella.villages.mission.PendingQuestRewards;
import com.stella.villages.mission.QuestMissions;
import com.stella.villages.mission.QuestRewards;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.Consumable;
import net.minecraft.world.item.consume_effects.ApplyStatusEffectsConsumeEffect;

/** The duke's quest rewards: tiers by mob, a budget that grows with them, and the weighted pool it buys from. */
public final class QuestRewardGameTest {
	private static final int ROLLS = 200;
	private static final long SEED = 20261003L;
	private static final Set<Item> ORES = Set.of(
		Items.DIAMOND, Items.EMERALD, Items.GOLD_INGOT, Items.LAPIS_LAZULI, Items.AMETHYST_SHARD
	);

	private enum Category { ORE, GEAR, BOOK, FOOD }

	@GameTest
	public void everyQuestTypeHasATier(final GameTestHelper helper) {
		StringBuilder listing = new StringBuilder();
		Set<Integer> seen = new TreeSet<>();
		for (Identifier id : MissionService.defaultOfferPool()) {
			int tier = QuestRewards.tierOf(BuiltInRegistries.ENTITY_TYPE.getValue(id));
			listing.append(id.getPath()).append('=').append(tier).append(' ');
			seen.add(tier);
			helper.assertTrue(tier >= 1 && tier <= QuestRewards.MAX_TIER, id + " has tier " + tier);
		}
		PatrolTestSupport.result("everyQuestTypeHasATier", listing.toString().trim());
		int ravager = QuestRewards.tierOf(EntityTypes.RAVAGER);
		helper.assertTrue(ravager == QuestRewards.MAX_TIER, "the ravager is tier " + ravager);
		helper.assertTrue(QuestRewards.tierOf(EntityTypes.EVOKER) == QuestRewards.MAX_TIER, "the evoker is not in the top ordinary tier");
		helper.assertTrue(QuestRewards.tierOf(EntityTypes.ELDER_GUARDIAN) == QuestRewards.MAX_TIER, "the elder guardian is not in the top ordinary tier");
		helper.assertTrue(QuestRewards.tierOf(EntityTypes.ZOMBIE) < ravager, "the zombie is not below the ravager");
		helper.assertTrue(seen.size() >= 3, "the pool spreads over only the tiers " + seen);
		helper.succeed();
	}

	@GameTest
	public void harderMobsPayMore(final GameTestHelper helper) {
		ServerLevel level = helper.getLevel();
		double zombie = mean(level, EntityTypes.ZOMBIE, false, 10);
		double ravager = mean(level, EntityTypes.RAVAGER, false, 10);
		double eliteZombie = mean(level, EntityTypes.ZOMBIE, true, 10);
		double threatZombie = mean(level, EntityTypes.ZOMBIE, false, 100);
		PatrolTestSupport.result("harderMobsPayMore", "zombie=" + zombie + " ravager=" + ravager + " eliteZombie=" + eliteZombie + " threatZombie=" + threatZombie);
		helper.assertTrue(zombie > 0.0, "a zombie quest pays nothing");
		helper.assertTrue(ravager >= 2.0 * zombie, "a ravager pays " + ravager + ", a zombie " + zombie);
		helper.assertTrue(eliteZombie > zombie * 1.3, "an elite zombie pays " + eliteZombie + ", an ordinary one " + zombie);
		helper.assertTrue(threatZombie > zombie * 1.3, "a level 100 zombie pays " + threatZombie + ", a level 10 one " + zombie);
		helper.succeed();
	}

	@GameTest
	public void poolHasEveryCategory(final GameTestHelper helper) {
		ServerLevel level = helper.getLevel();
		RandomSource random = RandomSource.create(SEED);
		Set<Category> seen = EnumSet.noneOf(Category.class);
		Set<Item> ores = new HashSet<>();
		for (int roll = 0; roll < ROLLS; roll++) {
			for (ItemStack stack : QuestRewards.roll(level, EntityTypes.VINDICATOR, false, 10, random)) {
				helper.assertTrue(stack.getCount() >= 1 && stack.getCount() <= stack.getMaxStackSize(), "an invalid stack: " + stack);
				Category category = categoryOf(stack);
				if (category != null) {
					seen.add(category);
				}
				if (ORES.contains(stack.getItem())) {
					ores.add(stack.getItem());
				}
			}
		}
		PatrolTestSupport.result("poolHasEveryCategory", "categories=" + seen + " ores=" + ores);
		helper.assertTrue(seen.equals(EnumSet.allOf(Category.class)), "the rolls reached only " + seen);
		helper.assertTrue(ores.size() >= 4, "the ore rolls reached only " + ores);
		helper.succeed();
	}

	@GameTest
	public void noNetheriteBelowTheTopTier(final GameTestHelper helper) {
		ServerLevel level = helper.getLevel();
		RandomSource random = RandomSource.create(SEED);
		int checked = 0;
		for (EntityType<?> type : List.of(EntityTypes.ZOMBIE, EntityTypes.VINDICATOR, EntityTypes.RAVAGER, EntityTypes.EVOKER)) {
			for (boolean elite : new boolean[] {false, true}) {
				for (int roll = 0; roll < ROLLS; roll++) {
					for (ItemStack stack : QuestRewards.roll(level, type, elite, roll % 2 == 0 ? 0 : 150, random)) {
						checked++;
						String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
						helper.assertTrue(!id.contains("netherite") && !stack.is(Items.ANCIENT_DEBRIS), type + " paid " + id);
					}
				}
			}
		}
		PatrolTestSupport.result("noNetheriteBelowTheTopTier", "stacks=" + checked);
		helper.assertTrue(checked > 0, "the rolls paid nothing");
		helper.succeed();
	}

	@GameTest
	public void tippedFoodIsHarmless(final GameTestHelper helper) {
		ServerLevel level = helper.getLevel();
		RandomSource random = RandomSource.create(SEED);
		int tipped = 0;
		for (int roll = 0; roll < ROLLS; roll++) {
			for (ItemStack stack : QuestRewards.roll(level, EntityTypes.RAVAGER, true, 60, random)) {
				Consumable consumable = stack.get(DataComponents.CONSUMABLE);
				if (consumable == null) {
					continue;
				}
				for (var effect : consumable.onConsumeEffects()) {
					if (effect instanceof ApplyStatusEffectsConsumeEffect apply) {
						tipped++;
						helper.assertTrue(!apply.effects().isEmpty(), "an empty tip on " + stack);
						for (var instance : apply.effects()) {
							helper.assertTrue(instance.getEffect().value().getCategory() == MobEffectCategory.BENEFICIAL,
								"harmful effect " + instance.getEffect().getRegisteredName() + " on " + stack);
						}
					}
				}
			}
		}
		PatrolTestSupport.result("tippedFoodIsHarmless", "tippedStacks=" + tipped);
		helper.assertTrue(tipped > 0, "no food was tipped in " + ROLLS + " rolls");
		helper.succeed();
	}

	@GameTest
	public void rewardsScaleWithVillageRank(final GameTestHelper helper) {
		ServerLevel level = helper.getLevel();
		int outpostBudget = QuestRewards.budget(2, false, 20, VillageProgression.Rank.OUTPOST);
		int strongholdBudget = QuestRewards.budget(2, false, 20, VillageProgression.Rank.STRONGHOLD);
		int citadelBudget = QuestRewards.budget(2, false, 20, VillageProgression.Rank.CITADEL);
		double outpostMean = mean(level, EntityTypes.ZOMBIE, false, 20, VillageProgression.Rank.OUTPOST, null);
		double strongholdMean = mean(level, EntityTypes.ZOMBIE, false, 20, VillageProgression.Rank.STRONGHOLD, null);
		double citadelMean = mean(level, EntityTypes.ZOMBIE, false, 20, VillageProgression.Rank.CITADEL, null);
		PatrolTestSupport.result(
			"rewardsScaleWithVillageRank",
			"budgets=" + outpostBudget + "/" + strongholdBudget + "/" + citadelBudget
				+ " means=" + outpostMean + "/" + strongholdMean + "/" + citadelMean
		);
		helper.assertTrue(outpostBudget < strongholdBudget && strongholdBudget < citadelBudget,
			"budgets did not strictly grow with rank: " + outpostBudget + ", " + strongholdBudget + ", " + citadelBudget);
		helper.assertTrue(outpostMean < strongholdMean && strongholdMean < citadelMean,
			"rolled means did not strictly grow with rank: " + outpostMean + ", " + strongholdMean + ", " + citadelMean);
		helper.succeed();
	}

	@GameTest
	public void specialtyShiftsRewardPool(final GameTestHelper helper) {
		ServerLevel level = helper.getLevel();
		Map<Category, Integer> garrison = sampleCategories(level, VillageProgression.Specialty.FRONTIER_GARRISON);
		Map<Category, Integer> arcane = sampleCategories(level, VillageProgression.Specialty.ARCANE_ENCLAVE);
		Map<Category, Integer> forge = sampleCategories(level, VillageProgression.Specialty.MASTER_FORGE);
		Map<Category, Integer> lodge = sampleCategories(level, VillageProgression.Specialty.HUNTERS_LODGE);
		PatrolTestSupport.result(
			"specialtyShiftsRewardPool",
			"garrisonGear=" + garrison.get(Category.GEAR) + " arcaneBook=" + arcane.get(Category.BOOK)
				+ " forgeOre=" + forge.get(Category.ORE) + " lodgeFood=" + lodge.get(Category.FOOD)
		);
		helper.assertTrue(garrison.get(Category.GEAR) > arcane.get(Category.GEAR),
			"FRONTIER_GARRISON did not produce more gear than ARCANE_ENCLAVE");
		helper.assertTrue(arcane.get(Category.BOOK) > garrison.get(Category.BOOK),
			"ARCANE_ENCLAVE did not produce more books than FRONTIER_GARRISON");
		helper.assertTrue(forge.get(Category.ORE) > lodge.get(Category.ORE),
			"MASTER_FORGE did not produce more ore than HUNTERS_LODGE");
		helper.assertTrue(lodge.get(Category.FOOD) > forge.get(Category.FOOD),
			"HUNTERS_LODGE did not produce more food than MASTER_FORGE");
		helper.succeed();
	}

	@GameTest
	public void completionAwardsStandingOnceAndShowsProgress(final GameTestHelper helper) {
		ServerLevel level = helper.getLevel();
		VillageWorldData data = VillageWorldData.empty();
		VillageWorldData.VillageRecord village = data.findOrCreate(level.dimension(), new BlockPos(128, 64, 128));
		data.setSpecialty(village, VillageProgression.Specialty.ARCANE_ENCLAVE);
		VillageWorldData.MissionRecord mission = new VillageWorldData.MissionRecord(
			UUID.randomUUID(),
			UUID.randomUUID(),
			Identifier.parse("minecraft:zombie"),
			new BlockPos(128, 64, 128),
			Optional.empty(),
			VillageWorldData.MissionStatus.ACTIVE,
			Optional.empty(),
			level.dimension(),
			VillageWorldData.MissionKind.ELITE,
			0,
			List.of()
		);
		boolean first = QuestMissions.awardCompletionStanding(data, village, mission, null);
		int afterFirst = village.standing();
		boolean second = QuestMissions.awardCompletionStanding(data, village, mission, null);
		int afterSecond = village.standing();
		String summary = village.progressSummary();
		PatrolTestSupport.result(
			"completionAwardsStandingOnceAndShowsProgress",
			"first=" + first + " second=" + second + " standing=" + afterSecond + " summary=" + summary
		);
		helper.assertTrue(first && !second, "standing was not awarded exactly once: first=" + first + " second=" + second);
		helper.assertTrue(afterFirst == QuestMissions.ELITE_STANDING_REWARD && afterSecond == afterFirst,
			"expected standing " + QuestMissions.ELITE_STANDING_REWARD + ", got " + afterFirst + " then " + afterSecond);
		helper.assertTrue(summary.contains(VillageProgression.Specialty.ARCANE_ENCLAVE.displayName())
			&& summary.contains(VillageProgression.Rank.OUTPOST.displayName())
			&& summary.contains(VillageProgression.Rank.SETTLEMENT.displayName()),
			"progress summary missing specialty/rank/next-tier: " + summary);
		helper.succeed();
	}

	@GameTest
	public void pendingRewardsPreserveContextAndPreventDuplicates(final GameTestHelper helper) {
		UUID ownerId = UUID.randomUUID();
		UUID claimId = UUID.randomUUID();
		UUID villageId = UUID.randomUUID();
		PendingQuestRewards pending = new PendingQuestRewards();
		PendingQuestRewards.Entry entry = new PendingQuestRewards.Entry(
			claimId,
			Identifier.parse("minecraft:ravager"),
			false,
			80,
			true,
			Optional.of(villageId),
			VillageProgression.Rank.CITADEL,
			Optional.of(VillageProgression.Specialty.ARCANE_ENCLAVE)
		);
		boolean addedFirst = pending.add(ownerId, entry);
		boolean addedDuplicate = pending.add(ownerId, entry);
		var encoded = PendingQuestRewards.CODEC.encodeStart(NbtOps.INSTANCE, pending).getOrThrow();
		PendingQuestRewards reloaded = PendingQuestRewards.CODEC.parse(NbtOps.INSTANCE, encoded).getOrThrow();
		List<PendingQuestRewards.Entry> firstTake = reloaded.take(ownerId);
		List<PendingQuestRewards.Entry> secondTake = reloaded.take(ownerId);
		boolean reAddedAfterClaim = reloaded.add(ownerId, entry);
		PatrolTestSupport.result(
			"pendingRewardsPreserveContextAndPreventDuplicates",
			"addedFirst=" + addedFirst + " addedDuplicate=" + addedDuplicate
				+ " taken=" + firstTake.size() + " secondTake=" + secondTake.size()
				+ " reAddedAfterClaim=" + reAddedAfterClaim
		);
		helper.assertTrue(addedFirst && !addedDuplicate, "duplicate queued entry was not rejected");
		helper.assertTrue(firstTake.size() == 1 && secondTake.isEmpty(), "expected 1 entry on first take and 0 on second");
		PendingQuestRewards.Entry delivered = firstTake.getFirst();
		helper.assertTrue(claimId.equals(delivered.claimId())
			&& delivered.villageId().equals(Optional.of(villageId))
			&& delivered.rank() == VillageProgression.Rank.CITADEL
			&& delivered.specialty().equals(Optional.of(VillageProgression.Specialty.ARCANE_ENCLAVE)),
			"village context was not preserved across save/load: " + delivered);
		helper.assertTrue(!reAddedAfterClaim && reloaded.isClaimed(claimId),
			"claimed reward was allowed to be re-queued");
		helper.succeed();
	}

	private static Map<Category, Integer> sampleCategories(final ServerLevel level, final VillageProgression.Specialty specialty) {
		RandomSource random = RandomSource.create(SEED);
		Map<Category, Integer> counts = new EnumMap<>(Category.class);
		for (Category category : Category.values()) {
			counts.put(category, 0);
		}
		for (int roll = 0; roll < ROLLS; roll++) {
			for (ItemStack stack : QuestRewards.roll(level, EntityTypes.VINDICATOR, false, 20, VillageProgression.Rank.STRONGHOLD, specialty, random)) {
				Category category = categoryOf(stack);
				if (category != null) {
					counts.merge(category, 1, Integer::sum);
				}
			}
		}
		return counts;
	}

	private static double mean(final ServerLevel level, final EntityType<?> type, final boolean elite, final int threat) {
		return mean(level, type, elite, threat, VillageProgression.Rank.OUTPOST, null);
	}

	private static double mean(
		final ServerLevel level,
		final EntityType<?> type,
		final boolean elite,
		final int threat,
		final VillageProgression.Rank rank,
		final VillageProgression.Specialty specialty
	) {
		RandomSource random = RandomSource.create(SEED);
		double total = 0.0;
		for (int roll = 0; roll < ROLLS; roll++) {
			for (ItemStack stack : QuestRewards.roll(level, type, elite, threat, rank, specialty, random)) {
				total += QuestRewards.value(stack);
			}
		}
		return total / ROLLS;
	}

	private static Category categoryOf(final ItemStack stack) {
		if (stack.is(Items.ENCHANTED_BOOK)) {
			return Category.BOOK;
		}
		if (ORES.contains(stack.getItem())) {
			return Category.ORE;
		}
		if (stack.isEnchanted()) {
			return Category.GEAR;
		}
		Consumable consumable = stack.get(DataComponents.CONSUMABLE);
		if (consumable != null && consumable.onConsumeEffects().stream().anyMatch(ApplyStatusEffectsConsumeEffect.class::isInstance)) {
			return Category.FOOD;
		}
		return null;
	}
}
