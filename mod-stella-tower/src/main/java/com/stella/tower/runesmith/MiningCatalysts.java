package com.stella.tower.runesmith;

import java.lang.reflect.Method;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Mining drops for Rune Dust (with Runecraft Pickaxe) and Mining Catalysts (from deep/rare ores).
 */
public final class MiningCatalysts {
	public static final double DUST_BASE_CHANCE = 0.02;
	public static final double DUST_ORE_CHANCE = 0.05;
	public static final double DUST_REFINED_20_CHANCE = 0.06;
	public static final double CATALYST_RARE_CHANCE = 0.08;
	public static final double CATALYST_DEEP_CHANCE = 0.03;

	private static final Item[] CATALYSTS = {
		RunesmithItems.AETHERIAL_CATALYST,
		RunesmithItems.DEEPSTONE_CATALYST,
		RunesmithItems.STARFORGE_CATALYST
	};

	private MiningCatalysts() {
	}

	public static void register() {
		PlayerBlockBreakEvents.AFTER.register(MiningCatalysts::onBlockBreak);
		ServerTickEvents.END_SERVER_TICK.register(MiningCatalysts::onServerTick);
	}

	private static void onServerTick(final MinecraftServer server) {
		if (server.getTickCount() % 40 != 0) {
			return;
		}
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			ItemStack offhand = player.getOffhandItem();
			if (offhand.isEmpty()) {
				continue;
			}
			if (offhand.is(RunesmithItems.RUNECRAFT_PROSPECTOR_LANTERN)) {
				RunecraftData data = offhand.get(RunecraftData.TYPE);
				RunecraftGrade grade = data != null ? data.grade() : RunecraftGrade.LOW;
				int refine = RunecraftData.getRefineLevel(offhand);
				int hasteAmp = (grade.ordinal() >= RunecraftGrade.HIGH.ordinal() || refine >= 15) ? 1 : 0;
				player.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, 240, 0, true, false, true));
				player.addEffect(new MobEffectInstance(MobEffects.HASTE, 100, hasteAmp, true, false, true));
			} else if (offhand.is(RunesmithItems.RUNECRAFT_AEGIS_CREST)) {
				if (!player.hasEffect(MobEffects.ABSORPTION)) {
					RunecraftData data = offhand.get(RunecraftData.TYPE);
					RunecraftGrade grade = data != null ? data.grade() : RunecraftGrade.LOW;
					int refine = RunecraftData.getRefineLevel(offhand);
					int absAmp = (grade == RunecraftGrade.MYTH || refine >= 15) ? 1 : 0;
					player.addEffect(new MobEffectInstance(MobEffects.ABSORPTION, 120, absAmp, true, false, true));
				}
			}
		}
	}

	private static void onBlockBreak(
		final Level level,
		final Player player,
		final BlockPos pos,
		final BlockState state,
		final BlockEntity blockEntity
	) {
		if (!(level instanceof ServerLevel serverLevel) || player == null || player.isCreative()) {
			return;
		}
		ItemStack tool = player.getMainHandItem();
		boolean hasProspector = player.getOffhandItem().is(RunesmithItems.RUNECRAFT_PROSPECTOR_LANTERN);
		double dropMultiplier = hasProspector ? 2.0 : 1.0;
		RandomSource random = serverLevel.getRandom();

		if (RunesmithItems.isPickaxe(tool) && isDustEligibleBlock(state)) {
			double chance = isOreBlock(state) ? DUST_ORE_CHANCE : DUST_BASE_CHANCE;
			if (getRefineLevel(tool) >= 20) {
				chance = Math.max(chance, DUST_REFINED_20_CHANCE);
			}
			chance *= dropMultiplier;
			if (random.nextDouble() < chance) {
				Block.popResource(serverLevel, pos, new ItemStack(RunesmithItems.RUNE_DUST));
			}
		}

		double catalystChance = catalystDropChance(state) * dropMultiplier;
		if (catalystChance > 0.0 && !hasSilkTouch(serverLevel, tool)) {
			if (random.nextDouble() < catalystChance) {
				Item catalyst = CATALYSTS[random.nextInt(CATALYSTS.length)];
				Block.popResource(serverLevel, pos, new ItemStack(catalyst));
			}
		}
	}

	private static boolean isDustEligibleBlock(final BlockState state) {
		return isOreBlock(state)
			|| state.is(BlockTags.BASE_STONE_OVERWORLD)
			|| state.is(BlockTags.BASE_STONE_NETHER)
			|| state.is(Blocks.END_STONE)
			|| state.is(Blocks.COBBLED_DEEPSLATE)
			|| state.is(Blocks.COBBLESTONE)
			|| state.is(Blocks.BLACKSTONE)
			|| state.is(Blocks.BASALT);
	}

	private static boolean isOreBlock(final BlockState state) {
		String path = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath();
		return path.endsWith("_ore")
			|| state.is(Blocks.ANCIENT_DEBRIS)
			|| state.is(Blocks.GILDED_BLACKSTONE);
	}

	private static double catalystDropChance(final BlockState state) {
		if (state.is(Blocks.DEEPSLATE_DIAMOND_ORE)
			|| state.is(Blocks.DEEPSLATE_EMERALD_ORE)
			|| state.is(Blocks.ANCIENT_DEBRIS)) {
			return CATALYST_RARE_CHANCE;
		}
		if (state.is(Blocks.DEEPSLATE_GOLD_ORE)
			|| state.is(Blocks.DEEPSLATE_REDSTONE_ORE)
			|| state.is(Blocks.DEEPSLATE_LAPIS_ORE)
			|| state.is(Blocks.GILDED_BLACKSTONE)
			|| state.is(Blocks.NETHER_QUARTZ_ORE)
			|| state.is(Blocks.AMETHYST_CLUSTER)) {
			return CATALYST_DEEP_CHANCE;
		}
		return 0.0;
	}

	private static boolean hasSilkTouch(final ServerLevel level, final ItemStack tool) {
		if (tool.isEmpty()) {
			return false;
		}
		Holder<Enchantment> silk = level.registryAccess()
			.lookupOrThrow(Registries.ENCHANTMENT)
			.getOrThrow(Enchantments.SILK_TOUCH);
		return EnchantmentHelper.getItemEnchantmentLevel(silk, tool) > 0;
	}

	private static int getRefineLevel(final ItemStack stack) {
		RunecraftData data = stack.get(RunecraftData.TYPE);
		if (data != null) {
			for (String methodName : new String[] { "refineLevel", "ascensionLevel" }) {
				try {
					Method m = RunecraftData.class.getMethod(methodName);
					if (m.invoke(data) instanceof Integer level) {
						return level;
					}
				} catch (ReflectiveOperationException ignored) {
				}
			}
		}
		return 0;
	}
}
