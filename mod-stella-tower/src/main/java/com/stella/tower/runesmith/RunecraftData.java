package com.stella.tower.runesmith;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.stella.tower.StellaTower;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.item.v1.ItemComponentTooltipProviderRegistry;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Unit;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.component.Tool;
import net.minecraft.world.item.equipment.Equippable;

/**
 * Persistent Runecraft grade and Tri-Realm Convergence stage stored on forged equipment.
 * Convergence stages: 0 = none, 1 = Converged, 2 = Awakened, 3 = Ascendant.
 */
public record RunecraftData(int gradeOrdinal, int convergenceStage) {
	public static final int STAGE_NONE = 0;
	public static final int STAGE_CONVERGED = 1;
	public static final int STAGE_AWAKENED = 2;
	public static final int STAGE_ASCENDANT = 3;

	public static final String REFINE_KEY = "stella_refine";
	public static final int ASCENSION_MIN_LEVEL = 10;
	public static final int ASCENSION_MAX_LEVEL = 20;
	public static final int[] ASCENSION_DUST_COST = {32, 48, 64, 80, 96, 128, 160, 192, 256, 320};
	public static final double[] ASCENSION_BASE_CHANCE = {0.55, 0.45, 0.35, 0.28, 0.20, 0.20, 0.20, 0.20, 0.12, 0.05};

	public static final Identifier ASCENSION_WEAPON_MOD_ID = StellaTower.id("ascension_weapon");
	public static final Identifier ASCENSION_ARMOR_MOD_ID = StellaTower.id("ascension_armor");
	private static final String SOVEREIGN_LORE = "[+20 SOVEREIGN MASTERY]";
	private static final String ASCENSION_LORE_PREFIX = "[+";

	public static final Codec<RunecraftData> CODEC = RecordCodecBuilder.create(instance -> instance.group(
		Codec.INT.fieldOf("grade").forGetter(RunecraftData::gradeOrdinal),
		Codec.INT.optionalFieldOf("convergence", STAGE_NONE).forGetter(RunecraftData::convergenceStage)
	).apply(instance, RunecraftData::new));

	public static final StreamCodec<RegistryFriendlyByteBuf, RunecraftData> STREAM_CODEC = StreamCodec.composite(
		ByteBufCodecs.VAR_INT, RunecraftData::gradeOrdinal,
		ByteBufCodecs.VAR_INT, RunecraftData::convergenceStage,
		RunecraftData::new
	);

	public static final DataComponentType<RunecraftData> TYPE = Registry.register(
		BuiltInRegistries.DATA_COMPONENT_TYPE,
		StellaTower.id("runecraft_data"),
		DataComponentType.<RunecraftData>builder()
			.persistent(CODEC)
			.networkSynchronized(STREAM_CODEC)
			.build()
	);

	public RunecraftGrade grade() {
		return RunecraftGrade.byOrdinal(this.gradeOrdinal);
	}

	public static String convergenceLabel(final int stage) {
		return switch (stage) {
			case STAGE_CONVERGED -> "Converged (I)";
			case STAGE_AWAKENED -> "Awakened (II)";
			case STAGE_ASCENDANT -> "Ascendant (III)";
			default -> "";
		};
	}

	public static void applyToStack(final ItemStack stack, final RunecraftGrade grade, final int convergenceStage) {
		int clampedStage = Math.max(STAGE_NONE, Math.min(convergenceStage, STAGE_ASCENDANT));
		stack.set(TYPE, new RunecraftData(grade.ordinal(), clampedStage));
		int targetDurability = RunesmithItems.isTriRealm(stack)
			? Math.max(12000, grade.durability())
			: grade.durability();
		stack.set(DataComponents.MAX_DAMAGE, targetDurability);
		int currentDamage = stack.getDamageValue();
		if (currentDamage >= targetDurability) {
			stack.setDamageValue(Math.max(0, targetDurability - 1));
		}
	}

	public static int getRefineLevel(final ItemStack stack) {
		CustomData custom = stack.get(DataComponents.CUSTOM_DATA);
		return custom == null ? 0 : custom.copyTag().getIntOr(REFINE_KEY, 0);
	}

	public static void setRefineLevel(final ItemStack stack, final int level) {
		int clamped = Math.max(0, Math.min(level, ASCENSION_MAX_LEVEL));
		CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.putInt(REFINE_KEY, clamped));
	}

	public static int ascensionDustCost(final int targetLevel) {
		if (targetLevel < 11 || targetLevel > ASCENSION_MAX_LEVEL) {
			return 0;
		}
		return ASCENSION_DUST_COST[targetLevel - 11];
	}

	public static double ascensionBaseChance(final int targetLevel) {
		if (targetLevel < 11 || targetLevel > ASCENSION_MAX_LEVEL) {
			return 0.0;
		}
		return ASCENSION_BASE_CHANCE[targetLevel - 11];
	}

	/**
	 * Applies +11..+20 Ascension scaling and +20 Sovereign Mastery (Unbreakable, +65% weapon,
	 * +40% armor, +50% tool speed, and [+20 SOVEREIGN MASTERY] ASCII lore).
	 */
	public static void applyAscension(final ItemStack stack, final int level) {
		int clamped = Math.max(0, Math.min(level, ASCENSION_MAX_LEVEL));
		setRefineLevel(stack, clamped);
		if (clamped <= ASCENSION_MIN_LEVEL) {
			return;
		}

		int steps = clamped - ASCENSION_MIN_LEVEL;
		boolean sovereign = clamped >= ASCENSION_MAX_LEVEL;
		double weaponBonus = sovereign ? 0.65 : 0.05 * steps;
		double armorBonus = sovereign ? 0.40 : 0.03 * steps;
		double toolSpeedBonus = sovereign ? 0.50 : 0.04 * steps;

		// Attribute scaling for weapons and armor
		ItemAttributeModifiers current = stack.getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY);
		ItemAttributeModifiers.Builder builder = ItemAttributeModifiers.builder();
		boolean hasBaseAttack = false;
		boolean hasBaseArmor = false;
		for (ItemAttributeModifiers.Entry entry : current.modifiers()) {
			Identifier id = entry.modifier().id();
			if (id.equals(ASCENSION_WEAPON_MOD_ID) || id.equals(ASCENSION_ARMOR_MOD_ID)) {
				continue;
			}
			builder.add(entry.attribute(), entry.modifier(), entry.slot());
			if (entry.attribute().equals(Attributes.ATTACK_DAMAGE) && id.equals(Item.BASE_ATTACK_DAMAGE_ID)) {
				hasBaseAttack = true;
			}
			if (entry.attribute().equals(Attributes.ARMOR) && entry.modifier().amount() > 0.0) {
				hasBaseArmor = true;
			}
		}
		if (hasBaseAttack) {
			builder.add(
				Attributes.ATTACK_DAMAGE,
				new AttributeModifier(ASCENSION_WEAPON_MOD_ID, weaponBonus, AttributeModifier.Operation.ADD_MULTIPLIED_BASE),
				EquipmentSlotGroup.MAINHAND
			);
		}
		if (hasBaseArmor) {
			Equippable equippable = stack.get(DataComponents.EQUIPPABLE);
			EquipmentSlotGroup slotGroup = equippable != null
				? EquipmentSlotGroup.bySlot(equippable.slot())
				: EquipmentSlotGroup.ARMOR;
			builder.add(
				Attributes.ARMOR,
				new AttributeModifier(ASCENSION_ARMOR_MOD_ID, armorBonus, AttributeModifier.Operation.ADD_MULTIPLIED_BASE),
				slotGroup
			);
		}
		stack.set(DataComponents.ATTRIBUTE_MODIFIERS, builder.build());

		// Tool mining speed scaling (derived from default component so repeated ascensions do not compound)
		Tool baseTool = stack.getItem().components().get(DataComponents.TOOL);
		if (baseTool != null) {
			float mult = (float) (1.0 + toolSpeedBonus);
			List<Tool.Rule> scaledRules = new ArrayList<>(baseTool.rules().size());
			for (Tool.Rule rule : baseTool.rules()) {
				scaledRules.add(new Tool.Rule(
					rule.blocks(),
					rule.speed().map(s -> s * mult),
					rule.correctForDrops()
				));
			}
			stack.set(DataComponents.TOOL, new Tool(
				scaledRules,
				baseTool.defaultMiningSpeed() * mult,
				baseTool.damagePerBlock(),
				baseTool.canDestroyBlocksInCreative()
			));
		}

		// +20 Sovereign Mastery: Unbreakable + ASCII lore
		if (sovereign) {
			stack.set(DataComponents.UNBREAKABLE, Unit.INSTANCE);
		}
		stack.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);

		ItemLore existingLore = stack.getOrDefault(DataComponents.LORE, ItemLore.EMPTY);
		List<Component> newLines = new ArrayList<>();
		for (Component line : existingLore.lines()) {
			String text = line.getString();
			if (text.equals(SOVEREIGN_LORE) || (text.startsWith(ASCENSION_LORE_PREFIX) && text.endsWith(" ASCENDED]"))) {
				continue;
			}
			newLines.add(line);
		}
		if (sovereign) {
			newLines.add(Component.literal(SOVEREIGN_LORE).withStyle(ChatFormatting.GOLD));
		} else {
			newLines.add(Component.literal("[+" + clamped + " ASCENDED]").withStyle(ChatFormatting.LIGHT_PURPLE));
		}
		stack.set(DataComponents.LORE, new ItemLore(newLines));
	}

	public static void register() {
		ItemComponentTooltipProviderRegistry.addLast(TYPE, data -> (context, lines, flag, components) -> {
			RunecraftGrade grade = data.grade();
			lines.accept(Component.literal("Grade: " + grade.label() + " (+" + grade.bonusPercent() + "%)")
				.withStyle(grade.color()));
			if (data.convergenceStage() > STAGE_NONE) {
				lines.accept(Component.literal("Tri-Realm: " + convergenceLabel(data.convergenceStage()))
					.withStyle(ChatFormatting.GOLD));
			}
		});
	}
}
