package com.stella.spells;

import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;

/**
 * The Steadfast Prayer: twelve seconds in which no harmful status lands on the holder; when awakened,
 * allies within eight blocks share the immunity.
 */
public final class SteadfastPrayer {
	/** The prayer lasts twelve seconds. */
	public static final int PRAYER_TICKS = 240;
	/** The share of the holder's outgoing damage that survives the prayer. */
	public static final double OUTGOING_DAMAGE_SHARE = 1.0;
	/** The reach within which an awakened prayer shares debuff immunity with allies. */
	public static final double AWAKENED_RADIUS = 8.0;

	private SteadfastPrayer() {
	}

	/** True when this effect would harm a holder who stands in the prayer. */
	public static boolean refuses(final LivingEntity holder, final MobEffectInstance effect) {
		return holder.hasEffect(SpellStatus.STEADFAST_PRAYER)
			&& effect.getEffect().value().getCategory() == MobEffectCategory.HARMFUL;
	}

	/** The blow a holder of the prayer deals: a tenth of it. */
	public static float outgoing(final LivingEntity dealer, final float amount) {
		return dealer.hasEffect(SpellStatus.STEADFAST_PRAYER) ? (float) (amount * OUTGOING_DAMAGE_SHARE) : amount;
	}
}
