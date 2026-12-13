package com.stella.spells;

import com.mojang.serialization.Codec;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.jspecify.annotations.Nullable;

/**
 * Tome of Knowledge: awarded every 10 player levels; right-click grants a random spell or skill book
 * for the player's current RPG job, preferring one the player does not yet hold.
 */
public final class TomeOfKnowledge extends Item {
	private static final String JOBS_SHARE = "mod-stella-rpg:jobs";
	private static final int CHECK_INTERVAL_TICKS = 20;
	private static final int LEVELS_PER_TOME = 10;

	public static final AttachmentType<Integer> MILESTONE = AttachmentRegistry.create(
		Identifier.fromNamespaceAndPath(Spellbooks.MOD_ID, "tome_milestone"),
		builder -> builder.persistent(Codec.INT).copyOnDeath()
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
			int level = player.experienceLevel;
			if (level < LEVELS_PER_TOME) {
				continue;
			}
			int milestone = level / LEVELS_PER_TOME;
			int lastMilestone = player.getAttachedOrElse(MILESTONE, 0);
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

		List<SpellbookItem> pool = Spellbooks.CATALOG.stream()
			.filter(book -> book.definition().school() == school)
			.toList();
		if (pool.isEmpty()) {
			return InteractionResult.FAIL;
		}

		List<SpellbookItem> unowned = pool.stream()
			.filter(book -> !hasItem(serverPlayer, book))
			.toList();
		List<SpellbookItem> candidates = unowned.isEmpty() ? pool : unowned;
		SpellbookItem chosen = candidates.get(serverPlayer.getRandom().nextInt(candidates.size()));

		ItemStack held = serverPlayer.getItemInHand(hand);
		if (!serverPlayer.getAbilities().instabuild) {
			held.consume(1, serverPlayer);
		}

		ItemStack reward = new ItemStack(chosen);
		giveOrDrop(serverPlayer, reward);
		serverPlayer.level().playSound(
			null, serverPlayer.getX(), serverPlayer.getY(), serverPlayer.getZ(),
			SoundEvents.ENCHANTMENT_TABLE_USE, SoundSource.PLAYERS, 0.9F, 1.1F
		);
		serverPlayer.sendSystemMessage(
			Component.literal("The Tome of Knowledge reveals: ")
				.withStyle(ChatFormatting.AQUA)
				.append(reward.getHoverName().copy().withStyle(ChatFormatting.GOLD))
		);
		return InteractionResult.SUCCESS;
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

	private static @Nullable School schoolForJob(final @Nullable String job) {
		if (job == null || job.isEmpty()) {
			return null;
		}
		return switch (job.toLowerCase(Locale.ROOT)) {
			case "mage" -> School.MAGE;
			case "fighter" -> School.FIGHTER;
			case "archer" -> School.ARCHER;
			case "priest" -> School.PRIEST;
			default -> null;
		};
	}
}
