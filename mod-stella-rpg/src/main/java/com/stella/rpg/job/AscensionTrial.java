package com.stella.rpg.job;

import com.stella.rpg.DescriptionLines;
import com.stella.rpg.ItemDescription;
import com.stella.rpg.RpgScale;
import com.stella.rpg.StellaRpg;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Registry;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.BossEvent;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.skeleton.WitherSkeleton;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.phys.Vec3;

/**
 * Lv. 45 Promotion Trial: The Twin Wardens of Ascension.
 * Summons Aurelius (Warden of Iron) and Vespera (Warden of Starlight) simultaneously.
 * - Twin Bond: within 6 blocks of each other, both take -20% damage.
 * - Ascended Enrage: when one twin dies, the survivor heals 25% HP, scales to 1.2x, and empowers its attacks.
 * - Arena Leash: leaving 32 blocks or dying resets the trial cleanly and despawns both twins.
 * - Victory: promotes player to Tier-2 class, grants +20 stat points, and fires Jobs.onPromotion hooks.
 */
public final class AscensionTrial {
	public static final double TWIN_BOND_RANGE = 6.0;
	public static final double TWIN_BOND_RANGE_SQR = TWIN_BOND_RANGE * TWIN_BOND_RANGE;
	public static final float TWIN_BOND_DAMAGE_MULTIPLIER = 0.80F;
	public static final float ENRAGE_HEAL_FRACTION = 0.25F;
	public static final double ENRAGE_SCALE = 1.2;
	public static final double ENRAGE_DAMAGE_MULTIPLIER = 1.30;
	public static final double ARENA_LEASH_RANGE = 32.0;
	public static final double ARENA_LEASH_RANGE_SQR = ARENA_LEASH_RANGE * ARENA_LEASH_RANGE;
	public static final double BOSS_BASE_HP = 220.0;

	public static final String TAG_WARDEN = "mod-stella-rpg.ascension_warden";
	public static final String TAG_AURELIUS = "mod-stella-rpg.warden_aurelius";
	public static final String TAG_VESPERA = "mod-stella-rpg.warden_vespera";

	private static final ResourceKey<Item> SEAL_KEY = ResourceKey.create(Registries.ITEM, StellaRpg.id("seal_of_ascension"));

	public static final SealOfAscensionItem SEAL_OF_ASCENSION = Registry.register(
		BuiltInRegistries.ITEM,
		SEAL_KEY,
		new SealOfAscensionItem(
			new Item.Properties().setId(SEAL_KEY).stacksTo(1)
				.component(ItemDescription.TYPE, new ItemLore(List.of(
					DescriptionLines.requires(Component.translatable("item.mod-stella-rpg.seal_of_ascension.requires").withStyle(ChatFormatting.WHITE)),
					DescriptionLines.desc(Component.translatable("item.mod-stella-rpg.seal_of_ascension.desc").withStyle(ChatFormatting.GRAY))
				)))
		)
	);

	private static final Map<UUID, TrialSession> ACTIVE_TRIALS = new ConcurrentHashMap<>();

	private static final class TrialSession {
		final UUID playerId;
		final ServerLevel level;
		final Vec3 anchor;
		final WitherSkeleton aurelius;
		final WitherSkeleton vespera;
		final ServerBossEvent bossBar;
		boolean enraged;
		int ticks;

		TrialSession(
			final UUID playerId, final ServerLevel level, final Vec3 anchor,
			final WitherSkeleton aurelius, final WitherSkeleton vespera
		) {
			this.playerId = playerId;
			this.level = level;
			this.anchor = anchor;
			this.aurelius = aurelius;
			this.vespera = vespera;
			this.bossBar = new ServerBossEvent(
				UUID.randomUUID(),
				Component.literal("Twin Wardens of Ascension").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD),
				BossEvent.BossBarColor.YELLOW,
				BossEvent.BossBarOverlay.NOTCHED_10
			);
		}
	}

	private AscensionTrial() {
	}

	public static void register() {
		ServerTickEvents.END_SERVER_TICK.register(AscensionTrial::tickAll);
		ServerLivingEntityEvents.AFTER_DEATH.register(AscensionTrial::onEntityDeath);
		ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer, newPlayer, alive) -> failTrial(oldPlayer.getUUID(), "You fell during the Promotion Trial. The Twin Wardens withdraw."));
		ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
			UUID id = handler.getPlayer().getUUID();
			failTrial(id, null);
			Tier2Passives.clear(id);
		});
		StellaRpg.LOGGER.debug("Registered AscensionTrial and {}", BuiltInRegistries.ITEM.getKey(SEAL_OF_ASCENSION));
	}

	/** Grants a Seal of Ascension to an eligible Lv. 45+ Tier-1 player. */
	public static boolean claimSeal(final ServerPlayer player) {
		Job job = Jobs.of(player);
		if (job.isTier2() || job.promotionTarget() == null || player.experienceLevel < Jobs.PROMOTION_MIN_LEVEL) {
			return false;
		}
		if (hasSeal(player)) {
			player.sendSystemMessage(Component.literal("[ASCENSION] You already carry a Seal of Ascension.")
				.withStyle(ChatFormatting.YELLOW));
			return false;
		}
		ItemStack stack = new ItemStack(SEAL_OF_ASCENSION);
		if (!player.getInventory().add(stack) && !stack.isEmpty()) {
			player.level().addFreshEntity(new ItemEntity(player.level(), player.getX(), player.getY(), player.getZ(), stack));
		}
		player.sendSystemMessage(Component.literal("[ASCENSION] Received Seal of Ascension! Right-click it in an open area to summon the Twin Wardens.")
			.withStyle(ChatFormatting.GOLD));
		return true;
	}

	public static boolean hasSeal(final ServerPlayer player) {
		for (ItemStack stack : player.getInventory().getNonEquipmentItems()) {
			if (stack.is(SEAL_OF_ASCENSION)) {
				return true;
			}
		}
		return player.getOffhandItem().is(SEAL_OF_ASCENSION);
	}

	private static void consumeSeal(final ServerPlayer player) {
		for (ItemStack stack : player.getInventory().getNonEquipmentItems()) {
			if (stack.is(SEAL_OF_ASCENSION)) {
				stack.shrink(1);
				player.getInventory().setChanged();
				return;
			}
		}
		if (player.getOffhandItem().is(SEAL_OF_ASCENSION)) {
			player.getOffhandItem().shrink(1);
		}
	}

	public static boolean isInTrial(final ServerPlayer player) {
		return ACTIVE_TRIALS.containsKey(player.getUUID());
	}

	/** Applies Twin Bond -20% damage reduction when both wardens are alive within 6 blocks. */
	public static float modifyIncomingDamage(final LivingEntity victim, final float amount) {
		if (!victim.entityTags().contains(TAG_WARDEN)) {
			return amount;
		}
		for (TrialSession session : ACTIVE_TRIALS.values()) {
			if (session.aurelius == victim || session.vespera == victim) {
				if (session.aurelius.isAlive() && session.vespera.isAlive()
					&& session.aurelius.distanceToSqr(session.vespera) <= TWIN_BOND_RANGE_SQR) {
					return amount * TWIN_BOND_DAMAGE_MULTIPLIER;
				}
				return amount;
			}
		}
		return amount;
	}

	public static boolean start(final ServerPlayer player) {
		if (ACTIVE_TRIALS.containsKey(player.getUUID())) {
			player.sendSystemMessage(Component.literal("[ASCENSION] Your Promotion Trial is already underway!")
				.withStyle(ChatFormatting.YELLOW));
			return false;
		}
		if (!(player.level() instanceof ServerLevel level)) {
			return false;
		}
		Vec3 anchor = player.position();
		Vec3 look = player.getLookAngle();
		double fx = look.x;
		double fz = look.z;
		double horiz = Math.hypot(fx, fz);
		if (horiz < 0.001) {
			fx = 1.0;
			fz = 0.0;
		} else {
			fx /= horiz;
			fz /= horiz;
		}
		double rx = -fz;
		double rz = fx;
		Vec3 aureliusPos = anchor.add(fx * 7.0 + rx * 3.0, 0.5, fz * 7.0 + rz * 3.0);
		Vec3 vesperaPos = anchor.add(fx * 7.0 - rx * 3.0, 0.5, fz * 7.0 - rz * 3.0);

		WitherSkeleton aurelius = spawnWarden(level, aureliusPos, true, player);
		WitherSkeleton vespera = spawnWarden(level, vesperaPos, false, player);
		if (aurelius == null || vespera == null) {
			if (aurelius != null) {
				aurelius.discard();
			}
			if (vespera != null) {
				vespera.discard();
			}
			return false;
		}

		TrialSession session = new TrialSession(player.getUUID(), level, anchor, aurelius, vespera);
		session.bossBar.addPlayer(player);
		ACTIVE_TRIALS.put(player.getUUID(), session);

		level.playSound(null, player.blockPosition(), SoundEvents.WITHER_SPAWN, SoundSource.HOSTILE, 0.9F, 1.1F);
		level.sendParticles(ParticleTypes.END_ROD, aureliusPos.x, aureliusPos.y + 1.0, aureliusPos.z, 24, 0.6, 0.8, 0.6, 0.08);
		level.sendParticles(ParticleTypes.ENCHANT, vesperaPos.x, vesperaPos.y + 1.0, vesperaPos.z, 24, 0.6, 0.8, 0.6, 0.12);
		player.sendSystemMessage(Component.literal(
			"[ASCENSION] The Twin Wardens of Ascension have arrived! Defeat BOTH Aurelius and Vespera within 32 blocks to ascend."
		).withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
		return true;
	}

	private static WitherSkeleton spawnWarden(
		final ServerLevel level, final Vec3 pos, final boolean isAurelius, final ServerPlayer target
	) {
		WitherSkeleton boss = EntityTypes.WITHER_SKELETON.create(level, EntitySpawnReason.MOB_SUMMONED);
		if (boss == null) {
			return null;
		}
		boss.setPos(pos.x, pos.y, pos.z);
		boss.setPersistenceRequired();
		boss.addTag(TAG_WARDEN);
		boss.addTag(isAurelius ? TAG_AURELIUS : TAG_VESPERA);

		double maxHp = BOSS_BASE_HP * RpgScale.k();
		AttributeInstance hpAttr = boss.getAttribute(Attributes.MAX_HEALTH);
		if (hpAttr != null) {
			hpAttr.setBaseValue(maxHp);
		}
		boss.setHealth((float) maxHp);

		AttributeInstance atkAttr = boss.getAttribute(Attributes.ATTACK_DAMAGE);
		if (atkAttr != null) {
			atkAttr.setBaseValue(isAurelius ? 12.0 : 8.0);
		}
		AttributeInstance spdAttr = boss.getAttribute(Attributes.MOVEMENT_SPEED);
		if (spdAttr != null) {
			spdAttr.setBaseValue(isAurelius ? 0.31 : 0.28);
		}

		if (isAurelius) {
			boss.setCustomName(Component.literal("Aurelius, Warden of Iron").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
			boss.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.GOLDEN_SWORD));
			boss.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.GOLDEN_HELMET));
			boss.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.GOLDEN_CHESTPLATE));
			boss.setItemSlot(EquipmentSlot.LEGS, new ItemStack(Items.GOLDEN_LEGGINGS));
			boss.setItemSlot(EquipmentSlot.FEET, new ItemStack(Items.GOLDEN_BOOTS));
		} else {
			boss.setCustomName(Component.literal("Vespera, Warden of Starlight").withStyle(ChatFormatting.AQUA, ChatFormatting.BOLD));
			boss.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.AMETHYST_SHARD));
			boss.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.DIAMOND_HELMET));
			boss.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.DIAMOND_CHESTPLATE));
			boss.addEffect(new MobEffectInstance(MobEffects.GLOWING, 12000, 0, false, false));
		}
		boss.setCustomNameVisible(true);
		for (EquipmentSlot slot : EquipmentSlot.values()) {
			boss.setDropChance(slot, 0.0F);
		}
		boss.setTarget(target);
		level.addFreshEntity(boss);
		return boss;
	}

	private static void tickAll(final MinecraftServer server) {
		if (ACTIVE_TRIALS.isEmpty()) {
			return;
		}
		Iterator<Map.Entry<UUID, TrialSession>> it = ACTIVE_TRIALS.entrySet().iterator();
		while (it.hasNext()) {
			TrialSession session = it.next().getValue();
			ServerPlayer player = server.getPlayerList().getPlayer(session.playerId);
			if (player == null || !player.isAlive() || player.level() != session.level) {
				cleanup(session);
				it.remove();
				continue;
			}
			if (player.position().distanceToSqr(session.anchor) > ARENA_LEASH_RANGE_SQR) {
				player.sendSystemMessage(Component.literal("[ASCENSION] You left the 32-block trial arena! The Twin Wardens withdraw.")
					.withStyle(ChatFormatting.RED));
				cleanup(session);
				it.remove();
				continue;
			}

			boolean aAlive = session.aurelius.isAlive() && !session.aurelius.isRemoved();
			boolean vAlive = session.vespera.isAlive() && !session.vespera.isRemoved();
			if (!aAlive && !vAlive) {
				cleanup(session);
				it.remove();
				completeVictory(player);
				continue;
			}

			session.ticks++;
			updateBossBar(session, aAlive, vAlive);

			if (aAlive && vAlive && session.ticks % 20 == 0
				&& session.aurelius.distanceToSqr(session.vespera) <= TWIN_BOND_RANGE_SQR) {
				Vec3 mid = session.aurelius.position().add(session.vespera.position()).scale(0.5);
				session.level.sendParticles(ParticleTypes.END_ROD, mid.x, mid.y + 1.2, mid.z, 6, 0.4, 0.3, 0.4, 0.01);
			}

			if (aAlive) {
				session.aurelius.setTarget(player);
				tickAureliusAbilities(session, player);
			}
			if (vAlive) {
				session.vespera.setTarget(player);
				tickVesperaAbilities(session, player);
			}
		}
	}

	private static void tickAureliusAbilities(final TrialSession session, final ServerPlayer player) {
		double dmgMult = session.enraged ? ENRAGE_DAMAGE_MULTIPLIER : 1.0;
		int chargeCd = session.enraged ? 90 : 120;
		int slamCd = session.enraged ? 135 : 180;

		// Sundering Charge
		if (session.ticks % chargeCd == 0) {
			Vec3 dir = player.position().subtract(session.aurelius.position());
			double dist = dir.length();
			if (dist > 2.5 && dist < 24.0) {
				Vec3 dash = dir.normalize().scale(1.35);
				session.aurelius.setDeltaMovement(dash.x, 0.25, dash.z);
				session.level.playSound(null, session.aurelius.blockPosition(), SoundEvents.RAVAGER_ROAR, SoundSource.HOSTILE, 0.7F, 1.3F);
				session.level.sendParticles(ParticleTypes.CRIT, session.aurelius.getX(), session.aurelius.getY(0.5), session.aurelius.getZ(), 14, 0.5, 0.5, 0.5, 0.15);
				if (dist <= 6.0) {
					DamageSource src = session.level.damageSources().mobAttack(session.aurelius);
					player.hurtServer(session.level, src, (float) (10.0 * dmgMult * RpgScale.k()));
				}
			}
		}

		// Aegis Slam (5-block AoE)
		if (session.ticks % slamCd == 0 && session.aurelius.distanceToSqr(player) <= 25.0) {
			session.level.playSound(null, session.aurelius.blockPosition(), SoundEvents.ANVIL_LAND, SoundSource.HOSTILE, 0.8F, 0.8F);
			session.level.sendParticles(ParticleTypes.EXPLOSION, session.aurelius.getX(), session.aurelius.getY() + 0.3, session.aurelius.getZ(), 4, 1.5, 0.2, 1.5, 0.0);
			DamageSource src = session.level.damageSources().mobAttack(session.aurelius);
			player.hurtServer(session.level, src, (float) (12.0 * dmgMult * RpgScale.k()));
			player.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 50, 1));
		}
	}

	private static void tickVesperaAbilities(final TrialSession session, final ServerPlayer player) {
		double dmgMult = session.enraged ? ENRAGE_DAMAGE_MULTIPLIER : 1.0;
		int volleyCd = session.enraged ? 75 : 100;
		int novaCd = session.enraged ? 120 : 160;
		int blinkCd = session.enraged ? 105 : 140;

		// Starlight Volley
		if (session.ticks % volleyCd == 0 && session.vespera.distanceToSqr(player) <= 400.0) {
			session.level.playSound(null, session.vespera.blockPosition(), SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.HOSTILE, 0.9F, 1.4F);
			Vec3 start = session.vespera.getEyePosition();
			Vec3 end = player.getEyePosition();
			for (int step = 1; step <= 8; step++) {
				Vec3 p = start.lerp(end, step / 8.0);
				session.level.sendParticles(ParticleTypes.END_ROD, p.x, p.y, p.z, 2, 0.12, 0.12, 0.12, 0.01);
			}
			DamageSource src = session.level.damageSources().indirectMagic(session.vespera, session.vespera);
			player.hurtServer(session.level, src, (float) (9.0 * dmgMult * RpgScale.k()));
		}

		// Rift Nova (6-block arcane ring)
		if (session.ticks % novaCd == 0) {
			JobInnates.ring(session.level, ParticleTypes.WITCH, session.vespera.position(), 6.0, 24, 0.0);
			session.level.playSound(null, session.vespera.blockPosition(), SoundEvents.EVOKER_CAST_SPELL, SoundSource.HOSTILE, 0.9F, 0.9F);
			if (session.vespera.distanceToSqr(player) <= 36.0) {
				DamageSource src = session.level.damageSources().indirectMagic(session.vespera, session.vespera);
				player.hurtServer(session.level, src, (float) (11.0 * dmgMult * RpgScale.k()));
			}
		}

		// Phase Blink
		if (session.ticks % blinkCd == 0) {
			double angle = session.vespera.getRandom().nextDouble() * Math.PI * 2.0;
			double radius = 8.0 + session.vespera.getRandom().nextDouble() * 4.0;
			double tx = session.anchor.x + Math.cos(angle) * radius;
			double tz = session.anchor.z + Math.sin(angle) * radius;
			session.level.sendParticles(ParticleTypes.PORTAL, session.vespera.getX(), session.vespera.getY(0.5), session.vespera.getZ(), 18, 0.4, 0.6, 0.4, 0.2);
			session.vespera.teleportTo(tx, session.anchor.y + 0.5, tz);
			session.level.sendParticles(ParticleTypes.PORTAL, tx, session.anchor.y + 1.0, tz, 18, 0.4, 0.6, 0.4, 0.2);
		}
	}

	private static void onEntityDeath(final LivingEntity entity, final DamageSource source) {
		if (!entity.entityTags().contains(TAG_WARDEN)) {
			return;
		}
		for (TrialSession session : ACTIVE_TRIALS.values()) {
			if (session.aurelius == entity || session.vespera == entity) {
				WitherSkeleton survivor = (session.aurelius == entity) ? session.vespera : session.aurelius;
				if (survivor.isAlive() && !survivor.isRemoved() && !session.enraged) {
					triggerEnrage(session, survivor);
				}
				return;
			}
		}
	}

	private static void triggerEnrage(final TrialSession session, final WitherSkeleton survivor) {
		session.enraged = true;
		float heal = survivor.getMaxHealth() * ENRAGE_HEAL_FRACTION;
		survivor.setHealth(Math.min(survivor.getMaxHealth(), survivor.getHealth() + heal));
		AttributeInstance scale = survivor.getAttribute(Attributes.SCALE);
		if (scale != null) {
			scale.setBaseValue(ENRAGE_SCALE);
		}
		AttributeInstance atk = survivor.getAttribute(Attributes.ATTACK_DAMAGE);
		if (atk != null) {
			atk.setBaseValue(atk.getBaseValue() * ENRAGE_DAMAGE_MULTIPLIER);
		}
		session.bossBar.setColor(BossEvent.BossBarColor.RED);
		session.level.playSound(null, survivor.blockPosition(), SoundEvents.ENDER_DRAGON_GROWL, SoundSource.HOSTILE, 1.0F, 0.9F);
		session.level.sendParticles(ParticleTypes.FLAME, survivor.getX(), survivor.getY(0.6), survivor.getZ(), 32, 0.8, 0.8, 0.8, 0.08);
		ServerPlayer player = session.level.getServer().getPlayerList().getPlayer(session.playerId);
		if (player != null) {
			player.sendSystemMessage(Component.literal(
				"[ASCENSION] Ascended Enrage! The surviving Warden heals 25% HP and grows in power!"
			).withStyle(ChatFormatting.RED, ChatFormatting.BOLD));
		}
	}

	private static void updateBossBar(final TrialSession session, final boolean aAlive, final boolean vAlive) {
		float max = session.aurelius.getMaxHealth() + session.vespera.getMaxHealth();
		float cur = (aAlive ? session.aurelius.getHealth() : 0.0F) + (vAlive ? session.vespera.getHealth() : 0.0F);
		session.bossBar.setProgress(max > 0.0F ? Math.max(0.0F, Math.min(1.0F, cur / max)) : 0.0F);
	}

	private static void completeVictory(final ServerPlayer player) {
		consumeSeal(player);
		if (player.level() instanceof ServerLevel level) {
			level.playSound(null, player.blockPosition(), SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, SoundSource.PLAYERS, 1.0F, 1.0F);
			level.sendParticles(ParticleTypes.END_ROD, player.getX(), player.getY(0.6), player.getZ(), 40, 0.9, 1.0, 0.9, 0.12);
		}
		Jobs.promote(player);
	}

	private static void failTrial(final UUID playerId, final String reason) {
		TrialSession session = ACTIVE_TRIALS.remove(playerId);
		if (session == null) {
			return;
		}
		cleanup(session);
		if (reason != null && session.level.getServer() != null) {
			ServerPlayer player = session.level.getServer().getPlayerList().getPlayer(playerId);
			if (player != null) {
				player.sendSystemMessage(Component.literal("[ASCENSION] " + reason).withStyle(ChatFormatting.RED));
			}
		}
	}

	private static void cleanup(final TrialSession session) {
		session.bossBar.removeAllPlayers();
		if (session.aurelius != null && !session.aurelius.isRemoved()) {
			session.aurelius.discard();
		}
		if (session.vespera != null && !session.vespera.isRemoved()) {
			session.vespera.discard();
		}
	}
}
