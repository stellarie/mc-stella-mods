package com.stella.tower;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/**
 * Tower-Exclusive Tier-2 Archmage Staff: right-click or melee triggers a homing astral spark
 * at the nearest hostile within 14 blocks with END_ROD and REVERSE_PORTAL VFX.
 */
public class AstralSingularityStaffItem extends Item {
	public static final int CAST_COOLDOWN_TICKS = 16;

	public AstralSingularityStaffItem(final Properties properties) {
		super(properties);
	}

	@Override
	public InteractionResult use(final Level level, final Player player, final InteractionHand hand) {
		if (!(player instanceof ServerPlayer serverPlayer) || !(level instanceof ServerLevel serverLevel)) {
			return InteractionResult.SUCCESS;
		}
		if (!TowerMerchantEffects.requireTier2Class(serverPlayer, "archmage", "Archmage")) {
			return InteractionResult.FAIL;
		}
		ItemStack stack = player.getItemInHand(hand);
		boolean fired = TowerMerchantEffects.fireAstralSpark(serverLevel, serverPlayer, null);
		if (fired) {
			serverPlayer.getCooldowns().addCooldown(stack, CAST_COOLDOWN_TICKS);
		}
		return InteractionResult.SUCCESS;
	}
}
