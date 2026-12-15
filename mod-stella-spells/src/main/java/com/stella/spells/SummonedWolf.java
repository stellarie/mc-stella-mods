package com.stella.spells;

import java.util.EnumSet;
import java.util.List;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.FollowOwnerGoal;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.target.OwnerHurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.OwnerHurtTargetGoal;
import net.minecraft.world.entity.animal.chicken.Chicken;
import net.minecraft.world.entity.animal.cow.Cow;
import net.minecraft.world.entity.animal.pig.Pig;
import net.minecraft.world.entity.animal.sheep.Sheep;
import net.minecraft.world.entity.animal.wolf.Wolf;
import net.minecraft.world.entity.npc.villager.AbstractVillager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * The wolf Summon Wolf raises: a wolf tamed to its caster. It guards the caster, follows it, carries the tamed
 * elite wolf aura, and can be ridden. It is a new entity type so the ride and the goals need no change to a
 * vanilla wolf, and the wolf renderer draws it. It never sits, never feeds on a farm animal, and never attacks one.
 */
public final class SummonedWolf extends Wolf {
	/** The aura reach, how often it pulses, how long each pulse lasts, and its strength: the tamed elite wolf numbers. */
	public static final double AURA_RADIUS = 8.0;
	public static final int AURA_INTERVAL_TICKS = 40;
	public static final int AURA_TICKS = 80;
	public static final int AURA_AMPLIFIER = 0;
	/** How far from its master a hostile has to stand for the wolf to take it, and how far ahead a rider it bites. */
	public static final double GUARD_RADIUS = 16.0;
	public static final double GUARD_LEASH_RADIUS = 24.0;
	public static final double XP_PICKUP_RADIUS = 2.5;
	public static final float XP_PICKUP_FRACTION = 0.25F;
	private static final int XP_PICKUP_INTERVAL_TICKS = 4;
	public static final double RIDDEN_REACH = 3.0;
	public static final int RIDDEN_BITE_INTERVAL_TICKS = 10;
	private static final double RIDDEN_CONE = 0.5;
	private static final float FOLLOW_START = 5.0F;
	private static final float FOLLOW_STOP = 2.0F;
	private static final double CHASE_SPEED = 1.3;
	private static final double FOLLOW_SPEED = 1.2;
	private static final double SIDE_STEP_SCALE = 0.5;
	private static final double BACK_STEP_SCALE = 0.25;
	public static final double LIFESTEAL_FRACTION = 0.12;
	public static final float OUT_OF_COMBAT_REGEN_FRACTION = 0.03F;
	public static final int OUT_OF_COMBAT_TICKS = 100;
	public static final int STARFANG_INTERVAL = 4;
	public static final int POUNCE_COOLDOWN_TICKS = 160;
	public static final double POUNCE_MIN_RANGE_SQ = 25.0;
	public static final int HOWL_COOLDOWN_TICKS = 400;
	public static final float HOWL_HEAL_FRACTION = 0.10F;
	public static final double ALPHA_CRIT_CHANCE = 0.10;
	public static final float ALPHA_CRIT_MULTIPLIER = 1.5F;

	private int biteCount;
	private int lastCombatTick = -OUT_OF_COMBAT_TICKS;
	private int nextPounceTick;
	private int nextHowlTick = HOWL_COOLDOWN_TICKS;
	private int packSize = 1;
	private boolean alpha;
	private boolean suppressDeathMessage;

	public SummonedWolf(final EntityType<? extends Wolf> type, final Level level) {
		super(type, level);
	}

	void applyCyanCollar() {
		this.applyImplicitComponent(DataComponents.WOLF_COLLAR, DyeColor.CYAN);
	}

	void setPackState(final int size, final boolean isAlpha) {
		this.packSize = Math.max(1, size);
		this.alpha = isAlpha;
	}

	public boolean isAlpha() {
		return this.alpha;
	}

	public int packSize() {
		return this.packSize;
	}

	/** True for the four farm animals a summoned wolf never attacks. */
	public static boolean isFarmAnimal(final Entity entity) {
		return entity instanceof Sheep || entity instanceof Cow || entity instanceof Pig || entity instanceof Chicken;
	}

	@Override
	protected void registerGoals() {
		this.goalSelector.addGoal(1, new FloatGoal(this));
		this.goalSelector.addGoal(2, new MeleeAttackGoal(this, CHASE_SPEED, true));
		this.goalSelector.addGoal(3, new FollowOwnerGoal(this, FOLLOW_SPEED, FOLLOW_START, FOLLOW_STOP));
		this.goalSelector.addGoal(4, new LookAtPlayerGoal(this, Player.class, 8.0F));
		this.goalSelector.addGoal(5, new RandomLookAroundGoal(this));
		this.targetSelector.addGoal(1, new OwnerHurtByTargetGoal(this));
		this.targetSelector.addGoal(2, new OwnerHurtTargetGoal(this));
		this.targetSelector.addGoal(3, new GuardGoal(this));
	}

	@Override
	public boolean canAttack(final LivingEntity target) {
		return !isFarmAnimal(target) && !Friends.isFriend(target) && !(target instanceof AbstractVillager) && super.canAttack(target);
	}

	@Override
	public void setTarget(final @Nullable LivingEntity target) {
		super.setTarget(target != null && !this.canAttack(target) ? null : target);
	}

	@Override
	public boolean wantsToAttack(final LivingEntity target, final LivingEntity owner) {
		if (isFarmAnimal(target) || Friends.isFriend(target) || target instanceof AbstractVillager) {
			return false;
		}
		if (target instanceof OwnableEntity ownable && ownable.getOwnerReference() != null
			&& ownable.getOwnerReference().getUUID().equals(owner.getUUID())) {
			return false;
		}
		return super.wantsToAttack(target, owner);
	}

	@Override
	public @Nullable LivingEntity getOwner() {
		return this.suppressDeathMessage ? null : super.getOwner();
	}

	@Override
	public void die(final DamageSource source) {
		if (this.getOwnerReference() != null) {
			SummonWolf.untrackWolf(this.getOwnerReference().getUUID(), this.getUUID());
		}
		this.suppressDeathMessage = true;
		try {
			super.die(source);
		} finally {
			this.suppressDeathMessage = false;
		}
	}

	@Override
	public void setOrderedToSit(final boolean sit) {
	}

	@Override
	public void setInSittingPose(final boolean sit) {
	}

	@Override
	public boolean isInSittingPose() {
		return false;
	}

	@Override
	public boolean isOrderedToSit() {
		return false;
	}

	@Override
	public InteractionResult mobInteract(final Player player, final InteractionHand hand) {
		if (this.isOwnedBy(player) && hand == InteractionHand.MAIN_HAND && !player.isSecondaryUseActive()
			&& player.getItemInHand(hand).isEmpty()) {
			if (!this.level().isClientSide()) {
				player.startRiding(this);
			}
			return InteractionResult.SUCCESS;
		}
		return super.mobInteract(player, hand);
	}

	@Override
	public @Nullable LivingEntity getControllingPassenger() {
		return this.getFirstPassenger() instanceof Player rider && this.isOwnedBy(rider) ? rider : null;
	}

	@Override
	protected void tickRidden(final Player rider, final Vec3 input) {
		super.tickRidden(rider, input);
		Vec2 look = new Vec2(rider.getXRot() * 0.5F, rider.getYRot());
		this.setRot(look.y, look.x);
		this.yRotO = this.getYRot();
		this.yBodyRot = this.getYRot();
		this.yHeadRot = this.getYRot();
	}

	@Override
	protected Vec3 getRiddenInput(final Player rider, final Vec3 input) {
		double forward = rider.zza < 0.0F ? rider.zza * BACK_STEP_SCALE : rider.zza;
		return new Vec3(rider.xxa * SIDE_STEP_SCALE, 0.0, forward);
	}

	@Override
	protected float getRiddenSpeed(final Player rider) {
		return (float) this.getAttributeValue(Attributes.MOVEMENT_SPEED);
	}

	@Override
	public boolean hurtServer(final ServerLevel level, final DamageSource source, final float amount) {
		boolean hurt = super.hurtServer(level, source, amount);
		if (hurt) {
			this.lastCombatTick = this.tickCount;
		}
		return hurt;
	}

	@Override
	public boolean doHurtTarget(final ServerLevel level, final Entity target) {
		boolean hit = super.doHurtTarget(level, target);
		if (!hit) {
			return false;
		}
		this.lastCombatTick = this.tickCount;
		double baseDamage = this.getAttributeValue(Attributes.ATTACK_DAMAGE);
		double totalDealt = baseDamage;
		ServerPlayer master = this.getOwner() instanceof ServerPlayer player ? player : null;
		double packScale = SummonWolf.packDamageMultiplier(this.packSize);

		// Pack Alpha crit (+10% chance for 1.5x damage -> +0.5x bonus hit).
		if (this.packSize >= SummonWolf.PACK_ALPHA_THRESHOLD && target instanceof LivingEntity living && living.isAlive()
			&& this.getRandom().nextDouble() < ALPHA_CRIT_CHANCE) {
			float critBonus = (float) (baseDamage * (ALPHA_CRIT_MULTIPLIER - 1.0F));
			if (critBonus > 0.0F) {
				living.hurtServer(level, level.damageSources().mobAttack(this), critBonus);
				totalDealt += critBonus;
			}
		}

		// Starfang: every 4th bite deals bonus dual ATK+MATK+DEX scaled damage + Bleed + cyan flare.
		if (++this.biteCount % STARFANG_INTERVAL == 0 && target instanceof LivingEntity living && living.isAlive()) {
			double atk = master != null ? SummonWolf.casterAtkVanilla(master) : 0.0;
			double matk = master != null ? SummonWolf.casterMatkVanilla(master) : 0.0;
			double dex = master != null ? Math.max(0.0, UnbrokenVow.rpgStat(master, "dex")) : 0.0;
			float starfangBonus = (float) ((4.0 + 0.35 * atk + 0.35 * matk + 0.20 * dex) * packScale);
			if (starfangBonus > 0.0F) {
				living.hurtServer(level, level.damageSources().mobAttack(this), starfangBonus);
				totalDealt += starfangBonus;
			}
			SpellStatusApi.bleed(living, 80, 2, this);
			Vec3 pos = living.position().add(0.0, living.getBbHeight() * 0.5, 0.0);
			SpellEffectPayload.sendToNearby(
				level, SpellEffectPayload.KIND_FLARE, "starfang", pos, pos, 1.4F, 0x83DFEA, 12, this.getId() ^ this.tickCount
			);
		}

		// Sustain: 12% lifesteal on damage dealt.
		float heal = (float) (totalDealt * LIFESTEAL_FRACTION);
		if (heal > 0.0F && this.isAlive()) {
			this.heal(heal);
		}
		return true;
	}

	@Override
	public void tick() {
		super.tick();
		if (!(this.level() instanceof ServerLevel level) || !this.isAlive()) {
			return;
		}
		// One-time migration: discard any legacy summoned wolf created before the rebalance.
		if (!this.entityTags().contains(SummonWolf.WOLF_V2_TAG)) {
			if (this.getOwnerReference() != null) {
				SummonWolf.untrackWolf(this.getOwnerReference().getUUID(), this.getUUID());
			}
			this.discard();
			return;
		}
		// 5-minute lifetime countdown.
		Integer remaining = this.getAttached(SummonWolf.REMAINING_TICKS);
		int nextRemaining = (remaining == null ? SummonWolf.DURATION_TICKS : remaining) - 1;
		if (nextRemaining <= 0) {
			level.sendParticles(ParticleTypes.END_ROD, this.getX(), this.getY() + 0.5, this.getZ(), 12, 0.3, 0.3, 0.3, 0.04);
			if (this.getOwnerReference() != null) {
				SummonWolf.untrackWolf(this.getOwnerReference().getUUID(), this.getUUID());
			}
			this.discard();
			return;
		}
		this.setAttached(SummonWolf.REMAINING_TICKS, nextRemaining);
		if (level.getServer().getTickCount() % AURA_INTERVAL_TICKS == 0) {
			pulse(level);
		}
		if (this.tickCount % XP_PICKUP_INTERVAL_TICKS == 0) {
			collectNearbyXp(level);
		}
		if (this.getControllingPassenger() != null && this.tickCount % RIDDEN_BITE_INTERVAL_TICKS == 0) {
			biteAhead(level, this.getControllingPassenger());
		}
		// Out-of-combat regen: 3% max HP/sec after 5s out of combat.
		if (this.tickCount % 20 == 0 && this.tickCount - this.lastCombatTick >= OUT_OF_COMBAT_TICKS
			&& this.getHealth() < this.getMaxHealth()) {
			this.heal(this.getMaxHealth() * OUT_OF_COMBAT_REGEN_FRACTION);
		}
		// Celestial Pounce: every 8s (160t), leap toward target > 5 blocks away with cyan END_ROD trail.
		if (this.tickCount >= this.nextPounceTick && !this.isVehicle()) {
			LivingEntity target = this.getTarget();
			if (target != null && target.isAlive() && this.distanceToSqr(target) > POUNCE_MIN_RANGE_SQ) {
				Vec3 dir = target.position().subtract(this.position());
				Vec3 flat = new Vec3(dir.x, 0.0, dir.z);
				if (flat.lengthSqr() > 1.0E-4) {
					flat = flat.normalize();
					this.setDeltaMovement(flat.x * 1.15, 0.42, flat.z * 1.15);
					this.needsSync = true;
					this.nextPounceTick = this.tickCount + POUNCE_COOLDOWN_TICKS;
					level.sendParticles(ParticleTypes.END_ROD, this.getX(), this.getY() + 0.5, this.getZ(), 10, 0.3, 0.2, 0.3, 0.04);
				}
			}
		}
		// Pack Alpha Coordinated Howl every 20s (400t) when >= 4 active wolves.
		if (this.alpha && this.packSize >= SummonWolf.PACK_ALPHA_THRESHOLD && this.tickCount >= this.nextHowlTick) {
			this.nextHowlTick = this.tickCount + HOWL_COOLDOWN_TICKS;
			if (this.getOwnerReference() != null) {
				List<SummonedWolf> pack = SummonWolf.findAll(level.getServer(), this.getOwnerReference().getUUID());
				for (SummonedWolf member : pack) {
					member.heal(member.getMaxHealth() * HOWL_HEAL_FRACTION);
				}
				Vec3 pos = this.position().add(0.0, 0.6, 0.0);
				level.playSound(null, pos.x, pos.y, pos.z, SoundEvents.AMETHYST_BLOCK_CHIME, this.getSoundSource(), 1.2F, 1.1F);
				SpellEffectPayload.sendToNearby(
					level, SpellEffectPayload.KIND_SHOCKWAVE, "coordinated_howl", pos, pos, 6.0F, 0xD6AE61, 16, this.getId() ^ this.tickCount
				);
			}
		}
		// Subtle astral shimmer + Alpha golden halo.
		if (this.tickCount % 15 == 0) {
			level.sendParticles(ParticleTypes.END_ROD, this.getX(), this.getY() + 0.5, this.getZ(), 1, 0.25, 0.2, 0.25, 0.01);
		}
		if (this.alpha && this.tickCount % 10 == 0) {
			level.sendParticles(ParticleTypes.END_ROD, this.getX(), this.getY() + this.getBbHeight() + 0.35, this.getZ(), 2, 0.18, 0.04, 0.18, 0.005);
		}
	}

	// Collect nearby XP orbs and grant 25% of their value to the online summoner in the same level.
	private void collectNearbyXp(final ServerLevel level) {
		if (!(this.getOwner() instanceof ServerPlayer owner) || owner.level() != level) {
			return;
		}
		List<ExperienceOrb> orbs = level.getEntitiesOfClass(
			ExperienceOrb.class,
			this.getBoundingBox().inflate(XP_PICKUP_RADIUS),
			orb -> !orb.isRemoved()
		);
		for (ExperienceOrb orb : orbs) {
			int gained = Math.max(1, Math.round(orb.getValue() * XP_PICKUP_FRACTION));
			owner.giveExperiencePoints(gained);
			level.playSound(
				null, this.getX(), this.getY(), this.getZ(),
				SoundEvents.EXPERIENCE_ORB_PICKUP, this.getSoundSource(), 0.15F, 0.9F + this.getRandom().nextFloat() * 0.2F
			);
			orb.discard();
		}
	}

	// Every two seconds: hostiles near the wolf are slowed and weakened, allies near it are sped and strengthened.
	private void pulse(final ServerLevel level) {
		List<LivingEntity> around = level.getEntitiesOfClass(LivingEntity.class, this.getBoundingBox().inflate(AURA_RADIUS),
			other -> other.isAlive() && other.distanceToSqr(this) <= AURA_RADIUS * AURA_RADIUS);
		for (LivingEntity other : around) {
			if (Friends.isFoe(other)) {
				other.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, AURA_TICKS, AURA_AMPLIFIER), this);
				other.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, AURA_TICKS, AURA_AMPLIFIER), this);
			} else if (isAlly(other)) {
				other.addEffect(new MobEffectInstance(MobEffects.SPEED, AURA_TICKS, AURA_AMPLIFIER), this);
				other.addEffect(new MobEffectInstance(MobEffects.STRENGTH, AURA_TICKS, AURA_AMPLIFIER), this);
			}
		}
	}

	private static boolean isAlly(final LivingEntity other) {
		return other instanceof Wolf
			|| other instanceof Player player && !player.isSpectator()
			|| other instanceof OwnableEntity ownable && ownable.getOwnerReference() != null;
	}

	// A rider steers; the wolf bites the hostile in front of the rider, never a farm animal.
	private void biteAhead(final ServerLevel level, final LivingEntity rider) {
		Vec3 look = rider.getLookAngle();
		Vec3 forward = new Vec3(look.x, 0.0, look.z);
		if (forward.lengthSqr() < 1.0E-4) {
			return;
		}
		forward = forward.normalize();
		Mob best = null;
		double bestDistance = Double.MAX_VALUE;
		for (Mob foe : level.getEntitiesOfClass(Mob.class, this.getBoundingBox().inflate(RIDDEN_REACH))) {
			if (foe == this || !foe.isAlive() || !Friends.isFoe(foe) || isFarmAnimal(foe)) {
				continue;
			}
			Vec3 offset = foe.position().subtract(this.position());
			double distance = offset.length();
			Vec3 flat = new Vec3(offset.x, 0.0, offset.z);
			if (distance > RIDDEN_REACH + foe.getBbWidth() || flat.lengthSqr() < 1.0E-6 || flat.normalize().dot(forward) < RIDDEN_CONE) {
				continue;
			}
			if (distance < bestDistance) {
				bestDistance = distance;
				best = foe;
			}
		}
		if (best != null) {
			this.doHurtTarget(level, best);
		}
	}

	/** The hostile this wolf takes for its master now, or null: within the guard radius of the master, never a farm animal or ally. */
	@Nullable Mob guardTarget() {
		if (!(this.getOwner() instanceof ServerPlayer master) || this.isVehicle() || master.level() != this.level()) {
			return null;
		}
		Mob best = null;
		double bestDistance = Double.MAX_VALUE;
		for (Mob foe : this.level().getEntitiesOfClass(Mob.class, master.getBoundingBox().inflate(GUARD_RADIUS))) {
			if (foe == this || !foe.isAlive() || !Friends.isFoe(foe) || isFarmAnimal(foe)
				|| foe instanceof AbstractVillager || foe.distanceTo(master) > GUARD_RADIUS) {
				continue;
			}
			if (foe instanceof OwnableEntity ownable && ownable.getOwnerReference() != null
				&& ownable.getOwnerReference().getUUID().equals(master.getUUID())) {
				continue;
			}
			double distance = foe.distanceToSqr(this);
			if (distance < bestDistance) {
				bestDistance = distance;
				best = foe;
			}
		}
		return best;
	}

	/** A foe is worth keeping while it lives and stays near the master. */
	boolean stillGuarded(final LivingEntity foe) {
		return foe.isAlive() && this.getOwner() instanceof ServerPlayer master && master.level() == foe.level()
			&& foe.distanceTo(master) <= GUARD_LEASH_RADIUS && !isFarmAnimal(foe) && !Friends.isFriend(foe);
	}

	private static final class GuardGoal extends Goal {
		private final SummonedWolf wolf;
		private @Nullable Mob found;

		GuardGoal(final SummonedWolf wolf) {
			this.wolf = wolf;
			this.setFlags(EnumSet.of(Flag.TARGET));
		}

		@Override
		public boolean canUse() {
			this.found = this.wolf.getTarget() == null ? this.wolf.guardTarget() : null;
			return this.found != null;
		}

		@Override
		public void start() {
			this.wolf.setTarget(this.found);
		}

		@Override
		public boolean canContinueToUse() {
			LivingEntity target = this.wolf.getTarget();
			return target != null && !this.wolf.isVehicle() && this.wolf.stillGuarded(target);
		}

		@Override
		public void stop() {
			this.wolf.setTarget(null);
		}
	}
}
