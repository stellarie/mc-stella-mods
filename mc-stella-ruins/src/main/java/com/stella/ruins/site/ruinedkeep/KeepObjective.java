package com.stella.ruins.site.ruinedkeep;

import com.stella.ruins.StellaRuins;
import com.stella.ruins.world.Objective;
import com.stella.ruins.world.Progress;
import com.stella.ruins.world.RuinMarkers;
import com.stella.ruins.world.RuinMobKind;
import com.stella.ruins.world.RuinVaultBlockEntity;
import com.stella.ruins.world.SiteRun;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * The climb and the throne. Floor 1 spawns when the core wakes. Each higher floor spawns when a player first stands
 * on it. Three key fragments used on the core open the throne door and spawn the Castellan. At half health the
 * Castellan calls a one-shot throne-room honor guard. The Castellan's death completes the objective and puts the
 * named weapon and the Keep Sigil affix into the vault.
 */
public final class KeepObjective implements Objective {
	public static final int KEYS_NEEDED = 3;
	public static final int HONOR_GUARD_COUNT = 2;
	public static final String HONOR_GUARD_TAG = "mod-stella-ruins.keep_honor_guard";
	/** How far below a floor's walking level a climber already counts as on it: the last step of its stair. */
	private static final double ENTER_MARGIN = 0.6;
	/** The farthest a floor's player may stand from the core, flat: the corner of the footprint. */
	private static final double FOOTPRINT_RANGE = 48.0;
	private static final int OATH_SLOT = 13;
	private static final int SIGIL_SLOT = 4;

	private int spawned;
	private int used;
	private boolean open;
	private boolean honorGuardCalled;
	private boolean castellanDead;
	private boolean rewarded;
	private @Nullable UUID castellanId;

	@Override
	public void start(final SiteRun run) {
		this.spawned = 0;
		this.used = 0;
		this.open = false;
		this.honorGuardCalled = false;
		this.castellanDead = false;
		this.rewarded = false;
		this.castellanId = null;
		spawnFloor(run, 0);
	}

	@Override
	public Progress tick(final SiteRun run) {
		int baseY = run.core().getY() - KeepLayout.CORE[1];
		int reached = -1;
		for (ServerPlayer player : run.level().players()) {
			if (player.isSpectator() || !player.isAlive() || Math.hypot(player.getX() - run.core().getX() - 0.5, player.getZ() - run.core().getZ() - 0.5) > FOOTPRINT_RANGE) {
				continue;
			}
			double rel = player.getY() - baseY;
			for (int f = 0; f < 4; f++) {
				if (rel >= KeepPlan.STAND[f] - ENTER_MARGIN) {
					reached = Math.max(reached, f);
				}
			}
		}
		for (int f = 1; f <= reached; f++) {
			spawnFloor(run, f);
		}
		if (this.open && !this.castellanDead && !this.honorGuardCalled) {
			LivingEntity boss = findCastellan(run);
			if (boss != null && boss.isAlive() && boss.getHealth() * 2.0F <= boss.getMaxHealth()) {
				summonHonorGuard(run, boss);
			}
		}
		if (this.castellanDead) {
			reward(run);
			return Progress.COMPLETE;
		}
		return Progress.RUNNING;
	}

	/** Spawns a floor's roster once: its sentinels, its knights, and its warden. The throne floor has no warden. */
	private void spawnFloor(final SiteRun run, final int floor) {
		int bit = 1 << floor;
		if ((this.spawned & bit) != 0) {
			return;
		}
		this.spawned |= bit;
		String n = Integer.toString(floor + 1);
		for (BlockPos spot : run.markers(KeepLayout.M_SENTINEL + n)) {
			run.spawn(KeepMobs.sentinel, Vec3.atBottomCenterOf(spot));
		}
		for (BlockPos spot : run.markers(KeepLayout.M_KNIGHT + n)) {
			run.spawn(KeepMobs.knight, Vec3.atBottomCenterOf(spot));
		}
		for (BlockPos spot : run.markers(KeepLayout.M_WARDEN + n)) {
			run.spawn(KeepMobs.warden, Vec3.atBottomCenterOf(spot));
		}
		StellaRuins.LOGGER.debug("[RUINS] keep floor {} roster spawned, roster now {}", floor + 1, run.alive());
	}

	@Override
	public boolean onUse(final SiteRun run, final ServerPlayer player, final ItemStack held) {
		if (this.open || this.used >= KEYS_NEEDED || held.isEmpty() || !held.is(KeepRewards.keyFragment)) {
			return false;
		}
		held.shrink(1);
		this.used++;
		if (this.used >= KEYS_NEEDED) {
			openThrone(run);
		}
		return true;
	}

	/** The throne door goes to air and the Castellan stands at his marker. */
	private void openThrone(final SiteRun run) {
		this.open = true;
		ServerLevel level = run.level();
		for (BlockPos spot : run.markers(KeepLayout.M_THRONE_DOOR)) {
			level.setBlock(spot, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
		}
		for (BlockPos spot : run.markers(KeepLayout.M_CASTELLAN)) {
			Mob boss = run.spawn(KeepMobs.castellan, Vec3.atBottomCenterOf(spot));
			if (boss != null) {
				this.castellanId = boss.getUUID();
			}
		}
	}

	/** One-shot throne-room honor guard summoned when the Castellan drops to half health or below. */
	private void summonHonorGuard(final SiteRun run, final LivingEntity boss) {
		this.honorGuardCalled = true;
		List<BlockPos> spots = run.markers(KeepLayout.M_HONOR_GUARD);
		int count = 0;
		if (!spots.isEmpty()) {
			for (int i = 0; i < Math.min(HONOR_GUARD_COUNT, spots.size()); i++) {
				Mob guard = run.spawn(KeepMobs.knight, Vec3.atBottomCenterOf(spots.get(i)));
				if (guard != null) {
					guard.addTag(HONOR_GUARD_TAG);
					count++;
				}
			}
		} else {
			for (int i = 0; i < HONOR_GUARD_COUNT; i++) {
				double offset = i == 0 ? -3.0 : 3.0;
				Mob guard = run.spawn(KeepMobs.knight, boss.position().add(offset, 0.0, 0.0));
				if (guard != null) {
					guard.addTag(HONOR_GUARD_TAG);
					count++;
				}
			}
		}
		StellaRuins.LOGGER.info("[RUINS] keep honor guard summoned count={}", count);
	}

	private @Nullable LivingEntity findCastellan(final ServerLevel level) {
		if (this.castellanId == null) {
			return null;
		}
		Entity entity = level.getEntity(this.castellanId);
		return entity instanceof LivingEntity living ? living : null;
	}

	private @Nullable LivingEntity findCastellan(final SiteRun run) {
		return findCastellan(run.level());
	}

	@Override
	public Hud hud(final SiteRun run) {
		return hudForLevel(run.level());
	}

	Hud hudForLevel(final ServerLevel level) {
		Component title = Component.literal("Ruined Keep");
		if (this.castellanDead) {
			return new Hud(title, Component.literal("Castellan defeated"), 1.0F, false);
		}
		if (this.open) {
			LivingEntity boss = findCastellan(level);
			if (boss != null && boss.isAlive()) {
				float ratio = Math.clamp(boss.getHealth() / Math.max(1.0F, boss.getMaxHealth()), 0.0F, 1.0F);
				int pct = Math.round(ratio * 100.0F);
				String hint = this.honorGuardCalled
					? "Castellan " + pct + "% · Honor Guard summoned"
					: "Castellan " + pct + "%";
				return new Hud(title, Component.literal(hint), ratio, true);
			}
			return new Hud(title, Component.literal("Defeat the Castellan"), 1.0F, true);
		}
		int floors = Math.max(1, Integer.bitCount(this.spawned & 0b1111));
		float progress = Math.clamp((float) this.used / KEYS_NEEDED, 0.0F, 1.0F);
		String hint = "Floor " + floors + "/4 · Fragments " + this.used + "/" + KEYS_NEEDED;
		return new Hud(title, Component.literal(hint), progress, true);
	}

	@Override
	public void onKill(final SiteRun run, final LivingEntity mob) {
		if (mob.entityTags().contains(RuinMobKind.TAG_KIND_PREFIX + KeepMobs.castellan.id())) {
			this.castellanDead = true;
		}
	}

	/** The vault holds the named weapon and the affix, once each, whatever number of times its table rolls. */
	private void reward(final SiteRun run) {
		if (this.rewarded) {
			return;
		}
		this.rewarded = true;
		for (BlockPos spot : run.markers(RuinMarkers.VAULT)) {
			BlockEntity be = run.level().getBlockEntity(spot);
			if (be instanceof RuinVaultBlockEntity vault) {
				vault.setItem(OATH_SLOT, new ItemStack(KeepRewards.castellansOath));
				vault.setItem(SIGIL_SLOT, new ItemStack(KeepRewards.sigil.template()));
				vault.setChanged();
			}
		}
	}

	@Override
	public CompoundTag save() {
		CompoundTag tag = new CompoundTag();
		tag.putInt("spawned", this.spawned);
		tag.putInt("used", this.used);
		tag.putBoolean("open", this.open);
		tag.putBoolean("honor_guard_called", this.honorGuardCalled);
		tag.putBoolean("castellan_dead", this.castellanDead);
		tag.putBoolean("rewarded", this.rewarded);
		if (this.castellanId != null) {
			tag.putString("castellan_id", this.castellanId.toString());
		}
		return tag;
	}

	@Override
	public void load(final CompoundTag tag) {
		this.spawned = tag.getIntOr("spawned", 0);
		this.used = tag.getIntOr("used", 0);
		this.open = tag.getBooleanOr("open", false);
		this.honorGuardCalled = tag.getBooleanOr("honor_guard_called", false);
		this.castellanDead = tag.getBooleanOr("castellan_dead", false);
		this.rewarded = tag.getBooleanOr("rewarded", false);
		String rawId = tag.getStringOr("castellan_id", "");
		this.castellanId = rawId.isEmpty() ? null : UUID.fromString(rawId);
	}
}
