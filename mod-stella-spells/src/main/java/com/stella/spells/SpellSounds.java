package com.stella.spells;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;

/** Layered Minecraft-native sound effects for all 86 spells and skills at gentle, balanced volumes. */
public final class SpellSounds {
	private record Layer(SoundEvent sound, float volume, float pitch) {
	}

	private static final Layer[] FIRE_CAST = {
		new Layer(SoundEvents.BLAZE_SHOOT, 0.38F, 1.15F),
		new Layer(SoundEvents.FIRECHARGE_USE, 0.25F, 0.90F)
	};
	private static final Layer[] DRAGONFALL = {
		new Layer(SoundEvents.ENDER_DRAGON_SHOOT, 0.48F, 0.80F),
		new Layer(SoundEvents.GENERIC_EXPLODE.value(), 0.32F, 0.75F),
		new Layer(SoundEvents.FIRECHARGE_USE, 0.25F, 0.85F)
	};
	private static final Layer[] FROST_LANCE = {
		new Layer(SoundEvents.AMETHYST_CLUSTER_BREAK, 0.35F, 1.35F),
		new Layer(SoundEvents.GLASS_BREAK, 0.25F, 1.20F)
	};
	private static final Layer[] FROST_NOVA = {
		new Layer(SoundEvents.SNOW_BREAK, 0.45F, 0.80F),
		new Layer(SoundEvents.AMETHYST_CLUSTER_BREAK, 0.30F, 0.95F),
		new Layer(SoundEvents.POWDER_SNOW_STEP, 0.30F, 0.75F)
	};
	private static final Layer[] LIGHTNING = {
		new Layer(SoundEvents.LIGHTNING_BOLT_IMPACT, 0.32F, 1.25F),
		new Layer(SoundEvents.TRIDENT_THUNDER.value(), 0.25F, 1.15F)
	};
	private static final Layer[] VOID_PULSE = {
		new Layer(SoundEvents.SCULK_CATALYST_BLOOM, 0.40F, 0.70F),
		new Layer(SoundEvents.ENDERMAN_TELEPORT, 0.25F, 0.65F)
	};
	private static final Layer[] SOUL_VULCAN = {
		new Layer(SoundEvents.BLAZE_SHOOT, 0.32F, 0.85F),
		new Layer(SoundEvents.SOUL_ESCAPE.value(), 0.30F, 1.20F)
	};
	private static final Layer[] SOUL_SIPHON = {
		new Layer(SoundEvents.SOUL_ESCAPE.value(), 0.40F, 0.75F),
		new Layer(SoundEvents.SCULK_BLOCK_BREAK, 0.25F, 0.80F)
	};
	private static final Layer[] PLAGUE_HEX = {
		new Layer(SoundEvents.BREWING_STAND_BREW, 0.35F, 0.80F),
		new Layer(SoundEvents.SLIME_SQUISH_SMALL, 0.25F, 0.75F)
	};
	private static final Layer[] SILENT_ZONE = {
		new Layer(SoundEvents.BEACON_DEACTIVATE, 0.30F, 0.70F),
		new Layer(SoundEvents.WOOL_PLACE, 0.25F, 0.65F)
	};
	private static final Layer[] NEGATIVE_FIELD = {
		new Layer(SoundEvents.BEACON_ACTIVATE, 0.32F, 0.65F),
		new Layer(SoundEvents.AMETHYST_CLUSTER_BREAK, 0.30F, 0.85F),
		new Layer(SoundEvents.RESPAWN_ANCHOR_SET_SPAWN, 0.25F, 0.90F)
	};
	private static final Layer[] HOLY_CHIME = {
		new Layer(SoundEvents.AMETHYST_BLOCK_CHIME, 0.45F, 1.20F),
		new Layer(SoundEvents.BEACON_ACTIVATE, 0.25F, 1.15F)
	};
	private static final Layer[] HOLY_SMITE = {
		new Layer(SoundEvents.TRIDENT_HIT_GROUND, 0.35F, 1.10F),
		new Layer(SoundEvents.AMETHYST_BLOCK_CHIME, 0.35F, 1.35F),
		new Layer(SoundEvents.BEACON_ACTIVATE, 0.25F, 1.25F)
	};
	private static final Layer[] WARD_SHIELD = {
		new Layer(SoundEvents.SHIELD_BLOCK.value(), 0.32F, 0.90F),
		new Layer(SoundEvents.AMETHYST_BLOCK_HIT, 0.30F, 1.15F)
	};
	private static final Layer[] BUFF_HYMN = {
		new Layer(SoundEvents.ENCHANTMENT_TABLE_USE, 0.38F, 1.05F),
		new Layer(SoundEvents.AMETHYST_BLOCK_CHIME, 0.30F, 0.95F)
	};
	private static final Layer[] RIFTWALK = {
		new Layer(SoundEvents.ENDERMAN_TELEPORT, 0.35F, 1.25F),
		new Layer(SoundEvents.WIND_CHARGE_BURST.value(), 0.25F, 1.15F)
	};
	private static final Layer[] EARTHSPIKE = {
		new Layer(SoundEvents.STONE_BREAK, 0.45F, 0.75F),
		new Layer(SoundEvents.GRAVEL_BREAK, 0.32F, 0.85F)
	};
	private static final Layer[] MARTIAL_SLASH = {
		new Layer(SoundEvents.PLAYER_ATTACK_SWEEP, 0.35F, 1.20F),
		new Layer(SoundEvents.PLAYER_ATTACK_STRONG, 0.25F, 1.05F)
	};
	private static final Layer[] DISARM_SHATTER = {
		new Layer(SoundEvents.SHIELD_BREAK.value(), 0.35F, 1.10F),
		new Layer(SoundEvents.ANVIL_LAND, 0.25F, 1.40F)
	};
	private static final Layer[] WAR_CRY = {
		new Layer(SoundEvents.RAVAGER_ROAR, 0.35F, 1.30F),
		new Layer(SoundEvents.WIND_CHARGE_BURST.value(), 0.30F, 0.75F)
	};
	private static final Layer[] ARCHER_VOLLEY = {
		new Layer(SoundEvents.CROSSBOW_SHOOT, 0.38F, 1.15F),
		new Layer(SoundEvents.WIND_CHARGE_BURST.value(), 0.25F, 1.30F)
	};
	// Tier-2 Warlord layered sounds (1 dominant signature + 1 quieter supporting layer)
	private static final Layer[] WARLORD_STEEL_CUT = {
		new Layer(SoundEvents.PLAYER_ATTACK_SWEEP, 0.42F, 0.72F),
		new Layer(SoundEvents.PLAYER_ATTACK_STRONG, 0.24F, 0.85F)
	};
	private static final Layer[] WARLORD_SHIELD_IMPACT = {
		new Layer(SoundEvents.SHIELD_BLOCK.value(), 0.42F, 0.75F),
		new Layer(SoundEvents.ANVIL_LAND, 0.22F, 0.90F)
	};
	private static final Layer[] WARLORD_EARTH_FRACTURE = {
		new Layer(SoundEvents.STONE_BREAK, 0.44F, 0.65F),
		new Layer(SoundEvents.GENERIC_EXPLODE.value(), 0.24F, 0.72F)
	};
	private static final Layer[] WARLORD_BATTLE_CRY = {
		new Layer(SoundEvents.RAVAGER_ROAR, 0.38F, 1.15F),
		new Layer(SoundEvents.SHIELD_BREAK.value(), 0.22F, 0.80F)
	};
	// Tier-2 Deadeye layered sounds
	private static final Layer[] DEADEYE_RAIL_SHOT = {
		new Layer(SoundEvents.CROSSBOW_SHOOT, 0.40F, 1.25F),
		new Layer(SoundEvents.TRIDENT_THROW.value(), 0.24F, 1.35F)
	};
	private static final Layer[] DEADEYE_TRAP_SNAP = {
		new Layer(SoundEvents.AMETHYST_CLUSTER_BREAK, 0.38F, 1.30F),
		new Layer(SoundEvents.COPPER_BULB_TURN_ON, 0.22F, 1.45F)
	};
	private static final Layer[] DEADEYE_WIND_DASH = {
		new Layer(SoundEvents.BREEZE_SHOOT, 0.38F, 1.25F),
		new Layer(SoundEvents.WIND_CHARGE_BURST.value(), 0.22F, 1.35F)
	};
	private static final Layer[] DEADEYE_FOCUS_CHIME = {
		new Layer(SoundEvents.AMETHYST_BLOCK_CHIME, 0.40F, 1.45F),
		new Layer(SoundEvents.ENCHANTMENT_TABLE_USE, 0.22F, 1.30F)
	};
	// Tier-2 Archmage layered sounds
	private static final Layer[] ARCHMAGE_VOID_RIFT = {
		new Layer(SoundEvents.SCULK_CATALYST_BLOOM, 0.40F, 0.72F),
		new Layer(SoundEvents.ENDERMAN_TELEPORT, 0.24F, 0.80F)
	};
	private static final Layer[] ARCHMAGE_CHRONO_FROST = {
		new Layer(SoundEvents.COPPER_BULB_TURN_ON, 0.36F, 1.55F),
		new Layer(SoundEvents.GLASS_BREAK, 0.22F, 1.30F)
	};
	private static final Layer[] ARCHMAGE_PRISM_RESONANCE = {
		new Layer(SoundEvents.AMETHYST_BLOCK_CHIME, 0.40F, 1.35F),
		new Layer(SoundEvents.BEACON_ACTIVATE, 0.22F, 1.30F)
	};
	private static final Layer[] ARCHMAGE_COSMIC_IMPACT = {
		new Layer(SoundEvents.ENDER_DRAGON_SHOOT, 0.42F, 0.82F),
		new Layer(SoundEvents.GENERIC_EXPLODE.value(), 0.25F, 0.78F)
	};
	// Tier-2 Seraph layered sounds
	private static final Layer[] SERAPH_CELESTIAL_BELL = {
		new Layer(SoundEvents.BELL_BLOCK, 0.42F, 1.10F),
		new Layer(SoundEvents.AMETHYST_BLOCK_CHIME, 0.22F, 1.30F)
	};
	private static final Layer[] SERAPH_HARP_CHIME = {
		new Layer(SoundEvents.AMETHYST_BLOCK_CHIME, 0.42F, 1.25F),
		new Layer(SoundEvents.ENCHANTMENT_TABLE_USE, 0.24F, 1.15F)
	};
	private static final Layer[] SERAPH_WING_RESONANCE = {
		new Layer(SoundEvents.BREEZE_SLIDE, 0.38F, 1.15F),
		new Layer(SoundEvents.BEACON_ACTIVATE, 0.24F, 1.20F)
	};
	private static final Layer[] SERAPH_RADIANT_LANCE = {
		new Layer(SoundEvents.TRIDENT_HIT_GROUND, 0.40F, 1.18F),
		new Layer(SoundEvents.LIGHTNING_BOLT_IMPACT, 0.22F, 1.35F)
	};
	private static final Layer[] SERAPH_SACRED_WARD = {
		new Layer(SoundEvents.SHIELD_BLOCK.value(), 0.38F, 1.15F),
		new Layer(SoundEvents.FIRECHARGE_USE, 0.22F, 1.20F)
	};

	// Projectile travel SFX
	private static final Layer[] TRAVEL_SOUL_ASCENT = {
		new Layer(SoundEvents.SOUL_ESCAPE.value(), 0.15F, 1.45F)
	};
	private static final Layer[] TRAVEL_SOUL_DIVE = {
		new Layer(SoundEvents.BREEZE_SLIDE, 0.18F, 1.55F),
		new Layer(SoundEvents.AMETHYST_BLOCK_CHIME, 0.15F, 1.65F)
	};
	private static final Layer[] TRAVEL_FIRE_BOLT = {
		new Layer(SoundEvents.CANDLE_EXTINGUISH, 0.16F, 1.45F)
	};
	private static final Layer[] TRAVEL_ICE_BOLT = {
		new Layer(SoundEvents.AMETHYST_BLOCK_HIT, 0.15F, 1.65F)
	};
	private static final Layer[] TRAVEL_ARCANE_BOLT = {
		new Layer(SoundEvents.WIND_CHARGE_THROW, 0.17F, 1.55F)
	};
	private static final Layer[] TRAVEL_DRAGONFALL = {
		new Layer(SoundEvents.BREEZE_SLIDE, 0.22F, 1.40F)
	};
	private static final Layer[] TRAVEL_STAFF_BOLT = {
		new Layer(SoundEvents.PLAYER_ATTACK_SWEEP, 0.15F, 1.75F),
		new Layer(SoundEvents.AMETHYST_BLOCK_HIT, 0.15F, 1.55F)
	};

	// Projectile & spell impact SFX
	private static final Layer[] IMPACT_SOUL_VULCAN = {
		new Layer(SoundEvents.SCULK_BLOCK_HIT, 0.17F, 1.35F),
		new Layer(SoundEvents.AMETHYST_BLOCK_HIT, 0.15F, 1.50F)
	};
	private static final Layer[] IMPACT_SOUL_VULCAN_FINISHER = {
		new Layer(SoundEvents.AMETHYST_CLUSTER_BREAK, 0.32F, 1.25F),
		new Layer(SoundEvents.WIND_CHARGE_BURST.value(), 0.22F, 0.90F)
	};
	private static final Layer[] IMPACT_SPARK_SHOT = {
		new Layer(SoundEvents.FIRE_EXTINGUISH, 0.24F, 1.50F),
		new Layer(SoundEvents.CANDLE_EXTINGUISH, 0.16F, 1.20F)
	};
	private static final Layer[] IMPACT_EMBER_BRAND = {
		new Layer(SoundEvents.FIRECHARGE_USE, 0.22F, 0.90F),
		new Layer(SoundEvents.FIRE_EXTINGUISH, 0.18F, 1.10F)
	};
	private static final Layer[] IMPACT_DRAGONFALL = {
		new Layer(SoundEvents.GENERIC_EXPLODE.value(), 0.40F, 0.75F),
		new Layer(SoundEvents.FIRE_EXTINGUISH, 0.30F, 0.85F)
	};
	private static final Layer[] IMPACT_ICE_LANCE = {
		new Layer(SoundEvents.GLASS_BREAK, 0.25F, 1.45F),
		new Layer(SoundEvents.AMETHYST_BLOCK_HIT, 0.18F, 1.65F)
	};
	private static final Layer[] IMPACT_FROSTBIND = {
		new Layer(SoundEvents.SNOW_BREAK, 0.28F, 0.85F),
		new Layer(SoundEvents.AMETHYST_CLUSTER_BREAK, 0.20F, 1.10F)
	};
	private static final Layer[] IMPACT_STATIC_LASH = {
		new Layer(SoundEvents.COPPER_BULB_TURN_ON, 0.25F, 1.65F),
		new Layer(SoundEvents.TRIDENT_HIT, 0.18F, 1.50F)
	};
	private static final Layer[] IMPACT_CHAINSTORM = {
		new Layer(SoundEvents.COPPER_BULB_TURN_ON, 0.20F, 1.45F),
		new Layer(SoundEvents.AMETHYST_BLOCK_HIT, 0.15F, 1.75F)
	};
	private static final Layer[] IMPACT_VOID = {
		new Layer(SoundEvents.RESPAWN_ANCHOR_DEPLETE.value(), 0.28F, 0.75F),
		new Layer(SoundEvents.SCULK_BLOCK_HIT, 0.20F, 0.65F)
	};
	private static final Layer[] IMPACT_TIME_LOCK = {
		new Layer(SoundEvents.AMETHYST_BLOCK_CHIME, 0.22F, 0.65F),
		new Layer(SoundEvents.SCULK_BLOCK_HIT, 0.18F, 0.80F)
	};
	private static final Layer[] IMPACT_SOUL_SIPHON = {
		new Layer(SoundEvents.SOUL_ESCAPE.value(), 0.25F, 0.80F),
		new Layer(SoundEvents.SCULK_BLOCK_HIT, 0.18F, 0.90F)
	};
	private static final Layer[] IMPACT_VENOM_DART = {
		new Layer(SoundEvents.SLIME_SQUISH_SMALL, 0.22F, 1.40F),
		new Layer(SoundEvents.BUBBLE_COLUMN_BUBBLE_POP, 0.16F, 1.25F)
	};
	private static final Layer[] IMPACT_WITHER_SEAL = {
		new Layer(SoundEvents.SCULK_CATALYST_BLOOM, 0.25F, 0.75F),
		new Layer(SoundEvents.SLIME_SQUISH_SMALL, 0.15F, 0.80F)
	};
	private static final Layer[] IMPACT_SMITE = {
		new Layer(SoundEvents.TRIDENT_HIT, 0.28F, 1.20F),
		new Layer(SoundEvents.AMETHYST_BLOCK_CHIME, 0.23F, 1.45F)
	};
	private static final Layer[] IMPACT_BLINDING_FLASH = {
		new Layer(SoundEvents.AMETHYST_BLOCK_CHIME, 0.25F, 1.70F),
		new Layer(SoundEvents.WIND_CHARGE_BURST.value(), 0.17F, 1.40F)
	};
	private static final Layer[] IMPACT_ARROW_RAIN = {
		new Layer(SoundEvents.ARROW_HIT, 0.20F, 1.20F),
		new Layer(SoundEvents.AMETHYST_BLOCK_CHIME, 0.15F, 1.55F)
	};
	private static final Layer[] IMPACT_RAPID_FIRE = {
		new Layer(SoundEvents.ARROW_HIT, 0.18F, 1.35F)
	};
	private static final Layer[] IMPACT_ARROW_REPEL = {
		new Layer(SoundEvents.ARROW_HIT, 0.24F, 0.95F),
		new Layer(SoundEvents.WIND_CHARGE_BURST.value(), 0.20F, 1.15F)
	};
	private static final Layer[] IMPACT_PIERCING_SHOT = {
		new Layer(SoundEvents.TRIDENT_HIT, 0.25F, 1.40F),
		new Layer(SoundEvents.ARROW_HIT, 0.18F, 1.15F)
	};

	private SpellSounds() {
	}

	public static void register() {
		// Uses layered vanilla Minecraft SoundEvents; no custom registry entries needed.
	}

	public static void playForSpell(final ServerLevel level, final Vec3 pos, final String spellId) {
		playLayers(level, pos, layersForSpell(spellId));
	}

	public static void playTravel(final ServerLevel level, final Vec3 pos, final String kind) {
		if (kind == null) {
			return;
		}
		Layer[] layers = switch (kind) {
			case "soul_ascent" -> TRAVEL_SOUL_ASCENT;
			case "soul_dive" -> TRAVEL_SOUL_DIVE;
			case "fire_bolt" -> TRAVEL_FIRE_BOLT;
			case "ice_bolt" -> TRAVEL_ICE_BOLT;
			case "arcane_bolt" -> TRAVEL_ARCANE_BOLT;
			case "dragonfall" -> TRAVEL_DRAGONFALL;
			case "staff_bolt" -> TRAVEL_STAFF_BOLT;
			default -> null;
		};
		playLayers(level, pos, layers);
	}

	public static void playDragonfallTravel(final ServerLevel level, final Vec3 pos, final float progress) {
		float clamped = Math.max(0.0F, Math.min(1.0F, progress));
		float pitch = 1.40F - 0.55F * clamped;
		float variation = 0.97F + level.getRandom().nextFloat() * 0.06F;
		level.playSound(
			null, pos.x, pos.y, pos.z,
			SoundEvents.BREEZE_SLIDE, SoundSource.PLAYERS,
			0.55F, pitch * variation
		);
	}

	public static void playImpact(final ServerLevel level, final Vec3 pos, final String spellId) {
		if (spellId == null) {
			return;
		}
		Layer[] layers = switch (spellId) {
			case "soul_vulcan" -> IMPACT_SOUL_VULCAN;
			case "soul_vulcan_finisher" -> IMPACT_SOUL_VULCAN_FINISHER;
			case "spark_shot" -> IMPACT_SPARK_SHOT;
			case "ember_brand" -> IMPACT_EMBER_BRAND;
			case "dragonfall" -> IMPACT_DRAGONFALL;
			case "ice_lance" -> IMPACT_ICE_LANCE;
			case "frostbind" -> IMPACT_FROSTBIND;
			case "static_lash" -> IMPACT_STATIC_LASH;
			case "chainstorm" -> IMPACT_CHAINSTORM;
			case "void_well", "gravity" -> IMPACT_VOID;
			case "time_lock" -> IMPACT_TIME_LOCK;
			case "soul_siphon" -> IMPACT_SOUL_SIPHON;
			case "venom_dart" -> IMPACT_VENOM_DART;
			case "wither_seal" -> IMPACT_WITHER_SEAL;
			case "smite" -> IMPACT_SMITE;
			case "blinding_flash" -> IMPACT_BLINDING_FLASH;
			case "arrow_rain" -> IMPACT_ARROW_RAIN;
			case "rapid_fire" -> IMPACT_RAPID_FIRE;
			case "arrow_repel" -> IMPACT_ARROW_REPEL;
			case "piercing_shot" -> IMPACT_PIERCING_SHOT;
			default -> null;
		};
		playLayers(level, pos, layers);
	}

	private static void playLayers(final ServerLevel level, final Vec3 pos, final Layer[] layers) {
		if (layers == null || layers.length == 0) {
			return;
		}
		float variation = 0.97F + level.getRandom().nextFloat() * 0.06F;
		for (Layer layer : layers) {
			level.playSound(
				null, pos.x, pos.y, pos.z,
				layer.sound(), SoundSource.PLAYERS,
				Math.min(0.95F, layer.volume() * 2.2F), layer.pitch() * variation
			);
		}
	}

	private static Layer[] layersForSpell(final String spellId) {
		if (spellId == null) {
			return BUFF_HYMN;
		}
		return switch (spellId) {
			case "spark_shot", "ember_brand", "flame_ring" -> FIRE_CAST;
			case "dragonfall" -> DRAGONFALL;
			case "ice_lance", "frostbind" -> FROST_LANCE;
			case "frost_nova" -> FROST_NOVA;
			case "static_lash", "chainstorm" -> LIGHTNING;
			case "void_well", "gravity", "time_lock" -> VOID_PULSE;
			case "soul_vulcan" -> SOUL_VULCAN;
			case "soul_siphon" -> SOUL_SIPHON;
			case "venom_dart", "plague_cloud", "wither_seal", "sapping_hex", "briar_snare" -> PLAGUE_HEX;
			case "silent_zone" -> SILENT_ZONE;
			case "negative_field" -> NEGATIVE_FIELD;
			case "holy_light", "prayer_of_mending", "renew", "sanctuary", "consecrate", "purify", "mending_word", "life_bloom" -> HOLY_CHIME;
			case "smite", "blinding_flash" -> HOLY_SMITE;
			case "divine_shield", "resurrection_ward", "guardian_angel", "aegis_of_the_deep",
				"bulwark_hymn", "stoneguard", "iron_skin", "counter_stance" -> WARD_SHIELD;
			case "riftwalk", "gale_step", "shadow_veil" -> RIFTWALK;
			case "earthspike", "earthsplitter", "leap_slam", "wardens_roar" -> EARTHSPIKE;
			case "cleave", "whirlwind", "execute", "charge" -> MARTIAL_SLASH;
			case "disarm", "shield_bash" -> DISARM_SHATTER;
			case "war_cry" -> WAR_CRY;
			case "arrow_rain", "piercing_shot", "rapid_fire", "arrow_repel", "aimed_bolt", "explosive_arrow",
				"multishot", "ankle_snare", "disengage", "hunters_mark", "snare_trap", "eagle_eye",
				"elemental_quiver", "triangle_shot", "vultures_eye", "arrow_crafting", "summon_wolf",
				"summon_skeleton", "tidal_push", "spell_writer" -> ARCHER_VOLLEY;
			// Tier-2 Warlord
			case "titans_cleave", "iron_tempest", "executioners_verdict" -> WARLORD_STEEL_CUT;
			case "aegis_fortress", "colossus_guard" -> WARLORD_SHIELD_IMPACT;
			case "cataclysm_leap", "sunder_wave", "ruinous_tremor" -> WARLORD_EARTH_FRACTURE;
			case "bloodlust_banner", "juggernaut_charge", "seismic_roar", "warlords_wrath" -> WARLORD_BATTLE_CRY;
			// Tier-2 Deadeye
			case "phantom_snipe", "ricochet_shot", "tempest_fan", "starfall_barrage" -> DEADEYE_RAIL_SHOT;
			case "frostfang_trap", "venomous_rain", "deadeye_mark" -> DEADEYE_TRAP_SNAP;
			case "gale_dash", "skyward_vault", "astral_hawk", "piercing_gale" -> DEADEYE_WIND_DASH;
			case "deadeye_focus" -> DEADEYE_FOCUS_CHIME;
			// Tier-2 Archmage
			case "astral_singularity", "void_chains", "dimensional_rift" -> ARCHMAGE_VOID_RIFT;
			case "chrono_stasis", "frostbite_domain" -> ARCHMAGE_CHRONO_FROST;
			case "prismatic_ray", "starlight_conduit", "mirror_mirage", "aether_overload" -> ARCHMAGE_PRISM_RESONANCE;
			case "meteor_cataclysm", "arcane_nova", "supernova_collapse" -> ARCHMAGE_COSMIC_IMPACT;
			// Tier-2 Seraph
			case "celestial_bell" -> SERAPH_CELESTIAL_BELL;
			case "radiant_choir", "divine_tether" -> SERAPH_HARP_CHIME;
			case "seraphic_wings", "apotheosis", "resurrection_vow" -> SERAPH_WING_RESONANCE;
			case "judgment_pillar", "holy_lance", "dawnbreaker" -> SERAPH_RADIANT_LANCE;
			case "sanctified_ward", "purging_flame", "halo_of_retribution" -> SERAPH_SACRED_WARD;
			default -> BUFF_HYMN;
		};
	}
}
