package com.stella.villages.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.stella.villages.patrol.WardenGuard;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LivingEntity.class)
public abstract class GuardHoldTheLineMixin {
	@ModifyReturnValue(method = "getDamageAfterMagicAbsorb", at = @At("RETURN"))
	private float mcStellaVillages$holdTheLine(final float damage, final DamageSource source) {
		if (source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
			return damage;
		}
		return damage * (1.0F - WardenGuard.holdTheLineReduction((LivingEntity) (Object) this));
	}
}
