package com.stella.spells;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.animal.equine.SkeletonHorse;
import net.minecraft.world.entity.monster.skeleton.Skeleton;
import net.minecraft.world.item.ItemStack;

/** One saved gear, pack and growth snapshot per owner, held on the Overworld across deaths and dimensions. */final class SummonInventoryStore {
	private record Kit(UUID owner, List<ItemStack> gear, List<ItemStack> pack, String name, SummonSkeleton.Growth growth,
		List<ItemStack> horse) {
		private static final Codec<Kit> CODEC = RecordCodecBuilder.create(instance -> instance.group(
			UUIDUtil.CODEC.fieldOf("owner").forGetter(Kit::owner),
			ItemStack.OPTIONAL_CODEC.listOf().fieldOf("gear").forGetter(Kit::gear),
			ItemStack.OPTIONAL_CODEC.listOf().fieldOf("pack").forGetter(Kit::pack),
			Codec.STRING.optionalFieldOf("name", "").forGetter(Kit::name),
			SummonSkeleton.Growth.CODEC.optionalFieldOf("growth", SummonSkeleton.FRESH).forGetter(Kit::growth),
			// The awakened servant's mount: its armor in the first slot, then its own pack.
			ItemStack.OPTIONAL_CODEC.listOf().optionalFieldOf("horse", List.of()).forGetter(Kit::horse)
		).apply(instance, Kit::new));
	}

	static final AttachmentType<List<Kit>> TYPE = AttachmentRegistry.createPersistent(
		Identifier.fromNamespaceAndPath(Spellbooks.MOD_ID, "summon_inventory"), Kit.CODEC.listOf()
	);

	private SummonInventoryStore() {
	}

	static void register() {
		Spellbooks.LOGGER.debug("Registered summon inventory attachment {}", TYPE.identifier());
	}

	static void save(final Skeleton skeleton) {
		// Inventory persistence for summoned skeletons has been disabled.
	}

	/** Saves the mount on its own, for the paths that part with the horse before the servant. */
	static void saveHorse(final SkeletonHorse mount) {
		// Inventory persistence for summoned skeletons has been disabled.
	}

	/** Puts a saved mount's armor and pack back on the horse an awakened servant arrived with. */
	static void restoreHorse(final SkeletonHorse mount) {
		// Inventory persistence for summoned skeletons has been disabled.
	}

	static boolean restore(final Skeleton skeleton) {
		return false;
	}
}
