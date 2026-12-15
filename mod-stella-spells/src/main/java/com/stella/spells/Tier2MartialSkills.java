package com.stella.spells;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ProjectileWeaponItem;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * The 24 Tier-2 Martial Exclusive Skills: 12 Warlord (Fighter Tier-2) and 12 Deadeye (Archer Tier-2).
 * Every handler requires {@link RpgBridge#jobTier(ServerPlayer)} >= 2.
 */
public final class Tier2MartialSkills {
	private static final String TIER_2_REQUIRED_MSG =
		"Requires a Tier-2 class (Lv. 45 Promotion) to use this skill.";
	private static final String DEADEYE_WEAPON_REQUIRED_MSG =
		"Requires a bow or crossbow to use this skill.";

	private static final int WARLORD_CRIMSON = 0xD93829;
	private static final int WARLORD_GOLD = 0xE6B84C;
	private static final int WARLORD_IRON = 0xC8CDD6;
	private static final int WARLORD_EARTH = 0xB86B35;
	private static final int DEADEYE_CYAN = 0x38D9F5;
	private static final int DEADEYE_ASTRAL = 0x7A9EFF;
	private static final int DEADEYE_FROST = 0x74D7FF;
	private static final int DEADEYE_VENOM = 0x6AD94B;
	private static final int DEADEYE_GALE = 0xB8F0FF;

	public static final List<String> WARLORD_IDS = List.of(
		"titans_cleave",
		"aegis_fortress",
		"cataclysm_leap",
		"sunder_wave",
		"bloodlust_banner",
		"juggernaut_charge",
		"iron_tempest",
		"executioners_verdict",
		"seismic_roar",
		"colossus_guard",
		"ruinous_tremor",
		"warlords_wrath"
	);

	public static final List<String> DEADEYE_IDS = List.of(
		"starfall_barrage",
		"phantom_snipe",
		"gale_dash",
		"ricochet_shot",
		"frostfang_trap",
		"tempest_fan",
		"deadeye_mark",
		"skyward_vault",
		"venomous_rain",
		"astral_hawk",
		"piercing_gale",
		"deadeye_focus"
	);

	public static final List<String> ALL_IDS = java.util.stream.Stream.concat(
		WARLORD_IDS.stream(), DEADEYE_IDS.stream()
	).toList();

	private Tier2MartialSkills() {
	}

	private static boolean checkTier2(final ServerPlayer caster) {
		if (RpgBridge.jobTier(caster) < 2) {
			caster.sendSystemMessage(Component.literal(TIER_2_REQUIRED_MSG));
			return false;
		}
		return true;
	}

	private static boolean checkDeadeye(final ServerPlayer caster, final int arrowsRequired) {
		if (!checkTier2(caster)) {
			return false;
		}
		if (!ArcherSkills.bowReady(caster)) {
			caster.sendSystemMessage(Component.literal(DEADEYE_WEAPON_REQUIRED_MSG), true);
			return false;
		}
		if (arrowsRequired <= 0 || isAmmoFree(caster)) {
			return true;
		}
		if (countArrows(caster) < arrowsRequired) {
			String noun = arrowsRequired == 1 ? "arrow" : "arrows";
			caster.sendSystemMessage(
				Component.literal("Requires " + arrowsRequired + " " + noun + " to use this skill."), true
			);
			return false;
		}
		consumeArrows(caster, arrowsRequired);
		return true;
	}

	private static boolean isAmmoFree(final ServerPlayer caster) {
		if (caster.getAbilities().instabuild
			|| ArcherSkills.imbuedCast()
			|| caster.hasEffect(SpellStatus.SPECTRAL_QUIVER)) {
			return true;
		}
		Holder<Enchantment> infinity = caster.level().registryAccess()
			.lookupOrThrow(Registries.ENCHANTMENT)
			.getOrThrow(Enchantments.INFINITY);
		return hasInfinity(RpgBridge.skillWeapon(caster), infinity)
			|| hasInfinity(caster.getMainHandItem(), infinity)
			|| hasInfinity(caster.getOffhandItem(), infinity);
	}

	private static boolean hasInfinity(final ItemStack stack, final Holder<Enchantment> infinity) {
		return stack.getItem() instanceof ProjectileWeaponItem
			&& EnchantmentHelper.getItemEnchantmentLevel(infinity, stack) > 0;
	}

	private static boolean isArrow(final ItemStack stack) {
		return !stack.isEmpty() && (stack.is(ItemTags.ARROWS) || stack.is(Items.ARROW)
			|| stack.is(Items.SPECTRAL_ARROW) || stack.is(Items.TIPPED_ARROW));
	}

	private static int countArrows(final ServerPlayer caster) {
		int total = 0;
		ItemStack quiver = Quiver.held(caster);
		if (!quiver.isEmpty()) {
			for (ItemStack stack : Quiver.contents(quiver)) {
				if (isArrow(stack)) {
					total += stack.getCount();
				}
			}
		}
		for (int slot = 0; slot < caster.getInventory().getContainerSize(); slot++) {
			ItemStack stack = caster.getInventory().getItem(slot);
			if (isArrow(stack)) {
				total += stack.getCount();
			}
		}
		return total;
	}

	private static void consumeArrows(final ServerPlayer caster, final int count) {
		int remaining = count;
		while (remaining > 0 && !Quiver.takeArrow(caster).isEmpty()) {
			remaining--;
		}
		for (int slot = 0; remaining > 0 && slot < caster.getInventory().getContainerSize(); slot++) {
			ItemStack stack = caster.getInventory().getItem(slot);
			if (isArrow(stack)) {
				int take = Math.min(remaining, stack.getCount());
				stack.shrink(take);
				remaining -= take;
			}
		}
	}

	// =========================================================================
	// 12 WARLORD SKILLS (FIGHTER Tier-2)
	// =========================================================================

	/** Titan's Cleave: 180-degree frontal heavy slash (5.5b), shatters shields, ATK scaling, Armor Break. */
	public static boolean applyTitansCleave(
		final ServerPlayer caster, final @Nullable Mob target, final @Nullable Vec3 point,
		final SpellModifiers.CastModifiers modifiers
	) {
		if (!checkTier2(caster)) {
			return false;
		}
		ServerLevel level = (ServerLevel) caster.level();
		double range = 5.5 * modifiers.radiusMultiplier();
		int debuffTicks = scaleTicks(120, modifiers);
		List<Mob> struck = FighterSkills.foesInCone(caster, range, 90.0);
		for (Mob foe : struck) {
			float bonus = foe.isBlocking() ? 4.0F : 0.0F;
			if (foe.isBlocking()) {
				foe.stopUsingItem();
			}
			hitFighter(caster, foe, 12.0F + bonus, modifiers);
			foe.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, debuffTicks, 1));
			foe.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, debuffTicks, 1));
		}
		Vec3 start = caster.getEyePosition();
		Vec3 end = start.add(horizontalLook(caster).scale(range));
		SpellEffectPayload.sendToNearby(
			level, SpellEffectPayload.KIND_CRESCENT, "titans_cleave",
			start, end, (float) range, WARLORD_CRIMSON, 12, caster.getId()
		);
		level.sendParticles(ParticleTypes.SWEEP_ATTACK, end.x, end.y - 0.3, end.z, 8, 1.5, 0.3, 1.5, 0.0);
		level.playSound(null, caster.blockPosition(), SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.PLAYERS, 1.2F, 0.7F);
		level.playSound(null, caster.blockPosition(), SoundEvents.SHIELD_BREAK.value(), SoundSource.PLAYERS, 0.9F, 0.85F);
		return true;
	}

	/** Aegis Fortress: 5s bastion (RESISTANCE III, ABSORPTION II, radial knockback stagger to nearby melee foes). */
	public static boolean applyAegisFortress(
		final ServerPlayer caster, final @Nullable Mob target, final @Nullable Vec3 point,
		final SpellModifiers.CastModifiers modifiers
	) {
		if (!checkTier2(caster)) {
			return false;
		}
		ServerLevel level = (ServerLevel) caster.level();
		int ticks = scaleDefensiveTicks(100, modifiers);
		caster.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, ticks, 2));
		caster.addEffect(new MobEffectInstance(MobEffects.ABSORPTION, ticks, 1));
		double radius = 4.5 * modifiers.radiusMultiplier();
		for (Mob foe : FighterSkills.foesAround(caster, radius)) {
			knockbackAway(caster.position(), foe, 1.1, 0.35);
			foe.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 40, 2));
		}
		Vec3 pos = caster.position();
		SpellEffectPayload.sendToNearby(
			level, SpellEffectPayload.KIND_SHIELD_PLATES, "aegis_fortress",
			pos, pos.add(0.0, 1.0, 0.0), (float) radius, WARLORD_GOLD, 22, caster.getId()
		);
		level.sendParticles(ParticleTypes.CRIT, pos.x, pos.y + 1.0, pos.z, 24, 1.2, 0.6, 1.2, 0.15);
		level.playSound(null, caster.blockPosition(), SoundEvents.ANVIL_LAND, SoundSource.PLAYERS, 1.0F, 0.8F);
		return true;
	}

	/** Cataclysm Leap: untargeted leap/slam to point (6b radius), launches foes upward, ignites and slows them. */
	public static boolean applyCataclysmLeap(
		final ServerPlayer caster, final @Nullable Mob target, final @Nullable Vec3 point,
		final SpellModifiers.CastModifiers modifiers
	) {
		if (!checkTier2(caster)) {
			return false;
		}
		ServerLevel level = (ServerLevel) caster.level();
		Vec3 landing;
		if (point != null) {
			landing = point;
		} else if (target != null) {
			Vec3 beside = FighterSkills.spotBeside(caster, target);
			landing = beside != null ? beside : target.position();
		} else {
			Vec3 safe = FighterSkills.lastSafeSpot(caster, horizontalLook(caster), 8.0);
			landing = safe != null ? safe : caster.position();
		}
		caster.teleportTo(landing.x, landing.y, landing.z);
		caster.resetFallDistance();

		double radius = 6.0 * modifiers.radiusMultiplier();
		int slowTicks = scaleTicks(100, modifiers);
		for (Mob foe : foesAroundPoint(level, landing, radius)) {
			hitFighter(caster, foe, 13.0F, modifiers);
			foe.setDeltaMovement(foe.getDeltaMovement().x, 0.85, foe.getDeltaMovement().z);
			foe.igniteForSeconds(4.0F);
			foe.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, slowTicks, 2));
		}
		SpellEffectPayload.sendToNearby(
			level, SpellEffectPayload.KIND_SHOCKWAVE, "cataclysm_leap",
			landing, landing.add(0.0, 0.5, 0.0), (float) radius, WARLORD_CRIMSON, 18, caster.getId()
		);
		level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, landing.x, landing.y + 0.5, landing.z, 2, 0.5, 0.2, 0.5, 0.0);
		level.sendParticles(ParticleTypes.FLAME, landing.x, landing.y + 0.4, landing.z, 32, 2.2, 0.4, 2.2, 0.08);
		level.playSound(null, caster.blockPosition(), SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS, 1.1F, 0.75F);
		return true;
	}

	/** Sunder Wave: 12-block ground shockwave line knocking foes upward with heavy ATK damage. */
	public static boolean applySunderWave(
		final ServerPlayer caster, final @Nullable Mob target, final @Nullable Vec3 point,
		final SpellModifiers.CastModifiers modifiers
	) {
		if (!checkTier2(caster)) {
			return false;
		}
		ServerLevel level = (ServerLevel) caster.level();
		Vec3 dir = horizontalLook(caster);
		double length = 12.0 * modifiers.radiusMultiplier();
		Vec3 start = caster.position();
		Vec3 end = start.add(dir.scale(length));
		for (Mob foe : FighterSkills.foesNearLine(caster, start, end, 2.0)) {
			hitFighter(caster, foe, 12.5F, modifiers);
			foe.setDeltaMovement(dir.x * 0.35, 0.75, dir.z * 0.35);
		}
		SpellEffectPayload.sendToNearby(
			level, SpellEffectPayload.KIND_BEAM, "sunder_wave",
			start.add(0.0, 0.3, 0.0), end.add(0.0, 0.3, 0.0), 1.6F, WARLORD_EARTH, 14, caster.getId()
		);
		for (double d = 1.0; d <= length; d += 1.5) {
			Vec3 p = start.add(dir.scale(d));
			level.sendParticles(ParticleTypes.CRIT, p.x, p.y + 0.3, p.z, 6, 0.4, 0.2, 0.4, 0.1);
		}
		level.playSound(null, caster.blockPosition(), SoundEvents.RAVAGER_ROAR, SoundSource.PLAYERS, 0.9F, 0.85F);
		return true;
	}

	/** Bloodlust Banner: 8-block war banner burst (STRENGTH II + REGENERATION II to caster and allies for 10s). */
	public static boolean applyBloodlustBanner(
		final ServerPlayer caster, final @Nullable Mob target, final @Nullable Vec3 point,
		final SpellModifiers.CastModifiers modifiers
	) {
		if (!checkTier2(caster)) {
			return false;
		}
		ServerLevel level = (ServerLevel) caster.level();
		double radius = 8.0 * modifiers.radiusMultiplier();
		int ticks = scaleDefensiveTicks(200, modifiers);
		caster.addEffect(new MobEffectInstance(MobEffects.STRENGTH, ticks, 1));
		caster.addEffect(new MobEffectInstance(MobEffects.REGENERATION, ticks, 1));
		for (LivingEntity ally : FighterSkills.alliesAround(caster, radius)) {
			ally.addEffect(new MobEffectInstance(MobEffects.STRENGTH, ticks, 1));
			ally.addEffect(new MobEffectInstance(MobEffects.REGENERATION, ticks, 1));
		}
		Vec3 pos = caster.position();
		SpellEffectPayload.sendToNearby(
			level, SpellEffectPayload.KIND_SHOCKWAVE, "bloodlust_banner",
			pos, pos.add(0.0, 2.2, 0.0), (float) radius, WARLORD_CRIMSON, 20, caster.getId()
		);
		level.sendParticles(ParticleTypes.FLAME, pos.x, pos.y + 1.2, pos.z, 24, 1.5, 0.8, 1.5, 0.05);
		level.playSound(null, caster.blockPosition(), SoundEvents.RAID_HORN.value(), SoundSource.PLAYERS, 1.2F, 1.0F);
		return true;
	}

	/** Juggernaut Charge: 10-block unstoppable dash forward trampling and stunning (SLOWNESS V + knockback) all foes in path. */
	public static boolean applyJuggernautCharge(
		final ServerPlayer caster, final @Nullable Mob target, final @Nullable Vec3 point,
		final SpellModifiers.CastModifiers modifiers
	) {
		if (!checkTier2(caster)) {
			return false;
		}
		ServerLevel level = (ServerLevel) caster.level();
		Vec3 start = caster.position();
		Vec3 dir = horizontalLook(caster);
		double reach = 10.0 * modifiers.radiusMultiplier();
		Vec3 dest = FighterSkills.lastSafeSpot(caster, dir, reach);
		if (dest == null) {
			dest = start;
		}
		int stunTicks = scaleTicks(60, modifiers);
		for (Mob foe : FighterSkills.foesNearLine(caster, start, dest, 2.5)) {
			hitFighter(caster, foe, 11.0F, modifiers);
			foe.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, stunTicks, 4));
			knockbackAway(start, foe, 0.9, 0.35);
		}
		caster.teleportTo(dest.x, dest.y, dest.z);
		caster.resetFallDistance();
		SpellEffectPayload.sendToNearby(
			level, SpellEffectPayload.KIND_BEAM, "juggernaut_charge",
			start.add(0.0, 0.9, 0.0), dest.add(0.0, 0.9, 0.0), 1.8F, WARLORD_IRON, 12, caster.getId()
		);
		level.sendParticles(ParticleTypes.CLOUD, dest.x, dest.y + 0.5, dest.z, 20, 0.8, 0.4, 0.8, 0.1);
		level.playSound(null, caster.blockPosition(), SoundEvents.RAVAGER_ATTACK, SoundSource.PLAYERS, 1.1F, 0.8F);
		return true;
	}

	/** Iron Tempest: 5-block spinning blade vortex pulling nearby foes inward and dealing heavy AoE ATK damage. */
	public static boolean applyIronTempest(
		final ServerPlayer caster, final @Nullable Mob target, final @Nullable Vec3 point,
		final SpellModifiers.CastModifiers modifiers
	) {
		if (!checkTier2(caster)) {
			return false;
		}
		ServerLevel level = (ServerLevel) caster.level();
		double radius = 5.0 * modifiers.radiusMultiplier();
		Vec3 center = caster.position();
		for (Mob foe : FighterSkills.foesAround(caster, radius)) {
			Vec3 toward = center.subtract(foe.position());
			Vec3 horiz = new Vec3(toward.x, 0.0, toward.z);
			if (horiz.lengthSqr() > 1.0E-4) {
				Vec3 pull = horiz.normalize().scale(Math.min(2.2, horiz.length() * 0.6));
				foe.setDeltaMovement(pull.x * 0.45, 0.2, pull.z * 0.45);
			}
			hitFighter(caster, foe, 13.5F, modifiers);
		}
		SpellEffectPayload.sendToNearby(
			level, SpellEffectPayload.KIND_VORTEX_RIBBONS, "iron_tempest",
			center, center.add(0.0, 1.0, 0.0), (float) radius, WARLORD_IRON, 18, caster.getId()
		);
		level.sendParticles(ParticleTypes.SWEEP_ATTACK, center.x, center.y + 1.0, center.z, 12, 2.0, 0.4, 2.0, 0.0);
		level.playSound(null, caster.blockPosition(), SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.PLAYERS, 1.3F, 0.65F);
		return true;
	}

	/** Executioner's Verdict: heavy overhead strike (+60% bonus damage if target < 40% HP). */
	public static boolean applyExecutionersVerdict(
		final ServerPlayer caster, final @Nullable Mob target, final @Nullable Vec3 point,
		final SpellModifiers.CastModifiers modifiers
	) {
		if (!checkTier2(caster)) {
			return false;
		}
		ServerLevel level = (ServerLevel) caster.level();
		Mob victim = target != null ? target : FighterSkills.rayFoe(caster, caster.getLookAngle(), 5.5);
		if (victim == null) {
			List<Mob> cone = FighterSkills.foesInCone(caster, 5.0, 60.0);
			if (!cone.isEmpty()) {
				victim = cone.get(0);
			}
		}
		if (victim == null) {
			return false;
		}
		float baseFlat = 15.0F;
		boolean execute = victim.getHealth() < victim.getMaxHealth() * 0.4F;
		float totalFlat = execute ? baseFlat * 1.6F : baseFlat;
		hitFighter(caster, victim, totalFlat, modifiers);
		Vec3 hitPos = victim.getBoundingBox().getCenter();
		SpellEffectPayload.sendToNearby(
			level, SpellEffectPayload.KIND_PILLAR, "executioners_verdict",
			hitPos.add(0.0, 3.0, 0.0), hitPos, 1.5F, WARLORD_CRIMSON, 14, caster.getId()
		);
		level.sendParticles(ParticleTypes.CRIT, hitPos.x, hitPos.y, hitPos.z, execute ? 30 : 16, 0.6, 0.6, 0.6, 0.2);
		level.playSound(null, victim.blockPosition(), SoundEvents.MACE_SMASH_GROUND_HEAVY, SoundSource.PLAYERS, 1.2F, execute ? 0.75F : 0.95F);
		return true;
	}

	/** Seismic Roar: 9-block radial war cry applying WEAKNESS II + SLOWNESS II + heavy knockback. */
	public static boolean applySeismicRoar(
		final ServerPlayer caster, final @Nullable Mob target, final @Nullable Vec3 point,
		final SpellModifiers.CastModifiers modifiers
	) {
		if (!checkTier2(caster)) {
			return false;
		}
		ServerLevel level = (ServerLevel) caster.level();
		double radius = 9.0 * modifiers.radiusMultiplier();
		int ticks = scaleTicks(140, modifiers);
		Vec3 center = caster.position();
		for (Mob foe : FighterSkills.foesAround(caster, radius)) {
			hitFighter(caster, foe, 6.0F, modifiers);
			foe.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, ticks, 1));
			foe.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, ticks, 1));
			knockbackAway(center, foe, 1.25, 0.4);
		}
		SpellEffectPayload.sendToNearby(
			level, SpellEffectPayload.KIND_SHOCKWAVE, "seismic_roar",
			center, center.add(0.0, 1.0, 0.0), (float) radius, WARLORD_GOLD, 18, caster.getId()
		);
		level.sendParticles(ParticleTypes.SONIC_BOOM, center.x, center.y + 1.0, center.z, 2, 0.5, 0.2, 0.5, 0.0);
		level.playSound(null, caster.blockPosition(), SoundEvents.WARDEN_SONIC_BOOM, SoundSource.PLAYERS, 0.9F, 0.85F);
		return true;
	}

	/** Colossus Guard: 6s parry/counter stance (RESISTANCE II + ABSORPTION III + immediate 5-block counter shockwave). */
	public static boolean applyColossusGuard(
		final ServerPlayer caster, final @Nullable Mob target, final @Nullable Vec3 point,
		final SpellModifiers.CastModifiers modifiers
	) {
		if (!checkTier2(caster)) {
			return false;
		}
		ServerLevel level = (ServerLevel) caster.level();
		int ticks = scaleDefensiveTicks(120, modifiers);
		caster.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, ticks, 1));
		caster.addEffect(new MobEffectInstance(MobEffects.ABSORPTION, ticks, 2));
		double radius = 5.0 * modifiers.radiusMultiplier();
		Vec3 center = caster.position();
		for (Mob foe : FighterSkills.foesAround(caster, radius)) {
			hitFighter(caster, foe, 9.0F, modifiers);
			knockbackAway(center, foe, 0.85, 0.3);
		}
		SpellEffectPayload.sendToNearby(
			level, SpellEffectPayload.KIND_SHIELD_PLATES, "colossus_guard",
			center, center.add(0.0, 1.0, 0.0), (float) radius, WARLORD_IRON, 22, caster.getId()
		);
		level.sendParticles(ParticleTypes.ENCHANTED_HIT, center.x, center.y + 1.0, center.z, 24, 1.5, 0.6, 1.5, 0.1);
		level.playSound(null, caster.blockPosition(), SoundEvents.SHIELD_BLOCK.value(), SoundSource.PLAYERS, 1.2F, 0.75F);
		return true;
	}

	/** Ruinous Tremor: 3 expanding shockwave rings (4b, 6b, 8b) dealing escalating physical AoE damage. */
	public static boolean applyRuinousTremor(
		final ServerPlayer caster, final @Nullable Mob target, final @Nullable Vec3 point,
		final SpellModifiers.CastModifiers modifiers
	) {
		if (!checkTier2(caster)) {
			return false;
		}
		ServerLevel level = (ServerLevel) caster.level();
		Vec3 center = caster.position();
		double[] rings = {4.0, 6.0, 8.0};
		float[] damages = {6.0F, 8.0F, 10.5F};
		for (int i = 0; i < rings.length; i++) {
			double radius = rings[i] * modifiers.radiusMultiplier();
			for (Mob foe : FighterSkills.foesAround(caster, radius)) {
				hitFighter(caster, foe, damages[i], modifiers);
				foe.setDeltaMovement(foe.getDeltaMovement().x, 0.35 + i * 0.1, foe.getDeltaMovement().z);
			}
			SpellEffectPayload.sendToNearby(
				level, SpellEffectPayload.KIND_SHOCKWAVE, "ruinous_tremor",
				center, center.add(0.0, 0.3, 0.0), (float) radius, WARLORD_EARTH, 12 + i * 4, caster.getId() + i
			);
		}
		level.sendParticles(ParticleTypes.EXPLOSION, center.x, center.y + 0.5, center.z, 8, 2.5, 0.3, 2.5, 0.05);
		level.playSound(null, caster.blockPosition(), SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS, 1.1F, 0.65F);
		return true;
	}

	/** Warlord's Wrath: 10s berserk (STRENGTH III, HASTE II, SPEED I, RESISTANCE I + crimson VFX). */
	public static boolean applyWarlordsWrath(
		final ServerPlayer caster, final @Nullable Mob target, final @Nullable Vec3 point,
		final SpellModifiers.CastModifiers modifiers
	) {
		if (!checkTier2(caster)) {
			return false;
		}
		ServerLevel level = (ServerLevel) caster.level();
		int ticks = scaleDefensiveTicks(200, modifiers);
		caster.addEffect(new MobEffectInstance(MobEffects.STRENGTH, ticks, 2));
		caster.addEffect(new MobEffectInstance(MobEffects.HASTE, ticks, 1));
		caster.addEffect(new MobEffectInstance(MobEffects.SPEED, ticks, 0));
		caster.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, ticks, 0));
		Vec3 pos = caster.position();
		SpellEffectPayload.sendToNearby(
			level, SpellEffectPayload.KIND_FLARE, "warlords_wrath",
			pos, pos.add(0.0, 2.0, 0.0), 3.0F, WARLORD_CRIMSON, 20, caster.getId()
		);
		level.sendParticles(ParticleTypes.ANGRY_VILLAGER, pos.x, pos.y + 1.5, pos.z, 14, 0.8, 0.6, 0.8, 0.05);
		level.sendParticles(ParticleTypes.FLAME, pos.x, pos.y + 1.0, pos.z, 24, 0.7, 0.8, 0.7, 0.08);
		level.playSound(null, caster.blockPosition(), SoundEvents.ENDER_DRAGON_GROWL, SoundSource.PLAYERS, 0.9F, 0.9F);
		return true;
	}

	// =========================================================================
	// 12 DEADEYE SKILLS (ARCHER Tier-2)
	// =========================================================================

	/** Starfall Barrage: untargeted 7-block rain of piercing astral arrows (heavy DEX+ATK AoE damage). */
	public static boolean applyStarfallBarrage(
		final ServerPlayer caster, final @Nullable Mob target, final @Nullable Vec3 point,
		final SpellModifiers.CastModifiers modifiers
	) {
		if (!checkDeadeye(caster, 3)) {
			return false;
		}
		ServerLevel level = (ServerLevel) caster.level();
		Vec3 center = resolveAreaCenter(caster, target, point, 14.0);
		double radius = 7.0 * modifiers.radiusMultiplier();
		for (Mob foe : foesAroundPoint(level, center, radius)) {
			hitArcher(caster, foe, 13.0F, modifiers);
		}
		SpellEffectPayload.sendToNearby(
			level, SpellEffectPayload.KIND_RAIN_STREAKS, "starfall_barrage",
			center, center.add(0.0, 4.0, 0.0), (float) radius, DEADEYE_ASTRAL, 22, caster.getId()
		);
		level.sendParticles(ParticleTypes.END_ROD, center.x, center.y + 3.0, center.z, 36, 3.0, 1.5, 3.0, 0.08);
		level.playSound(null, caster.blockPosition(), SoundEvents.ARROW_SHOOT, SoundSource.PLAYERS, 1.2F, 1.3F);
		level.playSound(null, caster.blockPosition(), SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 1.1F, 1.2F);
		return true;
	}

	/** Phantom Snipe: 28-block hitscan piercing rail-shot (DEX+ATK scaling, +50% crit bonus on full-HP or <35% HP foes, KIND_BEAM cyan trail). */
	public static boolean applyPhantomSnipe(
		final ServerPlayer caster, final @Nullable Mob target, final @Nullable Vec3 point,
		final SpellModifiers.CastModifiers modifiers
	) {
		if (!checkDeadeye(caster, 1)) {
			return false;
		}
		ServerLevel level = (ServerLevel) caster.level();
		double range = 28.0 * modifiers.radiusMultiplier();
		Vec3 start = caster.getEyePosition();
		Vec3 dir = target != null
			? target.getBoundingBox().getCenter().subtract(start).normalize()
			: caster.getLookAngle().normalize();
		Vec3 end = start.add(dir.scale(range));

		List<Mob> struck = FighterSkills.rayFoes(caster, dir, range);
		if (target != null && !struck.contains(target) && target.isAlive()) {
			struck = new ArrayList<>(struck);
			struck.add(0, target);
		}
		for (Mob foe : struck) {
			boolean crit = foe.getHealth() >= foe.getMaxHealth() * 0.99F
				|| foe.getHealth() < foe.getMaxHealth() * 0.35F;
			float flat = crit ? 21.0F : 14.0F;
			hitArcher(caster, foe, flat, modifiers);
		}
		SpellEffectPayload.sendToNearby(
			level, SpellEffectPayload.KIND_BEAM, "phantom_snipe",
			start, end, 0.5F, DEADEYE_CYAN, 14, caster.getId()
		);
		level.playSound(null, caster.blockPosition(), SoundEvents.CROSSBOW_SHOOT, SoundSource.PLAYERS, 1.3F, 1.5F);
		return true;
	}

	/** Gale Step: 7-block directional dash + drops a 5-block wind-snare (SLOWNESS IV) behind caster + grants STRENGTH II. */
	public static boolean applyGaleStep(
		final ServerPlayer caster, final @Nullable Mob target, final @Nullable Vec3 point,
		final SpellModifiers.CastModifiers modifiers
	) {
		if (!checkDeadeye(caster, 1)) {
			return false;
		}
		ServerLevel level = (ServerLevel) caster.level();
		Vec3 origin = caster.position();
		Vec3 dir = horizontalLook(caster);
		double dash = 7.0 * modifiers.radiusMultiplier();
		Vec3 dest = FighterSkills.lastSafeSpot(caster, dir, dash);
		if (dest != null) {
			caster.teleportTo(dest.x, dest.y, dest.z);
			caster.resetFallDistance();
		} else {
			dest = origin;
		}
		int buffTicks = scaleDefensiveTicks(120, modifiers);
		int snareTicks = scaleTicks(80, modifiers);
		caster.addEffect(new MobEffectInstance(MobEffects.STRENGTH, buffTicks, 1));

		double snareRadius = 5.0 * modifiers.radiusMultiplier();
		for (Mob foe : foesAroundPoint(level, origin, snareRadius)) {
			foe.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, snareTicks, 3));
		}
		SpellEffectPayload.sendToNearby(
			level, SpellEffectPayload.KIND_VORTEX_RIBBONS, "gale_dash",
			origin, dest, (float) snareRadius, DEADEYE_GALE, 16, caster.getId()
		);
		level.sendParticles(ParticleTypes.GUST, origin.x, origin.y + 0.5, origin.z, 6, 1.0, 0.3, 1.0, 0.05);
		level.playSound(null, caster.blockPosition(), SoundEvents.WIND_CHARGE_BURST.value(), SoundSource.PLAYERS, 1.1F, 1.25F);
		return true;
	}

	/** Ricochet Shot: chains between up to 5 foes within 8 blocks (+15% damage per bounce, KIND_BEAM between targets). */
	public static boolean applyRicochetShot(
		final ServerPlayer caster, final @Nullable Mob target, final @Nullable Vec3 point,
		final SpellModifiers.CastModifiers modifiers
	) {
		if (!checkDeadeye(caster, 1)) {
			return false;
		}
		ServerLevel level = (ServerLevel) caster.level();
		Mob current = target != null ? target : FighterSkills.rayFoe(caster, caster.getLookAngle(), 20.0);
		if (current == null) {
			List<Mob> nearby = FighterSkills.foesAround(caster, 12.0);
			if (!nearby.isEmpty()) {
				current = nearby.get(0);
			}
		}
		if (current == null) {
			return false;
		}

		Set<UUID> visited = new HashSet<>();
		Vec3 prevPos = caster.getEyePosition();
		double bounceRange = 8.0 * modifiers.radiusMultiplier();
		float baseFlat = 10.0F;

		for (int bounce = 0; bounce < 5 && current != null; bounce++) {
			visited.add(current.getUUID());
			float dmg = baseFlat * (1.0F + 0.15F * bounce);
			hitArcher(caster, current, dmg, modifiers);
			Vec3 currPos = current.getBoundingBox().getCenter();
			SpellEffectPayload.sendToNearby(
				level, SpellEffectPayload.KIND_BEAM, "ricochet_shot",
				prevPos, currPos, 0.35F, DEADEYE_CYAN, 10, caster.getId() + bounce
			);
			prevPos = currPos;

			final Vec3 anchor = currPos;
			current = level.getEntitiesOfClass(
				Mob.class,
				current.getBoundingBox().inflate(bounceRange),
				c -> c.isAlive() && Friends.isFoe(c) && !visited.contains(c.getUUID())
					&& c.position().distanceToSqr(anchor) <= bounceRange * bounceRange
			).stream()
				.min(Comparator.comparingDouble(c -> c.position().distanceToSqr(anchor)))
				.orElse(null);
		}
		level.playSound(null, caster.blockPosition(), SoundEvents.ARROW_HIT, SoundSource.PLAYERS, 1.1F, 1.35F);
		return true;
	}

	/** Frostfang Trap: 5-block ground frost snare at point (SLOWNESS V + GLOWING + cold damage). */
	public static boolean applyFrostfangTrap(
		final ServerPlayer caster, final @Nullable Mob target, final @Nullable Vec3 point,
		final SpellModifiers.CastModifiers modifiers
	) {
		if (!checkDeadeye(caster, 1)) {
			return false;
		}
		ServerLevel level = (ServerLevel) caster.level();
		Vec3 center = resolveAreaCenter(caster, target, point, 12.0);
		double radius = 5.0 * modifiers.radiusMultiplier();
		int snareTicks = scaleTicks(100, modifiers);
		for (Mob foe : foesAroundPoint(level, center, radius)) {
			hitArcher(caster, foe, 9.5F, modifiers);
			foe.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, snareTicks, 4));
			foe.addEffect(new MobEffectInstance(MobEffects.GLOWING, snareTicks, 0));
			foe.setTicksFrozen(Math.min(foe.getTicksRequiredToFreeze() + 80, 220));
		}
		SpellEffectPayload.sendToNearby(
			level, SpellEffectPayload.KIND_SHOCKWAVE, "frostfang_trap",
			center, center.add(0.0, 0.5, 0.0), (float) radius, DEADEYE_FROST, 18, caster.getId()
		);
		level.sendParticles(ParticleTypes.SNOWFLAKE, center.x, center.y + 0.5, center.z, 32, 2.0, 0.5, 2.0, 0.06);
		level.playSound(null, caster.blockPosition(), SoundEvents.GLASS_BREAK, SoundSource.PLAYERS, 1.0F, 1.4F);
		return true;
	}

	/** Tempest Fan: wide 9-arrow cone volley (10b) with knockback and WITHER I bleed. */
	public static boolean applyTempestFan(
		final ServerPlayer caster, final @Nullable Mob target, final @Nullable Vec3 point,
		final SpellModifiers.CastModifiers modifiers
	) {
		if (!checkDeadeye(caster, 3)) {
			return false;
		}
		ServerLevel level = (ServerLevel) caster.level();
		double range = 10.0 * modifiers.radiusMultiplier();
		int bleedTicks = scaleTicks(80, modifiers);
		Vec3 origin = caster.position();
		for (Mob foe : FighterSkills.foesInCone(caster, range, 55.0)) {
			hitArcher(caster, foe, 10.5F, modifiers);
			knockbackAway(origin, foe, 0.75, 0.25);
			foe.addEffect(new MobEffectInstance(MobEffects.WITHER, bleedTicks, 0));
		}
		Vec3 start = caster.getEyePosition();
		Vec3 end = start.add(horizontalLook(caster).scale(range));
		SpellEffectPayload.sendToNearby(
			level, SpellEffectPayload.KIND_CRESCENT, "tempest_fan",
			start, end, (float) range, DEADEYE_GALE, 12, caster.getId()
		);
		level.sendParticles(ParticleTypes.CRIT, end.x, end.y, end.z, 18, 2.0, 0.5, 2.0, 0.1);
		level.playSound(null, caster.blockPosition(), SoundEvents.ARROW_SHOOT, SoundSource.PLAYERS, 1.2F, 1.1F);
		return true;
	}

	/** Hunter's Mark: 6-block mark (GLOWING + WEAKNESS II + SLOWNESS I for 10s + burst damage). */
	public static boolean applyHuntersMark(
		final ServerPlayer caster, final @Nullable Mob target, final @Nullable Vec3 point,
		final SpellModifiers.CastModifiers modifiers
	) {
		if (!checkDeadeye(caster, 1)) {
			return false;
		}
		ServerLevel level = (ServerLevel) caster.level();
		Vec3 center = resolveAreaCenter(caster, target, point, 16.0);
		double radius = 6.0 * modifiers.radiusMultiplier();
		int ticks = scaleTicks(200, modifiers);
		for (Mob foe : foesAroundPoint(level, center, radius)) {
			hitArcher(caster, foe, 8.5F, modifiers);
			foe.addEffect(new MobEffectInstance(MobEffects.GLOWING, ticks, 0));
			foe.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, ticks, 1));
			foe.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, ticks, 0));
		}
		SpellEffectPayload.sendToNearby(
			level, SpellEffectPayload.KIND_FLARE, "deadeye_mark",
			center, center.add(0.0, 1.5, 0.0), (float) radius, DEADEYE_CYAN, 16, caster.getId()
		);
		level.sendParticles(ParticleTypes.GLOW, center.x, center.y + 1.0, center.z, 24, 2.0, 0.8, 2.0, 0.05);
		level.playSound(null, caster.blockPosition(), SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 1.1F, 1.5F);
		return true;
	}

	/** Skyward Vault: launches caster upward with SLOW_FALLING (5s) + fires a 5-block explosive blast at takeoff point. */
	public static boolean applySkywardVault(
		final ServerPlayer caster, final @Nullable Mob target, final @Nullable Vec3 point,
		final SpellModifiers.CastModifiers modifiers
	) {
		if (!checkDeadeye(caster, 1)) {
			return false;
		}
		ServerLevel level = (ServerLevel) caster.level();
		Vec3 takeoff = caster.position();
		int slowFallTicks = scaleDefensiveTicks(100, modifiers);
		caster.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING, slowFallTicks, 0));
		Vec3 back = horizontalLook(caster).scale(-0.45);
		caster.setDeltaMovement(back.x, 1.15, back.z);
		caster.needsSync = true;

		double radius = 5.0 * modifiers.radiusMultiplier();
		for (Mob foe : foesAroundPoint(level, takeoff, radius)) {
			hitArcher(caster, foe, 11.5F, modifiers);
			knockbackAway(takeoff, foe, 0.9, 0.45);
		}
		SpellEffectPayload.sendToNearby(
			level, SpellEffectPayload.KIND_VORTEX_RIBBONS, "skyward_vault",
			takeoff, takeoff.add(0.0, 2.5, 0.0), (float) radius, DEADEYE_GALE, 16, caster.getId()
		);
		level.sendParticles(ParticleTypes.EXPLOSION, takeoff.x, takeoff.y + 0.4, takeoff.z, 6, 1.2, 0.3, 1.2, 0.05);
		level.playSound(null, caster.blockPosition(), SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS, 1.0F, 1.2F);
		return true;
	}

	/** Venomous Rain: 6-block toxic volley (POISON II + WEAKNESS I for 6s + AoE damage). */
	public static boolean applyVenomousRain(
		final ServerPlayer caster, final @Nullable Mob target, final @Nullable Vec3 point,
		final SpellModifiers.CastModifiers modifiers
	) {
		if (!checkDeadeye(caster, 3)) {
			return false;
		}
		ServerLevel level = (ServerLevel) caster.level();
		Vec3 center = resolveAreaCenter(caster, target, point, 14.0);
		double radius = 6.0 * modifiers.radiusMultiplier();
		int ticks = scaleTicks(120, modifiers);
		for (Mob foe : foesAroundPoint(level, center, radius)) {
			hitArcher(caster, foe, 9.5F, modifiers);
			foe.addEffect(new MobEffectInstance(MobEffects.POISON, ticks, 1));
			foe.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, ticks, 0));
		}
		SpellEffectPayload.sendToNearby(
			level, SpellEffectPayload.KIND_RAIN_STREAKS, "venomous_rain",
			center, center.add(0.0, 2.5, 0.0), (float) radius, DEADEYE_VENOM, 22, caster.getId()
		);
		level.sendParticles(ParticleTypes.SNEEZE, center.x, center.y + 1.5, center.z, 30, 2.2, 1.0, 2.2, 0.05);
		level.playSound(null, caster.blockPosition(), SoundEvents.SPLASH_POTION_BREAK, SoundSource.PLAYERS, 1.1F, 0.9F);
		return true;
	}

	/** Astral Hawk: swooping spectral strike hitting up to 4 foes within 18 blocks with DEX-scaled damage + GLOWING mark. */
	public static boolean applyAstralHawk(
		final ServerPlayer caster, final @Nullable Mob target, final @Nullable Vec3 point,
		final SpellModifiers.CastModifiers modifiers
	) {
		if (!checkDeadeye(caster, 2)) {
			return false;
		}
		ServerLevel level = (ServerLevel) caster.level();
		double range = 18.0 * modifiers.radiusMultiplier();
		List<Mob> candidates = FighterSkills.foesAround(caster, range).stream()
			.sorted(Comparator.comparingDouble(m -> m.distanceToSqr(caster)))
			.limit(4)
			.toList();
		if (candidates.isEmpty() && target != null && target.isAlive()) {
			candidates = List.of(target);
		}
		int glowTicks = scaleTicks(160, modifiers);
		Vec3 prev = caster.getEyePosition().add(0.0, 1.5, 0.0);
		int index = 0;
		for (Mob foe : candidates) {
			hitArcher(caster, foe, 12.0F, modifiers);
			foe.addEffect(new MobEffectInstance(MobEffects.GLOWING, glowTicks, 0));
			Vec3 curr = foe.getBoundingBox().getCenter();
			SpellEffectPayload.sendToNearby(
				level, SpellEffectPayload.KIND_CHAIN, "astral_hawk",
				prev, curr, 0.6F, DEADEYE_ASTRAL, 14, caster.getId() + index++
			);
			prev = curr;
		}
		level.playSound(null, caster.blockPosition(), SoundEvents.PHANTOM_SWOOP, SoundSource.PLAYERS, 1.2F, 1.3F);
		return true;
	}

	/** Piercing Gale: 14-block wide wind-blade crescent cutting all foes in a 3-block-wide line with knockback. */
	public static boolean applyPiercingGale(
		final ServerPlayer caster, final @Nullable Mob target, final @Nullable Vec3 point,
		final SpellModifiers.CastModifiers modifiers
	) {
		if (!checkDeadeye(caster, 2)) {
			return false;
		}
		ServerLevel level = (ServerLevel) caster.level();
		Vec3 dir = horizontalLook(caster);
		double length = 14.0 * modifiers.radiusMultiplier();
		Vec3 start = caster.position();
		Vec3 end = start.add(dir.scale(length));
		for (Mob foe : FighterSkills.foesNearLine(caster, start, end, 1.5)) {
			hitArcher(caster, foe, 11.5F, modifiers);
			foe.setDeltaMovement(dir.x * 0.8, 0.3, dir.z * 0.8);
		}
		SpellEffectPayload.sendToNearby(
			level, SpellEffectPayload.KIND_CRESCENT, "piercing_gale",
			start.add(0.0, 1.0, 0.0), end.add(0.0, 1.0, 0.0), 3.0F, DEADEYE_GALE, 14, caster.getId()
		);
		level.sendParticles(ParticleTypes.GUST, end.x, end.y + 1.0, end.z, 8, 1.0, 0.4, 1.0, 0.05);
		level.playSound(null, caster.blockPosition(), SoundEvents.WIND_CHARGE_BURST.value(), SoundSource.PLAYERS, 1.2F, 1.05F);
		return true;
	}

	/** Deadeye Focus: 8s hyper-focus (STRENGTH II, SPEED II, HASTE II, NIGHT_VISION + cyan aura). */
	public static boolean applyDeadeyeFocus(
		final ServerPlayer caster, final @Nullable Mob target, final @Nullable Vec3 point,
		final SpellModifiers.CastModifiers modifiers
	) {
		if (!checkDeadeye(caster, 1)) {
			return false;
		}
		ServerLevel level = (ServerLevel) caster.level();
		int ticks = scaleDefensiveTicks(160, modifiers);
		caster.addEffect(new MobEffectInstance(MobEffects.STRENGTH, ticks, 1));
		caster.addEffect(new MobEffectInstance(MobEffects.SPEED, ticks, 1));
		caster.addEffect(new MobEffectInstance(MobEffects.HASTE, ticks, 1));
		caster.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, ticks, 0));
		Vec3 pos = caster.position();
		SpellEffectPayload.sendToNearby(
			level, SpellEffectPayload.KIND_FLARE, "deadeye_focus",
			pos, pos.add(0.0, 2.0, 0.0), 2.5F, DEADEYE_CYAN, 20, caster.getId()
		);
		level.sendParticles(ParticleTypes.END_ROD, pos.x, pos.y + 1.2, pos.z, 22, 0.7, 0.8, 0.7, 0.06);
		level.playSound(null, caster.blockPosition(), SoundEvents.BEACON_ACTIVATE, SoundSource.PLAYERS, 0.9F, 1.4F);
		return true;
	}

	// =========================================================================
	// HELPERS
	// =========================================================================

	private static void hitFighter(
		final ServerPlayer caster, final Mob foe, final float flat, final SpellModifiers.CastModifiers modifiers
	) {
		if (foe.damageCooldownTime > 0) {
			foe.damageCooldownTime = 0;
		}
		float damage = RpgBridge.skillDamage(caster, School.FIGHTER, flat, modifiers.powerMultiplier());
		foe.hurtServer((ServerLevel) caster.level(), RpgBridge.skillSource(caster), damage);
	}

	private static void hitArcher(
		final ServerPlayer caster, final Mob foe, final float flat, final SpellModifiers.CastModifiers modifiers
	) {
		if (foe.damageCooldownTime > 0) {
			foe.damageCooldownTime = 0;
		}
		double factor = ArcherSkills.eagleEyeFactor(caster) * ArcherSkills.quiverDamageFactor(caster);
		float damage = (float) (RpgBridge.skillDamage(caster, School.ARCHER, flat, modifiers.powerMultiplier()) * factor);
		foe.hurtServer((ServerLevel) caster.level(), RpgBridge.skillSource(caster), damage);
	}

	private static Vec3 horizontalLook(final ServerPlayer caster) {
		Vec3 look = caster.getLookAngle();
		Vec3 horiz = new Vec3(look.x, 0.0, look.z);
		return horiz.lengthSqr() < 1.0E-6 ? new Vec3(0.0, 0.0, 1.0) : horiz.normalize();
	}

	private static Vec3 resolveAreaCenter(
		final ServerPlayer caster, final @Nullable Mob target, final @Nullable Vec3 point, final double forwardFallback
	) {
		if (point != null) {
			return point;
		}
		if (target != null) {
			return target.position();
		}
		return caster.position().add(horizontalLook(caster).scale(forwardFallback * 0.5));
	}

	private static List<Mob> foesAroundPoint(final ServerLevel level, final Vec3 center, final double radius) {
		AABB box = new AABB(
			center.x - radius, center.y - radius, center.z - radius,
			center.x + radius, center.y + radius, center.z + radius
		);
		return level.getEntitiesOfClass(
			Mob.class,
			box,
			candidate -> candidate.isAlive() && Friends.isFoe(candidate)
				&& candidate.position().distanceToSqr(center) <= radius * radius
		);
	}

	private static void knockbackAway(
		final Vec3 origin, final Mob foe, final double horizontalStrength, final double up
	) {
		Vec3 away = foe.position().subtract(origin);
		Vec3 horizontal = new Vec3(away.x, 0.0, away.z);
		if (horizontal.lengthSqr() > 1.0E-6) {
			horizontal = horizontal.normalize();
		}
		foe.setDeltaMovement(horizontal.x * horizontalStrength, up, horizontal.z * horizontalStrength);
	}

	private static int scaleTicks(final int baseTicks, final SpellModifiers.CastModifiers modifiers) {
		return Math.max(20, (int) Math.round(baseTicks * modifiers.durationMultiplier()));
	}

	private static int scaleDefensiveTicks(final int baseTicks, final SpellModifiers.CastModifiers modifiers) {
		return Math.max(20, (int) Math.round(baseTicks * modifiers.defensiveDurationMultiplier()));
	}
}
