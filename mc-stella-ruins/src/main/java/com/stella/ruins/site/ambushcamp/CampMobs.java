package com.stella.ruins.site.ambushcamp;

import com.stella.ruins.StellaRuins;
import com.stella.ruins.world.BossAttackCycle;
import com.stella.ruins.world.MobAbility;
import com.stella.ruins.world.RuinMobKind;
import com.stella.ruins.world.RuinMobs;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.DyedItemColor;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.phys.AABB;

/**
 * The three themed mobs of the camp, the loot tables the camp owns, and the Chief's hiding and reveal.
 * <p>
 * The Chief spawns without gear and invisible, with no AI, so he stands where he hid. A player within
 * {@link #REVEAL_RADIUS} blocks, or a hit on him, reveals him. The reveal gives him his hood and axe, calls every
 * mob of his own run near him onto the player, sends up a flare from each lookout, and starts the reinforcement timer.
 */
public final class CampMobs {
	public static final ResourceKey<LootTable> VAULT_LOOT = table("chests/ambush_camp");
	public static final ResourceKey<LootTable> BANDIT_DROPS = table("entities/bandit");
	public static final ResourceKey<LootTable> LOOKOUT_DROPS = table("entities/lookout");
	public static final ResourceKey<LootTable> CHIEF_DROPS = table("entities/bandit_chief");

	public static final String TAG_HIDDEN = "mod-stella-ruins.hidden";
	public static final String TAG_REVEALED = "mod-stella-ruins.revealed";
	/** A player this close, in blocks, finds the Chief. */
	public static final double REVEAL_RADIUS = 4.0;
	/** The mobs within this many blocks of the Chief hear his call. */
	public static final double CALL_RADIUS = 48.0;
	public static final float CHIEF_SCALE = 1.2F;
	public static final double CHIEF_HEALTH = 5.0;
	/** The brown of the bandit's leather hood. */
	public static final int HOOD_COLOR = 0x6B4423;
	public static final int CHIEF_HOOD_COLOR = 0x4A1F14;
	/** Telegraph duration of the Chief's rally in ticks (within 18 to 25 ticks). */
	public static final int RALLY_TELEGRAPH_TICKS = BossAttackCycle.DEFAULT_TELEGRAPH_TICKS;
	/** Recovery duration after a rally completes or is interrupted, in ticks. */
	public static final int RALLY_RECOVERY_TICKS = 60;
	/** Bounded duration of the rally buff applied to eligible allies, in ticks. */
	public static final int RALLY_BUFF_DURATION_TICKS = 120;
	/** Fixed non-stacking amplifier of the rally buff. */
	public static final int RALLY_BUFF_AMPLIFIER = 0;
	/** Radius in blocks within which eligible encounter allies receive the Chief's rally. */
	public static final double RALLY_RADIUS = 24.0;
	/** Minimum unblocked damage taken during the telegraph to interrupt the rally. */
	public static final float RALLY_INTERRUPT_MIN_DAMAGE = 1.0F;

	public static RuinMobKind BANDIT;
	public static RuinMobKind LOOKOUT;
	public static RuinMobKind CHIEF;
	private static boolean hooked;
	private static int flares;
	private static int ralliesCompleted;
	private static int ralliesInterrupted;
	private static final Map<UUID, RallyState> RALLIES = new ConcurrentHashMap<>();

	static {
		BossAttackCycle.registerCleanupListener(RALLIES::remove);
	}

	private static final class RallyState {
		BossAttackCycle.State state;
		int stateStartTick;
		int phaseEndTick;
		boolean resolved;

		RallyState(final int nowTick) {
			this.state = BossAttackCycle.State.TELEGRAPH;
			this.stateStartTick = nowTick;
			this.phaseEndTick = nowTick + RALLY_TELEGRAPH_TICKS;
		}
	}

	private CampMobs() {
	}

	private static ResourceKey<LootTable> table(final String path) {
		return ResourceKey.create(Registries.LOOT_TABLE, Identifier.fromNamespaceAndPath(StellaRuins.MOD_ID, path));
	}

	public static void register() {
		BANDIT = RuinMobKind.builder("bandit")
			.base(EntityTypes.VINDICATOR)
			.gear(EquipmentSlot.MAINHAND, () -> new ItemStack(Items.IRON_AXE))
			.gear(EquipmentSlot.HEAD, () -> hood(HOOD_COLOR))
			.drops(BANDIT_DROPS)
			.register();
		LOOKOUT = RuinMobKind.builder("lookout")
			.base(EntityTypes.SKELETON)
			.gear(EquipmentSlot.MAINHAND, () -> new ItemStack(Items.BOW))
			.gear(EquipmentSlot.HEAD, () -> new ItemStack(Items.LEATHER_HELMET))
			.drops(LOOKOUT_DROPS)
			.register();
		CHIEF = RuinMobKind.builder("bandit_chief")
			.base(EntityTypes.VINDICATOR)
			.scale(CHIEF_SCALE)
			.health(CHIEF_HEALTH)
			.boss(true)
			.ability(new MobAbility() {
				@Override
				public void tick(final Mob mob, final ServerLevel level) {
					if (isHidden(mob)) {
						for (ServerPlayer player : level.players()) {
							if (!player.isSpectator() && player.isAlive() && player.distanceTo(mob) <= REVEAL_RADIUS) {
								reveal(mob, player);
								return;
							}
						}
						return;
					}
					tickRally(mob, level);
				}
			})
			.drops(CHIEF_DROPS)
			.register();
		if (!hooked) {
			hooked = true;
			ServerLivingEntityEvents.AFTER_DAMAGE.register(CampMobs::onDamage);
			ServerLivingEntityEvents.AFTER_DEATH.register(CampMobs::onDeath);
		}
	}

	private static ItemStack hood(final int color) {
		ItemStack stack = new ItemStack(Items.LEATHER_HELMET);
		stack.set(DataComponents.DYED_COLOR, new DyedItemColor(color));
		return stack;
	}

	/** How many flares lookouts fired since the game began. Tests read it, because a particle and a sound cannot be observed. */
	public static int flaresFired() {
		return flares;
	}

	/** How many rallies the Chief completed since the game began. */
	public static int ralliesCompleted() {
		return ralliesCompleted;
	}

	/** How many rallies were interrupted during telegraph since the game began. */
	public static int ralliesInterrupted() {
		return ralliesInterrupted;
	}

	/** Current rally lifecycle state for {@code chief}. */
	public static BossAttackCycle.State rallyState(final Mob chief) {
		RallyState state = RALLIES.get(chief.getUUID());
		return state == null ? BossAttackCycle.State.IDLE : state.state;
	}

	/** Remaining ticks in the Chief's current rally telegraph or recovery phase, or 0 when idle. */
	public static int rallyRemainingTicks(final Mob chief) {
		RallyState state = RALLIES.get(chief.getUUID());
		if (state == null) {
			return 0;
		}
		return Math.max(0, state.phaseEndTick - chief.tickCount);
	}

	/** Releases any tracked rally state for {@code chief}. */
	public static void releaseRally(final Mob chief) {
		RALLIES.remove(chief.getUUID());
	}

	/** True when {@code candidate} is a living camp ally from the same encounter within {@link #RALLY_RADIUS}. */
	public static boolean isEligibleRallyAlly(final Mob chief, final Mob candidate) {
		if (candidate == chief || !candidate.isAlive() || candidate.isRemoved()) {
			return false;
		}
		if (!RuinMobs.isRuinMob(candidate) || !RuinMobs.sameCore(candidate, chief)) {
			return false;
		}
		RuinMobKind kind = RuinMobs.kindOf(candidate);
		if (kind != BANDIT && kind != LOOKOUT) {
			return false;
		}
		return candidate.distanceToSqr(chief) <= RALLY_RADIUS * RALLY_RADIUS;
	}

	/** Begins a telegraphed rally if {@code chief} is revealed, idle, and has at least one eligible ally nearby. */
	public static boolean startRally(final Mob chief, final ServerLevel level) {
		if (!chief.isAlive() || chief.isRemoved() || isHidden(chief) || !isChief(chief)) {
			return false;
		}
		if (RALLIES.containsKey(chief.getUUID())) {
			return false;
		}
		if (eligibleRallyAllies(chief, level).isEmpty()) {
			return false;
		}
		RallyState next = new RallyState(chief.tickCount);
		if (RALLIES.putIfAbsent(chief.getUUID(), next) != null) {
			return false;
		}
		emitRallyTelegraph(level, chief, true);
		return true;
	}

	/** Advances the Chief's interruptible rally state machine, starting a new rally when idle in combat. */
	public static void tickRally(final Mob chief, final ServerLevel level) {
		UUID id = chief.getUUID();
		if (!chief.isAlive() || chief.isRemoved() || isHidden(chief)) {
			RALLIES.remove(id);
			return;
		}
		RallyState state = RALLIES.get(id);
		if (state == null) {
			LivingEntity target = chief.getTarget();
			if (target != null && target.isAlive()) {
				startRally(chief, level);
			}
			return;
		}
		int now = chief.tickCount;
		switch (state.state) {
			case TELEGRAPH -> {
				if (now >= state.phaseEndTick) {
					if (!state.resolved) {
						state.resolved = true;
						resolveRally(chief, level);
					}
					state.state = BossAttackCycle.State.RECOVERY;
					state.stateStartTick = now;
					state.phaseEndTick = now + RALLY_RECOVERY_TICKS;
				} else {
					emitRallyTelegraph(level, chief, false);
				}
			}
			case RECOVERY -> {
				if (now >= state.phaseEndTick) {
					RALLIES.remove(id);
				}
			}
			default -> RALLIES.remove(id);
		}
	}

	/** Cancels an active rally telegraph on qualifying damage and transitions the Chief into recovery. */
	public static boolean interruptRally(final Mob chief, final ServerLevel level) {
		RallyState state = RALLIES.get(chief.getUUID());
		if (state == null || state.state != BossAttackCycle.State.TELEGRAPH) {
			return false;
		}
		if (!chief.isAlive() || chief.isRemoved()) {
			RALLIES.remove(chief.getUUID());
			return false;
		}
		state.resolved = true;
		state.state = BossAttackCycle.State.RECOVERY;
		state.stateStartTick = chief.tickCount;
		state.phaseEndTick = chief.tickCount + RALLY_RECOVERY_TICKS;
		ralliesInterrupted++;
		level.sendParticles(ParticleTypes.SMOKE, chief.getX(), chief.getY() + 1.2, chief.getZ(), 12, 0.35, 0.35, 0.35, 0.04);
		level.playSound(null, chief.blockPosition(), SoundEvents.VINDICATOR_HURT, SoundSource.HOSTILE, 1.4F, 0.75F);
		return true;
	}

	private static List<Mob> eligibleRallyAllies(final Mob chief, final ServerLevel level) {
		AABB area = chief.getBoundingBox().inflate(RALLY_RADIUS);
		List<Mob> allies = new ArrayList<>();
		for (Mob mob : level.getEntitiesOfClass(Mob.class, area, RuinMobs::isRuinMob)) {
			if (isEligibleRallyAlly(chief, mob)) {
				allies.add(mob);
			}
		}
		return allies;
	}

	private static void resolveRally(final Mob chief, final ServerLevel level) {
		List<Mob> allies = eligibleRallyAllies(chief, level);
		for (Mob ally : allies) {
			applyBoundedEffect(ally, MobEffects.SPEED, RALLY_BUFF_DURATION_TICKS, RALLY_BUFF_AMPLIFIER);
			applyBoundedEffect(ally, MobEffects.STRENGTH, RALLY_BUFF_DURATION_TICKS, RALLY_BUFF_AMPLIFIER);
			level.sendParticles(ParticleTypes.HAPPY_VILLAGER, ally.getX(), ally.getY() + 1.2, ally.getZ(), 6, 0.3, 0.3, 0.3, 0.02);
		}
		ralliesCompleted++;
		level.playSound(null, chief.blockPosition(), SoundEvents.VINDICATOR_CELEBRATE, SoundSource.HOSTILE, 1.8F, 0.9F);
	}

	private static void applyBoundedEffect(
		final Mob ally,
		final Holder<MobEffect> effect,
		final int durationTicks,
		final int amplifier
	) {
		MobEffectInstance existing = ally.getEffect(effect);
		if (existing != null && existing.getAmplifier() > amplifier) {
			return;
		}
		int boundedDuration = Math.min(durationTicks, RALLY_BUFF_DURATION_TICKS);
		ally.addEffect(new MobEffectInstance(effect, boundedDuration, amplifier, false, true));
	}

	private static void emitRallyTelegraph(final ServerLevel level, final Mob chief, final boolean playSound) {
		for (int i = 0; i < 8; i++) {
			double angle = i * (Math.PI / 4.0);
			level.sendParticles(
				ParticleTypes.FLAME,
				chief.getX() + Math.cos(angle) * 1.1,
				chief.getY() + 0.25,
				chief.getZ() + Math.sin(angle) * 1.1,
				1,
				0.0,
				0.02,
				0.0,
				0.0
			);
		}
		if (playSound) {
			level.playSound(null, chief.blockPosition(), SoundEvents.VINDICATOR_AMBIENT, SoundSource.HOSTILE, 1.6F, 0.65F);
		}
	}

	public static boolean isHidden(final Entity entity) {
		return entity.entityTags().contains(TAG_HIDDEN);
	}

	public static boolean isChief(final Entity entity) {
		return entity.entityTags().contains(RuinMobKind.TAG_KIND_PREFIX + "bandit_chief");
	}

	/** Hides a freshly spawned Chief: invisible, gearless, and standing still. */
	public static void hide(final Mob chief) {
		chief.addTag(TAG_HIDDEN);
		chief.setNoAi(true);
		chief.addEffect(new MobEffectInstance(MobEffects.INVISIBILITY, MobEffectInstance.INFINITE_DURATION, 0, false, false));
		for (EquipmentSlot slot : new EquipmentSlot[] {EquipmentSlot.MAINHAND, EquipmentSlot.HEAD}) {
			chief.setItemSlot(slot, ItemStack.EMPTY);
		}
	}

	private static void onDamage(final LivingEntity target, final DamageSource source, final float baseDamage, final float damageTaken, final boolean blocked) {
		if (!(target instanceof Mob chief) || !(chief.level() instanceof ServerLevel level)) {
			return;
		}
		if (isHidden(chief)) {
			LivingEntity by = source.getEntity() instanceof LivingEntity attacker ? attacker : nearestPlayer(level, chief);
			reveal(chief, by);
			return;
		}
		if (isChief(chief) && !blocked && damageTaken >= RALLY_INTERRUPT_MIN_DAMAGE) {
			interruptRally(chief, level);
		}
	}

	private static void onDeath(final LivingEntity entity, final DamageSource source) {
		if (entity instanceof Mob chief && isChief(chief)) {
			releaseRally(chief);
		}
	}

	private static LivingEntity nearestPlayer(final ServerLevel level, final Mob chief) {
		return level.getNearestPlayer(chief, CALL_RADIUS);
	}

	/**
	 * Turns the hidden Chief visible, once. Returns false when he was not hidden. Everything he calls is told to hunt
	 * {@code by}.
	 */
	public static boolean reveal(final Mob chief, final LivingEntity by) {
		if (!isHidden(chief) || !(chief.level() instanceof ServerLevel level)) {
			return false;
		}
		chief.removeTag(TAG_HIDDEN);
		chief.addTag(TAG_REVEALED);
		chief.removeEffect(MobEffects.INVISIBILITY);
		chief.setNoAi(false);
		chief.setItemSlot(EquipmentSlot.HEAD, hood(CHIEF_HOOD_COLOR));
		chief.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_AXE));
		chief.setDropChance(EquipmentSlot.HEAD, 0.0F);
		chief.setDropChance(EquipmentSlot.MAINHAND, 0.0F);
		chief.setCustomNameVisible(true);
		level.playSound(null, chief.blockPosition(), SoundEvents.VINDICATOR_AMBIENT, SoundSource.HOSTILE, 2.0F, 0.7F);
		AABB area = chief.getBoundingBox().inflate(CALL_RADIUS);
		for (Mob mob : level.getEntitiesOfClass(Mob.class, area, RuinMobs::isRuinMob)) {
			if (mob == chief || !RuinMobs.sameCore(mob, chief)) {
				continue;
			}
			if (by != null) {
				mob.setTarget(by);
			}
			if (RuinMobs.kindOf(mob) == LOOKOUT) {
				flare(level, mob);
			}
		}
		if (by != null) {
			chief.setTarget(by);
		}
		ChiefObjective.noteReveal(level, chief);
		return true;
	}

	/** A lookout's flare: a burst of firework sparks over his head, with the sound of a rocket. */
	private static void flare(final ServerLevel level, final Mob lookout) {
		flares++;
		level.sendParticles(ParticleTypes.FIREWORK, lookout.getX(), lookout.getY() + 3.0, lookout.getZ(), 40, 0.4, 0.8, 0.4, 0.15);
		level.playSound(null, lookout.blockPosition(), SoundEvents.FIREWORK_ROCKET_LAUNCH, SoundSource.HOSTILE, 3.0F, 1.0F);
		level.playSound(null, lookout.blockPosition().above(3), SoundEvents.FIREWORK_ROCKET_BLAST, SoundSource.HOSTILE, 3.0F, 1.0F);
	}
}
