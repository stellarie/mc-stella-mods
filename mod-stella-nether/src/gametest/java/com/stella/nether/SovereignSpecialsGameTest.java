package com.stella.nether;

import java.util.HashSet;
import java.util.Set;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Blaze;
import net.minecraft.world.entity.projectile.hurtingprojectile.SmallFireball;
import net.minecraft.world.phys.Vec3;

/** The Sovereign's five specials, each judged by what its cast recorded it produced. */
public class SovereignSpecialsGameTest {
	record Scene(ServerPlayer player, ServerLevel raid, Blaze sovereign, Vec3 floor) {
	}

	static Scene scene(final GameTestHelper helper, final int arenaHeight) {
		ServerPlayer player = BlazeSovereignGameTest.enter(helper);
		MinecraftServer server = helper.getLevel().getServer();
		ServerLevel raid = (ServerLevel) player.level();
		Vec3 floor = BlazeSovereignGameTest.arena(raid, server, arenaHeight);
		Blaze sovereign = BlazeSovereign.rise(raid, floor);
		SovereignSpecials.pause(sovereign);
		// Its own hunting would carry it off while a test waits; the specials run from the server tick, not its AI.
		sovereign.setNoAi(true);
		return new Scene(player, raid, sovereign, floor);
	}

	/**
	 * A creature standing still in the arena, able to be hurt. A test player moved into another dimension is
	 * never ticked, and the level's position index can keep it in the wrong section, so an area query misses it
	 * (seen once in ten runs: a wave's query found no one at radius 8 with the player alive and visible at 8).
	 * A zombie added where it stands is indexed where it stands; it opts out of the mobs mod's spawn rolls.
	 */
	static Zombie standIn(final GameTestHelper helper, final Scene scene, final Vec3 at) {
		net.minecraft.core.BlockPos spot = net.minecraft.core.BlockPos.containing(at);
		BlazeSovereignGameTest.hold(scene.raid(), spot);
		// A spot outside the arena is dug out, or the zombie stands in rock and suffocates.
		scene.raid().setBlock(spot.below(), net.minecraft.world.level.block.Blocks.OBSIDIAN.defaultBlockState(), net.minecraft.world.level.block.Block.UPDATE_CLIENTS);
		for (int up = 0; up < 3; up++) {
			scene.raid().setBlock(spot.above(up), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), net.minecraft.world.level.block.Block.UPDATE_CLIENTS);
		}
		Zombie zombie = EntityTypes.ZOMBIE.create(scene.raid(), EntitySpawnReason.MOB_SUMMONED);
		zombie.addTag(com.stella.mobs.StellaMobs.NO_SPAWN_ROLL_TAG);
		zombie.snapTo(at.x, at.y, at.z, 0.0F, 0.0F);
		zombie.setNoAi(true);
		zombie.setPersistenceRequired();
		scene.raid().addFreshEntity(zombie);
		return zombie;
	}

	/**
	 * Whether the level's own lookup sees the Sovereign and these entities, so an area's query finds them. A
	 * chunk's entities can be loaded before they are visible; only the lookup says they can be found.
	 */
	static boolean ready(final Scene scene, final Entity... entities) {
		boolean seen = visible(scene, scene.sovereign());
		for (Entity entity : entities) {
			seen &= visible(scene, entity);
		}
		return seen;
	}

	private static boolean visible(final Scene scene, final Entity entity) {
		// Generation runs off the tick and the test clock can outrun it, so the chunks are loaded here, at once.
		BlazeSovereignGameTest.hold(scene.raid(), entity.blockPosition());
		boolean seen = scene.raid().getEntity(entity.getUUID()) == entity;
		if (!seen) {
			// A server catching up runs its ticks back to back, faster than chunk work finishes on other
			// threads; waiting a moment of real time per tick lets that work land before the budget runs out.
			try {
				Thread.sleep(WAIT_MILLIS_PER_TICK);
			} catch (InterruptedException interrupted) {
				Thread.currentThread().interrupt();
			}
		}
		return seen;
	}

	static final long WAIT_MILLIS_PER_TICK = 20L;

	static boolean stunned(final LivingEntity entity) {
		MobEffectInstance slow = entity.getEffect(MobEffects.SLOWNESS);
		return slow != null && slow.getAmplifier() >= SovereignSpecials.STUN_SLOWNESS;
	}

	static void end(final GameTestHelper helper, final Scene scene, final Entity... others) {
		scene.sovereign().discard();
		for (Entity other : others) {
			other.discard();
		}
		NetherTestSupport.leave(helper, scene.player());
	}

	@GameTest(environment = "mod-stella-nether-test:sp_spiral", maxTicks = 300)
	public void theFlameSpiralSpraysFireballsAllAroundForFiveSeconds(final GameTestHelper helper) {
		Scene scene = scene(helper, 10);
		SovereignSpecials.Cast cast = SovereignSpecials.cast(scene.sovereign(), SovereignSpecials.Special.FLAME_SPIRAL, scene.player());
		helper.runAfterDelay(SovereignSpecials.SPIRAL_TICKS + 40, () -> {
			int expected = (SovereignSpecials.SPIRAL_TICKS / SovereignSpecials.SPIRAL_EVERY) * SovereignSpecials.SPIRAL_PER_VOLLEY;
			Set<Integer> octants = new HashSet<>();
			int fireballs = 0;
			for (Entity spawned : cast.spawned()) {
				if (spawned instanceof SmallFireball) {
					fireballs++;
				}
			}
			for (Vec3 heading : cast.headings()) {
				octants.add((int) Math.floor((Math.atan2(heading.z, heading.x) + Math.PI) / (Math.PI / 4)) % 8);
			}
			NetherTestSupport.result("flameSpiral", "fireballs=" + fireballs + " expected=" + expected + " octants=" + octants.size() + " lastAt=" + cast.lastActionAge());
			end(helper, scene);
			helper.assertTrue(fireballs == expected && octants.size() == 8 && cast.lastActionAge() < SovereignSpecials.SPIRAL_TICKS,
				"the spiral fired " + fireballs + " of " + expected + " over " + octants.size() + " octants, last at age " + cast.lastActionAge());
			helper.succeed();
		});
	}

	@GameTest(environment = "mod-stella-nether-test:sp_dive", maxTicks = 1200)
	public void theDiveBurnsAndBlastsWhatStandsInTheAreaAndSparesWhatDoesNot(final GameTestHelper helper) {
		Scene scene = scene(helper, 16);
		Zombie struck = standIn(helper, scene, scene.floor().add(4.0, 0.0, 0.0));
		Zombie spared = standIn(helper, scene, scene.floor().add(4.0 + SovereignSpecials.DIVE_HALF_WIDTH + 3.0, 0.0, 0.0));
		SovereignSpecials.Cast[] cast = new SovereignSpecials.Cast[1];
		float[] before = new float[1];
		helper.startSequence()
			.thenWaitUntil(() -> helper.assertTrue(ready(scene, struck, spared), "the arena's entities are not loaded"))
			.thenExecute(() -> {
				before[0] = struck.getHealth();
				cast[0] = SovereignSpecials.cast(scene.sovereign(), SovereignSpecials.Special.DIVE, struck);
			})
			.thenWaitUntil(() -> helper.assertTrue(cast[0].done(), "the dive has not landed"))
			.thenExecute(() -> {
			SovereignSpecials.Cast done = cast[0];
			boolean hit = done.hits().contains(struck.getUUID());
			boolean spare = !done.hits().contains(spared.getUUID());
			float lost = before[0] - struck.getHealth();
			boolean burning = struck.getRemainingFireTicks() > 0;
			NetherTestSupport.result("dive", "hit=" + hit + " spared=" + spare + " lost=" + lost + " burning=" + burning);
			helper.assertTrue(hit && spare && lost > 0.0F && burning,
				"dive hit=" + hit + " spared=" + spare + " lost=" + lost + " burning=" + burning);
			end(helper, scene, struck, spared);
			})
			.thenSucceed();
	}

	@GameTest(environment = "mod-stella-nether-test:sp_brood", maxTicks = 100)
	public void theBroodCallsFiveOrdinaryBlazes(final GameTestHelper helper) {
		Scene scene = scene(helper, 10);
		SovereignSpecials.Cast cast = SovereignSpecials.cast(scene.sovereign(), SovereignSpecials.Special.BROOD, scene.player());
		helper.succeedWhen(() -> {
			helper.assertTrue(cast.done(), "the brood has not been called");
			long blazes = cast.spawned().stream().filter(e -> e instanceof Blaze b && b.isAlive() && !BlazeSovereign.isSovereign(b)).count();
			NetherTestSupport.result("brood", "blazes=" + blazes + " expected=" + SovereignSpecials.BROOD_SIZE);
			helper.assertTrue(blazes == SovereignSpecials.BROOD_SIZE, "the brood holds " + blazes + " ordinary blazes");
			cast.spawned().forEach(Entity::discard);
			end(helper, scene);
		});
	}

	@GameTest(environment = "mod-stella-nether-test:sp_wave", maxTicks = 1200)
	public void theChargedWaveThrowsBackAndStunsEveryoneItReaches(final GameTestHelper helper) {
		Scene scene = scene(helper, 10);
		Zombie caught = standIn(helper, scene, scene.floor().add(SovereignSpecials.WAVE_RADIUS / 2.0, 0.0, 0.0));
		HitLog.watch(caught);
		Zombie beyond = standIn(helper, scene, scene.floor().add(SovereignSpecials.WAVE_RADIUS + 4.0, 0.0, 0.0));
		SovereignSpecials.Cast[] casts = new SovereignSpecials.Cast[1];
		helper.startSequence()
			.thenWaitUntil(() -> helper.assertTrue(ready(scene, caught, beyond), "the arena's entities are not loaded"))
			.thenExecute(() -> {
				SovereignScaleGameTest.settle(caught, false);
				casts[0] = SovereignSpecials.cast(scene.sovereign(), SovereignSpecials.Special.CHARGED_WAVE, caught);
			})
			.thenWaitUntil(() -> helper.assertTrue(casts[0].done(), "the wave has not finished"))
			.thenExecute(() -> {
			SovereignSpecials.Cast cast = casts[0];
			boolean hit = cast.hits().contains(caught.getUUID());
			boolean missed = !cast.hits().contains(beyond.getUUID());
			Vec3 away = caught.position().subtract(scene.sovereign().position()).multiply(1.0, 0.0, 1.0).normalize();
			double push = caught.getDeltaMovement().multiply(1.0, 0.0, 1.0).dot(away);
			boolean stun = stunned(caught);
			String split = SovereignTameGameTest.splitProblem(HitLog.from(caught, scene.sovereign()), SovereignTameGameTest.scaled(SovereignSpecials.WAVE_DAMAGE));
			NetherTestSupport.result("chargedWave", "hit=" + hit + " beyondMissed=" + missed + " push=" + push + " stunned=" + stun
				+ " home=" + cast.home() + " caughtAt=" + caught.position() + " seen=" + cast.seen() + " split=" + split);
			HitLog.forget(caught);
			helper.assertTrue(hit && missed && push > 0.5 && stun && split == null,
				"wave hit=" + hit + " beyondMissed=" + missed + " push=" + push + " stunned=" + stun + " split=" + split);
			end(helper, scene, caught, beyond);
			})
			.thenSucceed();
	}

	@GameTest(environment = "mod-stella-nether-test:sp_rotation", maxTicks = 600)
	public void withAPlayerToFightTheSovereignCastsItsSpecialsInTurn(final GameTestHelper helper) {
		Scene scene = scene(helper, 12);
		Zombie target = standIn(helper, scene, scene.floor().add(6.0, 0.0, 0.0));
		// The specials themselves would kill the target, and with no target none follow; Resistance V takes every hit.
		target.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, -1, 4));
		target.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE, -1, 0));
		scene.sovereign().setHealth(scene.sovereign().getMaxHealth() * (float) SovereignPhase.PHASE_II_THRESHOLD);
		scene.sovereign().setTarget(target);
		SovereignSpecials.resume(scene.sovereign(), SovereignSpecials.FIRST_SPECIAL_TICKS);
		helper.succeedWhen(() -> {
			java.util.List<SovereignSpecials.Special> cast = SovereignSpecials.history(scene.sovereign());
			helper.assertTrue(cast.size() >= 2, "the Sovereign has cast " + cast);
			NetherTestSupport.result("specialRotation", "cast=" + cast);
			helper.assertTrue(cast.get(0) == SovereignSpecials.ROTATION.get(0) && cast.get(1) == SovereignSpecials.ROTATION.get(1),
				"the Sovereign cast " + cast + " against the rotation " + SovereignSpecials.ROTATION);
			SovereignSpecials.lastCast(scene.sovereign()).spawned().forEach(Entity::discard);
			end(helper, scene, target);
		});
	}

	/** AC6: Each Sovereign owns at most three active BROOD adds across repeated casts, replacing one on removal. */
	@GameTest(maxTicks = 300)
	public void broodCapsActiveOwnedAddsAtThreeAndReplacesOneOnRemoval(final GameTestHelper helper) {
		Scene scene = scene(helper, 10);
		SovereignSpecials.Cast first = SovereignSpecials.cast(scene.sovereign(), SovereignSpecials.Special.BROOD, scene.player());
		helper.startSequence()
			.thenWaitUntil(() -> helper.assertTrue(first.done(), "first brood cast not done"))
			.thenExecute(() -> {
				SovereignSpecials.Cast second = SovereignSpecials.cast(scene.sovereign(), SovereignSpecials.Special.BROOD, scene.player());
				long firstCount = first.spawned().stream().filter(e -> e instanceof Blaze b && b.isAlive() && !BlazeSovereign.isSovereign(b)).count();
				long secondCount = second.spawned().stream().filter(e -> e instanceof Blaze b && b.isAlive() && !BlazeSovereign.isSovereign(b)).count();
				long totalActive = firstCount + secondCount;
				NetherTestSupport.result("broodCap", "first=" + firstCount + " second=" + secondCount + " totalActive=" + totalActive);
				first.spawned().forEach(Entity::discard);
				second.spawned().forEach(Entity::discard);
				end(helper, scene);
				helper.assertTrue(totalActive <= 3 && firstCount <= 3 && secondCount == 0,
					"brood cap exceeded: first=" + firstCount + " second=" + secondCount + " total=" + totalActive);
			})
			.thenSucceed();
	}
}
