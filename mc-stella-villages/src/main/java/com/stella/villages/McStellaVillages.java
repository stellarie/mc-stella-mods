package com.stella.villages;

import com.stella.villages.civic.CivicCenter;
import com.stella.villages.mission.MissionService;
import com.stella.villages.mission.NemesisState;
import com.stella.villages.network.BossTelegraphPayload;
import com.stella.villages.patrol.BellRally;
import com.stella.villages.patrol.Conversation;
import com.stella.villages.patrol.DefenderGrowth;
import com.stella.villages.patrol.PatrolService;
import com.stella.villages.patrol.PatrolState;
import com.stella.villages.patrol.WitchShop;
import com.stella.villages.raid.VillageRaids;
import com.stella.villages.smith.SmithHardening;
import net.fabricmc.api.ModInitializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class McStellaVillages implements ModInitializer {
	/** A compatibility marker on mobs created by this mod. */
	public static final String NO_SPAWN_ROLL_TAG = "mod-stella-mobs.no_spawn_roll";
	public static final String MOD_ID = "mc-stella-villages";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	@Override
	public void onInitialize() {
		PatrolState.register();
		NemesisState.register();
		BossTelegraphPayload.register();
		PatrolService.register();
		DefenderGrowth.register();
		com.stella.villages.patrol.NpcScaling.register();
		Conversation.register();
		MissionService.register();
		com.stella.villages.item.ApprenticeChestplate.register();
		BellRally.register();
		WitchShop.register();
		VillageRaids.register();
		SmithHardening.register();
		com.stella.villages.dummy.DummyService.register();
		CivicCenter.register();
		com.stella.villages.charter.TownCharterBlock.register();
		com.stella.villages.charter.TownCharterItem.register();
		com.stella.villages.charter.WaystoneBlock.register();
		com.stella.villages.charter.CharterRegistry.register();
		com.stella.villages.charter.TownDuke.register();
		com.stella.villages.economy.VillageEconomy.register();
		LOGGER.info("{} initialized", MOD_ID);
	}
}
