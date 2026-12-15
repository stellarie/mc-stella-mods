package com.stella.tower;

import com.stella.tower.colosseum.Colosseum;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** Wave 1 Colosseum exterior buttress, cornice, gate clearance, and manual visual acceptance tests (AC-15, AC-17). */
public class TowerWaveColosseumGameTest {
	@GameTest(maxTicks = 200)
	public void colosseumHasExteriorMasonryAndPassableCardinalGates(final GameTestHelper helper) {
		ServerLevel overworld = helper.getLevel().getServer().overworld();
		Colosseum.Layout layout = Colosseum.layoutOf(overworld);
		helper.assertTrue(layout != null, "no colosseum built in overworld");
		BlockPos floor = layout.floor();
		for (int cx = (floor.getX() - Colosseum.RADIUS - 4) >> 4; cx <= (floor.getX() + Colosseum.RADIUS + 4) >> 4; cx++) {
			for (int cz = (floor.getZ() - Colosseum.RADIUS - 4) >> 4; cz <= (floor.getZ() + Colosseum.RADIUS + 4) >> 4; cz++) {
				overworld.getChunk(cx, cz);
			}
		}

		// Verify all four cardinal gates are passable at feet and head height through the ring wall.
		int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
		int passableGates = 0;
		for (int[] d : dirs) {
			boolean clear = true;
			for (int r = 28; r <= Colosseum.RADIUS + 1; r++) {
				BlockPos feet = floor.offset(d[0] * r, 1, d[1] * r);
				BlockState s1 = overworld.getBlockState(feet);
				BlockState s2 = overworld.getBlockState(feet.above());
				if (!s1.getCollisionShape(overworld, feet).isEmpty() || !s2.getCollisionShape(overworld, feet.above()).isEmpty()) {
					clear = false;
					break;
				}
			}
			if (clear) {
				passableGates++;
			}
		}

		// Sample exterior perimeter for masonry detail blocks (stone bricks, chiseled, mossy, cracked, slabs/stairs).
		int detailBlocks = 0;
		for (int deg = 0; deg < 360; deg += 10) {
			double rad = Math.toRadians(deg);
			for (int r = Colosseum.RADIUS - 1; r <= Colosseum.RADIUS + 2; r++) {
				int dx = (int) Math.round(Math.cos(rad) * r);
				int dz = (int) Math.round(Math.sin(rad) * r);
				for (int y = 1; y <= 12; y++) {
					BlockState state = overworld.getBlockState(floor.offset(dx, y, dz));
					if (state.is(Blocks.STONE_BRICKS) || state.is(Blocks.CHISELED_STONE_BRICKS)
						|| state.is(Blocks.MOSSY_STONE_BRICKS) || state.is(Blocks.CRACKED_STONE_BRICKS)
						|| state.is(Blocks.STONE_BRICK_STAIRS) || state.is(Blocks.STONE_BRICK_SLAB)) {
						detailBlocks++;
					}
				}
			}
		}

		TowerTestSupport.result("waveColosseumExterior", "passableGates=" + passableGates + " detailBlocks=" + detailBlocks);
		helper.assertTrue(passableGates == 4, "expected 4 passable cardinal gates, found " + passableGates);
		helper.assertTrue(detailBlocks >= 40, "expected repeated exterior masonry details, found only " + detailBlocks);
		helper.succeed();
	}

	/** Visual appearance of exterior buttresses, cornices, and framed entrances requires client inspection. */
	@GameTest(required = false)
	public void colosseumExteriorVisualQualityRequiresManualTest(final GameTestHelper helper) {
		helper.fail("headless server cannot verify visual quality: inspect the Colosseum exterior buttresses, masonry bands, cornices, and framed gates in client play");
	}
}
