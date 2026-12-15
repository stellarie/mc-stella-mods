package com.stella.ruins.world;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;

/**
 * What a player must do to open a vault. The core builds a new instance from the site on every call and calls
 * {@link #load} on it, so an objective keeps all of its state in its saved tag and none that must outlive a call.
 */
public interface Objective {
	/** Called once, when a player wakes the core and the site roster has spawned. */
	void start(SiteRun run);

	/** Called every 20 ticks while the core is active. */
	Progress tick(SiteRun run);

	/** Called when a roster mob dies, by any cause. */
	default void onKill(final SiteRun run, final LivingEntity mob) {
	}

	/** Called when a player uses the core with an item. Return true when the use counted. */
	default boolean onUse(final SiteRun run, final ServerPlayer player, final ItemStack held) {
		return false;
	}

	/** Vault rolls this run earns on top of the usual count, such as a harder rite the player chose. */
	default int extraRolls() {
		return 0;
	}

	/** Live bossbar snapshot for an active encounter. */
	default Hud hud(final SiteRun run) {
		String id = run.site().id();
		int total = run.site().roster().size();
		float progress = total > 0 ? Math.clamp(1.0F - (float) run.alive() / total, 0.0F, 1.0F) : 0.0F;
		return new Hud(
			Component.translatable("objective.mod-stella-ruins." + id + ".title"),
			Component.translatable("objective.mod-stella-ruins." + id + ".hint"),
			progress,
			true
		);
	}

	CompoundTag save();

	void load(CompoundTag tag);

	/** Snapshot of an objective's bossbar title, actionable hint, bounded progress and visibility. */
	record Hud(Component title, Component hint, float progress, boolean visible) {
		public Hud {
			progress = Math.clamp(progress, 0.0F, 1.0F);
		}

		public Component barLabel() {
			if (this.hint == null || this.hint.getString().isBlank()) {
				return this.title;
			}
			return Component.empty()
				.append(this.title)
				.append(Component.literal(" — "))
				.append(this.hint);
		}
	}
}
