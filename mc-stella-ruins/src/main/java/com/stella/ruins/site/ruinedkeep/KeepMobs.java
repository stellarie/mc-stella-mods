package com.stella.ruins.site.ruinedkeep;

import com.stella.ruins.StellaRuins;
import com.stella.ruins.world.BossAttackCycle;
import com.stella.ruins.world.MobAbility;
import com.stella.ruins.world.RuinData;
import com.stella.ruins.world.RuinMobKind;
import com.stella.ruins.world.RuinMobs;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.phys.Vec3;

/** The four themed mobs of the keep, and the abilities of the warden and the Castellan. */
public final class KeepMobs {
	public static final ResourceKey<LootTable> SENTINEL_DROPS = drops("keep_sentinel");
	public static final ResourceKey<LootTable> KNIGHT_DROPS = drops("spectral_knight");
	public static final ResourceKey<LootTable> WARDEN_DROPS = drops("floor_warden");
	public static final ResourceKey<LootTable> CASTELLAN_DROPS = drops("castellan");

	/** Ticks between two warden charges. */
	public static final int CHARGE_TICKS = 120;
	/** Ticks between two summons of the Castellan. */
	public static final int SUMMON_TICKS = 300;
	public static final int SUMMON_COUNT = 2;
	/** The most summoned sentinels alive at once. */
	public static final int SUMMON_CAP = 8;
	public static final int CLEAVE_TICKS = 40;
	public static final double CLEAVE_RANGE = 3.0;
	/** Health ratio at or below which the Castellan enters phase two and performs a double cleave. */
	public static final float CASTELLAN_PHASE_TWO_HEALTH_RATIO = 0.5F;
	/** Entity tag applied once the Castellan reaches phase two. */
	public static final String CASTELLAN_PHASE_TWO_TAG = "mod-stella-ruins.castellan_phase2";
	/** Telegraph duration in ticks before each Castellan cleave strike (within 18..25). */
	public static final int CLEAVE_TELEGRAPH_TICKS = BossAttackCycle.DEFAULT_TELEGRAPH_TICKS;
	/** Recovery duration in ticks after the Castellan's final cleave strike. */
	public static final int CLEAVE_RECOVERY_TICKS = BossAttackCycle.DEFAULT_RECOVERY_TICKS;
	/** Half-angle in radians of the Castellan's threatened cleave arc (120 degrees total). */
	public static final double CLEAVE_HALF_ARC_RADIANS = Math.PI / 3.0;
	public static final BossAttackCycle.TelegraphCue CLEAVE_CUE = new BossAttackCycle.TelegraphCue(
		ParticleTypes.SWEEP_ATTACK,
		SoundEvents.WITHER_SKELETON_AMBIENT,
		1.4F,
		0.75F,
		CLEAVE_RANGE
	);
	public static final BossAttackCycle.AttackSpec CLEAVE_FIRST_SPEC = BossAttackCycle.AttackSpec.of(
		"castellan_cleave_1",
		CLEAVE_TELEGRAPH_TICKS,
		CLEAVE_RECOVERY_TICKS,
		CLEAVE_CUE
	);
	public static final BossAttackCycle.AttackSpec CLEAVE_SECOND_SPEC = BossAttackCycle.AttackSpec.of(
		"castellan_cleave_2",
		CLEAVE_TELEGRAPH_TICKS,
		CLEAVE_RECOVERY_TICKS,
		CLEAVE_CUE
	);
	public static final int WEAKNESS_TICKS = 60;
	public static final String SUMMON_TAG = "mod-stella-ruins.keep_summon";

	private static final BossAttackCycle CLEAVE_CYCLE = new BossAttackCycle();
	private static final Map<UUID, CleaveArc> CLEAVE_ARCS = new ConcurrentHashMap<>();

	static {
		BossAttackCycle.registerCleanupListener(CLEAVE_ARCS::remove);
	}
	private static final Set<UUID> PENDING_SECOND_CLEAVE = ConcurrentHashMap.newKeySet();

	private record CleaveArc(Vec3 origin, Vec3 direction, double maxRange) {
	}

	public static RuinMobKind sentinel;
	public static RuinMobKind knight;
	public static RuinMobKind warden;
	public static RuinMobKind castellan;

	private KeepMobs() {
	}

	private static ResourceKey<LootTable> drops(final String path) {
		return ResourceKey.create(Registries.LOOT_TABLE, StellaRuins.id("entities/" + path));
	}

	public static void register() {
		sentinel = RuinMobKind.builder("keep_sentinel")
			.base(EntityTypes.ZOMBIE)
			.gear(EquipmentSlot.HEAD, () -> new ItemStack(Items.IRON_HELMET))
			.gear(EquipmentSlot.CHEST, () -> new ItemStack(Items.IRON_CHESTPLATE))
			.gear(EquipmentSlot.LEGS, () -> new ItemStack(Items.IRON_LEGGINGS))
			.gear(EquipmentSlot.FEET, () -> new ItemStack(Items.IRON_BOOTS))
			.gear(EquipmentSlot.MAINHAND, () -> new ItemStack(Items.IRON_SWORD))
			.gear(EquipmentSlot.OFFHAND, () -> new ItemStack(Items.SHIELD))
			.drops(SENTINEL_DROPS)
			.register();
		knight = RuinMobKind.builder("spectral_knight")
			.base(EntityTypes.SKELETON)
			.scale(1.1F)
			.gear(EquipmentSlot.HEAD, () -> new ItemStack(Items.CHAINMAIL_HELMET))
			.gear(EquipmentSlot.CHEST, () -> new ItemStack(Items.CHAINMAIL_CHESTPLATE))
			.gear(EquipmentSlot.LEGS, () -> new ItemStack(Items.CHAINMAIL_LEGGINGS))
			.gear(EquipmentSlot.FEET, () -> new ItemStack(Items.CHAINMAIL_BOOTS))
			.gear(EquipmentSlot.MAINHAND, () -> new ItemStack(Items.BOW))
			.effect(MobEffects.GLOWING, 0)
			.ability(new MobAbility() {
				@Override
				public void onHurtTarget(final Mob mob, final LivingEntity target) {
					target.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, WEAKNESS_TICKS, 0));
				}
			})
			.drops(KNIGHT_DROPS)
			.register();
		warden = RuinMobKind.builder("floor_warden")
			.base(EntityTypes.VINDICATOR)
			.scale(1.3F)
			.health(4.0)
			.gear(EquipmentSlot.MAINHAND, () -> new ItemStack(Items.IRON_AXE))
			.gear(EquipmentSlot.HEAD, () -> new ItemStack(Items.IRON_HELMET))
			.ability(new MobAbility() {
				@Override
				public void tick(final Mob mob, final ServerLevel level) {
					charge(mob);
				}
			})
			.drops(WARDEN_DROPS)
			.boss(true)
			.register();
		castellan = RuinMobKind.builder("castellan")
			.base(EntityTypes.WITHER_SKELETON)
			.scale(2.0F)
			.health(8.0)
			.gear(EquipmentSlot.MAINHAND, () -> new ItemStack(Items.NETHERITE_SWORD))
			.ability(new MobAbility() {
				@Override
				public void tick(final Mob mob, final ServerLevel level) {
					cleave(mob, level);
					summon(mob, level);
				}
			})
			.drops(CASTELLAN_DROPS)
			.boss(true)
			.register();
	}

	/** True in the five-tick window that opens each {@code period} ticks of the mob's life. */
	static boolean due(final Mob mob, final int period) {
		return mob.tickCount > 0 && mob.tickCount % period < 5;
	}

	/** Every {@value #CHARGE_TICKS} ticks, a lunge toward the warden's target. */
	static void charge(final Mob mob) {
		LivingEntity target = mob.getTarget();
		if (target == null || !target.isAlive() || !due(mob, CHARGE_TICKS)) {
			return;
		}
		Vec3 flat = target.position().subtract(mob.position()).multiply(1.0, 0.0, 1.0);
		if (flat.lengthSqr() < 1.0E-4) {
			return;
		}
		Vec3 dir = flat.normalize();
		mob.push(dir.x * 1.4, 0.3, dir.z * 1.4);
		mob.needsSync = true;
	}

	/** True when the Castellan is at or below the phase-two health threshold. */
	public static boolean isCastellanPhaseTwo(final Mob mob) {
		return mob.getHealth() <= mob.getMaxHealth() * CASTELLAN_PHASE_TWO_HEALTH_RATIO;
	}

	/** Current cleave state-machine phase for {@code mob}. */
	public static BossAttackCycle.State castellanCleaveState(final Mob mob) {
		return CLEAVE_CYCLE.stateOf(mob);
	}

	/** Shared cleave attack cycle for tests and lifecycle cleanup. */
	public static BossAttackCycle castellanCleaveCycle() {
		return CLEAVE_CYCLE;
	}

	/**
	 * Telegraphed Castellan cleave: one cleave above half health, two distinct cleaves at or below
	 * half health, with threatened-arc telegraphing before each strike and recovery after the final
	 * cleave.
	 */
	static void cleave(final Mob mob, final ServerLevel level) {
		UUID id = mob.getUUID();
		if (!mob.isAlive() || mob.isRemoved()) {
			CLEAVE_CYCLE.release(id);
			CLEAVE_ARCS.remove(id);
			PENDING_SECOND_CLEAVE.remove(id);
			return;
		}
		boolean phaseTwo = isCastellanPhaseTwo(mob);
		if (phaseTwo && !mob.entityTags().contains(CASTELLAN_PHASE_TWO_TAG)) {
			mob.addTag(CASTELLAN_PHASE_TWO_TAG);
		}
		BossAttackCycle.State current = CLEAVE_CYCLE.stateOf(mob);
		if (current != BossAttackCycle.State.IDLE) {
			BossAttackCycle.State next = CLEAVE_CYCLE.tick(mob, level);
			if (next == BossAttackCycle.State.TELEGRAPH) {
				CleaveArc arc = CLEAVE_ARCS.get(id);
				if (arc != null) {
					emitCleaveArcParticles(level, arc);
				}
			} else if (next == BossAttackCycle.State.RECOVERY && PENDING_SECOND_CLEAVE.remove(id)) {
				CLEAVE_CYCLE.cancel(mob);
				beginCleave(mob, level, CLEAVE_SECOND_SPEC);
			} else if (next == BossAttackCycle.State.IDLE) {
				CLEAVE_ARCS.remove(id);
				PENDING_SECOND_CLEAVE.remove(id);
			}
			return;
		}
		if (!due(mob, CLEAVE_TICKS) || !hasCleaveTarget(mob, level)) {
			return;
		}
		if (phaseTwo) {
			PENDING_SECOND_CLEAVE.add(id);
		} else {
			PENDING_SECOND_CLEAVE.remove(id);
		}
		if (!beginCleave(mob, level, CLEAVE_FIRST_SPEC)) {
			PENDING_SECOND_CLEAVE.remove(id);
		}
	}

	private static boolean beginCleave(final Mob mob, final ServerLevel level, final BossAttackCycle.AttackSpec spec) {
		Vec3 direction = cleaveDirection(mob, level);
		double maxRange = CLEAVE_RANGE + mob.getBbWidth() * 0.5;
		CleaveArc arc = new CleaveArc(mob.position(), direction, maxRange);
		CLEAVE_ARCS.put(mob.getUUID(), arc);
		Vec3 anchor = arc.origin().add(arc.direction().scale(Math.min(1.5, maxRange * 0.5)));
		boolean started = CLEAVE_CYCLE.begin(
			mob,
			level,
			spec,
			anchor,
			(m, lvl, ignored) -> resolveCleave(m, lvl, arc)
		);
		if (started) {
			emitCleaveArcParticles(level, arc);
		} else {
			CLEAVE_ARCS.remove(mob.getUUID());
		}
		return started;
	}

	private static void resolveCleave(final Mob mob, final ServerLevel level, final CleaveArc arc) {
		float damage = (float) mob.getAttributeValue(Attributes.ATTACK_DAMAGE);
		Set<UUID> hitTargets = new HashSet<>();
		for (ServerPlayer player : level.players()) {
			if (!player.isSpectator()
				&& player.isAlive()
				&& isWithinCleaveArc(arc.origin(), arc.direction(), player.position(), arc.maxRange(), CLEAVE_HALF_ARC_RADIANS)
				&& hitTargets.add(player.getUUID())) {
				player.hurtServer(level, level.damageSources().mobAttack(mob), damage);
			}
		}
	}

	private static boolean hasCleaveTarget(final Mob mob, final ServerLevel level) {
		LivingEntity target = mob.getTarget();
		if (target != null && target.isAlive()) {
			return true;
		}
		double searchRange = CLEAVE_RANGE + mob.getBbWidth() * 0.5 + 2.0;
		for (ServerPlayer player : level.players()) {
			if (!player.isSpectator() && player.isAlive() && player.distanceTo(mob) <= searchRange) {
				return true;
			}
		}
		return false;
	}

	private static Vec3 cleaveDirection(final Mob mob, final ServerLevel level) {
		LivingEntity target = mob.getTarget();
		if (target != null && target.isAlive()) {
			Vec3 flat = target.position().subtract(mob.position()).multiply(1.0, 0.0, 1.0);
			if (flat.lengthSqr() >= 1.0E-4) {
				return flat.normalize();
			}
		}
		ServerPlayer nearest = null;
		double bestDistSqr = Double.MAX_VALUE;
		for (ServerPlayer player : level.players()) {
			if (!player.isSpectator() && player.isAlive()) {
				double distSqr = player.distanceToSqr(mob);
				if (distSqr < bestDistSqr) {
					bestDistSqr = distSqr;
					nearest = player;
				}
			}
		}
		if (nearest != null) {
			Vec3 flat = nearest.position().subtract(mob.position()).multiply(1.0, 0.0, 1.0);
			if (flat.lengthSqr() >= 1.0E-4) {
				return flat.normalize();
			}
		}
		Vec3 look = mob.getLookAngle().multiply(1.0, 0.0, 1.0);
		if (look.lengthSqr() >= 1.0E-4) {
			return look.normalize();
		}
		return new Vec3(0.0, 0.0, 1.0);
	}

	static boolean isWithinCleaveArc(
		final Vec3 origin,
		final Vec3 direction,
		final Vec3 targetPos,
		final double maxRange,
		final double halfArcRadians
	) {
		Vec3 offset = targetPos.subtract(origin);
		if (offset.length() > maxRange) {
			return false;
		}
		Vec3 flat = offset.multiply(1.0, 0.0, 1.0);
		if (flat.lengthSqr() < 1.0E-6) {
			return true;
		}
		double dot = flat.normalize().dot(direction);
		return dot >= Math.cos(halfArcRadians);
	}

	private static void emitCleaveArcParticles(final ServerLevel level, final CleaveArc arc) {
		double baseAngle = Math.atan2(arc.direction().z, arc.direction().x);
		int steps = 7;
		for (int i = 0; i < steps; i++) {
			double t = (double) i / (steps - 1);
			double angle = baseAngle - CLEAVE_HALF_ARC_RADIANS + t * (CLEAVE_HALF_ARC_RADIANS * 2.0);
			double x = arc.origin().x + Math.cos(angle) * arc.maxRange();
			double z = arc.origin().z + Math.sin(angle) * arc.maxRange();
			level.sendParticles(ParticleTypes.CRIT, x, arc.origin().y + 0.25, z, 1, 0.0, 0.0, 0.0, 0.0);
		}
	}

	/** Above half health, every {@value #SUMMON_TICKS} ticks, two sentinels join the fight and the roster. */
	static void summon(final Mob mob, final ServerLevel level) {
		if (!due(mob, SUMMON_TICKS) || mob.getHealth() * 2.0F <= mob.getMaxHealth()) {
			return;
		}
		int alive = level.getEntitiesOfClass(Mob.class, mob.getBoundingBox().inflate(40.0), m -> m.isAlive() && m.entityTags().contains(SUMMON_TAG)).size();
		RuinData data = RuinData.get(level);
		BlockPos core = data.coreOf(mob.getUUID());
		RuinData.Entry entry = core == null ? null : data.entry(core);
		for (int i = 0; i < SUMMON_COUNT && alive + i < SUMMON_CAP; i++) {
			double angle = (Math.PI * 2.0) * (i + level.getRandom().nextDouble()) / SUMMON_COUNT;
			Vec3 at = mob.position().add(Math.cos(angle) * 3.0, 0.0, Math.sin(angle) * 3.0);
			Mob summoned = sentinel.spawn(level, at);
			if (summoned != null) {
				summoned.addTag(SUMMON_TAG);
				RuinMobs.markSummoned(summoned);
				if (entry != null) {
					entry.addMob(summoned.getUUID());
				}
			}
		}
	}
}
