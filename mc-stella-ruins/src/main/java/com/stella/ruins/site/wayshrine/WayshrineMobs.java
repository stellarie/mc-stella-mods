package com.stella.ruins.site.wayshrine;

import com.stella.ruins.StellaRuins;
import com.stella.ruins.world.BossAttackCycle;
import com.stella.ruins.world.MobAbility;
import com.stella.ruins.world.RuinMobKind;
import com.stella.ruins.world.RuinMobs;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Unit;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.DyedItemColor;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * The three themed mobs of the wayshrine. Each is a vanilla type with a name, a look, and one ability. The abilities
 * count the mob's own age, so each fires once in its period whatever the world clock does.
 */
public final class WayshrineMobs {
	public static final String PILGRIM = "hollow_pilgrim";
	public static final String WISP = "lantern_wisp";
	public static final String ACOLYTE = "fallen_acolyte";
	public static final String SHRINE_VANGUARD = "shrine_vanguard";
	public static final String HEXBOUND_WARDEN = "hexbound_warden";
	public static final String FALLEN_SHRINE_CHAMPION = "fallen_shrine_champion";
	public static final String SHRINE_ELITE_MELEE = "shrine_elite_melee";
	public static final String SHRINE_ELITE_ARCHER = "shrine_elite_archer";
	public static final String SHRINE_ELITE_CASTER = "shrine_elite_caster";
	public static final String SHRINE_ZOMBIE = "shrine_zombie";
	public static final String SHRINE_SKELETON = "shrine_skeleton";
	public static final String SHRINE_VINDICATOR = "shrine_vindicator";
	public static final String SHRINE_PILLAGER = "shrine_pillager";
	public static final Set<String> ORDINARY_IDS = Set.of(
		PILGRIM,
		SHRINE_ZOMBIE,
		SHRINE_SKELETON,
		SHRINE_VINDICATOR,
		SHRINE_PILLAGER
	);
	public static final Set<String> KIND_IDS = Set.of(
		PILGRIM,
		WISP,
		ACOLYTE,
		SHRINE_VANGUARD,
		HEXBOUND_WARDEN,
		FALLEN_SHRINE_CHAMPION,
		SHRINE_ELITE_MELEE,
		SHRINE_ELITE_ARCHER,
		SHRINE_ELITE_CASTER,
		SHRINE_ZOMBIE,
		SHRINE_SKELETON,
		SHRINE_VINDICATOR,
		SHRINE_PILLAGER
	);

	public static final int HEAL_PERIOD = 100;
	public static final double HEAL_RANGE = 6.0;
	public static final float HEAL_AMOUNT = 4.0F;
	public static final int BLIND_TICKS = 40;
	public static final int SLOW_PERIOD = 160;
	public static final double SLOW_RANGE = 8.0;
	public static final int SLOW_TICKS = 100;
	public static final String RITUAL_ATTACK_ID = "acolyte_shrinking_ritual";
	public static final int RITUAL_TELEGRAPH_TICKS = BossAttackCycle.DEFAULT_TELEGRAPH_TICKS;
	public static final int RITUAL_RECOVERY_TICKS = 40;
	public static final double RITUAL_INITIAL_RADIUS = 8.0;
	public static final double RITUAL_FINAL_RADIUS = 3.0;
	public static final float RITUAL_DAMAGE = 6.0F;
	public static final int RITUAL_WEAKNESS_TICKS = 80;
	private static final int RITUAL_RING_POINTS = 16;
	private static final int WHITE = 0xFFFFFF;

	private static final BossAttackCycle RITUAL_CYCLE = new BossAttackCycle();
	private static final BossAttackCycle.AttackSpec RITUAL_SPEC = BossAttackCycle.AttackSpec.of(
		RITUAL_ATTACK_ID,
		RITUAL_TELEGRAPH_TICKS,
		RITUAL_RECOVERY_TICKS,
		new BossAttackCycle.TelegraphCue(ParticleTypes.WITCH, SoundEvents.EVOKER_PREPARE_SUMMON, 1.2F, 0.85F, 0.0)
	);
	private static final Map<UUID, RitualData> RITUALS = new ConcurrentHashMap<>();

	static {
		BossAttackCycle.registerCleanupListener(RITUALS::remove);
	}

	/** Immutable snapshot of an active shrinking ritual circle. */
	public record RitualState(Vec3 center, double displayedRadius, int startTick, int updates, boolean resolved) {
	}

	private static final class RitualData {
		final Vec3 center;
		final int startTick;
		double displayedRadius;
		int updates;
		boolean resolved;

		RitualData(final Vec3 center, final int startTick, final double initialRadius) {
			this.center = center;
			this.startTick = startTick;
			this.displayedRadius = initialRadius;
			this.updates = 1;
		}

		RitualState snapshot() {
			return new RitualState(this.center, this.displayedRadius, this.startTick, this.updates, this.resolved);
		}
	}

	public static final ResourceKey<LootTable> PILGRIM_DROPS = table(PILGRIM);
	public static final ResourceKey<LootTable> WISP_DROPS = table(WISP);
	public static final ResourceKey<LootTable> ACOLYTE_DROPS = table(ACOLYTE);

	private static RuinMobKind pilgrim;
	private static RuinMobKind wisp;
	private static RuinMobKind acolyte;
	private static RuinMobKind shrineVanguard;
	private static RuinMobKind hexboundWarden;
	private static RuinMobKind fallenShrineChampion;
	private static RuinMobKind shrineEliteMelee;
	private static RuinMobKind shrineEliteArcher;
	private static RuinMobKind shrineEliteCaster;
	private static RuinMobKind shrineZombie;
	private static RuinMobKind shrineSkeleton;
	private static RuinMobKind shrineVindicator;
	private static RuinMobKind shrinePillager;

	private WayshrineMobs() {
	}

	private static ResourceKey<LootTable> table(final String kind) {
		return ResourceKey.create(Registries.LOOT_TABLE, StellaRuins.id("entities/" + kind));
	}

	public static RuinMobKind pilgrim() {
		return pilgrim;
	}

	public static RuinMobKind wisp() {
		return wisp;
	}

	public static RuinMobKind acolyte() {
		return acolyte;
	}

	public static RuinMobKind shrineVanguard() {
		return shrineVanguard;
	}

	public static RuinMobKind hexboundWarden() {
		return hexboundWarden;
	}

	public static RuinMobKind fallenShrineChampion() {
		return fallenShrineChampion;
	}

	public static RuinMobKind shrineEliteMelee() {
		return shrineEliteMelee;
	}

	public static RuinMobKind shrineEliteArcher() {
		return shrineEliteArcher;
	}

	public static RuinMobKind shrineEliteCaster() {
		return shrineEliteCaster;
	}

	public static RuinMobKind shrineZombie() {
		return shrineZombie;
	}

	public static RuinMobKind shrineSkeleton() {
		return shrineSkeleton;
	}

	public static RuinMobKind shrineVindicator() {
		return shrineVindicator;
	}

	public static RuinMobKind shrinePillager() {
		return shrinePillager;
	}

	/** True for an ordinary siege mob that spawns from both approaches during the final wave. */
	public static boolean isOrdinaryMob(final String kindId) {
		return ORDINARY_IDS.contains(kindId);
	}

	/** True for a mob of one of the wayshrine's kinds. */
	public static boolean isShrineMob(final Entity entity) {
		RuinMobKind kind = RuinMobs.kindOf(entity);
		return kind != null && KIND_IDS.contains(kind.id());
	}

	/** A leather piece dyed white that never wears out, so the sun never burns the mob that wears it. */
	static ItemStack robe(final Item leather) {
		ItemStack stack = new ItemStack(leather);
		stack.set(DataComponents.DYED_COLOR, new DyedItemColor(WHITE));
		stack.set(DataComponents.UNBREAKABLE, Unit.INSTANCE);
		return stack;
	}

	private static ItemStack unbreakable(final Item item) {
		ItemStack stack = new ItemStack(item);
		stack.set(DataComponents.UNBREAKABLE, Unit.INSTANCE);
		return stack;
	}

	public static void register() {
		pilgrim = RuinMobKind.builder(PILGRIM)
			.base(EntityTypes.ZOMBIE)
			.gear(EquipmentSlot.HEAD, () -> robe(Items.LEATHER_HELMET))
			.gear(EquipmentSlot.CHEST, () -> robe(Items.LEATHER_CHESTPLATE))
			.gear(EquipmentSlot.LEGS, () -> robe(Items.LEATHER_LEGGINGS))
			.ability(new PilgrimAbility())
			.drops(PILGRIM_DROPS)
			.register();
		wisp = RuinMobKind.builder(WISP)
			.base(EntityTypes.VEX)
			.health(2.0)
			.effect(MobEffects.GLOWING, 0)
			.ability(new WispAbility())
			.drops(WISP_DROPS)
			.register();
		acolyte = RuinMobKind.builder(ACOLYTE)
			.base(EntityTypes.WITCH)
			.scale(1.1F)
			.health(2.5)
			.ability(new AcolyteAbility())
			.drops(ACOLYTE_DROPS)
			.boss(true)
			.register();
		shrineVanguard = RuinMobKind.builder(SHRINE_VANGUARD)
			.base(EntityTypes.HUSK)
			.scale(1.15F)
			.health(3.0)
			.damage(1.25)
			.gear(EquipmentSlot.HEAD, () -> unbreakable(Items.DIAMOND_HELMET))
			.gear(EquipmentSlot.CHEST, () -> unbreakable(Items.IRON_CHESTPLATE))
			.gear(EquipmentSlot.LEGS, () -> unbreakable(Items.IRON_LEGGINGS))
			.gear(EquipmentSlot.FEET, () -> unbreakable(Items.IRON_BOOTS))
			.gear(EquipmentSlot.MAINHAND, () -> unbreakable(Items.IRON_SWORD))
			.gear(EquipmentSlot.OFFHAND, () -> unbreakable(Items.SHIELD))
			.effect(MobEffects.GLOWING, 0)
			.drops(ACOLYTE_DROPS)
			.boss(true)
			.hostile()
			.register();
		hexboundWarden = RuinMobKind.builder(HEXBOUND_WARDEN)
			.base(EntityTypes.VINDICATOR)
			.scale(1.2F)
			.health(4.0)
			.damage(1.35)
			.knockbackResistance(0.8)
			.gear(EquipmentSlot.HEAD, () -> unbreakable(Items.IRON_HELMET))
			.gear(EquipmentSlot.CHEST, () -> unbreakable(Items.IRON_CHESTPLATE))
			.gear(EquipmentSlot.MAINHAND, () -> unbreakable(Items.DIAMOND_AXE))
			.drops(ACOLYTE_DROPS)
			.boss(true)
			.hostile()
			.register();
		fallenShrineChampion = RuinMobKind.builder(FALLEN_SHRINE_CHAMPION)
			.base(EntityTypes.WITHER_SKELETON)
			.scale(1.25F)
			.health(5.0)
			.damage(1.5)
			.knockbackResistance(1.0)
			.gear(EquipmentSlot.HEAD, () -> unbreakable(Items.NETHERITE_HELMET))
			.gear(EquipmentSlot.CHEST, () -> unbreakable(Items.DIAMOND_CHESTPLATE))
			.gear(EquipmentSlot.LEGS, () -> unbreakable(Items.DIAMOND_LEGGINGS))
			.gear(EquipmentSlot.FEET, () -> unbreakable(Items.NETHERITE_BOOTS))
			.gear(EquipmentSlot.MAINHAND, () -> unbreakable(Items.NETHERITE_SWORD))
			.gear(EquipmentSlot.OFFHAND, () -> unbreakable(Items.SHIELD))
			.effect(MobEffects.GLOWING, 0)
			.drops(ACOLYTE_DROPS)
			.boss(true)
			.hostile()
			.register();
		shrineEliteMelee = RuinMobKind.builder(SHRINE_ELITE_MELEE)
			.base(EntityTypes.ZOMBIE)
			.scale(1.08F)
			.health(2.0)
			.damage(1.25)
			.gear(EquipmentSlot.HEAD, () -> unbreakable(Items.IRON_HELMET))
			.gear(EquipmentSlot.CHEST, () -> unbreakable(Items.IRON_CHESTPLATE))
			.gear(EquipmentSlot.MAINHAND, () -> unbreakable(Items.IRON_SWORD))
			.drops(PILGRIM_DROPS)
			.hostile()
			.register();
		shrineEliteArcher = RuinMobKind.builder(SHRINE_ELITE_ARCHER)
			.base(EntityTypes.SKELETON)
			.scale(1.05F)
			.health(1.8)
			.damage(1.2)
			.gear(EquipmentSlot.HEAD, () -> unbreakable(Items.CHAINMAIL_HELMET))
			.gear(EquipmentSlot.CHEST, () -> unbreakable(Items.CHAINMAIL_CHESTPLATE))
			.gear(EquipmentSlot.MAINHAND, () -> unbreakable(Items.BOW))
			.drops(PILGRIM_DROPS)
			.hostile()
			.register();
		shrineEliteCaster = RuinMobKind.builder(SHRINE_ELITE_CASTER)
			.base(EntityTypes.WITCH)
			.scale(1.08F)
			.health(2.0)
			.drops(PILGRIM_DROPS)
			.hostile()
			.register();
		shrineZombie = RuinMobKind.builder(SHRINE_ZOMBIE)
			.base(EntityTypes.ZOMBIE)
			.gear(EquipmentSlot.HEAD, () -> robe(Items.LEATHER_HELMET))
			.drops(PILGRIM_DROPS)
			.hostile()
			.register();
		shrineSkeleton = RuinMobKind.builder(SHRINE_SKELETON)
			.base(EntityTypes.SKELETON)
			.gear(EquipmentSlot.HEAD, () -> robe(Items.LEATHER_HELMET))
			.gear(EquipmentSlot.MAINHAND, () -> unbreakable(Items.BOW))
			.drops(PILGRIM_DROPS)
			.hostile()
			.register();
		shrineVindicator = RuinMobKind.builder(SHRINE_VINDICATOR)
			.base(EntityTypes.VINDICATOR)
			.gear(EquipmentSlot.MAINHAND, () -> unbreakable(Items.IRON_AXE))
			.drops(PILGRIM_DROPS)
			.hostile()
			.register();
		shrinePillager = RuinMobKind.builder(SHRINE_PILLAGER)
			.base(EntityTypes.PILLAGER)
			.gear(EquipmentSlot.MAINHAND, () -> unbreakable(Items.CROSSBOW))
			.drops(PILGRIM_DROPS)
			.hostile()
			.register();
	}

	/** True once in each period of the mob's age, given that the ability ticks every few ticks. */
	private static boolean due(final Mob mob, final int period) {
		return mob.tickCount % period < RuinMobs.ABILITY_TICKS;
	}

	/** Heals the most hurt ruin ally within range. It never heals a player, itself, or a mob of the world. */
	static final class PilgrimAbility implements MobAbility {
		@Override
		public void tick(final Mob mob, final ServerLevel level) {
			if (!due(mob, HEAL_PERIOD)) {
				return;
			}
			List<Mob> hurt = level.getEntitiesOfClass(Mob.class, mob.getBoundingBox().inflate(HEAL_RANGE), ally -> ally != mob
				&& RuinMobs.isRuinMob(ally) && ally.isAlive() && ally.getHealth() < ally.getMaxHealth() && ally.distanceTo(mob) <= HEAL_RANGE);
			hurt.stream().min(Comparator.comparingDouble(ally -> ally.getHealth() / ally.getMaxHealth())).ifPresent(ally -> ally.heal(HEAL_AMOUNT));
		}
	}

	/**
	 * A hit from the wisp blinds the player it hit. Two signals carry it: the damage event, and the wisp's own record of its
	 * last melee hit. With the mobs mod a scaled hit on a player raises no damage event, so the record keeps the sting.
	 */
	static final class WispAbility implements MobAbility {
		@Override
		public void tick(final Mob mob, final ServerLevel level) {
			if (mob.getLastHurtMob() instanceof Player player && mob.tickCount - mob.getLastHurtMobTimestamp() <= RuinMobs.ABILITY_TICKS) {
				blind(player);
			}
		}

		@Override
		public void onHurtTarget(final Mob mob, final LivingEntity target) {
			if (target instanceof Player player) {
				blind(player);
			}
		}

		private static void blind(final Player player) {
			player.addEffect(new MobEffectInstance(MobEffects.BLINDNESS, BLIND_TICKS, 0));
		}
	}

	/** Current attack cycle state of a Fallen Acolyte's shrinking ritual. */
	public static BossAttackCycle.State ritualCycleState(final Mob mob) {
		return RITUAL_CYCLE.stateOf(mob);
	}

	/** Snapshot of the currently active shrinking ritual for {@code mob}, or {@code null} if none is active. */
	public static @Nullable RitualState activeRitual(final Mob mob) {
		RitualData data = RITUALS.get(mob.getUUID());
		return data == null ? null : data.snapshot();
	}

	/** Current displayed radius of {@code mob}'s shrinking ritual, or {@code 0.0} when inactive. */
	public static double displayedRitualRadius(final Mob mob) {
		RitualData data = RITUALS.get(mob.getUUID());
		return data == null ? 0.0 : data.displayedRadius;
	}

	/** Cancels any active shrinking ritual for {@code mob} (e.g. on death or encounter termination). */
	public static boolean cancelRitual(final Mob mob) {
		boolean removedData = RITUALS.remove(mob.getUUID()) != null;
		boolean cancelledCycle = RITUAL_CYCLE.cancel(mob);
		return removedData || cancelledCycle;
	}

	/** Clears all tracked shrinking ritual states. */
	public static void clearRituals() {
		RITUALS.clear();
		RITUAL_CYCLE.clear();
	}

	private static boolean isEligibleRitualTarget(final ServerPlayer player) {
		return !player.isSpectator() && !player.isCreative() && player.isAlive();
	}

	private static void emitRitualRing(final ServerLevel level, final Vec3 center, final double radius) {
		for (int i = 0; i < RITUAL_RING_POINTS; i++) {
			double angle = i * (2.0 * Math.PI / RITUAL_RING_POINTS);
			level.sendParticles(
				ParticleTypes.WITCH,
				center.x + Math.cos(angle) * radius,
				center.y + 0.15,
				center.z + Math.sin(angle) * radius,
				1,
				0.0,
				0.0,
				0.0,
				0.0
			);
		}
	}

	private static void resolveRitual(final Mob mob, final ServerLevel level, final RitualData data) {
		if (data.resolved || !mob.isAlive() || mob.isRemoved()) {
			return;
		}
		data.resolved = true;
		data.displayedRadius = RITUAL_FINAL_RADIUS;
		emitRitualRing(level, data.center, data.displayedRadius);
		level.sendParticles(ParticleTypes.EXPLOSION, data.center.x, data.center.y + 0.5, data.center.z, 2, 0.3, 0.2, 0.3, 0.0);
		level.playSound(null, mob.blockPosition(), SoundEvents.EVOKER_CAST_SPELL, SoundSource.HOSTILE, 1.3F, 0.8F);
		double radiusSqr = data.displayedRadius * data.displayedRadius;
		for (ServerPlayer player : level.players()) {
			if (isEligibleRitualTarget(player) && player.position().distanceToSqr(data.center) <= radiusSqr) {
				player.hurtServer(level, level.damageSources().indirectMagic(mob, mob), RITUAL_DAMAGE);
				player.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, RITUAL_WEAKNESS_TICKS, 0));
			}
		}
	}

	/** Slows nearby players periodically and channels a telegraphed shrinking ritual circle. */
	static final class AcolyteAbility implements MobAbility {
		@Override
		public void tick(final Mob mob, final ServerLevel level) {
			if (!mob.isAlive() || mob.isRemoved()) {
				cancelRitual(mob);
				return;
			}
			if (due(mob, SLOW_PERIOD)) {
				for (ServerPlayer player : level.players()) {
					if (!player.isSpectator() && player.isAlive() && player.distanceTo(mob) <= SLOW_RANGE) {
						player.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, SLOW_TICKS, 0));
					}
				}
			}
			tickRitual(mob, level);
		}

		private static void tickRitual(final Mob mob, final ServerLevel level) {
			BossAttackCycle.State state = RITUAL_CYCLE.stateOf(mob);
			if (state != BossAttackCycle.State.IDLE) {
				RitualData data = RITUALS.get(mob.getUUID());
				if (state == BossAttackCycle.State.TELEGRAPH && data != null) {
					int elapsed = Math.max(0, mob.tickCount - data.startTick);
					double progress = Math.clamp((double) elapsed / RITUAL_TELEGRAPH_TICKS, 0.0, 1.0);
					double nextRadius = RITUAL_INITIAL_RADIUS + (RITUAL_FINAL_RADIUS - RITUAL_INITIAL_RADIUS) * progress;
					double clamped = Math.min(data.displayedRadius, nextRadius);
					if (clamped < data.displayedRadius) {
						data.displayedRadius = clamped;
						data.updates++;
					}
					emitRitualRing(level, data.center, data.displayedRadius);
				}
				BossAttackCycle.State nextState = RITUAL_CYCLE.tick(mob, level);
				if (nextState != BossAttackCycle.State.TELEGRAPH) {
					RITUALS.remove(mob.getUUID());
				}
				return;
			}

			boolean hasTarget = false;
			double triggerRangeSqr = RITUAL_INITIAL_RADIUS * RITUAL_INITIAL_RADIUS;
			for (ServerPlayer player : level.players()) {
				if (isEligibleRitualTarget(player) && player.distanceToSqr(mob) <= triggerRangeSqr) {
					hasTarget = true;
					break;
				}
			}
			if (!hasTarget) {
				return;
			}

			Vec3 center = mob.position();
			RitualData data = new RitualData(center, mob.tickCount, RITUAL_INITIAL_RADIUS);
			RITUALS.put(mob.getUUID(), data);
			boolean started = RITUAL_CYCLE.begin(
				mob,
				level,
				RITUAL_SPEC,
				center,
				(m, lvl, anchor) -> resolveRitual(m, lvl, data)
			);
			if (started) {
				emitRitualRing(level, center, data.displayedRadius);
			} else {
				RITUALS.remove(mob.getUUID());
			}
		}
	}
}
