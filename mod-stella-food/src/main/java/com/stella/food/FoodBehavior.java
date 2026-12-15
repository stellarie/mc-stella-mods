package com.stella.food;

import java.util.Map;

import net.minecraft.ChatFormatting;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.level.Level;

public final class FoodBehavior {
	public static final int ORDINARY_TICKS = 6_000;
	public static final int DISH_TICKS = 36_000;
	public static final int INFUSED_TICKS = 54_000;
	public static final int INFUSED_POTION_TICKS = 7_200;
	public static final int REGEN_TICKS = 100;
	public static final float CHEF_INSPIRATION_CHANCE = 0.15F;
	public static final int CHEF_INSPIRATION_TICKS = 400;
	/** A damaging potion in a dish becomes a mild debuff for five minutes. */
	public static final int MILD_DEBUFF_TICKS = 6_000;
	private static final Map<Holder<MobEffect>, Holder<MobEffect>> MILD = Map.of(
		MobEffects.POISON, FoodEffects.QUEASY,
		MobEffects.HUNGER, FoodEffects.QUEASY,
		MobEffects.WITHER, FoodEffects.SLUGGISH,
		MobEffects.INSTANT_DAMAGE, FoodEffects.HEAVY
	);

	private FoodBehavior() {
	}

	public static void onConsumed(final Level level, final LivingEntity eater, final ItemStack food) {
		if (level.isClientSide() || food.get(DataComponents.FOOD) == null) {
			return;
		}
		eater.addEffect(new MobEffectInstance(MobEffects.REGENERATION, REGEN_TICKS));
		CropQuality.applyFoodBonus(eater, food);
		Holder<MobEffect> dishEffect = FoodItems.DISH_EFFECTS.get(food.getItem());
		if (dishEffect != null) {
			int dishTicks = food.has(DataComponents.POTION_CONTENTS) ? INFUSED_TICKS : DISH_TICKS;
			eater.addEffect(new MobEffectInstance(dishEffect, dishTicks));
			applyInfusion(eater, food);
			applySeasoning(eater, food);
			maybeInspireChef(level, eater);
			return;
		}
		eater.addEffect(new MobEffectInstance(FoodCategories.effectFor(food.getItem()), ORDINARY_TICKS));
	}

	public static void onCakeConsumed(final Level level, final LivingEntity eater) {
		if (level.isClientSide()) {
			return;
		}
		eater.addEffect(new MobEffectInstance(MobEffects.REGENERATION, REGEN_TICKS));
		eater.addEffect(new MobEffectInstance(FoodEffects.SUGAR_RUSH, ORDINARY_TICKS));
	}

	private static void applyInfusion(final LivingEntity eater, final ItemStack food) {
		PotionContents contents = food.get(DataComponents.POTION_CONTENTS);
		if (contents == null || !(eater.level() instanceof ServerLevel level)) {
			return;
		}
		for (MobEffectInstance source : contents.getAllEffects()) {
			Holder<MobEffect> effect = source.getEffect();
			Holder<MobEffect> mild = mildFor(effect);
			if (mild != null) {
				eater.addEffect(new MobEffectInstance(mild, MILD_DEBUFF_TICKS));
			} else if (effect.value().isInstantaneous()) {
				effect.value().applyInstantaneousEffect(
					level,
					eater,
					eater,
					eater,
					source.getAmplifier(),
					1.0
				);
			} else {
				eater.addEffect(new MobEffectInstance(effect, INFUSED_POTION_TICKS, source.getAmplifier()));
			}
		}
	}

	/** The mild debuff that replaces a damaging effect in food, or null when the effect stays as it is. */
	public static Holder<MobEffect> mildFor(final Holder<MobEffect> effect) {
		return MILD.get(effect);
	}

	private static void applySeasoning(final LivingEntity eater, final ItemStack food) {
		Seasoning seasoning = Seasoning.read(food);
		if (seasoning != null) {
			eater.addEffect(new MobEffectInstance(seasoning.effect(), INFUSED_TICKS, seasoning.amplifier()));
		}
	}

	private static void maybeInspireChef(final Level level, final LivingEntity eater) {
		if (!(level instanceof ServerLevel serverLevel) || !(eater instanceof ServerPlayer player)) {
			return;
		}
		if (player.getRandom().nextFloat() >= CHEF_INSPIRATION_CHANCE) {
			return;
		}
		player.addEffect(new MobEffectInstance(MobEffects.ABSORPTION, CHEF_INSPIRATION_TICKS, 0));
		player.addEffect(new MobEffectInstance(MobEffects.SPEED, CHEF_INSPIRATION_TICKS, 0));
		serverLevel.playSound(
			null,
			player.getX(),
			player.getY(),
			player.getZ(),
			SoundEvents.AMETHYST_BLOCK_CHIME,
			SoundSource.PLAYERS,
			0.9F,
			1.15F
		);
		serverLevel.sendParticles(
			ParticleTypes.END_ROD,
			player.getX(),
			player.getY() + 1.0,
			player.getZ(),
			10,
			0.35,
			0.45,
			0.35,
			0.03
		);
		player.sendSystemMessage(Component.literal("[*] Chef's Inspiration!").withStyle(ChatFormatting.GOLD), true);
	}

	public static float exhaustionScale(final LivingEntity entity) {
		if (entity.hasEffect(FoodEffects.ENDURANCE)) {
			return 0.80F;
		}
		if (entity.hasEffect(FoodEffects.WILD_TASTE) || entity.hasEffect(FoodEffects.NOURISHED)) {
			return 0.90F;
		}
		return 1.0F;
	}
}
