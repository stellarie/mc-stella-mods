package com.stella.villages.mission;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.stella.villages.McStellaVillages;
import java.util.UUID;
import java.util.Optional;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Mob;
import org.jspecify.annotations.Nullable;

public record NemesisState(
	UUID missionId,
	boolean rewardPaid,
	boolean enraged,
	int buffIndex,
	Optional<UUID> companionId,
	boolean enragePending,
	int enrageCountdown
) {
	public NemesisState(
		final UUID missionId,
		final boolean rewardPaid,
		final boolean enraged,
		final int buffIndex,
		final Optional<UUID> companionId
	) {
		this(missionId, rewardPaid, enraged, buffIndex, companionId, false, 0);
	}

	public static final Codec<NemesisState> CODEC = RecordCodecBuilder.create(instance -> instance.group(
		UUIDUtil.CODEC.fieldOf("mission_id").forGetter(NemesisState::missionId),
		Codec.BOOL.optionalFieldOf("reward_paid", false).forGetter(NemesisState::rewardPaid),
		Codec.BOOL.optionalFieldOf("enraged", false).forGetter(NemesisState::enraged),
		Codec.INT.optionalFieldOf("buff_index", 0).forGetter(NemesisState::buffIndex),
		UUIDUtil.CODEC.optionalFieldOf("companion_id").forGetter(NemesisState::companionId),
		Codec.BOOL.optionalFieldOf("enrage_pending", false).forGetter(NemesisState::enragePending),
		Codec.INT.optionalFieldOf("enrage_countdown", 0).forGetter(NemesisState::enrageCountdown)
	).apply(instance, NemesisState::new));
	public static final AttachmentType<NemesisState> TYPE = AttachmentRegistry.createPersistent(
		Identifier.fromNamespaceAndPath(McStellaVillages.MOD_ID, "nemesis_state"), CODEC
	);

	public static void register() {
		McStellaVillages.LOGGER.debug("Registered Nemesis state attachment {}", TYPE.identifier());
	}

	public static @Nullable NemesisState get(final Mob mob) {
		return ((AttachmentTarget) mob).getAttached(TYPE);
	}

	public static void attach(final Mob mob, final UUID missionId, final int buffIndex) {
		((AttachmentTarget) mob).setAttached(TYPE, new NemesisState(missionId, false, false, buffIndex, Optional.empty(), false, 0));
	}

	public static void attach(final Mob mob, final UUID missionId) {
		attach(mob, missionId, 0);
	}

	public static boolean markRewardPaid(final Mob mob) {
		NemesisState state = get(mob);
		if (state == null || state.rewardPaid()) {
			return false;
		}
		((AttachmentTarget) mob).setAttached(TYPE, new NemesisState(
			state.missionId(), true, state.enraged(), state.buffIndex(), state.companionId(),
			state.enragePending(), state.enrageCountdown()
		));
		return true;
	}

	public static boolean markEnraged(final Mob mob) {
		NemesisState state = get(mob);
		if (state == null || state.enraged()) {
			return false;
		}
		((AttachmentTarget) mob).setAttached(TYPE, new NemesisState(
			state.missionId(), state.rewardPaid(), true, state.buffIndex(), state.companionId(), false, 0
		));
		return true;
	}

	public static boolean startEnrageWarning(final Mob mob, final int countdownTicks) {
		NemesisState state = get(mob);
		if (state == null || state.enraged() || state.enragePending()) {
			return false;
		}
		((AttachmentTarget) mob).setAttached(TYPE, new NemesisState(
			state.missionId(), state.rewardPaid(), false, state.buffIndex(), state.companionId(),
			true, Math.max(0, countdownTicks)
		));
		return true;
	}

	public static int tickEnrageCountdown(final Mob mob) {
		NemesisState state = get(mob);
		if (state == null || !state.enragePending() || state.enraged()) {
			return -1;
		}
		int next = Math.max(0, state.enrageCountdown() - 1);
		((AttachmentTarget) mob).setAttached(TYPE, new NemesisState(
			state.missionId(), state.rewardPaid(), false, state.buffIndex(), state.companionId(), true, next
		));
		return next;
	}

	public static boolean completeEnrage(final Mob mob) {
		NemesisState state = get(mob);
		if (state == null || state.enraged() || !state.enragePending()) {
			return false;
		}
		((AttachmentTarget) mob).setAttached(TYPE, new NemesisState(
			state.missionId(), state.rewardPaid(), true, state.buffIndex(), state.companionId(), false, 0
		));
		return true;
	}

	public static boolean cancelEnragePending(final Mob mob) {
		NemesisState state = get(mob);
		if (state == null || !state.enragePending()) {
			return false;
		}
		((AttachmentTarget) mob).setAttached(TYPE, new NemesisState(
			state.missionId(), state.rewardPaid(), state.enraged(), state.buffIndex(), state.companionId(), false, 0
		));
		return true;
	}

	public static void setCompanion(final Mob mob, final UUID companionId) {
		NemesisState state = get(mob);
		if (state != null) {
			((AttachmentTarget) mob).setAttached(TYPE, new NemesisState(
				state.missionId(), state.rewardPaid(), state.enraged(), state.buffIndex(), Optional.of(companionId),
				state.enragePending(), state.enrageCountdown()
			));
		}
	}
}
