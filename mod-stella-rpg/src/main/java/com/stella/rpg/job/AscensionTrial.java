package com.stella.rpg.job;

import com.mojang.serialization.Codec;
import com.stella.rpg.DescriptionLines;
import com.stella.rpg.ItemDescription;
import com.stella.rpg.RpgScale;
import com.stella.rpg.StellaRpg;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiFunction;
import java.util.function.Function;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.object.builder.v1.entity.FabricDefaultAttributeRegistry;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponents;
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
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.BossEvent;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.skeleton.AbstractSkeleton;
import net.minecraft.world.entity.monster.skeleton.WitherSkeleton;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Lv. 45 Promotion Trial: The Twin Wardens of Ascension.
 * Summons Aurelius (Warden of Iron) and Vespera (Warden of Starlight) simultaneously.
 * - Raid-Boss Durability: Blaze-Sovereign-tier HP, armor, toughness, knockback resistance,
 *   per-hit damage cap (3.5% Max HP), and rolling 1s burst dampening (8% Max HP/s ceiling).
 * - Twin Bond: within 8 blocks of each other, both take -30% damage with a live energy tether.
 * - Anti-Summon Pressure: Aegis Slam & Rift Nova deal 2.5x AoE damage + heavy knockback to nearby summons.
 * - Ascended Enrage: when one twin dies, the survivor heals 40% HP, scales to 1.45x, gains permanent
 *   glowing aura, faster cadence, and calls down meteor/lightning strikes.
 * - Arena Leash: leaving 32 blocks or dying resets the trial cleanly and despawns both twins.
 * - Victory: persists world-level wardensDefeated flag, promotes player to Tier-2 class, grants +20 stat points.
 */
public final class AscensionTrial {
	public static final double TWIN_BOND_RANGE = 8.0;
	public static final double TWIN_BOND_RANGE_SQR = TWIN_BOND_RANGE * TWIN_BOND_RANGE;
	public static final float TWIN_BOND_DAMAGE_MULTIPLIER = 0.70F;
	public static final float ENRAGE_HEAL_FRACTION = 0.40F;
	public static final double BASE_SCALE = 1.25;
	public static final double ENRAGE_SCALE = 1.45;
	public static final double ENRAGE_DAMAGE_MULTIPLIER = 1.40;
	public static final double ARENA_LEASH_RANGE = 32.0;
	public static final double ARENA_LEASH_RANGE_SQR = ARENA_LEASH_RANGE * ARENA_LEASH_RANGE;
	public static final int RETURN_PORTAL_DURATION_TICKS = 300; // 15 seconds
	public static final double RETURN_PORTAL_DISTANCE = 5.0;
	public static final double RETURN_PORTAL_TRIGGER_RADIUS = 1.6;
	public static final double RETURN_PORTAL_TRIGGER_RADIUS_SQR = RETURN_PORTAL_TRIGGER_RADIUS * RETURN_PORTAL_TRIGGER_RADIUS;

	/** Base HP in vanilla units; RpgScale.apply multiplies by RpgScale.k() on entity load. */
	public static final double BOSS_BASE_HP = 1200.0;
	public static final double AURELIUS_ARMOR = 18.0;
	public static final double VESPERA_ARMOR = 14.0;
	public static final double AURELIUS_TOUGHNESS = 12.0;
	public static final double VESPERA_TOUGHNESS = 8.0;
	public static final double AURELIUS_KNOCKBACK_RES = 0.90;
	public static final double VESPERA_KNOCKBACK_RES = 0.75;

	/** Per-hit and rolling-window burst dampening (anti-melt against rapid multi-hit spells). */
	public static final float MAX_HIT_HP_FRACTION = 0.035F;
	public static final int BURST_WINDOW_TICKS = 20;
	public static final float MAX_BURST_HP_FRACTION = 0.08F;
	public static final float BURST_STEP_DAMPENING = 0.35F;
	public static final float MIN_BURST_FACTOR = 0.25F;

	/** Bonus AoE multiplier against summoned/allied mobs targeting the Wardens. */
	public static final double ANTI_SUMMON_DAMAGE_MULTIPLIER = 2.5;

	public static final String TAG_WARDEN = "mod-stella-rpg.ascension_warden";
	public static final String TAG_AURELIUS = "mod-stella-rpg.warden_aurelius";
	public static final String TAG_VESPERA = "mod-stella-rpg.warden_vespera";
	public static final String TAG_PRACTICE = "mod-stella-rpg.ascension_practice";
	public static final String OBJECT_SHARE_KEY = "mod-stella-rpg:ascension";

	public static final class AureliusWarden extends WitherSkeleton {
		public AureliusWarden(final EntityType<? extends WitherSkeleton> type, final Level level) {
			super(type, level);
		}
	}

	public static final class VesperaWarden extends WitherSkeleton {
		public VesperaWarden(final EntityType<? extends WitherSkeleton> type, final Level level) {
			super(type, level);
		}
	}

	private static final ResourceKey<EntityType<?>> AURELIUS_KEY = ResourceKey.create(
		Registries.ENTITY_TYPE, StellaRpg.id("aurelius_warden")
	);
	private static final ResourceKey<EntityType<?>> VESPERA_KEY = ResourceKey.create(
		Registries.ENTITY_TYPE, StellaRpg.id("vespera_warden")
	);

	public static final EntityType<AureliusWarden> AURELIUS_WARDEN = Registry.register(
		BuiltInRegistries.ENTITY_TYPE,
		AURELIUS_KEY,
		EntityType.Builder.of(AureliusWarden::new, MobCategory.MONSTER)
			.sized(0.7F, 2.4F)
			.fireImmune()
			.clientTrackingRange(10)
			.build(AURELIUS_KEY)
	);

	public static final EntityType<VesperaWarden> VESPERA_WARDEN = Registry.register(
		BuiltInRegistries.ENTITY_TYPE,
		VESPERA_KEY,
		EntityType.Builder.of(VesperaWarden::new, MobCategory.MONSTER)
			.sized(0.7F, 2.4F)
			.fireImmune()
			.clientTrackingRange(10)
			.build(VESPERA_KEY)
	);

	public static final class AscensionProgress extends SavedData {
		public static final Codec<AscensionProgress> CODEC = Codec.BOOL.fieldOf("wardens_defeated")
			.codec()
			.xmap(AscensionProgress::new, p -> p.wardensDefeated);
		public static final SavedDataType<AscensionProgress> TYPE = new SavedDataType<>(
			StellaRpg.id("ascension_progress"),
			AscensionProgress::new,
			CODEC,
			DataFixTypes.LEVEL
		);

		private boolean wardensDefeated;

		public AscensionProgress() {
			this(false);
		}

		private AscensionProgress(final boolean wardensDefeated) {
			this.wardensDefeated = wardensDefeated;
		}

		public boolean isWardensDefeated() {
			return this.wardensDefeated;
		}

		public void markDefeated() {
			if (!this.wardensDefeated) {
				this.wardensDefeated = true;
				setDirty();
			}
		}
	}

	private static final ResourceKey<Item> SEAL_KEY = ResourceKey.create(Registries.ITEM, StellaRpg.id("seal_of_ascension"));
	private static final ResourceKey<Item> ECHO_KEY = ResourceKey.create(Registries.ITEM, StellaRpg.id("echo_of_ascension"));
	private static final ResourceKey<Item> AEGIS_KEY = ResourceKey.create(Registries.ITEM, StellaRpg.id("ironheart_aegis"));
	private static final ResourceKey<Item> ASTROLABE_KEY = ResourceKey.create(Registries.ITEM, StellaRpg.id("starlight_astrolabe"));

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

	public static final EchoOfAscensionItem ECHO_OF_ASCENSION = Registry.register(
		BuiltInRegistries.ITEM,
		ECHO_KEY,
		new EchoOfAscensionItem(
			new Item.Properties().setId(ECHO_KEY).stacksTo(1)
				.component(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true)
				.component(ItemDescription.TYPE, new ItemLore(List.of(
					DescriptionLines.desc(Component.literal("Summons the Twin Wardens in practice mode.").withStyle(ChatFormatting.AQUA)),
					DescriptionLines.desc(Component.literal("No promotion rewards, stat points, or relic drops.").withStyle(ChatFormatting.GRAY))
				)))
		)
	);

	public static final Item IRONHEART_AEGIS = Registry.register(
		BuiltInRegistries.ITEM,
		AEGIS_KEY,
		new Item(
			new Item.Properties().setId(AEGIS_KEY).stacksTo(1).fireResistant()
				.component(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true)
				.attributes(ItemAttributeModifiers.builder()
					.add(Attributes.ARMOR_TOUGHNESS,
						new AttributeModifier(StellaRpg.id("ironheart_aegis_toughness"), 4.0, AttributeModifier.Operation.ADD_VALUE),
						EquipmentSlotGroup.OFFHAND)
					.add(Attributes.KNOCKBACK_RESISTANCE,
						new AttributeModifier(StellaRpg.id("ironheart_aegis_kb"), 0.4, AttributeModifier.Operation.ADD_VALUE),
						EquipmentSlotGroup.OFFHAND)
					.add(Attributes.ATTACK_DAMAGE,
						new AttributeModifier(StellaRpg.id("ironheart_aegis_atk"), 0.12, AttributeModifier.Operation.ADD_MULTIPLIED_BASE),
						EquipmentSlotGroup.OFFHAND)
					.build())
				.component(ItemDescription.TYPE, new ItemLore(List.of(
					DescriptionLines.desc(Component.literal("Offhand Relic of Aurelius, Warden of Iron.").withStyle(ChatFormatting.GOLD)),
					DescriptionLines.desc(Component.literal("+4 Armor Toughness, +0.4 Knockback Res, +12% ATK.").withStyle(ChatFormatting.GRAY))
				)))
		)
	);

	public static final Item STARLIGHT_ASTROLABE = Registry.register(
		BuiltInRegistries.ITEM,
		ASTROLABE_KEY,
		new Item(
			new Item.Properties().setId(ASTROLABE_KEY).stacksTo(1).fireResistant()
				.component(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true)
				.attributes(ItemAttributeModifiers.builder()
					.add(Attributes.MOVEMENT_SPEED,
						new AttributeModifier(StellaRpg.id("starlight_astrolabe_speed"), 0.08, AttributeModifier.Operation.ADD_MULTIPLIED_BASE),
						EquipmentSlotGroup.OFFHAND)
					.build())
				.component(ItemDescription.TYPE, new ItemLore(List.of(
					DescriptionLines.desc(Component.literal("Offhand Relic of Vespera, Warden of Starlight.").withStyle(ChatFormatting.AQUA)),
					DescriptionLines.desc(Component.literal("+12% MATK, Speed I, and periodic Absorption I.").withStyle(ChatFormatting.GRAY))
				)))
		)
	);

	public static final AttachmentType<Boolean> WARDEN_RELICS_MIGRATED = AttachmentRegistry.createPersistent(
		StellaRpg.id("warden_relics_migrated"), Codec.BOOL
	);

	private static final Map<UUID, TrialSession> ACTIVE_TRIALS = new ConcurrentHashMap<>();
	private static final Map<UUID, BurstTracker> BURST_TRACKERS = new ConcurrentHashMap<>();
	private static final List<ReturnPortal> ACTIVE_PORTALS = new CopyOnWriteArrayList<>();

	private static final class ReturnPortal {
		final UUID ownerId;
		final ServerLevel portalLevel;
		final Vec3 pos;
		final Vec3 rightAxis;
		final ArmorStand label;
		int remainingTicks;
		int lastShownSeconds;

		ReturnPortal(
			final UUID ownerId, final ServerLevel portalLevel, final Vec3 pos,
			final Vec3 rightAxis, final ArmorStand label, final int durationTicks
		) {
			this.ownerId = ownerId;
			this.portalLevel = portalLevel;
			this.pos = pos;
			this.rightAxis = rightAxis;
			this.label = label;
			this.remainingTicks = durationTicks;
			this.lastShownSeconds = (durationTicks + 19) / 20;
		}
	}

	private static final class BurstTracker {
		int windowStartTick = -1000;
		int hitsInWindow;
		float damageInWindow;
	}

	private static final class TrialSession {
		final UUID playerId;
		final ServerLevel level;
		final Vec3 anchor;
		final WitherSkeleton aurelius;
		final WitherSkeleton vespera;
		final ServerBossEvent bossBar;
		final boolean practice;
		boolean enraged;
		int ticks;
		int aureliusChargeTrailTicks;

		TrialSession(
			final UUID playerId, final ServerLevel level, final Vec3 anchor,
			final WitherSkeleton aurelius, final WitherSkeleton vespera, final boolean practice
		) {
			this.playerId = playerId;
			this.level = level;
			this.anchor = anchor;
			this.aurelius = aurelius;
			this.vespera = vespera;
			this.practice = practice;
			this.bossBar = new ServerBossEvent(
				UUID.randomUUID(),
				Component.literal(practice ? "Twin Wardens of Ascension (Practice)" : "Twin Wardens of Ascension")
					.withStyle(practice ? ChatFormatting.AQUA : ChatFormatting.GOLD, ChatFormatting.BOLD),
				practice ? BossEvent.BossBarColor.BLUE : BossEvent.BossBarColor.YELLOW,
				BossEvent.BossBarOverlay.NOTCHED_10
			);
		}
	}

	private AscensionTrial() {
	}

	public static void register() {
		FabricDefaultAttributeRegistry.register(AURELIUS_WARDEN, AbstractSkeleton.createAttributes());
		FabricDefaultAttributeRegistry.register(VESPERA_WARDEN, AbstractSkeleton.createAttributes());

		Map<String, Object> sharedApi = Map.of(
			"wardensDefeated", (Function<MinecraftServer, Boolean>) AscensionTrial::areWardensDefeated,
			"spawnAurelius", (BiFunction<ServerLevel, Vec3, Mob>) AscensionTrial::spawnStandaloneAurelius,
			"spawnVespera", (BiFunction<ServerLevel, Vec3, Mob>) AscensionTrial::spawnStandaloneVespera
		);
		FabricLoader.getInstance().getObjectShare().put(OBJECT_SHARE_KEY, sharedApi);

		ServerTickEvents.END_SERVER_TICK.register(AscensionTrial::tickAll);
		ServerLivingEntityEvents.AFTER_DEATH.register(AscensionTrial::onEntityDeath);
		ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer, newPlayer, alive) -> {
			TrialSession session = ACTIVE_TRIALS.get(newPlayer.getUUID());
			if (session != null && hasSurvivingWarden(session)) {
				session.bossBar.addPlayer(newPlayer);
				newPlayer.sendSystemMessage(Component.literal(
					"[ASCENSION] The Twin Wardens still await you! Right-click your Seal of Ascension to open a 15s Return Portal."
				).withStyle(ChatFormatting.LIGHT_PURPLE));
			}
		});
		ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
			ServerPlayer player = handler.getPlayer();
			if (Jobs.of(player).isTier2() && !Boolean.TRUE.equals(player.getAttached(WARDEN_RELICS_MIGRATED))) {
				player.setAttached(WARDEN_RELICS_MIGRATED, true);
				markWardensDefeated(server);
				giveOrDrop(player, new ItemStack(IRONHEART_AEGIS));
				giveOrDrop(player, new ItemStack(STARLIGHT_ASTROLABE));
				player.sendSystemMessage(Component.literal(
					"[ASCENSION] Tier-2 migration: granted Ironheart Aegis & Starlight Astrolabe and unlocked Tower Warden floors!"
				).withStyle(ChatFormatting.GOLD));
			}
			TrialSession session = ACTIVE_TRIALS.get(player.getUUID());
			if (session != null && hasSurvivingWarden(session)) {
				session.bossBar.addPlayer(player);
			}
		});
		ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
			UUID id = handler.getPlayer().getUUID();
			Tier2Passives.clear(id);
		});
		ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
			for (TrialSession session : ACTIVE_TRIALS.values()) {
				cleanup(session);
			}
			ACTIVE_TRIALS.clear();
			for (ReturnPortal portal : ACTIVE_PORTALS) {
				discardPortal(portal);
			}
			ACTIVE_PORTALS.clear();
			BURST_TRACKERS.clear();
		});
		StellaRpg.LOGGER.debug("Registered AscensionTrial, custom Wardens, and {}", BuiltInRegistries.ITEM.getKey(SEAL_OF_ASCENSION));
	}

	public static boolean areWardensDefeated(final MinecraftServer server) {
		if (server == null) {
			return false;
		}
		ServerLevel overworld = server.overworld();
		if (overworld == null) {
			return false;
		}
		return overworld.getDataStorage().computeIfAbsent(AscensionProgress.TYPE).isWardensDefeated();
	}

	private static void markWardensDefeated(final MinecraftServer server) {
		if (server == null) {
			return;
		}
		ServerLevel overworld = server.overworld();
		if (overworld != null) {
			overworld.getDataStorage().computeIfAbsent(AscensionProgress.TYPE).markDefeated();
		}
	}

	/** Spawns a standalone Aurelius scaled for tower/world combat without binding to a trial session. */
	public static Mob spawnStandaloneAurelius(final ServerLevel level, final Vec3 pos) {
		return spawnWarden(level, pos, true, null);
	}

	/** Spawns a standalone Vespera scaled for tower/world combat without binding to a trial session. */
	public static Mob spawnStandaloneVespera(final ServerLevel level, final Vec3 pos) {
		return spawnWarden(level, pos, false, null);
	}

	private static void giveOrDrop(final ServerPlayer player, final ItemStack stack) {
		if (!player.getInventory().add(stack) && !stack.isEmpty()) {
			player.level().addFreshEntity(new ItemEntity(player.level(), player.getX(), player.getY(), player.getZ(), stack));
		}
	}

	/** Grants an Echo of Ascension (practice rematch item) to any player. */
	public static void claimEcho(final ServerPlayer player) {
		ItemStack stack = new ItemStack(ECHO_OF_ASCENSION);
		if (!player.getInventory().add(stack) && !stack.isEmpty()) {
			player.level().addFreshEntity(new ItemEntity(player.level(), player.getX(), player.getY(), player.getZ(), stack));
		}
		player.sendSystemMessage(Component.literal("[ASCENSION] Received Echo of Ascension! Right-click it to practice against the Twin Wardens.")
			.withStyle(ChatFormatting.AQUA));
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

	public static boolean hasActiveTrial(final ServerPlayer player) {
		TrialSession session = ACTIVE_TRIALS.get(player.getUUID());
		return session != null && hasSurvivingWarden(session);
	}

	private static boolean hasSurvivingWarden(final TrialSession session) {
		boolean aAlive = session.aurelius != null && session.aurelius.isAlive() && !session.aurelius.isRemoved();
		boolean vAlive = session.vespera != null && session.vespera.isAlive() && !session.vespera.isRemoved();
		return aAlive || vAlive;
	}

	/**
	 * Opens a 15-second Return Portal 5 blocks in front of the challenger that teleports
	 * any player who walks through it back to the live Twin Wardens arena.
	 */
	public static boolean openReturnPortal(final ServerPlayer player) {
		TrialSession session = ACTIVE_TRIALS.get(player.getUUID());
		if (session == null || !hasSurvivingWarden(session)) {
			return false;
		}
		if (!(player.level() instanceof ServerLevel portalLevel)) {
			return false;
		}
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
		Vec3 rawPos = player.position().add(fx * RETURN_PORTAL_DISTANCE, 0.0, fz * RETURN_PORTAL_DISTANCE);
		Vec3 portalPos = findSafeStandingPos(portalLevel, rawPos.x, rawPos.y, rawPos.z);
		Vec3 rightAxis = new Vec3(-fz, 0.0, fx);

		ArmorStand label = EntityTypes.ARMOR_STAND.create(portalLevel, EntitySpawnReason.TRIGGERED);
		if (label != null) {
			label.setPos(portalPos.x, portalPos.y + 2.35, portalPos.z);
			label.setInvisible(true);
			label.setNoGravity(true);

			label.setSilent(true);
			label.setCustomName(Component.literal("Ascension Portal - 15s")
				.withStyle(ChatFormatting.LIGHT_PURPLE, ChatFormatting.BOLD));
			label.setCustomNameVisible(true);
			portalLevel.addFreshEntity(label);
		}

		ReturnPortal portal = new ReturnPortal(
			player.getUUID(), portalLevel, portalPos, rightAxis, label, RETURN_PORTAL_DURATION_TICKS
		);
		ACTIVE_PORTALS.add(portal);

		portalLevel.playSound(null, BlockPos.containing(portalPos), SoundEvents.END_PORTAL_SPAWN, SoundSource.PLAYERS, 0.85F, 1.25F);
		portalLevel.sendParticles(ParticleTypes.REVERSE_PORTAL, portalPos.x, portalPos.y + 1.2, portalPos.z, 40, 0.7, 1.0, 0.7, 0.12);
		portalLevel.sendParticles(ParticleTypes.END_ROD, portalPos.x, portalPos.y + 1.2, portalPos.z, 24, 0.6, 0.9, 0.6, 0.06);
		player.sendSystemMessage(Component.literal(
			"[ASCENSION] Return Portal opened for 15s! Step through to rejoin the Twin Wardens fight."
		).withStyle(ChatFormatting.LIGHT_PURPLE, ChatFormatting.BOLD));
		return true;
	}

	private static Vec3 findSafeStandingPos(final ServerLevel level, final double x, final double baseY, final double z) {
		int bx = (int) Math.floor(x);
		int bz = (int) Math.floor(z);
		int startY = (int) Math.floor(baseY);
		for (int dy = 0; dy <= 4; dy++) {
			if (isStandable(level, bx, startY + dy, bz)) {
				return new Vec3(x, startY + dy, z);
			}
			if (dy > 0 && isStandable(level, bx, startY - dy, bz)) {
				return new Vec3(x, startY - dy, z);
			}
		}
		return new Vec3(x, baseY, z);
	}

	private static boolean isStandable(final ServerLevel level, final int x, final int y, final int z) {
		BlockPos feet = new BlockPos(x, y, z);
		BlockPos head = feet.above();
		BlockPos below = feet.below();
		return level.getBlockState(feet).getCollisionShape(level, feet).isEmpty()
			&& level.getBlockState(head).getCollisionShape(level, head).isEmpty()
			&& !level.getBlockState(below).getCollisionShape(level, below).isEmpty();
	}

	private static void discardPortal(final ReturnPortal portal) {
		if (portal.label != null && !portal.label.isRemoved()) {
			portal.label.discard();
		}
	}

	private static void tickPortals() {
		if (ACTIVE_PORTALS.isEmpty()) {
			return;
		}
		for (ReturnPortal portal : ACTIVE_PORTALS) {
			TrialSession session = ACTIVE_TRIALS.get(portal.ownerId);
			portal.remainingTicks--;
			if (portal.remainingTicks <= 0 || session == null || !hasSurvivingWarden(session)) {
				discardPortal(portal);
				ACTIVE_PORTALS.remove(portal);
				continue;
			}

			int secs = (portal.remainingTicks + 19) / 20;
			if (secs != portal.lastShownSeconds) {
				portal.lastShownSeconds = secs;
				if (portal.label != null && !portal.label.isRemoved()) {
					portal.label.setCustomName(Component.literal("Ascension Portal - " + secs + "s")
						.withStyle(ChatFormatting.LIGHT_PURPLE, ChatFormatting.BOLD));
				}
			}

			if (portal.remainingTicks % 2 == 0) {
				emitReturnPortalParticles(portal);
			}

			Vec3 portalCenter = portal.pos.add(0.0, 1.0, 0.0);
			for (ServerPlayer p : portal.portalLevel.players()) {
				if (!p.isAlive() || p.isSpectator()) {
					continue;
				}
				if (p.position().add(0.0, 0.9, 0.0).distanceToSqr(portalCenter) <= RETURN_PORTAL_TRIGGER_RADIUS_SQR) {
					teleportToArena(p, session, portal);
				}
			}
		}
	}

	private static void emitReturnPortalParticles(final ReturnPortal portal) {
		double centerX = portal.pos.x;
		double centerY = portal.pos.y + 1.25;
		double centerZ = portal.pos.z;
		double radius = 1.15;
		double phase = portal.remainingTicks * 0.22;
		int points = 12;
		for (int i = 0; i < points; i++) {
			double angle = phase + (i * Math.PI * 2.0) / points;
			double cos = Math.cos(angle) * radius;
			double sin = Math.sin(angle) * radius;
			double px = centerX + portal.rightAxis.x * cos;
			double py = centerY + sin;
			double pz = centerZ + portal.rightAxis.z * cos;
			portal.portalLevel.sendParticles(
				(i % 2 == 0) ? ParticleTypes.REVERSE_PORTAL : ParticleTypes.PORTAL,
				px, py, pz, 1, 0.04, 0.04, 0.04, 0.02
			);
			if (i % 3 == 0) {
				portal.portalLevel.sendParticles(ParticleTypes.END_ROD, px, py, pz, 1, 0.02, 0.02, 0.02, 0.0);
			}
			if (i % 4 == 0) {
				portal.portalLevel.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, px, py, pz, 1, 0.03, 0.03, 0.03, 0.01);
			}
		}
	}

	private static void teleportToArena(
		final ServerPlayer player, final TrialSession session, final ReturnPortal portal
	) {
		Vec3 bossPos = session.anchor;
		if (session.aurelius != null && session.aurelius.isAlive() && !session.aurelius.isRemoved()) {
			bossPos = session.aurelius.position();
		} else if (session.vespera != null && session.vespera.isAlive() && !session.vespera.isRemoved()) {
			bossPos = session.vespera.position();
		}
		Vec3 offset = session.anchor.subtract(bossPos);
		double len = Math.hypot(offset.x, offset.z);
		Vec3 rawDest;
		if (len > 0.5) {
			rawDest = bossPos.add(offset.x / len * 6.0, 0.0, offset.z / len * 6.0);
		} else {
			rawDest = session.anchor.add(5.0, 0.0, 0.0);
		}
		Vec3 dest = findSafeStandingPos(session.level, rawDest.x, Math.max(session.anchor.y, bossPos.y), rawDest.z);

		portal.portalLevel.playSound(null, player.blockPosition(), SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 1.0F, 1.0F);
		portal.portalLevel.sendParticles(ParticleTypes.PORTAL, player.getX(), player.getY(0.5), player.getZ(), 28, 0.5, 0.8, 0.5, 0.2);

		player.teleportTo(session.level, dest.x, dest.y, dest.z, Set.of(), player.getYRot(), player.getXRot(), true);
		session.bossBar.addPlayer(player);

		session.level.playSound(null, BlockPos.containing(dest), SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 1.0F, 1.1F);
		session.level.sendParticles(ParticleTypes.PORTAL, dest.x, dest.y + 1.0, dest.z, 32, 0.5, 0.8, 0.5, 0.2);
		session.level.sendParticles(ParticleTypes.END_ROD, dest.x, dest.y + 1.0, dest.z, 16, 0.4, 0.7, 0.4, 0.05);
	}

	/**
	 * Applies Twin Bond (-30% within 8 blocks), per-hit damage cap (3.5% Max HP),
	 * and rolling 20-tick burst dampening (8% Max HP/s ceiling) in vanilla damage units.
	 */
	public static float modifyIncomingDamage(final LivingEntity victim, final float amount) {
		if (amount <= 0.0F || !victim.entityTags().contains(TAG_WARDEN)) {
			return amount;
		}
		float adjusted = amount;
		for (TrialSession session : ACTIVE_TRIALS.values()) {
			if (session.aurelius == victim || session.vespera == victim) {
				if (session.aurelius.isAlive() && session.vespera.isAlive()
					&& session.aurelius.distanceToSqr(session.vespera) <= TWIN_BOND_RANGE_SQR) {
					adjusted *= TWIN_BOND_DAMAGE_MULTIPLIER;
				}
				break;
			}
		}

		double k = Math.max(1.0, RpgScale.k());
		float vanillaMaxHp = (float) (victim.getMaxHealth() / k);
		float perHitCap = Math.max(1.0F, vanillaMaxHp * MAX_HIT_HP_FRACTION);
		adjusted = Math.min(adjusted, perHitCap);

		int nowTick = victim.tickCount;
		BurstTracker tracker = BURST_TRACKERS.computeIfAbsent(victim.getUUID(), id -> new BurstTracker());
		if (nowTick - tracker.windowStartTick >= BURST_WINDOW_TICKS) {
			tracker.windowStartTick = nowTick;
			tracker.hitsInWindow = 0;
			tracker.damageInWindow = 0.0F;
		}

		if (tracker.hitsInWindow > 0) {
			float damp = Math.max(MIN_BURST_FACTOR, 1.0F / (1.0F + BURST_STEP_DAMPENING * tracker.hitsInWindow));
			adjusted *= damp;
		}

		float windowCap = Math.max(perHitCap, vanillaMaxHp * MAX_BURST_HP_FRACTION);
		float remaining = Math.max(0.5F, windowCap - tracker.damageInWindow);
		if (tracker.damageInWindow >= windowCap) {
			adjusted = Math.min(adjusted, perHitCap * 0.15F);
		} else {
			adjusted = Math.min(adjusted, remaining);
		}

		tracker.hitsInWindow++;
		tracker.damageInWindow += adjusted;
		return adjusted;
	}

	public static boolean start(final ServerPlayer player) {
		return startInternal(player, false);
	}

	public static boolean startPractice(final ServerPlayer player) {
		return startInternal(player, true);
	}

	private static boolean startInternal(final ServerPlayer player, final boolean practice) {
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
		Vec3 aureliusPos = anchor.add(fx * 7.0 + rx * 3.5, 0.5, fz * 7.0 + rz * 3.5);
		Vec3 vesperaPos = anchor.add(fx * 7.0 - rx * 3.5, 0.5, fz * 7.0 - rz * 3.5);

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
		if (practice) {
			aurelius.addTag(TAG_PRACTICE);
			vespera.addTag(TAG_PRACTICE);
		}

		TrialSession session = new TrialSession(player.getUUID(), level, anchor, aurelius, vespera, practice);
		session.bossBar.addPlayer(player);
		ACTIVE_TRIALS.put(player.getUUID(), session);

		level.playSound(null, player.blockPosition(), SoundEvents.WITHER_SPAWN, SoundSource.HOSTILE, 1.0F, 0.95F);
		level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, aureliusPos.x, aureliusPos.y + 1.0, aureliusPos.z, 1, 0.0, 0.0, 0.0, 0.0);
		level.sendParticles(ParticleTypes.FLAME, aureliusPos.x, aureliusPos.y + 1.0, aureliusPos.z, 40, 0.8, 1.0, 0.8, 0.12);
		level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, vesperaPos.x, vesperaPos.y + 1.0, vesperaPos.z, 40, 0.8, 1.0, 0.8, 0.12);
		level.sendParticles(ParticleTypes.END_ROD, vesperaPos.x, vesperaPos.y + 1.0, vesperaPos.z, 32, 0.7, 1.0, 0.7, 0.10);
		player.sendSystemMessage(Component.literal(
			practice
				? "[ASCENSION] Practice Mode: The Echo of the Twin Wardens descends! (No rewards or relic drops.)"
				: "[ASCENSION] The Twin Wardens of Ascension descend! Defeat BOTH Aurelius and Vespera within 32 blocks to ascend."
		).withStyle(practice ? ChatFormatting.AQUA : ChatFormatting.GOLD, ChatFormatting.BOLD));
		return true;
	}

	private static ItemStack glinted(final Item item) {
		ItemStack stack = new ItemStack(item);
		stack.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
		return stack;
	}

	private static WitherSkeleton spawnWarden(
		final ServerLevel level, final Vec3 pos, final boolean isAurelius, final ServerPlayer target
	) {
		WitherSkeleton boss = isAurelius
			? AURELIUS_WARDEN.create(level, EntitySpawnReason.MOB_SUMMONED)
			: VESPERA_WARDEN.create(level, EntitySpawnReason.MOB_SUMMONED);
		if (boss == null) {
			return null;
		}
		boss.setPos(pos.x, pos.y, pos.z);
		boss.setPersistenceRequired();
		boss.addTag(TAG_WARDEN);
		boss.addTag(isAurelius ? TAG_AURELIUS : TAG_VESPERA);

		AttributeInstance hpAttr = boss.getAttribute(Attributes.MAX_HEALTH);
		if (hpAttr != null) {
			hpAttr.setBaseValue(BOSS_BASE_HP);
		}
		boss.setHealth((float) BOSS_BASE_HP);

		AttributeInstance armorAttr = boss.getAttribute(Attributes.ARMOR);
		if (armorAttr != null) {
			armorAttr.setBaseValue(isAurelius ? AURELIUS_ARMOR : VESPERA_ARMOR);
		}
		AttributeInstance toughAttr = boss.getAttribute(Attributes.ARMOR_TOUGHNESS);
		if (toughAttr != null) {
			toughAttr.setBaseValue(isAurelius ? AURELIUS_TOUGHNESS : VESPERA_TOUGHNESS);
		}
		AttributeInstance kbAttr = boss.getAttribute(Attributes.KNOCKBACK_RESISTANCE);
		if (kbAttr != null) {
			kbAttr.setBaseValue(isAurelius ? AURELIUS_KNOCKBACK_RES : VESPERA_KNOCKBACK_RES);
		}
		AttributeInstance scaleAttr = boss.getAttribute(Attributes.SCALE);
		if (scaleAttr != null) {
			scaleAttr.setBaseValue(BASE_SCALE);
		}
		boss.refreshDimensions();

		AttributeInstance atkAttr = boss.getAttribute(Attributes.ATTACK_DAMAGE);
		if (atkAttr != null) {
			atkAttr.setBaseValue(isAurelius ? 18.0 : 13.0);
		}
		AttributeInstance spdAttr = boss.getAttribute(Attributes.MOVEMENT_SPEED);
		if (spdAttr != null) {
			spdAttr.setBaseValue(isAurelius ? 0.33 : 0.30);
		}
		AttributeInstance followAttr = boss.getAttribute(Attributes.FOLLOW_RANGE);
		if (followAttr != null) {
			followAttr.setBaseValue(48.0);
		}

		if (isAurelius) {
			boss.setCustomName(Component.literal("Aurelius, Warden of Iron").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
			boss.setItemSlot(EquipmentSlot.MAINHAND, glinted(Items.NETHERITE_SWORD));
			boss.setItemSlot(EquipmentSlot.OFFHAND, glinted(Items.SHIELD));
			boss.setItemSlot(EquipmentSlot.HEAD, glinted(Items.GOLDEN_HELMET));
			boss.setItemSlot(EquipmentSlot.CHEST, glinted(Items.NETHERITE_CHESTPLATE));
			boss.setItemSlot(EquipmentSlot.LEGS, glinted(Items.NETHERITE_LEGGINGS));
			boss.setItemSlot(EquipmentSlot.FEET, glinted(Items.GOLDEN_BOOTS));
		} else {
			boss.setCustomName(Component.literal("Vespera, Warden of Starlight").withStyle(ChatFormatting.AQUA, ChatFormatting.BOLD));
			boss.setItemSlot(EquipmentSlot.MAINHAND, glinted(Items.AMETHYST_CLUSTER));
			boss.setItemSlot(EquipmentSlot.OFFHAND, glinted(Items.AMETHYST_SHARD));
			boss.setItemSlot(EquipmentSlot.HEAD, glinted(Items.DIAMOND_HELMET));
			boss.setItemSlot(EquipmentSlot.CHEST, glinted(Items.NETHERITE_CHESTPLATE));
			boss.setItemSlot(EquipmentSlot.LEGS, glinted(Items.DIAMOND_LEGGINGS));
			boss.setItemSlot(EquipmentSlot.FEET, glinted(Items.DIAMOND_BOOTS));
			boss.addEffect(new MobEffectInstance(MobEffects.GLOWING, 12000, 0, false, false));
		}
		boss.setCustomNameVisible(true);
		for (EquipmentSlot slot : EquipmentSlot.values()) {
			boss.setDropChance(slot, 0.0F);
		}
		if (target != null) {
			boss.setTarget(target);
		}
		level.addFreshEntity(boss);
		return boss;
	}

	private static void tickAll(final MinecraftServer server) {
		if (server.getTickCount() % 80 == 0) {
			for (ServerPlayer p : server.getPlayerList().getPlayers()) {
				if (p.isAlive() && p.getOffhandItem().is(STARLIGHT_ASTROLABE)) {
					p.addEffect(new MobEffectInstance(MobEffects.SPEED, 100, 0, true, false));
					p.addEffect(new MobEffectInstance(MobEffects.ABSORPTION, 100, 0, true, false));
				}
			}
		}
		tickPortals();
		if (ACTIVE_TRIALS.isEmpty()) {
			return;
		}
		Iterator<Map.Entry<UUID, TrialSession>> it = ACTIVE_TRIALS.entrySet().iterator();
		while (it.hasNext()) {
			TrialSession session = it.next().getValue();
			ServerPlayer player = server.getPlayerList().getPlayer(session.playerId);

			boolean aAlive = session.aurelius.isAlive() && !session.aurelius.isRemoved();
			boolean vAlive = session.vespera.isAlive() && !session.vespera.isRemoved();
			if (!aAlive && !vAlive) {
				boolean practice = session.practice;
				cleanup(session);
				it.remove();
				if (player != null) {
					completeVictory(player, practice);
				}
				continue;
			}

			session.ticks++;
			updateBossBar(session, aAlive, vAlive);

			if (session.ticks % 10 == 0) {
				emitArenaBoundary(session);
			}

			if (aAlive && vAlive && session.ticks % 5 == 0
				&& session.aurelius.distanceToSqr(session.vespera) <= TWIN_BOND_RANGE_SQR) {
				emitTwinBondTether(session);
			}

			ServerPlayer activeTarget = findArenaTarget(session, player);
			if (aAlive) {
				if (activeTarget != null) {
					session.aurelius.setTarget(activeTarget);
				}
				if (session.ticks % 3 == 0) {
					emitAureliusAura(session);
				}
				if (activeTarget != null) {
					tickAureliusAbilities(session, activeTarget);
				}
			}
			if (vAlive) {
				if (activeTarget != null) {
					session.vespera.setTarget(activeTarget);
				}
				if (session.ticks % 3 == 0) {
					emitVesperaAura(session);
				}
				if (activeTarget != null) {
					tickVesperaAbilities(session, activeTarget);
				}
			}
		}
	}

	private static ServerPlayer findArenaTarget(final TrialSession session, final ServerPlayer challenger) {
		if (challenger != null && challenger.isAlive() && !challenger.isSpectator()
			&& challenger.level() == session.level
			&& challenger.position().distanceToSqr(session.anchor) <= ARENA_LEASH_RANGE_SQR) {
			return challenger;
		}
		ServerPlayer nearest = null;
		double bestDist = ARENA_LEASH_RANGE_SQR;
		for (ServerPlayer candidate : session.level.players()) {
			if (!candidate.isAlive() || candidate.isSpectator()) {
				continue;
			}
			double d = candidate.position().distanceToSqr(session.anchor);
			if (d <= bestDist) {
				bestDist = d;
				nearest = candidate;
			}
		}
		return nearest;
	}

	private static void emitArenaBoundary(final TrialSession session) {
		int pillars = 16;
		double phase = (session.ticks % 80) / 80.0 * Math.PI * 2.0;
		for (int i = 0; i < pillars; i++) {
			double angle = (i * Math.PI * 2.0) / pillars + phase * 0.05;
			double px = session.anchor.x + Math.cos(angle) * ARENA_LEASH_RANGE;
			double pz = session.anchor.z + Math.sin(angle) * ARENA_LEASH_RANGE;
			boolean golden = (i % 2 == 0);
			for (int y = 0; y <= 4; y += 2) {
				session.level.sendParticles(
					golden ? ParticleTypes.FLAME : ParticleTypes.WITCH,
					px, session.anchor.y + 0.5 + y, pz,
					1, 0.08, 0.25, 0.08, 0.01
				);
			}
			session.level.sendParticles(
				golden ? ParticleTypes.END_ROD : ParticleTypes.REVERSE_PORTAL,
				px, session.anchor.y + 3.0, pz,
				1, 0.1, 0.8, 0.1, 0.01
			);
		}
	}

	private static void emitTwinBondTether(final TrialSession session) {
		Vec3 a = session.aurelius.getEyePosition();
		Vec3 b = session.vespera.getEyePosition();
		for (int i = 1; i <= 6; i++) {
			Vec3 p = a.lerp(b, i / 7.0);
			session.level.sendParticles(ParticleTypes.END_ROD, p.x, p.y, p.z, 1, 0.05, 0.05, 0.05, 0.0);
			session.level.sendParticles(ParticleTypes.ELECTRIC_SPARK, p.x, p.y, p.z, 1, 0.08, 0.08, 0.08, 0.01);
		}
	}

	private static void emitAureliusAura(final TrialSession session) {
		WitherSkeleton boss = session.aurelius;
		double angle = session.ticks * 0.28;
		double r = session.enraged ? 1.5 : 1.15;
		double cx = boss.getX();
		double cy = boss.getY(0.45);
		double cz = boss.getZ();
		for (int i = 0; i < 3; i++) {
			double a = angle + i * (Math.PI * 2.0 / 3.0);
			double px = cx + Math.cos(a) * r;
			double pz = cz + Math.sin(a) * r;
			session.level.sendParticles(ParticleTypes.FLAME, px, cy, pz, 1, 0.05, 0.08, 0.05, 0.01);
			if (i == 0) {
				session.level.sendParticles(ParticleTypes.LAVA, px, cy + 0.2, pz, 1, 0.0, 0.0, 0.0, 0.0);
			}
		}
		session.level.sendParticles(ParticleTypes.CRIT, cx, cy + 0.4, cz, session.enraged ? 4 : 2, 0.45, 0.5, 0.45, 0.04);
		if (session.aureliusChargeTrailTicks > 0) {
			session.aureliusChargeTrailTicks--;
			session.level.sendParticles(ParticleTypes.FLAME, cx, cy, cz, 6, 0.35, 0.3, 0.35, 0.05);
			session.level.sendParticles(ParticleTypes.LAVA, cx, cy, cz, 2, 0.25, 0.2, 0.25, 0.0);
		}
	}

	private static void emitVesperaAura(final TrialSession session) {
		WitherSkeleton boss = session.vespera;
		double angle = -session.ticks * 0.32;
		double r = session.enraged ? 1.55 : 1.2;
		double cx = boss.getX();
		double cy = boss.getY(0.6);
		double cz = boss.getZ();
		for (int i = 0; i < 3; i++) {
			double a = angle + i * (Math.PI * 2.0 / 3.0);
			double px = cx + Math.cos(a) * r;
			double pz = cz + Math.sin(a) * r;
			session.level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, px, cy + 0.3, pz, 1, 0.04, 0.06, 0.04, 0.01);
			session.level.sendParticles(ParticleTypes.END_ROD, px, cy - 0.1, pz, 1, 0.04, 0.06, 0.04, 0.0);
		}
		session.level.sendParticles(ParticleTypes.REVERSE_PORTAL, cx, cy, cz, session.enraged ? 6 : 3, 0.5, 0.6, 0.5, 0.03);
	}

	private static void punishNearbySummons(
		final TrialSession session, final WitherSkeleton caster, final double radius,
		final float bonusDamage, final double knockbackStrength, final boolean applyWither
	) {
		AABB box = caster.getBoundingBox().inflate(radius);
		List<Mob> nearby = session.level.getEntitiesOfClass(Mob.class, box,
			mob -> mob.isAlive() && !mob.entityTags().contains(TAG_WARDEN) && mob != caster);
		if (nearby.isEmpty()) {
			return;
		}
		DamageSource src = applyWither
			? session.level.damageSources().indirectMagic(caster, caster)
			: session.level.damageSources().mobAttack(caster);
		for (Mob summon : nearby) {
			summon.hurtServer(session.level, src, bonusDamage);
			Vec3 push = summon.position().subtract(caster.position());
			double len = Math.max(0.1, Math.hypot(push.x, push.z));
			summon.setDeltaMovement(push.x / len * knockbackStrength, 0.45, push.z / len * knockbackStrength);
			summon.needsSync = true;
			if (applyWither) {
				summon.addEffect(new MobEffectInstance(MobEffects.WITHER, 60, 1));
			}
		}
	}

	private static void tickAureliusAbilities(final TrialSession session, final ServerPlayer player) {
		double dmgMult = session.enraged ? ENRAGE_DAMAGE_MULTIPLIER : 1.0;
		int chargeCd = session.enraged ? 75 : 110;
		int slamCd = session.enraged ? 110 : 160;

		// Sundering Charge
		if (session.ticks % chargeCd == 0) {
			Vec3 dir = player.position().subtract(session.aurelius.position());
			double dist = dir.length();
			if (dist > 2.5 && dist < 26.0) {
				Vec3 dash = dir.normalize().scale(session.enraged ? 1.55 : 1.35);
				session.aurelius.setDeltaMovement(dash.x, 0.28, dash.z);
				session.aureliusChargeTrailTicks = 15;
				session.level.playSound(null, session.aurelius.blockPosition(), SoundEvents.RAVAGER_ROAR, SoundSource.HOSTILE, 0.85F, 1.2F);
				session.level.sendParticles(ParticleTypes.CRIT, session.aurelius.getX(), session.aurelius.getY(0.5), session.aurelius.getZ(), 20, 0.6, 0.6, 0.6, 0.18);
				session.level.sendParticles(ParticleTypes.FLAME, session.aurelius.getX(), session.aurelius.getY(0.5), session.aurelius.getZ(), 20, 0.6, 0.5, 0.6, 0.12);
				if (dist <= 6.5) {
					DamageSource src = session.level.damageSources().mobAttack(session.aurelius);
					player.hurtServer(session.level, src, (float) (12.0 * dmgMult * RpgScale.k()));
				}
			}
		}

		// Aegis Slam (6-block AoE + Anti-Summon Pressure)
		if (session.ticks % slamCd == 0) {
			double slamRadius = 6.0;
			if (session.aurelius.distanceToSqr(player) <= slamRadius * slamRadius) {
				session.level.playSound(null, session.aurelius.blockPosition(), SoundEvents.ANVIL_LAND, SoundSource.HOSTILE, 1.0F, 0.7F);
				session.level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, session.aurelius.getX(), session.aurelius.getY() + 0.3, session.aurelius.getZ(), 1, 0.0, 0.0, 0.0, 0.0);
				session.level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, session.aurelius.getX(), session.aurelius.getY() + 0.2, session.aurelius.getZ(), 24, 2.2, 0.3, 2.2, 0.04);
				JobInnates.ring(session.level, ParticleTypes.FLAME, session.aurelius.position().add(0.0, 0.3, 0.0), slamRadius, 32, 0.04);
				JobInnates.ring(session.level, ParticleTypes.LAVA, session.aurelius.position().add(0.0, 0.4, 0.0), slamRadius * 0.7, 16, 0.0);
				float baseDmg = (float) (14.0 * dmgMult * RpgScale.k());
				DamageSource src = session.level.damageSources().mobAttack(session.aurelius);
				player.hurtServer(session.level, src, baseDmg);
				player.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 60, 1));
				punishNearbySummons(session, session.aurelius, slamRadius + 1.5, (float) (baseDmg * ANTI_SUMMON_DAMAGE_MULTIPLIER), 1.4, false);
			}
		}

		// Enraged Meteor Strike
		if (session.enraged && session.ticks % 70 == 0) {
			Vec3 targetPos = player.position();
			session.level.playSound(null, player.blockPosition(), SoundEvents.GENERIC_EXPLODE.value(), SoundSource.HOSTILE, 0.9F, 0.85F);
			for (int y = 0; y <= 10; y += 2) {
				session.level.sendParticles(ParticleTypes.FLAME, targetPos.x, targetPos.y + y, targetPos.z, 8, 0.4, 0.4, 0.4, 0.06);
				session.level.sendParticles(ParticleTypes.LAVA, targetPos.x, targetPos.y + y, targetPos.z, 3, 0.3, 0.3, 0.3, 0.0);
			}
			session.level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, targetPos.x, targetPos.y + 0.5, targetPos.z, 1, 0.0, 0.0, 0.0, 0.0);
			DamageSource src = session.level.damageSources().mobAttack(session.aurelius);
			player.hurtServer(session.level, src, (float) (11.0 * dmgMult * RpgScale.k()));
			player.igniteForSeconds(4);
		}
	}

	private static void tickVesperaAbilities(final TrialSession session, final ServerPlayer player) {
		double dmgMult = session.enraged ? ENRAGE_DAMAGE_MULTIPLIER : 1.0;
		int volleyCd = session.enraged ? 60 : 95;
		int novaCd = session.enraged ? 100 : 150;
		int blinkCd = session.enraged ? 90 : 135;

		// Starlight Volley
		if (session.ticks % volleyCd == 0 && session.vespera.distanceToSqr(player) <= 484.0) {
			session.level.playSound(null, session.vespera.blockPosition(), SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.HOSTILE, 1.0F, 1.35F);
			Vec3 start = session.vespera.getEyePosition();
			Vec3 end = player.getEyePosition();
			for (int step = 1; step <= 10; step++) {
				Vec3 p = start.lerp(end, step / 10.0);
				session.level.sendParticles(ParticleTypes.END_ROD, p.x, p.y, p.z, 3, 0.14, 0.14, 0.14, 0.02);
				session.level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, p.x, p.y, p.z, 2, 0.12, 0.12, 0.12, 0.01);
			}
			DamageSource src = session.level.damageSources().indirectMagic(session.vespera, session.vespera);
			player.hurtServer(session.level, src, (float) (11.0 * dmgMult * RpgScale.k()));
		}

		// Rift Nova (7-block arcane ring + Anti-Summon Pressure)
		if (session.ticks % novaCd == 0) {
			double novaRadius = 7.0;
			JobInnates.ring(session.level, ParticleTypes.WITCH, session.vespera.position().add(0.0, 0.5, 0.0), novaRadius, 36, 0.02);
			JobInnates.ring(session.level, ParticleTypes.ELECTRIC_SPARK, session.vespera.position().add(0.0, 0.9, 0.0), novaRadius * 0.75, 28, 0.04);
			JobInnates.ring(session.level, ParticleTypes.REVERSE_PORTAL, session.vespera.position().add(0.0, 0.3, 0.0), novaRadius * 0.5, 20, 0.05);
			session.level.playSound(null, session.vespera.blockPosition(), SoundEvents.EVOKER_CAST_SPELL, SoundSource.HOSTILE, 1.0F, 0.85F);
			float baseDmg = (float) (13.0 * dmgMult * RpgScale.k());
			if (session.vespera.distanceToSqr(player) <= novaRadius * novaRadius) {
				DamageSource src = session.level.damageSources().indirectMagic(session.vespera, session.vespera);
				player.hurtServer(session.level, src, baseDmg);
			}
			punishNearbySummons(session, session.vespera, novaRadius + 1.5, (float) (baseDmg * ANTI_SUMMON_DAMAGE_MULTIPLIER), 1.3, true);
		}

		// Phase Blink
		if (session.ticks % blinkCd == 0) {
			double angle = session.vespera.getRandom().nextDouble() * Math.PI * 2.0;
			double radius = 8.0 + session.vespera.getRandom().nextDouble() * 4.5;
			double tx = session.anchor.x + Math.cos(angle) * radius;
			double tz = session.anchor.z + Math.sin(angle) * radius;
			session.level.sendParticles(ParticleTypes.REVERSE_PORTAL, session.vespera.getX(), session.vespera.getY(0.5), session.vespera.getZ(), 28, 0.5, 0.7, 0.5, 0.2);
			session.vespera.teleportTo(tx, session.anchor.y + 0.5, tz);
			session.level.sendParticles(ParticleTypes.REVERSE_PORTAL, tx, session.anchor.y + 1.0, tz, 28, 0.5, 0.7, 0.5, 0.2);
			session.level.sendParticles(ParticleTypes.ELECTRIC_SPARK, tx, session.anchor.y + 1.0, tz, 14, 0.5, 0.6, 0.5, 0.08);
		}

		// Enraged Starlight Lightning Strike
		if (session.enraged && session.ticks % 70 == 0) {
			Vec3 targetPos = player.position();
			LightningBolt bolt = EntityTypes.LIGHTNING_BOLT.create(session.level, EntitySpawnReason.TRIGGERED);
			if (bolt != null) {
				bolt.setPos(targetPos.x, targetPos.y, targetPos.z);
				bolt.setVisualOnly(true);
				session.level.addFreshEntity(bolt);
			}
			session.level.sendParticles(ParticleTypes.ELECTRIC_SPARK, targetPos.x, targetPos.y + 0.8, targetPos.z, 24, 0.7, 0.9, 0.7, 0.12);
			session.level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, targetPos.x, targetPos.y + 0.5, targetPos.z, 18, 0.6, 0.6, 0.6, 0.06);
			DamageSource src = session.level.damageSources().indirectMagic(session.vespera, session.vespera);
			player.hurtServer(session.level, src, (float) (11.0 * dmgMult * RpgScale.k()));
		}
	}

	private static void onEntityDeath(final LivingEntity entity, final DamageSource source) {
		if (!entity.entityTags().contains(TAG_WARDEN)) {
			return;
		}
		BURST_TRACKERS.remove(entity.getUUID());
		if (!entity.entityTags().contains(TAG_PRACTICE) && entity.level() instanceof ServerLevel level) {
			ItemStack relic = entity.entityTags().contains(TAG_AURELIUS)
				? new ItemStack(IRONHEART_AEGIS)
				: (entity.entityTags().contains(TAG_VESPERA) ? new ItemStack(STARLIGHT_ASTROLABE) : ItemStack.EMPTY);
			if (!relic.isEmpty()) {
				level.addFreshEntity(new ItemEntity(level, entity.getX(), entity.getY() + 0.5, entity.getZ(), relic));
			}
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
		survivor.refreshDimensions();
		AttributeInstance atk = survivor.getAttribute(Attributes.ATTACK_DAMAGE);
		if (atk != null) {
			atk.setBaseValue(atk.getBaseValue() * ENRAGE_DAMAGE_MULTIPLIER);
		}
		survivor.addEffect(new MobEffectInstance(MobEffects.GLOWING, 24000, 0, false, false));
		survivor.addEffect(new MobEffectInstance(MobEffects.SPEED, 24000, 1, false, false));
		survivor.addEffect(new MobEffectInstance(MobEffects.STRENGTH, 24000, 0, false, false));

		LightningBolt bolt = EntityTypes.LIGHTNING_BOLT.create(session.level, EntitySpawnReason.TRIGGERED);
		if (bolt != null) {
			bolt.setPos(survivor.getX(), survivor.getY(), survivor.getZ());
			bolt.setVisualOnly(true);
			session.level.addFreshEntity(bolt);
		}
		session.bossBar.setColor(BossEvent.BossBarColor.RED);
		session.level.playSound(null, survivor.blockPosition(), SoundEvents.ENDER_DRAGON_GROWL, SoundSource.HOSTILE, 1.2F, 0.8F);
		session.level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, survivor.getX(), survivor.getY(0.6), survivor.getZ(), 1, 0.0, 0.0, 0.0, 0.0);
		session.level.sendParticles(ParticleTypes.FLAME, survivor.getX(), survivor.getY(0.6), survivor.getZ(), 48, 1.0, 1.0, 1.0, 0.12);
		session.level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, survivor.getX(), survivor.getY(0.6), survivor.getZ(), 48, 1.0, 1.0, 1.0, 0.12);
		ServerPlayer player = session.level.getServer().getPlayerList().getPlayer(session.playerId);
		if (player != null) {
			player.sendSystemMessage(Component.literal(
				"[ASCENSION] ASCENDED ENRAGE! The surviving Warden heals 40% HP, towers in size, and unleashes cataclysmic strikes!"
			).withStyle(ChatFormatting.RED, ChatFormatting.BOLD));
		}
	}

	private static void updateBossBar(final TrialSession session, final boolean aAlive, final boolean vAlive) {
		float max = session.aurelius.getMaxHealth() + session.vespera.getMaxHealth();
		float cur = (aAlive ? session.aurelius.getHealth() : 0.0F) + (vAlive ? session.vespera.getHealth() : 0.0F);
		session.bossBar.setProgress(max > 0.0F ? Math.max(0.0F, Math.min(1.0F, cur / max)) : 0.0F);
	}

	private static void completeVictory(final ServerPlayer player, final boolean practice) {
		if (practice) {
			if (player.level() instanceof ServerLevel level) {
				level.playSound(null, player.blockPosition(), SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, SoundSource.PLAYERS, 0.9F, 1.1F);
				level.sendParticles(ParticleTypes.END_ROD, player.getX(), player.getY(0.6), player.getZ(), 32, 0.8, 1.0, 0.8, 0.10);
			}
			player.sendSystemMessage(Component.literal("[ASCENSION] Practice complete! You defeated the Echo of the Twin Wardens.")
				.withStyle(ChatFormatting.AQUA, ChatFormatting.BOLD));
			return;
		}
		consumeSeal(player);
		if (player.level() instanceof ServerLevel level) {
			markWardensDefeated(level.getServer());
			level.playSound(null, player.blockPosition(), SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, SoundSource.PLAYERS, 1.0F, 1.0F);
			level.sendParticles(ParticleTypes.END_ROD, player.getX(), player.getY(0.6), player.getZ(), 50, 1.0, 1.2, 1.0, 0.14);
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
		if (session.aurelius != null) {
			BURST_TRACKERS.remove(session.aurelius.getUUID());
			if (!session.aurelius.isRemoved()) {
				session.aurelius.discard();
			}
		}
		if (session.vespera != null) {
			BURST_TRACKERS.remove(session.vespera.getUUID());
			if (!session.vespera.isRemoved()) {
				session.vespera.discard();
			}
		}
	}
}
