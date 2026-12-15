package com.stella.villages.patrol;

import com.stella.villages.McStellaVillages;
import com.stella.villages.network.BossTelegraphPayload;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.golem.AbstractGolem;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.npc.villager.AbstractVillager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;

/**
 * Astral Archivist: support and crowd-control abilities for the Village Mage.
 * - Celestial Mend: every 6s (120t), heals the most injured nearby ally within 12 blocks for 15% max HP.
 * - Sanctuary Seal: every 24s (480t) when hostiles are near, projects an 8-block protective circle granting Resistance I for 6s.
 * - Astral Snare: every 12s (240t), slows approaching hostiles within 10 blocks (Slowness II for 4s).
 * - Starlight Renewal: regenerates 2% max HP/sec.
 */
public final class AstralArchivist {
	public static final long CELESTIAL_MEND_INTERVAL_TICKS = 120L;
	public static final double CELESTIAL_MEND_RANGE = 12.0;
	public static final float CELESTIAL_MEND_HEAL_FRACTION = 0.15F;

	public static final long SANCTUARY_SEAL_INTERVAL_TICKS = 480L;
	public static final double SANCTUARY_SEAL_HOSTILE_RANGE = 16.0;
	public static final float SANCTUARY_SEAL_RADIUS = 8.0F;
	public static final int SANCTUARY_SEAL_COLOR = 0x94E2BE;
	public static final int SANCTUARY_SEAL_DURATION_TICKS = 120;

	public static final long ASTRAL_SNARE_INTERVAL_TICKS = 240L;
	public static final double ASTRAL_SNARE_RANGE = 10.0;
	public static final int ASTRAL_SNARE_DURATION_TICKS = 80;

	public static final long STARLIGHT_RENEWAL_INTERVAL_TICKS = 20L;
	public static final float STARLIGHT_RENEWAL_HEAL_FRACTION = 0.02F;

	private static final DustParticleOptions INDIGO_DUST = new DustParticleOptions(0x2E2A78, 0.9F);

	private AstralArchivist() {
	}

	public static void tick(final ServerLevel level, final long tick, final Collection<Mob> members) {
		boolean renewalTick = tick % STARLIGHT_RENEWAL_INTERVAL_TICKS == 0L;
		boolean mendTick = tick % CELESTIAL_MEND_INTERVAL_TICKS == 0L;
		boolean snareTick = tick % ASTRAL_SNARE_INTERVAL_TICKS == 0L;
		boolean sealTick = tick % SANCTUARY_SEAL_INTERVAL_TICKS == 0L;
		if (!renewalTick && !mendTick && !snareTick && !sealTick) {
			return;
		}

		for (Mob member : members) {
			if (member.level() != level || !member.isAlive()
				|| PatrolState.role(member) != PatrolState.Role.VILLAGE_WITCH) {
				continue;
			}
			if (renewalTick && member.getHealth() < member.getMaxHealth()) {
				member.heal(member.getMaxHealth() * STARLIGHT_RENEWAL_HEAL_FRACTION);
			}
			if (mendTick) {
				castCelestialMend(level, member);
			}
			if (snareTick) {
				castAstralSnare(level, member);
			}
			if (sealTick) {
				castSanctuarySeal(level, member);
			}
		}
	}

	private static void castCelestialMend(final ServerLevel level, final Mob mage) {
		UUID villageId = PatrolState.villageId(mage);
		double rangeSqr = CELESTIAL_MEND_RANGE * CELESTIAL_MEND_RANGE;
		AABB box = mage.getBoundingBox().inflate(CELESTIAL_MEND_RANGE);
		LivingEntity mostInjured = null;
		float lowestRatio = 1.0F;

		for (LivingEntity candidate : level.getEntitiesOfClass(LivingEntity.class, box, LivingEntity::isAlive)) {
			if (!isFriendlyAlly(level, villageId, candidate)) {
				continue;
			}
			if (mage.distanceToSqr(candidate) > rangeSqr) {
				continue;
			}
			float maxHp = candidate.getMaxHealth();
			if (maxHp <= 0.0F || candidate.getHealth() >= maxHp) {
				continue;
			}
			float ratio = candidate.getHealth() / maxHp;
			if (ratio < lowestRatio) {
				lowestRatio = ratio;
				mostInjured = candidate;
			}
		}

		if (mostInjured == null) {
			return;
		}

		float heal = mostInjured.getMaxHealth() * CELESTIAL_MEND_HEAL_FRACTION;
		mostInjured.heal(heal);
		level.sendParticles(
			ParticleTypes.END_ROD,
			mostInjured.getX(), mostInjured.getY() + mostInjured.getBbHeight() * 0.7, mostInjured.getZ(),
			8, 0.4, 0.4, 0.4, 0.02
		);
		McStellaVillages.LOGGER.info(
			"[BEHAVIOR] mod={} event=celestial_mend mage={} target={} heal={}",
			McStellaVillages.MOD_ID, mage.getUUID(), mostInjured.getUUID(), heal
		);
	}

	private static void castSanctuarySeal(final ServerLevel level, final Mob mage) {
		double hostileRangeSqr = SANCTUARY_SEAL_HOSTILE_RANGE * SANCTUARY_SEAL_HOSTILE_RANGE;
		AABB hostileBox = mage.getBoundingBox().inflate(SANCTUARY_SEAL_HOSTILE_RANGE);
		boolean hostileNear = !level.getEntitiesOfClass(
			Mob.class, hostileBox,
			candidate -> isHostile(candidate) && mage.distanceToSqr(candidate) <= hostileRangeSqr
		).isEmpty();
		if (!hostileNear) {
			return;
		}

		BossTelegraphPayload.sendToNearby(
			level,
			BossTelegraphPayload.SHAPE_CIRCLE,
			mage.position(),
			SANCTUARY_SEAL_RADIUS,
			SANCTUARY_SEAL_COLOR,
			SANCTUARY_SEAL_DURATION_TICKS,
			BossTelegraphPayload.NO_ANCHOR
		);

		UUID villageId = PatrolState.villageId(mage);
		double sealRangeSqr = SANCTUARY_SEAL_RADIUS * SANCTUARY_SEAL_RADIUS;
		AABB allyBox = mage.getBoundingBox().inflate(SANCTUARY_SEAL_RADIUS);
		int buffed = 0;
		for (LivingEntity ally : level.getEntitiesOfClass(LivingEntity.class, allyBox, LivingEntity::isAlive)) {
			if (!isFriendlyAlly(level, villageId, ally) || mage.distanceToSqr(ally) > sealRangeSqr) {
				continue;
			}
			ally.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, SANCTUARY_SEAL_DURATION_TICKS, 0, true, true));
			buffed++;
		}
		McStellaVillages.LOGGER.info(
			"[BEHAVIOR] mod={} event=sanctuary_seal mage={} buffed={}",
			McStellaVillages.MOD_ID, mage.getUUID(), buffed
		);
	}

	private static void castAstralSnare(final ServerLevel level, final Mob mage) {
		double snareRangeSqr = ASTRAL_SNARE_RANGE * ASTRAL_SNARE_RANGE;
		AABB box = mage.getBoundingBox().inflate(ASTRAL_SNARE_RANGE);
		List<Mob> hostiles = level.getEntitiesOfClass(
			Mob.class, box,
			candidate -> isHostile(candidate) && mage.distanceToSqr(candidate) <= snareRangeSqr
		);
		if (hostiles.isEmpty()) {
			return;
		}
		for (Mob hostile : hostiles) {
			hostile.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, ASTRAL_SNARE_DURATION_TICKS, 1));
			level.sendParticles(
				INDIGO_DUST,
				hostile.getX(), hostile.getY() + hostile.getBbHeight() * 0.5, hostile.getZ(),
				6, 0.35, 0.35, 0.35, 0.0
			);
		}
		McStellaVillages.LOGGER.info(
			"[BEHAVIOR] mod={} event=astral_snare mage={} snared={}",
			McStellaVillages.MOD_ID, mage.getUUID(), hostiles.size()
		);
	}

	private static boolean isFriendlyAlly(final ServerLevel level, final UUID villageId, final LivingEntity entity) {
		if (entity instanceof AbstractVillager || entity instanceof AbstractGolem) {
			return true;
		}
		if (entity instanceof Mob mob) {
			return PatrolState.isMarked(mob) || mob.entityTags().contains(PatrolDefendTargetGoal.FRIENDLY_PATROL_TAG);
		}
		if (entity instanceof Player player) {
			return !player.isSpectator() && (villageId == null || !PatrolService.hasThreat(level, villageId, player.getUUID()));
		}
		return false;
	}

	private static boolean isHostile(final Mob mob) {
		return mob.isAlive()
			&& mob instanceof Enemy
			&& !PatrolState.isMarked(mob)
			&& !mob.entityTags().contains(PatrolDefendTargetGoal.FRIENDLY_PATROL_TAG)
			&& !mob.entityTags().contains(VillageWitchSplash.SUMMONED_TAG)
			&& !mob.entityTags().contains(com.stella.mobs.entity.BlueSlime.HARMLESS_TAG);
	}
}
