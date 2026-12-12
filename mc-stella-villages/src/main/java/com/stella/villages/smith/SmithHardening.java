package com.stella.villages.smith;

import com.stella.villages.McStellaVillages;
import com.stella.villages.data.VillageProgression;
import com.stella.villages.data.VillageWorldData;
import com.stella.villages.patrol.Purse;
import java.util.List;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.npc.villager.VillagerProfession;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.EntityHitResult;

/**
 * A village smith hardens weapons (+attack damage) and tempers armor (+armor):
 * sneak and use the smith while holding the item, and pay emeralds through {@link Purse}.
 * Master Forge villages grant a price discount and +1 max upgrade level.
 */
public final class SmithHardening {
	public static final int COST_EMERALDS = 12;
	public static final int ARMOR_COST_EMERALDS = 12;
	public static final int MASTER_FORGE_DISCOUNT = 3;
	public static final int MASTER_FORGE_BONUS_LEVEL = 1;
	public static final double DAMAGE_PER_LEVEL = 1.0;
	public static final double ARMOR_PER_LEVEL = 1.0;
	public static final int MAX_LEVEL = 5;
	public static final int ARMOR_MAX_LEVEL = 4;
	public static final Identifier MODIFIER_ID = Identifier.fromNamespaceAndPath(McStellaVillages.MOD_ID, "hardening");
	public static final Identifier TEMPERING_MODIFIER_ID = Identifier.fromNamespaceAndPath(McStellaVillages.MOD_ID, "tempering");
	private static final List<ResourceKey<VillagerProfession>> SMITHS = List.of(
		VillagerProfession.WEAPONSMITH, VillagerProfession.TOOLSMITH, VillagerProfession.ARMORER
	);

	private SmithHardening() {
	}

	public static void register() {
		UseEntityCallback.EVENT.register(SmithHardening::onUseEntity);
	}

	/** How many times the weapon stack was hardened, read from its own modifier. */
	public static int level(final ItemStack stack) {
		double[] amount = {0.0};
		modifiers(stack).modifiers().forEach(entry -> {
			if (entry.attribute().equals(Attributes.ATTACK_DAMAGE) && entry.modifier().id().equals(MODIFIER_ID)) {
				amount[0] = entry.modifier().amount();
			}
		});
		return (int) Math.round(amount[0] / DAMAGE_PER_LEVEL);
	}

	/** How many times the armor stack was tempered, read from its own modifier. */
	public static int temperingLevel(final ItemStack stack) {
		double[] amount = {0.0};
		modifiers(stack).modifiers().forEach(entry -> {
			if (entry.attribute().equals(Attributes.ARMOR) && entry.modifier().id().equals(TEMPERING_MODIFIER_ID)) {
				amount[0] = entry.modifier().amount();
			}
		});
		return (int) Math.round(amount[0] / ARMOR_PER_LEVEL);
	}

	/** Whether the smith belongs to a Master Forge village. */
	public static boolean isMasterForge(final ServerLevel level, final Villager smith) {
		return VillageWorldData.get(level)
			.findNearest(level.dimension(), smith.blockPosition())
			.map(village -> village.specialty() == VillageProgression.Specialty.MASTER_FORGE)
			.orElse(false);
	}

	/** Emerald cost for upgrading the given stack at this smith. */
	public static int costFor(final ServerLevel level, final Villager smith, final ItemStack stack) {
		int base = isArmor(stack) ? ARMOR_COST_EMERALDS : COST_EMERALDS;
		return isMasterForge(level, smith) ? Math.max(1, base - MASTER_FORGE_DISCOUNT) : base;
	}

	/** Maximum upgrade level for the given stack at this smith. */
	public static int maxLevelFor(final ServerLevel level, final Villager smith, final ItemStack stack) {
		int base = isArmor(stack) ? ARMOR_MAX_LEVEL : MAX_LEVEL;
		return isMasterForge(level, smith) ? base + MASTER_FORGE_BONUS_LEVEL : base;
	}

	/** Player-facing hint explaining interaction, item, price, and upgrade state. */
	public static Component hintFor(final ServerLevel level, final Villager smith, final ItemStack held) {
		boolean masterForge = isMasterForge(level, smith);
		String forgeTag = masterForge ? " [Master Forge]" : "";
		if (isWeapon(held)) {
			int current = level(held);
			int cap = maxLevelFor(level, smith, held);
			int cost = costFor(level, smith, held);
			String item = held.getHoverName().getString();
			if (current >= cap) {
				return Component.literal(item + " is at max Hardening (+" + current + "/" + cap + ")" + forgeTag);
			}
			return Component.literal(
				"Sneak-use smith with " + item + ": Hardening +" + current + " -> +" + (current + 1)
					+ "/" + cap + " attack damage (" + cost + " emeralds)" + forgeTag
			);
		}
		if (isArmor(held)) {
			int current = temperingLevel(held);
			int cap = maxLevelFor(level, smith, held);
			int cost = costFor(level, smith, held);
			String item = held.getHoverName().getString();
			if (current >= cap) {
				return Component.literal(item + " is at max Tempering (+" + current + "/" + cap + ")" + forgeTag);
			}
			return Component.literal(
				"Sneak-use smith with " + item + ": Tempering +" + current + " -> +" + (current + 1)
					+ "/" + cap + " armor (" + cost + " emeralds)" + forgeTag
			);
		}
		int weaponCost = masterForge ? Math.max(1, COST_EMERALDS - MASTER_FORGE_DISCOUNT) : COST_EMERALDS;
		int armorCost = masterForge ? Math.max(1, ARMOR_COST_EMERALDS - MASTER_FORGE_DISCOUNT) : ARMOR_COST_EMERALDS;
		return Component.literal(
			"Sneak-use smith holding a weapon (Hardening, " + weaponCost
				+ " emeralds) or armor (Tempering, " + armorCost + " emeralds)" + forgeTag
		);
	}

	private static InteractionResult onUseEntity(
		final Player player, final Level world, final InteractionHand hand, final Entity entity, final EntityHitResult hit
	) {
		if (!(player instanceof ServerPlayer customer) || !(world instanceof ServerLevel level) || hand != InteractionHand.MAIN_HAND
			|| !player.isShiftKeyDown() || player.isSpectator() || !(entity instanceof Villager smith) || smith.isBaby() || !isSmith(smith)) {
			return InteractionResult.PASS;
		}

		ItemStack held = player.getMainHandItem();
		boolean weapon = isWeapon(held);
		EquipmentSlotGroup armorSlot = weapon ? null : armorSlotGroup(held);
		if (!weapon && armorSlot == null) {
			customer.sendSystemMessage(hintFor(level, smith, held), true);
			return InteractionResult.PASS;
		}

		boolean masterForge = isMasterForge(level, smith);
		int current = weapon ? level(held) : temperingLevel(held);
		int cap = maxLevelFor(level, smith, held);
		int cost = costFor(level, smith, held);
		String kind = weapon ? "hardening" : "tempering";

		if (current >= cap) {
			customer.sendSystemMessage(hintFor(level, smith, held), true);
			log(customer, smith, held, kind, current, "capped");
			return InteractionResult.SUCCESS;
		}
		int available = Purse.count(customer);
		if (available < cost || !Purse.spend(customer, cost)) {
			customer.sendSystemMessage(
				Component.literal(hintFor(level, smith, held).getString() + " - have " + available), true
			);
			log(customer, smith, held, kind, current, "short_of_emeralds");
			return InteractionResult.SUCCESS;
		}

		int next = current + 1;
		if (weapon) {
			held.set(DataComponents.ATTRIBUTE_MODIFIERS, modifiers(held).withModifierAdded(
				Attributes.ATTACK_DAMAGE,
				new AttributeModifier(MODIFIER_ID, next * DAMAGE_PER_LEVEL, AttributeModifier.Operation.ADD_VALUE),
				EquipmentSlotGroup.MAINHAND
			));
		} else {
			held.set(DataComponents.ATTRIBUTE_MODIFIERS, modifiers(held).withModifierAdded(
				Attributes.ARMOR,
				new AttributeModifier(TEMPERING_MODIFIER_ID, next * ARMOR_PER_LEVEL, AttributeModifier.Operation.ADD_VALUE),
				armorSlot
			));
		}
		level.playSound(null, smith.blockPosition(), SoundEvents.ANVIL_USE, SoundSource.NEUTRAL, 0.8F, 1.0F);
		String forgeTag = masterForge ? " [Master Forge]" : "";
		String verb = weapon ? "Hardened " : "Tempered ";
		String stat = weapon ? " attack damage" : " armor";
		customer.sendSystemMessage(
			Component.literal(verb + held.getHoverName().getString() + ": +" + next + "/" + cap + stat + " (-" + cost + " emeralds)" + forgeTag),
			true
		);
		log(customer, smith, held, kind, next, weapon ? "hardened" : "tempered");
		return InteractionResult.SUCCESS;
	}

	private static boolean isSmith(final Villager villager) {
		return SMITHS.stream().anyMatch(villager.getVillagerData().profession()::is);
	}

	// A weapon is anything whose own attack damage the game adds to the hand holding it.
	private static boolean isWeapon(final ItemStack stack) {
		return !stack.isEmpty() && modifiers(stack).modifiers().stream().anyMatch(entry ->
			entry.attribute().equals(Attributes.ATTACK_DAMAGE) && entry.modifier().id().equals(Item.BASE_ATTACK_DAMAGE_ID)
		);
	}

	// Armor is anything with a base armor attribute modifier on an equipment slot.
	private static boolean isArmor(final ItemStack stack) {
		return armorSlotGroup(stack) != null;
	}

	private static EquipmentSlotGroup armorSlotGroup(final ItemStack stack) {
		if (stack.isEmpty()) {
			return null;
		}
		for (ItemAttributeModifiers.Entry entry : modifiers(stack).modifiers()) {
			if (entry.attribute().equals(Attributes.ARMOR) && !entry.modifier().id().equals(TEMPERING_MODIFIER_ID)) {
				return entry.slot();
			}
		}
		return null;
	}

	private static ItemAttributeModifiers modifiers(final ItemStack stack) {
		return stack.getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY);
	}

	private static void log(
		final ServerPlayer customer, final Villager smith, final ItemStack item,
		final String kind, final int level, final String outcome
	) {
		McStellaVillages.LOGGER.info(
			"[BEHAVIOR] mod={} event=smith_hardening kind={} outcome={} player={} smith={} item={} level={}",
			McStellaVillages.MOD_ID, kind, outcome, customer.getUUID(), smith.getUUID(), item.getItem(), level
		);
	}
}
