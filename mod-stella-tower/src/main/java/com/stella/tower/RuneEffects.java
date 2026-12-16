package com.stella.tower;

import com.stella.tower.RuneStats.Stat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.tags.EntityTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

/**
 * A weapon rune's signature, by its element. Each reads the wielder's stats, so it works on any mob in any
 * dimension: Fire stacks heat to a combustion, Ice chills and then strikes the slowed, Water soaks for
 * more damage, Lightning chains, Wind favors the airborne, Void shreds armor, Holy heals, Dark finishes.
 */
public final class RuneEffects {
	public static final int HEAT_STACKS = 3;
	public static final double FIRE_BLAST_RADIUS = 3.0;
	public static final double ICE_SHATTER_RADIUS = 3.5;
	public static final int WATER_PULSE_EVERY = 4;
	public static final int WET_TICKS = 100;
	public static final int CHILL_TICKS = 40;
	public static final int CHAIN_EVERY = 4;
	public static final int CHAIN_TARGETS = 2;
	public static final double CHAIN_RANGE = 6.0;
	public static final int LIGHTNING_COOLDOWN_SHAVE = 20;
	public static final int VOID_PULL_EVERY = 4;
	public static final double VOID_PULL_RANGE = 5.0;
	public static final double SHRED_PER_HIT = 2.0;
	public static final double LOW_HEALTH = 0.30;
	public static final double DARK_ECHO_CHANCE = 20.0;
	public static final float DARK_ECHO_SHARE = 0.40F;
	public static final int DARK_ECHO_DELAY_TICKS = 8;
	public static final double WIND_KNOCKBACK = 0.5;
	public static final int MAX_CHARGES = 5;

	/** Damage the runes deal themselves: it triggers no rune effect, so a chain cannot start a chain. */
	public static final ResourceKey<DamageType> BURST = ResourceKey.create(Registries.DAMAGE_TYPE, StellaTower.id("rune_burst"));

	private record Soak(int until, double percent) {
	}

	private record PendingEcho(int fireTick, LivingEntity target, ServerPlayer player, float damage) {
	}

	private static final AttachmentType<Integer> HEAT = AttachmentRegistry.create(StellaTower.id("rune_heat"));
	private static final AttachmentType<Soak> SOAK = AttachmentRegistry.create(StellaTower.id("rune_soak"));
	private static final AttachmentType<Integer> SHRED = AttachmentRegistry.create(StellaTower.id("rune_shred"));
	private static final AttachmentType<Integer> HITS = AttachmentRegistry.create(StellaTower.id("rune_hits"));
	private static final AttachmentType<Integer> WATER_HITS = AttachmentRegistry.create(StellaTower.id("rune_water_hits"));
	private static final AttachmentType<Integer> VOID_HITS = AttachmentRegistry.create(StellaTower.id("rune_void_hits"));
	private static final AttachmentType<Integer> CHARGES = AttachmentRegistry.create(StellaTower.id("rune_charges"));
	private static final Identifier SHRED_ID = StellaTower.id("void_shred");
	private static final List<PendingEcho> PENDING_ECHOES = new ArrayList<>();

	private static @Nullable Double pinnedRoll;
	private static boolean dealing;

	private RuneEffects() {
	}

	public static void register() {
		// What a hit leaves behind waits until it has landed, so a blow turned aside builds nothing.
		ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, base, taken, blocked) -> {
			if (dealing || blocked || taken <= 0.0F || !(entity.level() instanceof ServerLevel level)
				|| !(source.getEntity() instanceof ServerPlayer player) || player == entity || !TowerRunes.struckWith(source)) {
				return;
			}
			ItemStack weapon = TowerRunes.weaponOf(source);
			if (TowerRunes.slotOf(weapon) != TowerRunes.Slot.WEAPON) {
				return;
			}
			boolean magic = isMagicDamage(source);
			float gearScale = (float) TowerRunes.gearRuneScale(weapon);
			for (RuneData rune : TowerRunes.runesOf(weapon)) {
				afterHit(level, entity, player, rune.element(), taken, magic, gearScale);
			}
		});
		// Kill-triggered elemental effects: Ice Shatter Nova and Wind Zephyr Step.
		ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
			if (!(entity.level() instanceof ServerLevel level) || !(source.getEntity() instanceof ServerPlayer player)
				|| player == entity || !TowerRunes.struckWith(source)) {
				return;
			}
			ItemStack weapon = TowerRunes.weaponOf(source);
			if (TowerRunes.slotOf(weapon) != TowerRunes.Slot.WEAPON) {
				return;
			}
			float runePower = TowerMerchantEffects.runePowerMultiplier(player) * (float) TowerRunes.gearRuneScale(weapon);
			for (RuneData rune : TowerRunes.runesOf(weapon)) {
				if (rune.element() == TowerElement.ICE && (entity.hasEffect(MobEffects.SLOWNESS) || entity.getTicksFrozen() > 0)) {
					shatterNova(level, entity, player, runePower);
				} else if (rune.element() == TowerElement.WIND) {
					zephyrStep(level, player);
				}
			}
		});
		// Delayed Dark Shadow Echo strikes.
		ServerTickEvents.END_SERVER_TICK.register(server -> {
			if (PENDING_ECHOES.isEmpty()) {
				return;
			}
			int tick = server.getTickCount();
			Iterator<PendingEcho> it = PENDING_ECHOES.iterator();
			while (it.hasNext()) {
				PendingEcho echo = it.next();
				if (tick < echo.fireTick()) {
					continue;
				}
				it.remove();
				LivingEntity target = echo.target();
				ServerPlayer player = echo.player();
				if (target.isAlive() && player.isAlive() && target.level() instanceof ServerLevel level) {
					deal(level, target, player, echo.damage());
					level.sendParticles(ParticleTypes.SMOKE, target.getX(), target.getY() + 1.0, target.getZ(), 14, 0.3, 0.5, 0.3, 0.04);
					level.sendParticles(ParticleTypes.SOUL, target.getX(), target.getY() + 1.0, target.getZ(), 10, 0.3, 0.5, 0.3, 0.05);
					level.playSound(null, target.blockPosition(), SoundEvents.WITHER_SHOOT, SoundSource.PLAYERS, 0.7F, 1.3F);
				}
			}
		});
	}

	private static int now(final LivingEntity entity) {
		return entity.level().getServer() == null ? entity.tickCount : entity.level().getServer().getTickCount();
	}

	/** Whether a rune is dealing damage of its own right now. */
	public static boolean dealing() {
		return dealing;
	}

	/** The test seam: a pinned roll in [0, 1) replaces every chance roll; null restores chance. */
	public static void pinRoll(final @Nullable Double roll) {
		pinnedRoll = roll;
	}

	/** Whether a chance in percent comes up for this entity. */
	public static boolean rolls(final LivingEntity roller, final double percent) {
		if (percent <= 0.0) {
			return false;
		}
		Double pin = pinnedRoll;
		return (pin != null ? pin : roller.getRandom().nextDouble()) * 100.0 < percent;
	}

	/** Whether a damage source represents spell or magic damage. */
	public static boolean isMagicDamage(final DamageSource source) {
		return source.is(DamageTypes.MAGIC)
			|| source.is(DamageTypes.INDIRECT_MAGIC)
			|| source.is(DamageTypes.SONIC_BOOM)
			|| source.is(DamageTypes.DRAGON_BREATH)
			|| source.is(DamageTypeTags.WITCH_RESISTANT_TO);
	}

	/** Base damage for elemental rune procs, scaling with hit damage, ATK, and MATK (INT). */
	private static float procDamageBase(final ServerPlayer player, final float taken) {
		double atk = player.getAttributeValue(Attributes.ATTACK_DAMAGE);
		double matk = RuneStats.of(player, Stat.INT) * 0.5;
		return Math.max(taken, (float) Math.max(atk, matk));
	}

	private static void afterHit(final ServerLevel level, final LivingEntity target, final ServerPlayer player, final TowerElement element, final float taken, final boolean magic, final float gearScale) {
		int now = now(target);
		float runePower = TowerMerchantEffects.runePowerMultiplier(player) * gearScale;
		float procBase = procDamageBase(player, taken);
		switch (element) {
			case FIRE -> {
				int heat = target.getAttachedOrElse(HEAT, 0) + (magic ? 2 : 1);
				if (heat >= HEAT_STACKS) {
					target.removeAttached(HEAT);
					double share = RuneValues.fireCombust(RuneStats.of(player, Stat.STR)) / 100.0;
					float blastDamage = (float) (procBase * share * runePower);
					deal(level, target, player, blastDamage);
					List<Mob> near = level.getEntitiesOfClass(Mob.class, target.getBoundingBox().inflate(FIRE_BLAST_RADIUS),
						mob -> mob != target && mob.isAlive() && Hostiles.isHostile(mob) && mob.distanceToSqr(target) <= FIRE_BLAST_RADIUS * FIRE_BLAST_RADIUS);
					for (Mob mob : near) {
						deal(level, mob, player, blastDamage * 0.75F);
					}
					level.sendParticles(ParticleTypes.FLAME, target.getX(), target.getY() + 1.0, target.getZ(), 32, 0.8, 0.6, 0.8, 0.06);
					level.sendParticles(ParticleTypes.LAVA, target.getX(), target.getY() + 1.0, target.getZ(), 14, 0.6, 0.4, 0.6, 0.05);
					level.playSound(null, target.blockPosition(), SoundEvents.FIRECHARGE_USE, SoundSource.PLAYERS, 1.0F, 0.8F);
				} else {
					target.setAttached(HEAT, heat);
				}
			}
			case ICE -> {
				target.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, CHILL_TICKS, 0), player);
				if (magic) {
					deal(level, target, player, procBase * 0.15F * runePower);
					level.sendParticles(ParticleTypes.SNOWFLAKE, target.getX(), target.getY() + 1.0, target.getZ(), 10, 0.3, 0.5, 0.3, 0.05);
				}
			}
			case WATER -> {
				target.setAttached(SOAK, new Soak(now + WET_TICKS, RuneValues.waterSoak(RuneStats.of(player, Stat.LUK)) * runePower));
				level.sendParticles(ParticleTypes.SPLASH, target.getX(), target.getY() + 1.0, target.getZ(), 12, 0.3, 0.5, 0.3, 0.1);
				int waterHits = player.getAttachedOrElse(WATER_HITS, 0) + 1;
				player.setAttached(WATER_HITS, waterHits);
				if (waterHits % WATER_PULSE_EVERY == 0) {
					player.heal(Math.max(1.0F, player.getMaxHealth() * 0.06F * runePower));
					player.addEffect(new MobEffectInstance(MobEffects.SPEED, 60, 0, true, false, true));
					level.sendParticles(ParticleTypes.SPLASH, player.getX(), player.getY() + 1.0, player.getZ(), 18, 0.5, 0.5, 0.5, 0.12);
					level.sendParticles(ParticleTypes.BUBBLE, player.getX(), player.getY() + 1.0, player.getZ(), 12, 0.4, 0.5, 0.4, 0.08);
					level.playSound(null, player.blockPosition(), SoundEvents.PLAYER_SPLASH, SoundSource.PLAYERS, 0.8F, 1.2F);
				}
			}
			case LIGHTNING -> {
				int hits = player.getAttachedOrElse(HITS, 0) + 1;
				player.setAttached(HITS, hits);
				if (magic) {
					addCharge(player);
					level.sendParticles(ParticleTypes.ELECTRIC_SPARK, player.getX(), player.getY() + 1.0, player.getZ(), 6, 0.25, 0.4, 0.25, 0.05);
				}
				if (hits % CHAIN_EVERY == 0) {
					chain(level, target, player, (float) (procBase * RuneValues.lightningChain(RuneStats.of(player, Stat.DEX)) / 100.0 * runePower));
					for (int i = 0; i < LIGHTNING_COOLDOWN_SHAVE; i++) {
						player.getCooldowns().tick();
					}
				}
			}
			case WIND -> {
				shove(target, player);
				if (magic) {
					deal(level, target, player, procBase * 0.15F * runePower);
					level.sendParticles(ParticleTypes.CLOUD, target.getX(), target.getY() + 1.0, target.getZ(), 8, 0.3, 0.4, 0.3, 0.06);
				}
			}
			case VOID -> {
				int stacks = target.getAttachedOrElse(SHRED, 0) + 1;
				target.setAttached(SHRED, stacks);
				double cut = Math.min(stacks * SHRED_PER_HIT, RuneValues.voidShredCap(RuneStats.of(player, Stat.INT)) * runePower);
				AttributeInstance armor = target.getAttribute(Attributes.ARMOR);
				if (armor != null) {
					armor.removeModifier(SHRED_ID);
					armor.addTransientModifier(new AttributeModifier(SHRED_ID, -cut / 100.0, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
				}
				int voidHits = player.getAttachedOrElse(VOID_HITS, 0) + 1;
				player.setAttached(VOID_HITS, voidHits);
				if (voidHits % VOID_PULL_EVERY == 0) {
					List<Mob> near = level.getEntitiesOfClass(Mob.class, target.getBoundingBox().inflate(VOID_PULL_RANGE),
						mob -> mob != target && mob.isAlive() && Hostiles.isHostile(mob) && mob.distanceToSqr(target) <= VOID_PULL_RANGE * VOID_PULL_RANGE);
					for (Mob mob : near) {
						double dx = target.getX() - mob.getX();
						double dy = (target.getY() + 0.2) - mob.getY();
						double dz = target.getZ() - mob.getZ();
						double dist = Math.max(0.5, Math.sqrt(dx * dx + dy * dy + dz * dz));
						mob.push(dx / dist * 0.55, Math.min(0.25, dy / dist * 0.3), dz / dist * 0.55);
						mob.needsSync = true;
					}
					player.heal(Math.max(1.0F, player.getMaxHealth() * 0.04F * runePower));
					level.sendParticles(ParticleTypes.REVERSE_PORTAL, target.getX(), target.getY() + 1.0, target.getZ(), 24, 0.8, 0.6, 0.8, 0.08);
				}
				if (magic) {
					float restore = Math.min(4.0F, Math.max(1.0F, procBase * 0.06F)) * runePower;
					if (player.getHealth() < player.getMaxHealth()) {
						player.heal(restore);
					} else {
						player.setAbsorptionAmount(Math.min(player.getAbsorptionAmount() + restore * 0.5F, 8.0F));
					}
					level.sendParticles(ParticleTypes.REVERSE_PORTAL, player.getX(), player.getY() + 1.0, player.getZ(), 8, 0.3, 0.5, 0.3, 0.05);
				}
			}
			case HOLY -> {
				double percent = RuneValues.holyHeal(RuneStats.of(player, Stat.VIT)) * runePower;
				if (target.is(EntityTypeTags.UNDEAD)) {
					percent *= RuneValues.HEAL_UNDEAD_FACTOR;
				}
				if (percent > 0.0) {
					player.heal((float) (procBase * percent / 100.0));
					if (magic && !player.hasEffect(MobEffects.REGENERATION)) {
						player.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 40, 0, true, false, true));
					}
					level.sendParticles(ParticleTypes.END_ROD, target.getX(), target.getY() + 1.0, target.getZ(), 8, 0.3, 0.6, 0.3, 0.05);
				}
				boolean critOrHigh = (!player.onGround() && player.fallDistance > 0.0F) || taken >= procBase * 0.85F || magic;
				if (critOrHigh) {
					float smiteDamage = procBase * 0.25F * runePower;
					if (target.is(EntityTypeTags.UNDEAD) || target.getMaxHealth() >= 80.0F) {
						smiteDamage *= 1.30F;
					}
					deal(level, target, player, smiteDamage);
					for (MobEffectInstance inst : List.copyOf(player.getActiveEffects())) {
						if (!inst.getEffect().value().isBeneficial()) {
							player.removeEffect(inst.getEffect());
							break;
						}
					}
					for (int y = 0; y < 5; y++) {
						level.sendParticles(ParticleTypes.END_ROD, target.getX(), target.getY() + 0.5 + y * 0.7, target.getZ(), 4, 0.15, 0.2, 0.15, 0.02);
					}
					level.sendParticles(ParticleTypes.WAX_ON, target.getX(), target.getY() + 1.0, target.getZ(), 10, 0.4, 0.6, 0.4, 0.05);
					level.playSound(null, target.blockPosition(), SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.9F, 1.4F);
				}
			}
			case DARK -> {
				if (rolls(player, DARK_ECHO_CHANCE)) {
					float echoDamage = Math.max(1.0F, taken * DARK_ECHO_SHARE * runePower);
					PENDING_ECHOES.add(new PendingEcho(now + DARK_ECHO_DELAY_TICKS, target, player, echoDamage));
				}
			}
		}
	}

	private static void shatterNova(final ServerLevel level, final LivingEntity origin, final ServerPlayer player, final float runePower) {
		float base = procDamageBase(player, 4.0F);
		float damage = (float) (base * Math.max(0.25, RuneValues.iceBonus(RuneStats.of(player, Stat.INT)) / 100.0) * runePower);
		List<Mob> near = level.getEntitiesOfClass(Mob.class, origin.getBoundingBox().inflate(ICE_SHATTER_RADIUS),
			mob -> mob != origin && mob.isAlive() && Hostiles.isHostile(mob) && mob.distanceToSqr(origin) <= ICE_SHATTER_RADIUS * ICE_SHATTER_RADIUS);
		for (Mob mob : near) {
			deal(level, mob, player, damage);
			mob.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, CHILL_TICKS, 0), player);
		}
		level.sendParticles(ParticleTypes.SNOWFLAKE, origin.getX(), origin.getY() + 1.0, origin.getZ(), 28, 1.0, 0.6, 1.0, 0.08);
		level.sendParticles(ParticleTypes.END_ROD, origin.getX(), origin.getY() + 1.0, origin.getZ(), 12, 0.8, 0.5, 0.8, 0.06);
		level.playSound(null, origin.blockPosition(), SoundEvents.GLASS_BREAK, SoundSource.PLAYERS, 0.9F, 1.2F);
	}

	private static void zephyrStep(final ServerLevel level, final ServerPlayer player) {
		player.addEffect(new MobEffectInstance(MobEffects.SPEED, 80, 1, true, false, true));
		player.addEffect(new MobEffectInstance(MobEffects.JUMP_BOOST, 60, 1, true, false, true));
		level.sendParticles(ParticleTypes.CLOUD, player.getX(), player.getY() + 0.5, player.getZ(), 16, 0.4, 0.3, 0.4, 0.08);
		level.sendParticles(ParticleTypes.END_ROD, player.getX(), player.getY() + 1.0, player.getZ(), 8, 0.3, 0.4, 0.3, 0.05);
		level.playSound(null, player.blockPosition(), SoundEvents.PHANTOM_FLAP, SoundSource.PLAYERS, 0.8F, 1.3F);
	}

	/**
	 * A blow of the rune's own: not fire and not armed, so no armor or enchantment blunts it and it
	 * triggers nothing. The blow that set it off keeps its hold on the target, so the next hits land as they would.
	 */
	public static void deal(final ServerLevel level, final LivingEntity target, final @Nullable LivingEntity credit, final float amount) {
		if (amount <= 0.0F || !target.isAlive()) {
			return;
		}
		int cooldown = target.damageCooldownTime;
		float lastHurt = ((com.stella.tower.mixin.LivingEntityAccessor) target).stellaTower$lastHurt();
		boolean was = dealing;
		dealing = true;
		try {
			DamageSource burst = new DamageSource(level.registryAccess().lookupOrThrow(Registries.DAMAGE_TYPE).getOrThrow(BURST), credit);
			target.hurtServer(level, burst, amount);
		} finally {
			dealing = was;
		}
		target.damageCooldownTime = cooldown;
		((com.stella.tower.mixin.LivingEntityAccessor) target).stellaTower$setLastHurt(lastHurt);
	}

	private static void chain(final ServerLevel level, final LivingEntity from, final ServerPlayer player, final float amount) {
		if (amount <= 0.0F) {
			return;
		}
		List<Mob> near = level.getEntitiesOfClass(Mob.class, from.getBoundingBox().inflate(CHAIN_RANGE),
			mob -> mob != from && mob.isAlive() && Hostiles.isHostile(mob) && mob.distanceToSqr(from) <= CHAIN_RANGE * CHAIN_RANGE);
		near.sort(Comparator.comparingDouble(mob -> mob.distanceToSqr(from)));
		for (Mob mob : near.subList(0, Math.min(CHAIN_TARGETS, near.size()))) {
			deal(level, mob, player, amount);
			level.sendParticles(ParticleTypes.ELECTRIC_SPARK, mob.getX(), mob.getY() + 1.0, mob.getZ(), 10, 0.3, 0.5, 0.3, 0.1);
		}
	}

	/** A hit's damage once the weapon rune's signature has had its say. */
	public static float modify(final LivingEntity victim, final DamageSource source, final float amount, final RuneData rune) {
		if (dealing || !(source.getEntity() instanceof Player player)) {
			return amount;
		}
		double percent = switch (rune.element()) {
			case ICE -> victim.hasEffect(MobEffects.SLOWNESS) || victim.getTicksFrozen() > 0 ? RuneValues.iceBonus(RuneStats.of(player, Stat.INT)) : 0.0;
			case WIND -> !victim.onGround() ? RuneValues.windAirborne(RuneStats.of(player, Stat.AGI)) : 0.0;
			case DARK -> victim.getHealth() < LOW_HEALTH * victim.getMaxHealth() ? RuneValues.darkLowHealth(RuneStats.of(player, Stat.STR)) : 0.0;
			default -> 0.0;
		};
		ItemStack weapon = TowerRunes.weaponOf(source);
		double gearScale = weapon != null ? TowerRunes.gearRuneScale(weapon) : 1.0;
		percent *= TowerMerchantEffects.runePowerMultiplier(player) * gearScale;
		return (float) (amount * (1.0 + percent / 100.0));
	}

	/** Damage from every source on a soaked target, for the wielder's LUK that soaked it. */
	public static float soaked(final LivingEntity victim, final DamageSource source, final float amount) {
		Soak soak = victim.getAttached(SOAK);
		return soak != null && now(victim) < soak.until() ? (float) (amount * (1.0 + soak.percent() / 100.0)) : amount;
	}

	public static boolean isWet(final LivingEntity target) {
		Soak soak = target.getAttached(SOAK);
		return soak != null && now(target) < soak.until();
	}

	public static int heatOf(final LivingEntity target) {
		return target.getAttachedOrElse(HEAT, 0);
	}

	public static int chargesOf(final Player player) {
		return player.getAttachedOrElse(CHARGES, 0);
	}

	/** Stores one more Lightning charge, up to the most a player holds. */
	public static void addCharge(final Player player) {
		player.setAttached(CHARGES, Math.min(MAX_CHARGES, chargesOf(player) + 1));
	}

	/** Takes up to all of a player's stored Lightning charges, for a spell to spend. */
	public static int spendCharges(final Player player) {
		int charges = chargesOf(player);
		player.removeAttached(CHARGES);
		return charges;
	}

	/** Extra knockback: a push away from the wielder, on top of the blow's own. */
	private static void shove(final LivingEntity target, final Player player) {
		double dx = target.getX() - player.getX();
		double dz = target.getZ() - player.getZ();
		double length = Math.max(1.0E-4, Math.sqrt(dx * dx + dz * dz));
		target.push(dx / length * WIND_KNOCKBACK, 0.1, dz / length * WIND_KNOCKBACK);
	}
}
