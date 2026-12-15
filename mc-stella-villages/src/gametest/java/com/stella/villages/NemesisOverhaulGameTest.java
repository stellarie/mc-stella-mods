package com.stella.villages;

import com.stella.mobs.gear.GearTier;
import com.stella.villages.data.VillageWorldData;
import com.stella.villages.data.VillageWorldData.MissionKind;
import com.stella.villages.data.VillageWorldData.MissionRecord;
import com.stella.villages.data.VillageWorldData.MissionStatus;
import com.stella.villages.mission.MissionService;
import com.stella.villages.mission.NemesisCompanionDeaths;
import com.stella.villages.mission.NemesisEnrage;
import com.stella.villages.mission.NemesisHead;
import com.stella.villages.mission.NemesisKit;
import com.stella.villages.mission.NemesisMapItem;
import com.stella.villages.mission.NemesisState;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.level.GameType;

/**
 * Headless server-side tests for the Nemesis overhaul (S03):
 * AC07 buff disclosure & persistence, AC08 20-tick delayed enrage warning,
 * AC09 enrage idempotency/cancellation/reload safety, AC10/AC11 companion-first bonus guards,
 * and AC12 authentic high-tier head trade alongside the standard head trade.
 */
public final class NemesisOverhaulGameTest {
	@GameTest(maxTicks = 40)
	public void nemesisBuffDisclosedMatchesEntityAndPersists(final GameTestHelper helper) {
		ServerLevel level = helper.getLevel();
		BlockPos target = helper.absolutePos(new BlockPos(2, 2, 2));
		int buffIndex = 1; // Regeneration
		String expectedName = NemesisKit.buffName(buffIndex);

		ItemStack map = NemesisMapItem.create(level, target, buffIndex);
		boolean mapIndexMatches = NemesisMapItem.buffIndex(map).orElse(-1) == buffIndex;
		boolean mapNameMatches = expectedName.equals(NemesisMapItem.disclosedBuffName(map));
		ItemLore lore = map.get(DataComponents.LORE);
		boolean loreDiscloses = lore != null && lore.lines().stream()
			.anyMatch(line -> line.getString().contains(expectedName));

		Mob nemesis = EntityTypes.ZOMBIE.create(level, EntitySpawnReason.EVENT);
		helper.assertTrue(nemesis != null, "failed to create nemesis test mob");
		UUID missionId = UUID.randomUUID();
		NemesisState.attach(nemesis, missionId, buffIndex);
		NemesisKit.applyElite(nemesis, GearTier.DIAMOND, buffIndex);
		boolean entityHasBuff = nemesis.hasEffect(NemesisKit.buffEffect(buffIndex));

		NemesisState state = NemesisState.get(nemesis);
		helper.assertTrue(state != null, "nemesis state missing");
		Tag encoded = NemesisState.CODEC.encodeStart(NbtOps.INSTANCE, state).getOrThrow();
		NemesisState decoded = NemesisState.CODEC.parse(NbtOps.INSTANCE, encoded).getOrThrow();
		boolean persisted = decoded.buffIndex() == buffIndex;

		PatrolTestSupport.result("nemesisBuffDisclosedMatchesEntityAndPersists",
			"buff=" + expectedName + " mapIndex=" + mapIndexMatches + " lore=" + loreDiscloses
				+ " entityHasBuff=" + entityHasBuff + " persisted=" + persisted);
		nemesis.discard();

		helper.assertTrue(mapIndexMatches && mapNameMatches && loreDiscloses,
			"Nemesis map did not disclose the selected buff " + expectedName);
		helper.assertTrue(entityHasBuff, "Nemesis entity did not receive the disclosed buff " + expectedName);
		helper.assertTrue(persisted, "NemesisState did not persist buffIndex across codec round-trip");
		helper.succeed();
	}

	@GameTest(maxTicks = 60)
	public void enrageWarningDelaysTwentyTicksBeforeEffects(final GameTestHelper helper) {
		ServerLevel level = helper.getLevel();
		BlockPos origin = helper.absolutePos(new BlockPos(2, 2, 2));
		Mob nemesis = EntityTypes.ZOMBIE.create(level, EntitySpawnReason.EVENT);
		helper.assertTrue(nemesis != null, "failed to create nemesis");
		nemesis.snapTo(origin.getX() + 0.5, origin.getY(), origin.getZ() + 0.5, 0.0F, 0.0F);
		level.addFreshEntity(nemesis);

		UUID missionId = UUID.randomUUID();
		MissionRecord mission = new MissionRecord(
			missionId, UUID.randomUUID(), Identifier.parse("minecraft:zombie"), origin,
			Optional.of(nemesis.getUUID()), MissionStatus.ACTIVE, Optional.empty(), level.dimension(),
			MissionKind.NEMESIS, 0, List.of()
		);
		VillageWorldData.get(level).addMission(mission);
		NemesisState.attach(nemesis, missionId, 0);

		nemesis.setHealth(nemesis.getMaxHealth() * NemesisEnrage.THRESHOLD_RATIO);
		boolean started = NemesisEnrage.onDamage(level, nemesis, 10.0F);
		NemesisState afterWarn = NemesisState.get(nemesis);
		boolean noEffectsYet = !nemesis.hasEffect(MobEffects.STRENGTH) && !nemesis.hasEffect(MobEffects.SPEED);

		boolean premature = false;
		for (int tick = 0; tick < NemesisEnrage.WARNING_TICKS - 1; tick++) {
			if (NemesisEnrage.tick(level, nemesis)
				|| nemesis.hasEffect(MobEffects.STRENGTH)
				|| nemesis.hasEffect(MobEffects.SPEED)) {
				premature = true;
				break;
			}
		}

		boolean activated = NemesisEnrage.tick(level, nemesis);
		NemesisState afterEnrage = NemesisState.get(nemesis);
		MobEffectInstance strength = nemesis.getEffect(MobEffects.STRENGTH);
		MobEffectInstance speed = nemesis.getEffect(MobEffects.SPEED);
		boolean effectsValid = strength != null && speed != null
			&& strength.getDuration() == MissionService.NEMESIS_ENRAGE_DURATION
			&& speed.getDuration() == MissionService.NEMESIS_ENRAGE_DURATION
			&& strength.getAmplifier() == 0 && speed.getAmplifier() == 0;

		PatrolTestSupport.result("enrageWarningDelaysTwentyTicksBeforeEffects",
			"started=" + started + " noEffectsYet=" + noEffectsYet + " premature=" + premature
				+ " activated=" + activated + " effectsValid=" + effectsValid);
		VillageWorldData.get(level).removeMission(missionId);
		nemesis.discard();

		helper.assertTrue(started && afterWarn != null && afterWarn.enragePending() && !afterWarn.enraged()
			&& afterWarn.enrageCountdown() == NemesisEnrage.WARNING_TICKS,
			"crossing 50% health did not start a 20-tick pending enrage warning");
		helper.assertTrue(noEffectsYet && !premature, "enrage effects applied before 20 ticks elapsed");
		helper.assertTrue(activated && afterEnrage != null && afterEnrage.enraged() && !afterEnrage.enragePending(),
			"enrage did not activate on tick 20");
		helper.assertTrue(effectsValid, "enrage effects did not preserve duration and strength");
		helper.succeed();
	}

	@GameTest(maxTicks = 40)
	public void enrageCannotDuplicateOrTriggerAfterDeathOrReload(final GameTestHelper helper) {
		ServerLevel level = helper.getLevel();
		BlockPos origin = helper.absolutePos(new BlockPos(2, 2, 2));
		Mob nemesis = EntityTypes.ZOMBIE.create(level, EntitySpawnReason.EVENT);
		helper.assertTrue(nemesis != null, "failed to create nemesis");
		nemesis.snapTo(origin.getX() + 0.5, origin.getY(), origin.getZ() + 0.5, 0.0F, 0.0F);
		level.addFreshEntity(nemesis);

		UUID missionId = UUID.randomUUID();
		MissionRecord mission = new MissionRecord(
			missionId, UUID.randomUUID(), Identifier.parse("minecraft:zombie"), origin,
			Optional.of(nemesis.getUUID()), MissionStatus.ACTIVE, Optional.empty(), level.dimension(),
			MissionKind.NEMESIS, 0, List.of()
		);
		VillageWorldData.get(level).addMission(mission);
		NemesisState.attach(nemesis, missionId, 0);

		// Start warning, then repeat threshold crossing -> must not duplicate or reset.
		nemesis.setHealth(nemesis.getMaxHealth() * 0.4F);
		helper.assertTrue(NemesisEnrage.onDamage(level, nemesis, 5.0F), "initial warning did not start");
		NemesisEnrage.tick(level, nemesis);
		boolean duplicateWhilePending = NemesisEnrage.onDamage(level, nemesis, 5.0F);
		NemesisState midState = NemesisState.get(nemesis);
		helper.assertTrue(midState != null && midState.enrageCountdown() == NemesisEnrage.WARNING_TICKS - 1,
			"repeated damage altered pending countdown");

		// Round-trip pending state through codec and verify legacy defaults.
		Tag encoded = NemesisState.CODEC.encodeStart(NbtOps.INSTANCE, midState).getOrThrow();
		NemesisState decoded = NemesisState.CODEC.parse(NbtOps.INSTANCE, encoded).getOrThrow();
		boolean pendingPersisted = decoded.enragePending() && decoded.enrageCountdown() == NemesisEnrage.WARNING_TICKS - 1;

		CompoundTag legacyTag = new CompoundTag();
		legacyTag.putIntArray("mission_id", new int[]{1, 2, 3, 4});
		NemesisState legacyDecoded = NemesisState.CODEC.parse(NbtOps.INSTANCE, legacyTag).getOrThrow();
		boolean legacyDefaults = !legacyDecoded.enragePending() && legacyDecoded.enrageCountdown() == 0;

		// Ending the mission while pending cancels enrage and prevents effects.
		VillageWorldData.get(level).removeMission(missionId);
		boolean activatedAfterEnd = NemesisEnrage.tick(level, nemesis);
		NemesisState afterCancel = NemesisState.get(nemesis);
		boolean cancelledCleanly = !activatedAfterEnd && afterCancel != null
			&& !afterCancel.enragePending() && !afterCancel.enraged()
			&& !nemesis.hasEffect(MobEffects.STRENGTH) && !nemesis.hasEffect(MobEffects.SPEED);

		PatrolTestSupport.result("enrageCannotDuplicateOrTriggerAfterDeathOrReload",
			"duplicateWhilePending=" + duplicateWhilePending + " pendingPersisted=" + pendingPersisted
				+ " legacyDefaults=" + legacyDefaults + " cancelledCleanly=" + cancelledCleanly);
		nemesis.discard();

		helper.assertTrue(!duplicateWhilePending, "repeated threshold crossing duplicated warning");
		helper.assertTrue(pendingPersisted && legacyDefaults, "NemesisState enrage codec failed persistence or defaults");
		helper.assertTrue(cancelledCleanly, "mission end did not cancel pending enrage cleanly");
		helper.succeed();
	}

	@GameTest(maxTicks = 40)
	public void companionFirstCreditAndOrderGuards(final GameTestHelper helper) {
		ServerLevel level = helper.getLevel();
		BlockPos origin = helper.absolutePos(new BlockPos(2, 2, 2));
		Mob nemesis = EntityTypes.ZOMBIE.create(level, EntitySpawnReason.EVENT);
		Mob companion = EntityTypes.ZOMBIE.create(level, EntitySpawnReason.EVENT);
		helper.assertTrue(nemesis != null && companion != null, "failed to create nemesis/companion");
		nemesis.snapTo(origin.getX() + 0.5, origin.getY(), origin.getZ() + 0.5, 0.0F, 0.0F);
		companion.snapTo(origin.getX() + 2.5, origin.getY(), origin.getZ() + 0.5, 0.0F, 0.0F);
		level.addFreshEntity(nemesis);
		level.addFreshEntity(companion);

		UUID missionId = UUID.randomUUID();
		MissionRecord mission = new MissionRecord(
			missionId, UUID.randomUUID(), Identifier.parse("minecraft:zombie"), origin,
			Optional.of(nemesis.getUUID()), MissionStatus.ACTIVE, Optional.empty(), level.dimension(),
			MissionKind.NEMESIS, 0, List.of()
		);
		VillageWorldData.get(level).addMission(mission);
		NemesisState.attach(nemesis, missionId, 0);
		NemesisState.setCompanion(nemesis, companion.getUUID());

		// Unrelated companion UUID must not grant credit.
		boolean unrelatedAccepted = NemesisCompanionDeaths.recordDeath(level, missionId, UUID.randomUUID());
		// Associated companion death while Nemesis is alive grants credit once.
		boolean associatedAccepted = NemesisCompanionDeaths.recordDeath(level, missionId, companion.getUUID());
		boolean duplicateAccepted = NemesisCompanionDeaths.recordDeath(level, missionId, companion.getUUID());
		boolean defeatedFlag = NemesisCompanionDeaths.isDefeated(level, missionId);
		boolean consumedOnce = NemesisCompanionDeaths.consumeCompanionFirstCredit(level, missionId, companion.getUUID());
		boolean consumedTwice = NemesisCompanionDeaths.consumeCompanionFirstCredit(level, missionId, companion.getUUID());

		// Reversed kill order: mission removed (Nemesis died first) -> companion death grants no credit.
		NemesisCompanionDeaths.clear(level, missionId);
		VillageWorldData.get(level).removeMission(missionId);
		boolean reversedAccepted = NemesisCompanionDeaths.recordDeath(level, missionId, companion.getUUID());

		PatrolTestSupport.result("companionFirstCreditAndOrderGuards",
			"unrelated=" + unrelatedAccepted + " associated=" + associatedAccepted
				+ " duplicate=" + duplicateAccepted + " defeated=" + defeatedFlag
				+ " consumedOnce=" + consumedOnce + " consumedTwice=" + consumedTwice
				+ " reversed=" + reversedAccepted);
		nemesis.discard();
		companion.discard();

		helper.assertTrue(!unrelatedAccepted, "unrelated companion death granted credit");
		helper.assertTrue(associatedAccepted && defeatedFlag, "associated companion-first death did not record credit");
		helper.assertTrue(!duplicateAccepted, "repeated companion death duplicated credit");
		helper.assertTrue(consumedOnce && !consumedTwice, "companion-first credit was not consumed exactly once");
		helper.assertTrue(!reversedAccepted, "reversed kill order granted companion-first credit");
		helper.succeed();
	}

	@GameTest(maxTicks = 40)
	public void highTierHeadTradeValidatesAuthenticInputsAndPreservesStandard(final GameTestHelper helper) {
		ServerLevel level = helper.getLevel();
		ServerPlayer player = helper.makeMockServerPlayerInLevel();
		player.setGameMode(GameType.SURVIVAL);
		Inventory inv = player.getInventory();
		inv.clearContent();

		// Plain vanilla zombie head is NOT an authentic Nemesis Head.
		ItemStack vanillaHead = new ItemStack(Items.ZOMBIE_HEAD);
		inv.setItem(0, vanillaHead);
		boolean vanillaAuthentic = NemesisHead.isAuthenticNemesisHead(vanillaHead);
		boolean highTierRejectedVanilla = !NemesisHead.tradeHighTierFromInventory(level, player);
		boolean vanillaPreserved = inv.getItem(0).is(Items.ZOMBIE_HEAD) && inv.getItem(0).getCount() == 1;

		// Standard trade still works for the vanilla head.
		boolean standardAcceptedVanilla = NemesisHead.tradeFromInventory(level, player);
		int booksAfterStandard = countItem(inv, Items.ENCHANTED_BOOK);
		int diamondsAfterStandard = countItem(inv, Items.DIAMOND);

		// Authentic Nemesis Head succeeds in high-tier trade.
		inv.clearContent();
		ItemStack authenticHead = NemesisHead.create(Identifier.parse("minecraft:zombie"));
		inv.setItem(0, authenticHead);
		boolean authenticRecognized = NemesisHead.isAuthenticNemesisHead(authenticHead);
		boolean highTierAccepted = NemesisHead.tradeHighTierFromInventory(level, player);
		boolean authenticConsumed = inv.getItem(0).isEmpty();
		int booksAfterHighTier = countItem(inv, Items.ENCHANTED_BOOK);
		int diamondsAfterHighTier = countItem(inv, Items.DIAMOND);

		PatrolTestSupport.result("highTierHeadTradeValidatesAuthenticInputsAndPreservesStandard",
			"vanillaAuthentic=" + vanillaAuthentic + " highTierRejectedVanilla=" + highTierRejectedVanilla
				+ " standardBooks=" + booksAfterStandard + " authenticRecognized=" + authenticRecognized
				+ " highTierAccepted=" + highTierAccepted + " highTierBooks=" + booksAfterHighTier
				+ " highTierDiamonds=" + diamondsAfterHighTier);

		helper.assertTrue(!vanillaAuthentic && highTierRejectedVanilla && vanillaPreserved,
			"high-tier trade accepted or consumed a non-authentic vanilla head");
		helper.assertTrue(standardAcceptedVanilla
			&& booksAfterStandard == NemesisHead.STANDARD_BOOK_COUNT
			&& diamondsAfterStandard == 0,
			"standard head trade was not preserved");
		helper.assertTrue(authenticRecognized && highTierAccepted && authenticConsumed
			&& booksAfterHighTier == NemesisHead.HIGH_TIER_BOOK_COUNT
			&& diamondsAfterHighTier == NemesisHead.HIGH_TIER_DIAMONDS,
			"high-tier trade did not atomically redeem the authentic Nemesis Head");
		helper.succeed();
	}

	private static int countItem(final Inventory inventory, final net.minecraft.world.item.Item item) {
		int total = 0;
		for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
			ItemStack stack = inventory.getItem(slot);
			if (stack.is(item)) {
				total += stack.getCount();
			}
		}
		return total;
	}
}
