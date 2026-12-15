package com.stella.tower;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * Player-accessible server commands for the repeatable tower sinks.
 * <p>
 * Exposes:
 * <ul>
 *   <li>{@code /tower challenge <floor>} &mdash; delegates to {@link ChallengeEntry#enter(ServerPlayer, int)}</li>
 *   <li>{@code /tower exchange <slot1> <slot2> <slot3> <element>} &mdash; delegates to
 *       {@link RuneExchange#exchange(ServerPlayer, int, int, int, String)}</li>
 * </ul>
 * <p>
 * Inventory slot numbering for {@code /tower exchange}:
 * <ul>
 *   <li>{@code 0-8}: hotbar slots (left to right)</li>
 *   <li>{@code 9-35}: main inventory slots (top-left to bottom-right)</li>
 * </ul>
 * Both commands require a {@link ServerPlayer} source, allow ordinary players without operator privileges, and
 * delegate all inventory mutations to their corresponding transaction services.
 */
public final class TowerChallengeCommands {
	public static final SuggestionProvider<CommandSourceStack> ELEMENT_SUGGESTIONS = (context, builder) ->
		SharedSuggestionProvider.suggest(
			RuneExchange.selectableElements().stream().map(TowerElement::getSerializedName),
			builder
		);

	private static boolean registered;

	private TowerChallengeCommands() {
	}

	/** Registers the server command callback once during tower initialization. */
	public static void register() {
		if (registered) {
			return;
		}
		registered = true;
		CommandRegistrationCallback.EVENT.register(
			(dispatcher, registryAccess, selection) -> registerCommands(dispatcher)
		);
	}

	/** Registers both player-accessible tower sink commands on {@code dispatcher}. */
	public static void registerCommands(final CommandDispatcher<CommandSourceStack> dispatcher) {
		dispatcher.register(Commands.literal("tower")
			.then(Commands.literal("challenge")
				.requires(TowerChallengeCommands::isPlayerSource)
				.executes(context -> {
					context.getSource().sendSuccess(
						() -> Component.translatable("command.mod-stella-tower.challenge.usage"),
						false
					);
					return 1;
				})
				.then(Commands.argument("floor", IntegerArgumentType.integer(1))
					.executes(context -> executeChallenge(
						context.getSource(),
						IntegerArgumentType.getInteger(context, "floor")
					))))
			.then(Commands.literal("exchange")
				.requires(TowerChallengeCommands::isPlayerSource)
				.executes(context -> {
					context.getSource().sendSuccess(
						() -> Component.translatable("command.mod-stella-tower.exchange.usage"),
						false
					);
					return 1;
				})
				.then(Commands.argument("slot1", IntegerArgumentType.integer(0))
					.then(Commands.argument("slot2", IntegerArgumentType.integer(0))
						.then(Commands.argument("slot3", IntegerArgumentType.integer(0))
							.then(Commands.argument("element", StringArgumentType.word())
								.suggests(ELEMENT_SUGGESTIONS)
								.executes(context -> executeExchange(
									context.getSource(),
									IntegerArgumentType.getInteger(context, "slot1"),
									IntegerArgumentType.getInteger(context, "slot2"),
									IntegerArgumentType.getInteger(context, "slot3"),
									StringArgumentType.getString(context, "element")
								))))))));
	}

	private static boolean isPlayerSource(final CommandSourceStack source) {
		return source.getEntity() instanceof ServerPlayer;
	}

	private static int executeChallenge(final CommandSourceStack source, final int floor) {
		ServerPlayer player = source.getPlayer();
		if (player == null) {
			source.sendFailure(Component.translatable("command.mod-stella-tower.player_only"));
			return 0;
		}
		ChallengeEntry.Result result = ChallengeEntry.enter(player, floor);
		if (result.accepted()) {
			source.sendSuccess(
				() -> Component.translatable(
					"command.mod-stella-tower.challenge.success",
					result.floor(),
					result.remainingKeysForFloor()
				),
				false
			);
			return 1;
		}
		source.sendFailure(challengeRejectionMessage(result));
		return 0;
	}

	private static int executeExchange(
		final CommandSourceStack source,
		final int slot1,
		final int slot2,
		final int slot3,
		final String element
	) {
		ServerPlayer player = source.getPlayer();
		if (player == null) {
			source.sendFailure(Component.translatable("command.mod-stella-tower.player_only"));
			return 0;
		}
		RuneExchange.Result result = RuneExchange.exchange(player, slot1, slot2, slot3, element);
		if (result.accepted() && result.outputElement() != null) {
			source.sendSuccess(
				() -> Component.translatable(
					"command.mod-stella-tower.exchange.success",
					RuneExchange.REQUIRED_INPUT_RUNES,
					result.outputFloor(),
					elementLabel(result.outputElement())
				),
				false
			);
			return 1;
		}
		source.sendFailure(exchangeRejectionMessage(result));
		return 0;
	}

	private static Component elementLabel(final TowerElement element) {
		return Component.translatable("element.mod-stella-tower." + element.getSerializedName());
	}

	private static Component challengeRejectionMessage(final ChallengeEntry.Result result) {
		return switch (result.status()) {
			case INVALID_FLOOR -> Component.translatable("command.mod-stella-tower.challenge.error.invalid_floor", result.floor());
			case INELIGIBLE_FLOOR -> Component.translatable("command.mod-stella-tower.challenge.error.ineligible_floor", result.floor());
			case MISSING_DUPLICATE_KEY -> Component.translatable(
				"command.mod-stella-tower.challenge.error.missing_duplicate_key",
				result.floor(),
				ChallengeEntry.REQUIRED_KEYS_FOR_ENTRY
			);
			case TOWER_UNAVAILABLE -> Component.translatable("command.mod-stella-tower.challenge.error.tower_unavailable");
			case FLOOR_UNAVAILABLE -> Component.translatable("command.mod-stella-tower.challenge.error.floor_unavailable", result.floor());
			case ENCOUNTER_ACTIVE -> Component.translatable("command.mod-stella-tower.challenge.error.encounter_active", result.floor());
			case CREATION_FAILED -> Component.translatable("command.mod-stella-tower.challenge.error.creation_failed", result.floor());
			case ENTERED -> Component.literal(result.message());
		};
	}

	private static Component exchangeRejectionMessage(final RuneExchange.Result result) {
		return switch (result.status()) {
			case INVALID_ELEMENT -> Component.translatable("command.mod-stella-tower.exchange.error.invalid_element");
			case INVALID_SLOT_SELECTION -> Component.translatable(
				"command.mod-stella-tower.exchange.error.invalid_slot_selection",
				RuneExchange.REQUIRED_INPUT_RUNES
			);
			case INSUFFICIENT_INPUTS -> Component.translatable(
				"command.mod-stella-tower.exchange.error.insufficient_inputs",
				RuneExchange.REQUIRED_INPUT_RUNES
			);
			case INVALID_RUNE -> Component.translatable("command.mod-stella-tower.exchange.error.invalid_rune");
			case NO_OUTPUT_CAPACITY -> Component.translatable(
				"command.mod-stella-tower.exchange.error.no_output_capacity",
				result.outputElement() != null ? elementLabel(result.outputElement()) : Component.empty()
			);
			case OFF_SERVER_THREAD -> Component.translatable("command.mod-stella-tower.exchange.error.off_server_thread");
			case EXCHANGED -> Component.literal(result.message());
		};
	}
}
