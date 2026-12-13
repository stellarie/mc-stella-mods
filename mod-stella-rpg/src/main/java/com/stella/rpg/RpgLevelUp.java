package com.stella.rpg;

import com.mojang.serialization.Codec;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;

public final class RpgLevelUp {
	public static final AttachmentType<Integer> LAST_LEVEL = AttachmentRegistry.create(
		StellaRpg.id("last_level"),
		builder -> builder.persistent(Codec.INT).copyOnDeath()
	);
	public static final int SPEED_TICKS = 600;
	public static final int SPEED_AMPLIFIER = 1;

	private RpgLevelUp() {
	}

	public static void check(final ServerPlayer player) {
		Integer last = player.getAttached(LAST_LEVEL);
		int level = player.experienceLevel;
		if (last != null && last == level) {
			return;
		}
		player.setAttached(LAST_LEVEL, level);
		if (last != null && level > last) {
			RpgAttributes.refresh(player);
			player.setHealth(player.getMaxHealth());
			player.addEffect(new MobEffectInstance(MobEffects.SPEED, SPEED_TICKS, SPEED_AMPLIFIER));
			celebrate(player);
		}
	}

	private static void celebrate(final ServerPlayer player) {
		if (!(player.level() instanceof ServerLevel serverLevel)) {
			return;
		}
		double cx = player.getX();
		double baseY = player.getY() + 0.2;
		double cz = player.getZ();
		int steps = 12;
		for (int i = 0; i < steps; i++) {
			double angle = (Math.PI * 2.0 * i) / steps;
			double y = baseY + (1.8 * i) / steps;
			double ox = Math.cos(angle) * 0.9;
			double oz = Math.sin(angle) * 0.9;
			serverLevel.sendParticles(ParticleTypes.END_ROD, cx + ox, y, cz + oz, 1, 0.04, 0.05, 0.04, 0.02);
		}
		serverLevel.sendParticles(ParticleTypes.ENCHANT, cx, player.getY(0.6), cz, 24, 0.65, 0.7, 0.65, 0.25);
		serverLevel.playSound(null, player.blockPosition(), SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 0.9F, 1.2F);
	}
}
