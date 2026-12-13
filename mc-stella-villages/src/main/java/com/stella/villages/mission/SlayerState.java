package com.stella.villages.mission;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.stella.villages.McStellaVillages;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Mob;
import org.jspecify.annotations.Nullable;

/**
 * Persistent state for a Slayer contract's Enraged Red Slime and its half-health mini-slimes.
 * Persisting {@code splitTriggered} ensures entity unload/reload cannot repeat the half-health split.
 */
public record SlayerState(UUID missionId, boolean mini, boolean splitTriggered, List<UUID> miniSlimeIds) {
	public static final Codec<SlayerState> CODEC = RecordCodecBuilder.create(instance -> instance.group(
		UUIDUtil.CODEC.fieldOf("mission_id").forGetter(SlayerState::missionId),
		Codec.BOOL.optionalFieldOf("mini", false).forGetter(SlayerState::mini),
		Codec.BOOL.optionalFieldOf("split_triggered", false).forGetter(SlayerState::splitTriggered),
		UUIDUtil.CODEC.listOf().optionalFieldOf("mini_slime_ids", List.of()).forGetter(SlayerState::miniSlimeIds)
	).apply(instance, SlayerState::new));

	public static final AttachmentType<SlayerState> TYPE = AttachmentRegistry.createPersistent(
		Identifier.fromNamespaceAndPath(McStellaVillages.MOD_ID, "slayer_state"), CODEC
	);

	public static void register() {
		McStellaVillages.LOGGER.debug("Registered Slayer state attachment {}", TYPE.identifier());
	}

	public static @Nullable SlayerState get(final Mob mob) {
		return ((AttachmentTarget) mob).getAttached(TYPE);
	}

	public static void attachBoss(final Mob mob, final UUID missionId) {
		((AttachmentTarget) mob).setAttached(TYPE, new SlayerState(missionId, false, false, List.of()));
	}

	public static void attachMini(final Mob mob, final UUID missionId) {
		((AttachmentTarget) mob).setAttached(TYPE, new SlayerState(missionId, true, true, List.of()));
	}

	public static boolean isMini(final Mob mob) {
		SlayerState state = get(mob);
		return state != null && state.mini();
	}

	public static boolean hasSplit(final Mob mob) {
		SlayerState state = get(mob);
		return state != null && state.splitTriggered();
	}

	public static List<UUID> miniSlimeIds(final Mob mob) {
		SlayerState state = get(mob);
		return state == null ? List.of() : state.miniSlimeIds();
	}

	/** Marks the half-health split as triggered and persists the spawned mini-slime UUIDs. */
	public static boolean markSplit(final Mob mob, final List<UUID> spawnedMiniIds) {
		SlayerState state = get(mob);
		if (state == null || state.mini() || state.splitTriggered()) {
			return false;
		}
		((AttachmentTarget) mob).setAttached(TYPE, new SlayerState(state.missionId(), false, true, List.copyOf(spawnedMiniIds)));
		return true;
	}
}
