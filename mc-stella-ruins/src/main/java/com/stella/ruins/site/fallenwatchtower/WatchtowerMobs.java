package com.stella.ruins.site.fallenwatchtower;

import com.stella.ruins.StellaRuins;
import com.stella.ruins.world.BossAttackCycle;
import com.stella.ruins.world.MobAbility;
import com.stella.ruins.world.RuinData;
import com.stella.ruins.world.RuinMobKind;
import com.stella.ruins.world.RuinMobs;
import com.stella.ruins.world.RuinPhase;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.arrow.Arrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.DyedItemColor;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/** The three themed mobs of the tower, the tables the tower owns, and the clamp that keeps the garrison inside. */
public final class WatchtowerMobs {
	public static final ResourceKey<LootTable> VAULT_LOOT = table("chests/fallen_watchtower");
	public static final ResourceKey<LootTable> STORE_LOOT = table("chests/fallen_watchtower_store");
	public static final ResourceKey<LootTable> ARCHER_DROPS = table("entities/watch_archer");
	public static final ResourceKey<LootTable> CROSSBOWMAN_DROPS = table("entities/tower_crossbowman");
	public static final ResourceKey<LootTable> CAPTAIN_DROPS = table("entities/watch_captain");

	/** Layout markers that name the inside corners of the shaft, for the clamp. */
	public static final String BOUND_MIN = "bound_min";
	public static final String BOUND_MAX = "bound_max";
	/** The tag a garrison mob carries: its box and its post, as whole world coordinates. */
	public static final String GARRISON_TAG = "mod-stella-ruins.garrison.";

	public static final int VOLLEY_TICKS = 200;
	public static final int WHISTLE_TELEGRAPH_TICKS = BossAttackCycle.DEFAULT_TELEGRAPH_TICKS;
	public static final int VOLLEY_RECOVERY_TICKS = 40;
	public static final int VOLLEY_ARROWS = 3;
	public static final double VOLLEY_SPREAD_DEGREES = 9.0;
	public static final float VOLLEY_POWER = 1.6F;
	public static final double COORDINATED_ARCHER_RANGE = 32.0;
	public static final int CAP_COLOR = 0x4F8A3A;
	public static final double CAPTAIN_HEALTH = 5.0;
	public static final float CAPTAIN_SCALE = 1.3F;
	public static final double CAPTAIN_DAMAGE = 1.5;

	public static final BossAttackCycle.TelegraphCue WHISTLE_CUE = new BossAttackCycle.TelegraphCue(
		ParticleTypes.CRIT,
		SoundEvents.NOTE_BLOCK_FLUTE.value(),
		1.8F,
		1.8F,
		1.2
	);
	public static final BossAttackCycle.AttackSpec VOLLEY_SPEC = BossAttackCycle.AttackSpec.of(
		"watch_captain_volley",
		WHISTLE_TELEGRAPH_TICKS,
		VOLLEY_RECOVERY_TICKS,
		WHISTLE_CUE
	);
	public static final BossAttackCycle VOLLEY_CYCLE = new BossAttackCycle();

	public static RuinMobKind WATCH_ARCHER;
	public static RuinMobKind TOWER_CROSSBOWMAN;
	public static RuinMobKind WATCH_CAPTAIN;

	/** A test sets this to see the arrows of a volley. It is null in play. */
	public static volatile @Nullable Consumer<List<UUID>> volleyListener;
	/** A test sets this to observe whistle starts and their locked target coordinates. It is null in play. */
	public static volatile @Nullable BiConsumer<UUID, Vec3> whistleListener;

	private WatchtowerMobs() {
	}

	private static ResourceKey<LootTable> table(final String path) {
		return ResourceKey.create(Registries.LOOT_TABLE, Identifier.fromNamespaceAndPath(StellaRuins.MOD_ID, path));
	}

	public static void register() {
		MobAbility clamp = new MobAbility() {
			@Override
			public void tick(final Mob mob, final ServerLevel level) {
				keepInside(mob);
			}
		};
		WATCH_ARCHER = RuinMobKind.builder("watch_archer")
			.base(EntityTypes.SKELETON)
			.gear(EquipmentSlot.MAINHAND, () -> new ItemStack(Items.BOW))
			.gear(EquipmentSlot.HEAD, () -> capOf())
			.ability(clamp)
			.drops(ARCHER_DROPS)
			.register();
		TOWER_CROSSBOWMAN = RuinMobKind.builder("tower_crossbowman")
			.base(EntityTypes.PILLAGER)
			.gear(EquipmentSlot.MAINHAND, () -> new ItemStack(Items.CROSSBOW))
			.gear(EquipmentSlot.HEAD, () -> new ItemStack(Items.IRON_HELMET))
			.ability(clamp)
			.drops(CROSSBOWMAN_DROPS)
			.register();
		WATCH_CAPTAIN = RuinMobKind.builder("watch_captain")
			.base(EntityTypes.STRAY)
			.scale(CAPTAIN_SCALE)
			.health(CAPTAIN_HEALTH)
			.damage(CAPTAIN_DAMAGE)
			.gear(EquipmentSlot.MAINHAND, () -> new ItemStack(Items.BOW))
			.gear(EquipmentSlot.HEAD, () -> capOf())
			.ability(new MobAbility() {
				@Override
				public void tick(final Mob mob, final ServerLevel level) {
					keepInside(mob);
					BossAttackCycle.State state = VOLLEY_CYCLE.tick(mob, level);
					if (state == BossAttackCycle.State.IDLE
						&& mob.getTarget() != null
						&& mob.tickCount % VOLLEY_TICKS < RuinMobs.ABILITY_TICKS) {
						beginWhistle(mob, level, mob.getTarget());
					}
				}
			})
			.drops(CAPTAIN_DROPS)
			.boss(true)
			.register();
	}

	private static ItemStack capOf() {
		ItemStack cap = new ItemStack(Items.LEATHER_HELMET);
		cap.set(DataComponents.DYED_COLOR, new DyedItemColor(CAP_COLOR));
		return cap;
	}

	/**
	 * Starts the Captain's whistle telegraph and locks the target's current position.
	 * Returns true when a new whistle began, or false if the Captain is already telegraphing,
	 * recovering, invalid, or its encounter is no longer active.
	 */
	public static boolean beginWhistle(final Mob captain, final ServerLevel level, final LivingEntity target) {
		Vec3 lockedTarget = target.getBoundingBox().getCenter();
		BlockPos trackedCore = RuinData.get(level).coreOf(captain.getUUID());
		BossAttackCycle.AttackValidator validator = (mob, lvl) -> isEncounterActive(mob, lvl, trackedCore);
		boolean started = VOLLEY_CYCLE.begin(
			captain,
			level,
			VOLLEY_SPEC,
			lockedTarget,
			WatchtowerMobs::volleyAt,
			validator
		);
		if (started) {
			BiConsumer<UUID, Vec3> listener = whistleListener;
			if (listener != null) {
				listener.accept(captain.getUUID(), lockedTarget);
			}
		}
		return started;
	}

	/** Current whistle/volley cycle state of {@code captain}. */
	public static BossAttackCycle.State volleyState(final Mob captain) {
		return VOLLEY_CYCLE.stateOf(captain);
	}

	/** Cancels any pending whistle or recovery state for {@code captain}. */
	public static boolean cancelVolley(final Mob captain) {
		return VOLLEY_CYCLE.cancel(captain);
	}

	/** Returns living {@link #WATCH_ARCHER} mobs belonging to the same encounter as {@code captain}. */
	public static List<Mob> participatingArchers(final Mob captain, final ServerLevel level) {
		return level.getEntitiesOfClass(
			Mob.class,
			captain.getBoundingBox().inflate(COORDINATED_ARCHER_RANGE),
			archer -> archer != captain
				&& archer.isAlive()
				&& !archer.isRemoved()
				&& RuinMobs.kindOf(archer) == WATCH_ARCHER
				&& RuinMobs.sameCore(captain, archer)
		);
	}

	private static boolean isEncounterActive(final Mob captain, final ServerLevel level, final @Nullable BlockPos trackedCore) {
		if (!captain.isAlive() || captain.isRemoved()) {
			return false;
		}
		if (trackedCore == null) {
			return true;
		}
		RuinData.Entry entry = RuinData.get(level).entry(trackedCore);
		return entry != null && entry.phase() == RuinPhase.ACTIVE;
	}

	/** Looses {@link #VOLLEY_ARROWS} arrows at the target, spread across a fan, plus coordinated archer shots. */
	public static List<UUID> volley(final Mob mob, final ServerLevel level, final LivingEntity target) {
		return volleyAt(mob, level, target.getBoundingBox().getCenter());
	}

	/**
	 * Fires one coordinated volley at the locked world position {@code lockedTarget}.
	 * The Captain looses {@link #VOLLEY_ARROWS} fanned arrows and each participating owning-encounter
	 * {@link #WATCH_ARCHER} fires one aimed arrow, each attributed to its own shooter.
	 */
	public static List<UUID> volleyAt(final Mob mob, final ServerLevel level, final Vec3 lockedTarget) {
		List<UUID> arrows = new ArrayList<>();
		Vec3 from = mob.getEyePosition();
		Vec3 aim = lockedTarget.subtract(from);
		for (int i = 0; i < VOLLEY_ARROWS; i++) {
			double turn = Math.toRadians((i - (VOLLEY_ARROWS - 1) / 2.0) * VOLLEY_SPREAD_DEGREES);
			double dx = aim.x * Math.cos(turn) - aim.z * Math.sin(turn);
			double dz = aim.x * Math.sin(turn) + aim.z * Math.cos(turn);
			shootArrow(mob, level, dx, aim.y + Math.sqrt(aim.x * aim.x + aim.z * aim.z) * 0.1, dz, arrows);
		}
		mob.playSound(SoundEvents.SKELETON_SHOOT, 1.0F, 0.8F);
		for (Mob archer : participatingArchers(mob, level)) {
			Vec3 archerAim = lockedTarget.subtract(archer.getEyePosition());
			double horizontal = Math.sqrt(archerAim.x * archerAim.x + archerAim.z * archerAim.z);
			shootArrow(archer, level, archerAim.x, archerAim.y + horizontal * 0.1, archerAim.z, arrows);
			archer.playSound(SoundEvents.SKELETON_SHOOT, 1.0F, 1.0F);
		}
		Consumer<List<UUID>> listener = volleyListener;
		if (listener != null) {
			listener.accept(List.copyOf(arrows));
		}
		return arrows;
	}

	private static void shootArrow(
		final Mob shooter,
		final ServerLevel level,
		final double dx,
		final double dy,
		final double dz,
		final List<UUID> arrows
	) {
		ItemStack ammo = new ItemStack(Items.ARROW);
		Arrow arrow = new Arrow(level, shooter, ammo, shooter.getMainHandItem());
		Projectile.spawnProjectileUsingShoot(arrow, level, ammo, dx, dy, dz, VOLLEY_POWER, 0.0F);
		if (level.getEntity(arrow.getUUID()) == arrow) {
			arrows.add(arrow.getUUID());
		}
	}

	/** The tag that gives a mob its box and its post. */
	public static String garrisonTag(final int minX, final int minZ, final int maxX, final int maxZ, final int homeX, final int homeY, final int homeZ) {
		return GARRISON_TAG + minX + "." + minZ + "." + maxX + "." + maxZ + "." + homeX + "." + homeY + "." + homeZ;
	}

	/**
	 * Puts a garrison mob back on its post when it stands outside the shaft's inside, so a retreat of the mobs mod's
	 * archer cannot carry it out through the breach. Returns true when it moved the mob.
	 */
	public static boolean keepInside(final Mob mob) {
		for (String tag : mob.entityTags()) {
			if (!tag.startsWith(GARRISON_TAG)) {
				continue;
			}
			String[] parts = tag.substring(GARRISON_TAG.length()).split("[.]");
			if (parts.length != 7) {
				return false;
			}
			int[] v = new int[7];
			for (int i = 0; i < 7; i++) {
				v[i] = Integer.parseInt(parts[i]);
			}
			double x = mob.getX();
			double z = mob.getZ();
			if (x < v[0] || x >= v[2] + 1 || z < v[1] || z >= v[3] + 1) {
				mob.snapTo(v[4] + 0.5, v[5], v[6] + 0.5, mob.getYRot(), mob.getXRot());
				mob.getNavigation().stop();
				return true;
			}
			return false;
		}
		return false;
	}

}
