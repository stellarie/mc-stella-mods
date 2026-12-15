package com.stella.nether;

import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.monster.Blaze;
import net.minecraft.world.entity.projectile.hurtingprojectile.SmallFireball;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/**
 * The Sovereign's normal attack: an 18-tick wind-up followed by a burst of {@link #BURST_SIZE} blue fireballs,
 * {@link #SHOT_GAP_TICKS} apart, on the active {@link SovereignPhase} cadence. It replaces both vanilla's blaze
 * attack and the mobs mod's beat, and yields to specials, charges, and stagger.
 */
public final class SovereignBurst extends Goal {
	public static final int BURST_SIZE = 5;
	public static final int BURST_EVERY_TICKS = 5 * 20;
	public static final int SHOT_GAP_TICKS = 4;
	/** Server-side telegraph duration before the first projectile of every burst. */
	public static final int WINDUP_TICKS = 18;
	/** Ahead of the mobs mod's attack goal, which it replaces. */
	static final int PRIORITY = 2;

	/** The goal's own tick of every shot each Sovereign fired, by its identity; read by tests. */
	private static final Map<UUID, List<Integer>> SHOTS = new ConcurrentHashMap<>();
	/** The goal's own tick of every burst wind-up start, by Sovereign identity; read by tests. */
	private static final Map<UUID, List<Integer>> WINDUP_STARTS = new ConcurrentHashMap<>();
	/** Sovereigns currently winding up or firing a burst. */
	private static final Map<UUID, SovereignBurst> ACTIVE = new ConcurrentHashMap<>();

	private final Blaze blaze;
	private final SovereignPhase.Progression phase = new SovereignPhase.Progression();
	private int age;
	/** Ticks to the next burst; the first comes a second after it takes aim. */
	private int cooldown = 20;
	/** Remaining wind-up ticks before the first projectile of the current burst fires. */
	private int windup;
	/** Shots left in the burst being fired, and ticks to the next of them. */
	private int left;
	private int gap;

	private SovereignBurst(final Blaze blaze) {
		this.blaze = blaze;
		this.setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
	}

	/**
	 * Puts the burst in place of any other attack. Idempotent, and run from the server tick, never inside a
	 * goal selector's own tick, where removing a goal crashes the server.
	 */
	static void install(final Blaze blaze) {
		boolean has = blaze.getGoalSelector().getAvailableGoals().stream().anyMatch(wrapped -> wrapped.getGoal() instanceof SovereignBurst);
		boolean rival = blaze.getGoalSelector().getAvailableGoals().stream().anyMatch(wrapped -> rival(wrapped.getGoal()));
		if (has && !rival) {
			return;
		}
		blaze.getGoalSelector().removeAllGoals(SovereignBurst::rival);
		if (!has) {
			blaze.getGoalSelector().addGoal(PRIORITY, new SovereignBurst(blaze));
		}
	}

	private static boolean rival(final Goal goal) {
		return goal.getClass().getEnclosingClass() == Blaze.class || goal instanceof com.stella.mobs.behavior.BlazeAttackGoal;
	}

	public static List<Integer> shotsOf(final UUID sovereign) {
		return SHOTS.getOrDefault(sovereign, List.of());
	}

	public static List<Integer> windupStartsOf(final UUID sovereign) {
		return WINDUP_STARTS.getOrDefault(sovereign, List.of());
	}

	public static boolean windingUp(final Blaze blaze) {
		SovereignBurst burst = ACTIVE.get(blaze.getUUID());
		return burst != null && burst.windup > 0;
	}

	public static boolean active(final Blaze blaze) {
		SovereignBurst burst = ACTIVE.get(blaze.getUUID());
		return burst != null && (burst.windup > 0 || burst.left > 0);
	}

	/** Cancels any active burst wind-up or pending shots for the given Sovereign. */
	public static void cancel(final Blaze blaze) {
		SovereignBurst burst = ACTIVE.get(blaze.getUUID());
		if (burst != null) {
			burst.cancelPending();
		}
	}

	/** Clears recorded burst state and cancels any active burst on encounter cleanup. */
	static void forget(final UUID sovereign) {
		SovereignBurst burst = ACTIVE.remove(sovereign);
		if (burst != null) {
			burst.windup = 0;
			burst.left = 0;
			burst.gap = 0;
		}
		SHOTS.remove(sovereign);
		WINDUP_STARTS.remove(sovereign);
	}

	@Override
	public boolean canUse() {
		if (!this.blaze.isAlive() || this.blaze.isRemoved()) {
			return false;
		}
		LivingEntity target = this.blaze.getTarget();
		return target != null && target.isAlive() && this.blaze.canAttack(target);
	}

	@Override
	public void stop() {
		this.cancelPending();
		this.blaze.getNavigation().stop();
	}

	@Override
	public boolean requiresUpdateEveryTick() {
		return true;
	}

	@Override
	public void tick() {
		this.age++;
		if (!this.blaze.isAlive() || this.blaze.isRemoved()) {
			this.cancelPending();
			return;
		}
		this.phase.update(this.blaze);
		LivingEntity target = this.blaze.getTarget();
		if (target == null || !target.isAlive() || !this.blaze.canAttack(target)) {
			this.cancelPending();
			return;
		}
		// Exclusive attack ownership and stagger: yield immediately and cancel any pending burst.
		if (this.blocked()) {
			this.cancelPending();
			if (SovereignSpecials.shielded(this.blaze)) {
				this.blaze.getNavigation().stop();
			}
			return;
		}
		this.blaze.getLookControl().setLookAt(target, 10.0F, 10.0F);
		boolean sees = this.blaze.getSensing().hasLineOfSight(target);
		double range = this.blaze.getAttributeValue(Attributes.FOLLOW_RANGE);
		if (!sees || this.blaze.distanceToSqr(target) > range * range) {
			this.blaze.getNavigation().moveTo(target, 1.0);
		} else {
			this.blaze.getNavigation().stop();
		}
		// Bursts start a fixed beat apart, whatever the length of the wind-up or burst itself.
		if (this.cooldown > 0) {
			this.cooldown--;
		}
		if (this.windup > 0) {
			this.windup--;
			if (this.windup > 0) {
				if (this.windup % 3 == 0) {
					this.emitWindupParticles();
				}
				return;
			}
			if (this.blaze.level() instanceof ServerLevel level) {
				BossTelegraphPayload.sendShockwaveToNearby(level, this.blaze.getX(), this.blaze.getY(), this.blaze.getZ(), 3.5F, 12, 0xFFAA33);
				BossTelegraphPayload.sendPillarToNearby(level, this.blaze.getX(), this.blaze.getY(), this.blaze.getZ(), 1.6F, 6.0F, 14, 0xFFD266);
			}
			this.left = BURST_SIZE;
			this.fire(target);
			this.left--;
			this.gap = SHOT_GAP_TICKS;
			if (this.left <= 0) {
				ACTIVE.remove(this.blaze.getUUID(), this);
			}
			return;
		}
		if (this.left > 0) {
			if (--this.gap <= 0) {
				this.fire(target);
				this.left--;
				this.gap = SHOT_GAP_TICKS;
				if (this.left <= 0) {
					ACTIVE.remove(this.blaze.getUUID(), this);
				}
			}
			return;
		}
		SovereignPhase currentPhase = this.phase.current();
		if (!currentPhase.burstEnabled() || this.cooldown > 0 || !sees) {
			return;
		}
		this.cooldown = currentPhase.burstEveryTicks();
		this.windup = WINDUP_TICKS;
		ACTIVE.put(this.blaze.getUUID(), this);
		WINDUP_STARTS.computeIfAbsent(this.blaze.getUUID(), key -> new CopyOnWriteArrayList<>()).add(this.age);
		this.emitWindupStartCue();
	}

	private boolean blocked() {
		return SovereignSpecials.casting(this.blaze)
			|| SovereignCharge.running(this.blaze)
			|| SovereignSpecials.shielded(this.blaze);
	}

	private void cancelPending() {
		this.windup = 0;
		this.left = 0;
		this.gap = 0;
		ACTIVE.remove(this.blaze.getUUID(), this);
	}

	private void emitWindupStartCue() {
		if (!(this.blaze.level() instanceof ServerLevel level)) {
			return;
		}
		level.playSound(null, this.blaze.blockPosition(), SoundEvents.SOUL_ESCAPE.value(), SoundSource.HOSTILE, 2.0F, 1.2F);
		BossTelegraphPayload.sendCircleToNearby(level, this.blaze.getX(), this.blaze.getY(), this.blaze.getZ(), 2.5F, WINDUP_TICKS, 0xFFFFFF);
		this.emitWindupParticles();
	}

	private void emitWindupParticles() {
		if (!(this.blaze.level() instanceof ServerLevel level)) {
			return;
		}
		double y = this.blaze.getY(0.5);
		level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, this.blaze.getX(), y, this.blaze.getZ(), 8, 0.45, 0.45, 0.45, 0.02);
		level.sendParticles(ParticleTypes.SMOKE, this.blaze.getX(), y, this.blaze.getZ(), 5, 0.35, 0.35, 0.35, 0.02);
	}

	private void fire(final LivingEntity target) {
		if (!(this.blaze.level() instanceof ServerLevel level)) {
			return;
		}
		Vec3 aim = new Vec3(target.getX() - this.blaze.getX(), target.getY(0.5) - this.blaze.getY(0.5), target.getZ() - this.blaze.getZ());
		if (aim.lengthSqr() < 1.0E-4) {
			return;
		}
		Vec3 heading = aim.normalize();
		SmallFireball ball = new SmallFireball(level, this.blaze, heading);
		ball.setItem(new ItemStack(NetherItems.SOUL_FIRE_CHARGE));
		ball.setPos(this.blaze.getX() + heading.x * this.blaze.getBbWidth(), this.blaze.getY(0.5), this.blaze.getZ() + heading.z * this.blaze.getBbWidth());
		if (level.addFreshEntity(ball)) {
			SHOTS.computeIfAbsent(this.blaze.getUUID(), key -> new CopyOnWriteArrayList<>()).add(this.age);
			level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, ball.getX(), ball.getY(), ball.getZ(), 4, 0.1, 0.1, 0.1, 0.02);
		}
	}
}
