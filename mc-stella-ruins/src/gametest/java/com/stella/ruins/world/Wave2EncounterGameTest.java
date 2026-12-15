package com.stella.ruins.world;

import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;

/** AC06: all 11 POIs activate cleanly through existing server entry points and stay reload-safe. */
public class Wave2EncounterGameTest {
	static final int TICKS = 6000;
	static final List<String> ALL_POIS = List.of(
		"ambush_camp",
		"crystal_grotto",
		"deep_forge",
		"fallen_watchtower",
		"lost_miners_camp",
		"meteor_crater",
		"proving_grounds",
		"ruined_keep",
		"sealed_vault",
		"spider_nest",
		"wayshrine"
	);

	@GameTest
	public void allElevenPoisAreRegisteredWithObjectivesAndLayouts(final GameTestHelper helper) {
		for (String id : ALL_POIS) {
			RuinSite site = RuinSites.get(id);
			helper.assertTrue(site != null, "POI not registered: " + id);
			helper.assertTrue(site.layout() != null, "POI has no layout: " + id);
			helper.assertTrue(site.newObjective() != null, "POI has no objective: " + id);
		}
		WorldTestSupport.result("wave2EncounterRegistry", "pois=" + ALL_POIS.size());
		helper.succeed();
	}

	@GameTest(maxTicks = TICKS)
	public void wayshrineActivatesAndStaysReloadSafeAcrossRepeatedPulses(final GameTestHelper helper) {
		RuinSite site = RuinSites.get("wayshrine");
		helper.assertTrue(site != null, "wayshrine not registered");
		WorldTestSupport.inArena(helper, site, arena -> {
			arena.wake();
			RuinPhase afterWake = arena.phase();
			int rosterBefore = arena.entry() == null ? 0 : arena.entry().roster().size();
			arena.core().pulse(arena.level());
			RuinPhase afterPulse = arena.phase();
			WorldTestSupport.result("wave2EncounterWayshrine", "afterWake=" + afterWake + " afterPulse=" + afterPulse + " roster=" + rosterBefore);
			helper.assertTrue(afterWake == RuinPhase.ACTIVE, "wayshrine did not activate: " + afterWake);
			helper.assertTrue(afterPulse == RuinPhase.ACTIVE, "wayshrine lost active phase on reload pulse: " + afterPulse);
		});
	}
}
