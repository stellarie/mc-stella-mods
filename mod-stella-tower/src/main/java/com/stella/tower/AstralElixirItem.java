package com.stella.tower;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/**
 * Instant-use elixirs sold by the ghost merchant: Mending restores half max health and purges harmful
 * effects; Overdrive grants ninety seconds of bonus outgoing damage and Speed I.
 */
public class AstralElixirItem extends Item {
	public static final int COOLDOWN_TICKS = 10;
	public static final int MENDING_COOLDOWN_TICKS = 300;

	public enum Kind {
		MENDING,
		OVERDRIVE
	}

	private final Kind kind;

	public AstralElixirItem(final Kind kind, final Properties properties) {
		super(properties);
		this.kind = kind;
	}

	@Override
	public InteractionResult use(final Level level, final Player player, final InteractionHand hand) {
		if (!(player instanceof ServerPlayer serverPlayer) || !(level instanceof ServerLevel serverLevel)) {
			return InteractionResult.SUCCESS;
		}
		ItemStack stack = player.getItemInHand(hand);
		if (this.kind == Kind.MENDING) {
			serverPlayer.heal(serverPlayer.getMaxHealth() * 0.5F);
			List<Holder<MobEffect>> harmful = new ArrayList<>();
			for (MobEffectInstance effect : serverPlayer.getActiveEffects()) {
				if (effect.getEffect().value().getCategory() == MobEffectCategory.HARMFUL) {
					harmful.add(effect.getEffect());
				}
			}
			for (Holder<MobEffect> effect : harmful) {
				serverPlayer.removeEffect(effect);
			}
			serverLevel.playSound(null, serverPlayer.blockPosition(), SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 0.9F, 1.25F);
			serverLevel.sendParticles(ParticleTypes.HEART, serverPlayer.getX(), serverPlayer.getY() + 1.0, serverPlayer.getZ(), 8, 0.4, 0.5, 0.4, 0.05);
		} else {
			TowerMerchantEffects.activateOverdrive(serverPlayer);
			serverPlayer.addEffect(new MobEffectInstance(MobEffects.SPEED, TowerMerchantEffects.OVERDRIVE_TICKS, 0));
			serverLevel.playSound(null, serverPlayer.blockPosition(), SoundEvents.BEACON_ACTIVATE, SoundSource.PLAYERS, 0.7F, 1.35F);
			serverLevel.sendParticles(ParticleTypes.END_ROD, serverPlayer.getX(), serverPlayer.getY() + 1.0, serverPlayer.getZ(), 14, 0.4, 0.6, 0.4, 0.08);
		}
		if (!serverPlayer.getAbilities().instabuild) {
			stack.shrink(1);
		}
		serverPlayer.getCooldowns().addCooldown(stack, this.kind == Kind.MENDING ? MENDING_COOLDOWN_TICKS : COOLDOWN_TICKS);
		return InteractionResult.SUCCESS;
	}
}
