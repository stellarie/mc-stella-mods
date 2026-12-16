package com.stella.spells;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/**
 * Memorize: 6-charge spell revolver self-buff lasting 2 minutes.
 * Charged melee (>= 0.8), bow/arrow, or full-charge staff attacks spend 1 charge (1.0s ICD)
 * to fire all eligible imbued spells on the player's equipped gear at full power with no cooldown.
 */
final class Memorize {
	static final int MAX_CHARGES = 6;
	static final int DURATION_TICKS = 2400;
	static final int ICD_TICKS = 20;
	static final float MELEE_CHARGE_MIN = 0.8F;
	private static final double ORB_RADIUS = 1.15;
	private static final double ORB_HEIGHT = 1.1;

	private static final Map<UUID, Integer> CHARGES = new ConcurrentHashMap<>();
	private static final Map<UUID, Integer> LAST_PROC_TICK = new ConcurrentHashMap<>();
	private static final Map<UUID, MeleeCharge> LAST_MELEE_CHARGE = new ConcurrentHashMap<>();
	private static final ThreadLocal<Boolean> PROCCING = new ThreadLocal<>();
	private static final AtomicBoolean REGISTERED = new AtomicBoolean(false);

	private record Candidate(ItemStack piece, Identifier spell) {
	}

	private record MeleeCharge(int tick, float scale) {
	}

	private Memorize() {
	}

	static void register() {
		if (!REGISTERED.compareAndSet(false, true)) {
			return;
		}
		ServerTickEvents.END_SERVER_TICK.register(Memorize::onServerTick);
		AttackEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
			if (!level.isClientSide() && player instanceof ServerPlayer serverPlayer && serverPlayer.level().getServer() != null) {
				LAST_MELEE_CHARGE.put(
					serverPlayer.getUUID(),
					new MeleeCharge(serverPlayer.level().getServer().getTickCount(), serverPlayer.getAttackStrengthScale(0.0F))
				);
			}
			return InteractionResult.PASS;
		});
		ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
			CHARGES.clear();
			LAST_PROC_TICK.clear();
			LAST_MELEE_CHARGE.clear();
		});
	}

	private static void onServerTick(final MinecraftServer server) {
		if (server.getTickCount() % 3 != 0) {
			return;
		}
		double baseAngle = server.getTickCount() * 0.12;
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			UUID id = player.getUUID();
			Integer count = CHARGES.get(id);
			if (count == null || count <= 0) {
				if (count != null) {
					CHARGES.remove(id);
				}
				continue;
			}
			if (!player.hasEffect(SpellStatus.MEMORIZE)) {
				CHARGES.remove(id);
				continue;
			}
			if (player.level() instanceof ServerLevel level) {
				for (int i = 0; i < count; i++) {
					double angle = baseAngle + (2.0 * Math.PI * i) / count;
					double ox = player.getX() + Math.cos(angle) * ORB_RADIUS;
					double oy = player.getY() + ORB_HEIGHT;
					double oz = player.getZ() + Math.sin(angle) * ORB_RADIUS;
					level.sendParticles(ParticleTypes.END_ROD, ox, oy, oz, 1, 0.0, 0.0, 0.0, 0.0);
					level.sendParticles(ParticleTypes.ENCHANT, ox, oy, oz, 1, 0.05, 0.05, 0.05, 0.02);
				}
			}
		}
	}

	static boolean apply(final ServerPlayer caster, final Mob target, final Vec3 point, final SpellModifiers.CastModifiers modifiers) {
		CHARGES.put(caster.getUUID(), MAX_CHARGES);
		LAST_PROC_TICK.remove(caster.getUUID());
		caster.addEffect(new MobEffectInstance(SpellStatus.MEMORIZE, DURATION_TICKS, 0, false, false, true));
		caster.sendSystemMessage(
			Component.literal("Memorize: " + MAX_CHARGES + "/" + MAX_CHARGES + " charges").withStyle(ChatFormatting.LIGHT_PURPLE),
			true
		);
		return true;
	}

	static int charges(final ServerPlayer player) {
		if (player == null || !player.hasEffect(SpellStatus.MEMORIZE)) {
			return 0;
		}
		return CHARGES.getOrDefault(player.getUUID(), 0);
	}

	static boolean active(final ServerPlayer player) {
		return charges(player) > 0;
	}

	/** Test seam: clears the internal cooldown for a player so consecutive hits can be tested immediately. */
	static void clearIcd(final UUID playerId) {
		LAST_PROC_TICK.remove(playerId);
	}

	static boolean isMeleeCharged(final ServerPlayer player) {
		if (player == null) {
			return false;
		}
		MinecraftServer server = player.level().getServer();
		if (server != null) {
			MeleeCharge recorded = LAST_MELEE_CHARGE.get(player.getUUID());
			if (recorded != null && recorded.tick() == server.getTickCount()) {
				return recorded.scale() >= MELEE_CHARGE_MIN;
			}
		}
		return player.getAttackStrengthScale(0.0F) >= MELEE_CHARGE_MIN;
	}

	static boolean tryProc(final ServerPlayer player, final LivingEntity victim, final boolean charged) {
		if (!charged || player == null || victim == null || !victim.isAlive() || victim == player
			|| PROCCING.get() != null || SpellImbue.isPlayerCasting()) {
			return false;
		}
		UUID id = player.getUUID();
		if (!player.hasEffect(SpellStatus.MEMORIZE)) {
			CHARGES.remove(id);
			return false;
		}
		int current = CHARGES.getOrDefault(id, 0);
		if (current <= 0) {
			CHARGES.remove(id);
			return false;
		}
		MinecraftServer server = player.level().getServer();
		if (server == null) {
			return false;
		}
		int now = server.getTickCount();
		Integer last = LAST_PROC_TICK.get(id);
		if (last != null && now - last < ICD_TICKS) {
			return false;
		}
		List<Candidate> candidates = collectCandidates(player, victim);
		if (candidates.isEmpty()) {
			return false;
		}
		PROCCING.set(Boolean.TRUE);
		boolean anyCast = false;
		try {
			for (Candidate candidate : candidates) {
				anyCast |= SpellImbue.castFullPowerProc(player, candidate.spell(), victim, candidate.piece());
			}
		} finally {
			PROCCING.remove();
		}
		if (!anyCast) {
			return false;
		}
		LAST_PROC_TICK.put(id, now);
		int remaining = current - 1;
		if (remaining <= 0) {
			CHARGES.remove(id);
			player.removeEffect(SpellStatus.MEMORIZE);
		} else {
			CHARGES.put(id, remaining);
		}
		if (player.level() instanceof ServerLevel level) {
			level.playSound(null, player.getX(), player.getY() + 1.0, player.getZ(),
				SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 0.9F, 1.25F);
			level.sendParticles(ParticleTypes.ENCHANT, player.getX(), player.getY() + ORB_HEIGHT, player.getZ(), 10, 0.35, 0.4, 0.35, 0.08);
			level.sendParticles(ParticleTypes.END_ROD, player.getX(), player.getY() + ORB_HEIGHT, player.getZ(), 8, 0.3, 0.35, 0.3, 0.05);
		}
		player.sendSystemMessage(
			Component.literal("Memorize: " + remaining + "/" + MAX_CHARGES + " charges").withStyle(ChatFormatting.LIGHT_PURPLE),
			true
		);
		return true;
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
