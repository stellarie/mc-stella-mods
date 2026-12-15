package com.stella.end;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.projectile.hurtingprojectile.DragonFireball;
import net.minecraft.world.entity.projectile.hurtingprojectile.SmallFireball;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * The dragon's four attacks: a swoop through a player, a breath barrage at the roof, a dive onto it, and an airdrop of
 * skeletons. The swoop and the dive begin with a wind-up in which the dragon hovers.
 */
final class DragonAttacks {
	static final double STRIKE_HALF = 5.0;
	private static final double STRIKE_BELOW = 2.0;
	private static final double STRIKE_ABOVE = 7.0;
	static final double RUN_UP = 14.0;
	static final double RUN_OUT = 26.0;
	private static final double CLIMB = 18.0;
	private static final int SWOOP_LIMIT = 160;
	private static final int DIVE_LIMIT = 100;
	private static final int DIVE_REST = 25;
	/** The dive lands no nearer the edge than this many blocks from the roof's middle, so its body stays over the deck. */
	private static final double DIVE_REACH = 10.0;
	private static final double BARRAGE_SCATTER = 7.0;
	/** The barrage lands no nearer the rim of the deck disc than this, so its fire stays inside the parapet. */
	private static final double BARRAGE_REACH = 19.0;
	private static final double SPIRAL_RADIUS = 9.0;
	private static final double SPIRAL_TURN = 0.35;
	private static final int SPIRAL_ARMS = 2;
	private static final int SPIRAL_RISE = 50;
	/** The dragon brakes from its cruise in this many ticks, and hangs still after. */
	private static final int BRAKE_TICKS = 20;
	private static final double SPIRAL_HEIGHT = 8.0;
	private static final double AIRDROP_REACH = 4.0;
	private static final int AIRDROP_LIMIT = 150;
	private static final int AIRDROP_REST = 30;
	private static final double SWOOP_LINE_STEP = 2.0;
	private static final int DIVE_RING_POINTS = 16;
	private static final double TELEGRAPH_GROUND_OFFSET = 1.15;
	private static final int TELEGRAPH_PULSE_TICKS = 4;

	private DragonAttacks() {
	}


	/** Picks and begins an attack at the nearest player on the roof. Does nothing when nobody stands there. */
	static void begin(final ServerLevel end, final EnderDragon dragon, final DragonState state, final long now) {
		ServerPlayer target = nearest(dragon, Rooftop.players(end));
		if (target == null) {
			return;
		}
		DragonState.Attack attack = state.forced != null ? state.forced : state.nextInCycle();
		state.forced = null;
		state.current = attack;
		state.attackStartedAt = now;
		state.pathIndex = 0;
		state.path.clear();
		state.attacks.add(new DragonState.AttackRecord(attack, now));
		state.nextShotAt = now;
		state.landedAt = EndState.NEVER;
		state.droppedAt = EndState.NEVER;
		state.impact = null;
		state.launchAt = EndState.NEVER;
		state.hold = null;
		state.clearCommittedTarget();
		switch (attack) {
			case SWOOP, DIVE -> {
				state.launchAt = now + DragonRules.WINDUP_TICKS;
				state.lockAt = state.launchAt - DragonRules.TARGET_LOCK_TICKS;
				state.windups.add(new DragonState.Windup(attack, now));
			}
			case BARRAGE -> state.shotsLeft = DragonRules.barrageShots(state.buffs);
			case AIRDROP -> state.path.add(Rooftop.hoverPoint());
		}
		BehaviorLog.info("[END] dragon attack={} at={} target={}", attack, now, target.getName().getString());
	}

	private static @Nullable ServerPlayer nearest(final EnderDragon dragon, final List<ServerPlayer> players) {
		ServerPlayer best = null;
		double bestDistance = Double.MAX_VALUE;
		for (ServerPlayer player : players) {
			double distance = player.distanceToSqr(dragon);
			if (distance < bestDistance) {
				best = player;
				bestDistance = distance;
			}
		}
		return best;
	}

	static boolean step(final ServerLevel end, final EnderDragon dragon, final DragonState state, final long now) {
		if (state.current == null) {
			state.clearCommittedTarget();
			return false;
		}
		double speed = DragonRules.speedMultiplier(state.buffs);
		if (state.launchAt != EndState.NEVER) {
			if (now < state.launchAt) {
				windUp(end, dragon, state, now, speed);
				return true;
			}
			if (!launch(end, dragon, state, now)) {
				finish(state, now);
				return false;
			}
		}
		boolean going = switch (state.current) {
			case SWOOP -> swoop(end, dragon, state, now, speed);
			case BARRAGE -> barrage(end, dragon, state, now, speed);
			case DIVE -> dive(end, dragon, state, now, speed);
			case AIRDROP -> airdrop(end, dragon, state, now, speed);
		};
		if (!going) {
			finish(state, now);
		}
		return going;
	}

	/** Ends the attack under way and starts the cruise that must pass before the next one. */
	private static void finish(final DragonState state, final long now) {
		state.attacks.get(state.attacks.size() - 1).endedAt = now;
		BehaviorLog.info("[END] dragon attack={} ends at={} nextAt={}", state.current, now, now + DragonRules.CRUISE_TICKS);
		state.current = null;
		state.path.clear();
		state.launchAt = EndState.NEVER;
		state.hold = null;
		state.clearCommittedTarget();
		state.nextAttackAt = now + DragonRules.CRUISE_TICKS;
	}

	/** Cancels any attack or wind-up in progress and clears its committed lock state. */
	static void cancel(final DragonState state) {
		state.current = null;
		state.path.clear();
		state.launchAt = EndState.NEVER;
		state.hold = null;
		state.clearCommittedTarget();
	}


	/** The dragon hangs where it is and winds a spiral of End particles round itself until the attack starts. */
	private static void windUp(final ServerLevel end, final EnderDragon dragon, final DragonState state, final long now, final double speed) {
		DragonState.Windup windup = state.windups.get(state.windups.size() - 1);
		long age = now - windup.startedAt;
		if (age < BRAKE_TICKS) {
			DragonFlight.arrive(dragon, state, dragon.position(), DragonFlight.CRUISE * speed);
		} else {
			// The game's own hover phase keeps pulling it a little toward its first hover point.
			// So the controller holds it where the braking left it.
			if (state.hold == null) {
				state.hold = dragon.position();
			}
			dragon.setPos(state.hold);
			state.velocity = Vec3.ZERO;
			dragon.setDeltaMovement(Vec3.ZERO);
		}
		Vec3 centre = dragon.position();
		int reached = 0;
		for (int arm = 0; arm < SPIRAL_ARMS; arm++) {
			double angle = age * SPIRAL_TURN + Math.PI * 2.0 * arm / SPIRAL_ARMS;
			double tighten = 1.0 - 0.5 * Math.min(1.0, (double) age / DragonRules.WINDUP_TICKS);
			double rise = (age % SPIRAL_RISE) / (double) SPIRAL_RISE * SPIRAL_HEIGHT;
			double x = centre.x + Math.cos(angle) * SPIRAL_RADIUS * tighten;
			double y = centre.y - 2.0 + rise;
			double z = centre.z + Math.sin(angle) * SPIRAL_RADIUS * tighten;
			reached += end.sendParticles(ParticleTypes.PORTAL, true, true, x, y, z, 6, 0.3, 0.3, 0.3, 0.05);
			reached += end.sendParticles(ParticleTypes.END_ROD, true, true, x, y, z, 1, 0.1, 0.1, 0.1, 0.0);
		}
		windup.bursts++;
		windup.sent += reached;
		if (state.lockAt != EndState.NEVER && now >= state.lockAt) {
			if (state.committedTarget == null) {
				lockTarget(end, dragon, state, windup, now);
			} else if ((now - windup.lockedAt) % TELEGRAPH_PULSE_TICKS == 0) {
				emitCueParticles(end, state.current, state.committedTarget, state.committedDirection, windup, false);
			}
		}
	}

	/** Snapshots the target destination for a swoop or dive and emits its server-side sound and ground cue. */
	private static boolean lockTarget(final ServerLevel end, final EnderDragon dragon, final DragonState state, final DragonState.Windup windup, final long now) {
		ServerPlayer target = nearest(dragon, Rooftop.players(end));
		if (target == null) {
			return false;
		}
		if (state.current == DragonState.Attack.SWOOP) {
			Vec3 aim = new Vec3(target.getX(), Math.max(target.getY() + 1.0, Rooftop.DECK_Y + 2.0), target.getZ());
			Vec3 run = new Vec3(aim.x - dragon.getX(), 0.0, aim.z - dragon.getZ());
			run = run.lengthSqr() < 1.0E-6 ? new Vec3(1.0, 0.0, 0.0) : run.normalize();
			state.committedTarget = aim;
			state.committedDirection = run;
		} else {
			state.committedTarget = onDisc(target.getX(), target.getZ(), DIVE_REACH);
			state.committedDirection = null;
		}
		windup.lockedAt = now;
		windup.committedTarget = state.committedTarget;
		windup.committedDirection = state.committedDirection;
		windup.cueEmittedAt = now;
		SoundEvent sound = state.current == DragonState.Attack.SWOOP ? DragonRules.SWOOP_TELEGRAPH_SOUND : DragonRules.DIVE_TELEGRAPH_SOUND;
		float pitch = state.current == DragonState.Attack.SWOOP ? 1.25F : 0.75F;
		end.playSound(null, state.committedTarget.x, state.committedTarget.y, state.committedTarget.z, sound, SoundSource.HOSTILE, 2.0F, pitch);
		windup.telegraphSound = sound.location();
		int telegraphTicks = (int) Math.max(1L, state.launchAt - now);
		double groundY = Rooftop.DECK_Y + 1.0;
		if (state.current == DragonState.Attack.SWOOP) {
			Vec3 run = state.committedDirection != null ? state.committedDirection : new Vec3(1.0, 0.0, 0.0);
			Vec3 start = state.committedTarget.subtract(run.scale(RUN_UP));
			float yawDeg = (float) Math.toDegrees(Math.atan2(run.x, run.z));
			BossTelegraphPayload.sendCorridorToNearby(
				end, start.x, groundY, start.z, (float) STRIKE_HALF, (float) (RUN_UP + RUN_OUT), yawDeg, telegraphTicks, 0xFFFFFF);
		} else {
			BossTelegraphPayload.sendCircleToNearby(
				end, state.committedTarget.x, groundY, state.committedTarget.z, (float) DragonRules.DIVE_RADIUS, telegraphTicks, 0xFFFFFF);
		}
		emitCueParticles(end, state.current, state.committedTarget, state.committedDirection, windup, true);
		BehaviorLog.info("[END] dragon {} locked target at={} dest={} sound={}", state.current, now, state.committedTarget, windup.telegraphSound);
		return true;
	}

	private static void emitCueParticles(final ServerLevel end, final DragonState.@Nullable Attack attack, final Vec3 committed,
			final @Nullable Vec3 direction, final DragonState.Windup windup, final boolean recordPoints) {
		double y = Rooftop.DECK_Y + TELEGRAPH_GROUND_OFFSET;
		int reached = 0;
		if (attack == DragonState.Attack.SWOOP) {
			Vec3 run = direction != null ? direction : new Vec3(1.0, 0.0, 0.0);
			Vec3 perp = new Vec3(-run.z, 0.0, run.x);
			double[] offsets = new double[]{-STRIKE_HALF, 0.0, STRIKE_HALF};
			for (double d = -RUN_UP; d <= RUN_OUT + 1.0E-6; d += SWOOP_LINE_STEP) {
				double cx = committed.x + run.x * d;
				double cz = committed.z + run.z * d;
				for (double offset : offsets) {
					double x = cx + perp.x * offset;
					double z = cz + perp.z * offset;
					if (recordPoints) {
						windup.cuePoints.add(new Vec3(x, y, z));
					}
					reached += end.sendParticles(ParticleTypes.FLAME, true, true, x, y, z, 2, 0.1, 0.05, 0.1, 0.01);
					reached += end.sendParticles(ParticleTypes.END_ROD, true, true, x, y, z, 1, 0.05, 0.05, 0.05, 0.0);
				}
			}
		} else {
			for (int i = 0; i < DIVE_RING_POINTS; i++) {
				double angle = Math.PI * 2.0 * i / DIVE_RING_POINTS;
				double x = committed.x + Math.cos(angle) * DragonRules.DIVE_RADIUS;
				double z = committed.z + Math.sin(angle) * DragonRules.DIVE_RADIUS;
				if (recordPoints) {
					windup.cuePoints.add(new Vec3(x, y, z));
				}
				reached += end.sendParticles(ParticleTypes.PORTAL, true, true, x, y, z, 4, 0.15, 0.1, 0.15, 0.02);
				reached += end.sendParticles(ParticleTypes.FLAME, true, true, x, y, z, 1, 0.05, 0.05, 0.05, 0.0);
			}
		}
		windup.cueBursts++;
		windup.cueSent += reached;
	}

	/** Starts the swoop or the dive the wind-up led to, using its committed target. False, and nothing started, when no target was locked or stands on the roof. */
	private static boolean launch(final ServerLevel end, final EnderDragon dragon, final DragonState state, final long now) {
		state.launchAt = EndState.NEVER;
		state.hold = null;
		DragonState.Windup windup = state.windups.get(state.windups.size() - 1);
		if (state.committedTarget == null && !lockTarget(end, dragon, state, windup, now)) {
			return false;
		}
		Vec3 committed = state.committedTarget;
		Vec3 direction = state.committedDirection != null ? state.committedDirection : new Vec3(1.0, 0.0, 0.0);
		windup.launchedAt = now;
		state.attackStartedAt = now;
		state.pathIndex = 0;
		state.path.clear();
		state.nextShotAt = now;
		switch (state.current) {
			case SWOOP -> {
				beginSwoop(state, committed, direction, now);
				float yawDeg = (float) Math.toDegrees(Math.atan2(direction.x, direction.z));
				BossTelegraphPayload.sendSlashToNearby(
					end, committed.x, committed.y, committed.z, (float) (STRIKE_HALF * 1.4), 18.0F, yawDeg, 18, 0xB048FF);
			}
			case DIVE -> beginDive(state, committed);
			default -> {
			}
		}
		BehaviorLog.info("[END] dragon {} starts after its wind-up at={} dest={}", state.current, now, committed);
		return true;
	}

	private static void beginSwoop(final DragonState state, final Vec3 aim, final Vec3 run, final long now) {
		state.path.add(new Vec3(aim.x - run.x * RUN_UP, aim.y + 2.0, aim.z - run.z * RUN_UP));
		state.path.add(aim);
		state.path.add(new Vec3(aim.x + run.x * RUN_OUT, aim.y, aim.z + run.z * RUN_OUT));
		state.path.add(new Vec3(aim.x + run.x * (RUN_OUT + 12.0), aim.y + CLIMB, aim.z + run.z * (RUN_OUT + 12.0)));
		state.struck = new ArrayList<>();
		state.swoops.add(new DragonState.Swoop(now, state.struck, new ArrayList<>(), DragonRules.swoopSlownessAmplifier(state.buffs)));
	}

	private static boolean swoop(final ServerLevel end, final EnderDragon dragon, final DragonState state, final long now, final double speed) {
		if (state.pathIndex >= state.path.size() || now - state.attackStartedAt > SWOOP_LIMIT) {
			return false;
		}
		Vec3 waypoint = state.path.get(state.pathIndex);
		DragonFlight.rush(dragon, state, waypoint, DragonFlight.RUSH * speed);
		if (dragon.position().distanceTo(waypoint) < DragonFlight.RUSH * speed * 1.2) {
			state.pathIndex++;
		}
		strike(end, dragon, state);
		return true;
	}

	private static void strike(final ServerLevel end, final EnderDragon dragon, final DragonState state) {
		DragonState.Swoop swoop = state.swoops.get(state.swoops.size() - 1);
		Vec3 at = dragon.position();
		AABB body = new AABB(at.x - STRIKE_HALF, at.y - STRIKE_BELOW, at.z - STRIKE_HALF, at.x + STRIKE_HALF, at.y + STRIKE_ABOVE, at.z + STRIKE_HALF);
		for (LivingEntity victim : end.getEntitiesOfClass(LivingEntity.class, body, entity -> fair(entity) && !swoop.struck().contains(entity.getUUID()))) {
			float blow = DragonRules.SWOOP_DAMAGE * DragonRules.damageMultiplier(state.buffs);
			victim.hurtServer(end, end.damageSources().mobAttack(dragon), blow);
			swoop.blows().add(blow);
			victim.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, DragonRules.SWOOP_SLOW_TICKS, swoop.slownessAmplifier()), dragon);
			swoop.struck().add(victim.getUUID());
		}
	}

	/** Whether the dragon's attacks touch a creature: not its own side, and not a player the game keeps out of fights. */
	static boolean fair(final LivingEntity entity) {
		if (!entity.isAlive() || entity.entityTags().contains(EndDragons.SIDE_TAG) || entity instanceof EnderDragon) {
			return false;
		}
		return !(entity instanceof ServerPlayer player) || !(player.isSpectator() || player.isCreative());
	}


	private static boolean barrage(final ServerLevel end, final EnderDragon dragon, final DragonState state, final long now, final double speed) {
		DragonFlight.arrive(dragon, state, dragon.position(), DragonFlight.CRUISE * speed);
		if (state.shotsLeft <= 0) {
			return false;
		}
		if (now >= state.nextShotAt) {
			Vec3 mouth = dragon.head.position();
			Vec3 point = roofPoint(end);
			DragonFireball fireball = new DragonFireball(end, dragon, point.subtract(mouth).normalize());
			fireball.setPos(mouth);
			if (end.addFreshEntity(fireball)) {
				state.shots.add(new DragonState.Shot(fireball.getUUID(), now));
			}
			state.shotsLeft--;
			state.nextShotAt = now + DragonRules.BARRAGE_GAP;
		}
		return true;
	}

	/** A point on the deck disc near a player on the roof, or anywhere on the disc when nobody stands there. */
	private static Vec3 roofPoint(final ServerLevel end) {
		List<ServerPlayer> players = Rooftop.players(end);
		double x;
		double z;
		if (players.isEmpty()) {
			double angle = end.getRandom().nextDouble() * Math.PI * 2.0;
			double reach = BARRAGE_REACH * Math.sqrt(end.getRandom().nextDouble());
			x = Math.cos(angle) * reach;
			z = Math.sin(angle) * reach;
		} else {
			ServerPlayer near = players.get(end.getRandom().nextInt(players.size()));
			x = near.getX() + end.getRandom().triangle(0.0, BARRAGE_SCATTER);
			z = near.getZ() + end.getRandom().triangle(0.0, BARRAGE_SCATTER);
		}
		return onDisc(x, z, BARRAGE_REACH);
	}

	/** A deck point pulled in along its line to the middle until it lies within {@code reach} of it. */
	private static Vec3 onDisc(final double x, final double z, final double reach) {
		double distance = Math.hypot(x, z);
		double pull = distance > reach ? reach / distance : 1.0;
		return new Vec3(x * pull, Rooftop.DECK_Y + 1.0, z * pull);
	}


	private static void beginDive(final DragonState state, final Vec3 ground) {
		state.path.add(ground);
	}

	/** The dragon flies over the middle of the roof, lets go of its mobs there, and hangs a moment. */
	private static boolean airdrop(final ServerLevel end, final EnderDragon dragon, final DragonState state, final long now, final double speed) {
		if (state.droppedAt != EndState.NEVER) {
			DragonFlight.arrive(dragon, state, dragon.position(), DragonFlight.CRUISE * speed);
			return now - state.droppedAt < AIRDROP_REST;
		}
		Vec3 over = state.path.get(0);
		DragonFlight.arrive(dragon, state, over, DragonFlight.CRUISE * speed);
		if (Math.hypot(dragon.getX() - over.x, dragon.getZ() - over.z) < AIRDROP_REACH || now - state.attackStartedAt > AIRDROP_LIMIT) {
			state.droppedAt = now;
			DragonAirdrop.drop(end, dragon, state, now);
		}
		return true;
	}

	private static boolean dive(final ServerLevel end, final EnderDragon dragon, final DragonState state, final long now, final double speed) {
		if (state.landedAt != EndState.NEVER) {
			DragonFlight.arrive(dragon, state, state.impact, DragonFlight.CRUISE * speed);
			return now - state.landedAt < DIVE_REST;
		}
		Vec3 ground = state.path.get(0);
		DragonFlight.rush(dragon, state, ground, DragonFlight.RUSH * speed);
		boolean arrived = dragon.position().distanceTo(ground) < 3.0 || dragon.getY() <= Rooftop.DECK_Y + 2.5 || now - state.attackStartedAt > DIVE_LIMIT;
		if (arrived) {
			land(end, dragon, state, now, ground);
		}
		return true;
	}

	/** The push a dive gives a creature: sideways away from the impact, and never up faster than the cap. */
	private static Vec3 shove(final LivingEntity entity, final Vec3 impact) {
		double dx = entity.getX() - impact.x;
		double dz = entity.getZ() - impact.z;
		double reach = Math.hypot(dx, dz);
		// Right under the dragon there is no side to push to.
		double ux = reach < 1.0E-3 ? 1.0 : dx / reach;
		double uz = reach < 1.0E-3 ? 0.0 : dz / reach;
		return new Vec3(ux * DragonRules.DIVE_KNOCKBACK, Math.min(entity.getDeltaMovement().y, DragonRules.DIVE_UP_CAP), uz * DragonRules.DIVE_KNOCKBACK);
	}

	/** The dragon hits the roof: everything within eight blocks is shoved away, and with the crystal fire flies out. */
	private static void land(final ServerLevel end, final EnderDragon dragon, final DragonState state, final long now, final Vec3 ground) {
		state.landedAt = now;
		state.impact = dragon.position();
		state.velocity = Vec3.ZERO;
		Vec3 impact = state.impact;
		AABB reach = new AABB(impact.x - DragonRules.DIVE_RADIUS, impact.y - DragonRules.DIVE_RADIUS, impact.z - DragonRules.DIVE_RADIUS,
			impact.x + DragonRules.DIVE_RADIUS, impact.y + DragonRules.DIVE_RADIUS, impact.z + DragonRules.DIVE_RADIUS);
		Map<UUID, Vec3> pushed = new LinkedHashMap<>();
		for (LivingEntity entity : end.getEntitiesOfClass(LivingEntity.class, reach, DragonAttacks::fair)) {
			if (Math.hypot(entity.getX() - impact.x, entity.getZ() - impact.z) <= DragonRules.DIVE_RADIUS) {
				Vec3 given = shove(entity, impact);
				entity.setDeltaMovement(given);
				entity.needsSync = true;
				pushed.put(entity.getUUID(), given);
			}
		}
		List<UUID> charges = new ArrayList<>();
		if (DragonRules.divesThrowFire(state.buffs)) {
			for (int i = 0; i < DragonRules.DIVE_CHARGES; i++) {
				double angle = Math.PI * 2.0 * i / DragonRules.DIVE_CHARGES;
				SmallFireball charge = new SmallFireball(end, dragon, new Vec3(Math.cos(angle), 0.15, Math.sin(angle)));
				charge.setPos(impact.x, impact.y + 1.5, impact.z);
				if (end.addFreshEntity(charge)) {
					charges.add(charge.getUUID());
				}
			}
		}
		state.dives.add(new DragonState.Dive(now, impact, pushed, charges));
		float diveSummonBase = DragonRules.SWOOP_DAMAGE * DragonRules.damageMultiplier(state.buffs);
		DamageRules.applyAntiSummonAoE(end, dragon, impact, DragonRules.DIVE_RADIUS, diveSummonBase, 1.2);
		BossTelegraphPayload.sendShockwaveToNearby(end, impact.x, Rooftop.DECK_Y + 1.0, impact.z, (float) DragonRules.DIVE_RADIUS, 20, 0x9933FF);
		BehaviorLog.info("[END] dragon dive landed at={} pushed={} charges={}", impact, pushed.size(), charges.size());
	}
}
