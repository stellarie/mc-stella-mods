package com.stella.villages.charter;

import com.stella.villages.McStellaVillages;
import com.stella.villages.charter.CharterRegistry.CharterRecord;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.jspecify.annotations.Nullable;

/**
 * Persistent Charter Units: Guard, Mage, Farmer, Miner, Lumberjack, and Scribe.
 * Every unit is tagged with mc-stella-villages.charter_unit and marked setPersistenceRequired() so it never despawns.
 */
public final class CharterRecruits {
	public static final String CHARTER_UNIT_TAG = "mc-stella-villages.charter_unit";
	public static final String CHARTER_PREFIX = "charter:";
	public static final String ROLE_PREFIX = "charter_role:";

	public enum Role {
		GUARD("guard", "Town Guard", 200, 1, Items.IRON_HELMET, Items.IRON_SWORD, null),
		MAGE("mage", "Town Mage", 400, 3, Items.GOLDEN_HELMET, Items.BLAZE_ROD, null),
		FARMER("farmer", "Town Farmer", 150, 1, Items.LEATHER_HELMET, Items.IRON_HOE, Items.WHEAT),
		MINER("miner", "Town Miner", 250, 2, Items.CHAINMAIL_HELMET, Items.IRON_PICKAXE, Items.RAW_IRON),
		LUMBERJACK("lumberjack", "Town Lumberjack", 150, 1, Items.LEATHER_HELMET, Items.IRON_AXE, Items.OAK_LOG),
		SCRIBE("scribe", "Town Scribe", 350, 2, Items.GOLDEN_HELMET, Items.BOOK, Items.PAPER);

		private final String id;
		private final String displayName;
		private final int price;
		private final int minLevel;
		private final Item helmet;
		private final Item mainHand;
		private final @Nullable Item producedItem;

		Role(
			final String id,
			final String displayName,
			final int price,
			final int minLevel,
			final Item helmet,
			final Item mainHand,
			final @Nullable Item producedItem
		) {
			this.id = id;
			this.displayName = displayName;
			this.price = price;
			this.minLevel = minLevel;
			this.helmet = helmet;
			this.mainHand = mainHand;
			this.producedItem = producedItem;
		}

		public String id() {
			return this.id;
		}

		public String displayName() {
			return this.displayName;
		}

		public int price() {
			return this.price;
		}

		public int minLevel() {
			return this.minLevel;
		}

		public Item helmet() {
			return this.helmet;
		}

		public Item mainHand() {
			return this.mainHand;
		}

		public @Nullable Item producedItem() {
			return this.producedItem;
		}

		public boolean isWorker() {
			return this.producedItem != null;
		}

		public static Optional<Role> fromId(final String id) {
			for (Role role : values()) {
				if (role.id.equals(id)) {
					return Optional.of(role);
				}
			}
			return Optional.empty();
		}
	}

	private CharterRecruits() {
	}

	public static @Nullable Villager spawnRecruit(
		final ServerLevel level,
		final CharterRecord charter,
		final Role role,
		final BlockPos spawnPos
	) {
		Villager unit = EntityTypes.VILLAGER.create(level, EntitySpawnReason.TRIGGERED);
		if (unit == null) {
			return null;
		}
		unit.snapTo(spawnPos.getX() + 0.5, spawnPos.getY() + 0.1, spawnPos.getZ() + 0.5, level.getRandom().nextFloat() * 360.0F, 0.0F);
		unit.setPersistenceRequired();
		unit.setCustomName(Component.literal(role.displayName()));
		unit.setCustomNameVisible(true);
		unit.addTag(CHARTER_UNIT_TAG);
		unit.addTag(CHARTER_PREFIX + charter.id());
		unit.addTag(ROLE_PREFIX + role.id());
		unit.addTag(McStellaVillages.NO_SPAWN_ROLL_TAG);

		unit.setItemSlot(EquipmentSlot.HEAD, new ItemStack(role.helmet()));
		unit.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(role.mainHand()));
		unit.setDropChance(EquipmentSlot.HEAD, 0.0F);
		unit.setDropChance(EquipmentSlot.MAINHAND, 0.0F);

		if (!level.addFreshEntity(unit)) {
			return null;
		}
		CharterRegistry.get(level).addRecruit(charter.id(), unit.getUUID());
		McStellaVillages.LOGGER.info(
			"[BEHAVIOR] mod={} event=charter_recruit_spawned charter={} role={} entity={}",
			McStellaVillages.MOD_ID, charter.id(), role.id(), unit.getUUID()
		);
		return unit;
	}

	public static void tickWorkers(final MinecraftServer server, final CharterRegistry registry) {
		for (CharterRecord charter : registry.all()) {
			if (charter.recruitIds().isEmpty()) {
				continue;
			}
			ServerLevel level = server.getLevel(charter.dimension());
			if (level == null || !level.isLoaded(charter.anchor())) {
				continue;
			}
			Container storehouse = findNearestStorehouse(level, charter.anchor(), 16);
			if (storehouse == null) {
				continue;
			}
			for (UUID recruitId : List.copyOf(charter.recruitIds())) {
				Entity entity = level.getEntity(recruitId);
				if (entity == null || !entity.isAlive()) {
					continue;
				}
				Role role = roleOf(entity).orElse(null);
				if (role == null || !role.isWorker() || role.producedItem() == null) {
					continue;
				}
				int amount = Math.max(1, charter.level());
				depositItem(storehouse, new ItemStack(role.producedItem(), amount));
			}
		}
	}

	public static Optional<Role> roleOf(final Entity entity) {
		for (String tag : entity.entityTags()) {
			if (tag.startsWith(ROLE_PREFIX)) {
				return Role.fromId(tag.substring(ROLE_PREFIX.length()));
			}
		}
		return Optional.empty();
	}

	private static @Nullable Container findNearestStorehouse(
		final ServerLevel level,
		final BlockPos center,
		final int range
	) {
		BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
		for (int dy = -2; dy <= 3; dy++) {
			for (int dx = -range; dx <= range; dx++) {
				for (int dz = -range; dz <= range; dz++) {
					cursor.set(center.getX() + dx, center.getY() + dy, center.getZ() + dz);
					BlockEntity be = level.getBlockEntity(cursor);
					if (be instanceof Container container) {
						return container;
					}
				}
			}
		}
		return null;
	}

	private static void depositItem(final Container container, final ItemStack stack) {
		ItemStack remaining = stack.copy();
		for (int i = 0; i < container.getContainerSize() && !remaining.isEmpty(); i++) {
			ItemStack slot = container.getItem(i);
			if (slot.isEmpty()) {
				container.setItem(i, remaining.copy());
				container.setChanged();
				return;
			}
			if (ItemStack.isSameItemSameComponents(slot, remaining) && slot.getCount() < slot.getMaxStackSize()) {
				int transfer = Math.min(remaining.getCount(), slot.getMaxStackSize() - slot.getCount());
				slot.grow(transfer);
				remaining.shrink(transfer);
				container.setChanged();
			}
		}
	}
}
