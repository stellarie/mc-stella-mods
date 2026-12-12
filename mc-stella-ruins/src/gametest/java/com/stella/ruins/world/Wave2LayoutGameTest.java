package com.stella.ruins.world;

import java.util.List;
import java.util.Map;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/** AC07: all 11 POI layouts are deterministic, bounded by their footprint and carry core and vault markers. */
public class Wave2LayoutGameTest {
	static final long SEED = 0x5EED2026L;

	@GameTest
	public void allElevenPoiLayoutsAreDeterministicBoundedAndCarryRequiredMarkers(final GameTestHelper helper) {
		int checked = 0;
		for (String id : Wave2EncounterGameTest.ALL_POIS) {
			RuinSite site = RuinSites.get(id);
			helper.assertTrue(site != null, "POI not registered: " + id);
			RuinFrame frame = new RuinFrame(id, new BlockPos(0, 64, 0), 0, SEED, site.sizeX(), site.sizeY(), site.sizeZ(), site.placement().foundation());
			LayoutContext first = LayoutContext.forDryRun(frame);
			site.layout().draw(first);
			LayoutContext second = LayoutContext.forDryRun(frame);
			site.layout().draw(second);
			Map<String, List<BlockPos>> m1 = first.markers();
			Map<String, List<BlockPos>> m2 = second.markers();
			helper.assertTrue(m1.equals(m2), id + " layout markers were not deterministic across identical seeds");
			helper.assertTrue(!m1.getOrDefault(RuinMarkers.CORE, List.of()).isEmpty(), id + " is missing a CORE marker");
			helper.assertTrue(!m1.getOrDefault(RuinMarkers.VAULT, List.of()).isEmpty(), id + " is missing a VAULT marker");
			BoundingBox box = frame.box();
			for (Map.Entry<String, List<BlockPos>> entry : m1.entrySet()) {
				for (BlockPos pos : entry.getValue()) {
					helper.assertTrue(box.isInside(pos), id + " marker " + entry.getKey() + " at " + pos + " is outside footprint " + box);
				}
			}
			checked++;
		}
		WorldTestSupport.result("wave2LayoutInvariants", "checked=" + checked + " seed=" + SEED);
		helper.succeed();
	}
}
