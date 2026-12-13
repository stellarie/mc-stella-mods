package com.stella.ruins.site.deepforge;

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
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.phys.Vec3;

/** The four themed mobs of the Deep Forge. */
public final class DeepForgeMobs {
	public static final int IMP_FIRE_TICKS = 80;
	public static final int SLAM_PERIOD_TICKS = 160;
	public static final double SLAM_RADIUS = 5.0;
	public static final float SLAM_DAMAGE = 6.0F;
	/** How far a golem looks for a player to hunt. */
	public static final double HUNT_RANGE = 24.0;

	/** Cadence at which the Forge Guardian begins its expanding heat ring. */
	public static final int HEAT_RING_PERIOD_TICKS = 100;
	/** Telegraph duration before the heat ring begins expanding (18 to 25 ticks). */
	public static final int HEAT_RING_TELEGRAPH_TICKS = 20;
	/** Number of radial expansion steps across ability updates. */
	public static final int HEAT_RING_STEPS = 4;
	/** Total active ticks for the expanding heat ring. */
	public static final int HEAT_RING_ACTIVE_TICKS = HEAT_RING_STEPS * RuinMobs.ABILITY_TICKS;
	/** Duration of the exposed core recovery window after the heat ring finishes. */
	public static final int CORE_EXPOSURE_TICKS = 40;
	/** Inner radius of the first heat-ring annulus step. */
	public static final double HEAT_RING_INNER_START = 1.0;
	/** Width of each radial annulus band per expansion step. */
	public static final double HEAT_RING_STEP_WIDTH = 2.0;
	/** Maximum outer radius reached by the expanding heat ring. */
	public static final double HEAT_RING_MAX_RADIUS = HEAT_RING_INNER_START + HEAT_RING_STEPS * HEAT_RING_STEP_WIDTH;
	/** Damage dealt by the expanding heat ring (at most once per target per cast). */
	public static final float HEAT_RING_DAMAGE = 5.0F;
	/** Effective incoming damage multiplier while the guardian's core is exposed. */
	public static final float CORE_EXPOSED_DAMAGE_MULTIPLIER = 1.5F;

	/** Entity tag present while the guardian telegraphs a heat ring. */
	public static final String TAG_HEAT_RING_TELEGRAPH = "mod-stella-ruins.forge_guardian.heat_ring_telegraph";
	/** Entity tag present while the guardian's overheated core is exposed during recovery. */
	public static final String TAG_CORE_EXPOSED = "mod-stella-ruins.forge_guardian.overheat_core_exposed";

	private static final BossAttackCycle.AttackSpec HEAT_RING_SPEC = new BossAttackCycle.AttackSpec(
		"forge_guardian_heat_ring",
		HEAT_RING_TELEGRAPH_TICKS,
		HEAT_RING_ACTIVE_TICKS,
		CORE_EXPOSURE_TICKS,
		new BossAttackCycle.TelegraphCue(ParticleTypes.FLAME, SoundEvents.BLAZE_AMBIENT, 1.8F, 0.6F, 2.0)
	);
	private static final BossAttackCycle HEAT_RING_CYCLE = new BossAttackCycle();
	private static final Map<UUID, HeatRingCast> HEAT_RINGS = new ConcurrentHashMap<>();

	static {
		BossAttackCycle.registerCleanupListener(HEAT_RINGS::remove);
	}
	private static boolean eventsRegistered;

	private static final class HeatRingCast {
		final Vec3 origin;
		final Set<UUID> hitTargets = new HashSet<>();
		int lastAppliedStep = -1;

		HeatRingCast(final Vec3 origin) {
			this.origin = origin;
		}
	}

	public static final ResourceKey<LootTable> KEEPER_DROPS = table("entities/forge_keeper");
	public static final ResourceKey<LootTable> IMP_DROPS = table("entities/cinder_imp");
	public static final ResourceKey<LootTable> GOLEM_DROPS = table("entities/deep_golem");
	public static final ResourceKey<LootTable> GUARDIAN_DROPS = table("entities/forge_guardian");

	public static RuinMobKind keeper;
	public static RuinMobKind imp;
	public static RuinMobKind golem;
	public static RuinMobKind guardian;

	private DeepForgeMobs() {
	}

	private static ResourceKey<LootTable> table(final String path) {
		return ResourceKey.create(Registries.LOOT_TABLE, StellaRuins.id(path));
	}

	/** An iron golem looks for no player on its own. These two hunt. */
	private static void hunt(final Mob mob, final ServerLevel level) {
		if (mob.getTarget() != null && mob.getTarget().isAlive()) {
			return;
		}
		Player near = level.getNearestPlayer(mob, HUNT_RANGE);
		if (near != null && !near.isSpectator() && !near.isCreative() && near.isAlive()) {
			mob.setTarget(near);
		}
	}

	/** The Forge Guardian's slam: every player within the radius takes damage and is thrown clear. */
	public static void slam(final Mob mob, final ServerLevel level) {
		for (ServerPlayer player : level.players()) {
			if (player.isSpectator() || !player.isAlive()) {
				continue;
			}
			Vec3 away = player.position().subtract(mob.position());
			if (away.horizontalDistance() > SLAM_RADIUS) {
				continue;
			}
			double length = Math.max(away.horizontalDistance(), 1.0E-4);
			player.hurtServer(level, level.damageSources().mobAttack(mob), SLAM_DAMAGE);
			player.setDeltaMovement(player.getDeltaMovement().add(away.x / length * 1.4, 0.6, away.z / length * 1.4));
			player.needsSync = true;
		}
		mob.playSound(SoundEvents.IRON_GOLEM_ATTACK, 2.0F, 0.5F);
		level.sendParticles(ParticleTypes.POOF, mob.getX(), mob.getY() + 0.2, mob.getZ(), 24, SLAM_RADIUS / 2.0, 0.1, SLAM_RADIUS / 2.0, 0.05);
	}

	/** Current heat-ring attack state for {@code mob}. */
	public static BossAttackCycle.State heatRingState(final Mob mob) {
		return HEAT_RING_CYCLE.stateOf(mob);
	}

	/** True while the Forge Guardian's core is exposed during recovery. */
	public static boolean isCoreExposed(final Mob mob) {
		return mob.entityTags().contains(TAG_CORE_EXPOSED);
	}

	/** Starts a telegraphed expanding heat ring anchored at {@code mob}'s current position. */
	public static boolean startHeatRing(final Mob mob, final ServerLevel level) {
		Vec3 origin = mob.position();
		boolean started = HEAT_RING_CYCLE.begin(
			mob,
			level,
			HEAT_RING_SPEC,
			origin,
			(boss, srv, anchor) -> {
				boss.removeTag(TAG_HEAT_RING_TELEGRAPH);
				HeatRingCast cast = new HeatRingCast(anchor);
				HEAT_RINGS.put(boss.getUUID(), cast);
				applyHeatRingStep(boss, srv, cast, 0);
			}
		);
		if (started) {
			mob.removeTag(TAG_CORE_EXPOSED);
			mob.addTag(TAG_HEAT_RING_TELEGRAPH);
		}
		return started;
	}

	/** Clears any active heat-ring state and restores normal defenses on {@code mob}. */
	public static void clearHeatRingState(final Mob mob) {
		HEAT_RING_CYCLE.release(mob);
		HEAT_RINGS.remove(mob.getUUID());
		mob.removeTag(TAG_HEAT_RING_TELEGRAPH);
		mob.removeTag(TAG_CORE_EXPOSED);
	}

	private static void tickHeatRing(final Mob mob, final ServerLevel level) {
		if (!mob.isAlive() || mob.isRemoved()) {
			clearHeatRingState(mob);
			return;
		}
		BossAttackCycle.State before = HEAT_RING_CYCLE.stateOf(mob);
		if (before == BossAttackCycle.State.IDLE) {
			if (mob.tickCount >= HEAT_RING_PERIOD_TICKS
				&& mob.tickCount % HEAT_RING_PERIOD_TICKS < RuinMobs.ABILITY_TICKS) {
				startHeatRing(mob, level);
			}
			return;
		}
		BossAttackCycle.State after = HEAT_RING_CYCLE.tick(mob, level);
		switch (after) {
			case TELEGRAPH -> {
				if (!mob.entityTags().contains(TAG_HEAT_RING_TELEGRAPH)) {
					mob.addTag(TAG_HEAT_RING_TELEGRAPH);
				}
			}
			case ACTIVE -> {
				mob.removeTag(TAG_HEAT_RING_TELEGRAPH);
				HeatRingCast cast = HEAT_RINGS.get(mob.getUUID());
				if (cast != null) {
					int step = Math.min(HEAT_RING_STEPS - 1, HEAT_RING_CYCLE.elapsedTicks(mob) / RuinMobs.ABILITY_TICKS);
					if (step > cast.lastAppliedStep) {
						applyHeatRingStep(mob, level, cast, step);
					}
				}
			}
			case RECOVERY -> {
				mob.removeTag(TAG_HEAT_RING_TELEGRAPH);
				HEAT_RINGS.remove(mob.getUUID());
				if (!mob.entityTags().contains(TAG_CORE_EXPOSED)) {
					mob.addTag(TAG_CORE_EXPOSED);
					mob.playSound(SoundEvents.FIRE_EXTINGUISH, 1.5F, 0.7F);
				}
				emitExposedCoreCues(mob, level);
			}
			case IDLE -> clearHeatRingState(mob);
		}
	}

	private static void applyHeatRingStep(
		final Mob mob,
		final ServerLevel level,
		final HeatRingCast cast,
		final int step
	) {
		cast.lastAppliedStep = step;
		double inner = HEAT_RING_INNER_START + step * HEAT_RING_STEP_WIDTH;
		double outer = inner + HEAT_RING_STEP_WIDTH;
		double mid = (inner + outer) * 0.5;
		for (int i = 0; i < 16; i++) {
			double angle = i * (Math.PI / 8.0);
			level.sendParticles(
				ParticleTypes.FLAME,
				cast.origin.x + Math.cos(angle) * mid,
				cast.origin.y + 0.25,
				cast.origin.z + Math.sin(angle) * mid,
				1,
				0.0,
				0.02,
				0.0,
				0.01
			);
		}
		mob.playSound(SoundEvents.BLAZE_SHOOT, 1.2F, 0.6F + step * 0.1F);
		for (ServerPlayer player : level.players()) {
			if (player.isSpectator() || !player.isAlive() || cast.hitTargets.contains(player.getUUID())) {
				continue;
			}
			if (Math.abs(player.getY() - cast.origin.y) > 2.0) {
				continue;
			}
			double dist = player.position().subtract(cast.origin).horizontalDistance();
			if (dist >= inner && dist <= outer) {
				cast.hitTargets.add(player.getUUID());
				player.hurtServer(level, level.damageSources().mobAttack(mob), HEAT_RING_DAMAGE);
			}
		}
	}

	private static void emitExposedCoreCues(final Mob mob, final ServerLevel level) {
		level.sendParticles(
			ParticleTypes.LAVA,
			mob.getX(),
			mob.getY() + mob.getBbHeight() * 0.6,
			mob.getZ(),
			6,
			0.4,
			0.4,
			0.4,
			0.02
		);
		level.sendParticles(
			ParticleTypes.SMOKE,
			mob.getX(),
			mob.getY() + mob.getBbHeight() * 0.7,
			mob.getZ(),
			4,
			0.3,
			0.3,
			0.3,
			0.02
		);
	}

	private static void onAfterDamage(
		final LivingEntity entity,
		final DamageSource source,
		final float baseDamage,
		final float damageTaken,
		final boolean blocked
	) {
		if (!(entity instanceof Mob mob) || blocked || damageTaken <= 0.0F || !mob.isAlive() || !isCoreExposed(mob)) {
			return;
		}
		float bonus = damageTaken * (CORE_EXPOSED_DAMAGE_MULTIPLIER - 1.0F);
		if (bonus <= 0.0F) {
			return;
		}
		float nextHealth = mob.getHealth() - bonus;
		if (nextHealth <= 0.0F) {
			mob.setHealth(0.0F);
			mob.die(source);
		} else {
			mob.setHealth(nextHealth);
		}
	}

	public static void register() {
		if (!eventsRegistered) {
			eventsRegistered = true;
			ServerLivingEntityEvents.AFTER_DAMAGE.register(DeepForgeMobs::onAfterDamage);
			ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
				if (entity instanceof Mob mob) {
					clearHeatRingState(mob);
				}
			});
			ServerEntityEvents.ENTITY_UNLOAD.register((entity, level) -> {
				if (entity instanceof Mob mob) {
					clearHeatRingState(mob);
				}
			});
		}
		keeper = RuinMobKind.builder("forge_keeper")
			.base(EntityTypes.WITHER_SKELETON)
			.scale(1.2F)
			.health(2.5)
			.gear(EquipmentSlot.MAINHAND, () -> new ItemStack(Items.STONE_AXE))
			.drops(KEEPER_DROPS)
			.register();
		imp = RuinMobKind.builder("cinder_imp")
			.base(EntityTypes.BLAZE)
			.scale(0.6F)
			.health(0.8)
			.ability(new MobAbility() {
				@Override
				public void onHurtTarget(final Mob mob, final LivingEntity target) {
					target.igniteForTicks(IMP_FIRE_TICKS);
				}
			})
			.drops(IMP_DROPS)
			.register();
		golem = RuinMobKind.builder("deep_golem")
			.base(EntityTypes.IRON_GOLEM)
			.ability(new MobAbility() {
				@Override
				public void tick(final Mob mob, final ServerLevel level) {
					hunt(mob, level);
				}
			})
			.hostile()
			.drops(GOLEM_DROPS)
			.register();
		guardian = RuinMobKind.builder("forge_guardian")
			.base(EntityTypes.IRON_GOLEM)
			.scale(1.8F)
			.health(6.0)
			.boss(true)
			.ability(new MobAbility() {
				@Override
				public void tick(final Mob mob, final ServerLevel level) {
					hunt(mob, level);
					tickHeatRing(mob, level);
					if (mob.tickCount >= SLAM_PERIOD_TICKS && mob.tickCount % SLAM_PERIOD_TICKS < RuinMobs.ABILITY_TICKS) {
						slam(mob, level);
					}
				}
			})
			.hostile()
			.drops(GUARDIAN_DROPS)
			.register();
	}
}
