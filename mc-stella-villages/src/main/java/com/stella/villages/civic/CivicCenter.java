package com.stella.villages.civic;

import com.stella.villages.McStellaVillages;
import com.stella.villages.data.VillageProgression;
import com.stella.villages.data.VillageWorldData;
import com.stella.villages.data.VillageWorldData.VillageRecord;
import com.stella.villages.mission.MissionService;
import com.stella.villages.patrol.PatrolService;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.PoiTypeTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.BlockHitResult;

/**
 * Coordinates idempotent civic landmark placement for suitable villages and routes Notice Board
 * block interactions to the unified {@link MissionService} board.
 */
public final class CivicCenter {
	private CivicCenter() {
	}

	public static void register() {
		UseBlockCallback.EVENT.register(CivicCenter::onUseBlock);
		ServerChunkEvents.CHUNK_LOAD.register((level, chunk, alreadyLoaded) -> onChunkLoad(level, chunk));
	}

	/**
	 * Ensures all civic landmarks are placed for a village when safe sites exist.
	 * Already-recorded landmarks are never duplicated on reload.
	 */
	public static List<VillageProgression.CivicRecord> ensureLandmarks(
		final ServerLevel level,
		final VillageRecord village
	) {
		BlockPos bell = PatrolService.bellOf(level, village);
		if (!level.hasChunkAt(bell)) {
			return List.of();
		}

		VillageWorldData data = VillageWorldData.get(level);
		List<VillageProgression.CivicRecord> placed = new ArrayList<>();
		for (CivicBuilders.LandmarkBuilder builder : CivicBuilders.all()) {
			if (village.civicRecord(builder.key()).isPresent()) {
				continue;
			}
			Optional<BlockPos> site = builder.tryPlace(level, bell);
			if (site.isEmpty()) {
				McStellaVillages.LOGGER.info(
					"[BEHAVIOR] mod={} event=civic_skipped village={} key={} bell={} reason=unsafe_site",
					McStellaVillages.MOD_ID, village.id(), builder.key(), bell
				);
				continue;
			}
			VillageProgression.CivicRecord record = new VillageProgression.CivicRecord(
				builder.key(),
				site.get().immutable(),
				village.rank().tier(),
				level.getGameTime()
			);
			data.recordCivicPlacement(village, record);
			placed.add(record);
			McStellaVillages.LOGGER.info(
				"[BEHAVIOR] mod={} event=civic_placed village={} key={} pos={} tier={}",
				McStellaVillages.MOD_ID, village.id(), builder.key(), record.position(), record.unlockedTier()
			);
		}
		return List.copyOf(placed);
	}

	/** Opens the unified Mission Board if {@code pos} is the village's recorded Notice Board lectern. */
	public static boolean useNoticeBoard(
		final ServerPlayer player,
		final ServerLevel level,
		final BlockPos pos
	) {
		if (!level.getBlockState(pos).is(Blocks.LECTERN)) {
			return false;
		}
		VillageRecord village = VillageWorldData.get(level).findNearest(level.dimension(), pos).orElse(null);
		if (village == null) {
			return false;
		}
		Optional<VillageProgression.CivicRecord> noticeBoard = village.civicRecord(CivicBuilders.NOTICE_BOARD_KEY);
		if (noticeBoard.isEmpty() || !noticeBoard.get().position().equals(pos)) {
			return false;
		}
		return MissionService.openBoardForNoticeBoard(player, level, pos);
	}

	private static void onChunkLoad(final ServerLevel level, final LevelChunk chunk) {
		VillageWorldData data = VillageWorldData.get(level);
		level.getPoiManager()
			.getInChunk(holder -> holder.is(PoiTypeTags.VILLAGE), chunk.getPos(), PoiManager.Occupancy.IS_OCCUPIED)
			.map(record -> record.getPos().immutable())
			.forEach(pos -> data.findNearest(level.dimension(), pos)
				.ifPresent(village -> ensureLandmarks(level, village)));
	}

	private static InteractionResult onUseBlock(
		final Player player,
		final Level world,
		final InteractionHand hand,
		final BlockHitResult hit
	) {
		if (!(world instanceof ServerLevel level) || hand != InteractionHand.MAIN_HAND
			|| player.isSpectator() || !(player instanceof ServerPlayer serverPlayer)) {
			return InteractionResult.PASS;
		}
		return useNoticeBoard(serverPlayer, level, hit.getBlockPos())
			? InteractionResult.SUCCESS
			: InteractionResult.PASS;
	}
}
