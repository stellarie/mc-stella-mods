package com.stella.rpg;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.stella.rpg.job.Job;
import com.stella.rpg.job.Jobs;
import com.stella.rpg.net.RpgNet;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

public final class RpgCommand {
	private RpgCommand() {
	}

	public static void register() {
		CommandRegistrationCallback.EVENT.register((dispatcher, context, selection) -> register(dispatcher));
	}

	static void register(final CommandDispatcher<CommandSourceStack> dispatcher) {
		dispatcher.register(Commands.literal("rpgstats")
			.executes(RpgCommand::status)
			.then(Commands.literal("allocate")
				.then(Commands.argument("stat", StringArgumentType.word())
					.suggests((command, builder) -> SharedSuggestionProvider.suggest(
						Arrays.stream(Stat.values()).map(Stat::key), builder))
					.then(Commands.argument("amount", IntegerArgumentType.integer())
						.executes(RpgCommand::allocate))))
			.then(Commands.literal("respec").executes(RpgCommand::respec))
			.then(Commands.literal("dmgcounter")
				.then(Commands.literal("on").executes(command -> damageLog(command, true)))
				.then(Commands.literal("off").executes(command -> damageLog(command, false)))));
		dispatcher.register(Commands.literal("rpg")
			.then(Commands.literal("job")
				.then(Commands.literal("change")
					.then(Commands.argument("job", StringArgumentType.word())
						.suggests((command, builder) -> SharedSuggestionProvider.suggest(
							Arrays.stream(Job.values()).filter(job -> job != Job.NONE).map(Job::key), builder))
						.executes(RpgCommand::changeJob))))
			.then(Commands.literal("ascension")
				.then(Commands.literal("seal").executes(RpgCommand::claimAscensionSeal))
				.then(Commands.literal("echo").executes(RpgCommand::claimAscensionEcho))));
	}

	public static String statusLine(final ServerPlayer player, final Stat stat) {
		int base = StatPoints.sheet(player).get(stat);
		int bonus = StatBonuses.bonus(player, stat);
		String head = stat.name() + " " + base;
		return bonus == 0 ? head : head + " + " + bonus;
	}

	public static List<String> statusLines(final ServerPlayer player) {
		List<String> lines = new ArrayList<>();
		for (Stat stat : Stat.values()) {
			lines.add(statusLine(player, stat));
		}
		lines.add("Unspent: " + StatPoints.unspent(player));
		return lines;
	}

	public static List<String> diceLines(final ServerPlayer player) {
		return List.of(
			"Atk dice " + RpgDice.of(StatBonuses.effective(player, Stat.STR)),
			"Ranged dice " + RpgDice.of(StatBonuses.effective(player, Stat.DEX))
		);
	}

	public static String message(final StatPoints.Result result) {
		return message(result, StatPoints.RESPEC_EMERALDS);
	}

	public static String message(final StatPoints.Result result, final int respecCost) {
		return switch (result) {
			case OK -> "Done.";
			case NOT_ENOUGH_POINTS -> "Not enough unspent points.";
			case ABOVE_CEILING -> "A stat cannot go above " + StatSheet.CEILING + ".";
			case NOT_ENOUGH_EMERALDS -> "A respec needs " + respecCost + " emeralds.";
			case NOTHING_TO_RESET -> "No points are allocated.";
			case INVALID_AMOUNT -> "The amount must be at least 1.";
			case INVALID_STAT -> "Unknown stat.";
		};
	}

	private static int damageLog(final CommandContext<CommandSourceStack> command, final boolean on) {
		ServerPlayer player = player(command);
		if (player == null) {
			return 0;
		}
		DamageLog.set(player, on);
		player.sendSystemMessage(Component.literal("Damage counter " + (on ? "on." : "off.")));
		return 1;
	}

	private static int status(final CommandContext<CommandSourceStack> command) {
		ServerPlayer player = player(command);
		if (player == null) {
			return 0;
		}
		List<String> lines = new ArrayList<>(statusLines(player));
		lines.addAll(diceLines(player));
		for (String line : lines) {
			command.getSource().sendSuccess(() -> Component.literal(line), false);
		}
		return 1;
	}

	private static int allocate(final CommandContext<CommandSourceStack> command) {
		ServerPlayer player = player(command);
		if (player == null) {
			return 0;
		}
		String key = StringArgumentType.getString(command, "stat");
		Stat stat = Stat.byKey(key).orElse(null);
		if (stat == null) {
			command.getSource().sendFailure(Component.literal("Unknown stat: " + key));
			return 0;
		}
		int amount = IntegerArgumentType.getInteger(command, "amount");
		StatPoints.Result result = StatPoints.allocate(player, stat, amount);
		if (result != StatPoints.Result.OK) {
			command.getSource().sendFailure(Component.literal(message(result)));
			return 0;
		}
		RpgNet.sync(player);
		command.getSource().sendSuccess(() -> Component.literal(statusLine(player, stat)), false);
		return 1;
	}

	private static int respec(final CommandContext<CommandSourceStack> command) {
		ServerPlayer player = player(command);
		if (player == null) {
			return 0;
		}
		int cost = StatPoints.respecCost(player);
		StatPoints.Result result = StatPoints.respec(player);
		if (result != StatPoints.Result.OK) {
			command.getSource().sendFailure(Component.literal(message(result, cost)));
			return 0;
		}
		RpgNet.sync(player);
		command.getSource().sendSuccess(
			() -> Component.literal("Respec done. Cost: " + cost + " emeralds."), false);
		return 1;
	}

	private static int changeJob(final CommandContext<CommandSourceStack> command) {
		ServerPlayer player = player(command);
		if (player == null) {
			return 0;
		}
		String key = StringArgumentType.getString(command, "job");
		Job target = Job.byKey(key).orElse(null);
		if (target == null || target == Job.NONE) {
			command.getSource().sendFailure(Component.literal("Unknown job: " + key));
			return 0;
		}
		Job current = Jobs.of(player);
		if (current == Job.NONE) {
			command.getSource().sendFailure(Component.literal("You must choose a job before changing jobs."));
			return 0;
		}
		if (current == target) {
			command.getSource().sendFailure(Component.literal("You are already a " + target.key() + "."));
			return 0;
		}
		if (player.experienceLevel < Jobs.CHANGE_MIN_LEVEL) {
			command.getSource().sendFailure(
				Component.literal("Changing jobs requires RPG level " + Jobs.CHANGE_MIN_LEVEL + "."));
			return 0;
		}
		if (!Jobs.changeJob(player, target)) {
			command.getSource().sendFailure(Component.literal("Could not change job to " + target.key() + "."));
			return 0;
		}
		RpgNet.sync(player);
		command.getSource().sendSuccess(
			() -> Component.literal("Changed job from " + current.key() + " to " + target.key() + "."), false);
		return 1;
	}

	private static int claimAscensionSeal(final CommandContext<CommandSourceStack> command) {
		ServerPlayer player = player(command);
		if (player == null) {
			return 0;
		}
		if (!com.stella.rpg.job.AscensionTrial.claimSeal(player)) {
			command.getSource().sendFailure(Component.literal(
				"Requires RPG Level " + Jobs.PROMOTION_MIN_LEVEL + "+ and a Tier-1 Job (without an existing Seal)."
			));
			return 0;
		}
		return 1;
	}

	private static int claimAscensionEcho(final CommandContext<CommandSourceStack> command) {
		ServerPlayer player = player(command);
		if (player == null) {
			return 0;
		}
		com.stella.rpg.job.AscensionTrial.claimEcho(player);
		return 1;
	}

	private static ServerPlayer player(final CommandContext<CommandSourceStack> command) {
		ServerPlayer player = command.getSource().getPlayer();
		if (player == null) {
			command.getSource().sendFailure(Component.literal("Only a player can use this command."));
		}
		return player;
	}
}
