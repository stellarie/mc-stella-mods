package com.stella.ruins.site.wayshrine;

import com.stella.ruins.world.Objective;
import com.stella.ruins.world.Objectives;
import com.stella.ruins.world.Progress;
import com.stella.ruins.world.RuinClock;
import com.stella.ruins.world.RuinData;
import com.stella.ruins.world.RuinPhase;
import com.stella.ruins.world.SiteRun;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * The whole rite: the offering, then the waves, under one watch. If no player stays within {@link #WATCH_RADIUS}
 * blocks of the core for {@link #ABANDON_TICKS} ticks, the wave mobs vanish and the core goes back to dormant. The
 * offering is spent, so the next try needs a new one.
 */
public final class ShrineRite implements Objective {
	public static final int WATCH_RADIUS = 32;
	public static final long ABANDON_TICKS = 600L;
	private static final int SWEEP = 48;

	private final Supplier<Objective> factory;
	private Objective inner;
	private long seen;
	private boolean offered;

	public ShrineRite(final Supplier<Objective> factory) {
		this.factory = factory;
		this.inner = factory.get();
	}

	/** Builds a rite that selects among offering choices and forwards HUD snapshots to the chosen objective. */
	public static ShrineRite choosing(final Supplier<List<Objectives.Choice>> choices) {
		return new ShrineRite(() -> new ChoiceSelector(choices.get()));
	}

	@Override
	public void start(final SiteRun run) {
		this.seen = RuinClock.now(run.level());
		this.offered = false;
		this.inner.start(run);
	}

	@Override
	public Progress tick(final SiteRun run) {
		long now = RuinClock.now(run.level());
		if (watched(run)) {
			this.seen = now;
		} else if (now - this.seen >= ABANDON_TICKS) {
			abandon(run);
			return Progress.RUNNING;
		}
		return this.inner.tick(run);
	}

	@Override
	public void onKill(final SiteRun run, final LivingEntity mob) {
		this.inner.onKill(run, mob);
	}

	@Override
	public boolean onUse(final SiteRun run, final ServerPlayer player, final ItemStack held) {
		boolean used = this.inner.onUse(run, player, held);
		if (used) {
			this.offered = true;
			this.seen = RuinClock.now(run.level());
		}
		return used;
	}

	@Override
	public int extraRolls() {
		return this.inner.extraRolls();
	}

	@Override
	public Hud hud(final SiteRun run) {
		if (!this.offered) {
			return new Hud(
				Component.literal("Wayshrine — Awaiting Offering"),
				Component.literal("Offer Gold Ingot, Emerald, or Shrine Shard at the altar"),
				0.0F,
				true
			);
		}
		if (!watched(run)) {
			long now = RuinClock.now(run.level());
			long absent = Math.max(0L, now - this.seen);
			long remainingTicks = Math.max(0L, ABANDON_TICKS - absent);
			long remainingSeconds = (remainingTicks + 19L) / 20L;
			return new Hud(
				Component.literal("Wayshrine — Rite Fading"),
				Component.literal("Return within " + WATCH_RADIUS + " blocks (" + remainingSeconds + "s left)"),
				(float) remainingTicks / ABANDON_TICKS,
				true
			);
		}
		return this.inner.hud(run);
	}

	private static boolean watched(final SiteRun run) {
		Vec3 core = Vec3.atCenterOf(run.core());
		double limit = (double) WATCH_RADIUS * WATCH_RADIUS;
		for (ServerPlayer player : run.level().players()) {
			if (!player.isSpectator() && player.isAlive() && player.position().distanceToSqr(core) <= limit) {
				return true;
			}
		}
		return false;
	}

	/** Removes the roster and any stray mob of the shrine, and puts the core back to sleep. */
	private void abandon(final SiteRun run) {
		ServerLevel level = run.level();
		RuinData.Entry entry = RuinData.get(level).entry(run.core());
		if (entry != null) {
			for (UUID id : entry.roster()) {
				Entity mob = level.getEntity(id);
				if (mob != null) {
					mob.discard();
				}
			}
			entry.clearRoster();
			entry.setPhase(RuinPhase.DORMANT);
		}
		AABB area = new AABB(run.core()).inflate(SWEEP);
		for (Mob stray : level.getEntitiesOfClass(Mob.class, area, WayshrineMobs::isShrineMob)) {
			stray.discard();
		}
		this.offered = false;
		this.inner = this.factory.get();
	}

	@Override
	public CompoundTag save() {
		CompoundTag tag = new CompoundTag();
		tag.put("inner", this.inner.save());
		tag.putLong("seen", this.seen);
		tag.putBoolean("offered", this.offered);
		return tag;
	}

	@Override
	public void load(final CompoundTag tag) {
		this.inner.load(tag.getCompoundOrEmpty("inner"));
		this.seen = tag.getLongOr("seen", 0L);
		this.offered = tag.getBooleanOr("offered", false);
	}

	private static final class ChoiceSelector implements Objective {
		private final List<Objectives.Choice> choices;
		private int chosen = -1;

		private ChoiceSelector(final List<Objectives.Choice> choices) {
			this.choices = choices;
		}

		@Override
		public void start(final SiteRun run) {
			this.chosen = -1;
		}

		@Override
		public Progress tick(final SiteRun run) {
			return this.chosen < 0 ? Progress.RUNNING : this.choices.get(this.chosen).then().tick(run);
		}

		@Override
		public void onKill(final SiteRun run, final LivingEntity mob) {
			if (this.chosen >= 0) {
				this.choices.get(this.chosen).then().onKill(run, mob);
			}
		}

		@Override
		public boolean onUse(final SiteRun run, final ServerPlayer player, final ItemStack held) {
			if (this.chosen >= 0) {
				return this.choices.get(this.chosen).then().onUse(run, player, held);
			}
			if (held.isEmpty()) {
				return false;
			}
			for (int i = 0; i < this.choices.size(); i++) {
				if (this.choices.get(i).accepts().test(held)) {
					held.shrink(1);
					this.chosen = i;
					this.choices.get(i).then().start(run);
					return true;
				}
			}
			return false;
		}

		@Override
		public int extraRolls() {
			return this.chosen < 0 ? 0 : this.choices.get(this.chosen).extraRolls() + this.choices.get(this.chosen).then().extraRolls();
		}

		@Override
		public Hud hud(final SiteRun run) {
			return this.chosen < 0 ? Objective.super.hud(run) : this.choices.get(this.chosen).then().hud(run);
		}

		@Override
		public CompoundTag save() {
			CompoundTag tag = new CompoundTag();
			tag.putInt("chosen", this.chosen);
			if (this.chosen >= 0) {
				tag.put("then", this.choices.get(this.chosen).then().save());
			}
			return tag;
		}

		@Override
		public void load(final CompoundTag tag) {
			this.chosen = tag.getIntOr("chosen", -1);
			if (this.chosen >= 0 && this.chosen < this.choices.size()) {
				this.choices.get(this.chosen).then().load(tag.getCompoundOrEmpty("then"));
			} else {
				this.chosen = -1;
			}
		}
	}
}
