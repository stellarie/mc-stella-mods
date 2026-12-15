package com.stella.villages.patrol;

import java.util.Collection;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.registries.Registries;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.DyedItemColor;
import net.minecraft.world.level.block.entity.BannerPatternLayers;
import net.minecraft.world.level.block.entity.BannerPatterns;

/**
 * V5: a patrol member is told apart from a hostile illager with vanilla assets only, so a client needs
 * nothing extra. Pillagers and Vindicators wear the village banner, a lime field with a white globe and
 * a green border, where a raid captain wears the ominous one. Every member, the Ravager included, gives
 * off the green village sparkle.
 */
public final class PatrolVisuals {
	public static final int SPARKLE_INTERVAL_TICKS = 20;
	private static final int SPARKLE_COUNT = 3;
	private static final double SPARKLE_SPREAD = 0.3;
	private static final double SPARKLE_LIFT = 0.3;
	// Literal, because the village mod ships no language file and a vanilla client must read it too.
	private static final String BANNER_NAME = "Guard Banner";
	private static final String TABARD_NAME = "Warden Tabard";
	private static final String GILDED_SHIELD_NAME = "Gilded Shield";
	public static final int ROYAL_BURGUNDY_COLOR = 0x782F45;
	private static final double SENIOR_GROWTH_THRESHOLD = 2.0;
	private static final float SENIOR_HEALTH_THRESHOLD = 60.0F;
	private static final DustParticleOptions ANTIQUE_GOLD_GLINT = new DustParticleOptions(0xD4AF37, 0.85F);
	private static final DustParticleOptions MIDNIGHT_INDIGO_DUST = new DustParticleOptions(0x2E2A78, 0.9F);

	/** Test seam: each sparkle a member gave off, and how many players it reached. */
	public interface Recorder {
		default void sparkled(final Mob member, final int viewers) {
		}
	}

	private static final Recorder SILENT = new Recorder() {
	};
	private static volatile Recorder recorder = SILENT;

	private PatrolVisuals() {
	}

	public static void setRecorder(final Recorder newRecorder) {
		recorder = newRecorder == null ? SILENT : newRecorder;
	}

	/** Dresses a Pillager or Vindicator member in the village banner, replacing a rolled helmet. */
	public static void dress(final Mob mob, final ServerLevel level, final PatrolState.Role role) {
		if (role == PatrolState.Role.PILLAGER || role == PatrolState.Role.RANGED_GUARD) {
			dressGuard(mob, role);
		}
		if ((role != PatrolState.Role.PILLAGER && role != PatrolState.Role.RANGED_GUARD && role != PatrolState.Role.VINDICATOR
			&& role != PatrolState.Role.TRAINER)
			|| isVillageBanner(mob.getItemBySlot(EquipmentSlot.HEAD))) {
			return;
		}

		mob.setItemSlot(EquipmentSlot.HEAD, villageBanner(level));
		mob.setDropChance(EquipmentSlot.HEAD, 0.0F);
	}

	private static void dressGuard(final Mob mob, final PatrolState.Role role) {
		boolean senior = isSeniorGuard(mob);
		ItemStack tabard = new ItemStack(Items.LEATHER_CHESTPLATE);
		tabard.set(DataComponents.DYED_COLOR, new DyedItemColor(ROYAL_BURGUNDY_COLOR));
		tabard.set(DataComponents.ITEM_NAME, Component.literal(TABARD_NAME));
		if (senior) {
			tabard.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
		}
		mob.setItemSlot(EquipmentSlot.CHEST, tabard);
		mob.setDropChance(EquipmentSlot.CHEST, 0.0F);

		ItemStack boots = new ItemStack(Items.IRON_BOOTS);
		mob.setItemSlot(EquipmentSlot.FEET, boots);
		mob.setDropChance(EquipmentSlot.FEET, 0.0F);

		if (role == PatrolState.Role.PILLAGER) {
			mob.setItemSlot(EquipmentSlot.OFFHAND, gildedShield(senior));
			mob.setDropChance(EquipmentSlot.OFFHAND, 0.0F);
		}
	}

	public static ItemStack gildedShield(final boolean glint) {
		ItemStack shield = new ItemStack(Items.SHIELD);
		shield.set(DataComponents.BASE_COLOR, DyeColor.YELLOW);
		shield.set(DataComponents.ITEM_NAME, Component.literal(GILDED_SHIELD_NAME));
		if (glint) {
			shield.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
		}
		return shield;
	}

	public static boolean isSeniorGuard(final Mob mob) {
		if (mob.getMaxHealth() >= SENIOR_HEALTH_THRESHOLD) {
			return true;
		}
		double growth = 0.0;
		for (double value : DefenderGrowth.totals(mob).values()) {
			growth += value;
		}
		return growth >= SENIOR_GROWTH_THRESHOLD;
	}

	public static ItemStack villageBanner(final ServerLevel level) {
		var patterns = level.registryAccess().lookupOrThrow(Registries.BANNER_PATTERN);
		ItemStack banner = new ItemStack(Items.BANNER.lime());
		banner.set(DataComponents.BANNER_PATTERNS, new BannerPatternLayers.Builder()
			.add(patterns.getOrThrow(BannerPatterns.GLOBE), DyeColor.WHITE)
			.add(patterns.getOrThrow(BannerPatterns.BORDER), DyeColor.GREEN)
			.build());
		banner.set(DataComponents.ITEM_NAME, Component.literal(BANNER_NAME));
		return banner;
	}

	/** True when the stack is the village banner a patrol member wears. */
	public static boolean isVillageBanner(final ItemStack stack) {
		BannerPatternLayers layers = stack.get(DataComponents.BANNER_PATTERNS);
		return stack.is(Items.BANNER.lime()) && layers != null && layers.layers().size() == 2
			&& layers.layers().get(0).pattern().is(BannerPatterns.GLOBE);
	}

	/** Every SPARKLE_INTERVAL_TICKS of the level's own counter, each live member in this level sparkles. */
	public static void sparkle(final ServerLevel level, final long tick, final Collection<Mob> members) {
		if (tick % SPARKLE_INTERVAL_TICKS != 0L) {
			return;
		}

		for (Mob member : members) {
			if (member.level() != level || !member.isAlive()) {
				continue;
			}

			int viewers = level.sendParticles(
				ParticleTypes.HAPPY_VILLAGER, member.getX(), member.getY() + member.getBbHeight() + SPARKLE_LIFT, member.getZ(),
				SPARKLE_COUNT, SPARKLE_SPREAD, SPARKLE_SPREAD, SPARKLE_SPREAD, 0.0
			);
			PatrolState.Role role = PatrolState.role(member);
			if (role == PatrolState.Role.VILLAGE_WITCH) {
				level.sendParticles(
					MIDNIGHT_INDIGO_DUST, member.getX(), member.getY() + member.getBbHeight() * 0.6, member.getZ(),
					3, 0.35, 0.4, 0.35, 0.0
				);
				level.sendParticles(
					ParticleTypes.END_ROD, member.getX(), member.getY() + member.getBbHeight() + 0.15, member.getZ(),
					1, 0.25, 0.25, 0.25, 0.01
				);
			} else if (WardenGuard.isGuard(member) && isSeniorGuard(member)) {
				level.sendParticles(
					ANTIQUE_GOLD_GLINT, member.getX(), member.getY() + member.getBbHeight() * 0.65, member.getZ(),
					2, 0.3, 0.3, 0.3, 0.0
				);
			}
			recorder.sparkled(member, viewers);
		}
	}
}
