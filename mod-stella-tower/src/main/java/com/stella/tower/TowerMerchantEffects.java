package com.stella.tower;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiFunction;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.loot.v3.LootTableEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.tags.EntityTypeTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Combat, tick, loot, and offhand hooks for the expanded Tower Wandering Merchant catalog:
 * Overdrive elixir, Gambler's Blade, Gravity Hammer, and the five dedicated offhand equips.
 */
public final class TowerMerchantEffects {
	public static final int OVERDRIVE_TICKS = 90 * 20;
	public static final float OVERDRIVE_DAMAGE_BONUS = 0.20F;

	public static final float GAMBLER_MIN_MULT = 0.25F;
	public static final float GAMBLER_MAX_MULT = 2.60F;
	public static final float GAMBLER_JACKPOT_THRESHOLD = 2.15F;

	public static final double GRAVITY_PULL_RADIUS = 4.5;
	public static final double GRAVITY_PULL_STRENGTH = 0.75;
	public static final double GRAVITY_LAUNCH_Y = 0.85;

	public static final float GRIMOIRE_DAMAGE_BONUS = 0.20F;
	public static final float VAMPIRIC_LEECH_RATIO = 0.08F;
	public static final float VAMPIRIC_MAX_HEAL_RATIO = 0.15F;
	public static final double PHANTOM_DODGE_CHANCE = 0.18;
	public static final float GLASS_CANNON_OUTGOING_BONUS = 0.35F;
	public static final float GLASS_CANNON_INCOMING_BONUS = 0.25F;
	public static final double LUCKY_COIN_EMERALD_BONUS = 0.35;
	public static final double LUCKY_COIN_MAGNET_RADIUS = 6.0;
	public static final float RESONANCE_ORB_DAMAGE_BONUS = 0.10F;
	public static final float RESONANCE_ORB_RUNE_BONUS = 0.20F;

	public static final int PHOENIX_HEART_COOLDOWN_TICKS = 3 * 60 * 20;
	public static final float PHOENIX_HEART_HEALTH_SHARE = 0.50F;
	public static final int PHOENIX_HEART_FIRE_RES_TICKS = 60 * 20;
	public static final int AEGIS_PRISM_PERIOD_TICKS = 12 * 20;
	public static final double ASTRAL_MAGNET_RADIUS = 10.0;
	public static final double MINERS_CHARM_MAX_Y = 50.0;
	public static final double CHRONO_COOLDOWN_SCALE = 0.80;
	public static final float REAPERS_SCYTHE_EXECUTE_BONUS = 0.15F;
	public static final float REAPERS_SCYTHE_KILL_HEAL_RATIO = 0.05F;
	public static final float SOVEREIGNS_SIGNET_DAMAGE_BONUS = 0.18F;
	public static final double SOVEREIGNS_SIGNET_TOUGHNESS = 4.0;
	public static final float TITANS_CORE_DAMAGE_BONUS = 0.10F;
	public static final double TITANS_CORE_MAX_HP_BONUS = 0.25;
	public static final float ASTRAL_CROWN_DAMAGE_BONUS = 0.25F;
	public static final double ASTRAL_CROWN_SPEED_BONUS = 0.15;
	public static final int OMNISCIENCE_TICKS = 20 * 20;
	public static final float OMNISCIENCE_DAMAGE_BONUS = 0.30F;

	public static final String CHRONO_COOLDOWN_MULTIPLIER_SHARE = "mod-stella-tower:chrono_cooldown_multiplier";
	private static final Identifier SIGNET_TOUGHNESS_MOD_ID = StellaTower.id("sovereigns_signet_toughness");
	private static final Identifier TITANS_HP_MOD_ID = StellaTower.id("titans_core_max_hp");
	private static final Identifier TITANS_KB_MOD_ID = StellaTower.id("titans_core_kb_resist");
	private static final Identifier CROWN_SPEED_MOD_ID = StellaTower.id("astral_crown_speed");

	public static final String TOWER_WARDEN_TAG = "mod-stella-tower.tower_warden";
	public static final String MERCHANT_DAMAGE_MULTIPLIER_SHARE = "mod-stella-tower:merchant_damage_multiplier";
	public static final String JOBS_SHARE_KEY = "mod-stella-rpg:jobs";
	public static final String ASCENSION_SHARE_KEY = "mod-stella-rpg:ascension";
	public static final double WORLDBREAKER_RADIUS = 4.0;
	public static final float WORLDBREAKER_AOE_MULT = 1.20F;
	public static final double ASTRAL_SPARK_RANGE = 14.0;
	public static final float ASTRAL_SPARK_DAMAGE = 12.0F;
	public static final float ASTRAL_STAFF_PASSIVE_BONUS = 0.15F;
	public static final double DAWNBLADE_HEAL_RADIUS = 6.0;
	public static final float DAWNBLADE_HEAL_AMOUNT = 4.0F;
	public static final float DAWNBLADE_UNDEAD_BOSS_BONUS = 0.40F;

	private static final Map<UUID, Integer> OVERDRIVE_REMAINING = new ConcurrentHashMap<>();
	private static final Map<UUID, Integer> OMNISCIENCE_REMAINING = new ConcurrentHashMap<>();
	private static final Map<UUID, Integer> WORLDBREAKER_HITS = new ConcurrentHashMap<>();
	private static final Map<UUID, Long> LAST_CLASS_WARNING_TICK = new ConcurrentHashMap<>();
	private static final List<PendingCalamity> PENDING_CALAMITIES = new ArrayList<>();
	private static final Set<UUID> ECLIPSE_ARROWS = ConcurrentHashMap.newKeySet();
	private static boolean dealingProc;

	private static final class PendingCalamity {
		final ServerLevel level;
		final UUID summonerId;
		final Vec3 pos;
		int ticksLeft;

		PendingCalamity(final ServerLevel level, final UUID summonerId, final Vec3 pos, final int ticksLeft) {
			this.level = level;
			this.summonerId = summonerId;
			this.pos = pos;
			this.ticksLeft = ticksLeft;
		}
	}

	private TowerMerchantEffects() {
	}

	public static void register() {
		FabricLoader.getInstance().getObjectShare().put(MERCHANT_DAMAGE_MULTIPLIER_SHARE,
			(java.util.function.Function<Player, Double>) TowerMerchantEffects::outgoingMultiplier);
		FabricLoader.getInstance().getObjectShare().put(CHRONO_COOLDOWN_MULTIPLIER_SHARE,
			(java.util.function.Function<Player, Double>) TowerMerchantEffects::cooldownMultiplier);
		ServerTickEvents.END_SERVER_TICK.register(TowerMerchantEffects::tick);
		ServerLivingEntityEvents.ALLOW_DAMAGE.register(TowerMerchantEffects::allowDamage);
		ServerLivingEntityEvents.ALLOW_DEATH.register(TowerMerchantEffects::allowDeath);
		ServerLivingEntityEvents.AFTER_DAMAGE.register(TowerMerchantEffects::afterDamage);
		ServerLivingEntityEvents.AFTER_DEATH.register(TowerMerchantEffects::afterDeath);
		LootTableEvents.MODIFY_DROPS.register((table, context, drops) -> {
			if (!context.hasParameter(LootContextParams.DAMAGE_SOURCE)) {
				return;
			}
			if (!(context.getOptional(LootContextParams.THIS_ENTITY) instanceof LivingEntity mob) || TowerMobs.stateOf(mob) == null) {
				return;
			}
			DamageSource source = context.getOptional(LootContextParams.DAMAGE_SOURCE);
			if (!(source.getEntity() instanceof Player killer) || !killer.getOffhandItem().is(MerchantItems.MERCHANTS_LUCKY_COIN)) {
				return;
			}
			int emeralds = 0;
			for (ItemStack stack : drops) {
				if (stack.is(Items.EMERALD)) {
					emeralds += stack.getCount();
				}
			}
			if (emeralds > 0) {
				int bonus = Math.max(1, (int) Math.round(emeralds * LUCKY_COIN_EMERALD_BONUS));
				for (int left = bonus; left > 0; left -= Items.EMERALD.getDefaultMaxStackSize()) {
					drops.add(new ItemStack(Items.EMERALD, Math.min(left, Items.EMERALD.getDefaultMaxStackSize())));
				}
			}
		});
	}

	public static void activateOverdrive(final ServerPlayer player) {
		OVERDRIVE_REMAINING.put(player.getUUID(), OVERDRIVE_TICKS);
	}

	public static boolean hasOverdrive(final Player player) {
		return OVERDRIVE_REMAINING.getOrDefault(player.getUUID(), 0) > 0;
	}

	public static void activateOmniscience(final ServerPlayer player) {
		OMNISCIENCE_REMAINING.put(player.getUUID(), OMNISCIENCE_TICKS);
	}

	public static boolean hasOmniscience(final Player player) {
		return OMNISCIENCE_REMAINING.getOrDefault(player.getUUID(), 0) > 0;
	}

	public static double cooldownMultiplier(final Player player) {
		if (player != null && player.getOffhandItem().is(MerchantItems.CHRONO_HOURGLASS)) {
			return CHRONO_COOLDOWN_SCALE;
		}
		return 1.0;
	}

	public static int adjustCooldown(final Player player, final int ticks) {
		return Math.max(1, (int) Math.round(ticks * cooldownMultiplier(player)));
	}

	public static boolean hasInInventory(final Player player, final Item item) {
		if (player.getOffhandItem().is(item) || player.getMainHandItem().is(item)) {
			return true;
		}
		for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
			if (player.getInventory().getItem(slot).is(item)) {
				return true;
			}
		}
		return false;
	}

	private static @Nullable ItemStack findInInventory(final Player player, final Item item) {
		if (player.getOffhandItem().is(item)) {
			return player.getOffhandItem();
		}
		for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
			ItemStack stack = player.getInventory().getItem(slot);
			if (stack.is(item)) {
				return stack;
			}
		}
		return null;
	}

	public static boolean hasResonanceOrb(final Player player) {
		return player.getOffhandItem().is(MerchantItems.RUNIC_RESONANCE_ORB);
	}

	public static float runePowerMultiplier(final Player player) {
		return hasResonanceOrb(player) ? (1.0F + RESONANCE_ORB_RUNE_BONUS) : 1.0F;
	}

	/** Static outgoing damage multiplier from held Tower merchant items and Overdrive; safe on both client and server. */
	public static double outgoingMultiplier(final Player player) {
		if (player == null) {
			return 1.0;
		}
		double mult = 1.0;
		ItemStack mainHand = player.getMainHandItem();
		ItemStack offhand = player.getOffhandItem();
		if (mainHand.is(MerchantItems.ASTRAL_SINGULARITY_STAFF) || offhand.is(MerchantItems.ASTRAL_SINGULARITY_STAFF)) {
			if (!(player instanceof ServerPlayer serverPlayer) || hasTier2Class(serverPlayer, "archmage")) {
				mult *= (1.0 + ASTRAL_STAFF_PASSIVE_BONUS);
			}
		}
		if (hasOverdrive(player)) {
			mult *= (1.0 + OVERDRIVE_DAMAGE_BONUS);
		}
		if (hasOmniscience(player)) {
			mult *= (1.0 + OMNISCIENCE_DAMAGE_BONUS);
		}
		if (offhand.is(MerchantItems.ASTRAL_GRIMOIRE_FOCUS)) {
			mult *= (1.0 + GRIMOIRE_DAMAGE_BONUS);
		} else if (offhand.is(MerchantItems.GLASS_CANNON_PRISM)) {
			mult *= (1.0 + GLASS_CANNON_OUTGOING_BONUS);
		} else if (offhand.is(MerchantItems.RUNIC_RESONANCE_ORB)) {
			mult *= (1.0 + RESONANCE_ORB_DAMAGE_BONUS);
		} else if (offhand.is(MerchantItems.SOVEREIGNS_SIGNET)) {
			mult *= (1.0 + SOVEREIGNS_SIGNET_DAMAGE_BONUS);
		} else if (offhand.is(MerchantItems.TITANS_CORE)) {
			mult *= (1.0 + TITANS_CORE_DAMAGE_BONUS);
		}
		if (hasInInventory(player, MerchantItems.ASTRAL_CROWN)) {
			mult *= (1.0 + ASTRAL_CROWN_DAMAGE_BONUS);
		}
		return mult;
	}

	private static void tick(final MinecraftServer server) {
		Iterator<Map.Entry<UUID, Integer>> it = OVERDRIVE_REMAINING.entrySet().iterator();
		while (it.hasNext()) {
			Map.Entry<UUID, Integer> entry = it.next();
			int next = entry.getValue() - 1;
			if (next <= 0) {
				it.remove();
			} else {
				entry.setValue(next);
			}
		}

		Iterator<Map.Entry<UUID, Integer>> omniIt = OMNISCIENCE_REMAINING.entrySet().iterator();
		while (omniIt.hasNext()) {
			Map.Entry<UUID, Integer> entry = omniIt.next();
			int next = entry.getValue() - 1;
			if (next <= 0) {
				omniIt.remove();
			} else {
				entry.setValue(next);
			}
		}

		int serverTick = server.getTickCount();
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			if (!player.isAlive() || player.isSpectator()) {
				continue;
			}
			ItemStack offhand = player.getOffhandItem();
			if (offhand.is(MerchantItems.MERCHANTS_LUCKY_COIN)) {
				pullEmeralds(player);
			}
			if (hasInInventory(player, MerchantItems.ASTRAL_MAGNET)) {
				pullItemsAndXp(player);
			}
			if (offhand.is(MerchantItems.CHRONO_HOURGLASS) && serverTick % 4 == 0) {
				player.getCooldowns().tick();
			}
			if (offhand.is(MerchantItems.AEGIS_PRISM) && serverTick % AEGIS_PRISM_PERIOD_TICKS == 0) {
				player.addEffect(new MobEffectInstance(MobEffects.ABSORPTION, AEGIS_PRISM_PERIOD_TICKS + 20, 2, true, false, true));
			}
			if (serverTick % 20 == 0) {
				if (hasInInventory(player, MerchantItems.MINERS_RESONANCE_CHARM) && player.getY() < MINERS_CHARM_MAX_Y) {
					player.addEffect(new MobEffectInstance(MobEffects.HASTE, 60, 1, true, false, true));
					player.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, 260, 0, true, false, true));
				}
				if (hasInInventory(player, MerchantItems.WORLDWALKER_CHARM)) {
					player.addEffect(new MobEffectInstance(MobEffects.SPEED, 60, 0, true, false, true));
					player.addEffect(new MobEffectInstance(MobEffects.JUMP_BOOST, 60, 0, true, false, true));
				}
				if (hasInInventory(player, MerchantItems.ASTRAL_CROWN)) {
					player.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 60, 0, true, false, true));
				}
				syncTransientAttribute(player.getAttribute(Attributes.ARMOR_TOUGHNESS), SIGNET_TOUGHNESS_MOD_ID,
					offhand.is(MerchantItems.SOVEREIGNS_SIGNET), SOVEREIGNS_SIGNET_TOUGHNESS, AttributeModifier.Operation.ADD_VALUE);
				boolean hasTitan = offhand.is(MerchantItems.TITANS_CORE);
				syncTransientAttribute(player.getAttribute(Attributes.MAX_HEALTH), TITANS_HP_MOD_ID,
					hasTitan, TITANS_CORE_MAX_HP_BONUS, AttributeModifier.Operation.ADD_MULTIPLIED_BASE);
				syncTransientAttribute(player.getAttribute(Attributes.KNOCKBACK_RESISTANCE), TITANS_KB_MOD_ID,
					hasTitan, 1.0, AttributeModifier.Operation.ADD_VALUE);
				syncTransientAttribute(player.getAttribute(Attributes.MOVEMENT_SPEED), CROWN_SPEED_MOD_ID,
					hasInInventory(player, MerchantItems.ASTRAL_CROWN), ASTRAL_CROWN_SPEED_BONUS, AttributeModifier.Operation.ADD_MULTIPLIED_BASE);
			}
			if (player.getMainHandItem().is(MerchantItems.ASTRAL_SINGULARITY_STAFF) && hasTier2Class(player, "archmage")) {
				player.addEffect(new MobEffectInstance(MobEffects.HASTE, 30, 0, true, false, true));
			}
		}

		tickPendingCalamities(server);
		tickEclipseArrows(server);
	}

	private static void pullEmeralds(final ServerPlayer player) {
		AABB box = player.getBoundingBox().inflate(LUCKY_COIN_MAGNET_RADIUS);
		Vec3 target = player.position().add(0.0, 0.5, 0.0);
		for (ItemEntity item : player.level().getEntitiesOfClass(ItemEntity.class, box, e -> e.isAlive() && e.getItem().is(Items.EMERALD))) {
			Vec3 delta = target.subtract(item.position());
			double dist = delta.length();
			if (dist > 0.25 && dist <= LUCKY_COIN_MAGNET_RADIUS) {
				item.setDeltaMovement(delta.normalize().scale(0.35));
				item.needsSync = true;
			}
		}
	}

	private static void syncTransientAttribute(final @Nullable AttributeInstance attr, final Identifier id, final boolean active,
		final double amount, final AttributeModifier.Operation op) {
		if (attr == null) {
			return;
		}
		if (active) {
			if (!attr.hasModifier(id)) {
				attr.addTransientModifier(new AttributeModifier(id, amount, op));
			}
		} else if (attr.hasModifier(id)) {
			attr.removeModifier(id);
		}
	}

	private static void pullItemsAndXp(final ServerPlayer player) {
		AABB box = player.getBoundingBox().inflate(ASTRAL_MAGNET_RADIUS);
		Vec3 target = player.position().add(0.0, 0.5, 0.0);
		for (ItemEntity item : player.level().getEntitiesOfClass(ItemEntity.class, box, Entity::isAlive)) {
			Vec3 delta = target.subtract(item.position());
			double dist = delta.length();
			if (dist > 0.25 && dist <= ASTRAL_MAGNET_RADIUS) {
				item.setDeltaMovement(delta.normalize().scale(0.42));
				item.needsSync = true;
			}
		}
		for (ExperienceOrb orb : player.level().getEntitiesOfClass(ExperienceOrb.class, box, Entity::isAlive)) {
			Vec3 delta = target.subtract(orb.position());
			double dist = delta.length();
			if (dist > 0.25 && dist <= ASTRAL_MAGNET_RADIUS) {
				orb.setDeltaMovement(delta.normalize().scale(0.45));
				orb.needsSync = true;
			}
		}
	}

	private static boolean allowDeath(final LivingEntity entity, final DamageSource source, final float amount) {
		if (!(entity instanceof ServerPlayer player) || source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
			return true;
		}
		ItemStack heart = findInInventory(player, MerchantItems.PHOENIX_HEART);
		if (heart == null || player.getCooldowns().isOnCooldown(heart)) {
			return true;
		}
		player.getCooldowns().addCooldown(heart, adjustCooldown(player, PHOENIX_HEART_COOLDOWN_TICKS));
		player.setHealth(Math.max(1.0F, player.getMaxHealth() * PHOENIX_HEART_HEALTH_SHARE));
		player.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE, PHOENIX_HEART_FIRE_RES_TICKS, 0));
		player.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, 5 * 20, 1));
		if (player.level() instanceof ServerLevel level) {
			level.sendParticles(ParticleTypes.FLAME, player.getX(), player.getY() + 1.0, player.getZ(), 40, 0.5, 0.8, 0.5, 0.08);
			level.playSound(null, player.blockPosition(), SoundEvents.TOTEM_USE, SoundSource.PLAYERS, 0.9F, 1.25F);
		}
		return false;
	}

	private static boolean allowDamage(final LivingEntity entity, final DamageSource source, final float amount) {
		if (amount <= 0.0F || source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
			return true;
		}
		if (entity instanceof ServerPlayer player && source.is(DamageTypeTags.IS_FALL)
			&& hasInInventory(player, MerchantItems.WORLDWALKER_CHARM)) {
			player.resetFallDistance();
			return false;
		}
		if (entity instanceof ServerPlayer player && player.getOffhandItem().is(MerchantItems.PHANTOM_CLOAK_CLASP)) {
			if (player.getRandom().nextDouble() < PHANTOM_DODGE_CHANCE) {
				if (player.level() instanceof ServerLevel level) {
					level.playSound(null, player.blockPosition(), SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 0.45F, 1.35F);
					level.sendParticles(ParticleTypes.PORTAL, player.getX(), player.getY() + 1.0, player.getZ(), 14, 0.35, 0.6, 0.35, 0.12);
				}
				return false;
			}
		}
		return true;
	}

	private static void afterDamage(final LivingEntity entity, final DamageSource source, final float base, final float taken, final boolean blocked) {
		if (dealingProc || blocked || taken <= 0.0F) {
			return;
		}
		if (!(source.getEntity() instanceof ServerPlayer attacker) || attacker == entity) {
			return;
		}
		if (attacker.getOffhandItem().is(MerchantItems.VAMPIRIC_CHALICE)) {
			float heal = Math.min(taken * VAMPIRIC_LEECH_RATIO, attacker.getMaxHealth() * VAMPIRIC_MAX_HEAL_RATIO);
			attacker.heal(heal);
		}
		if (source.getDirectEntity() == attacker && attacker.getMainHandItem().is(MerchantItems.GRAVITY_HAMMER)) {
			applyGravityHammer(attacker, entity);
		}
		if (source.getDirectEntity() == attacker) {
			ItemStack mainHand = attacker.getMainHandItem();
			if (mainHand.is(MerchantItems.SOVEREIGNS_WORLDBREAKER)) {
				if (requireTier2Class(attacker, "warlord", "Warlord")) {
					boolean was = dealingProc;
					dealingProc = true;
					try {
						applyWorldbreakerHit(attacker, entity);
					} finally {
						dealingProc = was;
					}
				}
			} else if (mainHand.is(MerchantItems.ASTRAL_SINGULARITY_STAFF)) {
				if (requireTier2Class(attacker, "archmage", "Archmage") && attacker.level() instanceof ServerLevel level) {
					boolean was = dealingProc;
					dealingProc = true;
					try {
						fireAstralSpark(level, attacker, entity);
					} finally {
						dealingProc = was;
					}
				}
			} else if (mainHand.is(MerchantItems.SERAPHIMS_DAWNBLADE)) {
				if (requireTier2Class(attacker, "seraph", "Seraph")) {
					applyDawnbladePulse(attacker, entity);
				}
			}
		}
	}

	private static void applyGravityHammer(final ServerPlayer attacker, final LivingEntity target) {
		if (!(target.level() instanceof ServerLevel level)) {
			return;
		}
		boolean crit = attacker.fallDistance > 0.0F && !attacker.onGround() && !attacker.onClimbable() && !attacker.isInWater();
		AABB box = target.getBoundingBox().inflate(GRAVITY_PULL_RADIUS);
		Vec3 center = target.position();
		for (LivingEntity hostile : level.getEntitiesOfClass(LivingEntity.class, box,
			e -> e.isAlive() && e != attacker && (e instanceof Enemy || e == target))) {
			if (hostile != target) {
				Vec3 pull = center.subtract(hostile.position());
				double dist = pull.length();
				if (dist > 0.1) {
					Vec3 vel = pull.normalize().scale(GRAVITY_PULL_STRENGTH);
					hostile.setDeltaMovement(vel.x, crit ? GRAVITY_LAUNCH_Y : Math.max(hostile.getDeltaMovement().y, 0.15), vel.z);
					hostile.needsSync = true;
				}
			} else if (crit) {
				Vec3 cur = hostile.getDeltaMovement();
				hostile.setDeltaMovement(cur.x, GRAVITY_LAUNCH_Y, cur.z);
				hostile.needsSync = true;
			}
		}
		level.sendParticles(ParticleTypes.REVERSE_PORTAL, center.x, center.y + 0.8, center.z, 18, 0.8, 0.4, 0.8, 0.08);
	}

	/** Applies merchant weapon, elixir, and offhand damage multipliers to both physical (ATK) and magical/spell (MATK) damage. */
	public static float scaleDamage(final LivingEntity target, final DamageSource source, final float amount) {
		if (amount <= 0.0F) {
			return amount;
		}
		float scaled = amount;
		if (source.getEntity() instanceof ServerPlayer attacker && attacker != target
			&& !source.is(DamageTypes.THORNS) && !source.is(RuneEffects.BURST)) {
			ItemStack mainHand = attacker.getMainHandItem();
			ItemStack offhand = attacker.getOffhandItem();
			if (mainHand.is(MerchantItems.GAMBLERS_BLADE)) {
				float r = attacker.getRandom().nextFloat();
				float mult = GAMBLER_MIN_MULT + (GAMBLER_MAX_MULT - GAMBLER_MIN_MULT) * (r * r);
				scaled *= mult;
				if (mult >= GAMBLER_JACKPOT_THRESHOLD && target.level() instanceof ServerLevel level) {
					level.playSound(null, target.blockPosition(), SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 1.0F, 1.4F);
					level.sendParticles(ParticleTypes.END_ROD, target.getX(), target.getY() + 1.0, target.getZ(), 18, 0.4, 0.6, 0.4, 0.12);
					attacker.sendOverlayMessage(Component.literal("[*] Jackpot!").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
				}
			}
			if ((mainHand.is(MerchantItems.SERAPHIMS_DAWNBLADE) || offhand.is(MerchantItems.SERAPHIMS_DAWNBLADE))
				&& hasTier2Class(attacker, "seraph") && isUndeadOrBoss(target)) {
				scaled *= (1.0F + DAWNBLADE_UNDEAD_BOSS_BONUS);
			}
			if ((mainHand.is(MerchantItems.ASTRAL_SINGULARITY_STAFF) || offhand.is(MerchantItems.ASTRAL_SINGULARITY_STAFF))
				&& hasTier2Class(attacker, "archmage")) {
				scaled *= (1.0F + ASTRAL_STAFF_PASSIVE_BONUS);
			}
			if (hasOverdrive(attacker)) {
				scaled *= (1.0F + OVERDRIVE_DAMAGE_BONUS);
			}
			if (hasOmniscience(attacker)) {
				scaled *= (1.0F + OMNISCIENCE_DAMAGE_BONUS);
			}
			if (offhand.is(MerchantItems.ASTRAL_GRIMOIRE_FOCUS)) {
				scaled *= (1.0F + GRIMOIRE_DAMAGE_BONUS);
			} else if (offhand.is(MerchantItems.GLASS_CANNON_PRISM)) {
				scaled *= (1.0F + GLASS_CANNON_OUTGOING_BONUS);
			} else if (offhand.is(MerchantItems.RUNIC_RESONANCE_ORB)) {
				scaled *= (1.0F + RESONANCE_ORB_DAMAGE_BONUS);
			} else if (offhand.is(MerchantItems.SOVEREIGNS_SIGNET)) {
				scaled *= (1.0F + SOVEREIGNS_SIGNET_DAMAGE_BONUS);
			} else if (offhand.is(MerchantItems.TITANS_CORE)) {
				scaled *= (1.0F + TITANS_CORE_DAMAGE_BONUS);
			} else if (offhand.is(MerchantItems.REAPERS_SCYTHE_CHARM) && target.getHealth() <= target.getMaxHealth() * 0.5F) {
				scaled *= (1.0F + REAPERS_SCYTHE_EXECUTE_BONUS);
			}
			if (hasInInventory(attacker, MerchantItems.ASTRAL_CROWN)) {
				scaled *= (1.0F + ASTRAL_CROWN_DAMAGE_BONUS);
			}
		}
		if (target instanceof ServerPlayer defender && defender.getOffhandItem().is(MerchantItems.GLASS_CANNON_PRISM)) {
			scaled *= (1.0F + GLASS_CANNON_INCOMING_BONUS);
		}
		return scaled;
	}

	/** Checks whether the player has reached the required Tier-2 RPG job without sending a warning. */
	@SuppressWarnings("unchecked")
	public static boolean hasTier2Class(final ServerPlayer player, final String jobKey) {
		Object rawShare = FabricLoader.getInstance().getObjectShare().get(JOBS_SHARE_KEY);
		if (!(rawShare instanceof Map<?, ?> share)) {
			return false;
		}
		Object fnObj = share.get("isAtLeast");
		if (!(fnObj instanceof BiFunction<?, ?, ?> fn)) {
			return false;
		}
		try {
			return Boolean.TRUE.equals(((BiFunction<ServerPlayer, String, Boolean>) fn).apply(player, jobKey));
		} catch (RuntimeException | LinkageError ignored) {
			return false;
		}
	}

	/** Enforces a Tier-2 class gate and sends a pure-ASCII warning when unmet. */
	public static boolean requireTier2Class(final ServerPlayer player, final String jobKey, final String displayName) {
		if (hasTier2Class(player, jobKey)) {
			return true;
		}
		long now = player.level().getGameTime();
		Long last = LAST_CLASS_WARNING_TICK.get(player.getUUID());
		if (last == null || now - last >= 20L) {
			LAST_CLASS_WARNING_TICK.put(player.getUUID(), now);
			player.sendSystemMessage(Component.literal("Requires Tier-2 class (" + displayName + ") to wield this weapon.")
				.withStyle(ChatFormatting.RED));
		}
		return false;
	}

	/** Schedules a 50-tick sky-pillar telegraph and random boss summon for the Calamity Bell. */
	public static void scheduleCalamitySummon(final ServerLevel level, final ServerPlayer summoner, final Vec3 pos, final int ticks) {
		synchronized (PENDING_CALAMITIES) {
			PENDING_CALAMITIES.add(new PendingCalamity(level, summoner.getUUID(), pos, ticks));
		}
	}

	public static void trackEclipseArrow(final AbstractArrow arrow) {
		ECLIPSE_ARROWS.add(arrow.getUUID());
	}

	/** Fires a homing astral spark at the nearest hostile within 14 blocks. */
	public static boolean fireAstralSpark(final ServerLevel level, final ServerPlayer caster, final @Nullable LivingEntity preferred) {
		LivingEntity target = preferred != null && preferred.isAlive() && preferred != caster ? preferred : null;
		if (target == null) {
			AABB box = caster.getBoundingBox().inflate(ASTRAL_SPARK_RANGE);
			double bestDist = Double.MAX_VALUE;
			for (LivingEntity candidate : level.getEntitiesOfClass(LivingEntity.class, box,
				e -> e.isAlive() && e != caster && e instanceof Enemy)) {
				double d = candidate.distanceToSqr(caster);
				if (d < bestDist) {
					bestDist = d;
					target = candidate;
				}
			}
		}
		if (target == null) {
			return false;
		}
		Vec3 start = caster.getEyePosition().add(0.0, -0.2, 0.0);
		Vec3 end = target.position().add(0.0, target.getBbHeight() * 0.5, 0.0);
		int steps = 12;
		for (int i = 0; i <= steps; i++) {
			double t = i / (double) steps;
			Vec3 pt = start.lerp(end, t);
			level.sendParticles(ParticleTypes.END_ROD, pt.x, pt.y, pt.z, 2, 0.08, 0.08, 0.08, 0.01);
			if (i % 2 == 0) {
				level.sendParticles(ParticleTypes.REVERSE_PORTAL, pt.x, pt.y, pt.z, 2, 0.12, 0.12, 0.12, 0.02);
			}
		}
		level.playSound(null, caster.blockPosition(), SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 0.9F, 1.45F);
		target.hurtServer(level, level.damageSources().indirectMagic(caster, caster), ASTRAL_SPARK_DAMAGE);
		return true;
	}

	private static void applyWorldbreakerHit(final ServerPlayer attacker, final LivingEntity primary) {
		int hits = WORLDBREAKER_HITS.getOrDefault(attacker.getUUID(), 0) + 1;
		if (hits < 3) {
			WORLDBREAKER_HITS.put(attacker.getUUID(), hits);
			return;
		}
		WORLDBREAKER_HITS.put(attacker.getUUID(), 0);
		if (!(primary.level() instanceof ServerLevel level)) {
			return;
		}
		float atk = (float) attacker.getAttributeValue(Attributes.ATTACK_DAMAGE);
		float aoeDamage = Math.max(8.0F, atk * WORLDBREAKER_AOE_MULT);
		Vec3 center = primary.position();
		AABB box = primary.getBoundingBox().inflate(WORLDBREAKER_RADIUS);
		for (LivingEntity foe : level.getEntitiesOfClass(LivingEntity.class, box,
			e -> e.isAlive() && e != attacker && (e instanceof Enemy || e == primary))) {
			if (foe.distanceToSqr(center) <= WORLDBREAKER_RADIUS * WORLDBREAKER_RADIUS) {
				foe.hurtServer(level, level.damageSources().playerAttack(attacker), aoeDamage);
			}
		}
		level.sendParticles(ParticleTypes.FLAME, center.x, center.y + 0.6, center.z, 36, 1.8, 0.35, 1.8, 0.08);
		level.sendParticles(ParticleTypes.EXPLOSION, center.x, center.y + 0.8, center.z, 4, 1.2, 0.4, 1.2, 0.05);
		level.playSound(null, primary.blockPosition(), SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS, 0.85F, 0.9F);
	}

	private static void applyDawnbladePulse(final ServerPlayer attacker, final LivingEntity target) {
		if (!(attacker.level() instanceof ServerLevel level)) {
			return;
		}
		attacker.heal(DAWNBLADE_HEAL_AMOUNT);
		AABB box = attacker.getBoundingBox().inflate(DAWNBLADE_HEAL_RADIUS);
		for (ServerPlayer ally : level.getEntitiesOfClass(ServerPlayer.class, box, p -> p.isAlive() && p != attacker && !p.isSpectator())) {
			ally.heal(DAWNBLADE_HEAL_AMOUNT);
			level.sendParticles(ParticleTypes.WAX_ON, ally.getX(), ally.getY() + 1.0, ally.getZ(), 8, 0.4, 0.5, 0.4, 0.05);
		}
		level.sendParticles(ParticleTypes.WAX_ON, attacker.getX(), attacker.getY() + 1.0, attacker.getZ(), 12, 0.6, 0.5, 0.6, 0.06);
		level.sendParticles(ParticleTypes.END_ROD, target.getX(), target.getY() + 1.0, target.getZ(), 12, 0.4, 0.6, 0.4, 0.08);
		level.playSound(null, attacker.blockPosition(), SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.PLAYERS, 0.65F, 1.3F);
	}

	private static boolean isUndeadOrBoss(final LivingEntity target) {
		if (target.is(EntityTypeTags.UNDEAD)) {
			return true;
		}
		return target.getMaxHealth() >= 100.0F
			|| target.entityTags().contains(CalamityBellItem.CALAMITY_BOSS_TAG)
			|| target.entityTags().contains(TOWER_WARDEN_TAG)
			|| target.entityTags().contains(TowerBosses.TYRANT_TAG);
	}

	private static void tickPendingCalamities(final MinecraftServer server) {
		List<PendingCalamity> ready = new ArrayList<>();
		synchronized (PENDING_CALAMITIES) {
			Iterator<PendingCalamity> it = PENDING_CALAMITIES.iterator();
			while (it.hasNext()) {
				PendingCalamity pending = it.next();
				pending.ticksLeft--;
				spawnSkyPillarParticles(pending.level, pending.pos);
				if (pending.ticksLeft <= 0) {
					ready.add(pending);
					it.remove();
				}
			}
		}
		for (PendingCalamity pending : ready) {
			summonCalamityBoss(server, pending);
		}
	}

	private static void spawnSkyPillarParticles(final ServerLevel level, final Vec3 pos) {
		for (int y = 0; y <= 18; y += 2) {
			level.sendParticles(ParticleTypes.END_ROD, pos.x, pos.y + y, pos.z, 2, 0.25, 0.4, 0.25, 0.02);
			level.sendParticles(ParticleTypes.FLAME, pos.x, pos.y + y, pos.z, 2, 0.35, 0.3, 0.35, 0.02);
			level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, pos.x, pos.y + y, pos.z, 2, 0.35, 0.3, 0.35, 0.02);
		}
	}

	@SuppressWarnings("unchecked")
	private static void summonCalamityBoss(final MinecraftServer server, final PendingCalamity pending) {
		ServerLevel level = pending.level;
		Vec3 pos = pending.pos;
		RandomSource random = level.getRandom();
		ServerPlayer summoner = server.getPlayerList().getPlayer(pending.summonerId);
		int bestFloor = summoner != null ? Math.max(10, TowerMerchants.bestFloor(summoner)) : 25;

		List<String> pool = new ArrayList<>(List.of("wither", "warden", "elder_guardian", "tower_boss"));
		Object rawAscension = FabricLoader.getInstance().getObjectShare().get(ASCENSION_SHARE_KEY);
		Map<?, ?> ascensionBridge = rawAscension instanceof Map<?, ?> map ? map : null;
		if (ascensionBridge != null) {
			if (ascensionBridge.get("spawnAurelius") instanceof BiFunction<?, ?, ?>) {
				pool.add("aurelius");
			}
			if (ascensionBridge.get("spawnVespera") instanceof BiFunction<?, ?, ?>) {
				pool.add("vespera");
			}
		}

		String choice = pool.get(random.nextInt(pool.size()));
		Mob boss = null;
		if ("aurelius".equals(choice) && ascensionBridge != null) {
			try {
				Object made = ((BiFunction<ServerLevel, Vec3, Object>) ascensionBridge.get("spawnAurelius")).apply(level, pos);
				if (made instanceof Mob m) {
					boss = m;
				}
			} catch (RuntimeException | LinkageError ignored) {
			}
		} else if ("vespera".equals(choice) && ascensionBridge != null) {
			try {
				Object made = ((BiFunction<ServerLevel, Vec3, Object>) ascensionBridge.get("spawnVespera")).apply(level, pos);
				if (made instanceof Mob m) {
					boss = m;
				}
			} catch (RuntimeException | LinkageError ignored) {
			}
		} else if ("tower_boss".equals(choice)) {
			TowerBosses.Raised raised = TowerBosses.create(level, bestFloor);
			if (raised != null) {
				boss = raised.mob();
				boss.setPos(pos.x, pos.y + 1.0, pos.z);
			}
		} else if ("warden".equals(choice)) {
			boss = EntityTypes.WARDEN.create(level, EntitySpawnReason.EVENT);
		} else if ("elder_guardian".equals(choice)) {
			boss = EntityTypes.ELDER_GUARDIAN.create(level, EntitySpawnReason.EVENT);
		}

		if (boss == null) {
			boss = EntityTypes.WITHER.create(level, EntitySpawnReason.EVENT);
		}
		if (boss == null) {
			return;
		}
		if (level.getEntity(boss.getUUID()) == null) {
			boss.setPos(pos.x, pos.y + 1.0, pos.z);
			level.addFreshEntity(boss);
		}
		boss.addTag(CalamityBellItem.CALAMITY_BOSS_TAG);
		boss.setPersistenceRequired();

		int bossLevel = computeCalamityBossLevel(server);
		scaleCalamityBoss(boss, bossLevel);

		level.playSound(null, boss.blockPosition(), SoundEvents.GENERIC_EXPLODE.value(), SoundSource.HOSTILE, 1.3F, 0.7F);
		level.sendParticles(ParticleTypes.EXPLOSION, pos.x, pos.y + 1.5, pos.z, 8, 1.5, 1.5, 1.5, 0.1);
		if (summoner != null) {
			summoner.sendSystemMessage(Component.literal("[Calamity] " + boss.getName().getString() + " has answered the bell!")
				.withStyle(ChatFormatting.RED, ChatFormatting.BOLD));
		}
	}

	@SuppressWarnings("unchecked")
	private static int computeCalamityBossLevel(final MinecraftServer server) {
		int maxPlayerLevel = 0;
		Object rawStats = FabricLoader.getInstance().getObjectShare().get("mod-stella-rpg:stats");
		java.util.function.Function<ServerPlayer, Integer> levelFn = null;
		if (rawStats instanceof Map<?, ?> statsMap) {
			Object fn = statsMap.get("level");
			if (fn == null) {
				fn = statsMap.get("getLevel");
			}
			if (fn instanceof java.util.function.Function<?, ?> f) {
				levelFn = (java.util.function.Function<ServerPlayer, Integer>) f;
			}
		}
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			int lvl = player.experienceLevel;
			if (levelFn != null) {
				try {
					Integer rpgLvl = levelFn.apply(player);
					if (rpgLvl != null && rpgLvl > lvl) {
						lvl = rpgLvl;
					}
				} catch (RuntimeException | LinkageError ignored) {
				}
			}
			if (lvl > maxPlayerLevel) {
				maxPlayerLevel = lvl;
			}
		}
		return Math.max(100, maxPlayerLevel + 20);
	}

	private static void scaleCalamityBoss(final Mob boss, final int bossLevel) {
		double hpScale = Math.max(2.0, bossLevel / 40.0);
		double atkScale = Math.max(1.5, bossLevel / 60.0);
		var hpAttr = boss.getAttribute(Attributes.MAX_HEALTH);
		if (hpAttr != null) {
			double nextHp = Math.max(hpAttr.getBaseValue(), hpAttr.getBaseValue() * hpScale);
			hpAttr.setBaseValue(nextHp);
			boss.setHealth((float) nextHp);
		}
		var atkAttr = boss.getAttribute(Attributes.ATTACK_DAMAGE);
		if (atkAttr != null) {
			atkAttr.setBaseValue(Math.max(atkAttr.getBaseValue(), atkAttr.getBaseValue() * atkScale));
		}
		String baseName = boss.getName().getString();
		if (!baseName.contains("[Lv.")) {
			boss.setCustomName(Component.literal("[Lv. " + bossLevel + "] " + baseName).withStyle(ChatFormatting.DARK_RED, ChatFormatting.BOLD));
			boss.setCustomNameVisible(true);
		}
	}

	private static void tickEclipseArrows(final MinecraftServer server) {
		if (ECLIPSE_ARROWS.isEmpty()) {
			return;
		}
		Iterator<UUID> it = ECLIPSE_ARROWS.iterator();
		while (it.hasNext()) {
			UUID id = it.next();
			AbstractArrow found = null;
			for (ServerLevel level : server.getAllLevels()) {
				Entity e = level.getEntity(id);
				if (e instanceof AbstractArrow arrow) {
					found = arrow;
					break;
				}
			}
			if (found == null || !found.isAlive() || found.onGround()) {
				it.remove();
				continue;
			}
			if (found.level() instanceof ServerLevel level) {
				level.sendParticles(ParticleTypes.ELECTRIC_SPARK, found.getX(), found.getY(), found.getZ(), 2, 0.05, 0.05, 0.05, 0.01);
				level.sendParticles(ParticleTypes.END_ROD, found.getX(), found.getY(), found.getZ(), 1, 0.02, 0.02, 0.02, 0.0);
			}
		}
	}

	private static void afterDeath(final LivingEntity entity, final DamageSource source) {
		if (!(entity.level() instanceof ServerLevel level)) {
			return;
		}
		if (source.getEntity() instanceof ServerPlayer killer && killer != entity
			&& killer.getOffhandItem().is(MerchantItems.REAPERS_SCYTHE_CHARM)) {
			killer.heal(Math.max(1.0F, killer.getMaxHealth() * REAPERS_SCYTHE_KILL_HEAL_RATIO));
		}
		RandomSource random = level.getRandom();
		if (entity.entityTags().contains(CalamityBellItem.CALAMITY_BOSS_TAG)) {
			int floor = 25;
			if (source.getEntity() instanceof ServerPlayer killer) {
				floor = Math.max(25, TowerMerchants.bestFloor(killer) + 10);
			}
			TowerElement element = TowerElement.values()[random.nextInt(TowerElement.values().length)];
			ItemStack rune = TowerRunes.rune(element, floor);
			level.addFreshEntity(new ItemEntity(level, entity.getX(), entity.getY() + 0.5, entity.getZ(), rune));

			Component msg = Component.literal("[Calamity] " + entity.getName().getString()
				+ " was defeated! A bonus high-tier Tower Rune drops from the wreckage.")
				.withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD);
			if (source.getEntity() instanceof ServerPlayer killer) {
				killer.sendSystemMessage(msg);
			}
		}

		if (entity.entityTags().contains(TOWER_WARDEN_TAG)) {
			int emeralds = 48 + random.nextInt(33);
			for (int left = emeralds; left > 0; left -= Items.EMERALD.getDefaultMaxStackSize()) {
				ItemStack stack = new ItemStack(Items.EMERALD, Math.min(left, Items.EMERALD.getDefaultMaxStackSize()));
				level.addFreshEntity(new ItemEntity(level, entity.getX(), entity.getY() + 0.5, entity.getZ(), stack));
			}
			int runeFloor = 25;
			TowerMobs.State state = TowerMobs.stateOf(entity);
			if (state != null) {
				runeFloor = Math.max(1, state.floor());
			} else if (source.getEntity() instanceof ServerPlayer killer) {
				runeFloor = Math.max(1, TowerMerchants.bestFloor(killer));
			}
			int runeCount = 3 + random.nextInt(3);
			for (int i = 0; i < runeCount; i++) {
				TowerElement element = TowerElement.values()[random.nextInt(TowerElement.values().length)];
				ItemStack rune = TowerRunes.rune(element, runeFloor);
				level.addFreshEntity(new ItemEntity(level, entity.getX(), entity.getY() + 0.5, entity.getZ(), rune));
			}
			if (runeFloor >= TowerChests.TIER2_BOOK_WARDEN_MIN_FLOOR) {
				ItemStack tier2Book = TowerChests.rollTier2Book(random, TowerChests.TIER2_BOOK_BOSS_DROP_CHANCE);
				if (!tier2Book.isEmpty()) {
					level.addFreshEntity(new ItemEntity(level, entity.getX(), entity.getY() + 0.5, entity.getZ(), tier2Book));
				}
			}
		}
	}
}
