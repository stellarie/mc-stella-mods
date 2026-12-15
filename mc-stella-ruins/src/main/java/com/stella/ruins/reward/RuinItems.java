package com.stella.ruins.reward;

import com.stella.ruins.StellaRuins;
import java.util.function.Function;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Rarity;

/** The one door for items of this mod: it sets the id, registers the item, and adds it to the tab. */
public final class RuinItems {
	public static final String BOSS_TOKEN_ID = "boss_token";
	public static final String UNIQUE_SALVAGE_ID = "unique_salvage";

	private static Item bossToken;
	private static Item uniqueSalvage;

	private RuinItems() {
	}

	static void registerMaterials() {
		if (bossToken == null) {
			bossToken = register(BOSS_TOKEN_ID, Item::new, new Item.Properties().stacksTo(64).rarity(Rarity.RARE));
		}
		if (uniqueSalvage == null) {
			uniqueSalvage = register(UNIQUE_SALVAGE_ID, Item::new, new Item.Properties().stacksTo(64).rarity(Rarity.UNCOMMON));
		}
	}

	public static Item bossToken() {
		if (bossToken == null) {
			throw new IllegalStateException("boss_token is not registered yet");
		}
		return bossToken;
	}

	public static Item uniqueSalvage() {
		if (uniqueSalvage == null) {
			throw new IllegalStateException("unique_salvage is not registered yet");
		}
		return uniqueSalvage;
	}

	public static <T extends Item> T register(final String id, final Function<Item.Properties, T> factory, final Item.Properties props) {
		ResourceKey<Item> key = ResourceKey.create(Registries.ITEM, StellaRuins.id(id));
		T item = Registry.register(BuiltInRegistries.ITEM, key, factory.apply(props.setId(key)));
		RuinsTab.add(item);
		return item;
	}
}
