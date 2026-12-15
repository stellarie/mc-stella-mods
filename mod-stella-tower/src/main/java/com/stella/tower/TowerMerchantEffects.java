package com.stella.tower;

import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.loot.v3.LootTableEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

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

	private static final Map<UUID, Integer> OVERDRIVE_REMAINING = new ConcurrentHashMap<>();

	private TowerMerchantEffects() {
	}

	public static void register() {
		ServerTickEvents.END_SERVER_TICK.register(TowerMerchantEffects::tick);
		ServerLivingEntityEvents.ALLOW_DAMAGE.register(TowerMerchantEffects::allowDamage);
		ServerLivingEntityEvents.AFTER_DAMAGE.register(TowerMerchantEffects::afterDamage);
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

		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			if (!player.isAlive() || player.isSpectator()) {
				continue;
			}
			if (player.getOffhandItem().is(MerchantItems.MERCHANTS_LUCKY_COIN)) {
				pullEmeralds(player);
			}
		}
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

	private static boolean allowDamage(final LivingEntity entity, final DamageSource source, final float amount) {
		if (amount <= 0.0F || source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
			return true;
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
		if (blocked || taken <= 0.0F) {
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

	/** Applies merchant weapon, elixir, and offhand damage multipliers. */
	public static float scaleDamage(final LivingEntity target, final DamageSource source, final float amount) {
		if (amount <= 0.0F) {
			return amount;
		}
		float scaled = amount;
		if (source.getEntity() instanceof ServerPlayer attacker && attacker != target) {
			if (source.getDirectEntity() == attacker && attacker.getMainHandItem().is(MerchantItems.GAMBLERS_BLADE)) {
				float r = attacker.getRandom().nextFloat();
				float mult = GAMBLER_MIN_MULT + (GAMBLER_MAX_MULT - GAMBLER_MIN_MULT) * (r * r);
				scaled *= mult;
				if (mult >= GAMBLER_JACKPOT_THRESHOLD && target.level() instanceof ServerLevel level) {
					level.playSound(null, target.blockPosition(), SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 1.0F, 1.4F);
					level.sendParticles(ParticleTypes.END_ROD, target.getX(), target.getY() + 1.0, target.getZ(), 18, 0.4, 0.6, 0.4, 0.12);
					attacker.sendOverlayMessage(Component.literal("[*] Jackpot!").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
				}
			}
			if (hasOverdrive(attacker)) {
				scaled *= (1.0F + OVERDRIVE_DAMAGE_BONUS);
			}
			ItemStack offhand = attacker.getOffhandItem();
			if (offhand.is(MerchantItems.ASTRAL_GRIMOIRE_FOCUS)) {
				scaled *= (1.0F + GRIMOIRE_DAMAGE_BONUS);
			} else if (offhand.is(MerchantItems.GLASS_CANNON_PRISM)) {
				scaled *= (1.0F + GLASS_CANNON_OUTGOING_BONUS);
			}
		}
		if (target instanceof ServerPlayer defender && defender.getOffhandItem().is(MerchantItems.GLASS_CANNON_PRISM)) {
			scaled *= (1.0F + GLASS_CANNON_INCOMING_BONUS);
		}
		return scaled;
	}
}
