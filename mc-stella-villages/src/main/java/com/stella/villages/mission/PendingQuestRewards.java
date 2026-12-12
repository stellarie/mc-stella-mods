package com.stella.villages.mission;

import com.mojang.serialization.Codec;
import com.stella.villages.McStellaVillages;
import com.stella.villages.data.VillageProgression;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/**
 * Kill and guard rewards that wait for an owner who was offline at the last kill. Each entry keeps the mob type,
 * elite status, threat level, and village context (village id, rank, specialty) plus a unique claim id so deferred
 * delivery pays the exact tier/specialty earned and prevents duplicate claims.
 */
public final class PendingQuestRewards extends SavedData {
	/** One reward owed: the quest mob that fell, whether it was a guard quest, and its village context. */
	public record Entry(
		UUID claimId,
		Identifier type,
		boolean elite,
		int threat,
		boolean guard,
		Optional<UUID> villageId,
		VillageProgression.Rank rank,
		Optional<VillageProgression.Specialty> specialty
	) {
		public Entry {
			claimId = claimId == null ? UUID.randomUUID() : claimId;
			type = type == null ? Identifier.parse("minecraft:zombie") : type;
			threat = Math.max(0, threat);
			villageId = villageId == null ? Optional.empty() : villageId;
			rank = rank == null ? VillageProgression.Rank.OUTPOST : rank;
			specialty = specialty == null ? Optional.empty() : specialty;
		}

		/** Legacy constructor for callers without village context. */
		public Entry(final Identifier type, final boolean elite, final int threat, final boolean guard) {
			this(UUID.randomUUID(), type, elite, threat, guard, Optional.empty(), VillageProgression.Rank.OUTPOST, Optional.empty());
		}
	}

	private static final String OWNERS_TAG = "owners";
	private static final String CLAIMED_IDS_TAG = "claimed_ids";
	public static final Codec<PendingQuestRewards> CODEC = CompoundTag.CODEC.xmap(PendingQuestRewards::load, PendingQuestRewards::save);
	private static final SavedDataType<PendingQuestRewards> TYPE = new SavedDataType<>(
		Identifier.fromNamespaceAndPath(McStellaVillages.MOD_ID, "pending_quest_rewards"),
		PendingQuestRewards::new,
		CODEC,
		DataFixTypes.LEVEL
	);

	private final Map<UUID, List<Entry>> owed = new LinkedHashMap<>();
	private final Set<UUID> claimedIds = new LinkedHashSet<>();

	public static PendingQuestRewards get(final ServerLevel level) {
		return level.getServer().overworld().getDataStorage().computeIfAbsent(TYPE);
	}

	/** Queues a deferred reward if its claim id has not already been queued or claimed. */
	public boolean add(final UUID owner, final Entry entry) {
		if (owner == null || entry == null || this.claimedIds.contains(entry.claimId())) {
			return false;
		}
		for (List<Entry> entries : this.owed.values()) {
			for (Entry existing : entries) {
				if (existing.claimId().equals(entry.claimId())) {
					return false;
				}
			}
		}
		this.owed.computeIfAbsent(owner, key -> new ArrayList<>()).add(entry);
		setDirty();
		return true;
	}

	/** Takes every unclaimed reward waiting for the owner and marks their claim ids as claimed. */
	public List<Entry> take(final UUID owner) {
		List<Entry> entries = this.owed.remove(owner);
		if (entries == null || entries.isEmpty()) {
			return List.of();
		}
		List<Entry> deliverable = new ArrayList<>(entries.size());
		for (Entry entry : entries) {
			if (this.claimedIds.add(entry.claimId())) {
				deliverable.add(entry);
			}
		}
		setDirty();
		return deliverable;
	}

	public boolean isClaimed(final UUID claimId) {
		return claimId != null && this.claimedIds.contains(claimId);
	}

	public int count(final UUID owner) {
		return this.owed.getOrDefault(owner, List.of()).size();
	}

	private CompoundTag save() {
		CompoundTag root = new CompoundTag();
		ListTag owners = new ListTag();
		this.owed.forEach((owner, entries) -> {
			CompoundTag ownerTag = new CompoundTag();
			ownerTag.putString("owner", owner.toString());
			ListTag list = new ListTag();
			for (Entry entry : entries) {
				CompoundTag tag = new CompoundTag();
				tag.putString("claim_id", entry.claimId().toString());
				tag.putString("type", entry.type().toString());
				tag.putBoolean("elite", entry.elite());
				tag.putInt("threat", entry.threat());
				tag.putBoolean("guard", entry.guard());
				entry.villageId().ifPresent(id -> tag.putString("village_id", id.toString()));
				tag.putString("rank", entry.rank().name());
				entry.specialty().ifPresent(spec -> tag.putString("specialty", spec.key()));
				list.add(tag);
			}
			ownerTag.put("entries", list);
			owners.add(ownerTag);
		});
		root.put(OWNERS_TAG, owners);
		ListTag claimed = new ListTag();
		for (UUID id : this.claimedIds) {
			claimed.add(StringTag.valueOf(id.toString()));
		}
		root.put(CLAIMED_IDS_TAG, claimed);
		return root;
	}

	private static PendingQuestRewards load(final CompoundTag root) {
		PendingQuestRewards data = new PendingQuestRewards();
		for (Tag value : root.getListOrEmpty(CLAIMED_IDS_TAG)) {
			value.asString().ifPresent(raw -> {
				try {
					data.claimedIds.add(UUID.fromString(raw));
				} catch (IllegalArgumentException error) {
					McStellaVillages.LOGGER.warn("[BEHAVIOR] mod={} event=saved_claimed_id_skipped detail={}", McStellaVillages.MOD_ID, error.toString());
				}
			});
		}
		for (Tag value : root.getListOrEmpty(OWNERS_TAG)) {
			if (!(value instanceof CompoundTag ownerTag)) {
				continue;
			}
			try {
				UUID owner = UUID.fromString(ownerTag.getStringOr("owner", ""));
				for (Tag item : ownerTag.getListOrEmpty("entries")) {
					if (item instanceof CompoundTag tag) {
						UUID claimId = parseOptionalUuid(tag.getStringOr("claim_id", "")).orElseGet(UUID::randomUUID);
						Optional<UUID> villageId = parseOptionalUuid(tag.getStringOr("village_id", ""));
						VillageProgression.Rank rank = parseRank(tag.getStringOr("rank", ""));
						Optional<VillageProgression.Specialty> specialty = VillageProgression.Specialty.fromKey(tag.getStringOr("specialty", ""));
						data.owed.computeIfAbsent(owner, key -> new ArrayList<>()).add(new Entry(
							claimId,
							Identifier.parse(tag.getStringOr("type", "minecraft:zombie")),
							tag.getBooleanOr("elite", false),
							tag.getIntOr("threat", 0),
							tag.getBooleanOr("guard", false),
							villageId,
							rank,
							specialty
						));
					}
				}
			} catch (IllegalArgumentException error) {
				McStellaVillages.LOGGER.warn("[BEHAVIOR] mod={} event=saved_reward_skipped detail={}", McStellaVillages.MOD_ID, error.toString());
			}
		}
		return data;
	}

	private static Optional<UUID> parseOptionalUuid(final String raw) {
		if (raw == null || raw.isBlank()) {
			return Optional.empty();
		}
		try {
			return Optional.of(UUID.fromString(raw));
		} catch (IllegalArgumentException error) {
			return Optional.empty();
		}
	}

	private static VillageProgression.Rank parseRank(final String raw) {
		if (raw == null || raw.isBlank()) {
			return VillageProgression.Rank.OUTPOST;
		}
		try {
			return VillageProgression.Rank.valueOf(raw);
		} catch (IllegalArgumentException error) {
			return VillageProgression.Rank.OUTPOST;
		}
	}
}
