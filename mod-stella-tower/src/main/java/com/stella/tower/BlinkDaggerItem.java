package com.stella.tower;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * A merchant dagger that blinks the wielder eight blocks forward along their gaze, granting a brief burst of
 * Resistance V and a seventy-tick cooldown.
 */
public class BlinkDaggerItem extends Item {
	public static final double DASH_DISTANCE = 8.0;
	public static final int COOLDOWN_TICKS = 70;
	public static final int RESISTANCE_TICKS = 10;
	/** Resistance V: amplifier counts from zero. */
	public static final int RESISTANCE_AMPLIFIER = 4;

	public BlinkDaggerItem(final Properties properties) {
		super(properties);
	}

	@Override
	public InteractionResult use(final Level level, final Player player, final InteractionHand hand) {
		if (!(player instanceof ServerPlayer serverPlayer) || !(level instanceof ServerLevel serverLevel)) {
			return InteractionResult.SUCCESS;
		}
		ItemStack stack = player.getItemInHand(hand);
		Vec3 eyePos = serverPlayer.getEyePosition();
		Vec3 look = serverPlayer.getLookAngle().normalize();
		Vec3 targetPos = eyePos.add(look.scale(DASH_DISTANCE));
		BlockHitResult hit = serverLevel.clip(new ClipContext(eyePos, targetPos, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, serverPlayer));
		Vec3 startPos = serverPlayer.position();
		Vec3 rawDest = hit.getType() == HitResult.Type.MISS
			? startPos.add(look.scale(DASH_DISTANCE))
			: hit.getLocation().subtract(look.scale(0.6));
		Vec3 travel = rawDest.subtract(startPos);
		double maxDist = travel.length();
		Vec3 dir = maxDist > 1.0E-4 ? travel.scale(1.0 / maxDist) : look;
		Vec3 dest = startPos;
		for (double d = maxDist; d >= 0.0; d -= 0.5) {
			Vec3 candidate = startPos.add(dir.scale(d));
			AABB movedBox = serverPlayer.getBoundingBox().move(candidate.subtract(startPos));
			if (serverLevel.noCollision(serverPlayer, movedBox)) {
				dest = candidate;
				break;
			}
		}

		serverLevel.sendParticles(ParticleTypes.PORTAL, serverPlayer.getX(), serverPlayer.getY() + 1.0, serverPlayer.getZ(), 16, 0.35, 0.6, 0.35, 0.1);
		serverLevel.playSound(null, serverPlayer.blockPosition(), SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 0.85F, 1.2F);

		serverPlayer.teleportTo(dest.x, dest.y, dest.z);
		serverPlayer.resetFallDistance();
		serverPlayer.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, RESISTANCE_TICKS, RESISTANCE_AMPLIFIER));

		serverLevel.sendParticles(ParticleTypes.PORTAL, dest.x, dest.y + 1.0, dest.z, 20, 0.35, 0.6, 0.35, 0.12);
		serverLevel.playSound(null, serverPlayer.blockPosition(), SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 0.85F, 1.35F);

		serverPlayer.getCooldowns().addCooldown(stack, COOLDOWN_TICKS);
		return InteractionResult.SUCCESS;
	}
}
