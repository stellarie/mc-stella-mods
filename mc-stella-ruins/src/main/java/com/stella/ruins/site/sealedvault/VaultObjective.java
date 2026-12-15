package com.stella.ruins.site.sealedvault;

import com.stella.ruins.StellaRuins;
import com.stella.ruins.world.Objective;
import com.stella.ruins.world.Progress;
import com.stella.ruins.world.RuinCoreBlockEntity;
import com.stella.ruins.world.RuinFrame;
import com.stella.ruins.world.RuinMobKind;
import com.stella.ruins.world.SiteRun;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/**
 * Collect three seals and use them on the core. The vault wakes its whole roster at once, at the markers of each
 * kind, and never spawns it again. Installing the second seal telegraphs a coordinated trap sequence that fires
 * on the following encounter tick, once per encounter.
 */
public final class VaultObjective implements Objective {
	public static final int SEALS = VaultPlan.SEALS;
	public static final int TRAP_SEQUENCE_SEAL = 2;
	public static final int TRAP_IDLE = 0;
	public static final int TRAP_TELEGRAPHING = 1;
	public static final int TRAP_FIRED = 2;

	private int used;
	private int trapState = TRAP_IDLE;
	private int trapDelay;

	public int installedSeals() {
		return this.used;
	}

	public int trapState() {
		return this.trapState;
	}

	public boolean isTrapTelegraphing() {
		return this.trapState == TRAP_TELEGRAPHING;
	}

	public boolean isTrapFired() {
		return this.trapState == TRAP_FIRED;
	}

	@Override
	public void start(final SiteRun run) {
		this.used = 0;
		this.trapState = TRAP_IDLE;
		this.trapDelay = 0;
		if (run.level().getBlockEntity(run.core()) instanceof RuinCoreBlockEntity core && core.frame() instanceof RuinFrame frame) {
			VaultRegistry.get(run.level()).add(run.core(), frame.box());
		}
		spawnAll(run, VaultMobs.VAULT_GUARDIAN, VaultMarkers.GUARDIAN, 0.0);
		spawnAll(run, VaultMobs.VAULT_WARDEN_ARCHER, VaultMarkers.ARCHER, 0.0);
		spawnAll(run, VaultMobs.VAULT_WARDEN, VaultMarkers.WARDEN, 0.0);
		StellaRuins.LOGGER.debug("[RUINS] sealed vault at {} woke roster={}", run.core().toShortString(), run.alive());
	}

	private static void spawnAll(final SiteRun run, final RuinMobKind kind, final String marker, final double lift) {
		List<BlockPos> spots = run.markers(marker);
		for (BlockPos spot : spots) {
			run.spawn(kind, new Vec3(spot.getX() + 0.5, spot.getY() + lift, spot.getZ() + 0.5));
		}
	}

	@Override
	public Progress tick(final SiteRun run) {
		if (this.trapState == TRAP_TELEGRAPHING) {
			if (this.trapDelay > 0) {
				this.trapDelay--;
			} else {
				int fired = VaultTraps.triggerSequence(run.level(), run.markers(VaultMarkers.PLATE));
				this.trapState = TRAP_FIRED;
				StellaRuins.LOGGER.debug("[RUINS] sealed vault at {} fired trap sequence plates={}", run.core().toShortString(), fired);
			}
		}
		return this.used >= SEALS ? Progress.COMPLETE : Progress.RUNNING;
	}

	@Override
	public void onKill(final SiteRun run, final LivingEntity mob) {
	}

	@Override
	public boolean onUse(final SiteRun run, final ServerPlayer player, final ItemStack held) {
		if (this.used >= SEALS || !held.is(VaultItems.VAULT_SEAL)) {
			return false;
		}
		held.shrink(1);
		this.used++;
		if (this.used == TRAP_SEQUENCE_SEAL && this.trapState == TRAP_IDLE) {
			this.trapState = TRAP_TELEGRAPHING;
			this.trapDelay = 1;
			telegraphTraps(run);
		}
		return true;
	}

	private static void telegraphTraps(final SiteRun run) {
		BlockPos core = run.core();
		run.level().playSound(null, core, SoundEvents.PISTON_CONTRACT, SoundSource.BLOCKS, 1.5F, 0.5F);
		run.level().sendParticles(ParticleTypes.SOUL_FIRE_FLAME, core.getX() + 0.5, core.getY() + 1.0, core.getZ() + 0.5, 16, 0.8, 0.5, 0.8, 0.02);
		for (BlockPos plate : run.markers(VaultMarkers.PLATE)) {
			run.level().playSound(null, plate, SoundEvents.PISTON_CONTRACT, SoundSource.BLOCKS, 1.2F, 0.5F);
			run.level().sendParticles(ParticleTypes.SOUL_FIRE_FLAME, plate.getX() + 0.5, plate.getY() + 0.5, plate.getZ() + 0.5, 10, 0.5, 0.3, 0.5, 0.02);
		}
		StellaRuins.LOGGER.debug("[RUINS] sealed vault at {} telegraphed trap sequence", core.toShortString());
	}

	@Override
	public Hud hud(final SiteRun run) {
		Component title = Component.translatableWithFallback(
			"objective.mod-stella-ruins.sealed_vault.title",
			"Sealed Vault (%s/%s Seals)",
			this.used,
			SEALS
		);
		Component hint;
		if (this.used >= SEALS) {
			hint = Component.translatableWithFallback(
				"objective.mod-stella-ruins.sealed_vault.hint.complete",
				"All seals installed — claim the recessed treasury"
			);
		} else if (this.trapState == TRAP_TELEGRAPHING) {
			hint = Component.translatableWithFallback(
				"objective.mod-stella-ruins.sealed_vault.hint.trap_telegraph",
				"Vault traps priming! Brace and find the final seal"
			);
		} else if (this.trapState == TRAP_FIRED) {
			hint = Component.translatableWithFallback(
				"objective.mod-stella-ruins.sealed_vault.hint.final_seal",
				"Traps sprung! Install the final seal at the rotunda core"
			);
		} else {
			hint = Component.translatableWithFallback(
				"objective.mod-stella-ruins.sealed_vault.hint.seals",
				"Find %s more seal(s) and install them at the rotunda core",
				SEALS - this.used
			);
		}
		return new Hud(title, hint, (float) this.used / SEALS, true);
	}

	@Override
	public CompoundTag save() {
		CompoundTag tag = new CompoundTag();
		tag.putInt("used", this.used);
		tag.putInt("trapState", this.trapState);
		tag.putInt("trapDelay", this.trapDelay);
		return tag;
	}

	@Override
	public void load(final CompoundTag tag) {
		this.used = tag.getIntOr("used", 0);
		int loadedState = tag.getIntOr("trapState", TRAP_IDLE);
		this.trapState = loadedState >= TRAP_IDLE && loadedState <= TRAP_FIRED ? loadedState : TRAP_IDLE;
		this.trapDelay = Math.max(0, tag.getIntOr("trapDelay", 0));
	}
}
