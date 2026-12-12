package com.stella.ruins.site.deepforge;

import com.stella.ruins.world.Objective;
import com.stella.ruins.world.Progress;
import com.stella.ruins.world.RuinClock;
import com.stella.ruins.world.RuinData;
import com.stella.ruins.world.RuinMobKind;
import com.stella.ruins.world.SiteRun;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * The whole trial of the Deep Forge. Three steps run in order: set three Forge Cores on the core, pull three levers,
 * defeat the Forge Guardian. On top of the steps, every lava vent releases a Cinder Imp now and then while the trial
 * runs. The roster is spawned here, by marker, so a Forge Keeper stands at each core holder.
 */
public final class ForgeObjective implements Objective {
	public static final int CORES = 3;
	public static final int VENT_PERIOD_TICKS = 400;
	public static final int VENT_CAP = 4;
	public static final float VENT_SURGE_HEALTH_RATIO = 0.5F;
	public static final int VENT_SURGE_TELEGRAPH_TICKS = 60;
	public static final double VENT_SURGE_RADIUS = 5.0;
	public static final float VENT_SURGE_DAMAGE = 5.0F;
	public static final int VENT_SURGE_FIRE_TICKS = 60;
	public static final int VENT_SURGE_IMPS = 2;
	public static final int SURGE_IDLE = 0;
	public static final int SURGE_TELEGRAPHED = 1;
	public static final int SURGE_DONE = 2;
	/** The steps, as saved. */
	public static final int STEP_CORES = 0;
	public static final int STEP_LEVERS = 1;
	public static final int STEP_GUARDIAN = 2;

	private int step;
	private int used;
	private long ventLast;
	private int surgeState;
	private long surgeAt;
	private final List<UUID> vented = new ArrayList<>();
	private @Nullable UUID guardianId;

	@Override
	public void start(final SiteRun run) {
		this.step = STEP_CORES;
		this.used = 0;
		this.guardianId = null;
		this.surgeState = SURGE_IDLE;
		this.surgeAt = 0L;
		this.vented.clear();
		this.ventLast = RuinClock.now(run.level());
		for (BlockPos at : run.markers("holder")) {
			run.spawn(DeepForgeMobs.keeper, Vec3.atBottomCenterOf(at));
		}
		for (BlockPos at : run.markers("imp")) {
			run.spawn(DeepForgeMobs.imp, Vec3.atBottomCenterOf(at));
		}
		for (BlockPos at : run.markers("golem")) {
			run.spawn(DeepForgeMobs.golem, Vec3.atBottomCenterOf(at));
		}
	}

	@Override
	public Progress tick(final SiteRun run) {
		vents(run);
		if (this.step == STEP_LEVERS) {
			int pulled = 0;
			List<BlockPos> levers = run.markers("lever");
			for (BlockPos at : levers) {
				if (!run.level().isLoaded(at)) {
					continue;
				}
				BlockState state = run.level().getBlockState(at);
				if (state.getBlock() instanceof ForgeLeverBlock) {
					if (!state.getValue(ForgeLeverBlock.UNLOCKED)) {
						run.level().setBlock(at, state.setValue(ForgeLeverBlock.UNLOCKED, true), Block.UPDATE_ALL);
					}
					if (state.getValue(ForgeLeverBlock.POWERED)) {
						pulled++;
					}
				}
			}
			if (!levers.isEmpty() && pulled >= levers.size()) {
				summonGuardian(run);
			}
		} else if (this.step == STEP_GUARDIAN) {
			if (guardianGone(run)) {
				finish(run);
				return Progress.COMPLETE;
			}
			ventSurge(run);
		}
		return Progress.RUNNING;
	}

	@Override
	public Hud hud(final SiteRun run) {
		Component title = Component.translatableWithFallback("objective.mod-stella-ruins.deep_forge.title", "Deep Forge");
		if (this.step == STEP_CORES) {
			return new Hud(
				title,
				Component.translatableWithFallback("objective.mod-stella-ruins.deep_forge.hint.cores", "Insert Forge Cores (%s/%s)", this.used, CORES),
				(float) this.used / CORES,
				true
			);
		}
		if (this.step == STEP_LEVERS) {
			List<BlockPos> levers = run.markers("lever");
			int pulled = pulledLevers(run, levers);
			int total = Math.max(1, levers.size());
			return new Hud(
				title,
				Component.translatableWithFallback("objective.mod-stella-ruins.deep_forge.hint.levers", "Pull Forge Levers (%s/%s)", pulled, total),
				(float) pulled / total,
				true
			);
		}
		LivingEntity guardian = guardianEntity(run);
		float hp = guardian != null && guardian.isAlive() ? guardian.getHealth() : 0.0F;
		float max = guardian != null && guardian.getMaxHealth() > 0.0F ? guardian.getMaxHealth() : 1.0F;
		Component hint = this.surgeState == SURGE_TELEGRAPHED
			? Component.translatableWithFallback("objective.mod-stella-ruins.deep_forge.hint.guardian_surge", "Defeat the Forge Guardian (%s/%s HP) - Vents surging!", (int) Math.ceil(hp), (int) Math.ceil(max))
			: Component.translatableWithFallback("objective.mod-stella-ruins.deep_forge.hint.guardian", "Defeat the Forge Guardian (%s/%s HP)", (int) Math.ceil(hp), (int) Math.ceil(max));
		return new Hud(title, hint, hp / max, true);
	}

	private static int pulledLevers(final SiteRun run, final List<BlockPos> levers) {
		int pulled = 0;
		for (BlockPos at : levers) {
			if (!run.level().isLoaded(at)) {
				continue;
			}
			BlockState state = run.level().getBlockState(at);
			if (state.getBlock() instanceof ForgeLeverBlock && state.getValue(ForgeLeverBlock.POWERED)) {
				pulled++;
			}
		}
		return pulled;
	}

	private @Nullable LivingEntity guardianEntity(final SiteRun run) {
		if (this.guardianId == null) {
			return null;
		}
		Entity entity = run.level().getEntity(this.guardianId);
		return entity instanceof LivingEntity living ? living : null;
	}

	private void ventSurge(final SiteRun run) {
		if (this.surgeState == SURGE_DONE) {
			return;
		}
		LivingEntity guardian = guardianEntity(run);
		if (guardian == null || !guardian.isAlive()) {
			return;
		}
		ServerLevel level = run.level();
		List<BlockPos> vents = run.markers("imp_vent");
		long now = RuinClock.now(level);
		if (this.surgeState == SURGE_IDLE) {
			if (guardian.getHealth() <= guardian.getMaxHealth() * VENT_SURGE_HEALTH_RATIO) {
				this.surgeState = SURGE_TELEGRAPHED;
				this.surgeAt = now;
				for (BlockPos at : vents) {
					level.sendParticles(ParticleTypes.FLAME, at.getX() + 0.5, at.getY() + 0.5, at.getZ() + 0.5, 16, 0.6, 0.6, 0.6, 0.04);
					level.playSound(null, at, SoundEvents.BLAZE_AMBIENT, SoundSource.HOSTILE, 1.4F, 0.7F);
				}
				tell(run, "message.mod-stella-ruins.forge.vent_surge_warn", "The lava vents roar! Clear the vents!");
			}
			return;
		}
		if (now - this.surgeAt < VENT_SURGE_TELEGRAPH_TICKS) {
			for (BlockPos at : vents) {
				level.sendParticles(ParticleTypes.FLAME, at.getX() + 0.5, at.getY() + 0.5, at.getZ() + 0.5, 8, 0.5, 0.5, 0.5, 0.03);
			}
			return;
		}
		this.surgeState = SURGE_DONE;
		double radiusSq = VENT_SURGE_RADIUS * VENT_SURGE_RADIUS;
		for (BlockPos at : vents) {
			Vec3 center = Vec3.atCenterOf(at);
			level.sendParticles(ParticleTypes.LAVA, center.x, center.y, center.z, 20, 0.8, 0.8, 0.8, 0.08);
			level.playSound(null, at, SoundEvents.FIRECHARGE_USE, SoundSource.HOSTILE, 1.5F, 0.6F);
			for (ServerPlayer player : run.playersNear()) {
				if (player.position().distanceToSqr(center) <= radiusSq) {
					player.hurtServer(level, level.damageSources().inFire(), VENT_SURGE_DAMAGE);
					player.igniteForTicks(VENT_SURGE_FIRE_TICKS);
				}
			}
		}
		int spawned = 0;
		for (BlockPos at : vents) {
			if (spawned >= VENT_SURGE_IMPS) {
				break;
			}
			Mob mob = run.spawn(DeepForgeMobs.imp, Vec3.atBottomCenterOf(at));
			if (mob != null) {
				this.vented.add(mob.getUUID());
				spawned++;
			}
		}
		tell(run, "message.mod-stella-ruins.forge.vent_surge", "The vents erupt in a surge of cinder!");
	}

	@Override
	public boolean onUse(final SiteRun run, final ServerPlayer player, final ItemStack held) {
		if (this.step != STEP_CORES || !held.is(DeepForgeItems.FORGE_CORE)) {
			return false;
		}
		held.shrink(1);
		this.used++;
		if (this.used >= CORES) {
			this.step = STEP_LEVERS;
			unlockLevers(run);
			tell(run, "message.mod-stella-ruins.forge.levers_free", "The forge shudders. The levers move at last.");
		}
		return true;
	}

	@Override
	public void onKill(final SiteRun run, final LivingEntity mob) {
		this.vented.remove(mob.getUUID());
	}

	private void unlockLevers(final SiteRun run) {
		for (BlockPos at : run.markers("lever")) {
			if (run.level().isLoaded(at)) {
				BlockState state = run.level().getBlockState(at);
				if (state.getBlock() instanceof ForgeLeverBlock) {
					run.level().setBlock(at, state.setValue(ForgeLeverBlock.UNLOCKED, true), Block.UPDATE_ALL);
				}
			}
		}
	}

	private void summonGuardian(final SiteRun run) {
		List<BlockPos> spots = run.markers("guardian");
		if (spots.isEmpty()) {
			return;
		}
		Mob mob = run.spawn(DeepForgeMobs.guardian, Vec3.atBottomCenterOf(spots.get(0)));
		if (mob != null) {
			this.guardianId = mob.getUUID();
			this.step = STEP_GUARDIAN;
			tell(run, "message.mod-stella-ruins.forge.guardian", "The Forge Guardian wakes.");
		}
	}

	/** The guardian is gone from the roster: killed, or removed by the world. The roster drops dead mobs itself. */
	private boolean guardianGone(final SiteRun run) {
		if (this.guardianId == null) {
			return true;
		}
		RuinData.Entry entry = RuinData.get(run.level()).entry(run.core());
		return entry == null || !entry.roster().contains(this.guardianId);
	}

	/** The forge lights for good and the vault's bars open. */
	private void finish(final SiteRun run) {
		ServerLevel level = run.level();
		for (BlockPos at : run.markers("forge")) {
			BlockState state = level.getBlockState(at);
			if (state.getBlock() instanceof DeepForgeBlock) {
				level.setBlock(at, state.setValue(DeepForgeBlock.LIT, true), Block.UPDATE_ALL);
			}
		}
		for (BlockPos at : run.markers("vault_gate")) {
			if (level.getBlockState(at).is(Blocks.IRON_BARS)) {
				level.setBlock(at, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
			}
		}
		tell(run, "message.mod-stella-ruins.forge.lit_for_good", "The forge burns. The vault gate rises.");
	}

	private void vents(final SiteRun run) {
		long now = RuinClock.now(run.level());
		if (now - this.ventLast < VENT_PERIOD_TICKS) {
			return;
		}
		this.ventLast = now;
		RuinData.Entry entry = RuinData.get(run.level()).entry(run.core());
		if (entry != null) {
			this.vented.removeIf(id -> !entry.roster().contains(id));
		}
		for (BlockPos at : run.markers("imp_vent")) {
			if (this.vented.size() >= VENT_CAP) {
				break;
			}
			Mob mob = run.spawn(DeepForgeMobs.imp, Vec3.atBottomCenterOf(at));
			if (mob != null) {
				this.vented.add(mob.getUUID());
			}
		}
	}

	private static void tell(final SiteRun run, final String key, final String fallback) {
		for (ServerPlayer player : run.playersNear()) {
			player.sendOverlayMessage(Component.translatableWithFallback(key, fallback));
		}
	}

	/** The step the saved state is in, for tests. */
	public static int stepOf(final CompoundTag tag) {
		return tag.getIntOr("step", STEP_CORES);
	}

	/** The vent surge state in the saved tag, for tests. */
	public static int surgeStateOf(final CompoundTag tag) {
		return tag.getIntOr("surge_state", SURGE_IDLE);
	}

	@Override
	public CompoundTag save() {
		CompoundTag tag = new CompoundTag();
		tag.putInt("step", this.step);
		tag.putInt("used", this.used);
		tag.putLong("vent_last", this.ventLast);
		tag.putInt("surge_state", this.surgeState);
		tag.putLong("surge_at", this.surgeAt);
		StringBuilder joined = new StringBuilder();
		for (UUID id : this.vented) {
			joined.append(joined.length() == 0 ? "" : ",").append(id);
		}
		tag.putString("vented", joined.toString());
		tag.putString("guardian", this.guardianId == null ? "" : this.guardianId.toString());
		return tag;
	}

	@Override
	public void load(final CompoundTag tag) {
		this.step = tag.getIntOr("step", STEP_CORES);
		this.used = tag.getIntOr("used", 0);
		this.ventLast = tag.getLongOr("vent_last", 0L);
		this.surgeState = tag.getIntOr("surge_state", SURGE_IDLE);
		this.surgeAt = tag.getLongOr("surge_at", 0L);
		this.vented.clear();
		for (String part : tag.getStringOr("vented", "").split(",")) {
			if (!part.isEmpty()) {
				this.vented.add(UUID.fromString(part));
			}
		}
		String guardian = tag.getStringOr("guardian", "");
		this.guardianId = guardian.isEmpty() ? null : UUID.fromString(guardian);
	}
}
