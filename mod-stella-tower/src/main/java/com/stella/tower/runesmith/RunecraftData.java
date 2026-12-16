package com.stella.tower.runesmith;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.stella.tower.StellaTower;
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
import net.minecraft.world.item.ItemStack;

/**
 * Persistent Runecraft grade and Tri-Realm Convergence stage stored on forged equipment.
 * Convergence stages: 0 = none, 1 = Converged, 2 = Awakened, 3 = Ascendant.
 */
public record RunecraftData(int gradeOrdinal, int convergenceStage) {
	public static final int STAGE_NONE = 0;
	public static final int STAGE_CONVERGED = 1;
	public static final int STAGE_AWAKENED = 2;
	public static final int STAGE_ASCENDANT = 3;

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
