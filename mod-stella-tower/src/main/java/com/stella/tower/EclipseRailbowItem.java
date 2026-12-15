package com.stella.tower;

import com.stella.tower.mixin.AbstractArrowInvoker;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/**
 * Tower-Exclusive Tier-2 Deadeye Longbow: fires high-velocity piercing arrows that pierce
 * up to 3 targets with +25% crit damage and a glowing cyan ELECTRIC_SPARK / END_ROD trail.
 */
public class EclipseRailbowItem extends BowItem {
	public static final byte PIERCE_TARGETS = 3;
	public static final double BASE_ARROW_DAMAGE = 3.2;
	public static final double CRIT_DAMAGE_MULT = 1.25;
	public static final double VELOCITY_BOOST = 1.35;
	public static final String ECLIPSE_ARROW_TAG = "mod-stella-tower.eclipse_arrow";

	public EclipseRailbowItem(final Properties properties) {
		super(properties);
	}

	@Override
	public InteractionResult use(final Level level, final Player player, final InteractionHand hand) {
		if (player instanceof ServerPlayer serverPlayer && !TowerMerchantEffects.requireTier2Class(serverPlayer, "deadeye", "Deadeye")) {
			return InteractionResult.FAIL;
		}
		return super.use(level, player, hand);
	}

	@Override
	public boolean releaseUsing(final ItemStack bow, final Level level, final LivingEntity shooter, final int remainingTime) {
		if (shooter instanceof ServerPlayer serverPlayer && !TowerMerchantEffects.requireTier2Class(serverPlayer, "deadeye", "Deadeye")) {
			return false;
		}
		return super.releaseUsing(bow, level, shooter, remainingTime);
	}

	@Override
	protected Projectile createProjectile(final Level level, final LivingEntity shooter, final ItemStack weapon,
		final ItemStack projectile, final boolean isCrit) {
		Projectile arrow = super.createProjectile(level, shooter, weapon, projectile, isCrit);
		if (arrow instanceof AbstractArrow shot) {
			double dmg = isCrit ? BASE_ARROW_DAMAGE * CRIT_DAMAGE_MULT : BASE_ARROW_DAMAGE;
			shot.setBaseDamage(dmg);
			((AbstractArrowInvoker) shot).stellaTower$setPierceLevel(PIERCE_TARGETS);
			shot.addTag(ECLIPSE_ARROW_TAG);
			TowerMerchantEffects.trackEclipseArrow(shot);
		}
		return arrow;
	}

	@Override
	protected void shootProjectile(final LivingEntity shooter, final Projectile projectile, final int index,
		final float velocity, final float inaccuracy, final float angle, final LivingEntity target) {
		super.shootProjectile(shooter, projectile, index, (float) (velocity * VELOCITY_BOOST), inaccuracy * 0.5F, angle, target);
	}
}
