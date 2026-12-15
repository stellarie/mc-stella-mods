package com.stella.spells;

import java.util.List;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

/** The skill books: fighter, archer and priest, each one cast from the quick slot and scaled by its own stat. */
public final class SkillbookCatalog {
	/** Every skill book, in registration order; the mage books come first in {@link SpellbookCatalog#DEFINITIONS}. */
	public static final List<SpellDefinition> DEFINITIONS = List.of(
		definition("cleave", Items.IRON_AXE, 100, 11_653_955, TargetMode.SELF, FighterSkills::applyCleave),
		definition("leap_slam", Items.PISTON, 240, 9_267_931, TargetMode.HOSTILE, FighterSkills::applyLeapSlam),
		definition("whirlwind", Items.BREEZE_ROD, 200, 8_860_204, TargetMode.SELF, FighterSkills::applyWhirlwind),
		definition("shield_bash", Items.SHIELD, 160, 9_267_158, TargetMode.HOSTILE, FighterSkills::applyShieldBash),
		definition("charge", Items.LEATHER, 200, 11_329_321, TargetMode.SELF, FighterSkills::applyCharge),
		definition("execute", Items.IRON_SWORD, 240, 14_746_249, TargetMode.HOSTILE, FighterSkills::applyExecute),
		definition("war_cry", Items.NOTE_BLOCK, 400, 16_851_253, TargetMode.SELF, FighterSkills::applyWarCry),
		definition("counter_stance", Items.TRIPWIRE_HOOK, 200, 15_102_646, TargetMode.SELF, FighterSkills::applyCounterStance),
		definition("iron_skin", Items.RAW_IRON, 600, 9_530_554, TargetMode.SELF, FighterSkills::applyIronSkin),
		definition("earthsplitter", Items.TUFF, 240, 9_137_998, TargetMode.SELF, FighterSkills::applyEarthsplitter),
		definition("disarm", Items.SHEARS, 600, 0xE04F5F, TargetMode.HOSTILE, FighterSkills::applyDisarm),
		definition("arrow_crafting", Items.STICK, 100, 13_343_252, TargetMode.SELF, ArcherSkills::applyArrowCrafting, School.ARCHER),
		definition("multishot", Items.ARROW, 100, 12_073_291, TargetMode.SELF, ArcherSkills::applyGrapple, School.ARCHER),
		definition("piercing_shot", Items.SPECTRAL_ARROW, 160, 7_148_392, TargetMode.SELF, ArcherSkills::applyPiercingShot, School.ARCHER),
		definition("arrow_rain", Items.DISPENSER, 300, 3_986_402, TargetMode.BLOCK, ArcherSkills::applyArrowRain, School.ARCHER),
		definition("rapid_fire", Items.STRING, 120, 15_750_933, TargetMode.HOSTILE, ArcherSkills::applyDoubleStrafe, School.ARCHER),
		definition("hunters_mark", Items.TARGET, 200, 8_619_217, TargetMode.SELF, ArcherSkills::applyBlitzBeat, School.ARCHER),
		definition("ankle_snare", Items.LEAD, 200, 6_908_265, TargetMode.BLOCK, ArcherSkills::applyAnkleSnare, School.ARCHER),
		definition("arrow_repel", Items.STICKY_PISTON, 160, 11_184_810, TargetMode.HOSTILE, ArcherSkills::applyArrowRepel, School.ARCHER),
		definition("explosive_arrow", Items.TNT, 200, 1_428_765, TargetMode.SELF, ArcherSkills::applyExplosiveArrow, School.ARCHER),
		definition("disengage", Items.RABBIT_HIDE, 160, 10_409_338, TargetMode.SELF, ArcherSkills::applyDisengage, School.ARCHER),
		definition("snare_trap", Items.COBWEB, 200, 5_372_846, TargetMode.SELF, ArcherSkills::applySnareTrap, School.ARCHER),
		definition("aimed_bolt", Items.TIPPED_ARROW, 200, 12_073_292, TargetMode.SELF, ArcherSkills::applyAimedBolt, School.ARCHER),
		definition("triangle_shot", Items.FIREWORK_ROCKET, 300, 12_073_293, TargetMode.SELF, ArcherSkills::applyTriangleShot, School.ARCHER),
		definition("eagle_eye", Items.SPYGLASS, 600, 13_964_170, TargetMode.SELF, ArcherSkills::applyEagleEye, School.ARCHER),
		definition("elemental_quiver", Items.BOW, 400, 2_935_071, TargetMode.SELF, ArcherSkills::applyElementalQuiver, School.ARCHER),
		definition("vultures_eye", Items.ENDER_EYE, 600, 10_385_966, TargetMode.SELF, ArcherSkills::applyVulturesEye, School.ARCHER),
		definition("summon_wolf", Items.COOKED_BEEF, SummonWolf.COOLDOWN_TICKS, 9_074_517, TargetMode.SELF, SummonWolf::apply, School.ARCHER),
		// The priest books: VIT, healing, and the holy damage this stage doubles against the undead.
		definition("holy_light", Items.GLOW_BERRIES, 100, 16_711_834, TargetMode.ALLY, PriestSkills::applyHolyLight, School.PRIEST),
		definition("prayer_of_mending", Items.PINK_PETALS, 200, 16_420_267, TargetMode.ALLY, PriestSkills::applyPrayerOfMending, School.PRIEST),
		definition("renew", Items.SWEET_BERRIES, 200, 13_978_027, TargetMode.ALLY, PriestSkills::applyRenew, School.PRIEST),
		definition("divine_shield", Items.GOLD_NUGGET, 300, 14_909_210, TargetMode.ALLY, PriestSkills::applyDivineShield, School.PRIEST),
		definition("holy_arms", Items.GOLDEN_SWORD, 600, 16_777_536, TargetMode.SELF, PriestSkills::applyHolyArms, School.PRIEST),
		definition("blessing_of_fortitude", Items.GOLDEN_APPLE, 600, 16_712_832, TargetMode.SELF, PriestSkills::applyBlessingOfFortitude, School.PRIEST),
		definition("smite", Items.GOLDEN_AXE, 160, 16_711_475, TargetMode.HOSTILE, PriestSkills::applySmite, School.PRIEST),
		definition("resurrection_ward", Items.TOTEM_OF_UNDYING, 2400, 15_908_520, TargetMode.ALLY, PriestSkills::applyResurrectionWard, School.PRIEST),
		definition("consecrate", Items.CANDLE, 400, 16_647_360, TargetMode.BLOCK, PriestSkills::applyConsecrate, School.PRIEST),
		definition("guardian_angel", Items.WOOL.pick(net.minecraft.world.item.DyeColor.WHITE), 400, 16_774_338, TargetMode.ALLY, PriestSkills::applyGuardianAngel, School.PRIEST),
		definition("unbroken_vow", Items.ANVIL, 600, 13_161_182, TargetMode.SELF, PriestSkills::applyUnbrokenVow, School.PRIEST),
		definition("steadfast_prayer", Items.IRON_BARS, 600, 15_787_704, TargetMode.SELF, PriestSkills::applySteadfastPrayer, School.PRIEST),
		// 12 Warlord Tier-2 Exclusive Skills (FIGHTER)
		definition("titans_cleave", Items.NETHERITE_AXE, 200, 0xD93829, TargetMode.SELF, Tier2MartialSkills::applyTitansCleave, School.FIGHTER),
		definition("aegis_fortress", Items.SHIELD, 280, 0xE6B84C, TargetMode.SELF, Tier2MartialSkills::applyAegisFortress, School.FIGHTER),
		definition("cataclysm_leap", Items.MAGMA_BLOCK, 260, 0xD93829, TargetMode.BLOCK, Tier2MartialSkills::applyCataclysmLeap, School.FIGHTER),
		definition("sunder_wave", Items.DEEPSLATE, 220, 0xB86B35, TargetMode.SELF, Tier2MartialSkills::applySunderWave, School.FIGHTER),
		definition("bloodlust_banner", Items.REDSTONE, 320, 0xC82828, TargetMode.SELF, Tier2MartialSkills::applyBloodlustBanner, School.FIGHTER),
		definition("juggernaut_charge", Items.IRON_BLOCK, 240, 0xC8CDD6, TargetMode.SELF, Tier2MartialSkills::applyJuggernautCharge, School.FIGHTER),
		definition("iron_tempest", Items.IRON_SWORD, 220, 0xC8CDD6, TargetMode.SELF, Tier2MartialSkills::applyIronTempest, School.FIGHTER),
		definition("executioners_verdict", Items.NETHERITE_SWORD, 260, 0xB82020, TargetMode.HOSTILE, Tier2MartialSkills::applyExecutionersVerdict, School.FIGHTER),
		definition("seismic_roar", Items.GOAT_HORN, 300, 0xB86B35, TargetMode.SELF, Tier2MartialSkills::applySeismicRoar, School.FIGHTER),
		definition("colossus_guard", Items.ANVIL, 340, 0xE6B84C, TargetMode.SELF, Tier2MartialSkills::applyColossusGuard, School.FIGHTER),
		definition("ruinous_tremor", Items.OBSIDIAN, 320, 0x9A4B2A, TargetMode.SELF, Tier2MartialSkills::applyRuinousTremor, School.FIGHTER),
		definition("warlords_wrath", Items.BLAZE_ROD, 400, 0xFF4422, TargetMode.SELF, Tier2MartialSkills::applyWarlordsWrath, School.FIGHTER),
		// 12 Deadeye Tier-2 Exclusive Skills (ARCHER)
		definition("starfall_barrage", Items.SPECTRAL_ARROW, 280, 0x7A9EFF, TargetMode.BLOCK, Tier2MartialSkills::applyStarfallBarrage, School.ARCHER),
		definition("phantom_snipe", Items.PHANTOM_MEMBRANE, 220, 0x38D9F5, TargetMode.HOSTILE, Tier2MartialSkills::applyPhantomSnipe, School.ARCHER),
		definition("gale_dash", Items.WIND_CHARGE, 180, 0xB8F0FF, TargetMode.SELF, Tier2MartialSkills::applyGaleStep, School.ARCHER),
		definition("ricochet_shot", Items.ARROW, 200, 0x38D9F5, TargetMode.HOSTILE, Tier2MartialSkills::applyRicochetShot, School.ARCHER),
		definition("frostfang_trap", Items.PACKED_ICE, 240, 0x74D7FF, TargetMode.BLOCK, Tier2MartialSkills::applyFrostfangTrap, School.ARCHER),
		definition("tempest_fan", Items.FEATHER, 200, 0xB8F0FF, TargetMode.SELF, Tier2MartialSkills::applyTempestFan, School.ARCHER),
		definition("deadeye_mark", Items.TARGET, 240, 0xFF5555, TargetMode.HOSTILE, Tier2MartialSkills::applyHuntersMark, School.ARCHER),
		definition("skyward_vault", Items.BREEZE_ROD, 200, 0xB8F0FF, TargetMode.SELF, Tier2MartialSkills::applySkywardVault, School.ARCHER),
		definition("venomous_rain", Items.SPIDER_EYE, 280, 0x6AD94B, TargetMode.BLOCK, Tier2MartialSkills::applyVenomousRain, School.ARCHER),
		definition("astral_hawk", Items.ENDER_EYE, 260, 0x7A9EFF, TargetMode.HOSTILE, Tier2MartialSkills::applyAstralHawk, School.ARCHER),
		definition("piercing_gale", Items.TRIDENT, 240, 0x38D9F5, TargetMode.SELF, Tier2MartialSkills::applyPiercingGale, School.ARCHER),
		definition("deadeye_focus", Items.SPYGLASS, 360, 0xFFD86B, TargetMode.SELF, Tier2MartialSkills::applyDeadeyeFocus, School.ARCHER),
		// 12 Seraph Tier-2 Exclusive Spells (PRIEST)
		definition("judgment_pillar", Items.GLOWSTONE, 260, 0xFFE27A, TargetMode.BLOCK, Tier2ArcaneSpells::applyJudgmentPillar, School.PRIEST),
		definition("resurrection_vow", Items.TOTEM_OF_UNDYING, 400, 0xFFF2B2, TargetMode.SELF, Tier2ArcaneSpells::applyResurrectionVow, School.PRIEST),
		definition("radiant_choir", Items.GOLDEN_APPLE, 320, 0xFFE680, TargetMode.SELF, Tier2ArcaneSpells::applyRadiantChoir, School.PRIEST),
		definition("seraphic_wings", Items.FEATHER, 260, 0xFFF8D6, TargetMode.SELF, Tier2ArcaneSpells::applySeraphicWings, School.PRIEST),
		definition("holy_lance", Items.END_ROD, 200, 0xFFE680, TargetMode.SELF, Tier2ArcaneSpells::applyHolyLance, School.PRIEST),
		definition("sanctified_ward", Items.GOLD_BLOCK, 300, 0xF5DC65, TargetMode.SELF, Tier2ArcaneSpells::applySanctifiedWard, School.PRIEST),
		definition("purging_flame", Items.BLAZE_POWDER, 240, 0xFFB84D, TargetMode.SELF, Tier2ArcaneSpells::applyPurgingFlame, School.PRIEST),
		definition("halo_of_retribution", Items.GOLD_INGOT, 280, 0xFFE27A, TargetMode.SELF, Tier2ArcaneSpells::applyHaloOfRetribution, School.PRIEST),
		definition("celestial_bell", Items.BELL, 320, 0xFFF2B2, TargetMode.SELF, Tier2ArcaneSpells::applyCelestialBell, School.PRIEST),
		definition("divine_tether", Items.GOLDEN_CARROT, 260, 0xFFE680, TargetMode.ALLY, Tier2ArcaneSpells::applyDivineTether, School.PRIEST),
		definition("dawnbreaker", Items.SUNFLOWER, 340, 0xFFD24D, TargetMode.SELF, Tier2ArcaneSpells::applyDawnbreaker, School.PRIEST),
		definition("apotheosis", Items.ENCHANTED_GOLDEN_APPLE, 400, 0xFFF8D6, TargetMode.SELF, Tier2ArcaneSpells::applyApotheosis, School.PRIEST)
	);

	private SkillbookCatalog() {
	}

	private static SpellDefinition definition(
		final String path, final Item ingredient, final int cooldown, final int tint,
		final TargetMode targetMode, final SpellEffect effect
	) {
		return definition(path, ingredient, cooldown, tint, targetMode, effect, School.FIGHTER);
	}

	private static SpellDefinition definition(
		final String path, final Item ingredient, final int cooldown, final int tint,
		final TargetMode targetMode, final SpellEffect effect, final School school
	) {
		return SpellbookCatalog.definition(path, ingredient, cooldown, tint, targetMode, effect, school);
	}
}
