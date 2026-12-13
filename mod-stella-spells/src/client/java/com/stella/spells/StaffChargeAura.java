package com.stella.spells;

import net.fabricmc.api.ClientModInitializer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.ItemStack;

/**
 * Client entrypoint for staff charge glow and 3D magic circle rendering.
 * The charged staff glows directly on its item model via {@code StaffGlowItemStackMixin},
 * with zero camera-space particles obstructing the player's view.
 */
public final class StaffChargeAura implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		MagicCircleManager.register();
		MagicCircleRenderer.register();
		SpellEffectManager.register();
		SpellEffectRenderer.register();
	}

	/** Returns true when the local player is holding {@code stack} in their main hand with a fully charged bolt. */
	public static boolean isChargedMainHand(final ItemStack stack) {
		if (stack == null || stack.isEmpty()) {
			return false;
		}
		Minecraft minecraft = Minecraft.getInstance();
		LocalPlayer player = minecraft.player;
		return player != null
			&& player.getMainHandItem() == stack
			&& StaffPower.firesBolt(stack)
			&& StaffBolt.isFull(player.getAttackStrengthScale(0.0F));
	}
}
