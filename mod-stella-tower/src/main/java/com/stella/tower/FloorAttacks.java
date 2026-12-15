package com.stella.tower;

import java.util.List;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Telegraphed elemental attacks for Floor Elites and ordinary Floor Bosses.
 * <p>
 * Each {@link TowerElement} maps to one repeatable {@link EliteSignature} with a distinct warning
 * particle and a fixed damage footprint. Ordinary Floor Bosses alternate between {@link BossAttack#A}
 * and {@link BossAttack#B} in strict A-B-A-B order.
 */
public final class FloorAttacks {
	public static final int ELITE_TELEGRAPH_TICKS = 20;
	public static final int ELITE_COOLDOWN_TICKS = 60;
	public static final double ELITE_RANGE = 12.0;
	public static final double ELITE_FOOTPRINT_HEIGHT = 2.5;
	public static final float ELITE_MIN_DAMAGE = 4.0F;

	public static final int BOSS_INITIAL_DELAY_TICKS = 10;
	public static final int BOSS_TELEGRAPH_TICKS = 20;
	public static final int BOSS_COOLDOWN_TICKS = 30;
	public static final int BOSS_ESCALATED_COOLDOWN_TICKS = 20;
	public static final double BOSS_RANGE = 16.0;
	public static final double BOSS_FOOTPRINT_HEIGHT = 3.0;
	public static final float BOSS_MIN_DAMAGE = 6.0F;

	private FloorAttacks() {
	}

	/** One elemental signature attack per {@link TowerElement}, each with a distinct warning and fixed footprint. */
	public enum EliteSignature {
		EMBER_RING(TowerElement.FIRE, ParticleTypes.FLAME, 3.0, 1.15F),
		FROST_SPIKE(TowerElement.ICE, ParticleTypes.SNOWFLAKE, 2.75, 1.10F),
		TIDAL_SURGE(TowerElement.WATER, ParticleTypes.SPLASH, 3.25, 1.05F),
		ARC_STRIKE(TowerElement.LIGHTNING, ParticleTypes.ELECTRIC_SPARK, 2.5, 1.25F),
		GALE_BURST(TowerElement.WIND, ParticleTypes.CLOUD, 3.5, 1.00F),
		VOID_RIFT(TowerElement.VOID, ParticleTypes.PORTAL, 2.75, 1.20F),
		SOLAR_FLARE(TowerElement.HOLY, ParticleTypes.END_ROD, 3.0, 1.15F),
		UMBRAL_PULSE(TowerElement.DARK, ParticleTypes.SQUID_INK, 3.0, 1.15F);

		private final TowerElement element;
		private final ParticleOptions warningParticle;
		private final double radius;
		private final float damageScale;

		EliteSignature(final TowerElement element, final ParticleOptions warningParticle, final double radius, final float damageScale) {
			this.element = element;
			this.warningParticle = warningParticle;
			this.radius = radius;
			this.damageScale = damageScale;
		}

		public TowerElement element() {
			return this.element;
		}

		public ParticleOptions warningParticle() {
			return this.warningParticle;
		}

		public double radius() {
			return this.radius;
		}

		public float damageScale() {
			return this.damageScale;
		}

		public static EliteSignature forElement(final TowerElement element) {
			return switch (element) {
				case FIRE -> EMBER_RING;
				case ICE -> FROST_SPIKE;
				case WATER -> TIDAL_SURGE;
				case LIGHTNING -> ARC_STRIKE;
				case WIND -> GALE_BURST;
				case VOID -> VOID_RIFT;
				case HOLY -> SOLAR_FLARE;
				case DARK -> UMBRAL_PULSE;
			};
		}
	}

	/** The two alternating telegraphed attacks of an ordinary Floor Boss. */
	public enum BossAttack {
		A(ParticleTypes.CRIT, 3.5, 1.25F),
		B(ParticleTypes.SOUL_FIRE_FLAME, 4.25, 1.35F);

		private final ParticleOptions accentParticle;
		private final double radius;
		private final float damageScale;

		BossAttack(final ParticleOptions accentParticle, final double radius, final float damageScale) {
			this.accentParticle = accentParticle;
			this.radius = radius;
			this.damageScale = damageScale;
		}

		public ParticleOptions accentParticle() {
			return this.accentParticle;
		}

		public double radius() {
			return this.radius;
		}

		public float damageScale() {
			return this.damageScale;
		}

		public BossAttack next() {
			return this == A ? B : A;
		}
	}

	/** Emits a ring of warning particles marking a fixed circular footprint on the ground. */
	public static void emitWarning(final ServerLevel level, final Vec3 center, final double radius, final ParticleOptions particle) {
		int points = 12;
		for (int i = 0; i < points; i++) {
			double angle = (Math.PI * 2.0 * i) / points;
			double px = center.x + Math.cos(angle) * radius;
			double pz = center.z + Math.sin(angle) * radius;
			level.sendParticles(particle, px, center.y + 0.15, pz, 1, 0.05, 0.05, 0.05, 0.01);
		}
		level.sendParticles(particle, center.x, center.y + 0.3, center.z, 3, 0.2, 0.1, 0.2, 0.02);
	}

	/** Emits warning particles for a boss attack, using distinct perimeter patterns for Attack A and Attack B. */
	public static void emitBossWarning(final ServerLevel level, final Vec3 center, final TowerElement element, final BossAttack attack) {
		ParticleOptions elemental = EliteSignature.forElement(element).warningParticle();
		emitWarning(level, center, attack.radius(), elemental);
		if (attack == BossAttack.A) {
			for (int i = 0; i < 4; i++) {
				double angle = (Math.PI * 0.5) * i;
				double px = center.x + Math.cos(angle) * attack.radius();
				double pz = center.z + Math.sin(angle) * attack.radius();
				level.sendParticles(attack.accentParticle(), px, center.y + 0.4, pz, 2, 0.1, 0.1, 0.1, 0.02);
			}
		} else {
			emitWarning(level, center, attack.radius() * 0.6, attack.accentParticle());
		}
	}

	/** Resolves an elite's elemental signature against living targets inside the fixed footprint. */
	public static int resolveEliteSignature(final ServerLevel level, final Mob attacker, final Vec3 center, final EliteSignature signature) {
		double radius = signature.radius();
		level.sendParticles(signature.warningParticle(), center.x, center.y + 0.5, center.z, 18, radius * 0.4, 0.35, radius * 0.4, 0.08);
		float damage = Math.max(ELITE_MIN_DAMAGE, baseAttackDamage(attacker) * signature.damageScale());
		int hits = 0;
		for (LivingEntity victim : targetsInFootprint(level, attacker, center, radius, ELITE_FOOTPRINT_HEIGHT)) {
			if (victim.hurtServer(level, level.damageSources().mobAttack(attacker), damage)) {
				applyElementalRider(victim, signature.element());
				hits++;
			}
		}
		return hits;
	}

	/** Resolves an ordinary floor boss's telegraphed attack against living targets inside the fixed footprint. */
	public static int resolveBossAttack(final ServerLevel level, final Mob boss, final Vec3 center, final TowerElement element,
			final BossAttack attack, final boolean escalated) {
		double radius = attack.radius();
		ParticleOptions elemental = EliteSignature.forElement(element).warningParticle();
		level.sendParticles(elemental, center.x, center.y + 0.6, center.z, 24, radius * 0.45, 0.4, radius * 0.45, 0.1);
		level.sendParticles(attack.accentParticle(), center.x, center.y + 0.8, center.z, 8, radius * 0.3, 0.3, radius * 0.3, 0.08);
		if (attack == BossAttack.B) {
			level.sendParticles(ParticleTypes.EXPLOSION, center.x, center.y + 0.8, center.z, 4, radius * 0.25, 0.25, radius * 0.25, 0.04);
		}
		float scale = attack.damageScale() * (escalated ? 1.2F : 1.0F);
		float damage = Math.max(BOSS_MIN_DAMAGE, baseAttackDamage(boss) * scale);
		int hits = 0;
		for (LivingEntity victim : targetsInFootprint(level, boss, center, radius, BOSS_FOOTPRINT_HEIGHT)) {
			if (victim.hurtServer(level, level.damageSources().mobAttack(boss), damage)) {
				applyElementalRider(victim, element);
				hits++;
			}
		}
		return hits;
	}

	/** Whether a position lies within the fixed horizontal radius and vertical tolerance of a footprint. */
	public static boolean insideFootprint(final Vec3 point, final Vec3 center, final double radius, final double height) {
		double dx = point.x - center.x;
		double dz = point.z - center.z;
		double dy = Math.abs(point.y - center.y);
		return (dx * dx + dz * dz) <= (radius * radius) && dy <= height;
	}

	private static List<LivingEntity> targetsInFootprint(final ServerLevel level, final Mob attacker, final Vec3 center,
			final double radius, final double height) {
		AABB box = new AABB(
			center.x - radius, center.y - height, center.z - radius,
			center.x + radius, center.y + height, center.z + radius
		);
		return level.getEntitiesOfClass(LivingEntity.class, box, candidate -> {
			if (candidate == attacker || !candidate.isAlive() || candidate.isSpectator()) {
				return false;
			}
			if (candidate instanceof Player player && player.isCreative()) {
				return false;
			}
			// Do not damage fellow tower mobs unless explicitly targeted by the attacker.
			if (TowerMobs.stateOf(candidate) != null && candidate != attacker.getTarget()) {
				return false;
			}
			return insideFootprint(candidate.position(), center, radius, height);
		});
	}

	private static float baseAttackDamage(final Mob mob) {
		if (mob.getAttributes().hasAttribute(Attributes.ATTACK_DAMAGE)) {
			return (float) mob.getAttributeValue(Attributes.ATTACK_DAMAGE);
		}
		return ELITE_MIN_DAMAGE;
	}

	private static void applyElementalRider(final LivingEntity victim, final TowerElement element) {
		switch (element) {
			case FIRE -> victim.igniteForSeconds(2);
			case ICE -> victim.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 40, 0));
			case DARK -> victim.addEffect(new MobEffectInstance(MobEffects.DARKNESS, 40, 0));
			default -> {
			}
		}
	}
}
