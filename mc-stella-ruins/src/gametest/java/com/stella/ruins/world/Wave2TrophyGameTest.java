package com.stella.ruins.world;

import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;

/** AC02 & AC03: guaranteed first-clear uniques for large/T3 sites and 25/50/75/100% small-site pity curve. */
public class Wave2TrophyGameTest {
	static final double EPS = 1.0e-9;

	@GameTest
	public void smallSiteDefaultsFollow25To100PercentPityCurve(final GameTestHelper helper) {
		RuinConfig.Values defaults = RuinConfig.Values.defaults();
		double c0 = RuinTrophies.chance(defaults, 0);
		double c1 = RuinTrophies.chance(defaults, 1);
		double c2 = RuinTrophies.chance(defaults, 2);
		double c3 = RuinTrophies.chance(defaults, 3);
		WorldTestSupport.result("wave2PityCurve", String.format("c0=%.2f c1=%.2f c2=%.2f c3=%.2f", c0, c1, c2, c3));
		helper.assertTrue(Math.abs(c0 - 0.25) < EPS, "0-dry chance is " + c0 + ", expected 0.25");
		helper.assertTrue(Math.abs(c1 - 0.50) < EPS, "1-dry chance is " + c1 + ", expected 0.50");
		helper.assertTrue(Math.abs(c2 - 0.75) < EPS, "2-dry chance is " + c2 + ", expected 0.75");
		helper.assertTrue(Math.abs(c3 - 1.00) < EPS, "3-dry chance is " + c3 + ", expected 1.00");
		helper.succeed();
	}

	@GameTest
	public void explicitConfigOverridesStillControlTrophyChance(final GameTestHelper helper) {
		RuinConfig.Values old = RuinConfig.replace(RuinConfig.get().withTrophy(0.10, 0.20));
		try {
			double c0 = RuinTrophies.chance(RuinConfig.get(), 0);
			double c1 = RuinTrophies.chance(RuinConfig.get(), 1);
			WorldTestSupport.result("wave2PityOverride", String.format("c0=%.2f c1=%.2f", c0, c1));
			helper.assertTrue(Math.abs(c0 - 0.10) < EPS && Math.abs(c1 - 0.30) < EPS, "override did not apply: " + c0 + ", " + c1);
		} finally {
			RuinConfig.replace(old);
		}
		helper.succeed();
	}

	@GameTest
	public void largeSitesAndProvingGroundsRegisterTheirSiteUniques(final GameTestHelper helper) {
		String[] guaranteed = {"deep_forge", "ruined_keep", "sealed_vault", "proving_grounds"};
		for (String id : guaranteed) {
			RuinSite site = RuinSites.get(id);
			helper.assertTrue(site != null, "site not registered: " + id);
			helper.assertTrue(site.hasUnique(), "site has no unique: " + id);
			ItemStack unique = site.newUnique();
			helper.assertTrue(!unique.isEmpty(), "site unique stack is empty: " + id);
		}
		RuinSite nest = RuinSites.get("spider_nest");
		helper.assertTrue(nest != null && nest.hasUnique() && !nest.leads().isEmpty(), "spider_nest missing unique or leads");
		WorldTestSupport.result("wave2GuaranteedRegistry", "checked=" + guaranteed.length + " spiderNestLeads=" + nest.leads().size());
		helper.succeed();
	}

	@GameTest
	public void pityPersistsIndependentlyBySiteKind(final GameTestHelper helper) {
		ServerLevel level = helper.getLevel();
		RuinPity pity = RuinPity.get(level);
		pity.reset("wayshrine");
		pity.reset("spider_nest");
		try {
			pity.miss("wayshrine");
			pity.miss("wayshrine");
			pity.miss("spider_nest");
			int w = pity.dry("wayshrine");
			int s = pity.dry("spider_nest");
			pity.reset("wayshrine");
			int wAfter = pity.dry("wayshrine");
			int sAfter = pity.dry("spider_nest");
			WorldTestSupport.result("wave2PityIsolation", "w=" + w + " s=" + s + " wAfter=" + wAfter + " sAfter=" + sAfter);
			helper.assertTrue(w == 2 && s == 1, "unexpected dry counts: " + w + ", " + s);
			helper.assertTrue(wAfter == 0 && sAfter == 1, "resetting wayshrine affected spider_nest");
		} finally {
			pity.reset("wayshrine");
			pity.reset("spider_nest");
		}
		helper.succeed();
	}
}
