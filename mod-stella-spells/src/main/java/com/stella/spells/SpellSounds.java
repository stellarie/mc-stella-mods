package com.stella.spells;

import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;

/** Custom sound events for spells and skills. */
public final class SpellSounds {
	public static final SoundEvent FIRE_CAST = registerSound("fire_cast");
	public static final SoundEvent DRAGONFALL = registerSound("dragonfall");
	public static final SoundEvent FROST_LANCE = registerSound("frost_lance");
	public static final SoundEvent FROST_NOVA = registerSound("frost_nova");
	public static final SoundEvent LIGHTNING = registerSound("lightning");
	public static final SoundEvent VOID_PULSE = registerSound("void_pulse");
	public static final SoundEvent SOUL_VULCAN = registerSound("soul_vulcan");
	public static final SoundEvent SOUL_SIPHON = registerSound("soul_siphon");
	public static final SoundEvent PLAGUE_HEX = registerSound("plague_hex");
	public static final SoundEvent SILENT_ZONE = registerSound("silent_zone");
	public static final SoundEvent HOLY_CHIME = registerSound("holy_chime");
	public static final SoundEvent HOLY_SMITE = registerSound("holy_smite");
	public static final SoundEvent WARD_SHIELD = registerSound("ward_shield");
	public static final SoundEvent BUFF_HYMN = registerSound("buff_hymn");
	public static final SoundEvent RIFTWALK = registerSound("riftwalk");
	public static final SoundEvent EARTHSPIKE = registerSound("earthspike");
	public static final SoundEvent MARTIAL_SLASH = registerSound("martial_slash");
	public static final SoundEvent DISARM_SHATTER = registerSound("disarm_shatter");
	public static final SoundEvent WAR_CRY = registerSound("war_cry");
	public static final SoundEvent ARCHER_VOLLEY = registerSound("archer_volley");

	private SpellSounds() {
	}

	/** Triggers class loading so every sound event registers at mod init. */
	public static void register() {
	}

	private static SoundEvent registerSound(final String name) {
		Identifier id = Identifier.fromNamespaceAndPath(Spellbooks.MOD_ID, "spell." + name);
		return Registry.register(BuiltInRegistries.SOUND_EVENT, id, SoundEvent.createVariableRangeEvent(id));
	}

	public static void playForSpell(final ServerLevel level, final Vec3 pos, final String spellId) {
		SoundEvent sound = soundForSpell(spellId);
		float pitch = 0.95F + level.getRandom().nextFloat() * 0.10F;
		level.playSound(null, pos.x, pos.y, pos.z, sound, SoundSource.PLAYERS, 0.85F, pitch);
	}

	private static SoundEvent soundForSpell(final String spellId) {
		return switch (spellId) {
			case "spark_shot", "phoenix_mantle", "ember_brand", "flame_ring", "explosive_arrow" -> FIRE_CAST;
			case "dragonfall" -> DRAGONFALL;
			case "frostbind", "ice_lance" -> FROST_LANCE;
			case "tidal_push", "frost_nova" -> FROST_NOVA;
			case "static_lash", "chainstorm" -> LIGHTNING;
			case "void_well", "wardens_roar", "time_lock", "shadow_veil", "gravity" -> VOID_PULSE;
			case "soul_vulcan" -> SOUL_VULCAN;
			case "soul_siphon", "summon_skeleton" -> SOUL_SIPHON;
			case "briar_snare", "wither_seal", "venom_dart", "sapping_hex", "plague_cloud" -> PLAGUE_HEX;
			case "silent_zone" -> SILENT_ZONE;
			case "mending_word", "life_bloom", "purify", "holy_light", "prayer_of_mending", "renew", "steadfast_prayer" -> HOLY_CHIME;
			case "blinding_flash", "holy_arms", "smite", "consecrate" -> HOLY_SMITE;
			case "stoneguard", "aegis_of_the_deep", "sanctuary", "shield_bash", "counter_stance", "iron_skin",
				"divine_shield", "resurrection_ward", "guardian_angel", "unbroken_vow" -> WARD_SHIELD;
			case "owls_gaze", "slimebound", "quicksilver", "tide_lungs", "haste_rune", "bulwark_hymn", "battle_hymn",
				"memorize", "spell_writer", "arrow_crafting", "eagle_eye", "elemental_quiver", "vultures_eye",
				"blessing_of_fortitude" -> BUFF_HYMN;
			case "gale_step", "riftwalk", "tailwind", "disengage" -> RIFTWALK;
			case "earthspike", "leap_slam", "earthsplitter", "ankle_snare", "snare_trap" -> EARTHSPIKE;
			case "cleave", "whirlwind", "execute" -> MARTIAL_SLASH;
			case "disarm" -> DISARM_SHATTER;
			case "berserk", "charge", "war_cry", "summon_wolf" -> WAR_CRY;
			case "multishot", "piercing_shot", "arrow_rain", "rapid_fire", "hunters_mark", "arrow_repel",
				"aimed_bolt", "triangle_shot" -> ARCHER_VOLLEY;
			default -> BUFF_HYMN;
		};
	}
}
