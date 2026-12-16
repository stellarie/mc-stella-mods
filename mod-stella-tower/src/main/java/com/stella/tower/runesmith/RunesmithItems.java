package com.stella.tower.runesmith;

import com.stella.tower.StellaTower;
import java.util.List;
import java.util.Map;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.ToolMaterial;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.equipment.ArmorMaterial;
import net.minecraft.world.item.equipment.ArmorType;
import net.minecraft.world.item.equipment.EquipmentAssets;

/**
 * 8 Runecraft gear items (repairable by any Tower Rune) and 4 Tri-Realm Mythic Equipment items.
 */
public final class RunesmithItems {
	public static final TagKey<Item> RUNES_TAG = TagKey.create(Registries.ITEM, StellaTower.id("runes"));

	public static final int RUNECRAFT_BASE_DURABILITY = 4500;
	public static final int TRIREALM_DURABILITY = 12000;

	public static final ToolMaterial RUNECRAFT_TOOL = new ToolMaterial(
		BlockTags.INCORRECT_FOR_NETHERITE_TOOL, RUNECRAFT_BASE_DURABILITY, 10.0F, 5.5F, 22, RUNES_TAG
	);
	public static final ToolMaterial TRIREALM_TOOL = new ToolMaterial(
		BlockTags.INCORRECT_FOR_NETHERITE_TOOL, TRIREALM_DURABILITY, 12.0F, 7.5F, 25, RUNES_TAG
	);

	public static final ArmorMaterial RUNECRAFT_ARMOR = new ArmorMaterial(
		60,
		Map.of(ArmorType.BOOTS, 4, ArmorType.LEGGINGS, 7, ArmorType.CHESTPLATE, 9, ArmorType.HELMET, 4, ArmorType.BODY, 12),
		22,
		SoundEvents.ARMOR_EQUIP_NETHERITE,
		4.5F,
		0.15F,
		RUNES_TAG,
		EquipmentAssets.NETHERITE
	);
	public static final ArmorMaterial TRIREALM_ARMOR = new ArmorMaterial(
		120,
		Map.of(ArmorType.BOOTS, 5, ArmorType.LEGGINGS, 8, ArmorType.CHESTPLATE, 10, ArmorType.HELMET, 5, ArmorType.BODY, 14),
		25,
		SoundEvents.ARMOR_EQUIP_NETHERITE,
		5.0F,
		0.20F,
		RUNES_TAG,
		EquipmentAssets.NETHERITE
	);

	// 8 Runecraft Gear items
	public static final Item RUNECRAFT_SWORD = registerItem("runecraft_sword", props -> new Item(
		props.sword(RUNECRAFT_TOOL, 3.0F, -2.4F).durability(RUNECRAFT_BASE_DURABILITY).repairable(RUNES_TAG).rarity(Rarity.RARE)));
	public static final Item RUNECRAFT_GREATSWORD = registerItem("runecraft_greatsword", props -> new Item(
		props.sword(RUNECRAFT_TOOL, 6.0F, -2.9F).durability(RUNECRAFT_BASE_DURABILITY).repairable(RUNES_TAG).rarity(Rarity.RARE)));
	public static final Item RUNECRAFT_BOW = registerItem("runecraft_bow", props -> new BowItem(
		props.durability(RUNECRAFT_BASE_DURABILITY).repairable(RUNES_TAG).rarity(Rarity.RARE)));
	public static final Item RUNECRAFT_STAFF = registerItem("runecraft_staff", props -> new Item(
		props.sword(RUNECRAFT_TOOL, 3.5F, -2.2F).durability(RUNECRAFT_BASE_DURABILITY).repairable(RUNES_TAG).rarity(Rarity.RARE)));
	public static final Item RUNECRAFT_HELMET = registerItem("runecraft_helmet", props -> new Item(
		props.humanoidArmor(RUNECRAFT_ARMOR, ArmorType.HELMET).durability(RUNECRAFT_BASE_DURABILITY).repairable(RUNES_TAG).rarity(Rarity.RARE)));
	public static final Item RUNECRAFT_CHESTPLATE = registerItem("runecraft_chestplate", props -> new Item(
		props.humanoidArmor(RUNECRAFT_ARMOR, ArmorType.CHESTPLATE).durability(RUNECRAFT_BASE_DURABILITY).repairable(RUNES_TAG).rarity(Rarity.RARE)));
	public static final Item RUNECRAFT_LEGGINGS = registerItem("runecraft_leggings", props -> new Item(
		props.humanoidArmor(RUNECRAFT_ARMOR, ArmorType.LEGGINGS).durability(RUNECRAFT_BASE_DURABILITY).repairable(RUNES_TAG).rarity(Rarity.RARE)));
	public static final Item RUNECRAFT_BOOTS = registerItem("runecraft_boots", props -> new Item(
		props.humanoidArmor(RUNECRAFT_ARMOR, ArmorType.BOOTS).durability(RUNECRAFT_BASE_DURABILITY).repairable(RUNES_TAG).rarity(Rarity.RARE)));

	// 4 Tri-Realm Mythic Equipment items
	public static final Item TRIREALM_WORLDCLEAVER = registerItem("trirealm_worldcleaver", props -> new Item(
		props.sword(TRIREALM_TOOL, 7.0F, -2.6F).durability(TRIREALM_DURABILITY).repairable(RUNES_TAG).rarity(Rarity.EPIC)));
	public static final Item TRIREALM_CONVERGENCE_STAFF = registerItem("trirealm_convergence_staff", props -> new Item(
		props.sword(TRIREALM_TOOL, 5.0F, -2.1F).durability(TRIREALM_DURABILITY).repairable(RUNES_TAG).rarity(Rarity.EPIC)));
	public static final Item TRIREALM_ECLIPSE_BOW = registerItem("trirealm_eclipse_bow", props -> new BowItem(
		props.durability(TRIREALM_DURABILITY).repairable(RUNES_TAG).rarity(Rarity.EPIC)));
	public static final Item TRIREALM_CROWN = registerItem("trirealm_crown", props -> new Item(
		props.humanoidArmor(TRIREALM_ARMOR, ArmorType.HELMET).durability(TRIREALM_DURABILITY).repairable(RUNES_TAG).rarity(Rarity.EPIC)));

	// 4 Runeforged Tools (durability 3500-12000 by grade, Netherite-tier mining, repairable by Runes)
	public static final Item RUNECRAFT_PICKAXE = registerItem("runecraft_pickaxe", props -> new Item(
		props.pickaxe(RUNECRAFT_TOOL, 1.0F, -2.8F).durability(RUNECRAFT_BASE_DURABILITY).repairable(RUNES_TAG).rarity(Rarity.RARE)));
	public static final Item RUNECRAFT_AXE = registerItem("runecraft_axe", props -> new Item(
		props.axe(RUNECRAFT_TOOL, 5.0F, -3.0F).durability(RUNECRAFT_BASE_DURABILITY).repairable(RUNES_TAG).rarity(Rarity.RARE)));
	public static final Item RUNECRAFT_SHOVEL = registerItem("runecraft_shovel", props -> new Item(
		props.shovel(RUNECRAFT_TOOL, 1.5F, -3.0F).durability(RUNECRAFT_BASE_DURABILITY).repairable(RUNES_TAG).rarity(Rarity.RARE)));
	public static final Item RUNECRAFT_HOE = registerItem("runecraft_hoe", props -> new Item(
		props.hoe(RUNECRAFT_TOOL, -4.0F, 0.0F).durability(RUNECRAFT_BASE_DURABILITY).repairable(RUNES_TAG).rarity(Rarity.RARE)));

	// 4 Runecraft Offhand Relics (grade-scaling + +11..+20 ascendable)
	public static final Item RUNECRAFT_AEGIS_CREST = registerItem("runecraft_aegis_crest", props -> new Item(
		props.stacksTo(1).rarity(Rarity.RARE)));
	public static final Item RUNECRAFT_GRIMOIRE_FOCUS = registerItem("runecraft_grimoire_focus", props -> new Item(
		props.stacksTo(1).rarity(Rarity.RARE)));
	public static final Item RUNECRAFT_QUIVER_CHARM = registerItem("runecraft_quiver_charm", props -> new Item(
		props.stacksTo(1).rarity(Rarity.RARE)));
	public static final Item RUNECRAFT_PROSPECTOR_LANTERN = registerItem("runecraft_prospector_lantern", props -> new Item(
		props.stacksTo(1).rarity(Rarity.RARE)));

	// Rune Dust (capped at 99 per stack to satisfy vanilla MAX_STACK_SIZE 1..99 codec)
	public static final Item RUNE_DUST = registerItem("rune_dust", props -> new Item(
		props.stacksTo(99).rarity(Rarity.UNCOMMON).component(DataComponents.LORE, new ItemLore(List.of(
			Component.literal("Powers +11 to +20 Ascension at the Runesmith's Table.").withStyle(ChatFormatting.AQUA),
			Component.literal("The table pulls dust across stacks/inventory up to 9,999.").withStyle(ChatFormatting.GRAY)
		)))));

	// 3 Mining Catalysts
	public static final Item AETHERIAL_CATALYST = registerItem("aetherial_catalyst", props -> new Item(
		props.stacksTo(64).rarity(Rarity.RARE).component(DataComponents.LORE, new ItemLore(List.of(
			Component.literal("+15 Forging Grade Score in the Runesmith's Table.").withStyle(ChatFormatting.LIGHT_PURPLE)
		)))));
	public static final Item DEEPSTONE_CATALYST = registerItem("deepstone_catalyst", props -> new Item(
		props.stacksTo(64).rarity(Rarity.RARE).component(DataComponents.LORE, new ItemLore(List.of(
			Component.literal("+15% Ascension success rate at the Runesmith's Table.").withStyle(ChatFormatting.AQUA)
		)))));
	public static final Item STARFORGE_CATALYST = registerItem("starforge_catalyst", props -> new Item(
		props.stacksTo(64).rarity(Rarity.EPIC).component(DataComponents.LORE, new ItemLore(List.of(
			Component.literal("+10% Ascension success rate & protects durability on failure.").withStyle(ChatFormatting.GOLD)
		)))));

	private RunesmithItems() {
	}

	private static Item registerItem(final String name, final java.util.function.Function<Item.Properties, Item> factory) {
		Identifier id = StellaTower.id(name);
		Item.Properties properties = new Item.Properties().setId(ResourceKey.create(Registries.ITEM, id));
		return Registry.register(BuiltInRegistries.ITEM, id, factory.apply(properties));
	}

	public static boolean isTriRealm(final ItemStack stack) {
		return stack.is(TRIREALM_WORLDCLEAVER)
			|| stack.is(TRIREALM_CONVERGENCE_STAFF)
			|| stack.is(TRIREALM_ECLIPSE_BOW)
			|| stack.is(TRIREALM_CROWN);
	}

	public static boolean isRunecraft(final ItemStack stack) {
		return stack.is(RUNECRAFT_SWORD)
			|| stack.is(RUNECRAFT_GREATSWORD)
			|| stack.is(RUNECRAFT_BOW)
			|| stack.is(RUNECRAFT_STAFF)
			|| stack.is(RUNECRAFT_HELMET)
			|| stack.is(RUNECRAFT_CHESTPLATE)
			|| stack.is(RUNECRAFT_LEGGINGS)
			|| stack.is(RUNECRAFT_BOOTS);
	}

	public static boolean isRuneforgedTool(final ItemStack stack) {
		return stack.is(RUNECRAFT_PICKAXE)
			|| stack.is(RUNECRAFT_AXE)
			|| stack.is(RUNECRAFT_SHOVEL)
			|| stack.is(RUNECRAFT_HOE);
	}

	public static boolean isPickaxe(final ItemStack stack) {
		return stack.is(RUNECRAFT_PICKAXE);
	}

	public static boolean isCatalyst(final ItemStack stack) {
		return stack.is(AETHERIAL_CATALYST)
			|| stack.is(DEEPSTONE_CATALYST)
			|| stack.is(STARFORGE_CATALYST);
	}

	public static boolean isOffhandRelic(final ItemStack stack) {
		return stack.is(RUNECRAFT_AEGIS_CREST)
			|| stack.is(RUNECRAFT_GRIMOIRE_FOCUS)
			|| stack.is(RUNECRAFT_QUIVER_CHARM)
			|| stack.is(RUNECRAFT_PROSPECTOR_LANTERN);
	}

	public static boolean isAscendable(final ItemStack stack) {
		return isRunecraft(stack) || isRuneforgedTool(stack) || isTriRealm(stack) || isOffhandRelic(stack);
	}

	public static void register() {
		RunecraftData.register();
	}
}
