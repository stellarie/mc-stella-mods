package com.stella.tower;

import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.ToolMaterial;
import net.minecraft.world.item.component.Consumables;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockBehaviour;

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
