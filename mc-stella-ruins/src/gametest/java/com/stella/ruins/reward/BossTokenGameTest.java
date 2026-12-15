package com.stella.ruins.reward;

import com.stella.ruins.StellaRuins;
import com.stella.ruins.world.BossArena;
import com.stella.ruins.world.BossTokenRewards;
import com.stella.ruins.world.RuinBlocks;
import com.stella.ruins.world.RuinSite;
import com.stella.ruins.world.RuinSites;
import com.stella.ruins.world.RuinVaultBlockEntity;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;

/**
 * Regression tests for boss token item registration, authoritative awards, and exchange crafting.
 */
public class BossTokenGameTest {
	private static final Identifier BOSS_TOKEN_ID = StellaRuins.id(RuinItems.BOSS_TOKEN_ID);

	@GameTest(maxTicks = 40)
	public void bossTokenItemIsRegistered(final GameTestHelper helper) {
		BossArena.state("bossTokenItemIsRegistered", 0, "checking=" + BOSS_TOKEN_ID);
		boolean registered = BuiltInRegistries.ITEM.containsKey(BOSS_TOKEN_ID);
		BossArena.result("bossTokenItemIsRegistered", "registered=" + registered);
		helper.assertTrue(registered, "expected boss token item to be registered: " + BOSS_TOKEN_ID);
		helper.succeed();
	}

	@GameTest(maxTicks = 40)
	public void bossTokenAwardDeduplicatesSameCompletion(final GameTestHelper helper) {
		ServerLevel level = helper.getLevel();
		BlockPos rel = new BlockPos(1, 2, 1);
		helper.setBlock(rel, RuinBlocks.VAULT);
		RuinVaultBlockEntity vault = (RuinVaultBlockEntity) helper.getBlockEntity(rel, RuinVaultBlockEntity.class);
		RuinSite eligibleSite = RuinSites.get("ruined_keep");
		BossTokenRewards.resetTracking();
		try {
			boolean first = BossTokenRewards.award(level, eligibleSite, vault);
			boolean duplicate = BossTokenRewards.award(level, eligibleSite, vault);
			boolean nextClear = BossTokenRewards.award(level, eligibleSite, vault, "gen:next");
			BossArena.result(
				"bossTokenAwardDeduplicatesSameCompletion",
				"first=" + first + " duplicate=" + duplicate + " nextClear=" + nextClear
			);
			helper.assertTrue(first, "expected first eligible completion to award a boss token");
			helper.assertFalse(duplicate, "expected duplicate callback for same completion to be suppressed");
			helper.assertTrue(nextClear, "expected subsequent clear with new completion id to award a boss token");
			helper.succeed();
		} finally {
			BossTokenRewards.resetTracking();
		}
	}

	@GameTest(maxTicks = 40)
	public void bossTokenCraftsBothExchangeOutputs(final GameTestHelper helper) {
		ServerLevel level = helper.getLevel();
		CraftingInput appleInput = CraftingInput.of(2, 1, List.of(new ItemStack(RuinItems.bossToken()), new ItemStack(Items.APPLE)));
		var appleRecipe = level.recipeAccess().getRecipeFor(RecipeType.CRAFTING, appleInput, level);
		ItemStack appleOut = appleRecipe.map(h -> h.value().assemble(appleInput)).orElse(ItemStack.EMPTY);

		CraftingInput carrotInput = CraftingInput.of(2, 1, List.of(new ItemStack(RuinItems.bossToken()), new ItemStack(Items.CARROT)));
		var carrotRecipe = level.recipeAccess().getRecipeFor(RecipeType.CRAFTING, carrotInput, level);
		ItemStack carrotOut = carrotRecipe.map(h -> h.value().assemble(carrotInput)).orElse(ItemStack.EMPTY);

		BossArena.result(
			"bossTokenCraftsBothExchangeOutputs",
			"appleOut=" + appleOut.getItem() + "x" + appleOut.getCount()
				+ " carrotOut=" + carrotOut.getItem() + "x" + carrotOut.getCount()
		);
		helper.assertTrue(appleOut.is(Items.GOLDEN_APPLE) && appleOut.getCount() == 2, "expected 2 golden apples from boss_token + apple");
		helper.assertTrue(carrotOut.is(Items.GOLDEN_CARROT) && carrotOut.getCount() == 4, "expected 4 golden carrots from boss_token + carrot");
		helper.succeed();
	}
}
