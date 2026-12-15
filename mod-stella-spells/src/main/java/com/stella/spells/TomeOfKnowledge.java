package com.stella.spells;

import com.mojang.serialization.Codec;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Unit;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Tome of Knowledge: awarded every 10 player levels; right-click grants a random spell or skill book
 * for the player's current RPG job, preferring one the player does not yet hold.
 */
public final class TomeOfKnowledge extends Item {
	private static final String JOBS_SHARE = "mod-stella-rpg:jobs";
	private static final int CHECK_INTERVAL_TICKS = 20;
	private static final int LEVELS_PER_TOME = 10;
	private static final double AWAKENED_JACKPOT_CHANCE = 0.10;
	private static final int JACKPOT_VFX_COLOR = 0xFFD86B;
	/** Spellbook path IDs that require a Tier-2 job to roll from a Tome of Knowledge. */
	public static final Set<String> TIER_2_SPELLS = java.util.stream.Stream.concat(
		Tier2MartialSkills.ALL_IDS.stream(), Tier2ArcaneSpells.ALL_IDS.stream()
	).collect(java.util.stream.Collectors.toUnmodifiableSet());

	public static final AttachmentType<Integer> MILESTONE = AttachmentRegistry.create(
		Identifier.fromNamespaceAndPath(Spellbooks.MOD_ID, "tome_milestone"),
		builder -> builder.persistent(Codec.INT).copyOnDeath()
	);

	public static final AttachmentType<Boolean> REFUNDED_V1 = AttachmentRegistry.create(
		Identifier.fromNamespaceAndPath(Spellbooks.MOD_ID, "tome_refunded_v1"),
		builder -> builder.persistent(Codec.BOOL).copyOnDeath()
	);

	public static final AttachmentType<Boolean> REFUNDED_V2 = AttachmentRegistry.create(
		Identifier.fromNamespaceAndPath(Spellbooks.MOD_ID, "tome_refunded_v2"),
		builder -> builder.persistent(Codec.BOOL).copyOnDeath()
	);

	public TomeOfKnowledge(final Properties properties) {
		super(properties);
	}

	public static void register() {
		ServerTickEvents.END_SERVER_TICK.register(TomeOfKnowledge::onServerTick);
	}

	private static void onServerTick(final MinecraftServer server) {
		if (server.getTickCount() % CHECK_INTERVAL_TICKS != 0) {
			return;
		}
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			int lastMilestone = player.getAttachedOrElse(MILESTONE, 0);
			if (lastMilestone > 0 && !player.getAttachedOrElse(REFUNDED_V2, false)) {
				player.setAttached(REFUNDED_V1, true);
				player.setAttached(REFUNDED_V2, true);
				giveOrDrop(player, new ItemStack(Spellbooks.TOME_OF_KNOWLEDGE, 1));
				player.inventoryMenu.broadcastChanges();
				player.sendSystemMessage(
					Component.literal("[*] Refunded 1 Tome of Knowledge!").withStyle(ChatFormatting.GOLD)
				);
			}
			int level = player.experienceLevel;
			if (level < LEVELS_PER_TOME) {
				continue;
			}
			int milestone = level / LEVELS_PER_TOME;
			if (milestone <= lastMilestone) {
				continue;
			}
			int count = milestone - lastMilestone;
			player.setAttached(MILESTONE, milestone);
			giveOrDrop(player, new ItemStack(Spellbooks.TOME_OF_KNOWLEDGE, count));
			player.level().playSound(
				null, player.getX(), player.getY(), player.getZ(),
				SoundEvents.PLAYER_LEVELUP, SoundSource.PLAYERS, 0.8F, 1.0F
			);
			String rewardText = count == 1 ? "a Tome of Knowledge" : count + " Tomes of Knowledge";
			player.sendSystemMessage(
				Component.literal("You reached level " + (milestone * LEVELS_PER_TOME) + " and received " + rewardText + "!")
					.withStyle(ChatFormatting.GOLD)
			);
		}
	}

	@Override
	public InteractionResult use(final Level level, final Player player, final InteractionHand hand) {
		if (level.isClientSide()) {
			return InteractionResult.SUCCESS;
		}
		if (!(player instanceof ServerPlayer serverPlayer)) {
			return InteractionResult.PASS;
		}

		School school = schoolForJob(readJob(serverPlayer));
		if (school == null) {
			serverPlayer.sendSystemMessage(
				Component.literal("Choose a job first to open the Tome of Knowledge.").withStyle(ChatFormatting.RED),
				true
			);
			return InteractionResult.FAIL;
		}

		int jobTier = RpgBridge.jobTier(serverPlayer);
		List<SpellbookItem> schoolBooks = Spellbooks.CATALOG.stream()
			.filter(book -> book.definition().school() == school)
			.toList();
		List<SpellbookItem> pool = schoolBooks.stream()
			.filter(book -> requiredTier(book) <= jobTier)
			.toList();
		if (pool.isEmpty()) {
			pool = schoolBooks;
		}
		if (pool.isEmpty()) {
			serverPlayer.sendSystemMessage(
				Component.literal("No spellbooks are available for your current job yet.").withStyle(ChatFormatting.RED),
				true
			);
			return InteractionResult.FAIL;
		}

		List<SpellbookItem> unowned = pool.stream()
			.filter(book -> !hasItem(serverPlayer, book))
			.toList();
		List<SpellbookItem> candidates = unowned.isEmpty() ? pool : unowned;
		SpellbookItem chosen = candidates.get(serverPlayer.getRandom().nextInt(candidates.size()));

		ItemStack reward = new ItemStack(chosen);
		boolean jackpot = serverPlayer.getRandom().nextDouble() < AWAKENED_JACKPOT_CHANCE;
		if (jackpot) {
			reward.set(Awakening.COUNT, Awakening.threshold(reward));
			reward.set(Awakening.AWAKENED, Unit.INSTANCE);
			reward.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
		}
		Component rewardName = reward.getHoverName().copy();

		ItemStack held = serverPlayer.getItemInHand(hand);
		InteractionResult result;
		if (!serverPlayer.getAbilities().instabuild && held.getCount() == 1) {
			// Replace the single held tome directly so ServerPlayerGameMode.useItem never overwrites the reward with EMPTY.
			result = InteractionResult.SUCCESS.heldItemTransformedTo(reward);
		} else {
			if (!serverPlayer.getAbilities().instabuild) {
				held.consume(1, serverPlayer);
			}
			giveOrDrop(serverPlayer, reward);
			result = InteractionResult.SUCCESS;
		}
		serverPlayer.inventoryMenu.broadcastChanges();
		if (jackpot) {
			ServerLevel serverLevel = serverPlayer.level();
			Vec3 base = serverPlayer.position();
			Vec3 center = base.add(0.0, serverPlayer.getBbHeight() * 0.5, 0.0);
			int seed = serverPlayer.getRandom().nextInt();
			SpellEffectPayload.sendToNearby(
				serverLevel, SpellEffectPayload.KIND_PILLAR, "tome_jackpot",
				base, base.add(0.0, 5.5, 0.0), 1.4F, JACKPOT_VFX_COLOR, 22, seed
			);
			SpellEffectPayload.sendToNearby(
				serverLevel, SpellEffectPayload.KIND_FLARE, "tome_jackpot",
				center, center, 2.4F, JACKPOT_VFX_COLOR, 18, seed ^ 0x5F3759DF
			);
			serverLevel.playSound(
				null, serverPlayer.getX(), serverPlayer.getY(), serverPlayer.getZ(),
				SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, SoundSource.PLAYERS, 1.0F, 1.0F
			);
			serverPlayer.sendSystemMessage(
				Component.literal("[*] Astral Jackpot! The Tome revealed an Awakened ")
					.withStyle(ChatFormatting.GOLD)
					.append(rewardName.copy().withStyle(ChatFormatting.LIGHT_PURPLE))
					.append(Component.literal("!").withStyle(ChatFormatting.GOLD))
			);
		} else {
			serverPlayer.level().playSound(
				null, serverPlayer.getX(), serverPlayer.getY(), serverPlayer.getZ(),
				SoundEvents.ENCHANTMENT_TABLE_USE, SoundSource.PLAYERS, 0.9F, 1.1F
			);
			serverPlayer.sendSystemMessage(
				Component.literal("The Tome of Knowledge reveals: ")
					.withStyle(ChatFormatting.AQUA)
					.append(rewardName.copy().withStyle(ChatFormatting.GOLD))
			);
		}
		return result;
	}

	private static boolean hasItem(final ServerPlayer player, final Item item) {
		for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
			if (player.getInventory().getItem(slot).is(item)) {
				return true;
			}
		}
		return false;
	}

	private static void giveOrDrop(final ServerPlayer player, final ItemStack stack) {
		if (!player.getInventory().add(stack) && !stack.isEmpty()) {
			if (player.level() instanceof net.minecraft.server.level.ServerLevel serverLevel) {
				player.spawnAtLocation(serverLevel, stack);
			}
		}
	}

	@SuppressWarnings("unchecked")
	private static @Nullable String readJob(final ServerPlayer player) {
		if (!(FabricLoader.getInstance().getObjectShare().get(JOBS_SHARE) instanceof Map<?, ?> share)
			|| !(share.get("get") instanceof Function<?, ?> get)) {
			return null;
		}
		try {
			Object result = ((Function<ServerPlayer, ?>) get).apply(player);
			return result instanceof String s ? s : null;
		} catch (RuntimeException failure) {
			Spellbooks.LOGGER.warn("[SPELL] event=TOME_JOB_READ_FAILED error={}", failure.toString());
			return null;
		}
	}

	static int requiredTier(final SpellbookItem book) {
		return TIER_2_SPELLS.contains(book.definition().id().getPath()) ? 2 : 1;
	}

	private static @Nullable School schoolForJob(final @Nullable String job) {
		if (job == null || job.isEmpty() || job.equalsIgnoreCase("none")) {
			return null;
		}
		return switch (job.toLowerCase(Locale.ROOT)) {
			case "mage", "archmage" -> School.MAGE;
			case "fighter", "warlord" -> School.FIGHTER;
			case "archer", "deadeye" -> School.ARCHER;
			case "priest", "seraph" -> School.PRIEST;
			default -> null;
		};
	}
}
