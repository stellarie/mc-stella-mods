package com.stella.villages.economy;

import com.mojang.serialization.Codec;
import com.stella.villages.McStellaVillages;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/**
 * Persistent state and 18 quest templates for the Village Quest Board across three types:
 * Bounty Hunt (slay a tough named mob spawned nearby), Cull Contract (slay N mobs),
 * and Supply Order (deliver N items/crops).
 */
public final class VillageQuestBoard extends SavedData {
	public enum QuestType {
		BOUNTY_HUNT,
		CULL_CONTRACT,
		SUPPLY_ORDER
	}

	public record QuestTemplate(
		String id,
		QuestType type,
		String title,
		String description,
		String targetName,
		EntityType<? extends Mob> mobType,
		Item supplyItem,
		int targetCount,
		double bountyHealth,
		double bountyDamage,
		int rewardEmeralds,
		Item icon
	) {
	}

	public static final class ActiveQuest {
		private final String templateId;
		private int progress;
		private String bountyTag;

		public ActiveQuest(final String templateId, final int progress, final String bountyTag) {
			this.templateId = templateId;
			this.progress = progress;
			this.bountyTag = bountyTag == null ? "" : bountyTag;
		}

		public String templateId() {
			return this.templateId;
		}

		public int progress() {
			return this.progress;
		}

		public String bountyTag() {
			return this.bountyTag;
		}
	}

	public static final int MAX_ACTIVE_QUESTS = 3;
	public static final int BOARD_SLOTS = 6;
	private static final String BOUNTY_TAG_PREFIX = "stella_quest_bounty:";

	public static final List<QuestTemplate> TEMPLATES = List.of(
		// 6 Bounty Hunt templates
		new QuestTemplate("bounty_grimjaw", QuestType.BOUNTY_HUNT, "Bounty: Grimjaw the Rotten",
			"A hulking iron-skinned zombie prowls nearby.", "Grimjaw the Rotten",
			EntityTypes.ZOMBIE, null, 1, 60.0, 7.0, 28, Items.ZOMBIE_HEAD),
		new QuestTemplate("bounty_bonecaller", QuestType.BOUNTY_HUNT, "Bounty: Bonecaller Vex",
			"A sharpshooting skeleton commander stalks the outskirts.", "Bonecaller Vex",
			EntityTypes.SKELETON, null, 1, 55.0, 6.5, 30, Items.SKELETON_SKULL),
		new QuestTemplate("bounty_arachna", QuestType.BOUNTY_HUNT, "Bounty: Widowqueen Arachna",
			"An oversized broodmother ambushes travelers.", "Widowqueen Arachna",
			EntityTypes.SPIDER, null, 1, 52.0, 7.0, 26, Items.SPIDER_EYE),
		new QuestTemplate("bounty_ashen_raider", QuestType.BOUNTY_HUNT, "Bounty: Ashen Marauder",
			"A rogue pillager captain scouts the village roads.", "Ashen Marauder",
			EntityTypes.PILLAGER, null, 1, 68.0, 8.0, 36, Items.CROSSBOW),
		new QuestTemplate("bounty_dreadhorn", QuestType.BOUNTY_HUNT, "Bounty: Dreadhorn Brute",
			"A ruthless vindicator enforcer threatens the parish.", "Dreadhorn Brute",
			EntityTypes.VINDICATOR, null, 1, 80.0, 10.0, 48, Items.IRON_AXE),
		new QuestTemplate("bounty_cinderblade", QuestType.BOUNTY_HUNT, "Bounty: Cinderblade Wraith",
			"A dark wither-knight wandered from the depths.", "Cinderblade Wraith",
			EntityTypes.WITHER_SKELETON, null, 1, 95.0, 11.0, 64, Items.NETHERITE_SWORD),

		// 6 Cull Contract templates
		new QuestTemplate("cull_zombies", QuestType.CULL_CONTRACT, "Cull: Nightfall Cleanup",
			"Thin out the shambling dead near the village.", "Zombies",
			EntityTypes.ZOMBIE, null, 6, 0.0, 0.0, 12, Items.ROTTEN_FLESH),
		new QuestTemplate("cull_skeletons", QuestType.CULL_CONTRACT, "Cull: Arrow-Rain Purge",
			"Clear out bone archers patrolling the dark.", "Skeletons",
			EntityTypes.SKELETON, null, 6, 0.0, 0.0, 14, Items.BONE),
		new QuestTemplate("cull_spiders", QuestType.CULL_CONTRACT, "Cull: Web-Clearer",
			"Drive back the spiders nesting along the hedges.", "Spiders",
			EntityTypes.SPIDER, null, 5, 0.0, 0.0, 12, Items.STRING),
		new QuestTemplate("cull_creepers", QuestType.CULL_CONTRACT, "Cull: Fuse-Snuffer",
			"Eliminate creeping powder-fiends before they blast walls.", "Creepers",
			EntityTypes.CREEPER, null, 4, 0.0, 0.0, 20, Items.GUNPOWDER),
		new QuestTemplate("cull_witches", QuestType.CULL_CONTRACT, "Cull: Brew-Breaker",
			"Stop rogue witches poisoning the village wells.", "Witches",
			EntityTypes.WITCH, null, 2, 0.0, 0.0, 26, Items.GLASS_BOTTLE),
		new QuestTemplate("cull_endermen", QuestType.CULL_CONTRACT, "Cull: Void-Stalker Sweep",
			"Banish endermen stealing blocks from the square.", "Endermen",
			EntityTypes.ENDERMAN, null, 3, 0.0, 0.0, 32, Items.ENDER_PEARL),

		// 6 Supply Order templates
		new QuestTemplate("supply_wheat", QuestType.SUPPLY_ORDER, "Supply: Bakery Rush",
			"The village ovens need fresh grain immediately.", "Wheat",
			null, Items.WHEAT, 32, 0.0, 0.0, 14, Items.WHEAT),
		new QuestTemplate("supply_carrots", QuestType.SUPPLY_ORDER, "Supply: Root Cellar",
			"Stock the winter cellar with crisp carrots.", "Carrots",
			null, Items.CARROT, 32, 0.0, 0.0, 14, Items.CARROT),
		new QuestTemplate("supply_potatoes", QuestType.SUPPLY_ORDER, "Supply: Spud Surplus",
			"Fill the stew-house larder with potatoes.", "Potatoes",
			null, Items.POTATO, 32, 0.0, 0.0, 14, Items.POTATO),
		new QuestTemplate("supply_pumpkins", QuestType.SUPPLY_ORDER, "Supply: Lantern Harvest",
			"Carvers need sturdy pumpkins for street lanterns.", "Pumpkins",
			null, Items.PUMPKIN, 16, 0.0, 0.0, 22, Items.PUMPKIN),
		new QuestTemplate("supply_sugar_cane", QuestType.SUPPLY_ORDER, "Supply: Scribe Paper",
			"Village clerks are out of reed paper.", "Sugar Cane",
			null, Items.SUGAR_CANE, 24, 0.0, 0.0, 16, Items.SUGAR_CANE),
		new QuestTemplate("supply_nether_wart", QuestType.SUPPLY_ORDER, "Supply: Alchemist Stock",
			"The apothecary pays top coin for nether wart.", "Nether Wart",
			null, Items.NETHER_WART, 16, 0.0, 0.0, 34, Items.NETHER_WART)
	);

	private static final Map<String, QuestTemplate> BY_ID = new LinkedHashMap<>();

	static {
		for (QuestTemplate t : TEMPLATES) {
			BY_ID.put(t.id(), t);
		}
	}

	public static final Codec<VillageQuestBoard> CODEC = CompoundTag.CODEC.xmap(
		VillageQuestBoard::load,
		VillageQuestBoard::save
	);

	private static final SavedDataType<VillageQuestBoard> TYPE = new SavedDataType<>(
		VillageEconomy.id("village_quest_board"),
		VillageQuestBoard::createDefault,
		CODEC,
		DataFixTypes.LEVEL
	);

	private final List<String> boardOffers = new ArrayList<>();
	private final Map<UUID, List<ActiveQuest>> activeByPlayer = new LinkedHashMap<>();

	public static VillageQuestBoard get(final ServerLevel level) {
		return level.getServer().overworld().getDataStorage().computeIfAbsent(TYPE);
	}

	public static QuestTemplate templateById(final String id) {
		return BY_ID.get(id);
	}

	private static VillageQuestBoard createDefault() {
		VillageQuestBoard board = new VillageQuestBoard();
		board.rerollBoard(System.nanoTime());
		return board;
	}

	public List<QuestTemplate> currentOffers() {
		if (this.boardOffers.isEmpty()) {
			rerollBoard(System.nanoTime());
		}
		List<QuestTemplate> list = new ArrayList<>();
		for (String id : this.boardOffers) {
			QuestTemplate t = BY_ID.get(id);
			if (t != null) {
				list.add(t);
			}
		}
		return list;
	}

	public void rerollBoard(final long seed) {
		List<QuestTemplate> pool = new ArrayList<>(TEMPLATES);
		Collections.shuffle(pool, new Random(seed));
		this.boardOffers.clear();
		for (int i = 0; i < Math.min(BOARD_SLOTS, pool.size()); i++) {
			this.boardOffers.add(pool.get(i).id());
		}
		setDirty();
	}

	public List<ActiveQuest> activeQuests(final UUID playerId) {
		return this.activeByPlayer.computeIfAbsent(playerId, k -> new ArrayList<>());
	}

	public void acceptQuest(final ServerPlayer player, final ServerLevel level, final QuestTemplate template) {
		if (template == null) {
			return;
		}
		List<ActiveQuest> list = activeQuests(player.getUUID());
		for (ActiveQuest q : list) {
			if (q.templateId().equals(template.id())) {
				if (template.type() == QuestType.SUPPLY_ORDER) {
					tryTurnInSupply(player, level, q, template);
				} else {
					player.sendSystemMessage(Component.literal("[Quest] You already have '" + template.title() + "' active."));
				}
				return;
			}
		}
		if (list.size() >= MAX_ACTIVE_QUESTS) {
			player.sendSystemMessage(Component.literal("[Quest] You already have " + MAX_ACTIVE_QUESTS + " active quests. Finish or shift-click to abandon one."));
			return;
		}
		if (template.type() == QuestType.SUPPLY_ORDER) {
			ActiveQuest q = new ActiveQuest(template.id(), 0, "");
			list.add(q);
			setDirty();
			if (!tryTurnInSupply(player, level, q, template)) {
				player.sendSystemMessage(Component.literal(
					"[Quest] Accepted '" + template.title() + "'. Bring " + template.targetCount()
						+ " " + template.targetName() + " back to the Quest Board!"
				));
			}
			return;
		}
		if (template.type() == QuestType.BOUNTY_HUNT) {
			String tag = BOUNTY_TAG_PREFIX + UUID.randomUUID();
			BlockPos spawnPos = spawnBountyMob(level, player, template, tag);
			if (spawnPos == null) {
				player.sendSystemMessage(Component.literal("[Quest] Could not spawn bounty target nearby."));
				return;
			}
			list.add(new ActiveQuest(template.id(), 0, tag));
			setDirty();
			player.sendSystemMessage(Component.literal(
				"[Quest] Bounty accepted! '" + template.targetName() + "' spotted near ("
					+ spawnPos.getX() + ", " + spawnPos.getY() + ", " + spawnPos.getZ() + "). Reward: "
					+ template.rewardEmeralds() + " Emeralds."
			));
			return;
		}
		list.add(new ActiveQuest(template.id(), 0, ""));
		setDirty();
		player.sendSystemMessage(Component.literal(
			"[Quest] Accepted '" + template.title() + "': slay " + template.targetCount()
				+ " " + template.targetName() + " for " + template.rewardEmeralds() + " Emeralds."
		));
	}

	public boolean tryTurnInSupply(final ServerPlayer player, final ServerLevel level, final ActiveQuest quest, final QuestTemplate template) {
		if (template == null || template.type() != QuestType.SUPPLY_ORDER || template.supplyItem() == null) {
			return false;
		}
		int needed = template.targetCount();
		int have = 0;
		for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
			ItemStack s = player.getInventory().getItem(i);
			if (!s.isEmpty() && s.is(template.supplyItem())) {
				have += s.getCount();
			}
		}
		if (have < needed) {
			player.sendSystemMessage(Component.literal(
				"[Quest] Need " + needed + " " + template.targetName() + " (you have " + have + ")."
			));
			return false;
		}
		int remaining = needed;
		for (int i = 0; i < player.getInventory().getContainerSize() && remaining > 0; i++) {
			ItemStack s = player.getInventory().getItem(i);
			if (!s.isEmpty() && s.is(template.supplyItem())) {
				int pull = Math.min(s.getCount(), remaining);
				s.shrink(pull);
				remaining -= pull;
			}
		}
		player.getInventory().setChanged();
		completeQuest(player, level, quest, template);
		return true;
	}

	public void abandonQuest(final ServerPlayer player, final int index) {
		List<ActiveQuest> list = activeQuests(player.getUUID());
		if (index < 0 || index >= list.size()) {
			return;
		}
		ActiveQuest removed = list.remove(index);
		setDirty();
		QuestTemplate t = templateById(removed.templateId());
		String name = t != null ? t.title() : removed.templateId();
		player.sendSystemMessage(Component.literal("[Quest] Abandoned '" + name + "'."));
	}

	private void completeQuest(final ServerPlayer player, final ServerLevel level, final ActiveQuest quest, final QuestTemplate template) {
		activeQuests(player.getUUID()).remove(quest);
		setDirty();
		long balance = EmeraldBankData.get(level).deposit(player.getUUID(), template.rewardEmeralds());
		player.sendSystemMessage(Component.literal(
			"[Quest] Completed '" + template.title() + "'! +" + template.rewardEmeralds()
				+ " Emeralds deposited to your Bank (Balance: " + balance + ")."
		));
	}

	private static BlockPos spawnBountyMob(final ServerLevel level, final ServerPlayer player, final QuestTemplate template, final String bountyTag) {
		if (template.mobType() == null) {
			return null;
		}
		double angle = level.getRandom().nextDouble() * Math.PI * 2.0;
		double dist = 18.0 + level.getRandom().nextDouble() * 6.0;
		int x = (int) Math.round(player.getX() + Math.cos(angle) * dist);
		int z = (int) Math.round(player.getZ() + Math.sin(angle) * dist);
		int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) + 1;
		BlockPos pos = new BlockPos(x, y, z);

		Mob mob = template.mobType().create(level, EntitySpawnReason.EVENT);
		if (mob == null) {
			return null;
		}
		mob.setPos(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
		mob.addTag(McStellaVillages.NO_SPAWN_ROLL_TAG);
		mob.addTag(bountyTag);
		mob.setCustomName(Component.literal("[Bounty] " + template.targetName()));
		mob.setCustomNameVisible(true);
		mob.setPersistenceRequired();

		AttributeInstance health = mob.getAttribute(Attributes.MAX_HEALTH);
		if (health != null && template.bountyHealth() > 0.0) {
			health.setBaseValue(template.bountyHealth());
			mob.setHealth((float) template.bountyHealth());
		}
		AttributeInstance dmg = mob.getAttribute(Attributes.ATTACK_DAMAGE);
		if (dmg != null && template.bountyDamage() > 0.0) {
			dmg.setBaseValue(template.bountyDamage());
		}
		mob.needsSync = true;
		level.addFreshEntity(mob);
		return pos;
	}

	public static void onEntityDeath(final LivingEntity entity, final DamageSource source) {
		if (!(entity.level() instanceof ServerLevel level)) {
			return;
		}
		Entity killer = source.getEntity();
		if (!(killer instanceof ServerPlayer player)) {
			return;
		}
		VillageQuestBoard board = get(level);
		List<ActiveQuest> list = new ArrayList<>(board.activeQuests(player.getUUID()));
		for (ActiveQuest quest : list) {
			QuestTemplate template = templateById(quest.templateId());
			if (template == null) {
				continue;
			}
			if (template.type() == QuestType.BOUNTY_HUNT && !quest.bountyTag().isEmpty()) {
				if (entity.entityTags().contains(quest.bountyTag())) {
					board.completeQuest(player, level, quest, template);
				}
			} else if (template.type() == QuestType.CULL_CONTRACT && template.mobType() != null) {
				if (entity.getType() == template.mobType()) {
					quest.progress++;
					board.setDirty();
					if (quest.progress >= template.targetCount()) {
						board.completeQuest(player, level, quest, template);
					} else {
						player.sendSystemMessage(Component.literal(
							"[Quest] " + template.title() + ": " + quest.progress + "/" + template.targetCount()
						));
					}
				}
			}
		}
	}

	private CompoundTag save() {
		CompoundTag root = new CompoundTag();
		ListTag offers = new ListTag();
		for (String id : this.boardOffers) {
			CompoundTag t = new CompoundTag();
			t.putString("id", id);
			offers.add(t);
		}
		root.put("offers", offers);

		ListTag players = new ListTag();
		for (Map.Entry<UUID, List<ActiveQuest>> e : this.activeByPlayer.entrySet()) {
			if (e.getValue().isEmpty()) {
				continue;
			}
			CompoundTag pTag = new CompoundTag();
			pTag.putString("uuid", e.getKey().toString());
			ListTag qList = new ListTag();
			for (ActiveQuest q : e.getValue()) {
				CompoundTag qTag = new CompoundTag();
				qTag.putString("id", q.templateId());
				qTag.putInt("progress", q.progress());
				qTag.putString("bounty_tag", q.bountyTag());
				qList.add(qTag);
			}
			pTag.put("quests", qList);
			players.add(pTag);
		}
		root.put("active", players);
		return root;
	}

	private static VillageQuestBoard load(final CompoundTag root) {
		VillageQuestBoard board = new VillageQuestBoard();
		ListTag offers = root.getListOrEmpty("offers");
		for (Tag raw : offers) {
			if (raw instanceof CompoundTag t) {
				String id = t.getStringOr("id", "");
				if (BY_ID.containsKey(id)) {
					board.boardOffers.add(id);
				}
			}
		}
		if (board.boardOffers.isEmpty()) {
			board.rerollBoard(System.nanoTime());
		}

		ListTag players = root.getListOrEmpty("active");
		for (Tag raw : players) {
			if (raw instanceof CompoundTag pTag) {
				String uuidStr = pTag.getStringOr("uuid", "");
				if (uuidStr.isEmpty()) {
					continue;
				}
				try {
					UUID uuid = UUID.fromString(uuidStr);
					List<ActiveQuest> list = new ArrayList<>();
					for (Tag rawQ : pTag.getListOrEmpty("quests")) {
						if (rawQ instanceof CompoundTag qTag) {
							String id = qTag.getStringOr("id", "");
							int progress = Math.max(0, qTag.getIntOr("progress", 0));
							String bTag = qTag.getStringOr("bounty_tag", "");
							if (BY_ID.containsKey(id)) {
								list.add(new ActiveQuest(id, progress, bTag));
							}
						}
					}
					if (!list.isEmpty()) {
						board.activeByPlayer.put(uuid, list);
					}
				} catch (IllegalArgumentException ignored) {
				}
			}
		}
		return board;
	}
}
