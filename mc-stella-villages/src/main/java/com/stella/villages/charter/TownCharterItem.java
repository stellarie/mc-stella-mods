package com.stella.villages.charter;

import com.stella.villages.McStellaVillages;
import java.util.List;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.component.ItemLore;

/**
 * BlockItem for the Town Charter gilded monument.
 */
public final class TownCharterItem extends BlockItem {
	public static final ResourceKey<Item> ITEM_KEY = ResourceKey.create(Registries.ITEM, TownCharterBlock.ID);
	public static final TownCharterItem ITEM = Registry.register(
		BuiltInRegistries.ITEM,
		TownCharterBlock.ID,
		new TownCharterItem(
			TownCharterBlock.BLOCK,
			new Item.Properties()
				.setId(ITEM_KEY)
				.useBlockDescriptionPrefix()
				.stacksTo(1)
				.component(DataComponents.LORE, new ItemLore(List.of(
					Component.literal("Place to establish a Village Charter."),
					Component.literal("Radius: 48 blocks at Lv.1, up to 112 at Lv.5."),
					Component.literal("Grants Builder's Grace and Town Rest Buff.")
				)))
		)
	);

	private TownCharterItem(final TownCharterBlock block, final Properties properties) {
		super(block, properties);
	}

	public static void register() {
		McStellaVillages.LOGGER.debug("Registered Town Charter item {}", TownCharterBlock.ID);
	}
}
