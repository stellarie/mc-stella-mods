package com.stella.rpg.job;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/**
 * Seal of Ascension: usable at Lv. 45+ by a Tier-1 class to summon the Twin Wardens of Ascension.
 * Reusable on failure with a 60-second cooldown; consumed upon victory.
 */
public final class SealOfAscensionItem extends Item {
	public static final int COOLDOWN_TICKS = 1200; // 60 seconds

	public SealOfAscensionItem(final Properties properties) {
		super(properties);
	}

	@Override
	public InteractionResult use(final Level level, final Player player, final InteractionHand hand) {
		ItemStack stack = player.getItemInHand(hand);
		if (level.isClientSide() || !(player instanceof ServerPlayer serverPlayer)) {
			return InteractionResult.SUCCESS;
		}
		if (serverPlayer.getCooldowns().isOnCooldown(stack)) {
			serverPlayer.sendSystemMessage(Component.literal("[ASCENSION] The Seal of Ascension is still recharging.")
				.withStyle(ChatFormatting.YELLOW));
			return InteractionResult.FAIL;
		}
		Job job = Jobs.of(serverPlayer);
		if (job.isTier2()) {
			serverPlayer.sendSystemMessage(Component.literal("[ASCENSION] You have already ascended to " + job.name() + ".")
				.withStyle(ChatFormatting.GOLD));
			return InteractionResult.FAIL;
		}
		if (job.promotionTarget() == null) {
			serverPlayer.sendSystemMessage(Component.literal("[ASCENSION] You must choose a Tier-1 Job before using the Seal of Ascension.")
				.withStyle(ChatFormatting.RED));
			return InteractionResult.FAIL;
		}
		if (serverPlayer.experienceLevel < Jobs.PROMOTION_MIN_LEVEL) {
			serverPlayer.sendSystemMessage(Component.literal(
				"[ASCENSION] Requires RPG Level " + Jobs.PROMOTION_MIN_LEVEL + "+ to begin the Promotion Trial."
			).withStyle(ChatFormatting.RED));
			return InteractionResult.FAIL;
		}
		if (!AscensionTrial.start(serverPlayer)) {
			return InteractionResult.FAIL;
		}
		serverPlayer.getCooldowns().addCooldown(stack, COOLDOWN_TICKS);
		return InteractionResult.SUCCESS;
	}
}
