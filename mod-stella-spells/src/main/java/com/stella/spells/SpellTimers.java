package com.stella.spells;

import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.tags.EntityTypeTags;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * What a spell leaves running after its cast: Flame Ring's burning aura, Gravity's hold on a mob's jump,
 * and Shadow Veil waiting for its wearer's first blow. All of it is keyed on the server's tick counter,
 * and all of it is forgotten when the server stops.
 */
public final class SpellTimers {
	public static final Identifier GRAVITY_MODIFIER_ID = Identifier.fromNamespaceAndPath(Spellbooks.MOD_ID, "gravity");
	public static final float NEGATIVE_FIELD_OUTGOING_MULTIPLIER = 1.25F;
	public static final float NEGATIVE_FIELD_INCOMING_MULTIPLIER = 0.75F;
	public static final double ELDER_GUARDIAN_NEGATIVE_FIELD_RADIUS = 12.0;
	private static final int ELDER_GUARDIAN_FIELD_REFRESH_TICKS = 40;
	private static final int ELDER_GUARDIAN_FIELD_VISUAL_DURATION = 45;

	record Aura(int endsAt, int nextPulse, double radius, float damage, int burnTicks, CastHits.PendingCredit credit) {
	}

	record Zone(ResourceKey<Level> dimension, UUID caster, Vec3 center, double radius, int endsAt, int nextPulse, double power,
		CastHits.PendingCredit credit) {
	}

	record SilentZone(ResourceKey<Level> dimension, UUID caster, Vec3 center, double radius, int endsAt, int nextPulse,
		boolean awakened, CastHits.PendingCredit credit) {
	}

	record NegativeField(ResourceKey<Level> dimension, UUID caster, Vec3 center, double radius, boolean casterIsPlayer,
		long expiresAtTick) {
	}

	private static final List<Zone> ZONES = new CopyOnWriteArrayList<>();
	private static final List<SilentZone> SILENT_ZONES = new CopyOnWriteArrayList<>();
	private static final List<NegativeField> NEGATIVE_FIELDS = new CopyOnWriteArrayList<>();
	private static final Map<UUID, Aura> AURAS = new ConcurrentHashMap<>();
	/** Each grounded mob, and the tick its jump comes back. The modifier is transient, so a reload clears it too. */
	private static final Map<Mob, Integer> GROUNDED = new ConcurrentHashMap<>();
	private static final Map<UUID, Integer> VEILED = new ConcurrentHashMap<>();
	private static final Map<UUID, Mob> ELDER_GUARDIANS = new ConcurrentHashMap<>();
	private static final Map<UUID, Integer> ELDER_GUARDIAN_NEXT_VISUAL = new ConcurrentHashMap<>();

	private SpellTimers() {
	}

	static void register() {
		ServerTickEvents.END_SERVER_TICK.register(SpellTimers::tick);
		ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
			if (entity instanceof Mob mob && mob.getType() == net.minecraft.world.entity.EntityTypes.ELDER_GUARDIAN && mob.isAlive()) {
				ELDER_GUARDIANS.put(mob.getUUID(), mob);
			}
		});
		ServerEntityEvents.ENTITY_UNLOAD.register((entity, level) -> {
			if (entity.getType() == net.minecraft.world.entity.EntityTypes.ELDER_GUARDIAN) {
				ELDER_GUARDIANS.remove(entity.getUUID());
				ELDER_GUARDIAN_NEXT_VISUAL.remove(entity.getUUID());
			}
		});
		ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
			if (entity.getType() == net.minecraft.world.entity.EntityTypes.ELDER_GUARDIAN) {
				ELDER_GUARDIANS.remove(entity.getUUID());
				ELDER_GUARDIAN_NEXT_VISUAL.remove(entity.getUUID());
			}
		});
		ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
			AURAS.clear();
			ZONES.clear();
			SILENT_ZONES.clear();
			NEGATIVE_FIELDS.clear();
			GROUNDED.clear();
			VEILED.clear();
			ELDER_GUARDIANS.clear();
			ELDER_GUARDIAN_NEXT_VISUAL.clear();
		});
		ServerLivingEntityEvents.AFTER_DAMAGE.register(SpellTimers::afterDamage);
	}

	public static boolean hasFlameAura(final ServerPlayer player) {
		return AURAS.containsKey(player.getUUID());
	}

	static void flameAura(final ServerPlayer caster, final int ticks, final double radius, final float damage, final int burnTicks) {
		int now = caster.level().getServer().getTickCount();
		AURAS.put(caster.getUUID(), new Aura(now + ticks, now + 1, radius, damage, burnTicks, CastHits.deferred(caster)));
	}

	/** The caster's running aura, or null; a test seam. */
	static @Nullable Aura flameAuraOf(final UUID caster) {
		return AURAS.get(caster);
	}

	/** The caster's running zones; a test seam. */
	static List<Zone> zonesOf(final UUID caster) {
		return ZONES.stream().filter(zone -> zone.caster().equals(caster)).toList();
	}

	/** The zones running now; a test seam. */
	static int sanctuaryZones() {
		return ZONES.size();
	}

	static void sanctuary(final ServerPlayer caster, final Vec3 center, final double radius, final int ticks, final double power) {
		int now = caster.level().getServer().getTickCount();
		ZONES.add(new Zone(caster.level().dimension(), caster.getUUID(), center, radius, now + ticks, now + 1, power, CastHits.deferred(caster)));
	}

	static void silentZone(final ServerPlayer caster, final Vec3 center, final double radius, final int ticks, final boolean awakened) {
		int now = caster.level().getServer().getTickCount();
		SILENT_ZONES.add(new SilentZone(
			caster.level().dimension(), caster.getUUID(), center, radius, now + ticks, now + 1, awakened, CastHits.deferred(caster)
		));
	}

	static void negativeField(final ServerLevel level, final UUID caster, final Vec3 center, final double radius,
		final boolean casterIsPlayer, final int ticks) {
		long now = level.getServer().getTickCount();
		NEGATIVE_FIELDS.add(new NegativeField(level.dimension(), caster, center, radius, casterIsPlayer, now + ticks));
	}

	static boolean isNonPhysical(final DamageSource source) {
		return source.is(DamageTypeTags.WITCH_RESISTANT_TO)
			|| source.is(DamageTypeTags.IS_FIRE)
			|| source.is(DamageTypeTags.IS_LIGHTNING)
			|| source.is(DamageTypeTags.IS_FREEZING)
			|| source.is(DamageTypeTags.IS_EXPLOSION)
			|| source.is(DamageTypes.MAGIC)
			|| source.is(DamageTypes.INDIRECT_MAGIC)
			|| source.is(DamageTypes.WITHER)
			|| source.is(DamageTypes.SONIC_BOOM)
			|| source.is(DamageTypes.DRAGON_BREATH)
			|| source.is(DamageTypes.THORNS);
	}

	static void ground(final Mob mob, final int ticks) {
		AttributeInstance jump = mob.getAttribute(Attributes.JUMP_STRENGTH);
		if (jump == null || !(mob.level() instanceof ServerLevel level)) {
			return;
		}
		jump.addOrUpdateTransientModifier(new AttributeModifier(
			GRAVITY_MODIFIER_ID, MoreSpells.GRAVITY_JUMP_FACTOR - 1.0, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL
		));
		GROUNDED.put(mob, level.getServer().getTickCount() + ticks);
	}

	static void veil(final ServerPlayer caster, final int ticks) {
		VEILED.put(caster.getUUID(), caster.level().getServer().getTickCount() + ticks);
	}

	private static void tick(final MinecraftServer server) {
		int now = server.getTickCount();
		for (Iterator<Map.Entry<UUID, Aura>> it = AURAS.entrySet().iterator(); it.hasNext(); ) {
			Map.Entry<UUID, Aura> entry = it.next();
			ServerPlayer caster = server.getPlayerList().getPlayer(entry.getKey());
			Aura aura = entry.getValue();
			if (caster == null || !caster.isAlive() || now >= aura.endsAt()) {
				it.remove();
				continue;
			}
			if (now % 4 == 0) {
				ring(caster, aura.radius());
			}
			if (now >= aura.nextPulse()) {
				for (Mob hostile : MoreSpells.hostiles(caster.level(), caster.position(), aura.radius())) {
					MoreSpells.hurt(caster, hostile, aura.damage());
					hostile.igniteForTicks(aura.burnTicks());
					if (aura.credit() != null) {
						aura.credit().fire(server);
					}
				}
				entry.setValue(new Aura(aura.endsAt(), now + MoreSpells.FLAME_AURA_PULSE_TICKS, aura.radius(), aura.damage(), aura.burnTicks(), aura.credit()));
			}
		}

		tickZones(server, now);
		tickSilentZones(server, now);
		NEGATIVE_FIELDS.removeIf(zone -> now >= zone.expiresAtTick());
		tickElderGuardians(now);

		for (Iterator<Map.Entry<Mob, Integer>> it = GROUNDED.entrySet().iterator(); it.hasNext(); ) {
			Map.Entry<Mob, Integer> entry = it.next();
			Mob mob = entry.getKey();
			if (mob.isRemoved() || now >= entry.getValue()) {
				AttributeInstance jump = mob.getAttribute(Attributes.JUMP_STRENGTH);
				if (jump != null) {
					jump.removeModifier(GRAVITY_MODIFIER_ID);
				}
				it.remove();
			}
		}

		VEILED.values().removeIf(endsAt -> now >= endsAt);
	}

	// A zone ends with its time, its caster, or its level; it never follows the caster.
	private static void tickZones(final MinecraftServer server, final int now) {
		for (Zone zone : ZONES) {
			ServerLevel level = server.getLevel(zone.dimension());
			ServerPlayer caster = server.getPlayerList().getPlayer(zone.caster());
			if (level == null || caster == null || !caster.isAlive() || now >= zone.endsAt()) {
				ZONES.remove(zone);
				continue;
			}
			if (now % 4 == 0) {
				edge(level, zone);
			}
			if (now < zone.nextPulse()) {
				continue;
			}
			ZONES.set(ZONES.indexOf(zone), new Zone(zone.dimension(), zone.caster(), zone.center(), zone.radius(),
				zone.endsAt(), now + MoreSpells.SANCTUARY_PULSE_TICKS, zone.power(), zone.credit()));
			double reach = zone.radius() * zone.radius();
			for (ServerPlayer player : level.players()) {
				if (player.isAlive() && player.position().distanceToSqr(zone.center()) <= reach) {
					boolean touched = CastHits.heal(caster, player, RpgBridge.heal(caster, MoreSpells.SANCTUARY_ALLY_HEAL, zone.power()));
					if (touched && zone.credit() != null) {
						zone.credit().fire(server);
					}
				}
			}
			AABB box = new AABB(zone.center(), zone.center()).inflate(zone.radius());
			// A summoned servant is no undead to this zone: Sanctuary mends its own side rather than burning it.
			for (Mob mob : level.getEntitiesOfClass(Mob.class, box, other -> other.isAlive() && other.is(EntityTypeTags.UNDEAD)
				&& !SummonSkeleton.isServant(other) && other.position().distanceToSqr(zone.center()) <= reach)) {
				MoreSpells.hurt(caster, mob, RpgBridge.damage(caster, MoreSpells.SANCTUARY_UNDEAD_DAMAGE, zone.power()));
				if (zone.credit() != null) {
					zone.credit().fire(server);
				}
			}
		}
	}

	private static void tickSilentZones(final MinecraftServer server, final int now) {
		for (SilentZone zone : SILENT_ZONES) {
			ServerLevel level = server.getLevel(zone.dimension());
			ServerPlayer caster = server.getPlayerList().getPlayer(zone.caster());
			if (level == null || caster == null || !caster.isAlive() || now >= zone.endsAt()) {
				SILENT_ZONES.remove(zone);
				continue;
			}
			if (now < zone.nextPulse()) {
				continue;
			}
			int index = SILENT_ZONES.indexOf(zone);
			if (index >= 0) {
				SILENT_ZONES.set(index, new SilentZone(zone.dimension(), zone.caster(), zone.center(), zone.radius(),
					zone.endsAt(), now + 10, zone.awakened(), zone.credit()));
			}
			boolean touched = false;
			for (Mob hostile : MoreSpells.hostiles(level, zone.center(), zone.radius())) {
				hostile.addEffect(new MobEffectInstance(SpellStatus.SILENCED, 30, 0), caster);
				if (zone.awakened()) {
					hostile.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 30, 1), caster);
				}
				touched = true;
			}
			if (touched && zone.credit() != null) {
				zone.credit().fire(server);
			}
			for (int i = 0; i < 4; i++) {
				double angle = level.getRandom().nextDouble() * Math.PI * 2.0;
				double dist = Math.sqrt(level.getRandom().nextDouble()) * zone.radius() * 0.85;
				double px = zone.center().x + Math.cos(angle) * dist;
				double pz = zone.center().z + Math.sin(angle) * dist;
				double py = zone.center().y + 0.15 + level.getRandom().nextDouble() * 0.6;
				level.sendParticles(
					i < 2 ? ParticleTypes.CAMPFIRE_COSY_SMOKE : ParticleTypes.ASH,
					px, py, pz, 1, 0.08, 0.04, 0.08, 0.015
				);
			}
		}
	}

	private static void edge(final ServerLevel level, final Zone zone) {
		for (int i = 0; i < 16; i++) {
			double angle = Math.PI * 2.0 * i / 16.0;
			level.sendParticles(ParticleTypes.END_ROD, zone.center().x + Math.cos(angle) * zone.radius(), zone.center().y + 0.1,
				zone.center().z + Math.sin(angle) * zone.radius(), 1, 0.0, 0.05, 0.0, 0.0);
		}
	}

	// A ring of flame at the wearer's feet, so the aura's reach can be seen.
	private static void ring(final ServerPlayer caster, final double radius) {
		ServerLevel level = caster.level();
		for (int i = 0; i < 12; i++) {
			double angle = Math.PI * 2.0 * i / 12.0;
			level.sendParticles(ParticleTypes.FLAME, caster.getX() + Math.cos(angle) * radius, caster.getY() + 0.1,
				caster.getZ() + Math.sin(angle) * radius, 1, 0.0, 0.05, 0.0, 0.0);
		}
	}

	private static void tickElderGuardians(final int now) {
		for (Iterator<Map.Entry<UUID, Mob>> it = ELDER_GUARDIANS.entrySet().iterator(); it.hasNext(); ) {
			Map.Entry<UUID, Mob> entry = it.next();
			Mob guardian = entry.getValue();
			if (guardian.isRemoved() || !guardian.isAlive() || !(guardian.level() instanceof ServerLevel level)) {
				it.remove();
				ELDER_GUARDIAN_NEXT_VISUAL.remove(entry.getKey());
				continue;
			}
			Integer nextVisual = ELDER_GUARDIAN_NEXT_VISUAL.get(entry.getKey());
			if (nextVisual == null || now >= nextVisual) {
				ELDER_GUARDIAN_NEXT_VISUAL.put(entry.getKey(), now + ELDER_GUARDIAN_FIELD_REFRESH_TICKS);
				Vec3 pos = guardian.position();
				SpellEffectPayload.sendToNearby(
					level, SpellEffectPayload.KIND_NEGATIVE_FIELD, "negative_field",
					pos, pos, (float) ELDER_GUARDIAN_NEGATIVE_FIELD_RADIUS, 0x5CE1E6,
					ELDER_GUARDIAN_FIELD_VISUAL_DURATION, level.getRandom().nextInt()
				);
			}
		}
	}

	public static float modifyNegativeFieldDamage(final LivingEntity victim, final ServerLevel level,
		final DamageSource source, final float amount) {
		if (amount <= 0.0F || (NEGATIVE_FIELDS.isEmpty() && ELDER_GUARDIANS.isEmpty()) || !isNonPhysical(source)) {
			return amount;
		}
		Entity attacker = source.getEntity();
		long now = level.getServer().getTickCount();
		float modified = amount;
		boolean boosted = false;
		boolean reduced = false;
		for (NegativeField zone : NEGATIVE_FIELDS) {
			if (!zone.dimension().equals(level.dimension()) || now >= zone.expiresAtTick()) {
				continue;
			}
			double radiusSqr = zone.radius() * zone.radius();
			if (!boosted && attacker != null && attacker.getUUID().equals(zone.caster())
				&& attacker.position().distanceToSqr(zone.center()) <= radiusSqr) {
				modified *= NEGATIVE_FIELD_OUTGOING_MULTIPLIER;
				boosted = true;
			}
			if (!reduced && victim.getUUID().equals(zone.caster())
				&& victim.position().distanceToSqr(zone.center()) <= radiusSqr) {
				modified *= NEGATIVE_FIELD_INCOMING_MULTIPLIER;
				reduced = true;
				level.sendParticles(ParticleTypes.ELECTRIC_SPARK, victim.getX(), victim.getY(0.5), victim.getZ(), 5, 0.25, 0.35, 0.25, 0.04);
				level.sendParticles(ParticleTypes.ENCHANT, victim.getX(), victim.getY(0.5), victim.getZ(), 5, 0.25, 0.35, 0.25, 0.04);
			}
			if (boosted && reduced) {
				break;
			}
		}
		if ((!boosted || !reduced) && !ELDER_GUARDIANS.isEmpty()) {
			double radiusSqr = ELDER_GUARDIAN_NEGATIVE_FIELD_RADIUS * ELDER_GUARDIAN_NEGATIVE_FIELD_RADIUS;
			for (Mob guardian : ELDER_GUARDIANS.values()) {
				if (guardian.isRemoved() || !guardian.isAlive() || !guardian.level().dimension().equals(level.dimension())) {
					continue;
				}
				Vec3 center = guardian.position();
				if (!boosted && attacker != null && attacker.getUUID().equals(guardian.getUUID())
					&& attacker.position().distanceToSqr(center) <= radiusSqr) {
					modified *= NEGATIVE_FIELD_OUTGOING_MULTIPLIER;
					boosted = true;
				}
				if (!reduced && victim.getUUID().equals(guardian.getUUID())
					&& victim.position().distanceToSqr(center) <= radiusSqr) {
					modified *= NEGATIVE_FIELD_INCOMING_MULTIPLIER;
					reduced = true;
					level.sendParticles(ParticleTypes.ELECTRIC_SPARK, victim.getX(), victim.getY(0.5), victim.getZ(), 5, 0.25, 0.35, 0.25, 0.04);
					level.sendParticles(ParticleTypes.ENCHANT, victim.getX(), victim.getY(0.5), victim.getZ(), 5, 0.25, 0.35, 0.25, 0.04);
				}
				if (boosted && reduced) {
					break;
				}
			}
		}
		return modified;
	}

	// The first blow from under the veil breaks it: it strikes double and stops its victim dead.
	private static void afterDamage(final LivingEntity victim, final DamageSource source, final float baseDamage, final float damage, final boolean blocked) {
		if (!(source.getEntity() instanceof ServerPlayer attacker) || victim == attacker || !(victim.level() instanceof ServerLevel level)) {
			return;
		}
		Integer endsAt = VEILED.remove(attacker.getUUID());
		if (endsAt == null || level.getServer().getTickCount() >= endsAt || !attacker.hasEffect(MobEffects.INVISIBILITY)) {
			return;
		}
		attacker.removeEffect(MobEffects.INVISIBILITY);
		victim.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, MoreSpells.VEIL_BREAK_SLOW_TICKS, MoreSpells.VEIL_BREAK_SLOW_AMPLIFIER), attacker);
		int hurtCooldown = victim.damageCooldownTime;
		victim.damageCooldownTime = 0;
		victim.hurtServer(level, SpellCasting.spellSource(attacker), damage * (float) (MoreSpells.VEIL_BREAK_DAMAGE_MULTIPLIER - 1.0));
		victim.damageCooldownTime = Math.max(victim.damageCooldownTime, hurtCooldown);
		level.sendParticles(ParticleTypes.WHITE_ASH, victim.getX(), victim.getY(1.0), victim.getZ(), 20, 0.3, 0.3, 0.3, 0.02);
		Spellbooks.LOGGER.info("[SPELL] veil_broken player={} victim={} damage={}", attacker.getUUID(), victim.getUUID(), damage);
	}
}
