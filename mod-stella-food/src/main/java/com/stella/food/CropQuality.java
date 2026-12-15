package com.stella.food;

import com.mojang.serialization.Codec;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Container;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodData;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.CocoaBlock;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.NetherWartBlock;
import net.minecraft.world.level.block.PumpkinBlock;
import net.minecraft.world.level.block.SugarCaneBlock;
import net.minecraft.world.level.block.SweetBerryBushBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

public final class CropQuality {
	public static final String SHARE_KEY = "mod-stella-food:crop_quality";
	public static final int STANDARD = 1;
	public static final int FINE = 2;
	public static final int EXCELLENT = 3;
	public static final int MASTERWORK = 4;

	public static final int FINE_TICKS = 2_400;
	public static final int EXCELLENT_TICKS = 3_600;
	public static final int MASTERWORK_TICKS = 4_800;
	public static final float FINE_EXTRA_SATURATION = 2.0F;

	public static final DataComponentType<Integer> COMPONENT = Registry.register(
		BuiltInRegistries.DATA_COMPONENT_TYPE,
		StellaFood.id("crop_quality"),
		DataComponentType.<Integer>builder()
			.persistent(Codec.intRange(STANDARD, MASTERWORK))
			.networkSynchronized(ByteBufCodecs.VAR_INT)
			.build()
	);

	private static final Set<Item> CROP_ITEMS = Set.of(
		Items.WHEAT,
		Items.CARROT,
		Items.POTATO,
		Items.BEETROOT,
		Items.NETHER_WART,
		Items.SWEET_BERRIES,
		Items.MELON_SLICE,
		Items.MELON,
		Items.PUMPKIN,
		Items.COCOA_BEANS,
		Items.SUGAR_CANE,
		Items.TORCHFLOWER,
		Items.PITCHER_PLANT
	);

	private CropQuality() {
	}

	public static void register() {
		FabricLoader.getInstance().getObjectShare().put(
			SHARE_KEY,
			(Function<ItemStack, Integer>) CropQuality::get
		);
		PlayerBlockBreakEvents.AFTER.register((level, player, pos, state, blockEntity) -> {
			if (!(level instanceof ServerLevel serverLevel) || !isHarvestableCrop(state)) {
				return;
			}
			int fortune = getFortuneLevel(serverLevel, player.getMainHandItem());
			int quality = roll(serverLevel.getRandom(), fortune);
			stampDrops(serverLevel, pos, quality);
		});
	}

	public static int get(final ItemStack stack) {
		if (stack == null || stack.isEmpty()) {
			return STANDARD;
		}
		Integer value = stack.get(COMPONENT);
		if (value == null) {
			return STANDARD;
		}
		return clamp(value);
	}

	public static boolean has(final ItemStack stack) {
		return stack != null && !stack.isEmpty() && stack.has(COMPONENT);
	}

	public static void set(final ItemStack stack, final int quality) {
		if (stack == null || stack.isEmpty()) {
			return;
		}
		stack.set(COMPONENT, clamp(quality));
	}

	public static void copyIfPresent(final ItemStack source, final ItemStack target) {
		if (has(source)) {
			set(target, get(source));
		}
	}

	public static void transferHighest(final Container input, final Iterable<Integer> slots, final ItemStack target) {
		int highest = 0;
		for (int slot : slots) {
			ItemStack stack = input.getItem(slot);
			if (has(stack)) {
				highest = Math.max(highest, get(stack));
			}
		}
		if (highest >= STANDARD) {
			set(target, highest);
		}
	}

	public static int roll(final RandomSource random, final int fortune) {
		int level = Math.max(0, fortune);
		float masterworkChance = Math.min(0.25F, 0.04F + level * 0.04F);
		float excellentChance = Math.min(0.35F, 0.13F + level * 0.05F);
		float fineChance = Math.min(0.45F, 0.28F + level * 0.04F);
		float value = random.nextFloat();
		if (value < masterworkChance) {
			return MASTERWORK;
		}
		if (value < masterworkChance + excellentChance) {
			return EXCELLENT;
		}
		if (value < masterworkChance + excellentChance + fineChance) {
			return FINE;
		}
		return STANDARD;
	}

	public static void appendTooltip(final ItemStack stack, final Consumer<Component> lines) {
		if (!has(stack)) {
			return;
		}
		int quality = get(stack);
		lines.accept(Component.literal(labelFor(quality)).withStyle(colorFor(quality)));
	}

	public static void applyFoodBonus(final LivingEntity eater, final ItemStack food) {
		int quality = get(food);
		if (quality < FINE) {
			return;
		}
		if (quality == FINE) {
			eater.addEffect(new MobEffectInstance(MobEffects.REGENERATION, FINE_TICKS, 0));
			if (eater instanceof Player player) {
				FoodData data = player.getFoodData();
				data.setSaturation(Math.min(data.getFoodLevel(), data.getSaturationLevel() + FINE_EXTRA_SATURATION));
			}
			return;
		}
		if (quality == EXCELLENT) {
			eater.addEffect(new MobEffectInstance(MobEffects.REGENERATION, EXCELLENT_TICKS, 0));
			eater.addEffect(new MobEffectInstance(MobEffects.SPEED, EXCELLENT_TICKS, 0));
			eater.addEffect(new MobEffectInstance(MobEffects.ABSORPTION, EXCELLENT_TICKS, 0));
			return;
		}
		eater.addEffect(new MobEffectInstance(MobEffects.REGENERATION, MASTERWORK_TICKS, 1));
		eater.addEffect(new MobEffectInstance(MobEffects.STRENGTH, MASTERWORK_TICKS, 0));
		eater.addEffect(new MobEffectInstance(MobEffects.ABSORPTION, MASTERWORK_TICKS, 1));
		eater.addEffect(new MobEffectInstance(MobEffects.HASTE, MASTERWORK_TICKS, 0));
	}

	public static String labelFor(final int quality) {
		return switch (clamp(quality)) {
			case FINE -> "[2*] Fine";
			case EXCELLENT -> "[3*] Excellent";
			case MASTERWORK -> "[4*] Masterwork";
			default -> "[1*] Standard";
		};
	}

	public static ChatFormatting colorFor(final int quality) {
		return switch (clamp(quality)) {
			case FINE -> ChatFormatting.GREEN;
			case EXCELLENT -> ChatFormatting.AQUA;
			case MASTERWORK -> ChatFormatting.GOLD;
			default -> ChatFormatting.GRAY;
		};
	}

	public static boolean isHarvestableCrop(final BlockState state) {
		Block block = state.getBlock();
		if (block instanceof CropBlock crop) {
			return crop.isMaxAge(state);
		}
		if (block instanceof NetherWartBlock) {
			return state.getValue(NetherWartBlock.AGE) >= NetherWartBlock.MAX_AGE;
		}
		if (block instanceof SweetBerryBushBlock) {
			return state.getValue(SweetBerryBushBlock.AGE) >= 2;
		}
		if (block instanceof CocoaBlock) {
			return state.getValue(CocoaBlock.AGE) >= CocoaBlock.MAX_AGE;
		}
		return block == Blocks.MELON
			|| block instanceof PumpkinBlock
			|| block instanceof SugarCaneBlock;
	}

	public static boolean isCropItem(final ItemStack stack) {
		return !stack.isEmpty() && CROP_ITEMS.contains(stack.getItem());
	}

	private static void stampDrops(final ServerLevel level, final BlockPos pos, final int quality) {
		AABB box = new AABB(pos).inflate(1.25);
		boolean stamped = false;
		for (ItemEntity entity : level.getEntitiesOfClass(ItemEntity.class, box)) {
			if (!entity.isAlive() || entity.getAge() > 2) {
				continue;
			}
			ItemStack stack = entity.getItem();
			if (isCropItem(stack) && !has(stack)) {
				set(stack, quality);
				entity.setItem(stack);
				stamped = true;
			}
		}
		if (stamped && quality >= MASTERWORK) {
			double x = pos.getX() + 0.5;
			double y = pos.getY() + 0.5;
			double z = pos.getZ() + 0.5;
			level.sendParticles(ParticleTypes.END_ROD, x, y, z, 8, 0.3, 0.3, 0.3, 0.04);
			level.sendParticles(ParticleTypes.WAX_ON, x, y, z, 6, 0.35, 0.35, 0.35, 0.02);
		}
	}

	private static int getFortuneLevel(final ServerLevel level, final ItemStack tool) {
		if (tool.isEmpty()) {
			return 0;
		}
		return level.registryAccess()
			.lookup(Registries.ENCHANTMENT)
			.flatMap(lookup -> lookup.get(Enchantments.FORTUNE))
			.map(fortune -> EnchantmentHelper.getItemEnchantmentLevel(fortune, tool))
			.orElse(0);
	}

	private static int clamp(final int quality) {
		return Math.max(STANDARD, Math.min(MASTERWORK, quality));
	}
}
