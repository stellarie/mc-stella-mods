package com.stella.rpg;

import com.stella.rpg.job.Innate;
import com.stella.rpg.job.Job;
import com.stella.rpg.job.JobInnates;
import com.stella.rpg.job.JobItems;
import com.stella.rpg.job.Jobs;
import com.stella.rpg.net.RpgNet;
import com.stella.rpg.net.StatsSyncPayload;
import io.netty.buffer.Unpooled;
import java.util.List;
import java.util.Set;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;

/**
 * Integrated Track 1 headless GameTests covering cross-feature lifecycles and explicit
 * nonrequired manual acceptance gaps for client-only input and screen rendering.
 */
public final class TrackOneIntegrationGameTest {
	@GameTest
	public void jobChangeTrialProgressionInnateStrengthAndStatsSyncLifecycle(final GameTestHelper helper) {
		ServerPlayer player = RpgTestSupport.player(helper);
		player.experienceLevel = Jobs.MIN_LEVEL;

		// Choose initial job and verify baseline innate, multiplier, and synced state.
		helper.assertTrue(Jobs.choose(player, Job.FIGHTER), "initial job choice refused");
		helper.assertTrue(JobInnates.of(player) == Innate.DOUBLE_STRIKE, "initial innate=" + JobInnates.of(player));
		helper.assertTrue(Math.abs(JobInnates.effectivenessMultiplier(player) - 1.0) < 1e-6,
			"baseline multiplier=" + JobInnates.effectivenessMultiplier(player));

		StatsSyncPayload initialSync = roundTrip(player, StatsSyncPayload.of(player));
		helper.assertTrue(initialSync.jobKey().equals(Job.FIGHTER.key()), "initial sync job=" + initialSync.jobKey());
		helper.assertTrue(initialSync.completedTrials().isEmpty(), "initial sync trials=" + initialSync.completedTrials());
		helper.assertTrue(initialSync.respecCost() == StatPoints.respecCost(Jobs.MIN_LEVEL),
			"initial sync respecCost=" + initialSync.respecCost());

		// Advance to level 100, complete three trials, and verify innate scaling and sync.
		player.experienceLevel = Jobs.CHANGE_MIN_LEVEL;
		helper.assertTrue(Jobs.grantTrial(player, 40), "trial 40 refused");
		helper.assertTrue(Jobs.grantTrial(player, 70), "trial 70 refused");
		helper.assertTrue(Jobs.grantTrial(player, 100), "trial 100 refused");
		helper.assertTrue(Math.abs(JobInnates.effectivenessMultiplier(player) - 1.15) < 1e-6,
			"three-trial multiplier=" + JobInnates.effectivenessMultiplier(player));

		// Change job at level 100: active innate switches, completed trials and scaling persist.
		helper.assertTrue(Jobs.changeJob(player, Job.MAGE), "job change to mage refused");
		helper.assertTrue(Jobs.of(player) == Job.MAGE, "job after change=" + Jobs.of(player));
		helper.assertTrue(JobInnates.of(player) == Innate.ARCANE_WARD, "innate after change=" + JobInnates.of(player));
		helper.assertTrue(Jobs.trialsDone(player).equals(Set.of(40, 70, 100)),
			"trials after change=" + Jobs.trialsDone(player));
		helper.assertTrue(Math.abs(JobInnates.effectivenessMultiplier(player) - 1.15) < 1e-6,
			"multiplier after change=" + JobInnates.effectivenessMultiplier(player));

		StatsSyncPayload changedSync = roundTrip(player, StatsSyncPayload.of(player));
		helper.assertTrue(changedSync.jobKey().equals(Job.MAGE.key()), "changed sync job=" + changedSync.jobKey());
		helper.assertTrue(changedSync.completedTrials().equals(List.of(40, 70, 100)),
			"changed sync trials=" + changedSync.completedTrials());
		helper.assertTrue(changedSync.respecCost() == StatPoints.respecCost(Jobs.CHANGE_MIN_LEVEL),
			"changed sync respecCost=" + changedSync.respecCost());

		// Complete trials past the 5-trial cap and verify respec sync preserves job and trials.
		helper.assertTrue(Jobs.grantTrial(player, 130), "trial 130 refused");
		helper.assertTrue(Jobs.grantTrial(player, 160), "trial 160 refused");
		helper.assertTrue(Jobs.grantTrial(player, 190), "trial 190 refused");
		helper.assertTrue(Math.abs(JobInnates.effectivenessMultiplier(player) - 1.25) < 1e-6,
			"capped multiplier=" + JobInnates.effectivenessMultiplier(player));

		int cost = StatPoints.respecCost(Jobs.CHANGE_MIN_LEVEL);
		RpgTestSupport.setStat(player, Stat.INT, 5);
		player.getInventory().add(new ItemStack(Items.EMERALD, cost));
		StatsSyncPayload respecSync = roundTrip(player, RpgNet.respec(player));
		helper.assertTrue(respecSync.resultCode() == StatPoints.Result.OK, "respec result=" + respecSync.resultCode());
		helper.assertTrue(respecSync.jobKey().equals(Job.MAGE.key()), "respec sync job=" + respecSync.jobKey());
		helper.assertTrue(respecSync.completedTrials().equals(List.of(40, 70, 100, 130, 160, 190)),
			"respec sync trials=" + respecSync.completedTrials());
		helper.assertTrue(respecSync.respecCost() == cost, "respec sync cost=" + respecSync.respecCost());

		RpgTestSupport.result("jobChangeTrialProgressionInnateStrengthAndStatsSyncLifecycle",
			"job=" + respecSync.jobKey() + " trials=" + respecSync.completedTrials().size()
				+ " multiplier=" + JobInnates.effectivenessMultiplier(player) + " respecCost=" + respecSync.respecCost());
		helper.succeed();
	}

	@GameTest
	public void simultaneousMultiplayerHealingAndCombatWithoutSharedAttribution(final GameTestHelper helper) {
		ServerPlayer priest = RpgTestSupport.player(helper);
		priest.experienceLevel = 40;
		helper.assertTrue(Jobs.choose(priest, Job.PRIEST), "priest choice refused");
		priest.setItemSlot(EquipmentSlot.CHEST, refined(JobItems.PRIEST_GARBS, 15));

		ServerPlayer plainHealer = RpgTestSupport.player(helper);
		plainHealer.experienceLevel = 40;
		helper.assertTrue(Jobs.choose(plainHealer, Job.MAGE), "plain healer choice refused");

		ServerPlayer fighter = RpgTestSupport.player(helper);
		fighter.experienceLevel = 40;
		helper.assertTrue(Jobs.choose(fighter, Job.FIGHTER), "fighter choice refused");

		ServerPlayer priestTarget = RpgTestSupport.player(helper);
		ServerPlayer plainTarget = RpgTestSupport.player(helper);
		ServerPlayer vanillaTarget = RpgTestSupport.player(helper);
		priestTarget.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 400));
		plainTarget.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 400));
		vanillaTarget.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 400));

		// Concurrent combat hit and hotbar swap in the same tick as multi-healer spells.
		Zombie foe = helper.spawnMob(EntityTypes.ZOMBIE, 2, 1, 2).withNoFreeWill().spawn();
		RpgTestSupport.bare(foe);
		foe.getAttribute(Attributes.MAX_HEALTH).setBaseValue(200.0);
		foe.setHealth(foe.getMaxHealth());
		float foeBefore = foe.getHealth();

		ItemStack mainSword = refined(Items.DIAMOND_SWORD, 5);
		ItemStack backupAxe = refined(Items.IRON_AXE, 3);
		fighter.getInventory().setItem(0, mainSword.copy());
		SecondHotbar.of(fighter).set(0, backupAxe.copy());

		RpgSpells.spellHeal(priest, priestTarget, 10.0);
		RpgSpells.spellHeal(plainHealer, plainTarget, 10.0);
		vanillaTarget.heal(1.0F);
		foe.hurtServer(helper.getLevel(), helper.getLevel().damageSources().playerAttack(fighter), 10.0F);
		boolean swappedOnce = SecondHotbar.swap(fighter);
		boolean swappedBack = SecondHotbar.swap(fighter);

		helper.assertTrue(!priestTarget.hasEffect(MobEffects.WEAKNESS) && priestTarget.hasEffect(MobEffects.REGENERATION),
			"priest target did not receive attributed cleanse and regeneration");
		helper.assertTrue(plainTarget.hasEffect(MobEffects.WEAKNESS) && !plainTarget.hasEffect(MobEffects.REGENERATION),
			"concurrent plain healer leaked priest perks to plain target");
		helper.assertTrue(vanillaTarget.hasEffect(MobEffects.WEAKNESS) && !vanillaTarget.hasEffect(MobEffects.REGENERATION),
			"unrelated vanilla heal received attributed perks");
		helper.assertTrue(foe.getHealth() < foeBefore, "concurrent combat hit dealt no damage");
		helper.assertTrue(swappedOnce && swappedBack, "hotbar swaps failed: first=" + swappedOnce + " second=" + swappedBack);
		helper.assertTrue(ItemStack.isSameItemSameComponents(fighter.getInventory().getItem(0), mainSword),
			"main hotbar slot 0 drifted after two swaps");
		helper.assertTrue(ItemStack.isSameItemSameComponents(SecondHotbar.of(fighter).get(0), backupAxe),
			"second hotbar slot 0 drifted after two swaps");

		RpgTestSupport.result("simultaneousMultiplayerHealingAndCombatWithoutSharedAttribution",
			"priestCleansed=" + !priestTarget.hasEffect(MobEffects.WEAKNESS)
				+ " plainKeptWeakness=" + plainTarget.hasEffect(MobEffects.WEAKNESS)
				+ " vanillaKeptWeakness=" + vanillaTarget.hasEffect(MobEffects.WEAKNESS)
				+ " foeLoss=" + (foeBefore - foe.getHealth())
				+ " swaps=" + (swappedOnce && swappedBack));
		foe.discard();
		helper.succeed();
	}

	/** Physical key input during combat runs on the client and cannot be observed by the headless server. */
	@GameTest(required = false)
	public void physicalSecondHotbarKeyDuringCombatRequiresManualTest(final GameTestHelper helper) {
		helper.fail("[MANUAL] in play during combat: press the configurable second-hotbar gameplay key and confirm"
			+ " it sends one SecondHotbar.SwapPayload per press and swaps rows without opening a screen.");
	}

	/** Screen rendering runs on the client and cannot be observed by the headless server. */
	@GameTest(required = false)
	public void statsScreenJobInnateAndNextTrialRenderingRequiresManualTest(final GameTestHelper helper) {
		helper.fail("[MANUAL] in play: open StatsScreen for an unassigned player, a jobbed player, and a player with"
			+ " completed trials; confirm Job, Innate, Next Trial, and authoritative respec cost labels render cleanly.");
	}

	private static StatsSyncPayload roundTrip(final ServerPlayer player, final StatsSyncPayload payload) {
		RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), player.registryAccess());
		StatsSyncPayload.CODEC.encode(buf, payload);
		StatsSyncPayload decoded = StatsSyncPayload.CODEC.decode(buf);
		buf.release();
		return decoded;
	}

	private static ItemStack refined(final Item item, final int level) {
		ItemStack stack = new ItemStack(item);
		CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.putInt("stella_refine", level));
		return stack;
	}
}
