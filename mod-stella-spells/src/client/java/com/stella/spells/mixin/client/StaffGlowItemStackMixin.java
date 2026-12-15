package com.stella.spells.mixin.client;

import com.stella.spells.StaffChargeAura;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Adds an enchantment/celestial glint directly to a fully charged staff in the player's main hand. */
@Mixin(ItemStack.class)
public abstract class StaffGlowItemStackMixin {
	@Inject(method = "hasFoil", at = @At("RETURN"), cancellable = true)
	private void stella$staffChargeGlow(final CallbackInfoReturnable<Boolean> cir) {
		if (!cir.getReturnValue() && StaffChargeAura.isChargedMainHand((ItemStack) (Object) this)) {
			cir.setReturnValue(true);
		}
	}
}
