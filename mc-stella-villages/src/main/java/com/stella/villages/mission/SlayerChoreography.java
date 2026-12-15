package com.stella.villages.mission;

import com.stella.mobs.behavior.EliteState;
import com.stella.villages.McStellaVillages;
import com.stella.villages.data.VillageWorldData;
import com.stella.villages.data.VillageWorldData.MissionKind;
import com.stella.villages.data.VillageWorldData.MissionRecord;
import com.stella.villages.network.BossTelegraphPayload;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Server-side boss choreography and half-health split for the active Slayer contract's Enraged Red Slime.
 * Ordinary Red Slimes and spawned mini-slimes are never driven by this state machine.
 */
public final class SlayerChoreography {
	public enum Phase {
		IDLE,
		SQUASH,
		LEAP,
		SHOCKWAVE,
		JELLY_WOBBLE,
		RECOVERY
	}

	public static final int SQUASH_TICKS = 14;
	public static final int LEAP_MIN_TICKS = 4;
	public static final int LEAP_MAX_TICKS = 40;
	public static final int SHOCKWAVE_TICKS = 2;
	public static final int JELLY_WOBBLE_TICKS = 30;
	public static final int RECOVERY_TICKS = 20;

	public static final double ENGAGE_RANGE = 24.0;
	public static final double LEAP_VERTICAL = 0.72;
	public static final double LEAP_HORIZONTAL = 0.62;
	public static final double SHOCKWAVE_RADIUS = 4.5;
	public static final float SHOCKWAVE_DAMAGE = 6.0F;
	public static final double SHOCKWAVE_KNOCKBACK = 0.85;

	public static final float SPLIT_HEALTH_RATIO = 0.5F;
	public static final int SPLIT_MINI_COUNT = 2;
	public static final double MINI_HEALTH = 40.0;
	public static final String MINI_NAME = "Mini Red Slime";

	private static final AtomicBoolean REGISTERED = new AtomicBoolean(false);
	private static final Map<UUID, RuntimeState> RUNTIME = new ConcurrentHashMap<>();

	private static final class RuntimeState {
		Phase phase = Phase.IDLE;
		int phaseTicks = 0;
		int shockwaveCount = 0;
		boolean shockwaveEmitted = false;
		final Set<UUID> shockwaveHitIds = new HashSet<>();
	}

	private SlayerChoreography() {
	}

	/** Connects Slayer state and boss choreography to server level ticks. Safe to call once during mod init. */
	public static void register() {
		if (!REGISTERED.compareAndSet(false, true)) {
			return;
		}
		SlayerState.register();
		ServerTickEvents.END_LEVEL_TICK.register(SlayerChoreography::tick);
		McStellaVillages.LOGGER.debug("Registered Slayer choreography tick handler");
	}

	/** Advances choreography and half-health split checks for all active Slayer contract bosses in the level. */
	public static void tick(final ServerLevel level) {
		VillageWorldData data = VillageWorldData.get(level);
		Set<UUID> activeBossIds = new HashSet<>();
		for (MissionRecord mission : data.missions()) {
			if (mission.kind() != MissionKind.SLAYER || mission.entityId().isEmpty()) {
				continue;
			}
			UUID bossId = mission.entityId().get();
			activeBossIds.add(bossId);
			Entity entity = level.getEntity(bossId);
			if (!(entity instanceof Mob boss) || !boss.isAlive() || SlayerState.isMini(boss)) {
				continue;
			}
			tickBoss(level, mission, boss);
		}
		RUNTIME.keySet().removeIf(id -> !activeBossIds.contains(id));
	}

	private static void tickBoss(final ServerLevel level, final MissionRecord mission, final Mob boss) {
		checkHalfHealthSplit(level, mission, boss);
		RuntimeState runtime = RUNTIME.computeIfAbsent(boss.getUUID(), ignored -> new RuntimeState());
		runtime.phaseTicks++;

		switch (runtime.phase) {
			case IDLE -> tickIdle(level, boss, runtime);
			case SQUASH -> tickSquash(level, boss, runtime);
			case LEAP -> tickLeap(level, boss, runtime);
			case SHOCKWAVE -> tickShockwave(level, mission, boss, runtime);
			case JELLY_WOBBLE -> tickJellyWobble(level, boss, runtime);
			case RECOVERY -> tickRecovery(runtime);
		}
	}

	private static void tickIdle(final ServerLevel level, final Mob boss, final RuntimeState runtime) {
		LivingEntity target = resolveTarget(level, boss);
		if (target == null) {
			return;
		}
		transition(runtime, Phase.SQUASH);
		BossTelegraphPayload.sendToNearby(
			level, boss.position(), (float) SHOCKWAVE_RADIUS * 0.85F, 0xE89B3C, SQUASH_TICKS, boss.getId()
		);
		level.playSound(null, boss.getX(), boss.getY(), boss.getZ(), SoundEvents.SLIME_SQUISH, SoundSource.HOSTILE, 1.1F, 0.7F);
		level.sendParticles(ParticleTypes.ITEM_SLIME, boss.getX(), boss.getY() + 0.25, boss.getZ(), 10, 0.45, 0.15, 0.45, 0.05);
	}

	private static void tickSquash(final ServerLevel level, final Mob boss, final RuntimeState runtime) {
		Vec3 velocity = boss.getDeltaMovement();
		boss.setDeltaMovement(0.0, Math.min(velocity.y, 0.0), 0.0);
		if (runtime.phaseTicks % 5 == 0) {
			level.sendParticles(ParticleTypes.ITEM_SLIME, boss.getX(), boss.getY() + 0.2, boss.getZ(), 6, 0.4, 0.1, 0.4, 0.04);
		}
		if (runtime.phaseTicks >= SQUASH_TICKS) {
			LivingEntity target = resolveTarget(level, boss);
			Vec3 direction = horizontalDirection(boss, target);
			boss.setDeltaMovement(direction.x * LEAP_HORIZONTAL, LEAP_VERTICAL, direction.z * LEAP_HORIZONTAL);
			boss.needsSync = true;
			level.playSound(null, boss.getX(), boss.getY(), boss.getZ(), SoundEvents.SLIME_JUMP, SoundSource.HOSTILE, 1.2F, 0.85F);
			level.sendParticles(ParticleTypes.CLOUD, boss.getX(), boss.getY() + 0.2, boss.getZ(), 8, 0.35, 0.1, 0.35, 0.05);
			BossTelegraphPayload.sendToNearby(
				level, boss.position(), (float) SHOCKWAVE_RADIUS, 0xFF4438, 22, boss.getId()
			);
			transition(runtime, Phase.LEAP);
		}
	}

	private static void tickLeap(final ServerLevel level, final Mob boss, final RuntimeState runtime) {
		if (runtime.phaseTicks % 4 == 0) {
			level.sendParticles(ParticleTypes.ITEM_SLIME, boss.getX(), boss.getY() + 0.3, boss.getZ(), 4, 0.25, 0.15, 0.25, 0.02);
		}
		if (runtime.phaseTicks % 2 == 0) {
			emitLandingRing(level, boss);
		}
		if (runtime.phaseTicks >= LEAP_MIN_TICKS && (boss.onGround() || runtime.phaseTicks >= LEAP_MAX_TICKS)) {
			transition(runtime, Phase.SHOCKWAVE);
			runtime.shockwaveEmitted = false;
			runtime.shockwaveHitIds.clear();
		}
	}

	private static void emitLandingRing(final ServerLevel level, final Mob boss) {
		double y = landingWarningY(level, boss);
		int points = 16;
		for (int i = 0; i < points; i++) {
			double angle = (Math.PI * 2.0 * i) / points;
			double x = boss.getX() + Math.cos(angle) * SHOCKWAVE_RADIUS;
			double z = boss.getZ() + Math.sin(angle) * SHOCKWAVE_RADIUS;
			level.sendParticles(ParticleTypes.FLAME, x, y, z, 1, 0.0, 0.0, 0.0, 0.0);
		}
	}

	private static double landingWarningY(final ServerLevel level, final Mob boss) {
		net.minecraft.core.BlockPos.MutableBlockPos pos = boss.blockPosition().mutable();
		for (int dy = 0; dy <= 8; dy++) {
			if (!level.getBlockState(pos).isAir()) {
				return pos.getY() + 1.15;
			}
			pos.move(0, -1, 0);
		}
		return boss.getY() + 0.15;
	}

	private static void tickShockwave(final ServerLevel level, final MissionRecord mission, final Mob boss, final RuntimeState runtime) {
		if (!runtime.shockwaveEmitted) {
			emitShockwave(level, mission, boss, runtime);
			runtime.shockwaveEmitted = true;
			runtime.shockwaveCount++;
		}
		if (runtime.phaseTicks >= SHOCKWAVE_TICKS) {
			transition(runtime, Phase.JELLY_WOBBLE);
			level.playSound(null, boss.getX(), boss.getY(), boss.getZ(), SoundEvents.SLIME_SQUISH_SMALL, SoundSource.HOSTILE, 1.0F, 1.25F);
		}
	}

	private static void emitShockwave(final ServerLevel level, final MissionRecord mission, final Mob boss, final RuntimeState runtime) {
		BossTelegraphPayload.sendToNearby(
			level,
			BossTelegraphPayload.SHAPE_SHOCKWAVE,
			boss.position(),
			(float) (SHOCKWAVE_RADIUS * 1.15),
			0xE02828,
			14,
			BossTelegraphPayload.NO_ANCHOR
		);
		level.playSound(null, boss.getX(), boss.getY(), boss.getZ(), SoundEvents.SLIME_ATTACK, SoundSource.HOSTILE, 1.3F, 0.65F);
		level.sendParticles(ParticleTypes.EXPLOSION, boss.getX(), boss.getY() + 0.2, boss.getZ(), 1, 0.0, 0.0, 0.0, 0.0);
		level.sendParticles(ParticleTypes.ITEM_SLIME, boss.getX(), boss.getY() + 0.2, boss.getZ(), 24, SHOCKWAVE_RADIUS * 0.4, 0.2, SHOCKWAVE_RADIUS * 0.4, 0.12);

		AABB area = boss.getBoundingBox().inflate(SHOCKWAVE_RADIUS, 2.0, SHOCKWAVE_RADIUS);
		List<LivingEntity> targets = level.getEntitiesOfClass(LivingEntity.class, area, candidate -> isShockwaveTarget(mission, boss, candidate));
		for (LivingEntity target : targets) {
			if (!runtime.shockwaveHitIds.add(target.getUUID())) {
				continue;
			}
			target.hurtServer(level, level.damageSources().mobAttack(boss), SHOCKWAVE_DAMAGE);
			Vec3 push = target.position().subtract(boss.position());
			double horizontalLength = Math.hypot(push.x, push.z);
			if (horizontalLength > 1.0E-4) {
				target.push((push.x / horizontalLength) * SHOCKWAVE_KNOCKBACK, 0.25, (push.z / horizontalLength) * SHOCKWAVE_KNOCKBACK);
			}
		}
		McStellaVillages.LOGGER.info(
			"[BEHAVIOR] mod={} event=slayer_shockwave mission={} boss={} hits={} count={}",
			McStellaVillages.MOD_ID, mission.id(), boss.getUUID(), runtime.shockwaveHitIds.size(), runtime.shockwaveCount + 1
		);
	}

	private static boolean isShockwaveTarget(final MissionRecord mission, final Mob boss, final LivingEntity candidate) {
		if (!candidate.isAlive() || candidate.getUUID().equals(boss.getUUID())) {
			return false;
		}
		if (candidate instanceof Player player && (player.isCreative() || player.isSpectator())) {
			return false;
		}
		if (candidate instanceof Mob mob && SlayerState.isMini(mob)) {
			SlayerState state = SlayerState.get(mob);
			if (state != null && state.missionId().equals(mission.id())) {
				return false;
			}
		}
		return candidate.distanceToSqr(boss) <= SHOCKWAVE_RADIUS * SHOCKWAVE_RADIUS;
	}

	private static void tickJellyWobble(final ServerLevel level, final Mob boss, final RuntimeState runtime) {
		Vec3 velocity = boss.getDeltaMovement();
		boss.setDeltaMovement(velocity.x * 0.2, velocity.y, velocity.z * 0.2);
		if (runtime.phaseTicks % 6 == 0) {
			level.playSound(null, boss.getX(), boss.getY(), boss.getZ(), SoundEvents.SLIME_SQUISH_SMALL, SoundSource.HOSTILE, 0.7F, 1.3F);
			level.sendParticles(ParticleTypes.SPLASH, boss.getX(), boss.getY() + 0.5, boss.getZ(), 6, 0.4, 0.2, 0.4, 0.04);
		}
		if (runtime.phaseTicks >= JELLY_WOBBLE_TICKS) {
			transition(runtime, Phase.RECOVERY);
		}
	}

	private static void tickRecovery(final RuntimeState runtime) {
		if (runtime.phaseTicks >= RECOVERY_TICKS) {
			transition(runtime, Phase.IDLE);
		}
	}

	/** Triggers the half-health split once per boss and persists both the split flag and spawned mini-slime UUIDs. */
	public static boolean checkHalfHealthSplit(final ServerLevel level, final MissionRecord mission, final Mob boss) {
		if (SlayerState.isMini(boss) || SlayerState.hasSplit(boss)) {
			return false;
		}
		if (boss.getHealth() > boss.getMaxHealth() * SPLIT_HEALTH_RATIO) {
			return false;
		}
		List<UUID> spawnedIds = new ArrayList<>();
		for (int index = 0; index < SPLIT_MINI_COUNT; index++) {
			Mob mini = QuestMissions.create(level, mission);
			if (mini == null) {
				continue;
			}
			double offset = index == 0 ? -1.5 : 1.5;
			Vec3 pos = new Vec3(boss.getX() + offset, boss.getY() + 0.5, boss.getZ() + offset);
			mini.snapTo(pos, boss.getYRot(), 0.0F);
			mini.setPersistenceRequired();
			EliteState.setSummoned(mini, true);
			mini.addTag(McStellaVillages.NO_SPAWN_ROLL_TAG);
			QuestMobState.attach(mini, mission.id());
			SlayerState.attachMini(mini, mission.id());
			AttributeInstance health = mini.getAttribute(Attributes.MAX_HEALTH);
			if (health != null) {
				health.setBaseValue(MINI_HEALTH);
				mini.setHealth(mini.getMaxHealth());
			}
			mini.setCustomName(Component.literal(MINI_NAME));
			QuestMissions.questName(mini);
			mini.setCustomNameVisible(true);
			if (level.addFreshEntity(mini)) {
				spawnedIds.add(mini.getUUID());
			}
		}
		SlayerState.markSplit(boss, spawnedIds);
		BossTelegraphPayload.sendToNearby(level, boss.position(), 3.5F, 0xE03030, 20);
		BossTelegraphPayload.sendToNearby(
			level,
			BossTelegraphPayload.SHAPE_SHOCKWAVE,
			boss.position(),
			4.2F,
			0xE03030,
			16,
			BossTelegraphPayload.NO_ANCHOR
		);
		BossTelegraphPayload.sendToNearby(
			level,
			BossTelegraphPayload.SHAPE_PILLAR,
			boss.position(),
			2.2F,
			0xD81E38,
			18,
			BossTelegraphPayload.NO_ANCHOR
		);
		level.playSound(null, boss.getX(), boss.getY(), boss.getZ(), SoundEvents.SLIME_SQUISH, SoundSource.HOSTILE, 1.3F, 0.9F);
		level.sendParticles(ParticleTypes.ITEM_SLIME, boss.getX(), boss.getY() + 0.5, boss.getZ(), 20, 0.8, 0.4, 0.8, 0.1);
		McStellaVillages.LOGGER.info(
			"[BEHAVIOR] mod={} event=slayer_split mission={} boss={} minis={}",
			McStellaVillages.MOD_ID, mission.id(), boss.getUUID(), spawnedIds.size()
		);
		return true;
	}

	private static @Nullable LivingEntity resolveTarget(final ServerLevel level, final Mob boss) {
		LivingEntity current = boss.getTarget();
		if (current != null && current.isAlive() && current.distanceToSqr(boss) <= ENGAGE_RANGE * ENGAGE_RANGE) {
			return current;
		}
		return level.getNearestPlayer(boss, ENGAGE_RANGE);
	}

	private static Vec3 horizontalDirection(final Mob boss, final @Nullable LivingEntity target) {
		if (target != null) {
			double dx = target.getX() - boss.getX();
			double dz = target.getZ() - boss.getZ();
			double length = Math.hypot(dx, dz);
			if (length > 1.0E-4) {
				return new Vec3(dx / length, 0.0, dz / length);
			}
		}
		Vec3 look = boss.getLookAngle();
		double length = Math.hypot(look.x, look.z);
		if (length > 1.0E-4) {
			return new Vec3(look.x / length, 0.0, look.z / length);
		}
		return new Vec3(1.0, 0.0, 0.0);
	}

	private static void transition(final RuntimeState runtime, final Phase next) {
		runtime.phase = next;
		runtime.phaseTicks = 0;
	}

	public static @Nullable Phase phaseOf(final UUID bossId) {
		RuntimeState runtime = RUNTIME.get(bossId);
		return runtime == null ? null : runtime.phase;
	}

	public static boolean isInPunishWindow(final Mob boss) {
		return phaseOf(boss.getUUID()) == Phase.JELLY_WOBBLE;
	}

	public static int punishTicksRemaining(final UUID bossId) {
		RuntimeState runtime = RUNTIME.get(bossId);
		if (runtime == null || runtime.phase != Phase.JELLY_WOBBLE) {
			return 0;
		}
		return Math.max(0, JELLY_WOBBLE_TICKS - runtime.phaseTicks);
	}

	public static int shockwaveCount(final UUID bossId) {
		RuntimeState runtime = RUNTIME.get(bossId);
		return runtime == null ? 0 : runtime.shockwaveCount;
	}

	public static void clearRuntime(final UUID bossId) {
		RUNTIME.remove(bossId);
	}
}
