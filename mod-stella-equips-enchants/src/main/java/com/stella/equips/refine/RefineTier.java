package com.stella.equips.refine;

import com.stella.equips.guardian.BoneShield;
import java.util.Map;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Repairable;

/**
 * How strongly a piece's refine specials scale with the material it is made of. Iron is the baseline of 1.
 * Weaker materials fall short of it and better ones pass it. The material comes from the repair tag of the
 * piece, the way {@code mod-stella-rpg} reads it, so a modded piece that uses a vanilla tag needs no list.
 * Ordinary shields and spellbooks count as iron; the Bone Shield counts as netherite.
 */
public final class RefineTier {
	public static final double BASELINE = 1.0;
	public static final double VOID = 2.0;
	private static final double WOOD_OR_LEATHER = 0.6;
	private static final double STONE_CHAIN_COPPER_GOLD = 0.8;
	private static final double DIAMOND = 1.35;
	private static final double NETHERITE = 1.7;
	private static final String MINECRAFT_NAMESPACE = "minecraft";
	private static final String RUINS_NAMESPACE = "mod-stella-ruins";
	private static final String RUINS_TEST_NAMESPACE = "mc-stella-ruins";
	private static final String VOID_NAMESPACE = "mod-stella-tower";
	private static final String VOID_PREFIX = "void_";

	private static final Map<Identifier, Double> BY_TAG = Map.ofEntries(
		Map.entry(id(MINECRAFT_NAMESPACE, "wooden_tool_materials"), WOOD_OR_LEATHER),
		Map.entry(id(MINECRAFT_NAMESPACE, "repairs_leather_armor"), WOOD_OR_LEATHER),
		Map.entry(id(MINECRAFT_NAMESPACE, "stone_tool_materials"), STONE_CHAIN_COPPER_GOLD),
		Map.entry(id(MINECRAFT_NAMESPACE, "repairs_chain_armor"), STONE_CHAIN_COPPER_GOLD),
		Map.entry(id(MINECRAFT_NAMESPACE, "copper_tool_materials"), STONE_CHAIN_COPPER_GOLD),
		Map.entry(id(MINECRAFT_NAMESPACE, "repairs_copper_armor"), STONE_CHAIN_COPPER_GOLD),
		Map.entry(id(MINECRAFT_NAMESPACE, "gold_tool_materials"), STONE_CHAIN_COPPER_GOLD),
		Map.entry(id(MINECRAFT_NAMESPACE, "repairs_gold_armor"), STONE_CHAIN_COPPER_GOLD),
		Map.entry(id(MINECRAFT_NAMESPACE, "iron_tool_materials"), BASELINE),
		Map.entry(id(MINECRAFT_NAMESPACE, "repairs_iron_armor"), BASELINE),
		Map.entry(id(MINECRAFT_NAMESPACE, "diamond_tool_materials"), DIAMOND),
		Map.entry(id(MINECRAFT_NAMESPACE, "repairs_diamond_armor"), DIAMOND),
		Map.entry(id(MINECRAFT_NAMESPACE, "netherite_tool_materials"), NETHERITE),
		Map.entry(id(MINECRAFT_NAMESPACE, "repairs_netherite_armor"), NETHERITE),
		Map.entry(id(RUINS_NAMESPACE, "silkweave_repair"), WOOD_OR_LEATHER),
		Map.entry(id(RUINS_NAMESPACE, "wayshrine_repair"), BASELINE),
		Map.entry(id(RUINS_NAMESPACE, "hawkfeather_repair"), BASELINE),
		Map.entry(id(RUINS_NAMESPACE, "proving_grounds_repair"), DIAMOND),
		Map.entry(id(RUINS_NAMESPACE, "lost_miners_repair"), DIAMOND),
		Map.entry(id(RUINS_NAMESPACE, "deepsteel_repair"), DIAMOND),
		Map.entry(id(RUINS_NAMESPACE, "starmetal_repair"), NETHERITE),
		Map.entry(id(RUINS_TEST_NAMESPACE, "repairs_netherite_armor"), NETHERITE)
	);

	private static final Map<Item, Double> BY_ITEM = Map.of(
		Items.LEATHER, WOOD_OR_LEATHER,
		Items.COPPER_INGOT, STONE_CHAIN_COPPER_GOLD,
		Items.GOLD_INGOT, STONE_CHAIN_COPPER_GOLD,
		Items.IRON_INGOT, BASELINE,
		Items.DIAMOND, DIAMOND,
		Items.NETHERITE_INGOT, NETHERITE
	);

	private static final Map<Identifier, Double> BY_ITEM_ID = Map.ofEntries(
		Map.entry(id(RUINS_NAMESPACE, "silkweave"), WOOD_OR_LEATHER),
		Map.entry(id(RUINS_NAMESPACE, "shrine_shard"), BASELINE),
		Map.entry(id(RUINS_NAMESPACE, "hawkfeather"), BASELINE),
		Map.entry(id(RUINS_NAMESPACE, "champion_token"), DIAMOND),
		Map.entry(id(RUINS_NAMESPACE, "gleaming_ore_chunk"), DIAMOND),
		Map.entry(id(RUINS_NAMESPACE, "deepsteel_ingot"), DIAMOND),
		Map.entry(id(RUINS_NAMESPACE, "starmetal_ingot"), NETHERITE)
	);

	private RefineTier() {
	}

	private static Identifier id(final String namespace, final String path) {
		return Identifier.fromNamespaceAndPath(namespace, path);
	}

	/** The scale of the piece's material; {@link #BASELINE} for an ordinary shield, a spellbook, or an unknown material. */
	public static double factor(final ItemStack stack) {
		if (stack.isEmpty() || Refine.isSpellbook(stack)) {
			return BASELINE;
		}
		if (BoneShield.is(stack)) {
			return NETHERITE;
		}
		if (Refine.isShield(stack)) {
			return BASELINE;
		}
		Identifier id = BuiltInRegistries.ITEM.getKey(stack.getItem());
		if (VOID_NAMESPACE.equals(id.getNamespace()) && id.getPath().startsWith(VOID_PREFIX)) {
			return VOID;
		}
		Repairable repairable = stack.get(DataComponents.REPAIRABLE);
		if (repairable == null) {
			return BASELINE;
		}
		HolderSet<Item> items = repairable.items();
		if (items instanceof HolderSet.Named<Item> named) {
			Double byTag = BY_TAG.get(named.key().location());
			if (byTag != null) {
				return byTag;
			}
			if (!named.isBound()) {
				return BASELINE;
			}
		}
		Double resolved = null;
		for (Holder<Item> holder : items) {
			Item candidate = holder.value();
			Double factor = BY_ITEM.get(candidate);
			if (factor == null) {
				factor = BY_ITEM_ID.get(BuiltInRegistries.ITEM.getKey(candidate));
			}
			if (factor != null && (resolved == null || factor > resolved)) {
				resolved = factor;
			}
		}
		return resolved != null ? resolved : BASELINE;
	}
}
