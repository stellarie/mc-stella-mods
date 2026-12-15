package com.stella.end;

import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.phys.Vec3;

/** Repeatable core tempering: independent 500-charge Soul/Drain pools, replenishment, rejection, persistence, and activation consumption. */
public class TemperingGameTest {
	private static final int PURSE = 100;
	private static final int FLOOR_Y = EndCastle.standY(EndCastle.FLOORS);
	private static final int FROM_X = -7;
	private static final int TO_X = 3;
	private static final int GRACE = 22;
	private static final Vec3 SPOT = SovereignGameTest.ANCHOR.add(0.0, 0.0, 6.0);

	@GameTest(environment = "mod-stella-end-test:temper_grant_reject", maxTicks = 20)
	public void coresGrantIndependentFiveHundredChargePoolsAndRejectFullPoolsWithoutMutatingPreview(final GameTestHelper helper) {
		Player player = CoreImbueGameTest.survival(helper, PURSE);
		ItemStack sword = new ItemStack(Items.NETHERITE_SWORD);
		AnvilMenu soulMenu = CoreImbueGameTest.anvil(player, sword, CoreImbueGameTest.dark(3));
		// Repeated preview calculations must not consume cores or mutate input.
		soulMenu.createResult();
		soulMenu.createResult();
		helper.assertTrue(TemperingCharges.soulCharges(sword) == 0, "preview mutated input sword");
		helper.assertTrue(soulMenu.getSlot(AnvilMenu.ADDITIONAL_SLOT).getItem().getCount() == 3, "preview consumed cores");
		ItemStack soulSword = CoreImbueGameTest.take(soulMenu, player);
		int darkLeft = soulMenu.getSlot(AnvilMenu.ADDITIONAL_SLOT).getItem().getCount();

		AnvilMenu drainMenu = CoreImbueGameTest.anvil(player, soulSword, CoreImbueGameTest.wither(2));
		ItemStack bothSword = CoreImbueGameTest.take(drainMenu, player);
		int witherLeft = drainMenu.getSlot(AnvilMenu.ADDITIONAL_SLOT).getItem().getCount();

		// Full charge pools must reject redundant tempering without consuming cores.
		AnvilMenu fullSoul = CoreImbueGameTest.anvil(player, bothSword, CoreImbueGameTest.dark(2));
		AnvilMenu fullDrain = CoreImbueGameTest.anvil(player, bothSword, CoreImbueGameTest.wither(2));
		boolean soulRejected = CoreImbueGameTest.result(fullSoul).isEmpty() && fullSoul.getSlot(AnvilMenu.ADDITIONAL_SLOT).getItem().getCount() == 2;
		boolean drainRejected = CoreImbueGameTest.result(fullDrain).isEmpty() && fullDrain.getSlot(AnvilMenu.ADDITIONAL_SLOT).getItem().getCount() == 2;

		EndTestSupport.result("temperGrantReject", "soul=" + TemperingCharges.soulCharges(bothSword) + " drain=" + TemperingCharges.drainCharges(bothSword)
			+ " darkLeft=" + darkLeft + " witherLeft=" + witherLeft + " soulRejected=" + soulRejected + " drainRejected=" + drainRejected);
		helper.assertTrue(TemperingCharges.soulCharges(soulSword) == TemperingCharges.MAX_CHARGES && TemperingCharges.drainCharges(soulSword) == 0,
			"dark core charges off spec: soul=" + TemperingCharges.soulCharges(soulSword) + " drain=" + TemperingCharges.drainCharges(soulSword));
		helper.assertTrue(TemperingCharges.soulCharges(bothSword) == TemperingCharges.MAX_CHARGES && TemperingCharges.drainCharges(bothSword) == TemperingCharges.MAX_CHARGES,
			"combined charges off spec: soul=" + TemperingCharges.soulCharges(bothSword) + " drain=" + TemperingCharges.drainCharges(bothSword));
		helper.assertTrue(darkLeft == 2 && witherLeft == 1, "ingredient consumption off spec: darkLeft=" + darkLeft + " witherLeft=" + witherLeft);
		helper.assertTrue(soulRejected && drainRejected, "full pool rejection off spec: soul=" + soulRejected + " drain=" + drainRejected);
		helper.succeed();
	}

	@GameTest(environment = "mod-stella-end-test:temper_replenish", maxTicks = 20)
	public void reapplyingMatchingCoreReplenishesDepletedOrPartialChargesAndPreservesMetadataAndBounds(final GameTestHelper helper) {
		Player player = CoreImbueGameTest.survival(helper, PURSE);
		var access = helper.getLevel().registryAccess();
		Holder<Enchantment> unbreaking = access.lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.UNBREAKING);

		ItemStack sword = new ItemStack(Items.NETHERITE_SWORD);
		sword.enchant(unbreaking, 2);
		sword.set(DataComponents.CUSTOM_NAME, Component.literal("Starlight"));
		CustomData.update(DataComponents.CUSTOM_DATA, sword, tag -> tag.putString("custom_note", "keep"));
		sword = CoreImbue.result(access, sword, CoreImbueGameTest.dark(1));
		sword = CoreImbue.result(access, sword, CoreImbueGameTest.wither(1));

		// Clamp checks: charges cannot go negative or exceed MAX_CHARGES.
		TemperingCharges.setSoulCharges(sword, -10);
		int clampedLow = TemperingCharges.soulCharges(sword);
		TemperingCharges.setSoulCharges(sword, TemperingCharges.MAX_CHARGES + 250);
		int clampedHigh = TemperingCharges.soulCharges(sword);

		// Partial Soul depletion (120) and full Drain depletion (0).
		TemperingCharges.setSoulCharges(sword, 120);
		TemperingCharges.setDrainCharges(sword, 0);

		AnvilMenu refillSoul = CoreImbueGameTest.anvil(player, sword, CoreImbueGameTest.dark(2));
		ItemStack afterSoul = CoreImbueGameTest.take(refillSoul, player);
		int soulAfterRefill = TemperingCharges.soulCharges(afterSoul);
		int drainUntouched = TemperingCharges.drainCharges(afterSoul);

		AnvilMenu refillDrain = CoreImbueGameTest.anvil(player, afterSoul, CoreImbueGameTest.wither(2));
		ItemStack afterDrain = CoreImbueGameTest.take(refillDrain, player);
		int drainAfterRefill = TemperingCharges.drainCharges(afterDrain);

		ItemEnchantments enchants = afterDrain.getOrDefault(DataComponents.ENCHANTMENTS, ItemEnchantments.EMPTY);
		Component name = afterDrain.get(DataComponents.CUSTOM_NAME);
		CustomData data = afterDrain.get(DataComponents.CUSTOM_DATA);
		long soulLoreCount = afterDrain.getOrDefault(DataComponents.LORE, ItemLore.EMPTY).lines().stream()
			.filter(line -> "Blaze Soul".equals(line.getString())).count();

		EndTestSupport.result("temperReplenish", "clamped=" + clampedLow + "/" + clampedHigh + " soul=" + soulAfterRefill
			+ " drainUntouched=" + drainUntouched + " drain=" + drainAfterRefill + " lore=" + soulLoreCount);
		helper.assertTrue(clampedLow == 0 && clampedHigh == TemperingCharges.MAX_CHARGES, "clamping failed: " + clampedLow + "/" + clampedHigh);
		helper.assertTrue(soulAfterRefill == TemperingCharges.MAX_CHARGES && drainUntouched == 0, "soul refill affected drain or failed");
		helper.assertTrue(drainAfterRefill == TemperingCharges.MAX_CHARGES && TemperingCharges.soulCharges(afterDrain) == TemperingCharges.MAX_CHARGES, "drain refill failed");
		helper.assertTrue(enchants.getLevel(unbreaking) == 2 && name != null && "Starlight".equals(name.getString())
			&& data != null && "keep".equals(data.copyTag().getStringOr("custom_note", "")) && soulLoreCount == 1, "metadata or lore corrupted on replenish");
		helper.succeed();
	}

	@GameTest(environment = "mod-stella-end-test:temper_persist", maxTicks = 20)
	public void chargeCountsSurviveSerializationAndIdenticalStacksRetainIndependentCounts(final GameTestHelper helper) {
		var access = helper.getLevel().registryAccess();
		ItemStack first = CoreImbue.result(access, new ItemStack(Items.IRON_SWORD), CoreImbueGameTest.dark(1));
		first = CoreImbue.result(access, first, CoreImbueGameTest.wither(1));
		ItemStack second = first.copy();

		TemperingCharges.setSoulCharges(first, 123);
		TemperingCharges.setDrainCharges(first, 456);
		TemperingCharges.setSoulCharges(second, 78);
		TemperingCharges.setDrainCharges(second, 9);

		var ops = access.createSerializationContext(NbtOps.INSTANCE);
		Tag encoded = ItemStack.CODEC.encodeStart(ops, first).getOrThrow();
		ItemStack reloaded = ItemStack.CODEC.parse(ops, encoded).getOrThrow();

		EndTestSupport.result("temperPersist", "reloaded=" + TemperingCharges.soulCharges(reloaded) + "/" + TemperingCharges.drainCharges(reloaded)
			+ " second=" + TemperingCharges.soulCharges(second) + "/" + TemperingCharges.drainCharges(second));
		helper.assertTrue(TemperingCharges.soulCharges(reloaded) == 123 && TemperingCharges.drainCharges(reloaded) == 456, "reloaded charges mismatched");
		helper.assertTrue(BlazeSoul.has(reloaded) && WitherDrain.has(reloaded), "reloaded imbues missing");
		helper.assertTrue(TemperingCharges.soulCharges(second) == 78 && TemperingCharges.drainCharges(second) == 9, "second stack charges not independent");
		helper.succeed();
	}

	@GameTest(environment = "mod-stella-end-test:temper_soul_consume", maxTicks = 220)
	public void soulActivationConsumesOneSoulChargeOnlyAndExhaustedSoulStaysInactiveUntilReplenished(final GameTestHelper helper) {
		ServerLevel end = EndTestSupport.fresh(helper);
		int row = KnightSlashGameTest.clearRow(end, FROM_X, TO_X, new int[] {-4, 2}, new int[] {-4, -2});
		Vec3 base = new Vec3(-3.5, FLOOR_Y, row + 0.5);
		ServerPlayer holder = EndTestSupport.join(helper, end, base);
		var access = helper.getLevel().registryAccess();

		ItemStack weapon = CoreImbue.result(access, new ItemStack(Items.IRON_SWORD), CoreImbueGameTest.dark(1));
		weapon = CoreImbue.result(access, weapon, CoreImbueGameTest.wither(1));
		TemperingCharges.setSoulCharges(weapon, 2);
		holder.setItemSlot(EquipmentSlot.MAINHAND, weapon);
		BlazeSoul.reset();

		int[] afterEmptyAdvance = new int[1];
		int[] hitsAfterDepletion = new int[1];
		int[] hitsWhileExhausted = new int[1];

		helper.startSequence()
			.thenIdle(3)
			// No hostile mob in range: unsuccessful activation consumes 0 Soul charges.
			.thenExecute(() -> BlazeSoul.advance(BlazeSoul.PERIOD))
			.thenIdle(2)
			.thenExecute(() -> {
				afterEmptyAdvance[0] = TemperingCharges.soulCharges(holder.getMainHandItem());
				EndTestSupport.dummy(end, base.add(2.0, 0.0, 0.0));
			})
			// Two successful strikes deplete 2 -> 1 -> 0 Soul charges.
			.thenExecute(() -> BlazeSoul.advance(BlazeSoul.PERIOD))
			.thenIdle(GRACE)
			.thenExecute(() -> BlazeSoul.advance(BlazeSoul.PERIOD))
			.thenIdle(GRACE)
			.thenExecute(() -> hitsAfterDepletion[0] = BlazeSoul.hits().size())
			// While exhausted (0 charges), another period produces no strike.
			.thenExecute(() -> BlazeSoul.advance(BlazeSoul.PERIOD))
			.thenIdle(GRACE)
			.thenExecute(() -> {
				hitsWhileExhausted[0] = BlazeSoul.hits().size();
				int soulAtZero = TemperingCharges.soulCharges(holder.getMainHandItem());
				int drainStillFull = TemperingCharges.drainCharges(holder.getMainHandItem());
				// Replenish Soul and verify it activates again.
				ItemStack replenished = CoreImbue.result(access, holder.getMainHandItem(), CoreImbueGameTest.dark(1));
				holder.setItemSlot(EquipmentSlot.MAINHAND, replenished);
				helper.assertTrue(soulAtZero == 0, "expected 0 soul charges after 2 strikes, got " + soulAtZero);
				helper.assertTrue(drainStillFull == TemperingCharges.MAX_CHARGES, "soul consumed drain charges: " + drainStillFull);
			})
			.thenIdle(3)
			.thenExecute(() -> BlazeSoul.advance(BlazeSoul.PERIOD))
			.thenIdle(GRACE)
			.thenExecute(() -> {
				int finalHits = BlazeSoul.hits().size();
				int finalSoul = TemperingCharges.soulCharges(holder.getMainHandItem());
				EndTestSupport.result("temperSoulConsume", "afterEmpty=" + afterEmptyAdvance[0] + " hitsDepleted=" + hitsAfterDepletion[0]
					+ " hitsExhausted=" + hitsWhileExhausted[0] + " finalHits=" + finalHits + " finalSoul=" + finalSoul);
				EndTestSupport.fresh(helper);
				helper.assertTrue(afterEmptyAdvance[0] == 2, "unsuccessful activation consumed charge: " + afterEmptyAdvance[0]);
				helper.assertTrue(hitsAfterDepletion[0] == 2 && hitsWhileExhausted[0] == 2, "exhausted soul still struck: " + hitsAfterDepletion[0] + " -> " + hitsWhileExhausted[0]);
				helper.assertTrue(finalHits == 3 && finalSoul == TemperingCharges.MAX_CHARGES - 1, "replenished soul off spec: hits=" + finalHits + " soul=" + finalSoul);
			})
			.thenSucceed();
	}

	@GameTest(environment = "mod-stella-end-test:temper_drain_consume", maxTicks = 40)
	public void drainActivationConsumesOneDrainChargeOnlyAndExhaustedDrainStaysInactive(final GameTestHelper helper) {
		ServerLevel end = EndTestSupport.fresh(helper);
		var access = helper.getLevel().registryAccess();
		ItemStack weapon = CoreImbue.result(access, new ItemStack(Items.NETHERITE_SWORD), CoreImbueGameTest.dark(1));
		weapon = CoreImbue.result(access, weapon, CoreImbueGameTest.wither(1));
		TemperingCharges.setDrainCharges(weapon, 1);

		Zombie drainer = WitheringArmsGameTest.wielder(end, SPOT.add(2.0, 0.0, 0.0), weapon);
		Zombie firstTarget = WitheringArmsGameTest.target(end, SPOT.add(4.0, 0.0, 0.0));
		Zombie secondTarget = WitheringArmsGameTest.target(end, SPOT.add(4.0, 0.0, 2.0));

		// First hit succeeds: applies wither and consumes 1 Drain charge (1 -> 0), leaving Soul at 500.
		firstTarget.hurtServer(end, end.damageSources().mobAttack(drainer), 1.0F);
		boolean firstWithered = firstTarget.hasEffect(MobEffects.WITHER);
		int drainAfterFirst = TemperingCharges.drainCharges(drainer.getMainHandItem());
		int soulAfterFirst = TemperingCharges.soulCharges(drainer.getMainHandItem());

		// Second hit while Drain is exhausted: does not apply wither, Drain stays 0.
		secondTarget.hurtServer(end, end.damageSources().mobAttack(drainer), 1.0F);
		boolean secondWithered = secondTarget.hasEffect(MobEffects.WITHER);
		int drainAfterSecond = TemperingCharges.drainCharges(drainer.getMainHandItem());

		EndTestSupport.result("temperDrainConsume", "firstWithered=" + firstWithered + " drainAfterFirst=" + drainAfterFirst
			+ " soulAfterFirst=" + soulAfterFirst + " secondWithered=" + secondWithered + " drainAfterSecond=" + drainAfterSecond);
		EndTestSupport.fresh(helper);
		helper.assertTrue(firstWithered && drainAfterFirst == 0, "first drain hit off spec: withered=" + firstWithered + " drain=" + drainAfterFirst);
		helper.assertTrue(soulAfterFirst == TemperingCharges.MAX_CHARGES, "drain consumed soul charges: " + soulAfterFirst);
		helper.assertTrue(!secondWithered && drainAfterSecond == 0, "exhausted drain still activated: withered=" + secondWithered + " drain=" + drainAfterSecond);
		helper.succeed();
	}
}
