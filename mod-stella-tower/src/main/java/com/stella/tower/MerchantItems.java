package com.stella.tower;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.ToolMaterial;
import net.minecraft.world.item.component.Consumables;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * The items only the ghost merchant sells, bar the potion, which is a vanilla potion with effects of its own (see
 * {@link PerfectVeil#potion}). Each does its work anywhere; only the sale is held to the tower.
 */
public final class MerchantItems {
	public static final Identifier SOUL_TONIC_ID = StellaTower.id("soul_tonic");
	public static final SoulTonicItem SOUL_TONIC = Registry.register(BuiltInRegistries.ITEM, SOUL_TONIC_ID, new SoulTonicItem(
		new Item.Properties().setId(ResourceKey.create(Registries.ITEM, SOUL_TONIC_ID)).rarity(Rarity.RARE).stacksTo(16)
			.usingConvertsTo(Items.GLASS_BOTTLE).component(DataComponents.CONSUMABLE, Consumables.DEFAULT_DRINK)
			.component(ItemDescription.TYPE, lore("soul_tonic"))));

	public static final Identifier PHANTOM_ARROW_ID = StellaTower.id("phantom_arrow");
	public static final PhantomArrowItem PHANTOM_ARROW = Registry.register(BuiltInRegistries.ITEM, PHANTOM_ARROW_ID, new PhantomArrowItem(
		new Item.Properties().setId(ResourceKey.create(Registries.ITEM, PHANTOM_ARROW_ID)).rarity(Rarity.UNCOMMON)
			.component(ItemDescription.TYPE, lore("phantom_arrow"))));

	public static final Identifier GHOST_LANTERN_ID = StellaTower.id("ghost_lantern");
	public static final GhostLanternBlock GHOST_LANTERN_BLOCK = Registry.register(BuiltInRegistries.BLOCK, GHOST_LANTERN_ID, new GhostLanternBlock(
		BlockBehaviour.Properties.ofFullCopy(Blocks.SOUL_LANTERN).setId(ResourceKey.create(Registries.BLOCK, GHOST_LANTERN_ID)).lightLevel(state -> 15)));
	public static final GhostLanternItem GHOST_LANTERN = Registry.register(BuiltInRegistries.ITEM, GHOST_LANTERN_ID, new GhostLanternItem(GHOST_LANTERN_BLOCK,
		new Item.Properties().setId(ResourceKey.create(Registries.ITEM, GHOST_LANTERN_ID)).useBlockDescriptionPrefix().rarity(Rarity.RARE)
			.component(ItemDescription.TYPE, lore("ghost_lantern"))));

	public static final Identifier ECTOPLASM_CHARM_ID = StellaTower.id("ectoplasm_charm");
	public static final Item ECTOPLASM_CHARM = Registry.register(BuiltInRegistries.ITEM, ECTOPLASM_CHARM_ID, new Item(
		new Item.Properties().setId(ResourceKey.create(Registries.ITEM, ECTOPLASM_CHARM_ID)).rarity(Rarity.EPIC).stacksTo(1)
			.component(ItemDescription.TYPE, lore("ectoplasm_charm"))));

	public static final Identifier TOWER_WHETSTONE_ID = StellaTower.id("tower_whetstone");
	public static final Item TOWER_WHETSTONE = Registry.register(BuiltInRegistries.ITEM, TOWER_WHETSTONE_ID, new Item(
		new Item.Properties().setId(ResourceKey.create(Registries.ITEM, TOWER_WHETSTONE_ID)).rarity(Rarity.EPIC).stacksTo(16)
			.component(ItemDescription.TYPE, lore("tower_whetstone"))));

	public static final Identifier ASTRAL_ELIXIR_MENDING_ID = StellaTower.id("astral_elixir_mending");
	public static final AstralElixirItem ASTRAL_ELIXIR_MENDING = Registry.register(BuiltInRegistries.ITEM, ASTRAL_ELIXIR_MENDING_ID,
		new AstralElixirItem(AstralElixirItem.Kind.MENDING,
			new Item.Properties().setId(ResourceKey.create(Registries.ITEM, ASTRAL_ELIXIR_MENDING_ID)).rarity(Rarity.RARE).stacksTo(16)
				.component(ItemDescription.TYPE, lore("astral_elixir_mending"))));

	public static final Identifier ASTRAL_ELIXIR_OVERDRIVE_ID = StellaTower.id("astral_elixir_overdrive");
	public static final AstralElixirItem ASTRAL_ELIXIR_OVERDRIVE = Registry.register(BuiltInRegistries.ITEM, ASTRAL_ELIXIR_OVERDRIVE_ID,
		new AstralElixirItem(AstralElixirItem.Kind.OVERDRIVE,
			new Item.Properties().setId(ResourceKey.create(Registries.ITEM, ASTRAL_ELIXIR_OVERDRIVE_ID)).rarity(Rarity.RARE).stacksTo(16)
				.component(ItemDescription.TYPE, lore("astral_elixir_overdrive"))));

	public static final Identifier GAMBLERS_BLADE_ID = StellaTower.id("gamblers_blade");
	public static final Item GAMBLERS_BLADE = Registry.register(BuiltInRegistries.ITEM, GAMBLERS_BLADE_ID, new Item(
		new Item.Properties().setId(ResourceKey.create(Registries.ITEM, GAMBLERS_BLADE_ID)).sword(ToolMaterial.DIAMOND, 3.0F, -2.4F)
			.rarity(Rarity.EPIC).component(ItemDescription.TYPE, lore("gamblers_blade"))));

	public static final Identifier BLINK_DAGGER_ID = StellaTower.id("blink_dagger");
	public static final BlinkDaggerItem BLINK_DAGGER = Registry.register(BuiltInRegistries.ITEM, BLINK_DAGGER_ID, new BlinkDaggerItem(
		new Item.Properties().setId(ResourceKey.create(Registries.ITEM, BLINK_DAGGER_ID)).sword(ToolMaterial.DIAMOND, 2.0F, -2.0F)
			.rarity(Rarity.EPIC).component(ItemDescription.TYPE, lore("blink_dagger"))));

	public static final Identifier GRAVITY_HAMMER_ID = StellaTower.id("gravity_hammer");
	public static final Item GRAVITY_HAMMER = Registry.register(BuiltInRegistries.ITEM, GRAVITY_HAMMER_ID, new Item(
		new Item.Properties().setId(ResourceKey.create(Registries.ITEM, GRAVITY_HAMMER_ID)).sword(ToolMaterial.DIAMOND, 5.0F, -3.1F)
			.rarity(Rarity.EPIC).component(ItemDescription.TYPE, lore("gravity_hammer"))));

	public static final Identifier ASTRAL_GRIMOIRE_FOCUS_ID = StellaTower.id("astral_grimoire_focus");
	public static final Item ASTRAL_GRIMOIRE_FOCUS = Registry.register(BuiltInRegistries.ITEM, ASTRAL_GRIMOIRE_FOCUS_ID, new Item(
		new Item.Properties().setId(ResourceKey.create(Registries.ITEM, ASTRAL_GRIMOIRE_FOCUS_ID)).rarity(Rarity.EPIC).stacksTo(1)
			.component(ItemDescription.TYPE, lore("astral_grimoire_focus"))));

	public static final Identifier VAMPIRIC_CHALICE_ID = StellaTower.id("vampiric_chalice");
	public static final Item VAMPIRIC_CHALICE = Registry.register(BuiltInRegistries.ITEM, VAMPIRIC_CHALICE_ID, new Item(
		new Item.Properties().setId(ResourceKey.create(Registries.ITEM, VAMPIRIC_CHALICE_ID)).rarity(Rarity.EPIC).stacksTo(1)
			.component(ItemDescription.TYPE, lore("vampiric_chalice"))));

	public static final Identifier PHANTOM_CLOAK_CLASP_ID = StellaTower.id("phantom_cloak_clasp");
	public static final Item PHANTOM_CLOAK_CLASP = Registry.register(BuiltInRegistries.ITEM, PHANTOM_CLOAK_CLASP_ID, new Item(
		new Item.Properties().setId(ResourceKey.create(Registries.ITEM, PHANTOM_CLOAK_CLASP_ID)).rarity(Rarity.EPIC).stacksTo(1)
			.component(ItemDescription.TYPE, lore("phantom_cloak_clasp"))));

	public static final Identifier GLASS_CANNON_PRISM_ID = StellaTower.id("glass_cannon_prism");
	public static final Item GLASS_CANNON_PRISM = Registry.register(BuiltInRegistries.ITEM, GLASS_CANNON_PRISM_ID, new Item(
		new Item.Properties().setId(ResourceKey.create(Registries.ITEM, GLASS_CANNON_PRISM_ID)).rarity(Rarity.EPIC).stacksTo(1)
			.component(ItemDescription.TYPE, lore("glass_cannon_prism"))));

	public static final Identifier MERCHANTS_LUCKY_COIN_ID = StellaTower.id("merchants_lucky_coin");
	public static final Item MERCHANTS_LUCKY_COIN = Registry.register(BuiltInRegistries.ITEM, MERCHANTS_LUCKY_COIN_ID, new Item(
		new Item.Properties().setId(ResourceKey.create(Registries.ITEM, MERCHANTS_LUCKY_COIN_ID)).rarity(Rarity.RARE).stacksTo(1)
			.component(ItemDescription.TYPE, lore("merchants_lucky_coin"))));

	public static final Identifier CALAMITY_BELL_ID = StellaTower.id("calamity_bell");
	public static final CalamityBellItem CALAMITY_BELL = Registry.register(BuiltInRegistries.ITEM, CALAMITY_BELL_ID, new CalamityBellItem(
		new Item.Properties().setId(ResourceKey.create(Registries.ITEM, CALAMITY_BELL_ID)).rarity(Rarity.EPIC).stacksTo(1)
			.component(ItemDescription.TYPE, lore("calamity_bell"))));

	public static final Identifier SOVEREIGNS_WORLDBREAKER_ID = StellaTower.id("sovereigns_worldbreaker");
	public static final Item SOVEREIGNS_WORLDBREAKER = Registry.register(BuiltInRegistries.ITEM, SOVEREIGNS_WORLDBREAKER_ID, new Item(
		new Item.Properties().setId(ResourceKey.create(Registries.ITEM, SOVEREIGNS_WORLDBREAKER_ID)).sword(ToolMaterial.NETHERITE, 7.0F, -2.8F)
			.rarity(Rarity.EPIC).component(ItemDescription.TYPE, lore("sovereigns_worldbreaker"))));

	public static final Identifier ASTRAL_SINGULARITY_STAFF_ID = StellaTower.id("astral_singularity_staff");
	public static final AstralSingularityStaffItem ASTRAL_SINGULARITY_STAFF = Registry.register(BuiltInRegistries.ITEM, ASTRAL_SINGULARITY_STAFF_ID,
		new AstralSingularityStaffItem(new Item.Properties().setId(ResourceKey.create(Registries.ITEM, ASTRAL_SINGULARITY_STAFF_ID))
			.sword(ToolMaterial.NETHERITE, 3.0F, -2.0F).rarity(Rarity.EPIC).component(ItemDescription.TYPE, lore("astral_singularity_staff"))));

	public static final Identifier SERAPHIMS_DAWNBLADE_ID = StellaTower.id("seraphims_dawnblade");
	public static final Item SERAPHIMS_DAWNBLADE = Registry.register(BuiltInRegistries.ITEM, SERAPHIMS_DAWNBLADE_ID, new Item(
		new Item.Properties().setId(ResourceKey.create(Registries.ITEM, SERAPHIMS_DAWNBLADE_ID)).sword(ToolMaterial.NETHERITE, 5.0F, -2.2F)
			.rarity(Rarity.EPIC).component(ItemDescription.TYPE, lore("seraphims_dawnblade"))));

	public static final Identifier ECLIPSE_RAILBOW_ID = StellaTower.id("eclipse_railbow");
	public static final EclipseRailbowItem ECLIPSE_RAILBOW = Registry.register(BuiltInRegistries.ITEM, ECLIPSE_RAILBOW_ID, new EclipseRailbowItem(
		new Item.Properties().setId(ResourceKey.create(Registries.ITEM, ECLIPSE_RAILBOW_ID)).durability(ToolMaterial.NETHERITE.durability())
			.repairable(Items.NETHERITE_INGOT).rarity(Rarity.EPIC)
			.component(ItemDescription.TYPE, lore("eclipse_railbow"))));

	public static final Identifier RUNIC_RESONANCE_ORB_ID = StellaTower.id("runic_resonance_orb");
	public static final Item RUNIC_RESONANCE_ORB = Registry.register(BuiltInRegistries.ITEM, RUNIC_RESONANCE_ORB_ID, new Item(
		new Item.Properties().setId(ResourceKey.create(Registries.ITEM, RUNIC_RESONANCE_ORB_ID)).rarity(Rarity.EPIC).stacksTo(1)
			.component(ItemDescription.TYPE, lore("runic_resonance_orb"))));

	public static final Identifier PHOENIX_HEART_ID = StellaTower.id("phoenix_heart");
	public static final Item PHOENIX_HEART = Registry.register(BuiltInRegistries.ITEM, PHOENIX_HEART_ID, new Item(
		new Item.Properties().setId(ResourceKey.create(Registries.ITEM, PHOENIX_HEART_ID)).rarity(Rarity.EPIC).stacksTo(1)
			.component(ItemDescription.TYPE, lore("phoenix_heart"))));

	public static final Identifier AEGIS_PRISM_ID = StellaTower.id("aegis_prism");
	public static final Item AEGIS_PRISM = Registry.register(BuiltInRegistries.ITEM, AEGIS_PRISM_ID, new Item(
		new Item.Properties().setId(ResourceKey.create(Registries.ITEM, AEGIS_PRISM_ID)).rarity(Rarity.EPIC).stacksTo(1)
			.component(ItemDescription.TYPE, lore("aegis_prism"))));

	public static final Identifier ASTRAL_MAGNET_ID = StellaTower.id("astral_magnet");
	public static final Item ASTRAL_MAGNET = Registry.register(BuiltInRegistries.ITEM, ASTRAL_MAGNET_ID, new Item(
		new Item.Properties().setId(ResourceKey.create(Registries.ITEM, ASTRAL_MAGNET_ID)).rarity(Rarity.RARE).stacksTo(1)
			.component(ItemDescription.TYPE, lore("astral_magnet"))));

	public static final Identifier MINERS_RESONANCE_CHARM_ID = StellaTower.id("miners_resonance_charm");
	public static final Item MINERS_RESONANCE_CHARM = Registry.register(BuiltInRegistries.ITEM, MINERS_RESONANCE_CHARM_ID, new Item(
		new Item.Properties().setId(ResourceKey.create(Registries.ITEM, MINERS_RESONANCE_CHARM_ID)).rarity(Rarity.RARE).stacksTo(1)
			.component(ItemDescription.TYPE, lore("miners_resonance_charm"))));

	public static final Identifier VOID_POCKET_ANVIL_ID = StellaTower.id("void_pocket_anvil");
	public static final VoidPocketAnvilItem VOID_POCKET_ANVIL = Registry.register(BuiltInRegistries.ITEM, VOID_POCKET_ANVIL_ID,
		new VoidPocketAnvilItem(new Item.Properties().setId(ResourceKey.create(Registries.ITEM, VOID_POCKET_ANVIL_ID)).rarity(Rarity.EPIC).stacksTo(1)
			.component(ItemDescription.TYPE, lore("void_pocket_anvil"))));

	public static final Identifier CELESTIAL_COMPASS_ID = StellaTower.id("celestial_compass");
	public static final CelestialCompassItem CELESTIAL_COMPASS = Registry.register(BuiltInRegistries.ITEM, CELESTIAL_COMPASS_ID,
		new CelestialCompassItem(new Item.Properties().setId(ResourceKey.create(Registries.ITEM, CELESTIAL_COMPASS_ID)).rarity(Rarity.EPIC).stacksTo(1)
			.component(ItemDescription.TYPE, lore("celestial_compass"))));

	public static final Identifier CHRONO_HOURGLASS_ID = StellaTower.id("chrono_hourglass");
	public static final Item CHRONO_HOURGLASS = Registry.register(BuiltInRegistries.ITEM, CHRONO_HOURGLASS_ID, new Item(
		new Item.Properties().setId(ResourceKey.create(Registries.ITEM, CHRONO_HOURGLASS_ID)).rarity(Rarity.EPIC).stacksTo(1)
			.component(ItemDescription.TYPE, lore("chrono_hourglass"))));

	public static final Identifier WORLDWALKER_CHARM_ID = StellaTower.id("worldwalker_charm");
	public static final Item WORLDWALKER_CHARM = Registry.register(BuiltInRegistries.ITEM, WORLDWALKER_CHARM_ID, new Item(
		new Item.Properties().setId(ResourceKey.create(Registries.ITEM, WORLDWALKER_CHARM_ID)).rarity(Rarity.EPIC).stacksTo(1)
			.component(ItemDescription.TYPE, lore("worldwalker_charm"))));

	public static final Identifier REAPERS_SCYTHE_CHARM_ID = StellaTower.id("reapers_scythe_charm");
	public static final Item REAPERS_SCYTHE_CHARM = Registry.register(BuiltInRegistries.ITEM, REAPERS_SCYTHE_CHARM_ID, new Item(
		new Item.Properties().setId(ResourceKey.create(Registries.ITEM, REAPERS_SCYTHE_CHARM_ID)).rarity(Rarity.EPIC).stacksTo(1)
			.component(ItemDescription.TYPE, lore("reapers_scythe_charm"))));

	public static final Identifier SOVEREIGNS_SIGNET_ID = StellaTower.id("sovereigns_signet");
	public static final Item SOVEREIGNS_SIGNET = Registry.register(BuiltInRegistries.ITEM, SOVEREIGNS_SIGNET_ID, new Item(
		new Item.Properties().setId(ResourceKey.create(Registries.ITEM, SOVEREIGNS_SIGNET_ID)).rarity(Rarity.EPIC).stacksTo(1)
			.component(ItemDescription.TYPE, lore("sovereigns_signet"))));

	public static final Identifier TITANS_CORE_ID = StellaTower.id("titans_core");
	public static final Item TITANS_CORE = Registry.register(BuiltInRegistries.ITEM, TITANS_CORE_ID, new Item(
		new Item.Properties().setId(ResourceKey.create(Registries.ITEM, TITANS_CORE_ID)).rarity(Rarity.EPIC).stacksTo(1)
			.component(ItemDescription.TYPE, lore("titans_core"))));

	public static final Identifier ETERNITY_CHALICE_ID = StellaTower.id("eternity_chalice");
	public static final EternityChaliceItem ETERNITY_CHALICE = Registry.register(BuiltInRegistries.ITEM, ETERNITY_CHALICE_ID,
		new EternityChaliceItem(new Item.Properties().setId(ResourceKey.create(Registries.ITEM, ETERNITY_CHALICE_ID)).rarity(Rarity.EPIC).stacksTo(1)
			.component(ItemDescription.TYPE, lore("eternity_chalice"))));

	public static final Identifier ASTRAL_CROWN_ID = StellaTower.id("astral_crown");
	public static final Item ASTRAL_CROWN = Registry.register(BuiltInRegistries.ITEM, ASTRAL_CROWN_ID, new Item(
		new Item.Properties().setId(ResourceKey.create(Registries.ITEM, ASTRAL_CROWN_ID)).rarity(Rarity.EPIC).stacksTo(1)
			.component(ItemDescription.TYPE, lore("astral_crown"))));

	public static final Identifier OMNISCIENCE_GRIMOIRE_ID = StellaTower.id("omniscience_grimoire");
	public static final OmniscienceGrimoireItem OMNISCIENCE_GRIMOIRE = Registry.register(BuiltInRegistries.ITEM, OMNISCIENCE_GRIMOIRE_ID,
		new OmniscienceGrimoireItem(new Item.Properties().setId(ResourceKey.create(Registries.ITEM, OMNISCIENCE_GRIMOIRE_ID)).rarity(Rarity.EPIC).stacksTo(1)
			.component(ItemDescription.TYPE, lore("omniscience_grimoire"))));

	public static final class VoidPocketAnvilItem extends Item {
		public VoidPocketAnvilItem(final Properties properties) {
			super(properties);
		}

		@Override
		public InteractionResult use(final Level level, final Player player, final InteractionHand hand) {
			if (!(player instanceof ServerPlayer serverPlayer) || !(level instanceof ServerLevel serverLevel)) {
				return InteractionResult.SUCCESS;
			}
			serverPlayer.openMenu(new SimpleMenuProvider(
				(id, inventory, opener) -> new AnvilMenu(id, inventory, ContainerLevelAccess.create(serverLevel, serverPlayer.blockPosition())) {
					@Override
					public boolean stillValid(final Player p) {
						return true;
					}
				},
				Component.translatable("item.mod-stella-tower.void_pocket_anvil")
			));
			serverLevel.playSound(null, serverPlayer.blockPosition(), SoundEvents.ANVIL_USE, SoundSource.PLAYERS, 0.5F, 1.4F);
			return InteractionResult.SUCCESS;
		}
	}

	public static final class CelestialCompassItem extends Item {
		public static final int COOLDOWN_TICKS = 30 * 20;
		public static final int SPEED_TICKS = 30 * 20;
		public static final int CHEST_SCAN_RADIUS = 20;
		public static final double BOSS_SCAN_RADIUS = 32.0;

		public CelestialCompassItem(final Properties properties) {
			super(properties);
		}

		@Override
		public InteractionResult use(final Level level, final Player player, final InteractionHand hand) {
			if (!(player instanceof ServerPlayer serverPlayer) || !(level instanceof ServerLevel serverLevel)) {
				return InteractionResult.SUCCESS;
			}
			ItemStack stack = player.getItemInHand(hand);
			serverPlayer.addEffect(new MobEffectInstance(MobEffects.SPEED, SPEED_TICKS, 1));
			BlockPos origin = serverPlayer.blockPosition();
			int chestsFound = 0;
			for (BlockPos pos : BlockPos.betweenClosed(
				origin.offset(-CHEST_SCAN_RADIUS, -8, -CHEST_SCAN_RADIUS),
				origin.offset(CHEST_SCAN_RADIUS, 8, CHEST_SCAN_RADIUS))) {
				BlockState state = serverLevel.getBlockState(pos);
				if (state.is(Blocks.CHEST) || state.is(Blocks.TRAPPED_CHEST) || state.is(Blocks.BARREL)) {
					chestsFound++;
					serverLevel.sendParticles(ParticleTypes.END_ROD, pos.getX() + 0.5, pos.getY() + 1.2, pos.getZ() + 0.5, 10, 0.25, 0.5, 0.25, 0.02);
				}
			}
			int bossesFound = 0;
			AABB box = serverPlayer.getBoundingBox().inflate(BOSS_SCAN_RADIUS);
			for (LivingEntity entity : serverLevel.getEntitiesOfClass(LivingEntity.class, box,
				e -> e.isAlive() && e != serverPlayer && (e.getMaxHealth() >= 60.0F || e.entityTags().contains(TowerBosses.TYRANT_TAG)
					|| e.entityTags().contains(TowerMerchantEffects.TOWER_WARDEN_TAG) || e.entityTags().contains(CalamityBellItem.CALAMITY_BOSS_TAG)))) {
				bossesFound++;
				entity.addEffect(new MobEffectInstance(MobEffects.GLOWING, 12 * 20, 0));
				serverLevel.sendParticles(ParticleTypes.END_ROD, entity.getX(), entity.getY() + entity.getBbHeight() + 0.4, entity.getZ(), 14, 0.35, 0.5, 0.35, 0.04);
			}
			serverLevel.playSound(null, origin, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 1.0F, 1.35F);
			serverPlayer.sendOverlayMessage(Component.literal("[Compass] Revealed " + chestsFound + " chest(s) and " + bossesFound + " boss(es).")
				.withStyle(ChatFormatting.AQUA));
			serverPlayer.getCooldowns().addCooldown(stack, TowerMerchantEffects.adjustCooldown(serverPlayer, COOLDOWN_TICKS));
			return InteractionResult.SUCCESS;
		}
	}

	public static final class EternityChaliceItem extends Item {
		public static final int COOLDOWN_TICKS = 60 * 20;
		public static final int BUFF_TICKS = 15 * 20;

		public EternityChaliceItem(final Properties properties) {
			super(properties);
		}

		@Override
		public InteractionResult use(final Level level, final Player player, final InteractionHand hand) {
			if (!(player instanceof ServerPlayer serverPlayer) || !(level instanceof ServerLevel serverLevel)) {
				return InteractionResult.SUCCESS;
			}
			ItemStack stack = player.getItemInHand(hand);
			serverPlayer.setHealth(serverPlayer.getMaxHealth());
			for (MobEffectInstance inst : java.util.List.copyOf(serverPlayer.getActiveEffects())) {
				if (!inst.getEffect().value().isBeneficial()) {
					serverPlayer.removeEffect(inst.getEffect());
				}
			}
			serverPlayer.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, BUFF_TICKS, 1));
			serverPlayer.addEffect(new MobEffectInstance(MobEffects.REGENERATION, BUFF_TICKS, 1));
			serverLevel.sendParticles(ParticleTypes.WAX_ON, serverPlayer.getX(), serverPlayer.getY() + 1.0, serverPlayer.getZ(), 28, 0.5, 0.8, 0.5, 0.08);
			serverLevel.playSound(null, serverPlayer.blockPosition(), SoundEvents.TOTEM_USE, SoundSource.PLAYERS, 0.7F, 1.35F);
			serverPlayer.getCooldowns().addCooldown(stack, TowerMerchantEffects.adjustCooldown(serverPlayer, COOLDOWN_TICKS));
			return InteractionResult.SUCCESS;
		}
	}

	public static final class OmniscienceGrimoireItem extends Item {
		public static final int COOLDOWN_TICKS = 120 * 20;
		public static final double SHOCKWAVE_RADIUS = 12.0;
		public static final float SHOCKWAVE_DAMAGE = 24.0F;

		public OmniscienceGrimoireItem(final Properties properties) {
			super(properties);
		}

		@Override
		public InteractionResult use(final Level level, final Player player, final InteractionHand hand) {
			if (!(player instanceof ServerPlayer serverPlayer) || !(level instanceof ServerLevel serverLevel)) {
				return InteractionResult.SUCCESS;
			}
			ItemStack stack = player.getItemInHand(hand);
			Vec3 center = serverPlayer.position();
			AABB box = serverPlayer.getBoundingBox().inflate(SHOCKWAVE_RADIUS);
			for (LivingEntity foe : serverLevel.getEntitiesOfClass(LivingEntity.class, box,
				e -> e.isAlive() && e != serverPlayer && e instanceof Enemy)) {
				if (foe.distanceToSqr(center) <= SHOCKWAVE_RADIUS * SHOCKWAVE_RADIUS) {
					foe.hurtServer(serverLevel, serverLevel.damageSources().indirectMagic(serverPlayer, serverPlayer), SHOCKWAVE_DAMAGE);
					Vec3 push = foe.position().subtract(center);
					double dist = push.length();
					if (dist > 0.1) {
						Vec3 vel = push.normalize().scale(0.85);
						foe.setDeltaMovement(vel.x, 0.45, vel.z);
						foe.needsSync = true;
					}
				}
			}
			for (int i = 0; i < 36; i++) {
				double angle = (Math.PI * 2.0 * i) / 36.0;
				double rx = center.x + Math.cos(angle) * 4.0;
				double rz = center.z + Math.sin(angle) * 4.0;
				serverLevel.sendParticles(ParticleTypes.END_ROD, rx, center.y + 1.0, rz, 2, 0.2, 0.3, 0.2, 0.15);
				serverLevel.sendParticles(ParticleTypes.REVERSE_PORTAL, rx, center.y + 1.0, rz, 2, 0.3, 0.3, 0.3, 0.12);
			}
			TowerMerchantEffects.activateOmniscience(serverPlayer);
			serverPlayer.addEffect(new MobEffectInstance(MobEffects.ABSORPTION, TowerMerchantEffects.OMNISCIENCE_TICKS, 3));
			serverLevel.playSound(null, serverPlayer.blockPosition(), SoundEvents.BEACON_ACTIVATE, SoundSource.PLAYERS, 1.1F, 1.3F);
			serverPlayer.getCooldowns().addCooldown(stack, TowerMerchantEffects.adjustCooldown(serverPlayer, COOLDOWN_TICKS));
			return InteractionResult.SUCCESS;
		}
	}

	private MerchantItems() {
	}

	private static ItemLore lore(final String item) {
		return ItemDescription.block(item);
	}

	/** Loads the class, which registers everything above, and starts what the items do. */
	public static void register() {
		PerfectVeil.register();
		EctoplasmCharm.register();
		RefineWard.register();
		StellaTower.LOGGER.debug("Registered the merchant's goods");
	}
}
