package com.stella.tower.mixin;

import com.stella.tower.TowerMerchantEffects;
import com.stella.tower.TowerMobs;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Every hit on a living entity passes through the tower: a tower mob's rank multiplies what it deals,
 * whatever carries it (a swing, an arrow, a blast or a potion), and a tower mob too big for the health
 * attribute takes the rest of its size as a divisor.
 * <p>
 * The priority is later than the mobs mod's, so rune guards read the hit after its level factor is in.
 */
@Mixin(value = LivingEntity.class, priority = 1100)
public abstract class TowerDamageMixin {
	@ModifyVariable(method = "hurtServer", at = @At("HEAD"), argsOnly = true)
	private float stellaTower$scale(final float amount, final ServerLevel level, final DamageSource source) {
		LivingEntity self = (LivingEntity) (Object) this;
		float scaled = TowerMobs.scaleDamage(self, source, amount);
		return TowerMerchantEffects.scaleDamage(self, source, scaled);
	}
}
