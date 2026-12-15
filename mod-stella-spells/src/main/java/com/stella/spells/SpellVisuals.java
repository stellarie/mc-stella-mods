package com.stella.spells;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/** Each spell draws its own particles where it lands, sent from the server so any client sees them. */
public final class SpellVisuals {
	static final double BEAM_STEP_BLOCKS = 0.5;
	/** 1 + 4 Hybrid palette accents: antique gold, midnight violet, and luminous ivory. */
	static final int PALETTE_GOLD = 0xD8AF62;
	static final int PALETTE_VIOLET = 0x7356B8;
	static final int PALETTE_IVORY = 0xFFF1CE;
	static final double VIEW_RADIUS_BLOCKS = 32.0;
	static final double HELD_CIRCLE_RADIUS = 0.9;
	static final int HELD_CIRCLE_INTERVAL_TICKS = 10;
	static final int HELD_OUTER_POINTS = 24;
	static final int HELD_INNER_POINTS = 8;
	static final int HELD_GLOW_POINTS = 4;
	static final int HELD_STAR_POINTS = 4;
	static final int MAX_HELD_PARTICLES_PER_PULSE =
		HELD_OUTER_POINTS + HELD_INNER_POINTS + HELD_GLOW_POINTS + HELD_STAR_POINTS;
	static final int ACCENT_POINTS = 12;
	private static final int ARC_MIN_PARTS = 6;
	private static final int ARC_MAX_PARTS = 10;
	private static final double ARC_MAX_OFFSET_BLOCKS = 0.35;
	private static final double ARC_STEP_BLOCKS = 0.2;
	private static final double EFFECT_LINK_STEP_BLOCKS = 0.4;
	static final int MAX_EFFECT_LINK_RECIPIENTS = 8;
	static final int MAX_EFFECT_LINK_POINTS = 12;
	static final int RING_POINTS = 24;
	static final int BURST_PARTICLES = 24;
	static final int SPIRAL_POINTS = 20;
	static final int INNER_RING_POINTS = 12;
	static final int CIRCLE_SPOKES = 8;
	static final int CIRCLE_SPOKE_POINTS = 2;
	static final int CIRCLE_PULSE_POINTS = 12;
	static final int MAX_MAGIC_CIRCLE_PARTICLES_PER_CAST =
		RING_POINTS + INNER_RING_POINTS + CIRCLE_SPOKES * CIRCLE_SPOKE_POINTS + CIRCLE_PULSE_POINTS * 2;
	private static final int CIRCLE_INNER_FRACTION = 72;
	private static final int[] CIRCLE_SPOKE_FRACTIONS = {32, 56};
	private static final int ANIMATION_DELAY_TICKS = 2;
	private static final int MAX_PENDING_ANIMATIONS = 1024;

	public interface Recorder {
		void played(UUID caster, Identifier spell, ParticleOptions particle, Vec3 at, int particles, boolean casterSaw);
	}

	/** The shape drawn around the landing spot; ringRadius 0 draws a spiral on the caster instead. */
	enum Motif {
		DART, CAGE, WIND, BLOOM, SHIELD, NOVA, WAVE, EYE, BOUNCE, FALLING,
		PORTAL, WINGS, VORTEX, SEAL, SIGIL, SOUL_TETHER, CLOUD, SPIKE, NOTES, CURTAIN, BUBBLES, SUMMON, WARD,
		// The shapes the skill books needed and did not have: a fan of rays, one driven lance, a run of
		// darts, a blast, a mark that closes on its target, and the three holy rises.
		FAN, LANCE, VOLLEY, BLAST, MARK, PRAYER, RISE, HEART
	}

	public record Visual(
		ParticleOptions primary, ParticleOptions secondary, double ringRadius, Integer elementColor, Motif motif
	) {
		public Visual {
			if ((ringRadius > 0.0) != (elementColor != null)) {
				throw new IllegalArgumentException("Area visuals require an element color");
			}
			if (motif == null) {
				throw new IllegalArgumentException("Spell visuals require an effect motif");
			}
		}
	}

	/** The sounds a spell plays through {@link #sound}, so a case can count them as it counts particles. */
	public interface SoundRecorder {
		void played(UUID caster, Identifier spell, SoundEvent sound, Vec3 at);
	}

	private static final Recorder SILENT = (caster, spell, particle, at, particles, casterSaw) -> {
	};
	private static final SoundRecorder SILENT_SOUND = (caster, spell, sound, at) -> {
	};
	private static volatile SoundRecorder soundRecorder = SILENT_SOUND;
	private static volatile Recorder recorder = SILENT;
	private static final List<Animation> PENDING_ANIMATIONS = new ArrayList<>();
	private static final Map<Identifier, Visual> VISUALS = Map.ofEntries(
		visual("spark_shot", ParticleTypes.FLAME, ParticleTypes.SMOKE, 0.0),
		visual("frostbind", ParticleTypes.SNOWFLAKE, ParticleTypes.ITEM_SNOWBALL, 0.0),
		visual("gale_step", ParticleTypes.GUST, ParticleTypes.CLOUD, 0.0),
		visual("mending_word", ParticleTypes.HEART, ParticleTypes.HAPPY_VILLAGER, 0.0),
		visual("stoneguard", ParticleTypes.CRIT, ParticleTypes.ASH, 0.0),
		areaVisual("static_lash", ParticleTypes.ELECTRIC_SPARK, ParticleTypes.WAX_OFF, SpellCasting.STATIC_LASH_RADIUS, 0xF5D35E),
		visual("briar_snare", ParticleTypes.COMPOSTER, ParticleTypes.SPORE_BLOSSOM_AIR, 0.0),
		visual("tidal_push", ParticleTypes.SPLASH, ParticleTypes.BUBBLE_POP, 0.0),
		visual("owls_gaze", ParticleTypes.ENCHANT, ParticleTypes.GLOW, 0.0),
		visual("slimebound", ParticleTypes.ITEM_SLIME, ParticleTypes.CLOUD, 0.0),
		areaVisual("chainstorm", chainstormSparks(), ParticleTypes.ELECTRIC_SPARK, SpellStorms.RADIUS, 0xF5DC65),
		visual("riftwalk", ParticleTypes.PORTAL, ParticleTypes.REVERSE_PORTAL, 0.0),
		visual("phoenix_mantle", ParticleTypes.LAVA, ParticleTypes.SMALL_FLAME, 0.0),
		visual("life_bloom", ParticleTypes.CHERRY_LEAVES, ParticleTypes.HEART, 0.0),
		areaVisual("void_well", ParticleTypes.REVERSE_PORTAL, ParticleTypes.SQUID_INK, SpellCasting.VOID_WELL_RADIUS, 0x7A4BA5),
		areaVisual("wardens_roar", ParticleTypes.SONIC_BOOM, ParticleTypes.SCULK_SOUL, SpellCasting.WARDENS_ROAR_RADIUS, 0x46E4C0),
		visual("aegis_of_the_deep", ParticleTypes.NAUTILUS, ParticleTypes.BUBBLE, 0.0),
		visual("wither_seal", ParticleTypes.LARGE_SMOKE, ParticleTypes.SOUL, 0.0),
		areaVisual("time_lock", ParticleTypes.END_ROD, ParticleTypes.WAX_ON, SpellCasting.TIME_LOCK_RADIUS, 0xD16DE6),
		areaVisual("dragonfall", ParticleTypes.WITCH, ParticleTypes.FLAME, SpellCasting.DRAGONFALL_RADIUS, 0xFF6A3D),
		visual("ice_lance", ParticleTypes.ITEM_SNOWBALL, ParticleTypes.SNOWFLAKE, 0.0),
		visual("soul_siphon", ParticleTypes.SOUL_FIRE_FLAME, ParticleTypes.SOUL, 0.0),
		visual("venom_dart", ParticleTypes.SNEEZE, ParticleTypes.ITEM_SLIME, 0.0),
		areaVisual("sapping_hex", ParticleTypes.SQUID_INK, ParticleTypes.LARGE_SMOKE, MoreSpells.HEX_RADIUS, 0xA0D84B),
		visual("blinding_flash", ParticleTypes.GLOW_SQUID_INK, ParticleTypes.GLOW, 0.0),
		visual("ember_brand", ParticleTypes.DRIPPING_LAVA, ParticleTypes.SMALL_FLAME, 0.0),
		visual("quicksilver", ParticleTypes.POOF, ParticleTypes.CLOUD, 0.0),
		visual("tide_lungs", ParticleTypes.DOLPHIN, ParticleTypes.BUBBLE, 0.0),
		visual("berserk", ParticleTypes.ANGRY_VILLAGER, ParticleTypes.CRIT, 0.0),
		visual("haste_rune", ParticleTypes.SCRAPE, ParticleTypes.WAX_OFF, 0.0),
		visual("shadow_veil", ParticleTypes.WHITE_ASH, ParticleTypes.SMOKE, 0.0),
		areaVisual("sanctuary", ParticleTypes.TOTEM_OF_UNDYING, ParticleTypes.HAPPY_VILLAGER, MoreSpells.SANCTUARY_RADIUS, 0x6ABCCB),
		areaVisual("purify", ParticleTypes.DRIPPING_WATER, ParticleTypes.HAPPY_VILLAGER, MoreSpells.PURIFY_RADIUS, 0xF2F2B2),
		areaVisual("frost_nova", ParticleTypes.WHITE_SMOKE, ParticleTypes.SNOWFLAKE, MoreSpells.FROST_NOVA_RADIUS, 0x74D7FF),
		areaVisual("earthspike", ParticleTypes.MYCELIUM, ParticleTypes.CRIT, MoreSpells.EARTHSPIKE_RADIUS, 0x9A704A),
		areaVisual("plague_cloud", ParticleTypes.WARPED_SPORE, ParticleTypes.ITEM_SLIME, MoreSpells.PLAGUE_RADIUS, 0xA0D84B),
		areaVisual("flame_ring", ParticleTypes.FALLING_LAVA, ParticleTypes.FLAME, MoreSpells.FLAME_RING_RADIUS, 0xFF6A3D),
		areaVisual("gravity", ParticleTypes.CURRENT_DOWN, ParticleTypes.REVERSE_PORTAL, MoreSpells.GRAVITY_RADIUS, 0x7A4BA5),
		areaVisual("bulwark_hymn", ParticleTypes.FALLING_HONEY, ParticleTypes.WAX_ON, MoreSpells.SUPPORT_RADIUS, 0x6ABCCB),
		areaVisual("tailwind", ParticleTypes.SMALL_GUST, ParticleTypes.CLOUD, MoreSpells.SUPPORT_RADIUS, 0xB8E8FF),
		areaVisual("battle_hymn", ParticleTypes.NOTE, ParticleTypes.CRIT, MoreSpells.SUPPORT_RADIUS, 0xF5DC65),
		visual("summon_skeleton", ParticleTypes.SOUL, ParticleTypes.ASH, 0.0),
		visual("memorize", ParticleTypes.DRIPPING_DRIPSTONE_WATER, ParticleTypes.END_ROD, 0.0),
		visual("soul_vulcan", ParticleTypes.DRIPPING_DRIPSTONE_LAVA, ParticleTypes.SOUL_FIRE_FLAME, 0.0),
		visual("spell_writer", ParticleTypes.PALE_OAK_LEAVES, ParticleTypes.END_ROD, 0.0),
		visual("silent_zone", ParticleTypes.REVERSE_PORTAL, ParticleTypes.ENCHANT, 0.0),
		visual("negative_field", ParticleTypes.REVERSE_PORTAL, ParticleTypes.END_ROD, 0.0),
		visual("cleave", ParticleTypes.DAMAGE_INDICATOR, ParticleTypes.CRIT, 0.0),
		areaVisual("leap_slam", ParticleTypes.EXPLOSION_EMITTER, ParticleTypes.POOF, FighterSkills.CHARGE_WIDTH + 2.5, 0xB33A3A),
		areaVisual("whirlwind", ParticleTypes.CLOUD, ParticleTypes.CRIT, FighterSkills.CHARGE_WIDTH + 1.5, 0xB33A3A),
		visual("shield_bash", ParticleTypes.ENCHANTED_HIT, ParticleTypes.CRIT, 0.0),
		areaVisual("charge", ParticleTypes.SMOKE, ParticleTypes.POOF, FighterSkills.CHARGE_WIDTH, 0xB33A3A),
		visual("execute", ParticleTypes.SCULK_SOUL, ParticleTypes.CRIT, 0.0),
		areaVisual("war_cry", ParticleTypes.CAMPFIRE_SIGNAL_SMOKE, ParticleTypes.ANGRY_VILLAGER, FighterSkills.WAR_CRY_RADIUS, 0xB33A3A),
		visual("counter_stance", ParticleTypes.WAX_ON, ParticleTypes.ENCHANT, 0.0),
		visual("iron_skin", ParticleTypes.ASH, ParticleTypes.POOF, 0.0),
		areaVisual("earthsplitter", ParticleTypes.SPORE_BLOSSOM_AIR, ParticleTypes.MYCELIUM, SpellNumbers.EARTHSPLITTER.radius(), 0xB33A3A),
		visual("disarm", ParticleTypes.CRIT, ParticleTypes.DAMAGE_INDICATOR, 0.0),
		visual("arrow_crafting", ParticleTypes.WAX_OFF, ParticleTypes.CRIT, 0.0),
		visual("multishot", ParticleTypes.GUST_EMITTER_LARGE, ParticleTypes.ENCHANTED_HIT, 0.0),
		// The piercing shot draws its own line, not an area ring, and owns the bursting arrow's spark.
		visual("piercing_shot", ParticleTypes.FIREWORK, ParticleTypes.CRIT, 0.0),
		areaVisual("arrow_rain", ParticleTypes.FALLING_OBSIDIAN_TEAR, ParticleTypes.CRIT, SpellNumbers.ARROW_RAIN.radius(), 0x3E8E41),
		visual("rapid_fire", ParticleTypes.SCULK_CHARGE_POP, ParticleTypes.SMOKE, 0.0),
		visual("ankle_snare", ParticleTypes.SPIT, ParticleTypes.ITEM_COBWEB, 0.0),
		visual("arrow_repel", ParticleTypes.SWEEP_ATTACK, ParticleTypes.CRIT, 0.0),
		visual("hunters_mark", ParticleTypes.DUST_PLUME, ParticleTypes.GLOW, 0.0),
		areaVisual("explosive_arrow", ParticleTypes.EXPLOSION, ParticleTypes.FLAME, SpellNumbers.EXPLOSIVE_ARROW.radius(), 0xE0303A),
		visual("disengage", ParticleTypes.CRIMSON_SPORE, ParticleTypes.CLOUD, 0.0),
		visual("snare_trap", ParticleTypes.ITEM_COBWEB, ParticleTypes.ENCHANT, 0.0),
		visual("aimed_bolt", ParticleTypes.DRIPPING_OBSIDIAN_TEAR, ParticleTypes.CRIT, 0.0),
		visual("triangle_shot", ParticleTypes.INFESTED, ParticleTypes.CRIT, 0.0),
		visual("eagle_eye", ParticleTypes.GLOW, ParticleTypes.END_ROD, 0.0),
		visual("elemental_quiver", ParticleTypes.OMINOUS_SPAWNING, ParticleTypes.CRIT, 0.0),
		visual("vultures_eye", ParticleTypes.TRIAL_SPAWNER_DETECTED_PLAYER, ParticleTypes.END_ROD, 0.0),
		visual("summon_wolf", ParticleTypes.EGG_CRACK, ParticleTypes.HAPPY_VILLAGER, 0.0),
		// The priest books draw in the school's own gold: a heal rises, a ward closes, the ground glows. Each
		// owns a particle no other book uses, because a shared primary is a shared shape on screen.
		visual("holy_light", ParticleTypes.TRIAL_OMEN, ParticleTypes.GLOW, 0.0),
		visual("prayer_of_mending", ParticleTypes.BUBBLE, ParticleTypes.END_ROD, 0.0),
		visual("renew", ParticleTypes.HAPPY_VILLAGER, ParticleTypes.END_ROD, 0.0),
		visual("divine_shield", ParticleTypes.BUBBLE_POP, ParticleTypes.END_ROD, 0.0),
		visual("holy_arms", ParticleTypes.COPPER_FIRE_FLAME, ParticleTypes.END_ROD, 0.0),
		visual("blessing_of_fortitude", ParticleTypes.GUST_EMITTER_SMALL, ParticleTypes.TOTEM_OF_UNDYING, 0.0),
		visual("smite", ParticleTypes.SMALL_FLAME, ParticleTypes.ELECTRIC_SPARK, 0.0),
		visual("resurrection_ward", ParticleTypes.DRIPPING_HONEY, ParticleTypes.END_ROD, 0.0),
		areaVisual("consecrate", ParticleTypes.FALLING_NECTAR, ParticleTypes.GLOW, PriestSkills.CONSECRATE_RADIUS, 0xFFE08A),
		visual("guardian_angel", ParticleTypes.FIREFLY, ParticleTypes.HEART, 0.0),
		visual("unbroken_vow", ParticleTypes.CAMPFIRE_COSY_SMOKE, ParticleTypes.END_ROD, 0.0),
		visual("steadfast_prayer", ParticleTypes.VAULT_CONNECTION, ParticleTypes.CRIT, 0.0),
		// 12 Warlord Tier-2 Skills
		visual("titans_cleave", ParticleTypes.SWEEP_ATTACK, ParticleTypes.CRIT, 0.0),
		visual("aegis_fortress", ParticleTypes.CRIT, ParticleTypes.ENCHANT, 0.0),
		visual("cataclysm_leap", ParticleTypes.EXPLOSION_EMITTER, ParticleTypes.FLAME, 0.0),
		visual("sunder_wave", ParticleTypes.CRIT, ParticleTypes.SMOKE, 0.0),
		visual("bloodlust_banner", ParticleTypes.ANGRY_VILLAGER, ParticleTypes.FLAME, 0.0),
		visual("juggernaut_charge", ParticleTypes.CLOUD, ParticleTypes.CRIT, 0.0),
		visual("iron_tempest", ParticleTypes.SWEEP_ATTACK, ParticleTypes.CLOUD, 0.0),
		visual("executioners_verdict", ParticleTypes.DAMAGE_INDICATOR, ParticleTypes.CRIT, 0.0),
		visual("seismic_roar", ParticleTypes.SONIC_BOOM, ParticleTypes.POOF, 0.0),
		visual("colossus_guard", ParticleTypes.ENCHANTED_HIT, ParticleTypes.WAX_ON, 0.0),
		visual("ruinous_tremor", ParticleTypes.EXPLOSION, ParticleTypes.SMOKE, 0.0),
		visual("warlords_wrath", ParticleTypes.FLAME, ParticleTypes.ANGRY_VILLAGER, 0.0),
		// 12 Deadeye Tier-2 Skills
		visual("starfall_barrage", ParticleTypes.END_ROD, ParticleTypes.CRIT, 0.0),
		visual("phantom_snipe", ParticleTypes.SOUL_FIRE_FLAME, ParticleTypes.CRIT, 0.0),
		visual("gale_dash", ParticleTypes.GUST, ParticleTypes.CLOUD, 0.0),
		visual("ricochet_shot", ParticleTypes.ELECTRIC_SPARK, ParticleTypes.CRIT, 0.0),
		visual("frostfang_trap", ParticleTypes.SNOWFLAKE, ParticleTypes.ITEM_SNOWBALL, 0.0),
		visual("tempest_fan", ParticleTypes.SMALL_GUST, ParticleTypes.CRIT, 0.0),
		visual("deadeye_mark", ParticleTypes.GLOW, ParticleTypes.CRIT, 0.0),
		visual("skyward_vault", ParticleTypes.GUST_EMITTER_SMALL, ParticleTypes.CLOUD, 0.0),
		visual("venomous_rain", ParticleTypes.SNEEZE, ParticleTypes.ITEM_SLIME, 0.0),
		visual("astral_hawk", ParticleTypes.END_ROD, ParticleTypes.GLOW, 0.0),
		visual("piercing_gale", ParticleTypes.GUST, ParticleTypes.ELECTRIC_SPARK, 0.0),
		visual("deadeye_focus", ParticleTypes.ENCHANT, ParticleTypes.GLOW, 0.0),
		// 12 Archmage Tier-2 Spells
		visual("astral_singularity", ParticleTypes.REVERSE_PORTAL, ParticleTypes.END_ROD, 0.0),
		visual("prismatic_ray", ParticleTypes.END_ROD, ParticleTypes.ENCHANT, 0.0),
		visual("chrono_stasis", ParticleTypes.END_ROD, ParticleTypes.GLOW, 0.0),
		visual("meteor_cataclysm", ParticleTypes.EXPLOSION_EMITTER, ParticleTypes.FLAME, 0.0),
		visual("arcane_nova", ParticleTypes.WITCH, ParticleTypes.END_ROD, 0.0),
		visual("mirror_mirage", ParticleTypes.CLOUD, ParticleTypes.ENCHANT, 0.0),
		visual("void_chains", ParticleTypes.REVERSE_PORTAL, ParticleTypes.SQUID_INK, 0.0),
		visual("starlight_conduit", ParticleTypes.END_ROD, ParticleTypes.HAPPY_VILLAGER, 0.0),
		visual("dimensional_rift", ParticleTypes.PORTAL, ParticleTypes.REVERSE_PORTAL, 0.0),
		visual("frostbite_domain", ParticleTypes.SNOWFLAKE, ParticleTypes.WHITE_SMOKE, 0.0),
		visual("aether_overload", ParticleTypes.ELECTRIC_SPARK, ParticleTypes.END_ROD, 0.0),
		visual("supernova_collapse", ParticleTypes.FLAME, ParticleTypes.END_ROD, 0.0),
		// 12 Seraph Tier-2 Spells
		visual("judgment_pillar", ParticleTypes.END_ROD, ParticleTypes.FLAME, 0.0),
		visual("resurrection_vow", ParticleTypes.TOTEM_OF_UNDYING, ParticleTypes.END_ROD, 0.0),
		visual("radiant_choir", ParticleTypes.HEART, ParticleTypes.END_ROD, 0.0),
		visual("seraphic_wings", ParticleTypes.END_ROD, ParticleTypes.CLOUD, 0.0),
		visual("holy_lance", ParticleTypes.END_ROD, ParticleTypes.ELECTRIC_SPARK, 0.0),
		visual("sanctified_ward", ParticleTypes.TOTEM_OF_UNDYING, ParticleTypes.GLOW, 0.0),
		visual("purging_flame", ParticleTypes.FLAME, ParticleTypes.END_ROD, 0.0),
		visual("halo_of_retribution", ParticleTypes.GLOW, ParticleTypes.ELECTRIC_SPARK, 0.0),
		visual("celestial_bell", ParticleTypes.NOTE, ParticleTypes.END_ROD, 0.0),
		visual("divine_tether", ParticleTypes.HEART, ParticleTypes.GLOW, 0.0),
		visual("dawnbreaker", ParticleTypes.FLAME, ParticleTypes.TOTEM_OF_UNDYING, 0.0),
		visual("apotheosis", ParticleTypes.TOTEM_OF_UNDYING, ParticleTypes.HEART, 0.0)
	);
	private static final Map<Identifier, Integer> HELD_ICON_COLORS = Map.ofEntries(
		heldColor("spark_shot", 0xF5D35E),
		heldColor("frostbind", 0x74D7FF),
		heldColor("gale_step", 0xB8E8FF),
		heldColor("mending_word", 0xFF9FD5),
		heldColor("stoneguard", 0x9A704A),
		heldColor("briar_snare", 0x62C96B),
		heldColor("tidal_push", 0x4BACE2),
		heldColor("owls_gaze", 0xB88CFF),
		heldColor("slimebound", 0x88D64B),
		heldColor("riftwalk", 0x7A4BA5),
		heldColor("phoenix_mantle", 0xFF6A3D),
		heldColor("life_bloom", 0xFF9FD5),
		heldColor("aegis_of_the_deep", 0x6ABCCB),
		heldColor("wither_seal", 0xA16B8F),
		heldColor("ice_lance", 0x74D7FF),
		heldColor("soul_siphon", 0x7B8CDB),
		heldColor("venom_dart", 0xA0D84B),
		heldColor("blinding_flash", 0xF2F2B2),
		heldColor("ember_brand", 0xFF6A3D),
		heldColor("quicksilver", 0xC2C9D8),
		heldColor("tide_lungs", 0x4BACE2),
		heldColor("berserk", 0xFF6A3D),
		heldColor("haste_rune", 0xB88CFF),
		heldColor("shadow_veil", 0x8062D6),
		heldColor("summon_skeleton", 0xA9BED8),
		heldColor("memorize", 0x9B7FE0),
		heldColor("soul_vulcan", 0x39C6D6),
		heldColor("spell_writer", 0x2F9B6A),
		heldColor("cleave", 0xB33A3A),
		heldColor("shield_bash", 0x8C8C99),
		heldColor("execute", 0x8E1F1F),
		heldColor("counter_stance", 0xA8B4C8),
		heldColor("iron_skin", 0xBBBFC9),
		heldColor("multishot", 0x3E8E41),
		heldColor("hunters_mark", 0xE0303A),
		heldColor("eagle_eye", 0x6FB34A),
		heldColor("elemental_quiver", 0xC8A24B),
		heldColor("holy_light", 0xFFF1B8),
		heldColor("prayer_of_mending", 0xFFD166),
		heldColor("renew", 0xB8E986),
		heldColor("divine_shield", 0xF2C94C),
		heldColor("holy_arms", 0xFFE08A),
		heldColor("blessing_of_fortitude", 0xFFF4C2),
		heldColor("smite", 0xF7D046),
		heldColor("resurrection_ward", 0xF2E2A8),
		heldColor("guardian_angel", 0xFFF4C2),
		heldColor("unbroken_vow", 0xC8D2DE),
		heldColor("steadfast_prayer", 0xF0E6B8),
		heldColor("arrow_crafting", 0xCB9A14),
		heldColor("vultures_eye", 0x9F7A2E),
		heldColor("summon_wolf", 0x8A6A55),
		heldColor("piercing_shot", 0x3E8E41),
		heldColor("rapid_fire", 0x3E8E41),
		heldColor("ankle_snare", 0x3E8E41),
		heldColor("arrow_repel", 0x3E8E41),
		heldColor("snare_trap", 0x3E8E41),
		heldColor("aimed_bolt", 0x8E6BC8),
		heldColor("triangle_shot", 0x3E8E41),
		heldColor("disengage", 0x7FE8C0)
	);

	static void register() {
		ServerTickEvents.END_SERVER_TICK.register(SpellVisuals::tick);
		ServerLifecycleEvents.SERVER_STOPPING.register(SpellVisuals::clearAnimations);
	}

	private SpellVisuals() {
	}

	public static void setRecorder(final Recorder newRecorder) {
		recorder = newRecorder == null ? SILENT : newRecorder;
	}

	public static void setSoundRecorder(final SoundRecorder newRecorder) {
		soundRecorder = newRecorder == null ? SILENT_SOUND : newRecorder;
	}

	/** Sends a bounded burst of one particle to the players near it, and records it. */
	static void particle(
		final ServerLevel level, final ServerPlayer caster, final Identifier spell, final ParticleOptions particle,
		final Vec3 at, final int count, final double spread, final double speed
	) {
		Emitted emitted = emit(level, caster, particle, at, count, spread, speed);
		recorder.played(caster.getUUID(), spell, particle, at, emitted.particles(), emitted.casterSaw());
	}

	/** Plays one sound where a spell lands, and records it. */
	static void sound(
		final ServerLevel level, final ServerPlayer caster, final Identifier spell, final SoundEvent sound,
		final Vec3 at, final float volume, final float pitch
	) {
		level.playSound(null, at.x, at.y, at.z, sound, SoundSource.PLAYERS, volume, pitch);
		soundRecorder.played(caster.getUUID(), spell, sound, at);
	}

	public static Visual visual(final Identifier spell) {
		return VISUALS.get(spell);
	}

	static int heldIconColor(final Identifier spell) {
		Visual visual = VISUALS.get(spell);
		if (visual == null) {
			throw new IllegalArgumentException("Unknown spell visual: " + spell);
		}
		Integer areaColor = visual.elementColor();
		Integer color = areaColor != null ? areaColor : HELD_ICON_COLORS.get(spell);
		if (color == null) {
			for (SpellDefinition def : SpellbookCatalog.DEFINITIONS) {
				if (def.id().equals(spell)) {
					return def.tintRgb();
				}
			}
			return 0xD8C8FF;
		}
		return color;
	}

	static java.util.Set<Identifier> areaSpells() {
		return VISUALS.entrySet().stream()
			.filter(entry -> entry.getValue().ringRadius() > 0.0)
			.map(Map.Entry::getKey)
			.collect(java.util.stream.Collectors.toUnmodifiableSet());
	}

	/** Plays a cast that already succeeded; departure is where the caster stood before the spell applied. */
	static void play(
		final ServerPlayer caster, final SpellDefinition definition, final Mob target, final Vec3 point,
		final Vec3 departure, final SpellModifiers.CastModifiers modifiers
	) {
		Visual visual = VISUALS.get(definition.id());
		if (visual == null) {
			return;
		}

		ServerLevel level = caster.level();
		Identifier spell = definition.id();
		double radius = visual.ringRadius() * modifiers.radiusMultiplier();
		int circleColor = radius > 0.0 ? visual.elementColor() : definition.tintRgb();
		Vec3 animationCenter = departure;
		switch (definition.targetMode()) {
			case HOSTILE -> {
				Vec3 center = target != null ? target.getBoundingBox().getCenter() : point;
				if (center == null) {
					break;
				}
				double width = target != null ? target.getBbWidth() : 0.8;
				Vec3 groundPos = target != null ? target.position() : point;
				beam(level, caster, spell, visual.primary(), caster.getEyePosition(), center);
				burst(level, caster, spell, visual.primary(), center, width);
				burst(level, caster, spell, visual.secondary(), center, width);
				flyBolt(level, caster, spell, center, modifiers);
				if (radius > 0.0) {
					animationCenter = groundPos;
					magicCircle(level, caster, spell, circleColor, animationCenter, radius, modifiers);
				} else {
					animationCenter = center;
				}
			}
			case SELF -> {
				animationCenter = departure;
				if (radius > 0.0) {
					magicCircle(level, caster, spell, circleColor, departure, radius, modifiers);
					burst(level, caster, spell, visual.primary(), departure.add(0.0, 0.2, 0.0), 0.4);
					burst(level, caster, spell, visual.secondary(), departure.add(0.0, 1.0, 0.0), radius);
				} else {
					spiral(level, caster, spell, visual.primary(), departure);
					burst(level, caster, spell, visual.secondary(), departure.add(0.0, 1.0, 0.0), 0.6);
				}
			}
			case BLOCK -> {
				animationCenter = point;
				if (radius > 0.0) {
					magicCircle(level, caster, spell, circleColor, point, radius, modifiers);
				}
				burst(level, caster, spell, visual.primary(), point, 0.5);
				burst(level, caster, spell, visual.secondary(), point.add(0.0, 0.5, 0.0), Math.max(0.5, radius / 2.0));
			}
			case SAFE_TELEPORT -> {
				animationCenter = point;
				spiral(level, caster, spell, visual.primary(), departure);
				spiral(level, caster, spell, visual.primary(), point);
				burst(level, caster, spell, visual.secondary(), point.add(0.0, 1.0, 0.0), 0.6);
			}
			case ALLY -> {
				LivingEntity ally = CastContext.ally();
				Vec3 allyPos = ally != null ? ally.position() : departure;
				Vec3 allyCenter = ally != null ? ally.getBoundingBox().getCenter() : departure.add(0.0, 1.0, 0.0);
				int allyColor = heldIconColor(spell);
				int anchorId = ally != null ? ally.getId() : MagicCirclePayload.NO_ANCHOR;
				animationCenter = allyPos;
				switch (spell.getPath()) {
					case "holy_light" -> {
						SpellEffectPayload.sendToNearby(
							level, SpellEffectPayload.KIND_PILLAR, "holy_light", allyPos, allyPos.add(0.0, 4.5, 0.0),
							1.4F, allyColor, 16, level.getRandom().nextInt()
						);
						SpellEffectPayload.sendToNearby(
							level, SpellEffectPayload.KIND_FLARE, "holy_light", allyCenter, allyCenter,
							1.2F, PALETTE_IVORY, 12, level.getRandom().nextInt()
						);
					}
					case "prayer_of_mending" -> {
						SpellEffectPayload.sendToNearby(
							level, SpellEffectPayload.KIND_CHAIN, "prayer_of_mending", caster.getEyePosition(), allyCenter,
							0.35F, allyColor, 14, level.getRandom().nextInt()
						);
						SpellEffectPayload.sendToNearby(
							level, SpellEffectPayload.KIND_FLARE, "prayer_of_mending", allyCenter, allyCenter,
							1.1F, PALETTE_GOLD, 12, level.getRandom().nextInt()
						);
					}
					case "renew" -> {
						SpellEffectPayload.sendToNearby(
							level, SpellEffectPayload.KIND_FLARE, "renew", allyCenter, allyCenter,
							1.1F, allyColor, 14, level.getRandom().nextInt()
						);
						MagicCirclePayload.sendToNearby(
							level, "sanctuary", allyPos, 1.6F, allyColor, 40, anchorId
						);
					}
					case "divine_shield", "resurrection_ward" -> {
						SpellEffectPayload.sendToNearby(
							level, SpellEffectPayload.KIND_PILLAR, spell.getPath(), allyPos, allyPos.add(0.0, 3.8, 0.0),
							1.5F, allyColor, 18, level.getRandom().nextInt()
						);
						MagicCirclePayload.sendToNearby(
							level, "ward", allyPos, 1.8F, allyColor, 45, anchorId
						);
					}
					case "guardian_angel" -> {
						SpellEffectPayload.sendToNearby(
							level, SpellEffectPayload.KIND_CHAIN, "guardian_angel", caster.getEyePosition(), allyCenter,
							0.4F, PALETTE_IVORY, 16, level.getRandom().nextInt()
						);
						MagicCirclePayload.sendToNearby(
							level, "sanctuary", allyPos, 2.0F, allyColor, 50, anchorId
						);
					}
					default -> SpellEffectPayload.sendToNearby(
						level, SpellEffectPayload.KIND_FLARE, spell.getPath(), allyCenter, allyCenter,
						1.0F, allyColor, 12, level.getRandom().nextInt()
					);
				}
			}
		}
		if (definition.school() == School.ARCHER) {
			ArcherVisuals.cast(level, caster, spell, departure, animationCenter);
		}
		playSignature(level, caster, spell, target, point, departure, radius, modifiers);
		accent(level, caster, spell, visual, animationCenter, departure, 0);
		scheduleAnimations(level, caster, spell, visual, circleColor, animationCenter, radius);
	}

	// Flashy per-spell signature VFX using lag-safe geometry helpers in the 1 + 4 Hybrid palette.
	private static void playSignature(
		final ServerLevel level, final ServerPlayer caster, final Identifier spell, final Mob target,
		final Vec3 point, final Vec3 departure, final double radius, final SpellModifiers.CastModifiers modifiers
	) {
		Vec3 eye = caster.getEyePosition();
		Vec3 targetCenter = target != null ? target.getBoundingBox().getCenter() : point;
		switch (spell.getPath()) {
			case "ice_lance" -> {
				if (targetCenter != null) {
					Vec3 dir = targetCenter.subtract(eye);
					Vec3 end = dir.lengthSqr() > 1.0E-6
						? eye.add(dir.normalize().scale(MoreSpells.ICE_LANCE_RANGE * modifiers.radiusMultiplier()))
						: targetCenter;
					helixBeam(level, caster, eye, end, ParticleTypes.END_ROD, 0x74D7FF, 0.24, 3.0, 24);
					crystallineImpactRays(level, caster, targetCenter, 6, 0x74D7FF);
				}
			}
			case "spark_shot" -> {
				if (targetCenter != null) {
					jaggedForkBeam(level, caster, eye, targetCenter, PALETTE_IVORY, 0xF5D35E, 2, level.getRandom());
					emit(level, caster, ParticleTypes.ELECTRIC_SPARK, targetCenter, 10, 0.25, 0.08);
				}
			}
			case "venom_dart" -> {
				if (targetCenter != null) {
					twinRibbonBeam(level, caster, eye, targetCenter, 0xA0D84B, PALETTE_VIOLET, 0.32, 0.05, 2.5, 20);
				}
			}
			case "soul_siphon" -> {
				if (targetCenter != null) {
					tetherPulses(level, caster, targetCenter, caster.position().add(0.0, 1.1, 0.0), 0x46E4C0, PALETTE_IVORY, 3);
				}
			}
			case "ember_brand" -> {
				if (targetCenter != null) {
					Vec3 emberBase = target != null ? target.position() : targetCenter;
					helixBeam(level, caster, eye, targetCenter, ParticleTypes.SMALL_FLAME, 0xFF6A3D, 0.20, 2.0, 18);
					orbitalRing(level, caster, emberBase, 0.85, 0.18, 0xFF6A3D, 12, 0.0, ParticleTypes.FLAME);
					orbitalRing(level, caster, emberBase, 0.55, 0.22, PALETTE_GOLD, 8, Math.PI / 4.0, null);
				}
			}
			case "static_lash" -> {
				if (targetCenter != null) {
					jaggedForkBeam(level, caster, eye, targetCenter, PALETTE_IVORY, PALETTE_VIOLET, 1, level.getRandom());
				}
			}
			case "chainstorm" -> {
				if (point != null) {
					double r = Math.max(1.5, radius);
					orbitalRing(level, caster, point, r, 0.22, PALETTE_GOLD, 16, 0.0, ParticleTypes.END_ROD);
					Vec3 sky = point.add(0.0, 6.0, 0.0);
					jaggedForkBeam(level, caster, sky, point, PALETTE_IVORY, PALETTE_GOLD, 2, level.getRandom());
				}
			}
			case "void_well" -> {
				if (point != null) {
					double r = Math.max(1.5, radius);
					orbitalRing(level, caster, point, r, 0.25, PALETTE_VIOLET, 16, 0.0, ParticleTypes.REVERSE_PORTAL);
					orbitalRing(level, caster, point, r * 0.55, 0.45, 0x7A4BA5, 12, -Math.PI / 3.0, null);
					emit(level, caster, ParticleTypes.REVERSE_PORTAL, point.add(0.0, 0.4, 0.0), 12, 0.4, 0.04);
					SpellEffectPayload.sendToNearby(
						level, SpellEffectPayload.KIND_PILLAR, "void_well", point, point.add(0.0, r * 2.2, 0.0),
						(float) r, 0x7A4BA5, 16, level.getRandom().nextInt()
					);
					SpellEffectPayload.sendToNearby(
						level, SpellEffectPayload.KIND_SHOCKWAVE, "void_well", point, point,
						(float) r, PALETTE_VIOLET, 16, level.getRandom().nextInt()
					);
				}
			}
			case "dragonfall" -> {
				if (point != null) {
					double r = Math.max(1.5, radius);
					orbitalRing(level, caster, point, r, 0.16, 0xD93829, 16, 0.0, ParticleTypes.FLAME);
					helixBeam(level, caster, point.add(0.0, 9.0, 0.0), point.add(0.0, 0.4, 0.0),
						ParticleTypes.FLAME, 0xD93829, 0.35, 2.0, 16);
				}
			}
			case "earthspike" -> {
				if (point != null) {
					double r = Math.max(1.5, radius);
					groundFractures(level, caster, point, r, 6, 0xC88A3B,
						new BlockParticleOption(ParticleTypes.BLOCK, Blocks.STONE.defaultBlockState()));
					SpellEffectPayload.sendToNearby(
						level, SpellEffectPayload.KIND_PILLAR, "earthspike", point, point.add(0.0, r * 2.5, 0.0),
						(float) r, 0xC88A3B, 14, level.getRandom().nextInt()
					);
					SpellEffectPayload.sendToNearby(
						level, SpellEffectPayload.KIND_SHOCKWAVE, "earthspike", point, point,
						(float) r, 0x9A704A, 14, level.getRandom().nextInt()
					);
				}
			}
			case "plague_cloud" -> {
				if (point != null) {
					double r = Math.max(1.5, radius);
					DustParticleOptions green = new DustParticleOptions(0x78C846, 1.0F);
					for (int i = 0; i < 16; i++) {
						if (i % 4 == 3) {
							continue; // broken alchemical seal
						}
						double angle = 2.0 * Math.PI * i / 16.0;
						Vec3 at = point.add(Math.cos(angle) * r, 0.16, Math.sin(angle) * r);
						emit(level, caster, green, at, 1, 0.0, 0.0);
					}
					orbitalRing(level, caster, point, r * 0.65, 0.6, PALETTE_VIOLET, 8, 0.0, ParticleTypes.WITCH);
					emit(level, caster, ParticleTypes.SPORE_BLOSSOM_AIR, point.add(0.0, 0.8, 0.0), 10, r * 0.45, 0.02);
					SpellEffectPayload.sendToNearby(
						level, SpellEffectPayload.KIND_PILLAR, "plague_cloud", point, point.add(0.0, r * 2.0, 0.0),
						(float) r, 0x78C846, 16, level.getRandom().nextInt()
					);
					SpellEffectPayload.sendToNearby(
						level, SpellEffectPayload.KIND_SHOCKWAVE, "plague_cloud", point, point,
						(float) r, 0xA0D84B, 16, level.getRandom().nextInt()
					);
				}
			}
			case "frost_nova" -> {
				double r = Math.max(1.5, radius);
				groundFractures(level, caster, departure, r, 6, 0x74D7FF, ParticleTypes.SNOWFLAKE);
				orbitalRing(level, caster, departure, r, 0.25, PALETTE_IVORY, 18, 0.0, ParticleTypes.SNOWFLAKE);
				SpellEffectPayload.sendToNearby(
					level, SpellEffectPayload.KIND_SHOCKWAVE, "frost_nova", departure, departure,
					(float) r, 0x74D7FF, 14, level.getRandom().nextInt()
				);
			}
			case "flame_ring" -> {
				double r = Math.max(1.5, radius);
				for (int i = 0; i < 8; i++) {
					double angle = 2.0 * Math.PI * i / 8.0;
					Vec3 base = departure.add(Math.cos(angle) * r * 0.85, 0.25, Math.sin(angle) * r * 0.85);
					Vec3 tip = departure.add(Math.cos(angle + 0.18) * r * 1.12, 0.85, Math.sin(angle + 0.18) * r * 1.12);
					emit(level, caster, new DustParticleOptions(0xFF6A3D, 1.1F), base, 1, 0.0, 0.0);
					emit(level, caster, new DustParticleOptions(PALETTE_GOLD, 0.9F), tip, 1, 0.0, 0.0);
					emit(level, caster, ParticleTypes.FLAME, base.lerp(tip, 0.5), 1, 0.05, 0.02);
				}
				SpellEffectPayload.sendToNearby(
					level, SpellEffectPayload.KIND_SHOCKWAVE, "flame_ring", departure, departure,
					(float) r, 0xFF6A3D, 14, level.getRandom().nextInt()
				);
			}
			case "gravity" -> {
				double r = Math.max(1.5, radius);
				orbitalRing(level, caster, departure, r, 2.2, PALETTE_VIOLET, 14, 0.0, null);
				orbitalRing(level, caster, departure, r * 0.8, 1.2, 0x7A4BA5, 12, 0.5, null);
				orbitalRing(level, caster, departure, r * 0.6, 0.3, PALETTE_GOLD, 10, 1.0, ParticleTypes.REVERSE_PORTAL);
				SpellEffectPayload.sendToNearby(
					level, SpellEffectPayload.KIND_SHOCKWAVE, "gravity", departure, departure,
					(float) r, 0x7A4BA5, 16, level.getRandom().nextInt()
				);
			}
			case "wardens_roar" -> {
				double r = Math.max(1.5, radius);
				orbitalRing(level, caster, departure, r * 0.4, 0.6, 0x46E4C0, 10, 0.0, null);
				orbitalRing(level, caster, departure, r * 0.72, 0.8, 0x46E4C0, 14, 0.2, null);
				orbitalRing(level, caster, departure, r, 1.0, PALETTE_IVORY, 16, 0.4, ParticleTypes.SCULK_SOUL);
				emit(level, caster, ParticleTypes.SONIC_BOOM, departure.add(0.0, 1.0, 0.0), 1, 0.0, 0.0);
				SpellEffectPayload.sendToNearby(
					level, SpellEffectPayload.KIND_SHOCKWAVE, "wardens_roar", departure, departure,
					(float) r, 0x46E4C0, 14, level.getRandom().nextInt()
				);
			}
			// Fighter skills
			case "cleave" -> {
				Vec3 hit = targetCenter != null ? targetCenter : departure.add(caster.getLookAngle().scale(2.2)).add(0.0, 1.0, 0.0);
				SpellEffectPayload.sendToNearby(
					level, (byte) 6, "cleave", departure.add(0.0, 1.0, 0.0), hit,
					2.4F, 0xB33A3A, 10, level.getRandom().nextInt()
				);
				SpellEffectPayload.sendToNearby(
					level, SpellEffectPayload.KIND_SHOCKWAVE, "cleave", hit, hit,
					2.4F, 0xB33A3A, 12, level.getRandom().nextInt()
				);
				SpellEffectPayload.sendToNearby(
					level, SpellEffectPayload.KIND_FLARE, "cleave", hit, hit,
					1.3F, 0xB33A3A, 10, level.getRandom().nextInt()
				);
			}
			case "leap_slam" -> {
				Vec3 land = point != null ? point : departure;
				float r = (float) Math.max(2.0, radius);
				SpellEffectPayload.sendToNearby(
					level, SpellEffectPayload.KIND_PILLAR, "leap_slam", land, land.add(0.0, r * 1.8, 0.0),
					r, 0xB33A3A, 14, level.getRandom().nextInt()
				);
				SpellEffectPayload.sendToNearby(
					level, SpellEffectPayload.KIND_SHOCKWAVE, "leap_slam", land, land,
					r, 0xB33A3A, 14, level.getRandom().nextInt()
				);
			}
			case "whirlwind" -> {
				float r = (float) Math.max(2.0, radius);
				Vec3 spinCenter = departure.add(0.0, 1.0, 0.0);
				SpellEffectPayload.sendToNearby(
					level, (byte) 6, "whirlwind", spinCenter, spinCenter.add(caster.getLookAngle().scale(2.0)),
					r, PALETTE_GOLD, 12, level.getRandom().nextInt()
				);
				SpellEffectPayload.sendToNearby(
					level, SpellEffectPayload.KIND_SHOCKWAVE, "whirlwind", departure, departure,
					r, PALETTE_GOLD, 14, level.getRandom().nextInt()
				);
			}
			case "execute" -> {
				Vec3 base = target != null ? target.position() : departure.add(caster.getLookAngle().scale(2.0));
				Vec3 hit = targetCenter != null ? targetCenter : base.add(0.0, 1.0, 0.0);
				SpellEffectPayload.sendToNearby(
					level, SpellEffectPayload.KIND_PILLAR, "execute", base, base.add(0.0, 4.0, 0.0),
					1.4F, 0x8E1F1F, 14, level.getRandom().nextInt()
				);
				SpellEffectPayload.sendToNearby(
					level, SpellEffectPayload.KIND_FLARE, "execute", hit, hit,
					1.4F, 0xB33A3A, 12, level.getRandom().nextInt()
				);
			}
			case "earthsplitter" -> {
				Vec3 end = point != null ? point : departure.add(caster.getLookAngle().scale(6.0));
				float r = (float) Math.max(1.8, radius);
				SpellEffectPayload.sendToNearby(
					level, SpellEffectPayload.KIND_BEAM, "earthsplitter", departure.add(0.0, 0.4, 0.0), end.add(0.0, 0.4, 0.0),
					1.1F, 0xC88A3B, 14, level.getRandom().nextInt()
				);
				SpellEffectPayload.sendToNearby(
					level, SpellEffectPayload.KIND_PILLAR, "earthsplitter", end, end.add(0.0, r * 2.2, 0.0),
					r, 0xC88A3B, 14, level.getRandom().nextInt()
				);
			}
			case "war_cry" -> SpellEffectPayload.sendToNearby(
				level, SpellEffectPayload.KIND_SHOCKWAVE, "war_cry", departure, departure,
				(float) Math.max(2.5, radius), PALETTE_GOLD, 16, level.getRandom().nextInt()
			);
			case "shield_bash", "counter_stance", "iron_skin" -> {
				Vec3 center = targetCenter != null ? targetCenter : departure.add(0.0, 1.0, 0.0);
				SpellEffectPayload.sendToNearby(
					level, SpellEffectPayload.KIND_FLARE, spell.getPath(), center, center,
					1.2F, PALETTE_GOLD, 12, level.getRandom().nextInt()
				);
				MagicCirclePayload.sendToNearby(
					level, "ward", departure, 1.8F, PALETTE_GOLD, 35, caster.getId()
				);
			}
			case "charge" -> {
				Vec3 start = departure.add(0.0, 0.9, 0.0);
				Vec3 end = caster.position().distanceToSqr(departure) > 0.25
					? caster.position().add(0.0, 0.9, 0.0)
					: start.add(caster.getLookAngle().scale(4.0));
				SpellEffectPayload.sendToNearby(
					level, SpellEffectPayload.KIND_BEAM, "charge", start, end,
					1.0F, 0xB33A3A, 12, level.getRandom().nextInt()
				);
				SpellEffectPayload.sendToNearby(
					level, SpellEffectPayload.KIND_SHOCKWAVE, "charge", caster.position(), caster.position(),
					(float) Math.max(1.8, radius), 0xB33A3A, 12, level.getRandom().nextInt()
				);
			}
			// Archer skills
			case "piercing_shot" -> {
				Vec3 end = targetCenter != null ? targetCenter : eye.add(caster.getLookAngle().scale(24.0));
				SpellEffectPayload.sendToNearby(
					level, SpellEffectPayload.KIND_BEAM, "piercing_shot", eye, end,
					0.95F, PALETTE_IVORY, 12, level.getRandom().nextInt()
				);
				SpellEffectPayload.sendToNearby(
					level, SpellEffectPayload.KIND_FLARE, "piercing_shot", end, end,
					1.1F, PALETTE_IVORY, 10, level.getRandom().nextInt()
				);
			}
			case "arrow_rain" -> {
				Vec3 focus = point != null ? point : departure.add(caster.getLookAngle().scale(6.0));
				float r = (float) Math.max(2.5, radius);
				SpellEffectPayload.sendToNearby(
					level, SpellEffectPayload.KIND_PILLAR, "arrow_rain", focus, focus.add(0.0, 5.0, 0.0),
					r, PALETTE_GOLD, 16, level.getRandom().nextInt()
				);
				SpellEffectPayload.sendToNearby(
					level, SpellEffectPayload.KIND_SHOCKWAVE, "arrow_rain", focus, focus,
					r, PALETTE_GOLD, 14, level.getRandom().nextInt()
				);
			}
			case "rapid_fire" -> {
				Vec3 end = targetCenter != null ? targetCenter : eye.add(caster.getLookAngle().scale(16.0));
				Vec3 look = caster.getLookAngle();
				Vec3 side = new Vec3(-look.z, 0.0, look.x);
				side = side.lengthSqr() < 1.0E-6 ? new Vec3(0.2, 0.0, 0.0) : side.normalize().scale(0.2);
				SpellEffectPayload.sendToNearby(
					level, SpellEffectPayload.KIND_BEAM, "rapid_fire", eye.add(side), end.add(side),
					0.55F, 0x3E8E41, 10, level.getRandom().nextInt()
				);
				SpellEffectPayload.sendToNearby(
					level, SpellEffectPayload.KIND_BEAM, "rapid_fire", eye.subtract(side), end.subtract(side),
					0.55F, PALETTE_GOLD, 10, level.getRandom().nextInt()
				);
			}
			case "arrow_repel" -> {
				Vec3 hit = targetCenter != null ? targetCenter : departure.add(caster.getLookAngle().scale(3.0)).add(0.0, 1.0, 0.0);
				SpellEffectPayload.sendToNearby(
					level, SpellEffectPayload.KIND_SHOCKWAVE, "arrow_repel", hit, hit,
					2.4F, 0xB8E8FF, 12, level.getRandom().nextInt()
				);
			}
			case "explosive_arrow" -> {
				Vec3 hit = point != null ? point : (targetCenter != null ? targetCenter : departure);
				float r = (float) Math.max(2.0, radius);
				SpellEffectPayload.sendToNearby(
					level, SpellEffectPayload.KIND_FLARE, "explosive_arrow", hit, hit,
					1.4F, 0xFF6A3D, 12, level.getRandom().nextInt()
				);
				SpellEffectPayload.sendToNearby(
					level, SpellEffectPayload.KIND_SHOCKWAVE, "explosive_arrow", hit, hit,
					r, 0xFF6A3D, 14, level.getRandom().nextInt()
				);
			}
			case "ankle_snare" -> {
				Vec3 trapAt = point != null ? point : departure;
				MagicCirclePayload.sendToNearby(
					level, "plague", trapAt, 1.6F, 0x3E8E41, 600, MagicCirclePayload.NO_ANCHOR
				);
			}
			case "multishot" -> {
				Vec3 anchor = point != null ? point : (targetCenter != null ? targetCenter : eye.add(caster.getLookAngle().scale(12.0)));
				SpellEffectPayload.sendToNearby(
					level, SpellEffectPayload.KIND_BEAM, "multishot", eye, anchor,
					0.45F, 0x3E8E41, 12, level.getRandom().nextInt()
				);
			}
			// Priest non-ally skills
			case "smite" -> {
				Vec3 base = target != null ? target.position() : departure.add(caster.getLookAngle().scale(4.0));
				Vec3 hit = targetCenter != null ? targetCenter : base.add(0.0, 1.0, 0.0);
				SpellEffectPayload.sendToNearby(
					level, SpellEffectPayload.KIND_PILLAR, "smite", base, base.add(0.0, 5.5, 0.0),
					1.5F, 0xF7D046, 16, level.getRandom().nextInt()
				);
				SpellEffectPayload.sendToNearby(
					level, SpellEffectPayload.KIND_FLARE, "smite", hit, hit,
					1.3F, PALETTE_IVORY, 12, level.getRandom().nextInt()
				);
			}
			case "consecrate" -> {
				Vec3 center = point != null ? point : departure;
				float r = (float) Math.max(2.0, radius);
				SpellEffectPayload.sendToNearby(
					level, SpellEffectPayload.KIND_PILLAR, "consecrate", center, center.add(0.0, 4.0, 0.0),
					r, 0xFFE08A, 18, level.getRandom().nextInt()
				);
				MagicCirclePayload.sendToNearby(
					level, "sanctuary", center, r, 0xFFE08A, SpellNumbers.CONSECRATE.durationTicks(modifiers),
					modifiers.awakened() ? caster.getId() : MagicCirclePayload.NO_ANCHOR
				);
			}
			case "holy_arms", "blessing_of_fortitude" -> {
				int color = heldIconColor(spell);
				SpellEffectPayload.sendToNearby(
					level, SpellEffectPayload.KIND_SHOCKWAVE, spell.getPath(), departure, departure,
					2.6F, color, 14, level.getRandom().nextInt()
				);
				MagicCirclePayload.sendToNearby(
					level, "sanctuary", departure, 2.2F, color, 40, caster.getId()
				);
			}
			// Remaining Mage spells
			case "time_lock" -> {
				Vec3 center = point != null ? point : departure;
				SpellEffectPayload.sendToNearby(
					level, SpellEffectPayload.KIND_SHOCKWAVE, "time_lock", center, center,
					(float) Math.max(1.8, radius), 0xD16DE6, 16, level.getRandom().nextInt()
				);
			}
			case "sapping_hex" -> {
				Vec3 center = point != null ? point : departure;
				SpellEffectPayload.sendToNearby(
					level, SpellEffectPayload.KIND_SHOCKWAVE, "sapping_hex", center, center,
					(float) Math.max(1.8, radius), 0xA0D84B, 14, level.getRandom().nextInt()
				);
			}
			case "riftwalk" -> {
				Vec3 dest = point != null ? point : departure;
				SpellEffectPayload.sendToNearby(
					level, SpellEffectPayload.KIND_PILLAR, "riftwalk", dest, dest.add(0.0, 3.6, 0.0),
					1.4F, 0x7A4BA5, 14, level.getRandom().nextInt()
				);
				SpellEffectPayload.sendToNearby(
					level, SpellEffectPayload.KIND_FLARE, "riftwalk", dest.add(0.0, 1.0, 0.0), dest.add(0.0, 1.0, 0.0),
					1.2F, PALETTE_VIOLET, 12, level.getRandom().nextInt()
				);
			}
			case "gale_step" -> SpellEffectPayload.sendToNearby(
				level, SpellEffectPayload.KIND_SHOCKWAVE, "gale_step", departure, departure,
				2.2F, 0xB8E8FF, 12, level.getRandom().nextInt()
			);
			case "frostbind", "tidal_push", "wither_seal", "blinding_flash", "briar_snare" -> {
				Vec3 end = targetCenter != null ? targetCenter : eye.add(caster.getLookAngle().scale(10.0));
				int color = heldIconColor(spell);
				SpellEffectPayload.sendToNearby(
					level, SpellEffectPayload.KIND_BEAM, spell.getPath(), eye, end,
					0.8F, color, 12, level.getRandom().nextInt()
				);
				byte impactKind = switch (spell.getPath()) {
					case "tidal_push", "blinding_flash" -> SpellEffectPayload.KIND_SHOCKWAVE;
					default -> SpellEffectPayload.KIND_FLARE;
				};
				SpellEffectPayload.sendToNearby(
					level, impactKind, spell.getPath(), end, end,
					impactKind == SpellEffectPayload.KIND_SHOCKWAVE ? 2.2F : 1.2F, color, 12, level.getRandom().nextInt()
				);
				if ("briar_snare".equals(spell.getPath())) {
					Vec3 groundAt = target != null ? target.position() : (point != null ? point : end);
					MagicCirclePayload.sendToNearby(
						level, "briar_snare", groundAt, 1.8F, color,
						SpellNumbers.BRIAR_SNARE.durationTicks(modifiers), MagicCirclePayload.NO_ANCHOR
					);
				}
			}
			default -> {
			}
		}
	}

	/** Straight core with a spiraling dust helix around the ray. */
	static void helixBeam(
		final ServerLevel level, final ServerPlayer caster, final Vec3 from, final Vec3 to,
		final ParticleOptions core, final int helixColor, final double radius, final double turns, final int maxSteps
	) {
		Vec3 line = to.subtract(from);
		double length = line.length();
		if (length < 1.0E-5) {
			return;
		}
		SpellEffectPayload.sendToNearby(
			level, SpellEffectPayload.KIND_BEAM, "helix", from, to,
			(float) Math.max(0.7, radius * 3.5), helixColor, 12, level.getRandom().nextInt()
		);
		Vec3 along = line.scale(1.0 / length);
		Vec3 helper = Math.abs(along.y) > 0.9 ? new Vec3(1.0, 0.0, 0.0) : new Vec3(0.0, 1.0, 0.0);
		Vec3 sideA = along.cross(helper).normalize();
		Vec3 sideB = along.cross(sideA);
		DustParticleOptions dust = new DustParticleOptions(helixColor, 0.95F);
		int steps = Math.min(maxSteps, Math.max(4, (int) Math.ceil(length / BEAM_STEP_BLOCKS)));
		for (int i = 1; i <= steps; i++) {
			double t = (double) i / steps;
			Vec3 base = from.add(line.scale(t));
			if (i % 2 == 0) {
				emit(level, caster, core, base, 1, 0.0, 0.0);
			}
			double angle = 2.0 * Math.PI * turns * t;
			Vec3 helix = base.add(sideA.scale(Math.cos(angle) * radius)).add(sideB.scale(Math.sin(angle) * radius));
			emit(level, caster, dust, helix, 1, 0.0, 0.0);
		}
	}

	/** Two opposite-phase ribbons that converge or expand along a ray. */
	static void twinRibbonBeam(
		final ServerLevel level, final ServerPlayer caster, final Vec3 from, final Vec3 to,
		final int colorA, final int colorB, final double startRadius, final double endRadius,
		final double turns, final int maxSteps
	) {
		Vec3 line = to.subtract(from);
		double length = line.length();
		if (length < 1.0E-5) {
			return;
		}
		SpellEffectPayload.sendToNearby(
			level, SpellEffectPayload.KIND_BEAM, "twin_ribbon", from, to,
			1.0F, colorA, 12, level.getRandom().nextInt()
		);
		Vec3 along = line.scale(1.0 / length);
		Vec3 helper = Math.abs(along.y) > 0.9 ? new Vec3(1.0, 0.0, 0.0) : new Vec3(0.0, 1.0, 0.0);
		Vec3 sideA = along.cross(helper).normalize();
		Vec3 sideB = along.cross(sideA);
		DustParticleOptions dustA = new DustParticleOptions(colorA, 0.95F);
		DustParticleOptions dustB = new DustParticleOptions(colorB, 0.95F);
		int steps = Math.min(maxSteps, Math.max(4, (int) Math.ceil(length / BEAM_STEP_BLOCKS)));
		for (int i = 1; i <= steps; i++) {
			double t = (double) i / steps;
			double r = startRadius + (endRadius - startRadius) * t;
			double angle = 2.0 * Math.PI * turns * t;
			Vec3 base = from.add(line.scale(t));
			Vec3 offset = sideA.scale(Math.cos(angle) * r).add(sideB.scale(Math.sin(angle) * r));
			emit(level, caster, dustA, base.add(offset), 1, 0.0, 0.0);
			emit(level, caster, dustB, base.subtract(offset), 1, 0.0, 0.0);
		}
	}

	/** Jagged electric arc with optional branching side forks. */
	static void jaggedForkBeam(
		final ServerLevel level, final ServerPlayer caster, final Vec3 from, final Vec3 to,
		final int coreColor, final int accentColor, final int forks, final RandomSource random
	) {
		Vec3 line = to.subtract(from);
		double length = line.length();
		if (length < 1.0E-5) {
			return;
		}
		SpellEffectPayload.sendToNearby(
			level, SpellEffectPayload.KIND_CHAIN, "chain", from, to,
			0.35F, accentColor, 10, random.nextInt()
		);
		Vec3 along = line.scale(1.0 / length);
		Vec3 helper = Math.abs(along.y) > 0.9 ? new Vec3(1.0, 0.0, 0.0) : new Vec3(0.0, 1.0, 0.0);
		Vec3 sideA = along.cross(helper).normalize();
		Vec3 sideB = along.cross(sideA);
		DustParticleOptions coreDust = new DustParticleOptions(coreColor, 0.9F);
		DustParticleOptions accentDust = new DustParticleOptions(accentColor, 0.85F);
		int segments = 6;
		Vec3 prev = from;
		for (int i = 1; i <= segments; i++) {
			double t = (double) i / segments;
			Vec3 next = i == segments ? to : from.add(line.scale(t))
				.add(sideA.scale((random.nextDouble() - 0.5) * 0.65))
				.add(sideB.scale((random.nextDouble() - 0.5) * 0.65));
			emit(level, caster, coreDust, prev.lerp(next, 0.5), 1, 0.0, 0.0);
			emit(level, caster, accentDust, next, 1, 0.0, 0.0);
			if (forks > 0 && i >= 2 && i < 2 + forks) {
				Vec3 forkEnd = next.add(along.scale(0.6))
					.add(sideA.scale((random.nextDouble() - 0.5) * 1.1))
					.add(sideB.scale((random.nextDouble() - 0.5) * 1.1));
				emit(level, caster, accentDust, next.lerp(forkEnd, 0.5), 1, 0.0, 0.0);
				emit(level, caster, ParticleTypes.ELECTRIC_SPARK, forkEnd, 1, 0.0, 0.0);
			}
			prev = next;
		}
	}

	/** Tether with luminous pulses flowing from victim to caster. */
	static void tetherPulses(
		final ServerLevel level, final ServerPlayer caster, final Vec3 from, final Vec3 to,
		final int tetherColor, final int pulseColor, final int pulseCount
	) {
		DustParticleOptions tether = new DustParticleOptions(tetherColor, 0.85F);
		DustParticleOptions pulse = new DustParticleOptions(pulseColor, 1.15F);
		int steps = 12;
		for (int i = 1; i < steps; i++) {
			Vec3 at = from.lerp(to, (double) i / steps);
			emit(level, caster, tether, at, 1, 0.0, 0.0);
		}
		for (int p = 1; p <= pulseCount; p++) {
			double t = (double) p / (pulseCount + 1);
			Vec3 at = from.lerp(to, t);
			emit(level, caster, pulse, at, 1, 0.05, 0.0);
			emit(level, caster, ParticleTypes.END_ROD, at, 1, 0.02, 0.01);
		}
	}

	/** Horizontal orbital ring for expanding, contracting, or descending AoEs. */
	static void orbitalRing(
		final ServerLevel level, final ServerPlayer caster, final Vec3 center, final double radius,
		final double yOffset, final int color, final int points, final double phaseOffset, final ParticleOptions accent
	) {
		DustParticleOptions dust = new DustParticleOptions(color, 1.0F);
		for (int i = 0; i < points; i++) {
			double angle = 2.0 * Math.PI * i / points + phaseOffset;
			Vec3 at = center.add(Math.cos(angle) * radius, yOffset, Math.sin(angle) * radius);
			emit(level, caster, dust, at, 1, 0.0, 0.0);
			if (accent != null && i % 4 == 0) {
				emit(level, caster, accent, at.add(0.0, 0.08, 0.0), 1, 0.0, 0.0);
			}
		}
	}

	/** Radial ground fractures with optional eruption particles at the tips. */
	static void groundFractures(
		final ServerLevel level, final ServerPlayer caster, final Vec3 center, final double radius,
		final int rays, final int color, final ParticleOptions eruption
	) {
		DustParticleOptions dust = new DustParticleOptions(color, 1.0F);
		for (int r = 0; r < rays; r++) {
			double angle = 2.0 * Math.PI * r / rays;
			double cos = Math.cos(angle);
			double sin = Math.sin(angle);
			for (int step = 1; step <= 3; step++) {
				double dist = radius * step / 3.0;
				Vec3 at = center.add(cos * dist, 0.12, sin * dist);
				emit(level, caster, dust, at, 1, 0.0, 0.0);
				if (eruption != null && step == 3) {
					emit(level, caster, eruption, at.add(0.0, 0.25, 0.0), 2, 0.15, 0.08);
				}
			}
		}
	}

	/** Six crystalline impact rays for Ice Lance hits. */
	static void crystallineImpactRays(
		final ServerLevel level, final ServerPlayer caster, final Vec3 center, final int rays, final int color
	) {
		SpellEffectPayload.sendToNearby(
			level, SpellEffectPayload.KIND_FLARE, "ice_lance", center, center,
			1.1F, color, 12, level.getRandom().nextInt()
		);
		DustParticleOptions dust = new DustParticleOptions(color, 0.9F);
		for (int i = 0; i < rays; i++) {
			double angle = 2.0 * Math.PI * i / rays;
			Vec3 tip = center.add(Math.cos(angle) * 0.9, (i % 2 == 0 ? 0.35 : -0.2), Math.sin(angle) * 0.9);
			emit(level, caster, dust, center.lerp(tip, 0.55), 1, 0.0, 0.0);
			emit(level, caster, ParticleTypes.SNOWFLAKE, tip, 1, 0.0, 0.0);
		}
	}

	/** Crimson/flame crown on Dragonfall comet impact. */
	static void dragonfallImpact(final ServerLevel level, final ServerPlayer caster, final Vec3 point, final double radius) {
		double r = Math.max(1.5, radius);
		SpellEffectPayload.sendToNearby(
			level, SpellEffectPayload.KIND_PILLAR, "dragonfall", point, point.add(0.0, r * 2.5, 0.0),
			(float) r, 0xD93829, 18, level.getRandom().nextInt()
		);
		SpellEffectPayload.sendToNearby(
			level, SpellEffectPayload.KIND_SHOCKWAVE, "dragonfall", point, point,
			(float) r, 0xFF6A3D, 16, level.getRandom().nextInt()
		);
		orbitalRing(level, caster, point, r, 0.35, 0xD93829, 16, 0.0, ParticleTypes.FLAME);
		emit(level, caster, ParticleTypes.ASH, point.add(0.0, 0.9, 0.0), 14, r * 0.45, 0.04);
		emit(level, caster, ParticleTypes.FLAME, point.add(0.0, 0.5, 0.0), 12, r * 0.35, 0.08);
	}

	/** Seraph's Volley wings behind the archer's shoulders; 4-wing astral halo when awakened. */
	static void seraphWings(final ServerLevel level, final ServerPlayer caster, final boolean awakened, final int volleyIndex) {
		double yaw = Math.toRadians(caster.getYRot());
		double forwardX = -Math.sin(yaw);
		double forwardZ = Math.cos(yaw);
		DustParticleOptions gold = new DustParticleOptions(PALETTE_GOLD, 1.05F);
		DustParticleOptions violet = new DustParticleOptions(PALETTE_VIOLET, 1.05F);
		int feathers = 6;
		for (int side = -1; side <= 1; side += 2) {
			for (int i = 0; i < feathers; i++) {
				double t = (double) i / (feathers - 1);
				double behind = 0.7 + t * 0.9;
				double aside = (0.45 + t * 1.45) * side;
				double lift = 1.25 + Math.sin(t * Math.PI * 0.85) * 0.95;
				Vec3 at = new Vec3(
					caster.getX() - forwardX * behind - forwardZ * aside,
					caster.getY() + lift,
					caster.getZ() - forwardZ * behind + forwardX * aside
				);
				emit(level, caster, gold, at, 1, 0.0, 0.0);
				if (i == feathers - 1 || i == feathers - 2) {
					emit(level, caster, ParticleTypes.END_ROD, at.add(0.0, 0.08, 0.0), 1, 0.0, 0.0);
				}
				if (awakened) {
					Vec3 haloAt = new Vec3(
						caster.getX() - forwardX * (behind + 0.35) - forwardZ * (aside * 1.2),
						caster.getY() + lift + 0.65 + (volleyIndex == 3 ? 0.2 : 0.0),
						caster.getZ() - forwardZ * (behind + 0.35) + forwardX * (aside * 1.2)
					);
					emit(level, caster, i % 2 == 0 ? violet : gold, haloAt, 1, 0.0, 0.0);
					if (i == feathers - 1) {
						emit(level, caster, ParticleTypes.END_ROD, haloAt, 1, 0.0, 0.0);
					}
				}
			}
		}
	}

	// Spark Shot and Ice Lance show a body in flight. The hit has already landed, so this changes no rule.
	private static void flyBolt(
		final ServerLevel level, final ServerPlayer caster, final Identifier spell, final Vec3 center,
		final SpellModifiers.CastModifiers modifiers
	) {
		Vec3 eye = caster.getEyePosition();
		switch (spell.getPath()) {
			case "spark_shot" -> {
				emit(level, caster, ParticleTypes.END_ROD, eye, 2, 0.08, 0.02);
				SpellBolt.fly(level, caster, spell, Items.FIRE_CHARGE, ParticleTypes.FLAME, eye, center);
			}
			case "ice_lance" -> {
				Vec3 toward = center.subtract(eye);
				if (toward.lengthSqr() > 1.0e-6) {
					emit(level, caster, ParticleTypes.END_ROD, eye, 2, 0.08, 0.02);
					Vec3 end = eye.add(toward.normalize().scale(MoreSpells.ICE_LANCE_RANGE * modifiers.radiusMultiplier()));
					SpellBolt.fly(level, caster, spell, Items.PACKED_ICE, ParticleTypes.SNOWFLAKE, eye, end);
				}
			}
			default -> {
			}
		}
	}

	/** Twelve bounded points give each spell an effect-specific motion in three phases. */
	private static void accent(
		final ServerLevel level, final ServerPlayer caster, final Identifier spell, final Visual visual,
		final Vec3 center, final Vec3 departure, final int phase
	) {
		Vec3 look = caster.getLookAngle();
		Vec3 side = new Vec3(-look.z, 0.0, look.x);
		side = side.lengthSqr() < 1.0e-6 ? new Vec3(1.0, 0.0, 0.0) : side.normalize();
		for (int i = 0; i < ACCENT_POINTS; i++) {
			double u = (double) i / (ACCENT_POINTS - 1);
			double angle = 2.0 * Math.PI * i / ACCENT_POINTS + phase * 0.45;
			double x = Math.cos(angle);
			double z = Math.sin(angle);
			Vec3 at = switch (visual.motif()) {
				case DART -> center.add(look.scale(-1.2 + u * 2.0)).add(side.scale(Math.sin(angle * 2.0) * 0.12));
				case CAGE -> center.add(x * 0.7, 0.2 + u * 1.7, z * 0.7);
				case WIND -> departure.add(look.scale(u * 2.0)).add(side.scale(Math.sin(angle) * 0.35)).add(0.0, 0.2 + u * 0.6, 0.0);
				case BLOOM -> center.add(x * (0.25 + u * 0.7 + phase * 0.15), 0.4 + Math.sin(angle * 2.0) * 0.25,
					z * (0.25 + u * 0.7 + phase * 0.15));
				case SHIELD -> center.add(x * (0.9 + phase * 0.05), 0.3 + u * 1.4, z * (0.9 + phase * 0.05));
				case NOVA -> center.add(x * (0.35 + u * 1.1 + phase * 0.25), 0.25 + u * 0.25,
					z * (0.35 + u * 1.1 + phase * 0.25));
				case WAVE -> center.add(x * (0.4 + phase * 0.25 + u * 0.5), 0.2 + Math.sin(angle) * 0.2,
					z * (0.4 + phase * 0.25 + u * 0.5));
				case EYE -> center.add(x * 0.55, 1.55 + Math.cos(angle) * 0.18, z * 0.35);
				case BOUNCE -> center.add(x * 0.55, 0.15 + Math.abs(Math.sin(angle * 2.0)) * 1.2, z * 0.55);
				case FALLING -> center.add(x * 0.65, 4.0 - phase * 0.7 - u * 3.2, z * 0.65);
				case PORTAL -> center.add(x * (0.6 + phase * 0.12), 0.25 + u * 1.5, z * (0.6 + phase * 0.12));
				case WINGS -> center.add(side.scale((i < ACCENT_POINTS / 2 ? -1.0 : 1.0) * (0.3 + (i % 6) * 0.22)))
					.add(0.0, 1.0 + Math.sin(angle) * 0.7, 0.0);
				case VORTEX -> center.add(x * (1.5 - u * 1.2 - phase * 0.1), 0.15 + u * 1.2,
					z * (1.5 - u * 1.2 - phase * 0.1));
				case SEAL -> center.add(x * (0.6 + (i % 3) * 0.1), 0.8 + u * 0.6, z * (0.6 + (i % 3) * 0.1));
				case SIGIL -> center.add(x * (i % 2 == 0 ? 0.75 : 0.3), 1.0 + phase * 0.1,
					z * (i % 2 == 0 ? 0.75 : 0.3));
				case SOUL_TETHER -> center.add(caster.position().add(0.0, 1.0, 0.0).subtract(center).scale(u))
					.add(side.scale(Math.sin(angle) * 0.15));
				case CLOUD -> center.add(x * (0.4 + u * 0.9), 0.35 + Math.sin(angle * 3.0) * 0.25 + phase * 0.1,
					z * (0.4 + u * 0.9));
				case SPIKE -> center.add(x * (0.5 + u * 0.2), 0.1 + u * 2.2 + phase * 0.1, z * (0.5 + u * 0.2));
				case NOTES -> center.add(x * (0.6 + u * 0.4), 0.4 + u * 1.5 + phase * 0.15,
					z * (0.6 + u * 0.4));
				case CURTAIN -> center.add(x * 0.65, 0.2 + u * 1.6, z * 0.65);
				case BUBBLES -> center.add(x * (0.4 + u * 0.1), 0.15 + u * 1.7 + phase * 0.15,
					z * (0.4 + u * 0.1));
				case SUMMON -> center.add(x * (0.4 + u * 0.45), 0.1 + u * 1.8 + phase * 0.15,
					z * (0.4 + u * 0.45));
				case WARD -> center.add(x * (0.5 + u * 0.5), 0.7 + Math.sin(angle * 2.0) * 0.35,
					z * (0.5 + u * 0.5));
				case FAN -> center.add(look.scale(0.5 + u * 2.2))
					.add(side.scale((i % 3 - 1) * (0.2 + u * 1.1))).add(0.0, 0.9 + u * 0.25, 0.0);
				case LANCE -> center.add(look.scale(-1.0 + u * 3.2)).add(side.scale(Math.sin(angle * 3.0) * 0.06))
					.add(0.0, 1.0, 0.0);
				case VOLLEY -> center.add(look.scale(-0.6 + (i % 4) * 1.05 + u * 0.4))
					.add(side.scale((i / 4 - 1) * 0.22)).add(0.0, 0.9 - u * 0.15, 0.0);
				case BLAST -> center.add(x * (0.5 + u * 1.7), 0.45 + Math.cos(angle) * (0.5 + u * 1.5),
					z * (0.5 + u * 1.7));
				case MARK -> center.add(x * (0.95 - u * 0.6), 1.15 + Math.sin(angle) * 0.12,
					z * (0.95 - u * 0.6));
				case PRAYER -> center.add(x * (0.35 + (i % 4) * 0.09), 0.3 + u * 1.9 + phase * 0.1,
					z * (0.35 + (i % 4) * 0.09));
				case RISE -> center.add(x * 0.35, 0.1 + u * 2.6 + phase * 0.2, z * 0.35);
				case HEART -> center.add(side.scale(Math.pow(Math.sin(angle), 3) * 0.62))
					.add(0.0, 1.35 + (0.8125 * Math.cos(angle) - 0.3125 * Math.cos(2.0 * angle)
						- 0.125 * Math.cos(3.0 * angle) - 0.0625 * Math.cos(4.0 * angle)) * 0.62, 0.0);
			};
			emitRecorded(level, caster, spell, visual.secondary(), at);
		}
	}

	// Each step is recorded where it was sent, so a reader can still match a record to its own spot.
	private static void beam(
		final ServerLevel level, final ServerPlayer caster, final Identifier spell, final ParticleOptions particle,
		final Vec3 from, final Vec3 to
	) {
		String spellPath = spell.getPath();
		float width = switch (spellPath) {
			case "ice_lance" -> 1.15F;
			case "soul_siphon" -> 0.85F;
			default -> 0.9F;
		};
		int duration = "soul_siphon".equals(spellPath) ? 14 : 10;
		SpellEffectPayload.sendToNearby(
			level, SpellEffectPayload.KIND_BEAM, spellPath, from, to,
			width, heldIconColor(spell), duration, level.getRandom().nextInt()
		);
		Vec3 offset = to.subtract(from);
		int steps = Math.max(1, (int) Math.ceil(offset.length() / BEAM_STEP_BLOCKS));
		Vec3 side = new Vec3(-offset.z, 0.0, offset.x);
		side = side.lengthSqr() < 1.0e-6 ? new Vec3(1.0, 0.0, 0.0) : side.normalize();
		for (int i = 1; i <= steps; i++) {
			Vec3 point = from.add(offset.scale((double) i / steps));
			emitRecorded(level, caster, spell, particle, point);
			if (i % 3 == 0) {
				double angle = i * 0.9;
				Vec3 mote = point.add(side.scale(Math.cos(angle) * 0.12)).add(0.0, Math.sin(angle) * 0.12, 0.0);
				emit(level, caster, ParticleTypes.END_ROD, mote, 1, 0.0, 0.0);
			}
		}
	}

	private static void burst(
		final ServerLevel level, final ServerPlayer caster, final Identifier spell, final ParticleOptions particle,
		final Vec3 at, final double spread
	) {
		SpellEffectPayload.sendToNearby(
			level, SpellEffectPayload.KIND_FLARE, spell.getPath(), at, at,
			(float) Math.max(0.5, spread), heldIconColor(spell), 10, level.getRandom().nextInt()
		);
		Emitted emitted = emit(level, caster, particle, at, BURST_PARTICLES, spread / 2.0, 0.05);
		emit(level, caster, ParticleTypes.END_ROD, at, 4, spread / 3.0, 0.03);
		recorder.played(caster.getUUID(), spell, particle, at, emitted.particles(), emitted.casterSaw());
	}

	/** A filled landing glyph: colored circumference, second ring, and eight rune spokes. */
	private static void magicCircle(
		final ServerLevel level, final ServerPlayer caster, final Identifier spell, final int elementColor,
		final Vec3 center, final double radius, final SpellModifiers.CastModifiers modifiers
	) {
		int durationTicks = switch (spell.getPath()) {
			case "sanctuary" -> SpellNumbers.SANCTUARY.durationTicks(modifiers);
			case "consecrate" -> SpellNumbers.CONSECRATE.durationTicks(modifiers);
			case "plague_cloud" -> SpellNumbers.PLAGUE_CLOUD.durationTicks(modifiers);
			case "void_well" -> SpellNumbers.VOID_WELL.durationTicks(modifiers);
			case "time_lock" -> modifiers.awakened() ? 90 : 60;
			case "gravity" -> SpellNumbers.GRAVITY.durationTicks(modifiers);
			case "flame_ring" -> SpellNumbers.FLAME_RING.durationTicks(modifiers);
			case "chainstorm" -> 60;
			default -> 40;
		};
		int anchorId = switch (spell.getPath()) {
			case "flame_ring" -> caster.getId();
			case "consecrate" -> modifiers.awakened() ? caster.getId() : MagicCirclePayload.NO_ANCHOR;
			default -> MagicCirclePayload.NO_ANCHOR;
		};
		MagicCirclePayload.sendToNearby(
			level, spell.getPath(), center, (float) radius, elementColor, durationTicks, anchorId
		);
		DustParticleOptions dust = new DustParticleOptions(elementColor, 1.0F);
		for (int i = 0; i < RING_POINTS; i++) {
			double angle = 2.0 * Math.PI * i / RING_POINTS;
			emitRecorded(level, caster, spell, dust,
				center.add(Math.cos(angle) * radius, 0.1, Math.sin(angle) * radius));
		}
		for (int i = 0; i < INNER_RING_POINTS; i++) {
			double angle = 2.0 * Math.PI * i / INNER_RING_POINTS;
			emitRecorded(level, caster, spell, dust,
				center.add(Math.cos(angle) * radius * CIRCLE_INNER_FRACTION / 100.0, 0.12,
					Math.sin(angle) * radius * CIRCLE_INNER_FRACTION / 100.0));
		}
		for (int spoke = 0; spoke < CIRCLE_SPOKES; spoke++) {
			double angle = 2.0 * Math.PI * spoke / CIRCLE_SPOKES;
			for (int point = 0; point < CIRCLE_SPOKE_POINTS; point++) {
				double fraction = CIRCLE_SPOKE_FRACTIONS[point] / 100.0;
				emitRecorded(level, caster, spell, dust,
					center.add(Math.cos(angle) * radius * fraction, 0.14,
						Math.sin(angle) * radius * fraction));
			}
		}
		for (int i = 0; i < 4; i++) {
			double angle = 2.0 * Math.PI * i / 4.0;
			emitRecorded(level, caster, spell, ParticleTypes.END_ROD,
				center.add(Math.cos(angle) * radius, 0.18, Math.sin(angle) * radius));
		}
	}

	private static Emitted emitRecorded(
		final ServerLevel level, final ServerPlayer caster, final Identifier spell,
		final ParticleOptions particle, final Vec3 at
	) {
		Emitted emitted = emit(level, caster, particle, at, 1, 0.0, 0.0);
		recorder.played(caster.getUUID(), spell, particle, at, emitted.particles(), emitted.casterSaw());
		return emitted;
	}

	/** Draws one bounded link to a recipient that the gameplay effect actually changed. */
	static void linkAffected(final ServerPlayer caster, final String spellPath, final Vec3 from, final Vec3 to) {
		Identifier spell = Identifier.fromNamespaceAndPath(Spellbooks.MOD_ID, spellPath);
		SpellEffectPayload.sendToNearby(
			caster.level(), SpellEffectPayload.KIND_CHAIN, spellPath, from, to,
			0.25F, heldIconColor(spell), 10, caster.level().getRandom().nextInt()
		);
		Vec3 offset = to.subtract(from);
		int points = Math.min(MAX_EFFECT_LINK_POINTS, Math.max(2, (int) Math.ceil(offset.length() / EFFECT_LINK_STEP_BLOCKS)));
		DustParticleOptions dust = new DustParticleOptions(heldIconColor(spell), 1.0F);
		for (int i = 1; i <= points; i++) {
			emitRecorded(caster.level(), caster, spell, dust, from.add(offset.scale((double) i / points)));
		}
	}

	private static void scheduleAnimations(
		final ServerLevel level, final ServerPlayer caster, final Identifier spell, final Visual visual,
		final int elementColor, final Vec3 center, final double radius
	) {
		int now = level.getServer().getTickCount();
		synchronized (PENDING_ANIMATIONS) {
			if (PENDING_ANIMATIONS.size() + 2 > MAX_PENDING_ANIMATIONS) {
				return;
			}
			for (int phase = 1; phase <= 2; phase++) {
				PENDING_ANIMATIONS.add(new Animation(
					level, caster, spell, visual, elementColor, center, radius,
					now + phase * ANIMATION_DELAY_TICKS, phase
				));
			}
		}
	}

	private static void tick(final MinecraftServer server) {
		int now = server.getTickCount();
		if (now % HELD_CIRCLE_INTERVAL_TICKS == 0) {
			drawHeldCircles(server);
		}
		List<Animation> due = new ArrayList<>();
		synchronized (PENDING_ANIMATIONS) {
			for (Iterator<Animation> iterator = PENDING_ANIMATIONS.iterator(); iterator.hasNext(); ) {
				Animation animation = iterator.next();
				if (animation.level().getServer() != server) {
					iterator.remove();
				} else if (animation.dueTick() <= now) {
					due.add(animation);
					iterator.remove();
				}
			}
		}
		for (Animation animation : due) {
			if (animation.level().getServer() != server || animation.caster().level() != animation.level()
				|| !animation.caster().isAlive()) {
				continue;
			}
			animate(animation);
		}
	}

	private static void drawHeldCircles(final MinecraftServer server) {
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			if (!player.isAlive() || player.isSpectator()) {
				continue;
			}
			SpellbookItem book = heldBook(player);
			if (book == null) {
				continue;
			}
			ServerLevel level = player.level();
			Identifier spell = book.definition().id();
			DustParticleOptions dust = new DustParticleOptions(heldIconColor(spell), 1.25F);
			Vec3 feet = player.position();
			for (int i = 0; i < HELD_OUTER_POINTS; i++) {
				double angle = 2.0 * Math.PI * i / HELD_OUTER_POINTS;
				Vec3 at = feet.add(Math.cos(angle) * HELD_CIRCLE_RADIUS, 0.08, Math.sin(angle) * HELD_CIRCLE_RADIUS);
				emitRecorded(level, player, spell, dust, at);
			}
			for (int i = 0; i < HELD_INNER_POINTS; i++) {
				double angle = 2.0 * Math.PI * i / HELD_INNER_POINTS;
				Vec3 at = feet.add(Math.cos(angle) * HELD_CIRCLE_RADIUS * 0.55, 0.10,
					Math.sin(angle) * HELD_CIRCLE_RADIUS * 0.55);
				emitRecorded(level, player, spell, dust, at);
			}
			for (int i = 0; i < HELD_GLOW_POINTS; i++) {
				double angle = 2.0 * Math.PI * i / HELD_GLOW_POINTS;
				Vec3 at = feet.add(Math.cos(angle) * HELD_CIRCLE_RADIUS, 0.12, Math.sin(angle) * HELD_CIRCLE_RADIUS);
				emitRecorded(level, player, spell, ParticleTypes.GLOW, at);
			}
			for (int i = 0; i < HELD_STAR_POINTS; i++) {
				double angle = Math.PI / 4.0 + 2.0 * Math.PI * i / HELD_STAR_POINTS;
				Vec3 at = feet.add(Math.cos(angle) * HELD_CIRCLE_RADIUS * 0.85, 0.14,
					Math.sin(angle) * HELD_CIRCLE_RADIUS * 0.85);
				emitRecorded(level, player, spell, ParticleTypes.END_ROD, at);
			}
		}
	}

	private static SpellbookItem heldBook(final ServerPlayer player) {
		if (player.getMainHandItem().getItem() instanceof SpellbookItem book) {
			return book;
		}
		return player.getOffhandItem().getItem() instanceof SpellbookItem book ? book : null;
	}

	private static void clearAnimations(final MinecraftServer server) {
		synchronized (PENDING_ANIMATIONS) {
			PENDING_ANIMATIONS.removeIf(animation -> animation.level().getServer() == server);
		}
	}

	private static void animate(final Animation animation) {
		if (animation.radius() > 0.0) {
			circlePulse(animation);
		} else {
			String path = animation.spell().getPath();
			if (path.equals("gale_step") || path.equals("riftwalk")) {
				spiral(animation.level(), animation.caster(), animation.spell(), animation.visual().secondary(), animation.center());
			} else {
				burst(animation.level(), animation.caster(), animation.spell(), animation.visual().secondary(),
					animation.center().add(0.0, 0.6 + animation.phase() * 0.15, 0.0),
					0.35 + animation.phase() * 0.15);
			}
		}
		accent(animation.level(), animation.caster(), animation.spell(), animation.visual(),
			animation.center(), animation.caster().position(), animation.phase());
	}

	private static void circlePulse(final Animation animation) {
		DustParticleOptions dust = new DustParticleOptions(animation.elementColor(), 1.0F);
		for (int i = 0; i < CIRCLE_PULSE_POINTS; i++) {
			double angle = 2.0 * Math.PI * (i + animation.phase() * 3) / CIRCLE_PULSE_POINTS;
			Vec3 at = animation.center().add(
				Math.cos(angle) * animation.radius(), 0.18 + animation.phase() * 0.04,
				Math.sin(angle) * animation.radius()
			);
			emitRecorded(animation.level(), animation.caster(), animation.spell(), dust, at);
		}
	}

	// A rising helix around a standing body, two blocks tall. Each point is recorded where it was sent, so a
	// reader can still match a record to the viewers that were near that spot.
	private static void spiral(
		final ServerLevel level, final ServerPlayer caster, final Identifier spell, final ParticleOptions particle,
		final Vec3 feet
	) {
		for (int i = 0; i < SPIRAL_POINTS; i++) {
			double angle = 4.0 * Math.PI * i / SPIRAL_POINTS;
			Vec3 at = feet.add(Math.cos(angle) * 0.7, 2.0 * i / SPIRAL_POINTS, Math.sin(angle) * 0.7);
			emitRecorded(level, caster, spell, particle, at);
		}
	}

	// Sends to every live player in range and reports whether the caster was among them. A body the level still
	// lists after it was removed gets no packets, so the count matches the players a reader can see.
	private static Emitted emit(
		final ServerLevel level, final ServerPlayer caster, final ParticleOptions particle, final Vec3 at,
		final int count, final double spread, final double speed
	) {
		int sent = 0;
		boolean casterSaw = false;
		for (ServerPlayer viewer : level.players()) {
			if (viewer.isRemoved() || !viewer.isAlive()
				|| viewer.position().distanceToSqr(at) > VIEW_RADIUS_BLOCKS * VIEW_RADIUS_BLOCKS) {
				continue;
			}
			if (level.sendParticles(viewer, particle, false, true, at.x, at.y, at.z, count, spread, spread, spread, speed)) {
				sent += count;
				casterSaw |= viewer == caster;
			}
		}
		return new Emitted(sent, casterSaw);
	}

	private static Map.Entry<Identifier, Visual> visual(
		final String path, final ParticleOptions primary, final ParticleOptions secondary, final double ringRadius
	) {
		return Map.entry(Identifier.fromNamespaceAndPath(Spellbooks.MOD_ID, path),
			new Visual(primary, secondary, ringRadius, null, motifFor(path)));
	}

	private static ParticleOptions chainstormSparks() {
		return new DustParticleOptions(0xF5DC65, 1.0F);
	}

	private static Map.Entry<Identifier, Visual> areaVisual(
		final String path, final ParticleOptions primary, final ParticleOptions secondary,
		final double radius, final int elementColor
	) {
		return Map.entry(
			Identifier.fromNamespaceAndPath(Spellbooks.MOD_ID, path),
			new Visual(primary, secondary, radius, elementColor, motifFor(path))
		);
	}

	private static Motif motifFor(final String path) {
		return switch (path) {
			case "spark_shot", "ice_lance", "venom_dart" -> Motif.DART;
			case "frostbind", "briar_snare" -> Motif.CAGE;
			case "gale_step", "quicksilver", "tailwind" -> Motif.WIND;
			case "mending_word", "life_bloom", "sanctuary", "purify" -> Motif.BLOOM;
			case "stoneguard", "aegis_of_the_deep", "bulwark_hymn" -> Motif.SHIELD;
			case "static_lash", "wardens_roar", "blinding_flash", "berserk", "frost_nova", "flame_ring" -> Motif.NOVA;
			case "tidal_push" -> Motif.WAVE;
			case "owls_gaze" -> Motif.EYE;
			case "slimebound" -> Motif.BOUNCE;
			case "chainstorm", "dragonfall" -> Motif.FALLING;
			case "riftwalk" -> Motif.PORTAL;
			case "phoenix_mantle" -> Motif.WINGS;
			case "void_well", "gravity" -> Motif.VORTEX;
			case "wither_seal", "ember_brand", "sapping_hex" -> Motif.SEAL;
			case "time_lock", "haste_rune" -> Motif.SIGIL;
			case "soul_siphon" -> Motif.SOUL_TETHER;
			case "plague_cloud" -> Motif.CLOUD;
			case "earthspike" -> Motif.SPIKE;
			case "battle_hymn" -> Motif.NOTES;
			case "shadow_veil" -> Motif.CURTAIN;
			case "tide_lungs" -> Motif.BUBBLES;
			case "summon_skeleton" -> Motif.SUMMON;
			case "memorize" -> Motif.SIGIL;
			case "soul_vulcan" -> Motif.SOUL_TETHER;
			case "spell_writer" -> Motif.SIGIL;
			case "silent_zone", "negative_field" -> Motif.SEAL;
			case "cleave", "earthsplitter" -> Motif.SPIKE;
			case "leap_slam", "shield_bash" -> Motif.NOVA;
			case "whirlwind" -> Motif.VORTEX;
			case "charge" -> Motif.WIND;
			case "execute" -> Motif.DART;
			case "war_cry" -> Motif.SIGIL;
			case "counter_stance" -> Motif.SHIELD;
			case "iron_skin" -> Motif.WARD;
			case "disarm" -> Motif.DART;
			case "multishot", "arrow_crafting" -> Motif.DART;
			case "piercing_shot" -> Motif.LANCE;
			case "rapid_fire" -> Motif.VOLLEY;
			case "ankle_snare" -> Motif.CAGE;
			case "arrow_repel" -> Motif.LANCE;
			case "explosive_arrow" -> Motif.BLAST;
			case "eagle_eye" -> Motif.DART;
			case "vultures_eye" -> Motif.EYE;
			case "summon_wolf" -> Motif.SUMMON;
			case "hunters_mark" -> Motif.MARK;
			case "snare_trap" -> Motif.DART;
			case "aimed_bolt" -> Motif.LANCE;
			case "triangle_shot" -> Motif.FAN;
			case "arrow_rain" -> Motif.FALLING;
			case "disengage" -> Motif.WIND;
			case "elemental_quiver" -> Motif.NOTES;
			// The priest books: a heal blooms, a ward closes, and the holy ground carries a sigil.
			case "holy_light", "renew" -> Motif.BLOOM;
			case "prayer_of_mending" -> Motif.PRAYER;
			case "divine_shield" -> Motif.WARD;
			case "resurrection_ward" -> Motif.RISE;
			case "blessing_of_fortitude" -> Motif.HEART;
			case "holy_arms" -> Motif.SHIELD;
			case "smite" -> Motif.FALLING;
			case "consecrate" -> Motif.SIGIL;
			case "guardian_angel" -> Motif.WINGS;
			case "unbroken_vow" -> Motif.SHIELD;
			case "steadfast_prayer" -> Motif.PRAYER;
			// Tier-2 Warlord
			case "titans_cleave", "sunder_wave", "executioners_verdict" -> Motif.SPIKE;
			case "aegis_fortress", "colossus_guard" -> Motif.WARD;
			case "cataclysm_leap", "ruinous_tremor", "warlords_wrath" -> Motif.NOVA;
			case "bloodlust_banner", "seismic_roar" -> Motif.SIGIL;
			case "juggernaut_charge" -> Motif.WIND;
			case "iron_tempest" -> Motif.VORTEX;
			// Tier-2 Deadeye
			case "starfall_barrage", "venomous_rain" -> Motif.FALLING;
			case "phantom_snipe", "ricochet_shot", "piercing_gale" -> Motif.LANCE;
			case "gale_dash", "skyward_vault" -> Motif.WIND;
			case "frostfang_trap" -> Motif.CAGE;
			case "tempest_fan" -> Motif.FAN;
			case "deadeye_mark" -> Motif.MARK;
			case "astral_hawk" -> Motif.SUMMON;
			case "deadeye_focus" -> Motif.EYE;
			// Tier-2 Archmage
			case "astral_singularity", "void_chains" -> Motif.VORTEX;
			case "prismatic_ray" -> Motif.LANCE;
			case "chrono_stasis", "starlight_conduit", "aether_overload" -> Motif.SIGIL;
			case "meteor_cataclysm" -> Motif.FALLING;
			case "arcane_nova", "frostbite_domain", "supernova_collapse" -> Motif.NOVA;
			case "mirror_mirage" -> Motif.CURTAIN;
			case "dimensional_rift" -> Motif.PORTAL;
			// Tier-2 Seraph
			case "judgment_pillar", "dawnbreaker" -> Motif.FALLING;
			case "resurrection_vow", "apotheosis" -> Motif.RISE;
			case "radiant_choir", "divine_tether" -> Motif.BLOOM;
			case "seraphic_wings" -> Motif.WINGS;
			case "holy_lance" -> Motif.LANCE;
			case "sanctified_ward", "halo_of_retribution" -> Motif.WARD;
			case "purging_flame" -> Motif.NOVA;
			case "celestial_bell" -> Motif.NOTES;
			default -> throw new IllegalArgumentException("No effect motif for spell " + path);
		};
	}

	/** A jagged lightning arc between two points, sent to every player in range. */
	static int arc(final ServerLevel level, final Vec3 from, final Vec3 to, final RandomSource random) {
		Vec3 line = to.subtract(from);
		double length = line.length();
		Vec3 along = length < 1.0e-6 ? new Vec3(0.0, 1.0, 0.0) : line.scale(1.0 / length);
		Vec3 helper = Math.abs(along.y) > 0.9 ? new Vec3(1.0, 0.0, 0.0) : new Vec3(0.0, 1.0, 0.0);
		Vec3 sideA = along.cross(helper).normalize();
		Vec3 sideB = along.cross(sideA);
		int parts = ARC_MIN_PARTS + random.nextInt(ARC_MAX_PARTS - ARC_MIN_PARTS + 1);
		List<Vec3> joints = new ArrayList<>();
		joints.add(from);
		for (int i = 1; i < parts; i++) {
			double angle = random.nextDouble() * Math.PI * 2.0;
			double offset = random.nextDouble() * ARC_MAX_OFFSET_BLOCKS;
			joints.add(from.add(line.scale((double) i / parts))
				.add(sideA.scale(Math.cos(angle) * offset)).add(sideB.scale(Math.sin(angle) * offset)));
		}
		joints.add(to);
		int sent = 0;
		for (int i = 1; i < joints.size(); i++) {
			Vec3 start = joints.get(i - 1);
			Vec3 end = joints.get(i);
			int steps = Math.max(1, (int) Math.ceil(start.distanceTo(end) / ARC_STEP_BLOCKS));
			for (int step = 0; step < steps; step++) {
				Vec3 at = start.lerp(end, (double) step / steps);
				level.sendParticles(ParticleTypes.ELECTRIC_SPARK, at.x, at.y, at.z, 1, 0.0, 0.0, 0.0, 0.0);
				sent++;
			}
			if (i < joints.size() - 1) {
				level.sendParticles(ParticleTypes.END_ROD, end.x, end.y, end.z, 1, 0.0, 0.0, 0.0, 0.0);
				sent++;
			}
		}
		level.playSound(null, to.x, to.y, to.z, SoundEvents.LIGHTNING_BOLT_IMPACT, SoundSource.WEATHER, 0.6F, 1.6F);
		return sent;
	}

	private static Map.Entry<Identifier, Integer> heldColor(final String path, final int color) {
		return Map.entry(Identifier.fromNamespaceAndPath(Spellbooks.MOD_ID, path), color);
	}

	private record Animation(
		ServerLevel level, ServerPlayer caster, Identifier spell, Visual visual, int elementColor,
		Vec3 center, double radius, int dueTick, int phase
	) {
	}

	private record Emitted(int particles, boolean casterSaw) {
	}
}
