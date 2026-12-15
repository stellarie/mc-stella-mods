package com.stella.ruins.site.provinggrounds;

import com.stella.ruins.StellaRuins;
import com.stella.ruins.world.BossAttackCycle;
import com.stella.ruins.world.MobAbility;
import com.stella.ruins.world.RuinMobKind;
import com.stella.ruins.world.RuinMobs;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.wolf.Wolf;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * The four themed mobs of the proving grounds. Each is a vanilla type with a name and a look. The retiarius has a net
 * and the hound is always angry.
 */
public final class GroundsMobs {
	public static final String GLADIATOR = "gladiator";
	public static final String RETIARIUS = "retiarius";
	public static final String HOUND = "arena_hound";
	public static final String PIT_BEAST = "pit_beast";
	public static final Set<String> KIND_IDS = Set.of(GLADIATOR, RETIARIUS, HOUND, PIT_BEAST);

	public static final float GLADIATOR_SCALE = 1.05F;
	public static final double HOUND_HEALTH = 2.0;
	public static final double BEAST_HEALTH = 3.0;
	public static final int NET_TICKS = 40;
	public static final int NET_AMPLIFIER = 1;
	public static final double HOUND_SIGHT = 40.0;

	/** Pit Beast committed charge timing, geometry, and stun constants. */
	public static final String CHARGE_ATTACK_ID = "pit_beast_charge";
	public static final int CHARGE_TELEGRAPH_TICKS = 20;
	public static final int CHARGE_ACTIVE_TICKS = 20;
	public static final int CHARGE_NORMAL_RECOVERY_TICKS = 30;
	public static final int CHARGE_WALL_STUN_TICKS = 60;
	public static final double CHARGE_MIN_RANGE = 2.5;
	public static final double CHARGE_MAX_RANGE = 16.0;
	public static final double CHARGE_MAX_DISTANCE = 12.0;
	public static final double CHARGE_STEP_DISTANCE = 3.0;
	public static final double CHARGE_SUBSTEP = 0.4;
	public static final double CHARGE_LANE_HALF_WIDTH = 1.35;
	public static final float CHARGE_DAMAGE = 9.0F;
	public static final double CHARGE_KNOCKBACK = 1.2;

	private static final BossAttackCycle.AttackSpec CHARGE_SPEC = new BossAttackCycle.AttackSpec(
		CHARGE_ATTACK_ID,
		CHARGE_TELEGRAPH_TICKS,
		CHARGE_ACTIVE_TICKS,
		CHARGE_NORMAL_RECOVERY_TICKS,
		new BossAttackCycle.TelegraphCue(ParticleTypes.FLAME, SoundEvents.RAVAGER_ROAR, 1.4F, 0.85F, 1.5)
	);
	private static final BossAttackCycle CHARGE_CYCLE = new BossAttackCycle();
	private static final Map<UUID, ChargeState> CHARGE_STATES = new ConcurrentHashMap<>();

	static {
		BossAttackCycle.registerCleanupListener(CHARGE_STATES::remove);
	}

	/** Current Pit Beast charge cycle state for {@code mob}. */
	public static BossAttackCycle.State chargeState(final Mob mob) {
		return CHARGE_CYCLE.stateOf(mob);
	}

	public static final ResourceKey<LootTable> GLADIATOR_DROPS = table(GLADIATOR);
	public static final ResourceKey<LootTable> RETIARIUS_DROPS = table(RETIARIUS);
	public static final ResourceKey<LootTable> HOUND_DROPS = table(HOUND);
	public static final ResourceKey<LootTable> BEAST_DROPS = table(PIT_BEAST);

	private static RuinMobKind gladiator;
	private static RuinMobKind retiarius;
	private static RuinMobKind hound;
	private static RuinMobKind beast;

	private GroundsMobs() {
	}

	private static ResourceKey<LootTable> table(final String kind) {
		return ResourceKey.create(Registries.LOOT_TABLE, StellaRuins.id("entities/" + kind));
	}

	public static RuinMobKind gladiator() {
		return gladiator;
	}

	public static RuinMobKind retiarius() {
		return retiarius;
	}

	public static RuinMobKind hound() {
		return hound;
	}

	public static RuinMobKind beast() {
		return beast;
	}

	/** The kind of a given id, for the wave plan and the spawn markers. */
	public static RuinMobKind kind(final String id) {
		return switch (id) {
			case GLADIATOR -> gladiator;
			case RETIARIUS -> retiarius;
			case HOUND -> hound;
			case PIT_BEAST -> beast;
			default -> throw new IllegalArgumentException("not a proving grounds kind: " + id);
		};
	}

	/** True for a mob of one of the proving grounds' kinds. */
	public static boolean isGroundsMob(final Entity entity) {
		RuinMobKind kind = RuinMobs.kindOf(entity);
		return kind != null && KIND_IDS.contains(kind.id());
	}

	public static void register() {
		gladiator = RuinMobKind.builder(GLADIATOR)
			.base(EntityTypes.VINDICATOR)
			.scale(GLADIATOR_SCALE)
			.gear(EquipmentSlot.HEAD, () -> new ItemStack(Items.IRON_HELMET))
			.gear(EquipmentSlot.MAINHAND, () -> new ItemStack(Items.IRON_AXE))
			.drops(GLADIATOR_DROPS)
			.register();
		retiarius = RuinMobKind.builder(RETIARIUS)
			.base(EntityTypes.DROWNED)
			.gear(EquipmentSlot.HEAD, () -> new ItemStack(Items.GOLDEN_HELMET))
			.gear(EquipmentSlot.MAINHAND, () -> new ItemStack(Items.TRIDENT))
			.ability(new NetAbility())
			.drops(RETIARIUS_DROPS)
			.register();
		hound = RuinMobKind.builder(HOUND)
			.base(EntityTypes.WOLF)
			.health(HOUND_HEALTH)
			.ability(new HoundAbility())
			.hostile()
			.drops(HOUND_DROPS)
			.register();
		beast = RuinMobKind.builder(PIT_BEAST)
			.base(EntityTypes.RAVAGER)
			.health(BEAST_HEALTH)
			.ability(new PitBeastAbility())
			.drops(BEAST_DROPS)
			.boss(true)
			.register();
	}

	/** Current phase of a Pit Beast's charge cycle, including wall stun. */
	public enum ChargePhase {
		IDLE,
		TELEGRAPH,
		ACTIVE,
		RECOVERY,
		WALL_STUN
	}

	/** Current charge phase of {@code mob}. */
	public static ChargePhase pitBeastPhase(final Mob mob) {
		ChargeState state = CHARGE_STATES.get(mob.getUUID());
		if (state != null && state.isStunned(mob.tickCount)) {
			return ChargePhase.WALL_STUN;
		}
		return switch (CHARGE_CYCLE.stateOf(mob)) {
			case TELEGRAPH -> ChargePhase.TELEGRAPH;
			case ACTIVE -> ChargePhase.ACTIVE;
			case RECOVERY -> ChargePhase.RECOVERY;
			case IDLE -> ChargePhase.IDLE;
		};
	}

	/** True while {@code mob} is in wall stun and unable to charge or use special attacks. */
	public static boolean isPitBeastStunned(final Mob mob) {
		ChargeState state = CHARGE_STATES.get(mob.getUUID());
		return state != null && state.isStunned(mob.tickCount);
	}

	/** Locked unit horizontal charge direction of {@code mob}, or {@code null} when no charge is locked. */
	public static @Nullable Vec3 pitBeastLockedDirection(final Mob mob) {
		ChargeState state = CHARGE_STATES.get(mob.getUUID());
		return state == null ? null : state.direction;
	}

	/** Releases tracked Pit Beast charge and stun state for {@code mob}. */
	public static void clearPitBeastState(final Mob mob) {
		CHARGE_CYCLE.release(mob);
		CHARGE_STATES.remove(mob.getUUID());
	}

	/** Releases all tracked Pit Beast charge and stun states. */
	public static void clearAllPitBeastStates() {
		CHARGE_CYCLE.clear();
		CHARGE_STATES.clear();
	}

	private static final class ChargeState {
		@Nullable Vec3 origin;
		@Nullable Vec3 direction;
		double distanceTraveled;
		int stunEndTick = Integer.MIN_VALUE;
		final Set<UUID> hitTargets = new HashSet<>();

		boolean isStunned(final int nowTick) {
			return nowTick < stunEndTick;
		}

		void lockLane(final Vec3 start, final Vec3 unitDir) {
			this.origin = start;
			this.direction = unitDir;
			this.distanceTraveled = 0.0;
			this.hitTargets.clear();
		}

		void clearLane() {
			this.origin = null;
			this.direction = null;
			this.distanceTraveled = 0.0;
			this.hitTargets.clear();
		}
	}

	/**
	 * Pit Beast committed charge with lane telegraph, locked direction, solid-wall collision stop,
	 * extended visible wall stun, and normal recovery when no wall is struck.
	 */
	static final class PitBeastAbility implements MobAbility {
		@Override
		public void tick(final Mob mob, final ServerLevel level) {
			UUID id = mob.getUUID();
			if (!mob.isAlive() || mob.isRemoved()) {
				CHARGE_CYCLE.release(id);
				CHARGE_STATES.remove(id);
				return;
			}
			ChargeState state = CHARGE_STATES.get(id);
			if (state != null && state.isStunned(mob.tickCount)) {
				CHARGE_CYCLE.cancel(id);
				holdStill(mob);
				emitStunParticles(level, mob);
				return;
			}
			if (state != null && state.stunEndTick != Integer.MIN_VALUE && mob.tickCount >= state.stunEndTick) {
				state.stunEndTick = Integer.MIN_VALUE;
				state.clearLane();
			}

			BossAttackCycle.State cycleState = CHARGE_CYCLE.tick(mob, level);
			switch (cycleState) {
				case TELEGRAPH -> {
					holdStill(mob);
					if (state != null && state.origin != null && state.direction != null) {
						emitLaneTelegraph(level, state.origin, state.direction);
					}
				}
				case ACTIVE -> {
					if (state != null && state.origin != null && state.direction != null) {
						advanceCharge(mob, level, state);
					}
				}
				case RECOVERY -> {
					if (state != null) {
						state.clearLane();
					}
				}
				case IDLE -> {
					if (state != null) {
						state.clearLane();
					}
					tryBeginCharge(mob, level);
				}
			}
		}

		private static void tryBeginCharge(final Mob mob, final ServerLevel level) {
			if (!CHARGE_CYCLE.canStart(mob)) {
				return;
			}
			LivingEntity target = findChargeTarget(mob, level);
			if (target == null) {
				return;
			}
			Vec3 start = mob.position();
			Vec3 delta = new Vec3(target.getX() - start.x, 0.0, target.getZ() - start.z);
			double horizontalLen = delta.length();
			if (horizontalLen < CHARGE_MIN_RANGE || horizontalLen > CHARGE_MAX_RANGE) {
				return;
			}
			Vec3 lockedDir = delta.scale(1.0 / horizontalLen);
			ChargeState state = CHARGE_STATES.computeIfAbsent(mob.getUUID(), ignored -> new ChargeState());
			if (state.isStunned(mob.tickCount)) {
				return;
			}
			state.lockLane(start, lockedDir);
			Vec3 anchor = start.add(lockedDir.scale(Math.min(horizontalLen, CHARGE_MAX_DISTANCE)));
			boolean started = CHARGE_CYCLE.begin(mob, level, CHARGE_SPEC, anchor, (boss, srv, ignored) -> {
				srv.playSound(null, boss.blockPosition(), SoundEvents.RAVAGER_ATTACK, SoundSource.HOSTILE, 1.3F, 0.9F);
			});
			if (started) {
				holdStill(mob);
				emitLaneTelegraph(level, start, lockedDir);
			} else {
				state.clearLane();
			}
		}

		private static void advanceCharge(final Mob mob, final ServerLevel level, final ChargeState state) {
			Vec3 dir = state.direction;
			Vec3 origin = state.origin;
			if (dir == null || origin == null) {
				return;
			}
			mob.getNavigation().stop();
			double remainingBudget = Math.min(CHARGE_STEP_DISTANCE, CHARGE_MAX_DISTANCE - state.distanceTraveled);
			double moved = 0.0;
			while (moved < remainingBudget) {
				double step = Math.min(CHARGE_SUBSTEP, remainingBudget - moved);
				double stepX = dir.x * step;
				double stepZ = dir.z * step;
				AABB nextBox = mob.getBoundingBox().move(stepX, 0.0, stepZ);
				if (!level.noCollision(mob, nextBox)) {
					triggerWallStun(mob, level, state);
					return;
				}
				mob.setPos(mob.getX() + stepX, mob.getY(), mob.getZ() + stepZ);
				moved += step;
				state.distanceTraveled += step;
				strikeTargetsInLane(mob, level, state, origin, dir);
			}
			mob.setDeltaMovement(0.0, mob.getDeltaMovement().y, 0.0);
			level.sendParticles(ParticleTypes.CLOUD, mob.getX(), mob.getY() + 0.3, mob.getZ(), 3, 0.3, 0.1, 0.3, 0.02);
		}

		private static void strikeTargetsInLane(
			final Mob mob,
			final ServerLevel level,
			final ChargeState state,
			final Vec3 origin,
			final Vec3 dir
		) {
			AABB hitBox = mob.getBoundingBox().inflate(0.35, 0.25, 0.35);
			for (LivingEntity candidate : level.getEntitiesOfClass(LivingEntity.class, hitBox)) {
				if (candidate == mob || !candidate.isAlive() || isGroundsMob(candidate)) {
					continue;
				}
				if (candidate instanceof Player player && (player.isSpectator() || player.isCreative())) {
					continue;
				}
				if (!state.hitTargets.add(candidate.getUUID())) {
					continue;
				}
				if (!isInsideChargeLane(origin, dir, candidate.position())) {
					state.hitTargets.remove(candidate.getUUID());
					continue;
				}
				candidate.hurtServer(level, level.damageSources().mobAttack(mob), CHARGE_DAMAGE);
				candidate.push(dir.x * CHARGE_KNOCKBACK, 0.35, dir.z * CHARGE_KNOCKBACK);
			}
		}

		private static boolean isInsideChargeLane(final Vec3 origin, final Vec3 dir, final Vec3 pos) {
			double relX = pos.x - origin.x;
			double relZ = pos.z - origin.z;
			double along = relX * dir.x + relZ * dir.z;
			if (along < -0.5 || along > CHARGE_MAX_DISTANCE + 1.0) {
				return false;
			}
			double perp = Math.abs(relX * dir.z - relZ * dir.x);
			return perp <= CHARGE_LANE_HALF_WIDTH;
		}

		private static void triggerWallStun(final Mob mob, final ServerLevel level, final ChargeState state) {
			CHARGE_CYCLE.cancel(mob);
			state.clearLane();
			state.stunEndTick = mob.tickCount + CHARGE_WALL_STUN_TICKS;
			holdStill(mob);
			mob.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, CHARGE_WALL_STUN_TICKS, 10));
			mob.addEffect(new MobEffectInstance(MobEffects.GLOWING, CHARGE_WALL_STUN_TICKS, 0));
			level.playSound(null, mob.blockPosition(), SoundEvents.RAVAGER_STUNNED, SoundSource.HOSTILE, 1.5F, 0.85F);
			emitStunParticles(level, mob);
		}

		private static void holdStill(final Mob mob) {
			mob.getNavigation().stop();
			mob.setDeltaMovement(0.0, mob.getDeltaMovement().y, 0.0);
		}

		private static void emitLaneTelegraph(final ServerLevel level, final Vec3 origin, final Vec3 dir) {
			for (double d = 1.0; d <= CHARGE_MAX_DISTANCE; d += 1.5) {
				level.sendParticles(
					ParticleTypes.FLAME,
					origin.x + dir.x * d,
					origin.y + 0.15,
					origin.z + dir.z * d,
					2,
					0.12,
					0.04,
					0.12,
					0.0
				);
			}
		}

		private static void emitStunParticles(final ServerLevel level, final Mob mob) {
			level.sendParticles(
				ParticleTypes.CRIT,
				mob.getX(),
				mob.getY() + mob.getBbHeight() + 0.3,
				mob.getZ(),
				8,
				0.45,
				0.2,
				0.45,
				0.05
			);
		}

		private static @Nullable LivingEntity findChargeTarget(final Mob mob, final ServerLevel level) {
			LivingEntity current = mob.getTarget();
			if (current != null && current.isAlive() && !current.isRemoved()) {
				return current;
			}
			ServerPlayer nearest = null;
			double best = CHARGE_MAX_RANGE * CHARGE_MAX_RANGE;
			for (ServerPlayer player : level.players()) {
				if (player.isSpectator() || player.isCreative() || !player.isAlive()) {
					continue;
				}
				double d = player.distanceToSqr(mob);
				if (d <= best) {
					best = d;
					nearest = player;
				}
			}
			return nearest;
		}
	}

	/** A hit from the retiarius slows the player it hit, as a net would. */
	static final class NetAbility implements MobAbility {
		@Override
		public void onHurtTarget(final Mob mob, final LivingEntity target) {
			if (target instanceof Player player) {
				player.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, NET_TICKS, NET_AMPLIFIER));
			}
		}
	}

	/** An arena hound hunts the nearest player in sight range and never calms down. */
	static final class HoundAbility implements MobAbility {
		@Override
		public void tick(final Mob mob, final ServerLevel level) {
			if (!(mob instanceof Wolf wolf) || (wolf.getTarget() != null && wolf.getTarget().isAlive())) {
				return;
			}
			ServerPlayer nearest = null;
			double best = HOUND_SIGHT * HOUND_SIGHT;
			for (ServerPlayer player : level.players()) {
				double d = player.distanceToSqr(wolf);
				if (!player.isSpectator() && !player.isCreative() && player.isAlive() && d <= best) {
					best = d;
					nearest = player;
				}
			}
			if (nearest != null) {
				wolf.setTarget(nearest);
			}
		}
	}
}
