package com.stella.rpg.net;

import com.stella.rpg.DefenseBonuses;
import com.stella.rpg.Stat;
import com.stella.rpg.StatBonuses;
import com.stella.rpg.StatPoints;
import com.stella.rpg.StatSheet;
import com.stella.rpg.StellaRpg;
import com.stella.rpg.job.Job;
import com.stella.rpg.job.Jobs;
import io.netty.handler.codec.DecoderException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;

/** The stat state the server sends to its owner. Both arrays follow the order of {@code Stat.values()}. */
public record StatsSyncPayload(
	int[] base,
	int[] bonus,
	int unspent,
	int level,
	int flatDefense,
	byte result,
	String jobKey,
	List<Integer> completedTrials,
	int respecCost
) implements CustomPacketPayload {
	public static final Type<StatsSyncPayload> TYPE = new Type<>(StellaRpg.id("stats_sync"));
	public static final StreamCodec<RegistryFriendlyByteBuf, StatsSyncPayload> CODEC = StreamCodec.ofMember(
		StatsSyncPayload::write, StatsSyncPayload::read
	);
	public static final int MAX_COMPLETED_TRIALS = 64;

	private static final int COUNT = Stat.values().length;
	private static final int MAX_JOB_KEY_LENGTH = 64;

	public StatsSyncPayload {
		jobKey = jobKey == null ? Job.NONE.key() : Job.byKey(jobKey).orElse(Job.NONE).key();
		if (completedTrials == null) {
			completedTrials = List.of();
		} else if (completedTrials.size() > MAX_COMPLETED_TRIALS) {
			completedTrials = List.copyOf(completedTrials.subList(0, MAX_COMPLETED_TRIALS));
		} else {
			completedTrials = List.copyOf(completedTrials);
		}
	}

	public static StatsSyncPayload of(final ServerPlayer player) {
		return of(player, StatPoints.Result.OK);
	}

	public static StatsSyncPayload of(final ServerPlayer player, final StatPoints.Result result) {
		StatSheet sheet = StatPoints.sheet(player);
		int[] base = new int[COUNT];
		int[] bonus = new int[COUNT];
		for (Stat stat : Stat.values()) {
			base[stat.ordinal()] = sheet.get(stat);
			bonus[stat.ordinal()] = StatBonuses.bonus(player, stat);
		}
		List<Integer> trials = Jobs.trialsDone(player).stream().sorted().toList();
		return new StatsSyncPayload(
			base,
			bonus,
			StatPoints.unspent(player.experienceLevel, sheet),
			player.experienceLevel,
			Math.round(DefenseBonuses.flat(player)),
			(byte) result.ordinal(),
			Jobs.of(player).key(),
			trials,
			StatPoints.respecCost(player)
		);
	}

	public Job job() {
		return Job.byKey(this.jobKey).orElse(Job.NONE);
	}

	public StatPoints.Result resultCode() {
		StatPoints.Result[] all = StatPoints.Result.values();
		return this.result >= 0 && this.result < all.length ? all[this.result] : StatPoints.Result.OK;
	}

	public StatsSyncPayload withResult(final StatPoints.Result code) {
		return new StatsSyncPayload(
			this.base,
			this.bonus,
			this.unspent,
			this.level,
			this.flatDefense,
			(byte) code.ordinal(),
			this.jobKey,
			this.completedTrials,
			this.respecCost
		);
	}

	private static void write(final StatsSyncPayload payload, final RegistryFriendlyByteBuf buf) {
		for (int i = 0; i < COUNT; i++) {
			buf.writeVarInt(payload.base[i]);
		}
		for (int i = 0; i < COUNT; i++) {
			buf.writeVarInt(payload.bonus[i]);
		}
		buf.writeVarInt(payload.unspent);
		buf.writeVarInt(payload.level);
		buf.writeVarInt(payload.flatDefense);
		buf.writeByte(payload.result);
		buf.writeUtf(payload.jobKey, MAX_JOB_KEY_LENGTH);
		int trialCount = Math.min(payload.completedTrials.size(), MAX_COMPLETED_TRIALS);
		buf.writeVarInt(trialCount);
		for (int i = 0; i < trialCount; i++) {
			buf.writeVarInt(payload.completedTrials.get(i));
		}
		buf.writeVarInt(payload.respecCost);
	}

	private static StatsSyncPayload read(final RegistryFriendlyByteBuf buf) {
		int[] base = new int[COUNT];
		int[] bonus = new int[COUNT];
		for (int i = 0; i < COUNT; i++) {
			base[i] = buf.readVarInt();
		}
		for (int i = 0; i < COUNT; i++) {
			bonus[i] = buf.readVarInt();
		}
		int unspent = buf.readVarInt();
		int level = buf.readVarInt();
		int flatDefense = buf.readVarInt();
		byte result = buf.readByte();
		String jobKey = Job.byKey(buf.readUtf(MAX_JOB_KEY_LENGTH)).orElse(Job.NONE).key();
		int trialCount = buf.readVarInt();
		if (trialCount < 0 || trialCount > MAX_COMPLETED_TRIALS) {
			throw new DecoderException("Completed trial count " + trialCount + " is outside [0, " + MAX_COMPLETED_TRIALS + "]");
		}
		List<Integer> completedTrials = new ArrayList<>(trialCount);
		for (int i = 0; i < trialCount; i++) {
			completedTrials.add(buf.readVarInt());
		}
		int respecCost = buf.readVarInt();
		return new StatsSyncPayload(base, bonus, unspent, level, flatDefense, result, jobKey, completedTrials, respecCost);
	}

	@Override
	public Type<StatsSyncPayload> type() {
		return TYPE;
	}

	@Override
	public boolean equals(final Object other) {
		return other instanceof StatsSyncPayload that
			&& Arrays.equals(this.base, that.base)
			&& Arrays.equals(this.bonus, that.bonus)
			&& this.unspent == that.unspent
			&& this.level == that.level
			&& this.flatDefense == that.flatDefense
			&& this.result == that.result
			&& this.jobKey.equals(that.jobKey)
			&& this.completedTrials.equals(that.completedTrials)
			&& this.respecCost == that.respecCost;
	}

	@Override
	public int hashCode() {
		int hash = Arrays.hashCode(this.base) * 31 + Arrays.hashCode(this.bonus);
		hash = ((hash * 31 + this.unspent) * 31 + this.level) * 31 + this.flatDefense;
		hash = (hash * 31 + this.result) * 31 + this.jobKey.hashCode();
		return (hash * 31 + this.completedTrials.hashCode()) * 31 + this.respecCost;
	}

	@Override
	public String toString() {
		return "StatsSyncPayload[base=" + Arrays.toString(this.base) + ", bonus=" + Arrays.toString(this.bonus)
			+ ", unspent=" + this.unspent + ", level=" + this.level + ", flatDefense=" + this.flatDefense
			+ ", result=" + this.result + ", jobKey=" + this.jobKey + ", completedTrials=" + this.completedTrials
			+ ", respecCost=" + this.respecCost + "]";
	}
}
