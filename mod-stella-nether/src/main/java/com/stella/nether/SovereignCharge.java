package com.stella.nether;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Blaze;
import net.minecraft.world.entity.projectile.hurtingprojectile.SmallFireball;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * The Sovereign's answer to a player keeping their distance: any player within {@link #RANGE} but farther than
 * {@link #MIN_DISTANCE} is marked along a locked lane for {@link #MARK_TICKS} ticks, then dashed along that
 * recorded lane at 8 blocks a second without redirecting. A hit triggers a nine-shot volley over three seconds;
 * a miss, obstruction, or exhausted lane triggers a {@link #STAGGER_TICKS}-tick vulnerable stagger.
 */
public final class SovereignCharge {
	public enum Phase {
		CHARGE,
		VOLLEY,
		DONE
	}

	public enum Stage {
		MARK,
		DASH,
		HIT_RECOVERY,
		MISS_STAGGER,
		DONE
	}

	public static final double RANGE = 96.0;
	/** A player nearer than this is close enough to fight; only one keeping away is charged. */
	public static final double MIN_DISTANCE = 20.0;
	/** Eight blocks a second. */
	public static final double SPEED = 8.0 / 20.0;
	public static final double STOP_DISTANCE = 10.0;
	/** Exact server ticks the locked lane is telegraphed before movement or damage begins. */
	public static final int MARK_TICKS = 30;
	/** Exact server ticks of vulnerable stagger after a miss, obstruction, or exhausted lane. */
	public static final int STAGGER_TICKS = 40;
	/** Spacing in blocks between server lane-telegraph particles. */
	public static final double LANE_PARTICLE_STEP = 1.0;
	/** Swept hitbox expansion for in-lane target impact checks. */
	public static final double HIT_INFLATE = 0.5;
	/** Impact damage dealt on a direct in-lane charge hit. */
	public static final float IMPACT_DAMAGE = 6.0F;
	/** A charge that has not reached its target by then gives up, so an unbreakable wall cannot hold it forever. */
	public static final int MAX_CHARGE_TICKS = 15 * 20;
	public static final int VOLLEY_SHOTS = 9;
	public static final int VOLLEY_TICKS = 3 * 20;
	/** Ticks after a charge ends before the Sovereign may charge again in Phase I. */
	public static final int COOLDOWN_TICKS = 10 * 20;

	/** One charge as made: its stage, locked lane, and what it did. */
	public static final class Charge {
		private final Blaze blaze;
		private final LivingEntity target;
		private final Vec3 start;
		private final Vec3 direction;
		private final Vec3 endpoint;
		private final double laneLength;
		private Stage stage = Stage.MARK;
		private Phase phase = Phase.CHARGE;
		private int age;
		private int markTicks;
		private int chargeTicks;
		private int staggerTicks;
		private double travelled;
		private boolean hitTarget;
		private boolean obstructed;
		private Vec3 staggerAnchor;
		private int volleyStartAge = -1;
		private final List<BlockPos> broken = new ArrayList<>();
		private final List<Integer> shotAges = new ArrayList<>();
		private final List<SmallFireball> shots = new ArrayList<>();

		Charge(final Blaze blaze, final LivingEntity target) {
			this.blaze = blaze;
			this.target = target;
			this.start = blaze.position();
			Vec3 delta = target.position().subtract(this.start);
			double distance = delta.length();
			double maxLength = SPEED * MAX_CHARGE_TICKS;
			if (distance < 1.0E-4) {
				this.direction = Vec3.ZERO;
				this.laneLength = 0.0;
				this.endpoint = this.start;
			} else {
				this.direction = delta.scale(1.0 / distance);
				this.laneLength = Math.min(distance, maxLength);
				this.endpoint = this.start.add(this.direction.scale(this.laneLength));
			}
			this.staggerAnchor = this.start;
		}

		public Phase phase() {
			return this.phase;
		}

		public Stage stage() {
			return this.stage;
		}

		public LivingEntity target() {
			return this.target;
		}

		public Vec3 start() {
			return this.start;
		}

		public Vec3 origin() {
			return this.start;
		}

		public Vec3 direction() {
			return this.direction;
		}

		public Vec3 endpoint() {
			return this.endpoint;
		}

		public int markTicks() {
			return this.markTicks;
		}

		public int chargeTicks() {
			return this.chargeTicks;
		}

		public int staggerTicks() {
			return this.staggerTicks;
		}

		public boolean hitTarget() {
			return this.hitTarget;
		}

		public boolean obstructed() {
			return this.obstructed;
		}

		public int volleyStartAge() {
			return this.volleyStartAge;
		}

		public List<BlockPos> broken() {
			return this.broken;
		}

		public List<Integer> shotAges() {
			return this.shotAges;
		}

		public List<SmallFireball> shots() {
			return this.shots;
		}
	}

	/** Each Sovereign's charging: the charge under way or last made, how many it has made, and its cooldown. */
	private static final class State {
		@Nullable Charge current;
		int made;
		int cooldown;
	}

	private static final Map<UUID, State> STATES = new ConcurrentHashMap<>();

	private SovereignCharge() {
	}

	private static State state(final Blaze blaze) {
		return STATES.computeIfAbsent(blaze.getUUID(), id -> new State());
	}

	public static @Nullable Charge of(final Blaze blaze) {
		State state = STATES.get(blaze.getUUID());
		return state == null ? null : state.current;
	}

	public static int madeBy(final Blaze blaze) {
		State state = STATES.get(blaze.getUUID());
		return state == null ? 0 : state.made;
	}

	/** Whether a charge holds the Sovereign: its attack and specials wait while it runs. */
	public static boolean running(final Blaze blaze) {
		Charge charge = of(blaze);
		return charge != null && charge.stage != Stage.DONE;
	}

	public static boolean charging(final Blaze blaze) {
		Charge charge = of(blaze);
		return charge != null && (charge.stage == Stage.MARK || charge.stage == Stage.DASH || charge.stage == Stage.MISS_STAGGER);
	}

	public static boolean marking(final Blaze blaze) {
		Charge charge = of(blaze);
		return charge != null && charge.stage == Stage.MARK;
	}

	public static boolean dashing(final Blaze blaze) {
		Charge charge = of(blaze);
		return charge != null && charge.stage == Stage.DASH;
	}

	public static boolean staggered(final Blaze blaze) {
		Charge charge = of(blaze);
		return charge != null && charge.stage == Stage.MISS_STAGGER;
	}

	/** Begins a charge at a target at once, whatever the distance or cooldown. */
	public static Charge start(final Blaze blaze, final LivingEntity target) {
		State state = state(blaze);
		Charge charge = new Charge(blaze, target);
		state.current = charge;
		state.made++;
		blaze.setTarget(target);
		blaze.setDeltaMovement(Vec3.ZERO);
		if (blaze.level() instanceof ServerLevel raid && charge.laneLength > 1.0E-4) {
			float halfWidth = (float) (blaze.getBbWidth() * 0.5 + HIT_INFLATE);
			float yawDeg = (float) Math.toDegrees(Math.atan2(charge.direction.x, charge.direction.z));
			BossTelegraphPayload.sendCorridorToNearby(
				raid, charge.start.x, charge.start.y, charge.start.z, halfWidth, (float) charge.laneLength, yawDeg, MARK_TICKS, 0xFFFFFF);
		}
		BehaviorLog.info("[NETHER] sovereign charge mark target={} distance={} made={}", target.getScoreboardName(), (int) blaze.distanceTo(target), state.made);
		return charge;
	}

	/** Test hook: the cooldown left, set to a value. */
	static void setCooldown(final Blaze blaze, final int ticks) {
		state(blaze).cooldown = ticks;
	}

	/** Runs the charge a tick, or watches for a player keeping away. Returns whether it holds the Sovereign. */
	static boolean tick(final ServerLevel raid, final Blaze blaze) {
		if (!blaze.isAlive() || blaze.isRemoved()) {
			forget(blaze.getUUID());
			return false;
		}
		State state = state(blaze);
		Charge charge = state.current;
		if (charge == null || charge.stage == Stage.DONE) {
			if (state.cooldown > 0) {
				state.cooldown--;
				return false;
			}
			if (!BlazeSovereign.phaseOf(blaze).chargeEnabled()) {
				return false;
			}
			if (SovereignSpecials.paused(blaze) || SovereignSpecials.casting(blaze) || SovereignSpecials.shielded(blaze)) {
				return false;
			}
			ServerPlayer away = keepingAway(raid, blaze);
			if (away == null) {
				return false;
			}
			charge = start(blaze, away);
		}
		if (!charge.target.isAlive() || charge.target.level() != raid) {
			end(state, charge);
			return false;
		}
		switch (charge.stage) {
			case MARK -> mark(raid, charge);
			case DASH -> dash(raid, charge);
			case HIT_RECOVERY -> volley(raid, state, charge);
			case MISS_STAGGER -> stagger(raid, state, charge);
			default -> {
			}
		}
		charge.age++;
		return charge.stage != Stage.DONE;
	}

	/** The nearest player within range but beyond fighting distance. */
	private static @Nullable ServerPlayer keepingAway(final ServerLevel raid, final Blaze blaze) {
		ServerPlayer nearest = null;
		double best = RANGE * RANGE;
		for (ServerPlayer player : raid.players()) {
			double distance = player.distanceToSqr(blaze);
			if (!player.isSpectator() && !player.isCreative() && player.isAlive() && distance <= best) {
				best = distance;
				nearest = player;
			}
		}
		return nearest != null && best > MIN_DISTANCE * MIN_DISTANCE ? nearest : null;
	}

	private static void mark(final ServerLevel raid, final Charge charge) {
		Blaze blaze = charge.blaze;
		blaze.setDeltaMovement(Vec3.ZERO);
		blaze.setPos(charge.start.x, charge.start.y, charge.start.z);
		if (charge.laneLength > 1.0E-4) {
			blaze.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES,
				charge.endpoint.add(0.0, blaze.getEyeHeight(), 0.0));
		}
		renderLane(raid, charge);
		charge.markTicks++;
		if (charge.markTicks >= MARK_TICKS) {
			charge.stage = Stage.DASH;
			charge.phase = Phase.CHARGE;
			float yawDeg = (float) Math.toDegrees(Math.atan2(charge.direction.x, charge.direction.z));
			BossTelegraphPayload.sendSlashToNearby(
				raid, blaze.getX(), blaze.getY() + blaze.getBbHeight() * 0.5, blaze.getZ(), 3.2F, 0.0F, yawDeg, 12, 0xFF8822);
			raid.playSound(null, blaze.blockPosition(), SoundEvents.BLAZE_AMBIENT, SoundSource.HOSTILE, 2.5F, 0.7F);
		}
	}

	private static void renderLane(final ServerLevel raid, final Charge charge) {
		double yOffset = charge.blaze.getBbHeight() * 0.5;
		double halfWidth = charge.blaze.getBbWidth() * 0.5 + HIT_INFLATE;
		Vec3 flat = new Vec3(charge.direction.x, 0.0, charge.direction.z);
		Vec3 side = flat.lengthSqr() > 1.0E-6
			? new Vec3(-flat.z, 0.0, flat.x).normalize().scale(halfWidth)
			: new Vec3(halfWidth, 0.0, 0.0);
		for (double d = 0.0; d <= charge.laneLength; d += LANE_PARTICLE_STEP) {
			Vec3 point = charge.start.add(charge.direction.scale(d));
			Vec3 left = point.add(side);
			Vec3 right = point.subtract(side);
			raid.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, left.x, left.y + yOffset, left.z, 1, 0.04, 0.06, 0.04, 0.0);
			raid.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, right.x, right.y + yOffset, right.z, 1, 0.04, 0.06, 0.04, 0.0);
		}
		raid.sendParticles(ParticleTypes.FLAME, charge.endpoint.x, charge.endpoint.y + yOffset, charge.endpoint.z, 6, 0.25, 0.4, 0.25, 0.02);
		raid.sendParticles(ParticleTypes.LAVA, charge.endpoint.x, charge.endpoint.y + yOffset, charge.endpoint.z, 2, 0.15, 0.2, 0.15, 0.0);
	}

	private static void dash(final ServerLevel raid, final Charge charge) {
		Blaze blaze = charge.blaze;
		LivingEntity target = charge.target;
		Vec3 fromPos = blaze.position();
		AABB startBox = blaze.getBoundingBox();

		double remaining = charge.laneLength - charge.travelled;
		if (remaining <= 1.0E-4 || charge.chargeTicks >= MAX_CHARGE_TICKS) {
			if (startBox.inflate(HIT_INFLATE).intersects(target.getBoundingBox())) {
				onHit(raid, charge);
			} else {
				enterStagger(raid, charge, "exhausted");
			}
			return;
		}

		double stepDist = Math.min(SPEED, remaining);
		Vec3 nextPos = charge.start.add(charge.direction.scale(charge.travelled + stepDist));
		AABB nextBox = startBox.move(nextPos.x - fromPos.x, nextPos.y - fromPos.y, nextPos.z - fromPos.z);
		if (hasUnbreakableObstruction(raid, nextBox)) {
			charge.obstructed = true;
			enterStagger(raid, charge, "obstructed");
			return;
		}

		blaze.setDeltaMovement(Vec3.ZERO);
		charge.broken.addAll(SovereignBody.moveThrough(raid, blaze, nextPos.x, nextPos.y, nextPos.z));
		charge.travelled += stepDist;
		charge.chargeTicks++;
		if (charge.laneLength > 1.0E-4) {
			blaze.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES,
				charge.endpoint.add(0.0, blaze.getEyeHeight(), 0.0));
		}
		raid.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, blaze.getX(), blaze.getY() + blaze.getBbHeight() * 0.5, blaze.getZ(), 12, 0.6, 1.0, 0.6, 0.02);

		AABB swept = startBox.minmax(blaze.getBoundingBox()).inflate(HIT_INFLATE);
		if (swept.intersects(target.getBoundingBox())) {
			onHit(raid, charge);
			return;
		}

		if (charge.laneLength - charge.travelled <= 1.0E-4 || charge.chargeTicks >= MAX_CHARGE_TICKS) {
			enterStagger(raid, charge, "missed");
		}
	}

	private static boolean hasUnbreakableObstruction(final ServerLevel raid, final AABB box) {
		return BlockPos.betweenClosedStream(box.deflate(1.0E-4)).anyMatch(at -> {
			BlockState blockState = raid.getBlockState(at);
			return !blockState.getCollisionShape(raid, at).isEmpty() && blockState.getDestroySpeed(raid, at) < 0.0F;
		});
	}

	private static void onHit(final ServerLevel raid, final Charge charge) {
		Blaze blaze = charge.blaze;
		charge.hitTarget = true;
		charge.stage = Stage.HIT_RECOVERY;
		charge.phase = Phase.VOLLEY;
		// The volley runs from the next tick, so it starts there.
		charge.volleyStartAge = charge.age + 1;
		blaze.setDeltaMovement(Vec3.ZERO);
		charge.target.hurtServer(raid, raid.damageSources().mobAttack(blaze), IMPACT_DAMAGE);
		float yawDeg = (float) Math.toDegrees(Math.atan2(charge.direction.x, charge.direction.z));
		BossTelegraphPayload.sendSlashToNearby(
			raid, blaze.getX(), blaze.getY() + blaze.getBbHeight() * 0.5, blaze.getZ(), 3.8F, 12.0F, yawDeg, 14, 0xFFAA33);
		raid.playSound(null, blaze.blockPosition(), SoundEvents.BLAZE_SHOOT, SoundSource.HOSTILE, 3.0F, 0.6F);
	}

	private static void enterStagger(final ServerLevel raid, final Charge charge, final String reason) {
		Blaze blaze = charge.blaze;
		charge.stage = Stage.MISS_STAGGER;
		charge.phase = Phase.VOLLEY;
		charge.staggerTicks = 0;
		charge.staggerAnchor = blaze.position();
		blaze.setDeltaMovement(Vec3.ZERO);
		raid.playSound(null, blaze.blockPosition(), SoundEvents.BLAZE_HURT, SoundSource.HOSTILE, 2.0F, 0.6F);
		BehaviorLog.info("[NETHER] sovereign charge stagger reason={} ticks={} broken={}", reason, charge.chargeTicks, charge.broken.size());
	}

	private static void stagger(final ServerLevel raid, final State state, final Charge charge) {
		Blaze blaze = charge.blaze;
		blaze.setDeltaMovement(Vec3.ZERO);
		blaze.setPos(charge.staggerAnchor.x, charge.staggerAnchor.y, charge.staggerAnchor.z);
		raid.sendParticles(ParticleTypes.LARGE_SMOKE, blaze.getX(), blaze.getY() + blaze.getBbHeight() * 0.5, blaze.getZ(), 4, 0.5, 0.6, 0.5, 0.01);
		charge.staggerTicks++;
		if (charge.staggerTicks >= STAGGER_TICKS) {
			end(state, charge);
			BehaviorLog.info("[NETHER] sovereign charge stagger_done staggerTicks={} broken={}", charge.staggerTicks, charge.broken.size());
		}
	}

	private static void volley(final ServerLevel raid, final State state, final Charge charge) {
		Blaze blaze = charge.blaze;
		int into = charge.age - charge.volleyStartAge;
		blaze.setDeltaMovement(Vec3.ZERO);
		blaze.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, charge.target.getEyePosition());
		// Nine shots spread evenly over the three seconds.
		while (charge.shotAges.size() < VOLLEY_SHOTS && charge.shotAges.size() * VOLLEY_TICKS / VOLLEY_SHOTS <= into) {
			shoot(raid, charge);
		}
		if (into + 1 >= VOLLEY_TICKS) {
			end(state, charge);
			BehaviorLog.info("[NETHER] sovereign charge done ticks={} broken={} shots={}", charge.chargeTicks, charge.broken.size(), charge.shotAges.size());
		}
	}

	private static void shoot(final ServerLevel raid, final Charge charge) {
		Blaze blaze = charge.blaze;
		Vec3 from = new Vec3(blaze.getX(), blaze.getY() + blaze.getBbHeight() * 0.5, blaze.getZ());
		Vec3 aim = charge.target.getBoundingBox().getCenter().subtract(from);
		charge.shotAges.add(charge.age);
		if (aim.lengthSqr() < 1.0E-4) {
			return;
		}
		Vec3 heading = aim.normalize();
		SmallFireball ball = new SmallFireball(raid, blaze, heading);
		ball.setItem(new ItemStack(NetherItems.SOUL_FIRE_CHARGE));
		ball.setPos(from.x + heading.x * blaze.getBbWidth(), from.y, from.z + heading.z * blaze.getBbWidth());
		if (raid.addFreshEntity(ball)) {
			charge.shots.add(ball);
		}
		raid.playSound(null, blaze.blockPosition(), SoundEvents.BLAZE_SHOOT, SoundSource.HOSTILE, 1.5F, 0.8F);
	}

	private static void end(final State state, final Charge charge) {
		charge.stage = Stage.DONE;
		charge.phase = Phase.DONE;
		state.cooldown = BlazeSovereign.phaseOf(charge.blaze).chargeCooldownTicks();
	}

	/** Forgets one Sovereign's charges. */
	static void forget(final UUID sovereign) {
		State removed = STATES.remove(sovereign);
		if (removed != null && removed.current != null) {
			removed.current.stage = Stage.DONE;
			removed.current.phase = Phase.DONE;
			removed.current = null;
		}
	}
}
