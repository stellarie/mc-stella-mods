package com.stella.spells;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.DoubleSupplier;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/**
 * Memorize: 5-minute self-buff. While active, every attack by the player (melee, bow, or staff, even uncharged)
 * has a 25% chance to cast a random imbued spell from the player's equipped gear at full power with no cooldown.
 */
final class Memorize {
	static final int DURATION_TICKS = 6000;
	static final double PROC_CHANCE = 0.25;

	private static final ThreadLocal<Boolean> PROCCING = new ThreadLocal<>();
	private static volatile DoubleSupplier procRoll;

	private record Candidate(ItemStack piece, Identifier spell) {
	}

	private Memorize() {
	}

	static void register() {
	}

	/** Test seam: pin the proc roll in [0, 1); null restores the player's RNG. */
	static void setProcRoll(final DoubleSupplier roll) {
		procRoll = roll;
	}

	static boolean apply(final ServerPlayer caster, final Mob target, final Vec3 point, final SpellModifiers.CastModifiers modifiers) {
		caster.addEffect(new MobEffectInstance(SpellStatus.MEMORIZE, DURATION_TICKS, 0, false, false, true));
		return true;
	}

	static boolean active(final ServerPlayer player) {
		return player != null && player.hasEffect(SpellStatus.MEMORIZE);
	}

	static boolean tryProc(final ServerPlayer player, final LivingEntity victim) {
		if (player == null || victim == null || !victim.isAlive() || victim == player
			|| !active(player) || PROCCING.get() != null || SpellImbue.isPlayerCasting()) {
			return false;
		}
		DoubleSupplier fixed = procRoll;
		double roll = fixed == null ? player.getRandom().nextDouble() : fixed.getAsDouble();
		if (roll >= PROC_CHANCE) {
			return false;
		}
		List<Candidate> candidates = collectCandidates(player, victim);
		if (candidates.isEmpty()) {
			return false;
		}
		Candidate chosen = candidates.size() == 1
			? candidates.get(0)
			: candidates.get(player.getRandom().nextInt(candidates.size()));
		PROCCING.set(Boolean.TRUE);
		boolean cast;
		try {
			cast = SpellImbue.castFullPowerProc(player, chosen.spell(), victim, chosen.piece());
		} finally {
			PROCCING.remove();
		}
		if (cast && player.level() instanceof ServerLevel level) {
			level.sendParticles(ParticleTypes.ENCHANT, player.getX(), player.getY() + 1.1, player.getZ(), 10, 0.35, 0.4, 0.35, 0.08);
			level.sendParticles(ParticleTypes.END_ROD, player.getX(), player.getY() + 1.1, player.getZ(), 5, 0.25, 0.3, 0.25, 0.03);
		}
		return cast;
	}

	private static List<Candidate> collectCandidates(final ServerPlayer player, final LivingEntity victim) {
		List<Candidate> out = new ArrayList<>();
		Set<Identifier> seen = new HashSet<>();
		addFromPiece(player, player.getMainHandItem(), victim, seen, out);
		addFromPiece(player, player.getOffhandItem(), victim, seen, out);
		addFromPiece(player, player.getItemBySlot(EquipmentSlot.CHEST), victim, seen, out);
		for (int slot = 0; slot < 9; slot++) {
			ItemStack stack = player.getInventory().getItem(slot);
			if (stack.getItem() instanceof CompendiumItem) {
				addFromPiece(player, stack, victim, seen, out);
			}
		}
		return out;
	}

	private static void addFromPiece(
		final ServerPlayer player, final ItemStack piece, final LivingEntity victim,
		final Set<Identifier> seen, final List<Candidate> out
	) {
		if (piece.isEmpty()) {
			return;
		}
		for (Identifier spell : SpellImbue.spellsOf(piece)) {
			if (seen.add(spell) && SpellImbue.canMemorizeCast(player, spell, victim)) {
				out.add(new Candidate(piece, spell));
			}
		}
	}
}
