package com.stella.villages.economy;

import com.stella.villages.McStellaVillages;
import java.util.function.Function;
import java.util.function.ToIntFunction;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/**
 * Entrypoint for the village economy blocks and systems:
 * Village Shipping Chest, Bank's Ender Box, Quest Board, and Trade Board.
 */
public final class VillageEconomy {
	public static final String CROP_QUALITY_SHARE_KEY = "mod-stella-food:crop_quality";
	private static boolean registered;

	private VillageEconomy() {
	}

	public static Identifier id(final String path) {
		return Identifier.fromNamespaceAndPath(McStellaVillages.MOD_ID, path);
	}

	public static void register() {
		if (registered) {
			return;
		}
		registered = true;

		ShippingChestBlock.register();
		EnderBankBlock.register();
		QuestBoardBlock.register();
		TradeBoardBlock.register();

		ServerTickEvents.END_LEVEL_TICK.register(VillageEconomy::onLevelTick);
		ServerLivingEntityEvents.AFTER_DEATH.register(VillageQuestBoard::onEntityDeath);
	}

	private static void onLevelTick(final ServerLevel level) {
		if (level.dimension() != Level.OVERWORLD) {
			return;
		}
		long currentDay = level.getGameTime() / 24000L;
		ShippingData shipping = ShippingData.get(level);
		if (shipping.checkAndAdvanceDay(currentDay)) {
			shipping.processEndOfDay(level);
			VillageTradeMarket.get(level).onNewDay(level);
		}
	}

	/**
	 * Reads crop quality tier (1..4) from mod-stella-food via Fabric ObjectShare.
	 * Defaults to tier 1 when mod-stella-food is absent or the item has no quality tag.
	 */
	@SuppressWarnings("unchecked")
	public static int cropQualityTier(final ItemStack stack) {
		if (stack == null || stack.isEmpty()) {
			return 1;
		}
		Object shared = FabricLoader.getInstance().getObjectShare().get(CROP_QUALITY_SHARE_KEY);
		int tier = 1;
		try {
			if (shared instanceof ToIntFunction<?> fn) {
				tier = ((ToIntFunction<ItemStack>) fn).applyAsInt(stack);
			} else if (shared instanceof Function<?, ?> fn) {
				Object result = ((Function<ItemStack, ?>) fn).apply(stack);
				if (result instanceof Number num) {
					tier = num.intValue();
				}
			}
		} catch (RuntimeException ignored) {
			tier = 1;
		}
		return Math.max(1, Math.min(4, tier));
	}

	public static double qualityMultiplier(final int tier) {
		return switch (tier) {
			case 2 -> 1.6;
			case 3 -> 2.5;
			case 4 -> 4.0;
			default -> 1.0;
		};
	}
}
