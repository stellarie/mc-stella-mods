package com.stella.villages;

import com.stella.villages.data.VillageProgression;
import com.stella.villages.data.VillageWorldData;
import com.stella.villages.data.VillageWorldData.VillageRecord;
import com.stella.villages.patrol.Purse;
import com.stella.villages.smith.SmithHardening;
import java.util.List;
import java.util.function.BiFunction;
import java.util.function.Function;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ObjectShare;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.npc.villager.VillagerProfession;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.phys.Vec3;

/**
 * A weaponsmith, toolsmith or armorer hardens weapons and tempers armor for a sneaking player,
 * charging emeralds through {@link Purse}, with Master Forge discounts and cap bonuses.
 */
public class SmithHardeningGameTest {
	private static final List<ResourceKey<VillagerProfession>> SMITHS = List.of(
		VillagerProfession.WEAPONSMITH, VillagerProfession.TOOLSMITH, VillagerProfession.ARMORER
	);

	@GameTest(padding = PatrolTestSupport.VILLAGE_PADDING)
	public void everySmithHardensAWeaponForItsPrice(final GameTestHelper helper) {
		for (ResourceKey<VillagerProfession> profession : SMITHS) {
			Villager smith = smith(helper, profession);
			int cost = SmithHardening.costFor(helper.getLevel(), smith, new ItemStack(Items.IRON_SWORD));
			ServerPlayer player = customer(helper, new ItemStack(Items.IRON_SWORD), cost, true);
			double before = damage(player.getMainHandItem());
			use(helper, player, smith);
			double gained = damage(player.getMainHandItem()) - before;
			helper.assertTrue(gained == SmithHardening.DAMAGE_PER_LEVEL, profession.identifier() + " hardened the sword by " + gained);
			helper.assertTrue(emeralds(player) == 0, profession.identifier() + " left " + emeralds(player) + " emeralds of the price");
			helper.assertTrue(modifierCount(player.getMainHandItem(), SmithHardening.MODIFIER_ID) == 1, "expected exactly 1 hardening modifier");
			PatrolTestSupport.result("everySmithHardensAWeaponForItsPrice", "smith=" + profession.identifier() + " gained=" + gained + " level=" + SmithHardening.level(player.getMainHandItem()));
		}
		helper.succeed();
	}

	@GameTest(padding = PatrolTestSupport.VILLAGE_PADDING)
	public void hardeningWithTooFewEmeraldsChangesNothing(final GameTestHelper helper) {
		Villager smith = smith(helper, VillagerProfession.WEAPONSMITH);
		int cost = SmithHardening.costFor(helper.getLevel(), smith, new ItemStack(Items.IRON_SWORD));
		ServerPlayer player = customer(helper, new ItemStack(Items.IRON_SWORD), cost - 1, true);
		double before = damage(player.getMainHandItem());
		use(helper, player, smith);
		helper.assertTrue(damage(player.getMainHandItem()) == before && emeralds(player) == cost - 1, "a short purse hardened the sword or lost emeralds");
		PatrolTestSupport.result("hardeningWithTooFewEmeraldsChangesNothing", "emeralds=" + emeralds(player));
		helper.succeed();
	}

	@GameTest(padding = PatrolTestSupport.VILLAGE_PADDING)
	public void hardeningStopsAtItsCapWithoutDuplicateModifiers(final GameTestHelper helper) {
		Villager smith = smith(helper, VillagerProfession.WEAPONSMITH);
		ItemStack sample = new ItemStack(Items.DIAMOND_AXE);
		int cost = SmithHardening.costFor(helper.getLevel(), smith, sample);
		int cap = SmithHardening.maxLevelFor(helper.getLevel(), smith, sample);
		ServerPlayer player = customer(helper, sample, cost * (cap + 1), true);
		double before = damage(player.getMainHandItem());
		for (int i = 0; i <= cap; i++) {
			use(helper, player, smith);
		}
		double gained = damage(player.getMainHandItem()) - before;
		helper.assertTrue(gained == cap * SmithHardening.DAMAGE_PER_LEVEL, "the axe gained " + gained + " past its cap");
		helper.assertTrue(emeralds(player) == cost, "a capped weapon still took " + (cost - emeralds(player)) + " emeralds");
		helper.assertTrue(modifierCount(player.getMainHandItem(), SmithHardening.MODIFIER_ID) == 1, "duplicate hardening modifiers found");
		PatrolTestSupport.result("hardeningStopsAtItsCapWithoutDuplicateModifiers", "gained=" + gained + " level=" + SmithHardening.level(player.getMainHandItem()) + " left=" + emeralds(player));
		helper.succeed();
	}

	@GameTest(padding = PatrolTestSupport.VILLAGE_PADDING)
	public void armorTemperingUpgradesAndStopsAtCap(final GameTestHelper helper) {
		Villager smith = smith(helper, VillagerProfession.ARMORER);
		ItemStack chestplate = new ItemStack(Items.IRON_CHESTPLATE);
		int cost = SmithHardening.costFor(helper.getLevel(), smith, chestplate);
		int cap = SmithHardening.maxLevelFor(helper.getLevel(), smith, chestplate);
		ServerPlayer player = customer(helper, chestplate, cost * (cap + 1), true);
		double before = armor(player.getMainHandItem(), EquipmentSlot.CHEST);
		for (int i = 0; i <= cap; i++) {
			use(helper, player, smith);
		}
		double gained = armor(player.getMainHandItem(), EquipmentSlot.CHEST) - before;
		helper.assertTrue(gained == cap * SmithHardening.ARMOR_PER_LEVEL, "chestplate gained " + gained + " armor instead of " + (cap * SmithHardening.ARMOR_PER_LEVEL));
		helper.assertTrue(SmithHardening.temperingLevel(player.getMainHandItem()) == cap, "tempering level was " + SmithHardening.temperingLevel(player.getMainHandItem()));
		helper.assertTrue(emeralds(player) == cost, "capped armor still took " + (cost - emeralds(player)) + " emeralds");
		helper.assertTrue(modifierCount(player.getMainHandItem(), SmithHardening.TEMPERING_MODIFIER_ID) == 1, "duplicate tempering modifiers found");
		PatrolTestSupport.result("armorTemperingUpgradesAndStopsAtCap", "gained=" + gained + " level=" + SmithHardening.temperingLevel(player.getMainHandItem()) + " left=" + emeralds(player));
		helper.succeed();
	}

	@GameTest(padding = PatrolTestSupport.VILLAGE_PADDING)
	public void masterForgeDiscountsPriceAndRaisesCap(final GameTestHelper helper) {
		Villager smith = smith(helper, VillagerProfession.WEAPONSMITH);
		VillageWorldData data = VillageWorldData.get(helper.getLevel());
		VillageRecord village = data.findOrCreate(helper.getLevel().dimension(), smith.blockPosition());
		VillageProgression.Specialty previous = village.specialty();
		try {
			data.setSpecialty(village, VillageProgression.Specialty.MASTER_FORGE);
			helper.assertTrue(SmithHardening.isMasterForge(helper.getLevel(), smith), "smith did not recognize Master Forge specialty");

			ItemStack sword = new ItemStack(Items.IRON_SWORD);
			int expectedCost = Math.max(1, SmithHardening.COST_EMERALDS - SmithHardening.MASTER_FORGE_DISCOUNT);
			int expectedCap = SmithHardening.MAX_LEVEL + SmithHardening.MASTER_FORGE_BONUS_LEVEL;
			helper.assertTrue(SmithHardening.costFor(helper.getLevel(), smith, sword) == expectedCost, "Master Forge cost mismatch");
			helper.assertTrue(SmithHardening.maxLevelFor(helper.getLevel(), smith, sword) == expectedCap, "Master Forge cap mismatch");

			ServerPlayer player = customer(helper, sword, expectedCost * (expectedCap + 1), true);
			for (int i = 0; i <= expectedCap; i++) {
				use(helper, player, smith);
			}
			helper.assertTrue(SmithHardening.level(player.getMainHandItem()) == expectedCap, "Master Forge sword reached level " + SmithHardening.level(player.getMainHandItem()));
			helper.assertTrue(emeralds(player) == expectedCost, "Master Forge left " + emeralds(player) + " emeralds");

			String hint = SmithHardening.hintFor(helper.getLevel(), smith, new ItemStack(Items.IRON_CHESTPLATE)).getString();
			helper.assertTrue(hint.contains("Sneak-use") && hint.contains("Tempering") && hint.contains(String.valueOf(expectedCost)) && hint.contains("Master Forge"),
				"Master Forge hint missing details: " + hint);
			PatrolTestSupport.result("masterForgeDiscountsPriceAndRaisesCap", "cost=" + expectedCost + " cap=" + expectedCap);
		} finally {
			data.setSpecialty(village, previous);
		}
		helper.succeed();
	}

	@GameTest(padding = PatrolTestSupport.VILLAGE_PADDING)
	public void purseSupportsLooseEmeraldsAndEmeraldBags(final GameTestHelper helper) {
		Villager smith = smith(helper, VillagerProfession.WEAPONSMITH);
		ObjectShare share = FabricLoader.getInstance().getObjectShare();
		Object prevCount = share.remove(Purse.COUNT_SHARE);
		Object prevSpend = share.remove(Purse.SPEND_SHARE);
		try {
			int cost = SmithHardening.costFor(helper.getLevel(), smith, new ItemStack(Items.IRON_SWORD));

			// Sibling absent: loose emeralds only, failed payment changes nothing.
			ServerPlayer looseShort = customer(helper, new ItemStack(Items.IRON_SWORD), cost - 1, true);
			use(helper, looseShort, smith);
			helper.assertTrue(SmithHardening.level(looseShort.getMainHandItem()) == 0 && emeralds(looseShort) == cost - 1,
				"short loose purse changed state");

			ServerPlayer looseExact = customer(helper, new ItemStack(Items.IRON_SWORD), cost, true);
			use(helper, looseExact, smith);
			helper.assertTrue(SmithHardening.level(looseExact.getMainHandItem()) == 1 && emeralds(looseExact) == 0,
				"exact loose purse failed to harden");

			// Sibling present: emerald bag purse with 0 loose emeralds.
			int[] bagBalance = {cost - 1};
			Function<Object, Integer> countFn = p -> bagBalance[0];
			BiFunction<Object, Integer, Boolean> spendFn = (p, amount) -> {
				if (bagBalance[0] < amount) {
					return false;
				}
				bagBalance[0] -= amount;
				return true;
			};
			share.put(Purse.COUNT_SHARE, countFn);
			share.put(Purse.SPEND_SHARE, spendFn);

			ServerPlayer bagPlayer = customer(helper, new ItemStack(Items.IRON_CHESTPLATE), 0, true);
			use(helper, bagPlayer, smith);
			helper.assertTrue(SmithHardening.temperingLevel(bagPlayer.getMainHandItem()) == 0 && bagBalance[0] == cost - 1,
				"short emerald bag changed state");

			bagBalance[0] = cost + 5;
			use(helper, bagPlayer, smith);
			helper.assertTrue(SmithHardening.temperingLevel(bagPlayer.getMainHandItem()) == 1 && bagBalance[0] == 5,
				"emerald bag payment left level=" + SmithHardening.temperingLevel(bagPlayer.getMainHandItem()) + " balance=" + bagBalance[0]);
			PatrolTestSupport.result("purseSupportsLooseEmeraldsAndEmeraldBags", "cost=" + cost + " bagLeft=" + bagBalance[0]);
		} finally {
			share.remove(Purse.COUNT_SHARE);
			share.remove(Purse.SPEND_SHARE);
			if (prevCount != null) {
				share.put(Purse.COUNT_SHARE, prevCount);
			}
			if (prevSpend != null) {
				share.put(Purse.SPEND_SHARE, prevSpend);
			}
		}
		helper.succeed();
	}

	@GameTest(padding = PatrolTestSupport.VILLAGE_PADDING)
	public void onlyASneakingPlayerAtASmithHardensAWeapon(final GameTestHelper helper) {
		Villager weaponsmith = smith(helper, VillagerProfession.WEAPONSMITH);
		int cost = SmithHardening.costFor(helper.getLevel(), weaponsmith, new ItemStack(Items.IRON_SWORD));
		ServerPlayer standing = customer(helper, new ItemStack(Items.IRON_SWORD), cost, false);
		use(helper, standing, weaponsmith);
		ServerPlayer atFarmer = customer(helper, new ItemStack(Items.IRON_SWORD), cost, true);
		use(helper, atFarmer, smith(helper, VillagerProfession.FARMER));
		ServerPlayer withStick = customer(helper, new ItemStack(Items.STICK), cost, true);
		use(helper, withStick, weaponsmith);
		// The in-level mock player is always creative, so the spectator is a mock built as one.
		ServerPlayer spectator = (ServerPlayer) helper.makeMockServerPlayer(net.minecraft.world.level.GameType.SPECTATOR);
		spectator.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_SWORD));
		spectator.getInventory().add(new ItemStack(Items.EMERALD, cost));
		spectator.setShiftKeyDown(true);
		helper.assertTrue(spectator.isSpectator(), "the spectator mock is not a spectator, so the case proves nothing");
		use(helper, spectator, weaponsmith);
		for (ServerPlayer player : List.of(standing, atFarmer, withStick, spectator)) {
			helper.assertTrue(SmithHardening.level(player.getMainHandItem()) == 0 && emeralds(player) == cost,
				"a hardening went through that should not have: " + player.getMainHandItem());
		}
		String generalHint = SmithHardening.hintFor(helper.getLevel(), weaponsmith, new ItemStack(Items.STICK)).getString();
		helper.assertTrue(generalHint.contains("Sneak-use") && generalHint.contains("Hardening") && generalHint.contains("Tempering"),
			"general hint missing interaction/upgrade guidance: " + generalHint);
		PatrolTestSupport.result("onlyASneakingPlayerAtASmithHardensAWeapon", "standing=0 farmer=0 stick=0 spectator=0");
		helper.succeed();
	}

	private static void use(final GameTestHelper helper, final ServerPlayer player, final Villager smith) {
		UseEntityCallback.EVENT.invoker().interact(player, helper.getLevel(), InteractionHand.MAIN_HAND, smith, null);
	}

	private static Villager smith(final GameTestHelper helper, final ResourceKey<VillagerProfession> profession) {
		Villager villager = helper.spawnMob(EntityTypes.VILLAGER, 2, 2, 2).withNoFreeWill().spawn();
		villager.setVillagerData(villager.getVillagerData().withProfession(helper.getLevel().registryAccess(), profession).withLevel(2));
		return villager;
	}

	private static ServerPlayer customer(final GameTestHelper helper, final ItemStack held, final int emeralds, final boolean sneaking) {
		ServerPlayer player = helper.makeMockServerPlayerInLevel();
		Vec3 at = helper.absoluteVec(new Vec3(2.5, 2.0, 3.5));
		player.setPos(at.x, at.y, at.z);
		player.setItemInHand(InteractionHand.MAIN_HAND, held);
		if (emeralds > 0) {
			player.getInventory().add(new ItemStack(Items.EMERALD, emeralds));
		}
		player.setShiftKeyDown(sneaking);
		return player;
	}

	// The attack damage the stack gives a bare hand, as the game computes it.
	private static double damage(final ItemStack stack) {
		return stack.getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY).compute(Attributes.ATTACK_DAMAGE, 1.0, EquipmentSlot.MAINHAND);
	}

	// The armor value the stack gives its equipment slot, as the game computes it.
	private static double armor(final ItemStack stack, final EquipmentSlot slot) {
		return stack.getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY).compute(Attributes.ARMOR, 0.0, slot);
	}

	private static long modifierCount(final ItemStack stack, final Identifier id) {
		return stack.getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY)
			.modifiers().stream()
			.filter(entry -> entry.modifier().id().equals(id))
			.count();
	}

	private static int emeralds(final ServerPlayer player) {
		return player.getInventory().countItem(Items.EMERALD);
	}
}
