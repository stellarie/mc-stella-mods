package com.stella.tower;

import net.fabricmc.api.ModInitializer;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The Endless Tower: a crying obsidian portal leads to an endless run of 64 by 64 floors, each generated
 * once and kept, each one a portal away from the next.
 */
public final class StellaTower implements ModInitializer {
	public static final String MOD_ID = "mod-stella-tower";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	public static Identifier id(final String path) {
		return Identifier.fromNamespaceAndPath(MOD_ID, path);
	}

	@Override
	public void onInitialize() {
		TowerBlocks.register();
		TowerItems.register();
		TowerTravel.register();
		TowerReturnPortal.register();
		TowerMiniPortals.register();
		TowerFloors.register();
		TowerShrines.register();
		TowerMobs.register();
		TowerElementalSkills.register();
		TowerSlimes.register();
		TowerElites.register();
		TowerBuffs.register();
		TowerSafety.register();
		TowerProgress.register();
		TowerWanderers.register();
		TowerTraps.register();
		TowerRewards.register();
		TowerFloorRewards.register();
		TowerGhosts.register();
		GhostSquads.register();
		MerchantItems.register();
		TowerMerchantEffects.register();
		TowerMerchants.register();
		TowerPhantoms.register();
		TowerRunes.register();
		RuneShards.register();
		RuneEffects.register();
		RuneGuards.register();
		GhostRunes.register();
		TowerWisps.register();
		TowerClues.register();
		TowerShamans.register();
		TowerGrowth.register();
		TowerAuras.register();
		TowerWeather.register();
		TowerBosses.register();
		TowerChallengeCommands.register();
		LostRooms.register();
		LostCastles.register();
		com.stella.tower.colosseum.Colosseum.register();
		com.stella.tower.colosseum.BossTelegraphPayload.register();
		com.stella.tower.runesmith.RunesmithItems.register();
		com.stella.tower.runesmith.RunesmithTableBlock.register();
		com.stella.tower.runesmith.MiningCatalysts.register();
		com.stella.tower.automation.RunicMachines.register();
		com.stella.tower.automation.RunicRedstoneBlocks.register();
		LOGGER.info("Endless Tower ready: floors from {} by {} to {} by {} blocks, {} high", TowerLayout.SIZE, TowerLayout.SIZE,
			TowerLayout.MAX_SIZE, TowerLayout.MAX_SIZE, TowerLayout.ROOM_HEIGHT);
	}
}
