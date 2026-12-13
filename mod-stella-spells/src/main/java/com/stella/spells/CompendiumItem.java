package com.stella.spells;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/**
 * Holds up to four spell and skill books, imbued at an anvil like a weapon's spells. Use casts the active
 * stored entries at once, each with its normal rules. The Compendium then rests for the clamped sum of their
 * base cooldowns; the stored books' own cooldowns neither block this cast nor start.
 */
public final class CompendiumItem extends Item {
	public static final int MAX_SLOTS = 4;
	public static final int MIN_COOLDOWN_TICKS = 100;
	public static final int MAX_COOLDOWN_TICKS = 1200;

	public CompendiumItem(final Properties properties) {
		super(properties);
	}

	/**
	 * Resolves the first {@link #MAX_SLOTS} valid distinct stored spell definitions without rewriting legacy
	 * item components.
	 */
	public static List<SpellDefinition> activeDefinitions(final ItemStack stack) {
		List<Identifier> stored = SpellImbue.spellsOf(stack);
		if (stored.isEmpty()) {
			return List.of();
		}
		List<SpellDefinition> active = new ArrayList<>(MAX_SLOTS);
		Set<Identifier> seen = new HashSet<>();
		for (Identifier spell : stored) {
			if (active.size() >= MAX_SLOTS) {
				break;
			}
			if (!seen.add(spell)) {
				continue;
			}
			SpellDefinition definition = SpellbookCatalog.find(spell);
			if (definition != null) {
				active.add(definition);
			}
		}
		return List.copyOf(active);
	}

	/** Sums the active stored definitions' base cooldowns safely and clamps to [{@link #MIN_COOLDOWN_TICKS}, {@link #MAX_COOLDOWN_TICKS}]. */
	public static int cooldownTicks(final ItemStack stack) {
		List<SpellDefinition> active = activeDefinitions(stack);
		if (active.isEmpty()) {
			return MIN_COOLDOWN_TICKS;
		}
		long total = 0L;
		for (SpellDefinition definition : active) {
			total += Math.max(0, definition.baseCooldownTicks());
		}
		return (int) Math.max(MIN_COOLDOWN_TICKS, Math.min(MAX_COOLDOWN_TICKS, total));
	}

	@Override
	public InteractionResult use(final Level level, final Player player, final InteractionHand hand) {
		ItemStack stack = player.getItemInHand(hand);
		List<SpellDefinition> active = activeDefinitions(stack);
		if (level.isClientSide()) {
			return active.isEmpty() ? InteractionResult.PASS : InteractionResult.SUCCESS;
		}
		if (!(player instanceof ServerPlayer caster) || player.getCooldowns().isOnCooldown(stack)) {
			return InteractionResult.PASS;
		}

		boolean cast = false;
		for (SpellDefinition definition : active) {
			cast |= SpellCasting.castStored(caster, definition, stack);
		}
		if (!cast) {
			return InteractionResult.PASS;
		}
		player.getCooldowns().addCooldown(stack, cooldownTicks(stack));
		return InteractionResult.SUCCESS;
	}
}
