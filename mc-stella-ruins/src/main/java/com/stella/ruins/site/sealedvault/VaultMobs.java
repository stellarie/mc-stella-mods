package com.stella.ruins.site.sealedvault;

import com.stella.ruins.StellaRuins;
import com.stella.ruins.world.BossAttackCycle;
import com.stella.ruins.world.MobAbility;
import com.stella.ruins.world.RuinCoreBlockEntity;
import com.stella.ruins.world.RuinData;
import com.stella.ruins.world.RuinFrame;
import com.stella.ruins.world.RuinMobKind;
import com.stella.ruins.world.RuinMobs;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.entity.projectile.arrow.Arrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * The themed mobs of the vault, and the loot tables the vault owns. The Vault Warden is the center of the site: it
 * hunts the nearest player through the whole maze, heals while nobody is near, and lets a player feel it coming
 * through the walls. The Archer Warden hunts the same way but keeps its distance and shoots.
 */
public final class VaultMobs {
	public static final ResourceKey<LootTable> VAULT_LOOT = table("chests/sealed_vault");
	public static final ResourceKey<LootTable> GUARDIAN_DROPS = table("entities/vault_guardian");
	public static final ResourceKey<LootTable> WARDEN_DROPS = table("entities/vault_warden");
	public static final ResourceKey<LootTable> ARCHER_DROPS = table("entities/vault_warden_archer");
	/** The chests that stand in the treasure rooms. */
	public static final ResourceKey<LootTable> TREASURE_LOOT = table("chests/sealed_vault_treasure");

	/** The Warden heals this much each second while no player is within {@link #REGEN_QUIET_RANGE}. */
	public static final float WARDEN_REGEN_PER_SECOND = 2.0F;
	public static final double REGEN_QUIET_RANGE = 16.0;
	public static final double HEARTBEAT_RANGE = 16.0;
	public static final int HEARTBEAT_PERIOD = 40;
	public static final double DARKNESS_RANGE = 8.0;
	public static final int DARKNESS_TICKS = 40;
	public static final int DARKNESS_TELEGRAPH_TICKS = BossAttackCycle.DEFAULT_TELEGRAPH_TICKS;
	public static final int DARKNESS_RECOVERY_TICKS = 30;
	public static final String DARKNESS_PULSE_ATTACK_ID = "vault_warden_darkness_pulse";
	public static final String TAG_DARKNESS_PULSE_TELEGRAPH = "mod-stella-ruins.vault_darkness_pulse_telegraph";
	/** The Warden path search must cover the whole maze, so its follow range is wide. */
	public static final double WARDEN_FOLLOW_RANGE = 128.0;
	/** The Archer Warden walks toward its target only while the target is farther than this, or out of its sight. */
	public static final double ARCHER_STAND_OFF = 18.0;
	public static final double ARCHER_SHOT_RANGE = ARCHER_STAND_OFF;
	public static final int ARCHER_SHOT_TELEGRAPH_TICKS = BossAttackCycle.DEFAULT_TELEGRAPH_TICKS;
	public static final int ARCHER_SHOT_RECOVERY_TICKS = 30;
	public static final float ARCHER_SHOT_SPEED = 2.2F;
	public static final double ARCHER_SHOT_DAMAGE = 6.0;
	public static final String ARCHER_SHOT_ATTACK_ID = "vault_warden_archer_aimed_shot";
	public static final String TAG_ARCHER_SHOT = "mod-stella-ruins.vault_archer_shot";

	public static final BossAttackCycle.AttackSpec DARKNESS_PULSE_SPEC = BossAttackCycle.AttackSpec.of(
		DARKNESS_PULSE_ATTACK_ID,
		DARKNESS_TELEGRAPH_TICKS,
		DARKNESS_RECOVERY_TICKS,
		new BossAttackCycle.TelegraphCue(ParticleTypes.SCULK_SOUL, SoundEvents.WARDEN_HEARTBEAT, 1.5F, 0.6F, DARKNESS_RANGE)
	);

	public static final BossAttackCycle.AttackSpec ARCHER_SHOT_SPEC = BossAttackCycle.AttackSpec.of(
		ARCHER_SHOT_ATTACK_ID,
		ARCHER_SHOT_TELEGRAPH_TICKS,
		ARCHER_SHOT_RECOVERY_TICKS,
		new BossAttackCycle.TelegraphCue(ParticleTypes.CRIT, SoundEvents.SKELETON_SHOOT, 1.1F, 1.4F, 0.8)
	);

	private static final BossAttackCycle ATTACK_CYCLE = new BossAttackCycle();
	private static final Map<UUID, Vec3> COMMITTED_AIMS = new ConcurrentHashMap<>();
	private static final Map<UUID, UUID> LAST_SHOT_PROJECTILES = new ConcurrentHashMap<>();

	static {
		BossAttackCycle.registerCleanupListener(id -> {
			COMMITTED_AIMS.remove(id);
			LAST_SHOT_PROJECTILES.remove(id);
		});
	}

	/** Plays the heartbeat to one player. Tests replace it with a counter. */
	private static BiConsumer<ServerPlayer, Double> heartbeat = VaultMobs::playHeartbeat;

	public static RuinMobKind VAULT_GUARDIAN;
	public static RuinMobKind VAULT_WARDEN;
	public static RuinMobKind VAULT_WARDEN_ARCHER;

	private VaultMobs() {
	}

	private static ResourceKey<LootTable> table(final String path) {
		return ResourceKey.create(Registries.LOOT_TABLE, Identifier.fromNamespaceAndPath(StellaRuins.MOD_ID, path));
	}

	public static void register() {
		VAULT_GUARDIAN = RuinMobKind.builder("vault_guardian")
			.base(EntityTypes.HUSK)
			.scale(1.2F)
			.health(3.0)
			.gear(EquipmentSlot.HEAD, () -> new ItemStack(Items.NETHERITE_HELMET))
			.drops(GUARDIAN_DROPS)
			.register();
		VAULT_WARDEN = RuinMobKind.builder("vault_warden")
			.base(EntityTypes.WITHER_SKELETON)
			.scale(1.8F)
			.health(10.0)
			.gear(EquipmentSlot.MAINHAND, () -> new ItemStack(Items.NETHERITE_SWORD))
			.ability(new MobAbility() {
				@Override
				public void tick(final Mob mob, final ServerLevel level) {
					hunt(mob, level);
				}
			})
			.drops(WARDEN_DROPS)
			.boss(true)
			.register();
		VAULT_WARDEN_ARCHER = RuinMobKind.builder("vault_warden_archer")
			.base(EntityTypes.WITHER_SKELETON)
			.scale(1.6F)
			.health(8.0)
			.gear(EquipmentSlot.MAINHAND, () -> new ItemStack(Items.BOW))
			.gear(EquipmentSlot.HEAD, () -> new ItemStack(Items.NETHERITE_HELMET))
			.ability(new MobAbility() {
				@Override
				public void tick(final Mob mob, final ServerLevel level) {
					shoot(mob, level);
				}
			})
			.drops(ARCHER_DROPS)
			.boss(true)
			.register();
	}

	/** Replaces the heartbeat sink, or restores the real one with null. */
	public static void setHeartbeat(final @Nullable BiConsumer<ServerPlayer, Double> sink) {
		heartbeat = sink == null ? VaultMobs::playHeartbeat : sink;
	}

	/** Shared attack timing state machine for the Vault Warden and Archer Warden. */
	public static BossAttackCycle attackCycle() {
		return ATTACK_CYCLE;
	}

	/** Current special-attack state of {@code mob}. */
	public static BossAttackCycle.State attackState(final Mob mob) {
		return ATTACK_CYCLE.stateOf(mob);
	}

	/** Locked target position for an in-progress aimed archer shot, or null when idle. */
	public static @Nullable Vec3 committedAim(final Mob archer) {
		return COMMITTED_AIMS.get(archer.getUUID());
	}

	/** UUID of the most recent aimed-shot projectile fired by {@code archer}, or null if none. */
	public static @Nullable UUID lastShotProjectile(final Mob archer) {
		return LAST_SHOT_PROJECTILES.get(archer.getUUID());
	}

	/** Releases tracked special-attack state for {@code mob}. */
	public static void resetAttackState(final Mob mob) {
		UUID id = mob.getUUID();
		ATTACK_CYCLE.release(id);
		COMMITTED_AIMS.remove(id);
		LAST_SHOT_PROJECTILES.remove(id);
		mob.removeTag(TAG_DARKNESS_PULSE_TELEGRAPH);
	}

	/** Releases all tracked special-attack state for Vault mobs. */
	public static void clearAttackStates() {
		ATTACK_CYCLE.clear();
		COMMITTED_AIMS.clear();
		LAST_SHOT_PROJECTILES.clear();
	}

	// ---- bounds ----

	/** The box of the vault a roster mob belongs to, or null for a mob the data does not know. */
	public static @Nullable BoundingBox boundsOf(final Mob mob, final ServerLevel level) {
		BlockPos core = RuinData.get(level).coreOf(mob.getUUID());
		if (core == null || !(level.getBlockEntity(core) instanceof RuinCoreBlockEntity block)) {
			return null;
		}
		RuinFrame frame = block.frame();
		return frame == null ? null : frame.box();
	}

	/** Moves a mob that stands outside its vault back to the nearest block inside. Returns true when it moved. */
	public static boolean keepInside(final Mob mob, final ServerLevel level) {
		BoundingBox box = boundsOf(mob, level);
		if (box == null || box.isInside(mob.blockPosition())) {
			return false;
		}
		double x = clamp(mob.getX(), box.minX() + 0.5, box.maxX() + 0.5);
		double y = clamp(mob.getY(), box.minY(), box.maxY());
		double z = clamp(mob.getZ(), box.minZ() + 0.5, box.maxZ() + 0.5);
		mob.snapTo(x, y, z, mob.getYRot(), mob.getXRot());
		mob.getNavigation().stop();
		mob.setDeltaMovement(Vec3.ZERO);
		StellaRuins.LOGGER.debug("[RUINS] vault mob {} pulled back inside to {}", mob.getUUID(), mob.blockPosition().toShortString());
		return true;
	}

	private static double clamp(final double value, final double min, final double max) {
		return Math.max(min, Math.min(max, value));
	}

	// ---- the Warden ----

	/** One ability tick of the Warden: stay inside, track, heal, and be felt. */
	static void hunt(final Mob warden, final ServerLevel level) {
		keepInside(warden, level);
		AttributeInstance follow = warden.getAttribute(Attributes.FOLLOW_RANGE);
		if (follow != null && follow.getBaseValue() < WARDEN_FOLLOW_RANGE) {
			follow.setBaseValue(WARDEN_FOLLOW_RANGE);
		}
		BoundingBox box = boundsOf(warden, level);
		ServerPlayer nearest = nearestPlayer(level, box, warden.position());
		if (nearest != null) {
			if (warden.getTarget() != nearest) {
				warden.setTarget(nearest);
			}
			if (!warden.isNoAi()) {
				walkToward(warden, level, nearest);
			}
		} else {
			warden.setTarget(null);
			warden.getNavigation().stop();
		}
		if (!anyPlayerWithin(level, warden.position(), REGEN_QUIET_RANGE)) {
			warden.heal(WARDEN_REGEN_PER_SECOND * RuinMobs.ABILITY_TICKS / 20.0F);
		}
		feel(warden, level);
		level.sendParticles(ParticleTypes.SOUL, warden.getX(), warden.getY() + warden.getBbHeight() * 0.5, warden.getZ(), 2, 0.5, warden.getBbHeight() * 0.35, 0.5, 0.01);
	}

	/**
	 * One ability tick of the Archer Warden: stay inside, track the nearest player, walk the maze toward them while
	 * they are far or out of sight, and telegraph/fire a committed aimed shot when in range and line of sight.
	 */
	static void shoot(final Mob archer, final ServerLevel level) {
		keepInside(archer, level);
		AttributeInstance follow = archer.getAttribute(Attributes.FOLLOW_RANGE);
		if (follow != null && follow.getBaseValue() < WARDEN_FOLLOW_RANGE) {
			follow.setBaseValue(WARDEN_FOLLOW_RANGE);
		}
		ServerPlayer nearest = nearestPlayer(level, boundsOf(archer, level), archer.position());
		if (nearest == null) {
			archer.setTarget(null);
			if (!archer.isNoAi()) {
				archer.getNavigation().stop();
			}
			tickArcherShot(archer, level, null);
			return;
		}
		if (archer.getTarget() != nearest) {
			archer.setTarget(nearest);
		}
		BossAttackCycle.State state = tickArcherShot(archer, level, nearest);
		if (archer.isNoAi()) {
			return;
		}
		boolean near = archer.position().distanceTo(nearest.position()) <= ARCHER_STAND_OFF && archer.hasLineOfSight(nearest);
		if (near || state != BossAttackCycle.State.IDLE) {
			archer.getNavigation().stop();
		} else {
			walkToward(archer, level, nearest);
		}
	}

	private static BossAttackCycle.State tickArcherShot(final Mob archer, final ServerLevel level, final @Nullable ServerPlayer target) {
		BossAttackCycle.State state = ATTACK_CYCLE.tick(archer, level);
		if (state == BossAttackCycle.State.IDLE) {
			COMMITTED_AIMS.remove(archer.getUUID());
			if (target != null && canBeginArcherShot(archer, target) && ATTACK_CYCLE.canStart(archer)) {
				Vec3 committedTarget = new Vec3(target.getX(), target.getY(0.5), target.getZ());
				if (ATTACK_CYCLE.begin(archer, level, ARCHER_SHOT_SPEC, committedTarget, VaultMobs::resolveArcherShot)) {
					COMMITTED_AIMS.put(archer.getUUID(), committedTarget);
					archer.stopUsingItem();
					state = BossAttackCycle.State.TELEGRAPH;
				}
			}
		} else {
			// Prevent vanilla bow draw from overlapping the special aimed-shot cycle.
			archer.stopUsingItem();
		}
		return state;
	}

	private static boolean canBeginArcherShot(final Mob archer, final ServerPlayer target) {
		return !target.isSpectator()
			&& target.isAlive()
			&& archer.position().distanceTo(target.position()) <= ARCHER_SHOT_RANGE
			&& archer.hasLineOfSight(target);
	}

	private static void resolveArcherShot(final Mob archer, final ServerLevel level, final Vec3 committedTarget) {
		COMMITTED_AIMS.remove(archer.getUUID());
		Arrow arrow = EntityTypes.ARROW.create(level, EntitySpawnReason.TRIGGERED);
		if (arrow == null) {
			return;
		}
		Vec3 origin = archer.getEyePosition();
		Vec3 delta = committedTarget.subtract(origin);
		if (delta.lengthSqr() < 1.0E-6) {
			delta = archer.getLookAngle();
		}
		arrow.setOwner(archer);
		arrow.setPos(origin.x, origin.y - 0.1, origin.z);
		arrow.setBaseDamage(ARCHER_SHOT_DAMAGE);
		arrow.pickup = AbstractArrow.Pickup.DISALLOWED;
		arrow.addTag(TAG_ARCHER_SHOT);
		arrow.shoot(delta.x, delta.y, delta.z, ARCHER_SHOT_SPEED, 0.0F);
		level.addFreshEntity(arrow);
		LAST_SHOT_PROJECTILES.put(archer.getUUID(), arrow.getUUID());
		level.playSound(null, archer.blockPosition(), SoundEvents.SKELETON_SHOOT, SoundSource.HOSTILE, 1.4F, 0.9F);
	}

	/** Walks the next leg of the route through the maze, or straight at the player when no leg is needed. */
	private static void walkToward(final Mob warden, final ServerLevel level, final ServerPlayer target) {
		BlockPos core = RuinData.get(level).coreOf(warden.getUUID());
		RuinFrame frame = core != null && level.getBlockEntity(core) instanceof RuinCoreBlockEntity block ? block.frame() : null;
		Vec3 leg = frame == null ? null : VaultGuide.waypoint(frame, warden.position(), target.position());
		if (leg == null || !warden.getNavigation().moveTo(leg.x, leg.y, leg.z, 1.0)) {
			warden.getNavigation().moveTo(target, 1.0);
		}
	}

	/** The living player closest to a spot, inside the box when one is given, with or without a line of sight. */
	public static @Nullable ServerPlayer nearestPlayer(final ServerLevel level, final @Nullable BoundingBox box, final Vec3 from) {
		ServerPlayer best = null;
		double bestDistance = Double.MAX_VALUE;
		for (ServerPlayer player : level.players()) {
			if (player.isSpectator() || !player.isAlive() || (box != null && !box.isInside(player.blockPosition()))) {
				continue;
			}
			double distance = player.position().distanceToSqr(from);
			if (distance < bestDistance) {
				bestDistance = distance;
				best = player;
			}
		}
		return best;
	}

	private static boolean anyPlayerWithin(final ServerLevel level, final Vec3 from, final double range) {
		for (ServerPlayer player : level.players()) {
			if (!player.isSpectator() && player.isAlive() && player.position().distanceToSqr(from) <= range * range) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Within 16 blocks the player hears a heartbeat every 40 ticks, closer and louder as the Warden nears.
	 * When an eligible visible player is within {@link #DARKNESS_RANGE}, the Warden telegraphs a darkness pulse
	 * through {@link #ATTACK_CYCLE} and applies Darkness only to eligible visible targets on resolution.
	 */
	static void feel(final Mob warden, final ServerLevel level) {
		boolean beat = warden.tickCount % HEARTBEAT_PERIOD < RuinMobs.ABILITY_TICKS;
		boolean hasVisibleDarknessTarget = false;
		for (ServerPlayer player : level.players()) {
			if (player.isSpectator() || !player.isAlive()) {
				continue;
			}
			double distance = player.position().distanceTo(warden.position());
			if (distance <= HEARTBEAT_RANGE && beat) {
				heartbeat.accept(player, distance);
			}
			if (distance <= DARKNESS_RANGE && warden.hasLineOfSight(player)) {
				hasVisibleDarknessTarget = true;
			}
		}
		BossAttackCycle.State state = ATTACK_CYCLE.tick(warden, level);
		if (state == BossAttackCycle.State.TELEGRAPH) {
			warden.addTag(TAG_DARKNESS_PULSE_TELEGRAPH);
		} else {
			warden.removeTag(TAG_DARKNESS_PULSE_TELEGRAPH);
		}
		if (state == BossAttackCycle.State.IDLE && hasVisibleDarknessTarget && ATTACK_CYCLE.canStart(warden)) {
			if (ATTACK_CYCLE.begin(warden, level, DARKNESS_PULSE_SPEC, warden.position(), VaultMobs::resolveDarknessPulse)) {
				warden.addTag(TAG_DARKNESS_PULSE_TELEGRAPH);
			}
		}
	}

	private static void resolveDarknessPulse(final Mob warden, final ServerLevel level, final Vec3 anchor) {
		for (ServerPlayer player : level.players()) {
			if (!isEligibleDarknessTarget(warden, player)) {
				continue;
			}
			player.addEffect(new MobEffectInstance(MobEffects.DARKNESS, DARKNESS_TICKS, 0, true, false));
		}
		level.sendParticles(
			ParticleTypes.SCULK_SOUL,
			warden.getX(),
			warden.getY() + warden.getBbHeight() * 0.5,
			warden.getZ(),
			16,
			1.2,
			0.6,
			1.2,
			0.05
		);
		level.playSound(null, warden.blockPosition(), SoundEvents.WARDEN_HEARTBEAT, SoundSource.HOSTILE, 2.0F, 0.5F);
	}

	private static boolean isEligibleDarknessTarget(final Mob warden, final ServerPlayer player) {
		return !player.isSpectator()
			&& player.isAlive()
			&& player.position().distanceTo(warden.position()) <= DARKNESS_RANGE
			&& warden.hasLineOfSight(player);
	}

	private static void playHeartbeat(final ServerPlayer player, final Double distance) {
		float closeness = (float) (1.0 - distance / HEARTBEAT_RANGE);
		player.level().playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.WARDEN_HEARTBEAT, SoundSource.HOSTILE, 1.0F + closeness * 2.0F, 0.8F + closeness * 0.5F);
	}
}
