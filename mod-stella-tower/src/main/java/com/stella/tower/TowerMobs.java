package com.stella.tower;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.stella.mobs.StellaMobs;
import com.stella.mobs.scaling.SpawnScaling;
import com.stella.mobs.scaling.ThreatState;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.function.Function;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.util.RandomSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * The tower's own mobs: who they are, how strong their floor makes them, and how many a floor holds.
 * <p>
 * A floor with a player on it is kept stocked, a few at a time, up to {@link #floorCap its cap}: {@link #FLOOR_CAP} on a
 * base-size floor and more on a larger one, in step with its area. A tower mob is a
 * mob of {@link #levelOf its floor's level}: the mobs mod's curves set its health and what it deals. Its
 * health is raised on its attribute as far as the game allows; the rest of its size is kept as a divisor
 * on every hit it takes. The tower adds only the rank's damage factor to what the mobs mod deals.
 */
public final class TowerMobs {
	public static final String TAG = "mod-stella-tower.mob";
	/** Optional ObjectShare bridge published by {@code mod-stella-rpg} for Ascension Warden appearances. */
	public static final String ASCENSION_SHARE_KEY = "mod-stella-rpg:ascension";
	/** Mobs from the mobs mod roll no elites of their own in the tower; the tower decides that. */
	public static final String NO_SPAWN_ROLL_TAG = StellaMobs.NO_SPAWN_ROLL_TAG;
	/** Floor threshold where regular floor mobs can spawn with Elite-tier tags and scaling. */
	public static final int ELITE_TIER_FLOOR = 20;
	/** Floor threshold where rare Boss-tagged mini-boss mobs can appear on regular floors. */
	public static final int BOSS_TIER_FLOOR = 50;
	public static final double FLOOR_ELITE_CHANCE = 0.15;
	public static final double FLOOR_BOSS_CHANCE = 0.04;
	public static final String MOBS_ELITE_TAG = "mod-stella-mobs.elite";
	public static final String MOBS_BOSS_TAG = "mod-stella-mobs.boss";
	/** The first floor is a level 30 mob. */
	public static final int FIRST_FLOOR_LEVEL = 30;
	/** A lost room's level is its floor plus this, less one. The room keeps this rule apart from the floors'. */
	public static final int LOST_ROOM_FLOOR_OFFSET = 20;
	/** The most mobs a base-size floor holds; a larger floor holds this many times its area against the base floor's. */
	public static final int FLOOR_CAP = 72;
	/** The mobs a base-size first floor holds, and how many more each floor adds, up to {@link #FLOOR_CAP}. */
	public static final int FIRST_FLOOR_CAP = 24;
	public static final int CAP_PER_FLOOR = 2;
	public static final int SPAWN_INTERVAL_TICKS = 20;
	/** Faster reinforcement cadence (~1.5x) on Gladiator Arena boss floors. */
	public static final int GLADIATOR_SPAWN_INTERVAL_TICKS = 13;
	/** Deterministic spawn zone count bounds and placement radius per floor. */
	public static final int SPAWN_ZONE_MIN = 4;
	public static final int SPAWN_ZONE_MAX = 6;
	public static final int SPAWN_ZONE_RADIUS = 4;
	public static final int SPAWN_ZONE_MIN_SPACING = 12;
	private static final int SPAWN_ZONE_TRIES = 12;
	private static final int SIDE_GATE_RADIUS = 3;
	private static final long SPAWN_ZONE_SALT = 0x5350574EL;
	/** Each occupied visit spawns at most this many waves of ordinary mobs. */
	public static final int WAVES_PER_VISIT = 2;
	/** Complete unsuccessful placement passes across all sectors before impossible allocations are retired. */
	static final int MAX_FAILED_PASSES = 3;
	private static final int SECTORS = 4;
	/** The mobs a base-size floor gains in a round of spawning; a larger floor gains more, so it fills in the same time. */
	public static final int SPAWN_BATCH = 8;
	public static final int SPAWN_TRIES = 24;
	public static final double MIN_PLAYER_DISTANCE = 12.0;
	/** On a biome floor, which has no safe zone past floor 1, no mob is raised this near the arrival. */
	public static final double BIOME_ARRIVAL_CLEAR = 16.0;
	public static final int OVERWORLD_ONLY_UNTIL = 20;
	public static final Identifier HEALTH_ID = StellaTower.id("floor_health");
	public static final Identifier ARMOR_ID = StellaTower.id("floor_armor");
	public static final Identifier SPEED_ID = StellaTower.id("floor_speed");

	/** The overworld's hostiles, witches aside: all the first floors hold. */
	public static final List<EntityType<? extends Mob>> OVERWORLD = List.of(
		EntityTypes.ZOMBIE, EntityTypes.SKELETON, EntityTypes.SPIDER, EntityTypes.CREEPER,
		EntityTypes.HUSK, EntityTypes.STRAY, EntityTypes.CAVE_SPIDER, EntityTypes.PILLAGER, EntityTypes.VINDICATOR
	);
	/**
	 * Joins from the twenty-first floor. Ghasts are too big for an eight-block room. A shulker's teleports are held
	 * to its floor's room by {@code TowerShulkerMixin}.
	 */
	public static final List<EntityType<? extends Mob>> LATER = List.of(
		EntityTypes.WITCH, EntityTypes.BLAZE, EntityTypes.WITHER_SKELETON, EntityTypes.PIGLIN_BRUTE,
		EntityTypes.MAGMA_CUBE, EntityTypes.HOGLIN, EntityTypes.ENDERMAN, EntityTypes.BREEZE, EntityTypes.SHULKER
	);
	/** A shulker teleports to rest no higher than this over the base: past it no player could reach it. */
	public static final int SHULKER_CEILING = 14;
	/**
	 * On a biome floor the first tries at a spot pass over one that a player on the floor sees from where they stand: a
	 * mob is raised out of sight, and the last tries take any spot so a floor with no hiding place is still stocked.
	 */
	public static final int HIDDEN_TRIES = 16;
	/** The height of a player's eyes over their feet, for the sight lines of the mob's placement. */
	private static final double EYE_HEIGHT = 1.62;

	/** What a tower mob carries: its floor, its element, and the health its attribute could not hold. */
	public record State(int floor, TowerElement element, double healthDivisor, TowerRank rank) {
		public static final Codec<State> CODEC = RecordCodecBuilder.create(instance -> instance.group(
			Codec.INT.fieldOf("floor").forGetter(State::floor),
			TowerElement.CODEC.fieldOf("element").forGetter(State::element),
			Codec.DOUBLE.fieldOf("health_divisor").forGetter(State::healthDivisor),
			TowerRank.CODEC.optionalFieldOf("rank", TowerRank.MOB).forGetter(State::rank)
		).apply(instance, State::new));
	}

	public static final AttachmentType<State> STATE = AttachmentRegistry.create(
		StellaTower.id("tower_mob"), builder -> builder.persistent(State.CODEC).copyOnDeath()
	);

	private TowerMobs() {
	}

	public static void register() {
		ServerTickEvents.END_SERVER_TICK.register(TowerMobs::tick);
		ServerLifecycleEvents.SERVER_STOPPED.register(ENCOUNTERS::remove);
		// A tower mob that becomes another, a split magma cube or a converted mob, stays a tower mob of its floor.
		// Fabric's own listener copies the old mob's attachments across in the default phase; this one runs after it,
		// so the rank set here is the one that stays.
		net.minecraft.resources.Identifier late = StellaTower.id("after_attachment_copy");
		ServerLivingEntityEvents.MOB_CONVERSION.addPhaseOrdering(net.fabricmc.fabric.api.event.Event.DEFAULT_PHASE, late);
		ServerLivingEntityEvents.MOB_CONVERSION.register(late, (previous, converted, params) -> {
			State state = stateOf(previous);
			if (state != null) {
				// A split guardian's pieces are ordinary mobs: one boss is one boss, and one key.
				TowerRank rank = params.type() == net.minecraft.world.entity.ConversionType.SPLIT_ON_DEATH ? TowerRank.MOB : state.rank();
				makeTowerMob(converted, state.floor(), state.element(), rank);
			}
		});
	}

	public static @Nullable State stateOf(final LivingEntity entity) {
		return entity.getAttached(STATE);
	}

	/**
	 * The mob level of a floor: 30 on floor 1, one more per floor, ten more at each tenth floor, and fifty
	 * instead of ten at each fiftieth.
	 */
	public static int levelOf(final int floor) {
		int tens = (floor - 1) / 10;
		int fifties = (floor - 1) / 50;
		return FIRST_FLOOR_LEVEL + (floor - 1) + 10 * (tens - fifties) + 50 * fifties;
	}

	/**
	 * The kinds a floor of the tower raises: its biome's, a great hall's those of the biome below it. A floor drawn before
	 * the biome floors keeps the pool of its number.
	 */
	public static List<EntityType<? extends Mob>> poolOf(final ServerLevel tower, final int floor) {
		if (floor < 1) {
			return pool(floor);
		}
		TowerPlan plan = TowerPlan.atQuiet(tower, floor);
		if (!plan.isBiome()) {
			return pool(floor);
		}
		FloorBiome biome = plan.biome().biome();
		List<EntityType<? extends Mob>> kinds = BiomePools.of(biome == FloorBiome.GREAT_HALL ? FloorBiomes.of(plan.seed(), floor - 1) : biome);
		return forFloor(kinds, floor);
	}

	/** A biome's pool as a floor may raise it: the breeze first rises past {@link #OVERWORLD_ONLY_UNTIL}. */
	static List<EntityType<? extends Mob>> forFloor(final List<EntityType<? extends Mob>> kinds, final int floor) {
		if (floor > OVERWORLD_ONLY_UNTIL) {
			return kinds;
		}
		List<EntityType<? extends Mob>> kept = new ArrayList<>(kinds);
		kept.remove(EntityTypes.BREEZE);
		return kept;
	}

	/** The kinds a floor may hold. */
	public static List<EntityType<? extends Mob>> pool(final int floor) {
		if (floor <= OVERWORLD_ONLY_UNTIL) {
			return OVERWORLD;
		}
		List<EntityType<? extends Mob>> all = new ArrayList<>(OVERWORLD);
		all.addAll(LATER);
		return all;
	}

	/** The most health an attribute may hold here: the live cap, divided by the rpg mod's health scale. */
	public static double healthCap() {
		double cap = ((net.minecraft.world.entity.ai.attributes.RangedAttribute) Attributes.MAX_HEALTH.value()).getMaxValue();
		Object scale = net.fabricmc.loader.api.FabricLoader.getInstance().getObjectShare().get("mod-stella-rpg:health-scale");
		double k = scale instanceof Double value && value > 0.0 ? value : 1.0;
		return cap / k;
	}

	/**
	 * Makes a mob that is not the tower's own a tower mob of this floor, as it is: its floor, element and rank, and the
	 * marks that keep the mobs mod's rolls off it. Its health, attributes and hits are its maker's, and are not touched.
	 */
	public static void adopt(final Mob mob, final int floor, final TowerElement element, final TowerRank rank) {
		mob.setAttached(STATE, new State(floor, element, 1.0, rank));
		mob.addTag(TAG);
		mob.addTag(NO_SPAWN_ROLL_TAG);
		mob.setPersistenceRequired();
	}

	/** Makes a mob a tower mob of this floor, in this element, at full health. */
	public static void makeTowerMob(final Mob mob, final int floor, final TowerElement element) {
		makeTowerMob(mob, floor, element, TowerRank.MOB);
	}

	/** Makes a mob a tower mob of this floor and rank, in this element, at full health. */
	public static void makeTowerMob(final Mob mob, final int floor, final TowerElement element, final TowerRank rank) {
		makeTowerMob(mob, floor, element, rank, levelOf(floor));
	}

	/** Makes a mob a tower mob of this floor and rank at a level of its own, as a lost room's mobs are. */
	public static void makeTowerMob(final Mob mob, final int floor, final TowerElement element, final TowerRank rank, final int level) {
		AttributeInstance health = mob.getAttribute(Attributes.MAX_HEALTH);
		double want = health.getBaseValue() * SpawnScaling.healthMultiplier(level) * rank.healthFactor();
		double held = Math.min(want, healthCap());
		// The floor alone sets a tower mob's health: a zombie leader's bonus or any other is set aside.
		for (AttributeModifier other : List.copyOf(health.getModifiers())) {
			// The rpg mod's health scale is not a bonus.
			if (!other.id().getNamespace().equals("mod-stella-rpg")) {
				health.removeModifier(other.id());
			}
		}
		health.addPermanentModifier(new AttributeModifier(HEALTH_ID, held - health.getBaseValue(), AttributeModifier.Operation.ADD_VALUE));
		AttributeInstance armor = mob.getAttribute(Attributes.ARMOR);
		if (armor != null) {
			armor.removeModifier(ARMOR_ID);
			double room = Math.max(0.0, TowerCurve.ARMOR_CAP - armor.getValue());
			armor.addPermanentModifier(new AttributeModifier(ARMOR_ID, Math.min(room, TowerCurve.armorBonus(floor)), AttributeModifier.Operation.ADD_VALUE));
		}
		AttributeInstance speed = mob.getAttribute(Attributes.MOVEMENT_SPEED);
		if (speed != null) {
			speed.removeModifier(SPEED_ID);
			speed.addPermanentModifier(new AttributeModifier(SPEED_ID, TowerCurve.speedBonus(floor), AttributeModifier.Operation.ADD_MULTIPLIED_BASE));
		}
		mob.setHealth(mob.getMaxHealth());
		mob.setAttached(STATE, new State(floor, element, want / held, rank));
		mob.addTag(TAG);
		mob.addTag(NO_SPAWN_ROLL_TAG);
		if (rank == TowerRank.ELITE) {
			mob.addTag(MOBS_ELITE_TAG);
		} else if (rank == TowerRank.BOSS) {
			mob.addTag(MOBS_BOSS_TAG);
		}
		// Its hits take the mobs mod's level path; the health is the tower's own.
		mob.addTag(StellaMobs.SELF_SCALED_TAG);
		((AttachmentTarget) mob).setAttached(ThreatState.TYPE, new ThreatState(level, 0));
		mob.setPersistenceRequired();
		net.minecraft.network.chat.MutableComponent name = Component.empty();
		if (rank != TowerRank.MOB) {
			name.append(Component.literal(rank.label() + " ").withStyle(rank.color()));
		}
		name.append(Component.literal(element.label() + " ").withStyle(element.color())).append(mob.getType().getDescription());
		mob.setCustomName(name);
	}

	/** Sends away anything riding the mob or carrying it, so a jockey never enters the tower half made. */
	public static void settle(final Mob mob) {
		for (Entity rider : List.copyOf(mob.getPassengers())) {
			rider.stopRiding();
			rider.discard();
		}
		Entity vehicle = mob.getVehicle();
		if (vehicle != null) {
			mob.stopRiding();
			vehicle.discard();
		}
	}

	/** Raises one tower mob on the floor, somewhere clear and away from every player; null if none fit. */
	public static @Nullable Mob spawnOne(final ServerLevel tower, final int floor) {
		TowerPlan plan = TowerPlan.at(tower, floor);
		return spawnOne(tower, floor, plan, playersOn(tower, floor), -1);
	}

	/** Rolls the rank for a regular floor mob: Elite-tagged from Floor 20+, rare Boss-tagged from Floor 50+. */
	public static TowerRank rollSpawnRank(final int floor, final RandomSource random) {
		if (floor >= BOSS_TIER_FLOOR && random.nextDouble() < FLOOR_BOSS_CHANCE) {
			return TowerRank.BOSS;
		}
		if (floor >= ELITE_TIER_FLOOR && random.nextDouble() < FLOOR_ELITE_CHANCE) {
			return TowerRank.ELITE;
		}
		return TowerRank.MOB;
	}

	private static @Nullable Mob spawnOne(final ServerLevel tower, final int floor, final TowerPlan plan, final List<ServerPlayer> players, final int sector) {
		RandomSource random = tower.getRandom();
		List<EntityType<? extends Mob>> pool = poolOf(tower, floor);
		EntityType<? extends Mob> type = pool.get(random.nextInt(pool.size()));
		Mob mob = type.create(tower, EntitySpawnReason.EVENT);
		if (mob == null) {
			return null;
		}
		BlockPos origin = TowerLayout.origin(floor);
		// Finalized first: a magma cube's size, and so the room it needs, is only drawn here.
		BlockPos middle = origin.offset(plan.width() / 2, 0, plan.depth() / 2);
		mob.snapTo(Vec3.atBottomCenterOf(middle));
		mob.finalizeSpawn(tower, tower.getCurrentDifficultyAt(middle), EntitySpawnReason.EVENT, null);
		settle(mob);
		if (!placeInRoom(tower, floor, plan, players, mob, random, sector)) {
			mob.discard();
			return null;
		}
		TowerRank rank = rollSpawnRank(floor, random);
		makeTowerMob(mob, floor, TowerElement.values()[random.nextInt(TowerElement.values().length)], rank);
		if (!tower.addFreshEntity(mob)) {
			return null;
		}
		if (rank == TowerRank.BOSS) {
			TowerElites.showBar(mob);
		}
		return mob;
	}

	/** Finds the mob a spot on any story of the floor, clear and away from every player; false if none fit in the tries. */
	public static boolean placeInRoom(final ServerLevel tower, final int floor, final Mob mob, final RandomSource random) {
		return placeInRoom(tower, floor, TowerPlan.at(tower, floor), playersOn(tower, floor), mob, random, -1);
	}

	/** Whether this floor is a Gladiator Arena boss floor (every third boss floor: 30, 60, 90, ...). */
	public static boolean isGladiatorArena(final int floor) {
		return floor > 0 && floor % 10 == 0 && ((floor / 10 - 1) % 3) == 2;
	}

	/**
	 * Four cardinal side-gate positions around the perimeter of a Gladiator Arena floor,
	 * keeping reinforcements entering from the edges while the Boss holds the center.
	 */
	public static List<BlockPos> gladiatorSideGates(final TowerPlan plan) {
		BlockPos origin = plan.origin();
		int width = plan.width();
		int depth = plan.depth();
		int midX = width / 2;
		int midZ = depth / 2;
		int[][] coords = {
			{midX, Math.min(2, depth - 2)},
			{midX, Math.max(1, depth - 3)},
			{Math.min(2, width - 2), midZ},
			{Math.max(1, width - 3), midZ}
		};
		List<BlockPos> gates = new ArrayList<>(4);
		for (int[] c : coords) {
			int lx = c[0];
			int lz = c[1];
			int sy = plan.isBiome() ? plan.standY(lx, lz) : 0;
			if (sy < TowerWalk.LOW) {
				sy = 0;
			}
			gates.add(new BlockPos(origin.getX() + lx, TowerLayout.BASE_Y + sy, origin.getZ() + lz));
		}
		return List.copyOf(gates);
	}

	/**
	 * Derives 4-6 deterministic spawn zone centers for a floor from {@code (seed, floor)} that never
	 * overlap the safe zone or forecourt, leaving predictable ad-hoc safe pockets between them.
	 */
	public static List<BlockPos> spawnZonesFor(final long seed, final int floor, final TowerPlan plan) {
		java.util.Random rng = new java.util.Random(TowerPlan.mix(seed ^ SPAWN_ZONE_SALT ^ (floor * 0x9E3779B97F4A7C15L)));
		int target = SPAWN_ZONE_MIN + rng.nextInt(SPAWN_ZONE_MAX - SPAWN_ZONE_MIN + 1);
		BlockPos origin = plan.origin();
		List<TowerStory> stories = plan.stories();
		int margin = Math.min(SPAWN_ZONE_RADIUS + 1, Math.max(1, Math.min(plan.width(), plan.depth()) / 4));
		int minX = Math.max(1, margin);
		int maxX = Math.max(minX, plan.width() - 1 - margin);
		int minZ = Math.max(1, margin);
		int maxZ = Math.max(minZ, plan.depth() - 1 - margin);
		int spanX = maxX - minX + 1;
		int spanZ = maxZ - minZ + 1;
		int arrivalClearSq = (SPAWN_ZONE_RADIUS + 4) * (SPAWN_ZONE_RADIUS + 4);
		List<BlockPos> zones = new ArrayList<>(target);
		for (int pass = 0; pass < 2 && zones.size() < target; pass++) {
			int minSpacingSq = pass == 0 ? SPAWN_ZONE_MIN_SPACING * SPAWN_ZONE_MIN_SPACING : (SPAWN_ZONE_RADIUS * 2) * (SPAWN_ZONE_RADIUS * 2);
			for (int attempt = 0; attempt < 96 && zones.size() < target; attempt++) {
				int lx = minX + rng.nextInt(spanX);
				int lz = minZ + rng.nextInt(spanZ);
				int sy = plan.isBiome() ? plan.standY(lx, lz) : stories.get(rng.nextInt(stories.size())).y();
				if (sy < TowerWalk.LOW || (plan.isBiome() && plan.biome().inDais(plan, lx, lz))) {
					continue;
				}
				int adx = lx - plan.arrivalX();
				int adz = lz - plan.arrivalZ();
				if (adx * adx + adz * adz < arrivalClearSq) {
					continue;
				}
				if (zoneOverlapsProtected(plan, lx, sy, lz, SPAWN_ZONE_RADIUS)) {
					continue;
				}
				BlockPos candidate = new BlockPos(origin.getX() + lx, TowerLayout.BASE_Y + sy, origin.getZ() + lz);
				boolean tooCloseToOther = false;
				for (BlockPos existing : zones) {
					int dx = candidate.getX() - existing.getX();
					int dz = candidate.getZ() - existing.getZ();
					if (dx * dx + dz * dz < minSpacingSq) {
						tooCloseToOther = true;
						break;
					}
				}
				if (!tooCloseToOther) {
					zones.add(candidate);
				}
			}
		}
		return List.copyOf(zones);
	}

	private static boolean zoneOverlapsProtected(final TowerPlan plan, final int cx, final int sy, final int cz, final int radius) {
		int rSq = radius * radius;
		for (int dx = -radius; dx <= radius; dx++) {
			for (int dz = -radius; dz <= radius; dz++) {
				if (dx * dx + dz * dz > rSq) {
					continue;
				}
				int x = cx + dx;
				int z = cz + dz;
				if (plan.inSafeZone(x, sy, z) || TowerSafety.inForecourt(plan, x, sy, z)) {
					return true;
				}
			}
		}
		return false;
	}

	private static boolean placeInRoom(final ServerLevel tower, final int floor, final TowerPlan plan, final List<ServerPlayer> players,
		final Mob mob, final RandomSource random, final int sector) {
		BlockPos origin = TowerLayout.origin(floor);
		Vec3 arrival = plan.arrivalPos();
		Vec3 arrivalEye = arrival.add(0.0, EYE_HEIGHT, 0.0);
		boolean arrivalProtected = TowerSafety.inForecourt(plan, plan.arrivalX(), 0, plan.arrivalZ())
			|| plan.inSafeZone(plan.arrivalX(), 0, plan.arrivalZ());
		List<TowerStory> stories = plan.stories();
		List<Vec3> eyes = new ArrayList<>();
		for (ServerPlayer player : players) {
			eyes.add(player.getEyePosition());
		}
		if (eyes.isEmpty()) {
			eyes.add(arrivalEye);
		}
		int roomMaxX = Math.max(1, plan.width() - 2);
		int roomMaxZ = Math.max(1, plan.depth() - 2);

		// On Gladiator Arena boss floors, prefer spawning reinforcements from the 4 cardinal side-gates.
		if (isGladiatorArena(floor)) {
			List<BlockPos> gates = gladiatorSideGates(plan);
			for (int attempt = 0; attempt < SPAWN_ZONE_TRIES; attempt++) {
				BlockPos gate = gates.get(random.nextInt(gates.size()));
				int lx = Math.max(1, Math.min(roomMaxX, gate.getX() - origin.getX() + random.nextInt(SIDE_GATE_RADIUS * 2 + 1) - SIDE_GATE_RADIUS));
				int lz = Math.max(1, Math.min(roomMaxZ, gate.getZ() - origin.getZ() + random.nextInt(SIDE_GATE_RADIUS * 2 + 1) - SIDE_GATE_RADIUS));
				int sy = plan.isBiome() ? plan.standY(lx, lz) : gate.getY() - TowerLayout.BASE_Y;
				if (tryPlaceAt(tower, plan, origin, players, mob, random, arrival, arrivalEye, arrivalProtected, eyes, lx, lz, sy, attempt)) {
					return true;
				}
			}
		}

		// Preferentially spawn within SPAWN_ZONE_RADIUS blocks of the floor's deterministic spawn zones.
		List<BlockPos> zones = spawnZonesFor(plan.seed(), floor, plan);
		if (!zones.isEmpty()) {
			List<BlockPos> preferred = zones;
			if (sector >= 0 && sector < SECTORS) {
				List<BlockPos> inSector = new ArrayList<>();
				for (BlockPos zone : zones) {
					if (sectorOf(plan, zone) == sector) {
						inSector.add(zone);
					}
				}
				if (!inSector.isEmpty()) {
					preferred = inSector;
				}
			}
			for (int attempt = 0; attempt < SPAWN_ZONE_TRIES; attempt++) {
				BlockPos zone = preferred.get(random.nextInt(preferred.size()));
				int dx = random.nextInt(SPAWN_ZONE_RADIUS * 2 + 1) - SPAWN_ZONE_RADIUS;
				int dz = random.nextInt(SPAWN_ZONE_RADIUS * 2 + 1) - SPAWN_ZONE_RADIUS;
				if (dx * dx + dz * dz > SPAWN_ZONE_RADIUS * SPAWN_ZONE_RADIUS) {
					continue;
				}
				int lx = Math.max(1, Math.min(roomMaxX, zone.getX() - origin.getX() + dx));
				int lz = Math.max(1, Math.min(roomMaxZ, zone.getZ() - origin.getZ() + dz));
				int sy = plan.isBiome() ? plan.standY(lx, lz) : zone.getY() - TowerLayout.BASE_Y;
				if (tryPlaceAt(tower, plan, origin, players, mob, random, arrival, arrivalEye, arrivalProtected, eyes, lx, lz, sy, attempt)) {
					return true;
				}
			}
		}

		// Clean fallback to existing sector-wide valid spot search if zones are obstructed.
		int minX = 1;
		int maxX = roomMaxX;
		int minZ = 1;
		int maxZ = roomMaxZ;
		if (sector >= 0 && sector < SECTORS) {
			int midX = 1 + Math.max(1, (plan.width() - 2) / 2);
			int midZ = 1 + Math.max(1, (plan.depth() - 2) / 2);
			if ((sector & 1) == 0) {
				maxX = Math.max(minX, midX - 1);
			} else {
				minX = Math.min(maxX, midX);
			}
			if ((sector & 2) == 0) {
				maxZ = Math.max(minZ, midZ - 1);
			} else {
				minZ = Math.min(maxZ, midZ);
			}
		}
		int spanX = maxX - minX + 1;
		int spanZ = maxZ - minZ + 1;
		for (int attempt = 0; attempt < SPAWN_TRIES; attempt++) {
			int lx = minX + random.nextInt(spanX);
			int lz = minZ + random.nextInt(spanZ);
			int sy = plan.isBiome() ? plan.standY(lx, lz) : stories.get(random.nextInt(stories.size())).y();
			if (tryPlaceAt(tower, plan, origin, players, mob, random, arrival, arrivalEye, arrivalProtected, eyes, lx, lz, sy, attempt)) {
				return true;
			}
		}
		return false;
	}

	private static boolean tryPlaceAt(final ServerLevel tower, final TowerPlan plan, final BlockPos origin, final List<ServerPlayer> players,
		final Mob mob, final RandomSource random, final Vec3 arrival, final Vec3 arrivalEye, final boolean arrivalProtected,
		final List<Vec3> eyes, final int lx, final int lz, final int sy, final int attempt) {
		if (sy < TowerWalk.LOW || (plan.isBiome() && plan.biome().inDais(plan, lx, lz))) {
			return false;
		}
		BlockPos feet = new BlockPos(origin.getX() + lx, TowerLayout.BASE_Y + sy, origin.getZ() + lz);
		Vec3 spot = spotFor(mob, feet);
		double clear = plan.isBiome() ? BIOME_ARRIVAL_CLEAR : MIN_PLAYER_DISTANCE;
		if (!tower.isLoaded(feet) || spot.distanceTo(arrival) < clear || tooClose(players, spot)
			|| inSafeZone(plan, mob, spot) || TowerMerchants.forbids(tower, spot)) {
			return false;
		}
		mob.snapTo(spot.x, spot.y, spot.z, random.nextFloat() * 360.0F, 0.0F);
		if (TowerSafety.touchesForecourt(plan, mob.getBoundingBox())) {
			return false;
		}
		if (standsFree(tower, mob, feet)) {
			if (arrivalProtected && hasLineOfSight(tower, mob, arrivalEye)) {
				return false;
			}
			if (plan.isBiome() && attempt < HIDDEN_TRIES && seenFrom(tower, mob, eyes)) {
				return false;
			}
			return true;
		}
		return false;
	}

	/** Whether any of the eyes has a clear line to the mob's eyes. */
	private static boolean seenFrom(final ServerLevel tower, final Mob mob, final List<Vec3> eyes) {
		for (Vec3 eye : eyes) {
			if (hasLineOfSight(tower, mob, eye)) {
				return true;
			}
		}
		return false;
	}

	private static boolean hasLineOfSight(final ServerLevel tower, final Mob mob, final Vec3 eye) {
		Vec3 to = mob.getEyePosition();
		return tower.clip(new ClipContext(eye, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mob)).getType() == HitResult.Type.MISS;
	}

	/**
	 * Whether a body in the tower may land at a spot by a teleport of its own: in the room of the floor it stands in, from
	 * the base up to {@code ceiling} blocks over it and under the floor's roof. Outside the tower there is no rule.
	 */
	public static boolean mayLandAt(final LivingEntity self, final BlockPos target, final int ceiling) {
		if (!(self.level() instanceof ServerLevel tower) || !tower.dimension().equals(TowerTravel.TOWER)) {
			return true;
		}
		int floor = TowerLayout.floorAt(self.blockPosition());
		if (floor <= 0) {
			return false;
		}
		BlockPos origin = TowerLayout.origin(floor);
		TowerPlan plan = TowerPlan.atQuiet(tower, floor);
		int top = TowerLayout.BASE_Y + Math.min(ceiling, plan.roofY());
		return target.getX() >= origin.getX() && target.getX() < origin.getX() + plan.width()
			&& target.getZ() >= origin.getZ() && target.getZ() < origin.getZ() + plan.depth()
			&& target.getY() >= TowerLayout.BASE_Y && target.getY() < top;
	}

	/** Whether any part of a mob standing here would be inside one of the floor's safe zones. */
	static boolean inSafeZone(final TowerPlan plan, final Mob mob, final Vec3 spot) {
		BlockPos origin = plan.origin();
		double half = mob.getBbWidth() / 2.0;
		int lowX = (int) Math.floor(spot.x - half) - origin.getX();
		int highX = (int) Math.floor(spot.x + half) - origin.getX();
		int lowZ = (int) Math.floor(spot.z - half) - origin.getZ();
		int highZ = (int) Math.floor(spot.z + half) - origin.getZ();
		int lowY = (int) Math.floor(spot.y) - TowerLayout.BASE_Y;
		int highY = (int) Math.floor(spot.y + mob.getBbHeight()) - TowerLayout.BASE_Y;
		for (int x = lowX; x <= highX; x++) {
			for (int z = lowZ; z <= highZ; z++) {
				for (int y = lowY; y <= highY; y++) {
					if (plan.inSafeZone(x, y, z)) {
						return true;
					}
				}
			}
		}
		return false;
	}

	/**
	 * Where on a block a mob stands: its middle, or for a mob broader than a block its corner, which is the
	 * middle of a two by two path; at a block's middle such a mob would need three blocks clear.
	 */
	public static Vec3 spotFor(final Mob mob, final BlockPos feet) {
		return mob.getBbWidth() > 1.0F ? new Vec3(feet.getX(), feet.getY(), feet.getZ()) : Vec3.atBottomCenterOf(feet);
	}

	/** On solid ground, with the mob's whole body clear of every block. */
	static boolean standsFree(final ServerLevel tower, final Mob mob, final BlockPos feet) {
		return tower.getBlockState(feet.below()).isFaceSturdy(tower, feet.below(), net.minecraft.core.Direction.UP)
			&& tower.noCollision(mob, mob.getBoundingBox());
	}

	private static boolean tooClose(final List<ServerPlayer> players, final Vec3 spot) {
		for (ServerPlayer player : players) {
			if (player.position().distanceTo(spot) < MIN_PLAYER_DISTANCE) {
				return true;
			}
		}
		return false;
	}

	static List<ServerPlayer> playersOn(final ServerLevel tower, final int floor) {
		List<ServerPlayer> on = new ArrayList<>();
		for (ServerPlayer player : tower.players()) {
			if (!player.isSpectator() && TowerLayout.roomAt(player.blockPosition()) == floor) {
				on.add(player);
			}
		}
		return on;
	}

	/**
	 * The box a floor's mobs are searched in: the largest room, whatever the floor's own size. A smaller room has only void
	 * past its walls, and the next floor's cell lies beyond the box.
	 */
	static AABB room(final int floor) {
		BlockPos o = TowerLayout.origin(floor);
		return new AABB(o.getX(), o.getY() - 1, o.getZ(), o.getX() + TowerLayout.MAX_SIZE, o.getY() + TowerLayout.ROOM_HEIGHT, o.getZ() + TowerLayout.MAX_SIZE);
	}

	/** The most tower mobs a floor holds: the base cap times the root of the floor's area factor, unless a test pinned it. */
	public static int floorCap(final ServerLevel tower, final int floor) {
		Integer pinned = PINNED_CAP.get(floor);
		return pinned != null ? pinned : scaledMobs(capOf(floor), TowerPlan.at(tower, floor));
	}

	/** The most mobs a base-size floor holds: {@link #FIRST_FLOOR_CAP} on floor 1, then {@link #CAP_PER_FLOOR} more a floor, to {@link #FLOOR_CAP}. */
	public static int capOf(final int floor) {
		return Math.min(FLOOR_CAP, FIRST_FLOOR_CAP + Math.max(0, floor - 1) * CAP_PER_FLOOR);
	}

	/** The mobs a round of spawning adds to a floor at most: the base batch times the root of the area factor. */
	public static int spawnBatch(final ServerLevel tower, final int floor) {
		return scaledMobs(SPAWN_BATCH, TowerPlan.at(tower, floor));
	}

	/** A count made for the base floor, made for the plan's floor: times its area against the base floor's, to the nearest whole. */
	public static int scaled(final int base, final TowerPlan plan) {
		return (int) Math.round(base * plan.areaFactor());
	}

	/** A mob count scaled by the square root of the floor's area factor, to the nearest whole. */
	static int scaledMobs(final int base, final TowerPlan plan) {
		return (int) Math.round(base * Math.sqrt(plan.areaFactor()));
	}

	/** Tower mobs standing on the floor now; its own record, not a kind, says which floor a mob is of. */
	public static int count(final ServerLevel tower, final int floor) {
		return tower.getEntitiesOfClass(Mob.class, room(floor), mob -> {
			State state = stateOf(mob);
			// A ghost stands on the players' side, outside the floor's cap.
			return mob.isAlive() && state != null && state.floor() == floor && state.rank() == TowerRank.MOB && !(mob instanceof Ghostly);
		}).size();
	}

	/** The test seam: a floor's pinned mob cap; null restores the shipped one. */
	private static final Map<Integer, Integer> PINNED_CAP = new java.util.concurrent.ConcurrentHashMap<>();

	public static void pinFloorCap(final int floor, final @Nullable Integer cap) {
		if (cap == null) {
			PINNED_CAP.remove(floor);
		} else {
			PINNED_CAP.put(floor, cap);
		}
	}

	/** Per-server transient encounter state for occupied positive floors. */
	private static final Map<MinecraftServer, Map<Integer, Encounter>> ENCOUNTERS = new HashMap<>();

	private static final class Encounter {
		final int cap;
		final int initialBudget;
		final boolean automaticDisabled;
		final int[] sectorRemaining = new int[SECTORS];
		final Set<UUID> spawnedIds = new HashSet<>();
		int wave1Remaining;
		int wave2Remaining;
		int successfulSpawns;
		int sectorCursor;
		int failedPasses;
		boolean wave2Unlocked;
		boolean completed;
		boolean hadCombatants;
		boolean wardensRolled;

		Encounter(final int cap, final int surviving) {
			this.cap = Math.max(0, cap);
			this.automaticDisabled = this.cap <= 0;
			int total = this.cap * WAVES_PER_VISIT;
			int fresh = Math.max(0, total - Math.max(0, surviving));
			this.initialBudget = fresh;
			this.wave1Remaining = Math.max(0, this.cap - Math.max(0, surviving));
			this.wave2Remaining = Math.max(0, fresh - this.wave1Remaining);
			this.hadCombatants = surviving > 0;
			int base = fresh / SECTORS;
			int rem = fresh % SECTORS;
			for (int s = 0; s < SECTORS; s++) {
				this.sectorRemaining[s] = base + (s < rem ? 1 : 0);
			}
			this.wave2Unlocked = this.wave1Remaining == 0 && this.wave2Remaining > 0 && surviving <= this.cap / 2;
			this.completed = this.automaticDisabled || remainingAllocations() == 0;
		}

		int remainingAllocations() {
			return this.wave1Remaining + this.wave2Remaining;
		}

		void recordSpawn(final UUID id, final int sector) {
			this.spawnedIds.add(id);
			this.successfulSpawns++;
			this.hadCombatants = true;
			this.failedPasses = 0;
			if (this.wave1Remaining > 0) {
				this.wave1Remaining--;
			} else if (this.wave2Remaining > 0) {
				this.wave2Remaining--;
			}
			if (sector >= 0 && sector < SECTORS && this.sectorRemaining[sector] > 0) {
				this.sectorRemaining[sector]--;
			} else {
				for (int i = 0; i < SECTORS; i++) {
					if (this.sectorRemaining[i] > 0) {
						this.sectorRemaining[i]--;
						break;
					}
				}
			}
			this.sectorCursor = (sector + 1) % SECTORS;
			if (remainingAllocations() == 0) {
				this.completed = true;
			}
		}

		void retireImpossible() {
			this.wave1Remaining = 0;
			this.wave2Remaining = 0;
			Arrays.fill(this.sectorRemaining, 0);
			this.completed = true;
		}
	}

	private static @Nullable Encounter encounterOf(final ServerLevel tower, final int floor) {
		Map<Integer, Encounter> byFloor = ENCOUNTERS.get(tower.getServer());
		return byFloor == null ? null : byFloor.get(floor);
	}

	static int remainingAllocations(final ServerLevel tower, final int floor) {
		Encounter encounter = encounterOf(tower, floor);
		return encounter == null ? 0 : encounter.remainingAllocations();
	}

	static int successfulSpawns(final ServerLevel tower, final int floor) {
		Encounter encounter = encounterOf(tower, floor);
		return encounter == null ? 0 : encounter.successfulSpawns;
	}

	static boolean encounterComplete(final ServerLevel tower, final int floor) {
		Encounter encounter = encounterOf(tower, floor);
		return encounter != null && encounter.completed;
	}

	static boolean encounterHadCombatants(final ServerLevel tower, final int floor) {
		Encounter encounter = encounterOf(tower, floor);
		return encounter != null && encounter.hadCombatants;
	}

	static boolean automaticWavesDisabled(final ServerLevel tower, final int floor) {
		return floorCap(tower, floor) <= 0;
	}

	private static int sectorOf(final TowerPlan plan, final BlockPos pos) {
		BlockPos origin = plan.origin();
		int lx = pos.getX() - origin.getX();
		int lz = pos.getZ() - origin.getZ();
		int midX = 1 + Math.max(1, (plan.width() - 2) / 2);
		int midZ = 1 + Math.max(1, (plan.depth() - 2) / 2);
		return (lx >= midX ? 1 : 0) | (lz >= midZ ? 2 : 0);
	}

	private static int[] sectorOrder(final Encounter encounter, final boolean[] occupiedSectors) {
		int[] order = new int[SECTORS];
		int idx = 0;
		for (int pass = 0; pass < 4; pass++) {
			boolean wantOccupied = (pass & 2) != 0;
			boolean wantBudget = (pass & 1) == 0;
			for (int i = 0; i < SECTORS; i++) {
				int s = (encounter.sectorCursor + i) % SECTORS;
				boolean hasBudget = encounter.sectorRemaining[s] > 0;
				if (occupiedSectors[s] == wantOccupied && hasBudget == wantBudget) {
					order[idx++] = s;
				}
			}
		}
		return order;
	}

	private static void tick(final MinecraftServer server) {
		int tickCount = server.getTickCount();
		boolean normalTick = tickCount % SPAWN_INTERVAL_TICKS == 0;
		boolean gladiatorTick = tickCount % GLADIATOR_SPAWN_INTERVAL_TICKS == 0;
		if (!normalTick && !gladiatorTick) {
			return;
		}
		ServerLevel tower = server.getLevel(TowerTravel.TOWER);
		Map<Integer, Encounter> byFloor = ENCOUNTERS.computeIfAbsent(server, ignored -> new HashMap<>());
		if (tower == null || tower.players().isEmpty()) {
			byFloor.clear();
			return;
		}
		Map<Integer, List<ServerPlayer>> occupied = new HashMap<>();
		for (ServerPlayer player : tower.players()) {
			int floor = TowerLayout.floorAt(player.blockPosition());
			if (floor > 0 && !player.isSpectator() && TowerFloors.isBuilt(tower, floor)) {
				occupied.computeIfAbsent(floor, ignored -> new ArrayList<>()).add(player);
			}
		}
		byFloor.keySet().retainAll(occupied.keySet());
		for (Map.Entry<Integer, List<ServerPlayer>> entry : occupied.entrySet()) {
			int floor = entry.getKey();
			if (isGladiatorArena(floor) ? !gladiatorTick : !normalTick) {
				continue;
			}
			List<ServerPlayer> players = entry.getValue();
			// The whole room is held loaded while it is occupied, so no mob in it goes uncounted.
			TowerPlan plan = TowerPlan.at(tower, floor);
			BlockPos middle = TowerLayout.origin(floor).offset(plan.width() / 2, 0, plan.depth() / 2);
			tower.getChunkSource().addTicketWithRadius(TicketType.PORTAL, ChunkPos.containing(middle), TowerFloors.chunkRadius(plan));
			int living = count(tower, floor);
			final int initialLiving = living;
			Encounter encounter = byFloor.computeIfAbsent(floor, f -> new Encounter(floorCap(tower, f), initialLiving));
			if (floor % 10 == 5 && !encounter.wardensRolled) {
				encounter.wardensRolled = true;
				trySpawnAscensionWardens(tower, floor, plan, players, encounter);
			}
			TowerGhosts.haunt(tower, floor);
			GhostSquads.haunt(tower, floor);
			if (encounter.automaticDisabled || (!encounter.completed && living < encounter.cap)) {
				TowerPhantoms.haunt(tower, floor);
				TowerShamans.haunt(tower, floor);
				living = count(tower, floor);
				if (living > 0) {
					encounter.hadCombatants = true;
				}
			}
			if (encounter.completed || encounter.automaticDisabled) {
				continue;
			}
			if (encounter.wave1Remaining == 0 && !encounter.wave2Unlocked) {
				if (living <= encounter.cap / 2) {
					encounter.wave2Unlocked = true;
				} else {
					continue;
				}
			}
			int waveBudget = encounter.wave1Remaining > 0 ? encounter.wave1Remaining : encounter.wave2Remaining;
			int room = Math.max(0, encounter.cap - living);
			int toSpawn = Math.min(Math.min(waveBudget, room), spawnBatch(tower, floor));
			if (toSpawn <= 0) {
				continue;
			}
			boolean[] occupiedSectors = new boolean[SECTORS];
			for (ServerPlayer player : players) {
				occupiedSectors[sectorOf(plan, player.blockPosition())] = true;
			}
			boolean[] blockedThisTick = new boolean[SECTORS];
			int spawnedThisTick = 0;
			for (int i = 0; i < toSpawn; i++) {
				int[] order = sectorOrder(encounter, occupiedSectors);
				Mob spawned = null;
				int chosen = -1;
				for (int s : order) {
					if (blockedThisTick[s]) {
						continue;
					}
					Mob candidate = spawnOne(tower, floor, plan, players, s);
					if (candidate != null) {
						spawned = candidate;
						chosen = s;
						break;
					}
					blockedThisTick[s] = true;
				}
				if (spawned != null) {
					encounter.recordSpawn(spawned.getUUID(), chosen);
					spawnedThisTick++;
				} else {
					encounter.failedPasses++;
					if (encounter.failedPasses >= MAX_FAILED_PASSES) {
						encounter.retireImpossible();
					}
					break;
				}
			}
		}
	}

	/**
	 * On floors ending in 5 ({@code floor % 10 == 5}), optionally rolls a random appearance of Aurelius and/or Vespera
	 * via the {@code mod-stella-rpg:ascension} ObjectShare bridge once the wardens have been defeated.
	 */
	private static void trySpawnAscensionWardens(final ServerLevel tower, final int floor, final TowerPlan plan,
		final List<ServerPlayer> players, final Encounter encounter) {
		Object rawShare = FabricLoader.getInstance().getObjectShare().get(ASCENSION_SHARE_KEY);
		if (!(rawShare instanceof Map<?, ?> bridge)) {
			return;
		}
		Object rawDefeated = bridge.get("wardensDefeated");
		if (!(rawDefeated instanceof Function<?, ?> defeatedFn)) {
			return;
		}
		Boolean defeated;
		try {
			@SuppressWarnings("unchecked")
			Boolean result = ((Function<MinecraftServer, Boolean>) defeatedFn).apply(tower.getServer());
			defeated = result;
		} catch (RuntimeException | LinkageError failure) {
			StellaTower.LOGGER.warn("[TOWER] ascension bridge wardensDefeated failed on floor {}: {}", floor, failure.toString());
			return;
		}
		if (!Boolean.TRUE.equals(defeated)) {
			return;
		}
		RandomSource random = tower.getRandom();
		double roll = random.nextDouble();
		if (roll < 0.35) {
			spawnAscensionWarden(tower, floor, plan, players, bridge, "spawnAurelius", random, encounter);
		} else if (roll < 0.70) {
			spawnAscensionWarden(tower, floor, plan, players, bridge, "spawnVespera", random, encounter);
		} else if (roll < 0.85) {
			spawnAscensionWarden(tower, floor, plan, players, bridge, "spawnAurelius", random, encounter);
			spawnAscensionWarden(tower, floor, plan, players, bridge, "spawnVespera", random, encounter);
		}
	}

	@SuppressWarnings("unchecked")
	private static void spawnAscensionWarden(final ServerLevel tower, final int floor, final TowerPlan plan,
		final List<ServerPlayer> players, final Map<?, ?> bridge, final String key, final RandomSource random, final Encounter encounter) {
		Object rawSpawner = bridge.get(key);
		if (!(rawSpawner instanceof BiFunction<?, ?, ?> spawner)) {
			return;
		}
		Vec3 spot = findCombatSpot(tower, floor, plan, players, random);
		if (spot == null) {
			return;
		}
		try {
			Object made = ((BiFunction<ServerLevel, Vec3, Object>) spawner).apply(tower, spot);
			if (made instanceof Mob mob) {
				if (tower.getEntity(mob.getUUID()) == null) {
					tower.addFreshEntity(mob);
				}
				mob.addTag(TowerMerchantEffects.TOWER_WARDEN_TAG);
				adopt(mob, floor, TowerElement.values()[random.nextInt(TowerElement.values().length)], TowerRank.ELITE);
				encounter.hadCombatants = true;
			}
		} catch (RuntimeException | LinkageError failure) {
			StellaTower.LOGGER.warn("[TOWER] ascension bridge {} failed on floor {}: {}", key, floor, failure.toString());
		}
	}

	/** Picks a clear combat-room spot away from the safe zone, forecourt, arrival, players, and merchants. */
	private static @Nullable Vec3 findCombatSpot(final ServerLevel tower, final int floor, final TowerPlan plan,
		final List<ServerPlayer> players, final RandomSource random) {
		BlockPos origin = TowerLayout.origin(floor);
		Vec3 arrival = plan.arrivalPos();
		List<TowerStory> stories = plan.stories();
		int minX = 1;
		int maxX = Math.max(1, plan.width() - 2);
		int minZ = 1;
		int maxZ = Math.max(1, plan.depth() - 2);
		int spanX = maxX - minX + 1;
		int spanZ = maxZ - minZ + 1;
		double clear = plan.isBiome() ? BIOME_ARRIVAL_CLEAR : MIN_PLAYER_DISTANCE;
		for (int attempt = 0; attempt < SPAWN_TRIES; attempt++) {
			int lx = minX + random.nextInt(spanX);
			int lz = minZ + random.nextInt(spanZ);
			int sy = plan.isBiome() ? plan.standY(lx, lz) : stories.get(random.nextInt(stories.size())).y();
			if (sy < TowerWalk.LOW || plan.isBiome() && plan.biome().inDais(plan, lx, lz)) {
				continue;
			}
			if (plan.inSafeZone(lx, sy, lz) || TowerSafety.inForecourt(plan, lx, sy, lz)) {
				continue;
			}
			BlockPos feet = new BlockPos(origin.getX() + lx, TowerLayout.BASE_Y + sy, origin.getZ() + lz);
			Vec3 spot = Vec3.atBottomCenterOf(feet);
			if (!tower.isLoaded(feet) || spot.distanceTo(arrival) < clear || tooClose(players, spot)
				|| TowerMerchants.forbids(tower, spot)) {
				continue;
			}
			if (tower.getBlockState(feet.below()).isFaceSturdy(tower, feet.below(), net.minecraft.core.Direction.UP)
				&& tower.getBlockState(feet).getCollisionShape(tower, feet).isEmpty()
				&& tower.getBlockState(feet.above()).getCollisionShape(tower, feet.above()).isEmpty()) {
				return spot;
			}
		}
		return null;
	}

	/** A hit's damage once the tower has had its say: a tower mob's rank hits harder, and a big one takes less. */
	public static float scaleDamage(final LivingEntity victim, final DamageSource source, final float amount) {
		// A weapon rune multiplies the blow as it is struck; armor runes turn a tower mob's blow as it lands.
		// Stored heat is added after the tier, so a weapon rune does not multiply it.
		float scaled = RuneEffects.soaked(victim, source, RuneGuards.kindle(victim, source, TowerRunes.weapon(victim, source, amount)));
		if (source.getEntity() instanceof LivingEntity attacker && attacker != victim) {
			State from = stateOf(attacker);
			if (from != null) {
				// The level part comes from the mobs mod; adding it here would scale the hit twice.
				scaled = (float) (scaled * from.rank().damageFactor());
				scaled = TowerRunes.armor(victim, from.element(), scaled);
			}
		}
		State to = stateOf(victim);
		if (to != null && to.healthDivisor() > 1.0) {
			scaled = (float) (scaled / to.healthDivisor());
		}
		if (to != null) {
			scaled = (float) (scaled / TowerBuffs.healthFactor(victim));
		}
		return RuneGuards.guard(victim, source, scaled);
	}
}
