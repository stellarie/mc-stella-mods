package com.stella.rpg;

import com.stella.rpg.roll.Affix;
import com.stella.rpg.job.AscensionTrial;
import com.stella.rpg.job.DoubleStrike;
import com.stella.rpg.job.JobItems;
import com.stella.rpg.job.Jobs;
import com.stella.rpg.job.Tier2Passives;
import com.stella.rpg.roll.Affixes;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;

public final class RpgCombat {
	@FunctionalInterface
	public interface Roller {
		boolean roll(LivingEntity attacker, RandomSource random, double chance);
	}

	@FunctionalInterface
	public interface DiceRoller {
		int roll(LivingEntity attacker, RandomSource random, RpgDice.Dice dice);
	}

	/** The tag the spells mod puts on a summoned servant. Its spell amount comes from the master's MATK. */
	public static final String SUMMONED_TAG = "mod-stella-spells.summoned";
	private static final int STATUS_STEP = 10;
	private static final double EFFECT_PERCENT = 0.10;
	private static final DiceRoller FAIR_DICE = RpgCombat::fairRoll;
	/** The victim of a critical hit while its hurt call runs, so scaleIncoming can apply LUK. */
	private static final ThreadLocal<LivingEntity> CRIT_VICTIM = new ThreadLocal<>();
	/** Casters whose last spell crit, with the game tick of the roll. The next magic hit they cause that tick is a crit. */
	private static final Map<UUID, Long> SPELL_CRITS = new ConcurrentHashMap<>();
	private static final int SPELL_CRIT_PRUNE = 64;
	private static volatile DiceRoller diceRoller = FAIR_DICE;
	private static Player swinger;
	private static float swingStrength = 1.0F;

	private static final Roller FAIR = (attacker, random, chance) -> chance > 0.0 && random.nextDouble() < chance;
	private static volatile Roller roller = FAIR;
	/** The share of armor and toughness a critical hit ignores. */
	public static final double CRIT_ARMOR_PEN_CAP = 0.55;
	/** The maximum combined damage reduction share from REDUCTION_PCT affixes. */
	public static final double REDUCTION_PCT_CAP = 0.75;
	/** An attacker with Nausea misses this share of its attacks, for no damage. */
	public static final double NAUSEA_FUMBLE_CHANCE = 0.70;
	private static volatile Roller fumbleRoller = FAIR;

	private RpgCombat() {
	}

	/** A fair roll where each die is a maximum with the chance DEX gives. */
	static int fairRoll(final LivingEntity attacker, final RandomSource random, final RpgDice.Dice dice) {
		return dice.roll(random, RpgCurve.dexMaxRollChance(StatBonuses.effective(attacker, Stat.DEX)));
	}

	public static void setFumbleRoller(final Roller newRoller) {
		fumbleRoller = newRoller == null ? FAIR : newRoller;
	}

	/** True when the attacker has Nausea and this attack fails. */
	public static boolean fumbles(final LivingEntity attacker) {
		return attacker.hasEffect(MobEffects.NAUSEA) && fumbleRoller.roll(attacker, attacker.getRandom(), NAUSEA_FUMBLE_CHANCE);
	}

	public static void setRoller(final Roller newRoller) {
		roller = newRoller == null ? FAIR : newRoller;
	}

	public static void setDiceRoller(final DiceRoller newRoller) {
		diceRoller = newRoller == null ? FAIR_DICE : newRoller;
	}

	public static void beginAttack(final Player player, final float strength) {
		swinger = player;
		swingStrength = strength;
	}

	public static void endAttack(final Player player) {
		if (swinger == player) {
			swinger = null;
			swingStrength = 1.0F;
		}
	}

	public static double chargeFactor(final float strength) {
		return 0.2 + strength * strength * 0.8;
	}

	public static float scaleOutgoing(final LivingEntity victim, final DamageSource source, final float amount) {
		if (PercentEffects.inFixedHit() || isFixedHit(source) || !(source.getEntity() instanceof LivingEntity attacker)
			|| !(attacker instanceof ServerPlayer || attacker instanceof Mob)) {
			return amount;
		}
		if (CRIT_VICTIM.get() == victim) {
			CRIT_VICTIM.remove();
		}
		if (fumbles(attacker)) {
			return 0.0F;
		}
		double scaled = amount;
		Entity direct = source.getDirectEntity();
		if (isMelee(source)) {
			double charge = attacker instanceof Player player && swinger == player ? chargeFactor(swingStrength) : 1.0;
			if (attacker instanceof ServerPlayer fighter && source.is(DamageTypes.PLAYER_ATTACK)) {
				DoubleStrike.note(fighter, victim, amount, swinger == fighter ? swingStrength : 1.0F);
			}
			scaled += dice(attacker, attacker.getMainHandItem(), Stat.STR, false) * charge
				+ statusAtk(StatBonuses.effective(attacker, Stat.STR));
		} else if (source.is(DamageTypeTags.IS_PROJECTILE) && direct instanceof Projectile projectile
			&& projectile.getOwner() == attacker) {
			ItemStack weapon = source.getWeaponItem() != null ? source.getWeaponItem() : attacker.getMainHandItem();
			scaled += dice(attacker, weapon, Stat.DEX, true) + statusAtk(StatBonuses.effective(attacker, Stat.DEX));
		} else if (attacker instanceof Mob && source.is(DamageTypes.INDIRECT_MAGIC)) {
			if (attacker.entityTags().contains(SUMMONED_TAG)) {
				return amount;
			}
			// The mobs mod already scaled the hit by level; INT adds its percent.
			double hit = amount * (1.0 + RpgSpells.mobMatkPercent(attacker)) * levelGap((Mob) attacker, victim);
			if (rollCrit(attacker)) {
				CRIT_VICTIM.set(victim);
				hit *= CritBonuses.critMultiplier(attacker);
			}
			return (float) hit;
		} else {
			return amount;
		}
		scaled += Affixes.total(attacker, Affix.DAMAGE_FLAT) / RpgScale.k();
		scaled *= damageFactor(attacker);
		if (attacker instanceof ServerPlayer sp) {
			scaled *= Jobs.of(sp).atkMatkGrowthMultiplier();
		}
		if (isMelee(source)) {
			scaled *= JobItems.meleeFactor(attacker, victim);
			if (attacker instanceof ServerPlayer sp) {
				scaled *= Tier2Passives.onWarlordMeleeHit(sp);
			}
		}
		double deadeyeCritBonus = 0.0;
		if (source.is(DamageTypeTags.IS_PROJECTILE) && attacker instanceof ServerPlayer sp) {
			deadeyeCritBonus = Tier2Passives.onDeadeyeProjectileHit(sp);
		}
		if (attacker instanceof Mob mob) {
			scaled *= levelGap(mob, victim);
		}
		double chance = RpgCurve.critChance(StatBonuses.effective(attacker, Stat.LUK));
		if (roller.roll(attacker, attacker.getRandom(), chance)) {
			scaled *= (CritBonuses.critMultiplier(attacker) + deadeyeCritBonus);
			CRIT_VICTIM.set(victim);
			if (attacker instanceof ServerPlayer) {
				emitCritSpark(victim);
			}
		}
		return AscensionTrial.modifyIncomingDamage(victim, (float) scaled);
	}

	private static void emitCritSpark(final LivingEntity victim) {
		if (victim.level() instanceof ServerLevel serverLevel) {
			serverLevel.sendParticles(ParticleTypes.END_ROD, victim.getX(), victim.getY(0.6), victim.getZ(), 6, 0.25, 0.25, 0.25, 0.06);
			serverLevel.playSound(null, victim.blockPosition(), SoundEvents.AMETHYST_CLUSTER_HIT, SoundSource.PLAYERS, 0.35F, 1.6F);
		}
	}

	/** A projectile with this tag deals the amount another mod set: the dice, the status ATK and the crit roll skip it. */
	public static final String FIXED_HIT_TAG = "mod-stella-rpg.fixed_hit";

	private static boolean isFixedHit(final DamageSource source) {
		Entity direct = source.getDirectEntity();
		return direct != null && direct.entityTags().contains(FIXED_HIT_TAG);
	}

	/** Rolls the dice with the active dice roller, so a test roller applies. */
	static int rollDice(final LivingEntity attacker, final RpgDice.Dice dice) {
		return diceRoller.roll(attacker, attacker.getRandom(), dice);
	}

	/** Rolls a critical hit with the LUK chance of the attacker plus the registered bonuses. A spell uses it. */
	static boolean rollCrit(final LivingEntity attacker) {
		double chance = RpgCurve.critChance(StatBonuses.effective(attacker, Stat.LUK)) + StaffMatk.heldEffect(attacker, StaffMatk.CRIT)
			+ CritBonuses.chanceBonus(attacker);
		return roller.roll(attacker, attacker.getRandom(), chance);
	}

	/** Records the result of a spell crit roll. The magic hit of that caster in the same tick then counts as a crit. */
	static void markSpellCrit(final LivingEntity caster, final boolean crit) {
		long now = caster.level().getGameTime();
		if (!crit) {
			SPELL_CRITS.remove(caster.getUUID());
			return;
		}
		if (SPELL_CRITS.size() > SPELL_CRIT_PRUNE) {
			SPELL_CRITS.values().removeIf(tick -> tick < now);
		}
		SPELL_CRITS.put(caster.getUUID(), now);
	}

	private static boolean spellCrit(final DamageSource source) {
		if (!isMagic(source) || !(source.getEntity() instanceof LivingEntity caster)) {
			return false;
		}
		Long tick = SPELL_CRITS.get(caster.getUUID());
		return tick != null && tick == caster.level().getGameTime();
	}

	/** True for a weapon crit in progress on the victim, or a spell crit of the attacker this tick. */
	public static boolean isCrit(final LivingEntity victim, final DamageSource source) {
		return critPending(victim) || spellCrit(source);
	}

	/** A mob hit on a player gains a share for each full block of threat levels above the player's level. */
	private static double levelGap(final Mob attacker, final LivingEntity victim) {
		if (!(victim instanceof ServerPlayer player)) {
			return 1.0;
		}
		RpgConfig.ScalingRules rules = RpgConfigStore.current().scaling();
		int gap = MobsBridge.threat(attacker) - player.experienceLevel;
		return gap <= 0 ? 1.0 : 1.0 + rules.gapPercent() * (gap / rules.gapLevelStep());
	}

	/** Ends the critical hit of a victim. The hurt call of that victim runs this when it returns. */
	public static void endHurt(final LivingEntity victim) {
		if (CRIT_VICTIM.get() == victim) {
			CRIT_VICTIM.remove();
		}
	}

	public static boolean critPending(final LivingEntity victim) {
		return CRIT_VICTIM.get() == victim;
	}

	/** The share of armor and toughness a hit ignores. A crit ignores up to {@link #CRIT_ARMOR_PEN_CAP}. A mob uses the mobs mod piercing. */
	public static double armorIgnored(final LivingEntity victim, final DamageSource source) {
		if (isCrit(victim, source)) {
			return CRIT_ARMOR_PEN_CAP;
		}
		if (!(source.getEntity() instanceof LivingEntity attacker) || attacker instanceof Mob
			|| !(isMelee(source) || source.is(DamageTypeTags.IS_PROJECTILE))) {
			return 0.0;
		}
		RpgConfig.MagicRules rules = RpgConfigStore.current().magic();
		double job = isMelee(source) ? JobItems.armorPenetration(attacker) : 0.0;
		return Math.min(rules.armorPenCap(), rules.armorPenBase() + Affixes.total(attacker, Affix.ARMOR_PEN) + job);
	}

	/** Ragnarok status ATK, in vanilla units: the stat plus the square of a tenth of it, divided by K. */
	public static double statusAtk(final int stat) {
		int step = stat / STATUS_STEP;
		return (stat + step * step) * StatMilestones.factor(stat) / RpgScale.k();
	}

	/** Damage affixes and Strength add. Weakness subtracts. The result is never below 0. */
	public static double damageFactor(final LivingEntity attacker) {
		double percent = Affixes.total(attacker, Affix.DAMAGE_PCT) + EFFECT_PERCENT * (level(attacker, MobEffects.STRENGTH)
			- level(attacker, MobEffects.WEAKNESS));
		return Math.max(0.0, 1.0 + percent);
	}

	private static int level(final LivingEntity entity, final Holder<MobEffect> effect) {
		MobEffectInstance instance = entity.getEffect(effect);
		return instance == null ? 0 : instance.getAmplifier() + 1;
	}

	/** Magic, indirect magic, and the magic tag. The poison tick has its own type and is not in them. */
	static boolean isMagic(final DamageSource source) {
		return source.is(DamageTypes.MAGIC) || source.is(DamageTypes.INDIRECT_MAGIC) || source.is(RpgDamageTypes.MAGIC);
	}

	private static boolean isMelee(final DamageSource source) {
		// Spears and mace smashes carry their own types.
		return source.is(DamageTypes.PLAYER_ATTACK) || source.is(DamageTypes.SPEAR) || source.is(DamageTypes.MACE_SMASH)
			|| source.is(DamageTypes.MOB_ATTACK)
			|| source.is(DamageTypes.MOB_ATTACK_NO_AGGRO);
	}

	/**
	 * The STR or DEX dice plus the weapon dice, times the dice multiplier. Mobs keep a share of the result.
	 * The weapon is the main hand for a melee hit and the projectile's weapon for a shot.
	 */
	private static double dice(final LivingEntity attacker, final ItemStack weapon, final Stat stat, final boolean ranged) {
		int rolled = diceRoller.roll(attacker, attacker.getRandom(), RpgDice.of(StatBonuses.effective(attacker, stat)));
		RpgDice.Dice weaponDice = PhysicalDice.weaponDice(weapon, ranged);
		if (weaponDice != null) {
			rolled += diceRoller.roll(attacker, attacker.getRandom(), weaponDice);
		}
		double total = rolled * PhysicalDice.multiplier(attacker, weapon);
		return attacker instanceof Mob ? total * RpgConfigStore.current().mobDiceShare() : total;
	}

	public static float scaleIncoming(final LivingEntity entity, final DamageSource source, final float damage) {
		if (!(entity instanceof ServerPlayer || entity instanceof Mob)
			|| source.is(DamageTypeTags.BYPASSES_INVULNERABILITY) || source.is(RpgDamageTypes.INNATE)) {
			return damage;
		}
		double reduced = damage * RpgCurve.damageTakenMultiplier(StatBonuses.effective(entity, Stat.VIT));
		if (isMagic(source) && !isCrit(entity, source)) {
			double piercing = source.getEntity() instanceof LivingEntity attacker ? RpgSpells.penetration(attacker) : 0.0;
			reduced *= 1.0 - Math.max(0.0, RpgSpells.resistance(entity) - piercing);
		}
		if (isCrit(entity, source)) {
			reduced *= RpgCurve.critDamageTakenMultiplier(StatBonuses.effective(entity, Stat.LUK));
		}
		reduced *= 1.0 - Math.min(REDUCTION_PCT_CAP, Affixes.total(entity, Affix.REDUCTION_PCT));
		reduced *= JobItems.incomingFactor(entity, source);
		double flat = DefenseBonuses.flat(entity) + Affixes.total(entity, Affix.REDUCTION_FLAT) / RpgScale.k();
		return (float) Math.max(0.0, reduced - flat);
	}
}
