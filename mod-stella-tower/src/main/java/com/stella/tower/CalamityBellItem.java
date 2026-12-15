package com.stella.tower;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * One-time consumable bell sold by the Tower Wandering Merchant for 6,000 Emeralds.
 * Right-clicking consumes the bell, plays a deep horn/wither sound, and starts a 50-tick (2.5s)
 * sky-pillar telegraph before summoning 1 random boss (never the Ender Dragon).
 */
public class CalamityBellItem extends Item {
	public static final int TELEGRAPH_TICKS = 50;
	public static final String CALAMITY_BOSS_TAG = "mod-stella-tower.calamity_boss";

	public CalamityBellItem(final Properties properties) {
		super(properties);
	}

	@Override
	public InteractionResult use(final Level level, final Player player, final InteractionHand hand) {
		if (!(player instanceof ServerPlayer serverPlayer) || !(level instanceof ServerLevel serverLevel)) {
			return InteractionResult.SUCCESS;
		}
		ItemStack stack = player.getItemInHand(hand);
		if (!serverPlayer.getAbilities().instabuild) {
			stack.shrink(1);
		}
		Vec3 forward = serverPlayer.getLookAngle();
		Vec3 horiz = new Vec3(forward.x, 0.0, forward.z);
		if (horiz.lengthSqr() < 1.0E-4) {
			horiz = new Vec3(0.0, 0.0, 1.0);
		}
		Vec3 summonPos = serverPlayer.position().add(horiz.normalize().scale(5.0));

		serverLevel.playSound(null, serverPlayer.blockPosition(), SoundEvents.WITHER_SPAWN, SoundSource.HOSTILE, 1.1F, 0.72F);
		serverLevel.playSound(null, serverPlayer.blockPosition(), SoundEvents.BELL_RESONATE, SoundSource.PLAYERS, 1.3F, 0.55F);
		serverPlayer.sendSystemMessage(Component.literal("[Calamity] The Calamity Bell tolls... something dreadful approaches!")
			.withStyle(ChatFormatting.DARK_RED, ChatFormatting.BOLD));

		TowerMerchantEffects.scheduleCalamitySummon(serverLevel, serverPlayer, summonPos, TELEGRAPH_TICKS);
		return InteractionResult.SUCCESS;
	}
}
