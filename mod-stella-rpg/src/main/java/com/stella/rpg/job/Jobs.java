package com.stella.rpg.job;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.stella.rpg.RpgAttributes;
import com.stella.rpg.SpellsBridge;
import com.stella.rpg.Stat;
import com.stella.rpg.StatBonuses;
import com.stella.rpg.StatPoints;
import com.stella.rpg.StellaRpg;
import com.stella.rpg.net.RpgNet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;

/**
 * The job of a player. A player chooses once from level {@link #MIN_LEVEL}, and may change jobs from level
 * {@link #CHANGE_MIN_LEVEL}. The first change to a job adds {@link #CHANGE_BONUS} to each of three stats of that job;
 * changing to the same job again adds nothing. The stat bonus counts every level the player has, also the levels before
 * the choice. A boss trial at level 40, 70, 100, and so on adds a fixed bonus once. Another mod reaches this through
 * the object share {@link #SHARE_KEY}, a {@code Map<String, Object>} of functions: {@code get}, {@code choose},
 * {@code grantItems}, {@code grantTrial}, {@code trialsDone}, and {@code innate}, which answers the key of the innate
 * skill of the job, such as {@code falcon_guard}.
 */
public final class Jobs implements StatBonuses.Provider {
	public static final String SHARE_KEY = "mod-stella-rpg:jobs";
	public static final int MIN_LEVEL = 10;
	public static final int CHANGE_MIN_LEVEL = 100;
	public static final int PROMOTION_MIN_LEVEL = 45;
	public static final int PROMOTION_BONUS_STAT_POINTS = 20;
	public static final int FIRST_TRIAL_LEVEL = 40;
	public static final int TRIAL_STEP = 30;
	public static final int TRIAL_MAIN_BONUS = 5;
	public static final int TRIAL_OTHER_BONUS = 1;
	/** Added once per job, to each of the three stats in {@link Job#bonusStats()}, at the first change to that job. */
	public static final int CHANGE_BONUS = 3;
	private static final List<BiConsumer<ServerPlayer, Job>> PROMOTION_LISTENERS = new CopyOnWriteArrayList<>();

	/** The job is saved by key, so a renamed constant cannot break a save. */
	public record State(Job job, List<Integer> trials, List<String> bonusJobs) {
		public static final State EMPTY = new State(Job.NONE, List.of(), List.of());

		public State(final Job job, final List<Integer> trials) {
			this(job, trials, List.of());
		}

		private static final Codec<Job> JOB = Codec.STRING.xmap(key -> Job.byKey(key).orElse(Job.NONE), Job::key);
		public static final Codec<State> CODEC = RecordCodecBuilder.create(instance -> instance.group(
			JOB.optionalFieldOf("job", Job.NONE).forGetter(State::job),
			Codec.INT.listOf().optionalFieldOf("trials", List.of()).forGetter(State::trials),
			Codec.STRING.listOf().optionalFieldOf("bonus_jobs", List.of()).forGetter(State::bonusJobs)
		).apply(instance, State::new));
	}

	public static final AttachmentType<State> ATTACHMENT = AttachmentRegistry.create(
		StellaRpg.id("job"),
		builder -> builder.persistent(State.CODEC).copyOnDeath()
	);

	private Jobs() {
	}

	public static void register() {
		StatBonuses.register(new Jobs());
		FabricLoader.getInstance().getObjectShare().put(SHARE_KEY, share());
	}

	public static Job of(final ServerPlayer player) {
		return state(player).job();
	}

	/**
	 * True if {@code playerJob} belongs to the same class branch as {@code requiredJob} and has at least its tier.
	 * Tier-2 classes satisfy both Tier-1 and Tier-2 requirements of their branch; Tier-1 classes cannot satisfy Tier-2.
	 */
	public static boolean isAtLeast(final Job playerJob, final Job requiredJob) {
		if (requiredJob == null || requiredJob == Job.NONE) {
			return true;
		}
		if (playerJob == null || playerJob == Job.NONE) {
			return false;
		}
		return playerJob.baseJob() == requiredJob.baseJob() && playerJob.tier() >= requiredJob.tier();
	}

	public static boolean isAtLeast(final ServerPlayer player, final Job requiredJob) {
		return isAtLeast(of(player), requiredJob);
	}

	public static boolean isAtLeast(final ServerPlayer player, final String requiredJobKey) {
		if (requiredJobKey == null || requiredJobKey.isBlank()) {
			return true;
		}
		return Job.byKey(requiredJobKey).map(req -> isAtLeast(of(player), req)).orElse(false);
	}

	/** Registers a callback invoked whenever a player promotes to a Tier-2 class. */
	public static void onPromotion(final BiConsumer<ServerPlayer, Job> listener) {
		if (listener != null) {
			PROMOTION_LISTENERS.add(listener);
		}
	}

	/** Promotes a Lv. 45+ Tier-1 player to their Tier-2 class, grants +20 stat points, and fires promotion hooks. */
	public static boolean promote(final ServerPlayer player) {
		State before = state(player);
		Job target = before.job().promotionTarget();
		if (target == null || player.experienceLevel < PROMOTION_MIN_LEVEL) {
			return false;
		}
		Set<String> bonusJobs = new LinkedHashSet<>(before.bonusJobs());
		bonusJobs.add(target.key());
		player.setAttached(ATTACHMENT, new State(target, before.trials(), List.copyOf(bonusJobs)));
		StatPoints.addBonusPoints(player, PROMOTION_BONUS_STAT_POINTS);
		RpgAttributes.refresh(player);
		RpgNet.sync(player);
		StellaRpg.LOGGER.info("{} promoted from {} to {}", player.getGameProfile().name(), before.job().key(), target.key());
		for (BiConsumer<ServerPlayer, Job> listener : PROMOTION_LISTENERS) {
			try {
				listener.accept(player, target);
			} catch (Exception e) {
				StellaRpg.LOGGER.error("Promotion listener failed for {} -> {}", player.getGameProfile().name(), target.key(), e);
			}
		}
		Component announcement = Component.literal(
			"[ASCENSION] " + player.getGameProfile().name()
				+ " has defeated the Twin Wardens of Ascension and ascended to "
				+ target.name() + "! (+" + PROMOTION_BONUS_STAT_POINTS + " Stat Points)"
		).withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD);
		MinecraftServer server = player.level().getServer();
		if (server != null) {
			server.getPlayerList().broadcastSystemMessage(announcement, false);
		} else {
			player.sendSystemMessage(announcement);
		}
		return true;
	}

	public static Set<Integer> trialsDone(final ServerPlayer player) {
		return Set.copyOf(state(player).trials());
	}

	public static List<String> bonusJobs(final ServerPlayer player) {
		return List.copyOf(state(player).bonusJobs());
	}

	/** Sets the job once. False below level 10, for NONE, or when a job is already set. */
	public static boolean choose(final ServerPlayer player, final Job job) {
		if (job == Job.NONE || player.experienceLevel < MIN_LEVEL || of(player) != Job.NONE) {
			return false;
		}
		State before = state(player);
		Set<String> bonusJobs = new LinkedHashSet<>(before.bonusJobs());
		bonusJobs.add(job.key());
		player.setAttached(ATTACHMENT, new State(job, before.trials(), List.copyOf(bonusJobs)));
		RpgAttributes.refresh(player);
		StellaRpg.LOGGER.info("{} chose the job {}", player.getGameProfile().name(), job.key());
		return true;
	}

	/** Changes an assigned job from level 100, preserving trials and deduplicating bonusJobs without granting starter kits. */
	public static boolean changeJob(final ServerPlayer player, final Job job) {
		if (job == null || job == Job.NONE || player.experienceLevel < CHANGE_MIN_LEVEL) {
			return false;
		}
		State before = state(player);
		if (before.job() == Job.NONE || before.job() == job) {
			return false;
		}
		Set<String> bonusJobs = new LinkedHashSet<>(before.bonusJobs());
		bonusJobs.add(job.key());
		player.setAttached(ATTACHMENT, new State(job, before.trials(), List.copyOf(bonusJobs)));
		RpgAttributes.refresh(player);
		StellaRpg.LOGGER.info("{} changed job from {} to {}", player.getGameProfile().name(), before.job().key(), job.key());
		return true;
	}

	public static boolean isTrialLevel(final int level) {
		return level >= FIRST_TRIAL_LEVEL && (level - FIRST_TRIAL_LEVEL) % TRIAL_STEP == 0;
	}

	/** Records a trial once. False without a job, for a level that is no trial, or for a trial already done. */
	public static boolean grantTrial(final ServerPlayer player, final int level) {
		State state = state(player);
		if (state.job() == Job.NONE || !isTrialLevel(level) || state.trials().contains(level)) {
			return false;
		}
		Set<Integer> trials = new TreeSet<>(state.trials());
		trials.add(level);
		player.setAttached(ATTACHMENT, new State(state.job(), List.copyOf(trials), state.bonusJobs()));
		RpgAttributes.refresh(player);
		StellaRpg.LOGGER.info("{} finished the trial {}", player.getGameProfile().name(), level);
		return true;
	}

	/** Gives the item of the player's job. False without a job or when nothing was given. */
	public static boolean grantItems(final ServerPlayer player) {
		Job job = of(player);
		if (job == Job.NONE) {
			return false;
		}
		boolean kit = JobItems.grant(player, job);
		// An archer and a mage also get their starter books.
		Job base = job.baseJob();
		boolean starter = base == Job.ARCHER && SpellsBridge.grantArcherStarter(player)
			|| base == Job.MAGE && SpellsBridge.grantMageStarter(player);
		return kit || starter;
	}

	@Override
	public int bonus(final LivingEntity entity, final Stat stat) {
		if (!(entity instanceof ServerPlayer player)) {
			return 0;
		}
		State state = state(player);
		long sum = changeBonus(state, stat);
		if (state.job() == Job.NONE) {
			return (int) sum;
		}
		long levels = Math.max(0, player.experienceLevel);
		sum += levels * state.job().perLevel(stat);
		int trialBonus = stat == state.job().mainStat() ? TRIAL_MAIN_BONUS : TRIAL_OTHER_BONUS;
		sum += (long) state.trials().size() * trialBonus;
		return (int) Math.min(Integer.MAX_VALUE, sum);
	}

	/** The one-time bonus: 3 for the stat of each job the player ever changed to, once per job. */
	private static int changeBonus(final State state, final Stat stat) {
		int sum = 0;
		for (String key : state.bonusJobs()) {
			if (Job.byKey(key).map(job -> job.bonusStats().contains(stat)).orElse(false)) {
				sum += CHANGE_BONUS;
			}
		}
		return sum;
	}

	private static State state(final ServerPlayer player) {
		return player.getAttachedOrElse(ATTACHMENT, State.EMPTY);
	}

	private static Map<String, Object> share() {
		Function<ServerPlayer, String> get = player -> of(player).key();
		BiFunction<ServerPlayer, String, Boolean> choose =
			(player, key) -> key != null && Job.byKey(key).map(job -> choose(player, job)).orElse(false);
		Function<ServerPlayer, Boolean> grantItems = Jobs::grantItems;
		BiFunction<ServerPlayer, Integer, Boolean> grantTrial = (player, level) -> level != null && grantTrial(player, level);
		Function<ServerPlayer, Set<Integer>> trialsDone = Jobs::trialsDone;
		Function<ServerPlayer, String> innate = player -> of(player).innate().key();
		Function<ServerPlayer, Double> innateMultiplier = JobInnates::effectivenessMultiplier;
		BiFunction<ServerPlayer, String, Boolean> isAtLeast = Jobs::isAtLeast;
		Consumer<BiConsumer<ServerPlayer, String>> onPromotion = listener -> {
			if (listener != null) {
				onPromotion((player, job) -> listener.accept(player, job.key()));
			}
		};
		return Map.of(
			"get", get, "choose", choose, "grantItems", grantItems, "grantTrial", grantTrial, "trialsDone", trialsDone,
			"innate", innate, "innateMultiplier", innateMultiplier,
			"isAtLeast", isAtLeast, "onPromotion", onPromotion
		);
	}
}
