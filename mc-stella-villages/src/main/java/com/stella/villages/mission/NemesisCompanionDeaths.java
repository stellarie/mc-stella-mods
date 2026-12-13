package com.stella.villages.mission;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.stella.villages.McStellaVillages;
import com.stella.villages.data.VillageWorldData;
import com.stella.villages.data.VillageWorldData.MissionKind;
import com.stella.villages.data.VillageWorldData.MissionRecord;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import org.jspecify.annotations.Nullable;

/** Records killed elite companions by mission and companion UUID, even when their Nemesis is unloaded. */
public final class NemesisCompanionDeaths {
	public record Credit(UUID missionId, UUID companionId) {
		public static final Codec<Credit> CODEC = RecordCodecBuilder.create(instance -> instance.group(
			UUIDUtil.CODEC.fieldOf("mission_id").forGetter(Credit::missionId),
			UUIDUtil.CODEC.fieldOf("companion_id").forGetter(Credit::companionId)
		).apply(instance, Credit::new));
	}

	private static final AttachmentType<UUID> MISSION = AttachmentRegistry.createPersistent(
		Identifier.fromNamespaceAndPath(McStellaVillages.MOD_ID, "nemesis_companion_mission"), UUIDUtil.CODEC
	);
	private static final AttachmentType<List<UUID>> DEFEATED = AttachmentRegistry.createPersistent(
		Identifier.fromNamespaceAndPath(McStellaVillages.MOD_ID, "defeated_nemesis_companions"), UUIDUtil.CODEC.listOf()
	);
	private static final AttachmentType<List<Credit>> CREDITS = AttachmentRegistry.createPersistent(
		Identifier.fromNamespaceAndPath(McStellaVillages.MOD_ID, "nemesis_companion_credits"), Credit.CODEC.listOf()
	);

	private NemesisCompanionDeaths() {
	}

	static void register() {
		McStellaVillages.LOGGER.debug("Registered companion death attachments {}, {}, and {}",
			MISSION.identifier(), DEFEATED.identifier(), CREDITS.identifier());
	}

	public static void attach(final Mob companion, final UUID missionId) {
		((AttachmentTarget) companion).setAttached(MISSION, missionId);
	}

	public static @Nullable UUID missionOf(final Mob companion) {
		return ((AttachmentTarget) companion).getAttached(MISSION);
	}

	public static boolean isDefeated(final ServerLevel level, final UUID missionId) {
		List<UUID> saved = ((AttachmentTarget) level.getServer().overworld()).getAttached(DEFEATED);
		return saved != null && saved.contains(missionId);
	}

	public static boolean hasCompanionFirstCredit(
		final ServerLevel level,
		final UUID missionId,
		final @Nullable UUID expectedCompanionId
	) {
		List<Credit> credits = ((AttachmentTarget) level.getServer().overworld()).getAttached(CREDITS);
		if (credits == null) {
			return false;
		}
		for (Credit credit : credits) {
			if (credit.missionId().equals(missionId)) {
				return expectedCompanionId == null || credit.companionId().equals(expectedCompanionId);
			}
		}
		return false;
	}

	public static boolean consumeCompanionFirstCredit(
		final ServerLevel level,
		final UUID missionId,
		final @Nullable UUID expectedCompanionId
	) {
		AttachmentTarget world = (AttachmentTarget) level.getServer().overworld();
		List<Credit> credits = world.getAttached(CREDITS);
		if (credits == null) {
			return false;
		}
		boolean matched = false;
		List<Credit> remaining = new ArrayList<>(credits.size());
		for (Credit credit : credits) {
			if (!matched && credit.missionId().equals(missionId)
				&& (expectedCompanionId == null || credit.companionId().equals(expectedCompanionId))) {
				matched = true;
				continue;
			}
			remaining.add(credit);
		}
		if (!matched) {
			return false;
		}
		world.setAttached(CREDITS, List.copyOf(remaining));
		return true;
	}

	public static boolean recordDeath(final ServerLevel level, final UUID missionId, final UUID companionId) {
		if (missionId == null || companionId == null) {
			return false;
		}
		MissionRecord mission = VillageWorldData.get(level).mission(missionId).orElse(null);
		if (mission == null || mission.kind() != MissionKind.NEMESIS) {
			return false;
		}
		if (mission.entityId().isPresent()) {
			Entity nemesisEntity = level.getEntity(mission.entityId().get());
			if (nemesisEntity instanceof Mob nemesis) {
				if (!nemesis.isAlive()) {
					return false;
				}
				NemesisState state = NemesisState.get(nemesis);
				if (state != null) {
					if (state.rewardPaid()) {
						return false;
					}
					if (state.companionId().isPresent() && !state.companionId().get().equals(companionId)) {
						return false;
					}
				}
			}
		}
		AttachmentTarget world = (AttachmentTarget) level.getServer().overworld();
		List<UUID> saved = world.getAttached(DEFEATED);
		if (saved != null && saved.contains(missionId)) {
			return false;
		}
		List<UUID> updated = new ArrayList<>(saved == null ? List.of() : saved);
		updated.add(missionId);
		world.setAttached(DEFEATED, List.copyOf(updated));

		List<Credit> savedCredits = world.getAttached(CREDITS);
		List<Credit> updatedCredits = new ArrayList<>(savedCredits == null ? List.of() : savedCredits);
		updatedCredits.removeIf(credit -> credit.missionId().equals(missionId));
		updatedCredits.add(new Credit(missionId, companionId));
		world.setAttached(CREDITS, List.copyOf(updatedCredits));

		McStellaVillages.LOGGER.info("[BEHAVIOR] mod={} event=nemesis_companion_killed mission={} companion={}",
			McStellaVillages.MOD_ID, missionId, companionId);
		return true;
	}

	public static void clear(final ServerLevel level, final UUID missionId) {
		AttachmentTarget world = (AttachmentTarget) level.getServer().overworld();
		List<UUID> saved = world.getAttached(DEFEATED);
		if (saved != null && saved.contains(missionId)) {
			List<UUID> updated = new ArrayList<>(saved);
			updated.remove(missionId);
			world.setAttached(DEFEATED, List.copyOf(updated));
		}
		List<Credit> credits = world.getAttached(CREDITS);
		if (credits != null && credits.stream().anyMatch(credit -> credit.missionId().equals(missionId))) {
			List<Credit> updatedCredits = new ArrayList<>(credits);
			updatedCredits.removeIf(credit -> credit.missionId().equals(missionId));
			world.setAttached(CREDITS, List.copyOf(updatedCredits));
		}
	}
}
