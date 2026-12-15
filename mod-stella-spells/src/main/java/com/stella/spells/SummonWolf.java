package com.stella.spells;

import com.mojang.serialization.Codec;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.DyedItemColor;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Summon Wolf, a spellbook of its own that no scroll copies. It tames one wolf to the caster. The wolf guards
 * the caster, follows it, carries an aura and can be ridden (see {@link SummonedWolf}). Its health grows with the
 * caster overall RPG stats, and a base number stands when the RPG mod is absent. Casting again while it lives
 * calls it to the caster side and heals it a little, at no cooldown.
 */
public final class SummonWolf {
	public static final Identifier ID = Identifier.fromNamespaceAndPath(Spellbooks.MOD_ID, "summon_wolf");
	/** Thirty seconds of rest between summons. */
	public static final int COOLDOWN_TICKS = 600;
	/** Five minutes of active life per summoned wolf. */
	public static final int DURATION_TICKS = 6000;
	/** Persistent entity tag marking post-rebalance wolves; legacy wolves without it are discarded on tick. */
	public static final String WOLF_V2_TAG = Spellbooks.MOD_ID + ".wolf_v2";
	/** A tamed wolf health, and what each point of the caster six stats adds to it. */
	public static final double BASE_HEALTH = 32.0;
	public static final double HEALTH_PER_STAT = 0.25;
	/** A tamed wolf bite damage, scaled with both caster ATK and MATK plus DEX and total RPG stats. */
	public static final double BASE_ATTACK_DAMAGE = 8.0;
	public static final double DAMAGE_PER_ATK = 0.65;
	public static final double DAMAGE_PER_MATK = 0.65;
	public static final double DAMAGE_PER_DEX = 0.25;
	public static final double DAMAGE_PER_STAT = 0.06;
	/** Multi-summon caps: 4 normal, 6 awakened. */
	public static final int MAX_WOLVES = 4;
	public static final int MAX_WOLVES_AWAKENED = 6;
	public static final int PACK_ALPHA_THRESHOLD = 4;
	public static final int WOLF_ARMOR_COLOR = 0x1B254B;
	/** Awakened wolf grants +35% HP and movement speed, and +25% scale. */
	public static final double AWAKENED_BONUS_FACTOR = 1.35;
	public static final double AWAKENED_SCALE_BONUS = 0.25;
	public static final String AWAKENED_TAG = Spellbooks.MOD_ID + ".summoned_wolf_awakened";
	public static final Identifier AWAKENED_SPEED_ID = Identifier.fromNamespaceAndPath(Spellbooks.MOD_ID, "summoned_wolf_awakened_speed");
	public static final Identifier AWAKENED_SCALE_ID = Identifier.fromNamespaceAndPath(Spellbooks.MOD_ID, "summoned_wolf_awakened_scale");
	public static final Identifier PACK_ALPHA_ATTACK_SPEED_ID = Identifier.fromNamespaceAndPath(Spellbooks.MOD_ID, "summoned_wolf_pack_alpha_attack_speed");
	/** The share of its own maximum health a living wolf recovers when its master casts the spell again. */
	public static final double RECALL_HEAL_FRACTION = 0.25;
	private static final int REFRESH_INTERVAL_TICKS = 20;
	/**
	 * The primary wolf bond saved with the master. Retained for backwards compatibility.
	 */
	public static final AttachmentType<UUID> BOND = AttachmentRegistry.create(
		Identifier.fromNamespaceAndPath(Spellbooks.MOD_ID, "summon_wolf_bond"),
		builder -> builder.persistent(UUIDUtil.CODEC).copyOnDeath()
	);
	/** Persistent remaining lifetime in ticks for a summoned wolf. */
	public static final AttachmentType<Integer> REMAINING_TICKS = AttachmentRegistry.create(
		Identifier.fromNamespaceAndPath(Spellbooks.MOD_ID, "summon_wolf_remaining_ticks"),
		builder -> builder.persistent(Codec.INT)
	);
	/** Each master's active wolves, by master id. */
	private static final Map<UUID, List<UUID>> SUMMONED = new ConcurrentHashMap<>();

	private SummonWolf() {
	}

	static void register() {
		ServerLifecycleEvents.SERVER_STOPPING.register(server -> SUMMONED.clear());
		ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
			if (!(entity instanceof SummonedWolf wolf) || !(level instanceof ServerLevel)) {
				return;
			}
			if (wolf.getOwnerReference() != null) {
				trackWolf(wolf.getOwnerReference().getUUID(), wolf.getUUID());
			}
		});
		ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
			if (entity instanceof SummonedWolf wolf && wolf.getOwnerReference() != null) {
				untrackWolf(wolf.getOwnerReference().getUUID(), wolf.getUUID());
			}
		});
		ServerTickEvents.END_SERVER_TICK.register(server -> {
			if (server.getTickCount() % REFRESH_INTERVAL_TICKS != 0) {
				return;
			}
			for (UUID masterId : List.copyOf(SUMMONED.keySet())) {
				ServerPlayer master = server.getPlayerList().getPlayer(masterId);
				if (master == null) {
					continue;
				}
				List<SummonedWolf> pack = findAll(server, masterId);
				if (pack.isEmpty()) {
					continue;
				}
				refreshPack(pack, master, false);
				for (SummonedWolf wolf : pack) {
					if (wolf.level() != master.level()) {
						recall(wolf, master);
					}
				}
			}
		});
	}

	/** Diminishing per-unit damage multiplier by active wolf count (1=100%..6=45%). */
	public static double packDamageMultiplier(final int count) {
		return switch (Math.max(1, count)) {
			case 1 -> 1.0;
			case 2 -> 0.80;
			case 3 -> 0.65;
			case 4 -> 0.55;
			case 5 -> 0.50;
			default -> 0.45;
		};
	}

	private static void trackWolf(final UUID masterId, final UUID wolfId) {
		List<UUID> list = SUMMONED.computeIfAbsent(masterId, k -> new CopyOnWriteArrayList<>());
		if (!list.contains(wolfId)) {
			list.add(wolfId);
		}
	}

	static void untrackWolf(final UUID masterId, final UUID wolfId) {
		List<UUID> list = SUMMONED.get(masterId);
		if (list != null) {
			list.remove(wolfId);
		}
	}

	/** The spell: summons a new wolf up to cap, or sneak-cast / at cap recalls all active wolves and heals them. */
	static boolean apply(final ServerPlayer caster, final Mob target, final Vec3 point, final SpellModifiers.CastModifiers modifiers) {
		List<SummonedWolf> active = findAll(caster.level().getServer(), caster.getUUID());
		int cap = modifiers.awakened() ? MAX_WOLVES_AWAKENED : MAX_WOLVES;
		if (!active.isEmpty() && (caster.isShiftKeyDown() || active.size() >= cap)) {
			boolean anyRecalled = false;
			for (SummonedWolf wolf : active) {
				if (modifiers.awakened()) {
					wolf.addTag(AWAKENED_TAG);
				}
				if (recall(wolf, caster)) {
					wolf.heal((float) (wolf.getMaxHealth() * RECALL_HEAL_FRACTION));
					anyRecalled = true;
				}
			}
			refreshPack(findAll(caster.level().getServer(), caster.getUUID()), caster, false);
			return anyRecalled;
		}
		SummonedWolf wolf = SpellEntities.SUMMONED_WOLF.create(caster.level(), EntitySpawnReason.MOB_SUMMONED);
		if (wolf == null) {
			return false;
		}
		wolf.addTag(SummonSkeleton.SUMMON_TAG);
		wolf.addTag(SummonSkeleton.OWNER_TAG_PREFIX + caster.getUUID());
		wolf.addTag(MobSpells.NO_BEHAVIOR_TAG);
		wolf.addTag(WOLF_V2_TAG);
		wolf.setAttached(REMAINING_TICKS, DURATION_TICKS);
		if (modifiers.awakened()) {
			wolf.addTag(AWAKENED_TAG);
		}
		wolf.setPersistenceRequired();
		wolf.tame(caster);
		wolf.applyCyanCollar();
		ItemStack armor = new ItemStack(Items.WOLF_ARMOR);
		armor.set(DataComponents.DYED_COLOR, new DyedItemColor(WOLF_ARMOR_COLOR));
		if (modifiers.awakened()) {
			armor.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
		}
		wolf.setItemSlot(EquipmentSlot.BODY, armor);
		wolf.setDropChance(EquipmentSlot.BODY, 0.0F);
		wolf.setCustomName(Component.literal(caster.getScoreboardName() + "'s Astral Direwolf"));
		Vec3 at = beside(caster);
		wolf.snapTo(at.x, at.y, at.z, caster.getYRot(), 0.0F);
		UUID previous = caster.getAttached(BOND);
		caster.setAttached(BOND, wolf.getUUID());
		if (!caster.level().addFreshEntity(wolf)) {
			caster.setAttached(BOND, previous);
			return false;
		}
		trackWolf(caster.getUUID(), wolf.getUUID());
		List<SummonedWolf> updatedPack = findAll(caster.level().getServer(), caster.getUUID());
		refreshPack(updatedPack, caster, false);
		refreshHealth(wolf, caster, true, updatedPack.size(), !updatedPack.isEmpty() && updatedPack.getFirst() == wolf);
		CastHits.touch(caster);
		caster.level().sendParticles(ParticleTypes.END_ROD, at.x, at.y + 0.8, at.z, 24, 0.4, 0.5, 0.4, 0.05);
		caster.level().playSound(null, at.x, at.y, at.z, SoundEvents.EVOKER_PREPARE_SUMMON, caster.getSoundSource(), 0.8F, 1.4F);
		Spellbooks.LOGGER.info("[SPELL] event=SUMMON_WOLF caster={} wolf={} health={} packSize={}",
			caster.getUUID(), wolf.getUUID(), wolf.getMaxHealth(), updatedPack.size());
		return true;
	}

	/** All living wolves of this master, wherever they are loaded. */
	public static List<SummonedWolf> findAll(final MinecraftServer server, final UUID master) {
		List<UUID> ids = SUMMONED.get(master);
		if (ids == null || ids.isEmpty()) {
			return List.of();
		}
		List<SummonedWolf> found = new ArrayList<>();
		for (UUID id : List.copyOf(ids)) {
			SummonedWolf match = null;
			for (ServerLevel level : server.getAllLevels()) {
				if (level.getEntity(id) instanceof SummonedWolf wolf && wolf.isAlive()) {
					match = wolf;
					break;
				}
			}
			if (match != null) {
				found.add(match);
			}
		}
		return found;
	}

	/** The first living wolf of this master, wherever it is loaded; null for none. */
	public static @Nullable SummonedWolf find(final MinecraftServer server, final UUID master) {
		List<SummonedWolf> all = findAll(server, master);
		return all.isEmpty() ? null : all.getFirst();
	}

	/** The wolf maximum health for this master: the base alone without the RPG mod, else the base plus the stats. */
	public static double maxHealthFor(final ServerPlayer master) {
		double total = RpgBridge.statTotal(master);
		return Double.isFinite(total) && total > 0.0 ? BASE_HEALTH + HEALTH_PER_STAT * total : BASE_HEALTH;
	}

	/** Caster's physical ATK in vanilla damage units (higher of melee/ranged RPG ATK, or vanilla ATTACK_DAMAGE). */
	public static double casterAtkVanilla(final ServerPlayer master) {
		double k = RpgBridge.k();
		double melee = RpgBridge.averageAtk(master, false);
		double ranged = RpgBridge.averageAtk(master, true);
		double bestRpg = Double.NaN;
		if (Double.isFinite(melee) && melee > 0.0) {
			bestRpg = melee;
		}
		if (Double.isFinite(ranged) && ranged > 0.0 && (!Double.isFinite(bestRpg) || ranged > bestRpg)) {
			bestRpg = ranged;
		}
		if (Double.isFinite(bestRpg)) {
			return bestRpg / k;
		}
		return Math.max(0.0, master.getAttributeValue(Attributes.ATTACK_DAMAGE));
	}

	/** Caster's magical MATK in vanilla damage units (average of RPG matkMin/matkMax, or 0 when absent). */
	public static double casterMatkVanilla(final ServerPlayer master) {
		double min = RpgBridge.matkMin(master);
		double max = RpgBridge.matkMax(master);
		if (Double.isFinite(min) && Double.isFinite(max) && (min > 0.0 || max > 0.0)) {
			return ((min + max) * 0.5) / RpgBridge.k();
		}
		return 0.0;
	}

	/** The wolf bite damage for this master: scales with both ATK and MATK, plus DEX and total RPG stats. */
	public static double attackDamageFor(final ServerPlayer master) {
		double atk = casterAtkVanilla(master);
		double matk = casterMatkVanilla(master);
		double dex = Math.max(0.0, UnbrokenVow.rpgStat(master, "dex"));
		double total = RpgBridge.statTotal(master);
		double statBonus = Double.isFinite(total) && total > 0.0 ? DAMAGE_PER_STAT * total : 0.0;
		return BASE_ATTACK_DAMAGE + DAMAGE_PER_ATK * atk + DAMAGE_PER_MATK * matk + DAMAGE_PER_DEX * dex + statBonus;
	}

	private static void refreshPack(final List<SummonedWolf> pack, final ServerPlayer master, final boolean full) {
		int count = pack.size();
		boolean packAlpha = count >= PACK_ALPHA_THRESHOLD;
		for (int i = 0; i < count; i++) {
			SummonedWolf wolf = pack.get(i);
			boolean isAlpha = packAlpha && i == 0;
			wolf.setPackState(count, isAlpha);
			String desiredName = isAlpha ? "Alpha Astral Direwolf" : master.getScoreboardName() + "'s Astral Direwolf";
			if (wolf.getCustomName() == null || !desiredName.equals(wolf.getCustomName().getString())) {
				wolf.setCustomName(Component.literal(desiredName));
			}
			refreshHealth(wolf, master, full, count, isAlpha);
		}
	}

	private static void refreshHealth(
		final SummonedWolf wolf, final ServerPlayer master, final boolean full, final int activeCount, final boolean isAlpha
	) {
		boolean awakened = wolf.entityTags().contains(AWAKENED_TAG);
		AttributeInstance attack = wolf.getAttribute(Attributes.ATTACK_DAMAGE);
		if (attack != null) {
			double dmg = attackDamageFor(master) * packDamageMultiplier(activeCount);
			if (attack.getBaseValue() != dmg) {
				attack.setBaseValue(dmg);
			}
		}
		AttributeInstance attackSpeed = wolf.getAttribute(Attributes.ATTACK_SPEED);
		if (attackSpeed != null) {
			if (activeCount >= PACK_ALPHA_THRESHOLD) {
				if (!attackSpeed.hasModifier(PACK_ALPHA_ATTACK_SPEED_ID)) {
					attackSpeed.addTransientModifier(new AttributeModifier(
						PACK_ALPHA_ATTACK_SPEED_ID, 0.20, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL
					));
				}
			} else {
				attackSpeed.removeModifier(PACK_ALPHA_ATTACK_SPEED_ID);
			}
		}
		AttributeInstance speed = wolf.getAttribute(Attributes.MOVEMENT_SPEED);
		if (speed != null) {
			if (awakened) {
				if (!speed.hasModifier(AWAKENED_SPEED_ID)) {
					speed.addTransientModifier(new AttributeModifier(
						AWAKENED_SPEED_ID, AWAKENED_BONUS_FACTOR - 1.0, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL
					));
				}
			} else {
				speed.removeModifier(AWAKENED_SPEED_ID);
			}
		}
		AttributeInstance scale = wolf.getAttribute(Attributes.SCALE);
		if (scale != null) {
			if (awakened) {
				if (!scale.hasModifier(AWAKENED_SCALE_ID)) {
					scale.addTransientModifier(new AttributeModifier(
						AWAKENED_SCALE_ID, AWAKENED_SCALE_BONUS, AttributeModifier.Operation.ADD_VALUE
					));
				}
			} else {
				scale.removeModifier(AWAKENED_SCALE_ID);
			}
		}
		AttributeInstance health = wolf.getAttribute(Attributes.MAX_HEALTH);
		if (health == null) {
			return;
		}
		double base = maxHealthFor(master) * (awakened ? AWAKENED_BONUS_FACTOR : 1.0);
		if (!full && health.getBaseValue() == base) {
			return;
		}
		float oldMaximum = wolf.getMaxHealth();
		float oldHealth = wolf.getHealth();
		health.setBaseValue(base);
		float fraction = oldMaximum <= 0.0F ? 1.0F : oldHealth / oldMaximum;
		wolf.setHealth(full ? wolf.getMaxHealth() : Math.max(1.0F, Math.min(wolf.getMaxHealth(), fraction * wolf.getMaxHealth())));
	}

	private static boolean recall(final SummonedWolf wolf, final ServerPlayer caster) {
		Vec3 at = beside(caster);
		Entity moved = wolf.level() == caster.level()
			? wolf
			: wolf.teleport(new TeleportTransition(caster.level(), at, Vec3.ZERO, caster.getYRot(), 0.0F, TeleportTransition.DO_NOTHING));
		if (moved == null) {
			return false;
		}
		moved.teleportTo(at.x, at.y, at.z);
		if (moved instanceof SummonedWolf servant) {
			servant.setTarget(null);
			servant.getNavigation().stop();
			trackWolf(caster.getUUID(), servant.getUUID());
			caster.setAttached(BOND, servant.getUUID());
		}
		caster.level().sendParticles(ParticleTypes.END_ROD, at.x, at.y + 0.8, at.z, 16, 0.4, 0.5, 0.4, 0.05);
		return true;
	}

	private static Vec3 beside(final ServerPlayer caster) {
		Vec3 look = caster.getLookAngle();
		Vec3 flat = new Vec3(look.x, 0.0, look.z);
		flat = flat.lengthSqr() < 1.0E-4 ? new Vec3(1.0, 0.0, 0.0) : flat.normalize();
		Vec3 at = caster.position().add(flat.scale(1.5));
		return CastingSpots.standing(caster.level(), at) ? at : caster.position();
	}
}
