package com.stella.nether;

import java.util.List;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Blaze;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/**
 * Infernal Tribute rematch offering (AC10, AC11): surplus Blaze Cores summon a fresh Phase I Sovereign
 * after victory, while the final Blaze Core and invalid states are preserved.
 */
public class InfernalTributeGameTest {
	private static void killSovereign(final ServerLevel raid, final Blaze sovereign) {
		sovereign.damageCooldownTime = 0;
		sovereign.hurtServer(raid, raid.damageSources().genericKill(), Float.MAX_VALUE);
	}

	private static void sneakOffer(final ServerLevel level, final ServerPlayer player, final BlazeGuardian guardian) {
		boolean wasSneaking = player.isShiftKeyDown();
		player.setShiftKeyDown(true);
		try {
			UseEntityCallback.EVENT.invoker().interact(player, level, InteractionHand.MAIN_HAND, guardian, null);
		} finally {
			player.setShiftKeyDown(wasSneaking);
		}
	}

	@GameTest(maxTicks = 200)
	public void surplusBlazeCoreSummonsFreshRematchAfterVictoryAndRetainsCoreDrop(final GameTestHelper helper) {
		SovereignSpecialsGameTest.Scene scene = SovereignSpecialsGameTest.scene(helper, 10);
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = scene.player();
		Blaze original = scene.sovereign();
		BlazeSovereignGameTest.moveTo(player, scene.floor().x, scene.floor().y, scene.floor().z);
		BlazeGuardian guardian = GuardianHub.station(scene.raid(), scene.floor().add(2.0, 0.0, 0.0), 0.0F);
		helper.assertTrue(guardian != null, "guardian stationed for tribute test");
		killSovereign(scene.raid(), original);
		List<ItemEntity> spoils = BlazeSovereign.spoilsOf(original);
		boolean droppedCore = spoils != null && spoils.stream().anyMatch(e -> e.getItem().is(NetherItems.BLAZE_CORE));
		player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(NetherItems.BLAZE_CORE, 2));
		sneakOffer(scene.raid(), player, guardian);
		int coresLeft = player.getMainHandItem().getCount();
		Blaze rematch = BlazeSovereign.find(server, RaidMode.NORMAL);
		boolean fresh = rematch != null && !rematch.getUUID().equals(original.getUUID())
			&& Math.abs(rematch.getHealth() - rematch.getMaxHealth()) < 0.01F;
		NetherTestSupport.result("infernalTributeRematch", "droppedCore=" + droppedCore + " coresLeft=" + coresLeft + " fresh=" + fresh);
		if (rematch != null) {
			rematch.discard();
		}
		if (guardian != null) {
			GuardianHub.forget(scene.raid(), guardian.getUUID());
			guardian.discard();
		}
		if (spoils != null) {
			spoils.forEach(net.minecraft.world.entity.Entity::discard);
		}
		NetherTestSupport.leave(helper, player);
		helper.assertTrue(droppedCore && coresLeft == 1 && fresh,
			"droppedCore=" + droppedCore + " coresLeft=" + coresLeft + " fresh=" + fresh);
		helper.succeed();
	}

	@GameTest(maxTicks = 200)
	public void finalBlazeCoreAndActiveEncounterRejectInfernalTribute(final GameTestHelper helper) {
		SovereignSpecialsGameTest.Scene scene = SovereignSpecialsGameTest.scene(helper, 10);
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = scene.player();
		Blaze active = scene.sovereign();
		BlazeSovereignGameTest.moveTo(player, scene.floor().x, scene.floor().y, scene.floor().z);
		BlazeGuardian guardian = GuardianHub.station(scene.raid(), scene.floor().add(2.0, 0.0, 0.0), 0.0F);
		helper.assertTrue(guardian != null, "guardian stationed for tribute guard test");
		// Active encounter with surplus cores must consume nothing.
		player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(NetherItems.BLAZE_CORE, 2));
		sneakOffer(scene.raid(), player, guardian);
		int afterActive = player.getMainHandItem().getCount();
		// After defeating Sovereign, holding only 1 (final) Blaze Core must consume nothing and spawn no rematch.
		killSovereign(scene.raid(), active);
		player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(NetherItems.BLAZE_CORE, 1));
		sneakOffer(scene.raid(), player, guardian);
		int afterFinal = player.getMainHandItem().getCount();
		Blaze rematch = BlazeSovereign.find(server, RaidMode.NORMAL);
		NetherTestSupport.result("infernalTributeGuards", "afterActive=" + afterActive + " afterFinal=" + afterFinal + " rematch=" + (rematch != null));
		if (rematch != null) {
			rematch.discard();
		}
		if (guardian != null) {
			GuardianHub.forget(scene.raid(), guardian.getUUID());
			guardian.discard();
		}
		NetherTestSupport.leave(helper, player);
		helper.assertTrue(afterActive == 2 && afterFinal == 1 && rematch == null,
			"afterActive=" + afterActive + " afterFinal=" + afterFinal + " rematch=" + (rematch != null));
		helper.succeed();
	}
}
