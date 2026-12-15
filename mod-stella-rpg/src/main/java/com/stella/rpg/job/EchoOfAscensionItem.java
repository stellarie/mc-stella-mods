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
 * Echo of Ascension: practice/rematch item usable by any player (including Tier-2)
 * to summon the Twin Wardens in practice mode (no promotion rewards, no stat points, no relic drops).
 */
public final class EchoOfAscensionItem extends Item {
	public static final int COOLDOWN_TICKS = 100; // 5 seconds

	public EchoOfAscensionItem(final Properties properties) {
		super(properties);
	}

	@Override
	public InteractionResult use(final Level level, final Player player, final InteractionHand hand) {
		ItemStack stack = player.getItemInHand(hand);
		if (level.isClientSide() || !(player instanceof ServerPlayer serverPlayer)) {
			return InteractionResult.SUCCESS;
		}
		if (serverPlayer.getCooldowns().isOnCooldown(stack)) {
			serverPlayer.sendSystemMessage(Component.literal("[ASCENSION] The Echo of Ascension is recharging.")
				.withStyle(ChatFormatting.YELLOW));
			return InteractionResult.FAIL;
		}
		if (!AscensionTrial.startPractice(serverPlayer)) {
			return InteractionResult.FAIL;
		}
		serverPlayer.getCooldowns().addCooldown(stack, COOLDOWN_TICKS);
		return InteractionResult.SUCCESS;
	}
}
