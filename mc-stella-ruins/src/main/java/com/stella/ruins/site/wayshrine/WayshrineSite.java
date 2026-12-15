package com.stella.ruins.site.wayshrine;

import com.stella.ruins.StellaRuins;
import com.stella.ruins.world.Claim;
import com.stella.ruins.world.Objectives;
import com.stella.ruins.world.Placement;
import com.stella.ruins.world.Roster;
import com.stella.ruins.world.RuinSite;
import com.stella.ruins.world.SiteSize;
import com.stella.ruins.world.WavePlan;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.storage.loot.LootTable;

/**
 * The wayshrine: a small surface shrine. A player offers gold, an emerald, or a Shrine Shard at its altar and
 * survives three waves of the hollow pilgrims. The vault pays out, and the shrine rearms a day later.
 */
public final class WayshrineSite {
	public static final String ID = "wayshrine";
	/** The slope the ground may have under the footprint. The foundation fills it. */
	public static final int SLOPE = 4;
	public static final int ACTIVATION_RADIUS = 16;
	public static final int CLUE_WEIGHT = 3;
	public static final int RESET_DAYS = 1;
	public static final ResourceKey<LootTable> VAULT_LOOT = ResourceKey.create(Registries.LOOT_TABLE, StellaRuins.id("chests/wayshrine"));

	private static RuinSite site;
	private static WavePlan waves;
	private static WavePlan wispWaves;
	private static WavePlan acolyteWaves;
	/** The vault rolls the acolyte rite adds. */
	public static final int ACOLYTE_EXTRA_ROLLS = 1;

	private WayshrineSite() {
	}

	public static RuinSite site() {
		return site;
	}

	public static WavePlan waves() {
		return waves;
	}

	/** The waves a gold offering starts: the pilgrims' own rite. */
	public static WavePlan pilgrimWaves() {
		return waves;
	}

	/** The wisp heavy rite that an emerald starts. */
	public static WavePlan wispWaves() {
		return wispWaves;
	}

	/** The acolyte led rite that a shrine shard starts. It pays one more vault roll. */
	public static WavePlan acolyteWaves() {
		return acolyteWaves;
	}

	/** True for the three things the altar takes. */
	public static boolean accepts(final ItemStack stack) {
		return stack.is(Items.GOLD_INGOT) || stack.is(Items.EMERALD) || stack.is(WayshrineItems.SHRINE_SHARD);
	}

	public static void register() {
		WayshrineItems.register();
		WayshrineLamp.register();
		WayshrineMobs.register();
		WayshrineRewards.register();
		Roster first = Roster.builder()
			.add(WayshrineMobs.shrineVanguard(), 1)
			.add(WayshrineMobs.shrineEliteMelee(), 1)
			.add(WayshrineMobs.shrineEliteArcher(), 1)
			.add(WayshrineMobs.shrineZombie(), 4)
			.add(WayshrineMobs.shrineSkeleton(), 3)
			.build();
		Roster second = Roster.builder()
			.add(WayshrineMobs.hexboundWarden(), 1)
			.add(WayshrineMobs.shrineEliteMelee(), 2)
			.add(WayshrineMobs.shrineEliteCaster(), 1)
			.add(WayshrineMobs.shrineVindicator(), 4)
			.add(WayshrineMobs.shrinePillager(), 4)
			.add(WayshrineMobs.shrineSkeleton(), 4)
			.add(WayshrineMobs.shrineZombie(), 4)
			.build();
		Roster third = Roster.builder()
			.add(WayshrineMobs.fallenShrineChampion(), 1)
			.add(WayshrineMobs.shrineEliteMelee(), 2)
			.add(WayshrineMobs.shrineEliteArcher(), 1)
			.add(WayshrineMobs.shrineEliteCaster(), 1)
			.add(WayshrineMobs.shrineVindicator(), 7)
			.add(WayshrineMobs.shrinePillager(), 6)
			.add(WayshrineMobs.shrineSkeleton(), 6)
			.add(WayshrineMobs.shrineZombie(), 6)
			.build();
		waves = WavePlan.of(first, second, third);
		wispWaves = waves;
		acolyteWaves = waves;
		site = RuinSite.builder(ID)
			.size(SiteSize.SMALL)
			.placement(Placement.surface(SLOPE))
			.bounds(WayshrinePlan.SIZE, 16, WayshrinePlan.SIZE)
			.layout(WayshrineLayout::draw)
			.claim(Claim.resetAfterDays(RESET_DAYS))
			.objective(() -> ShrineRite.choosing(() -> java.util.List.of(
				new Objectives.Choice(stack -> stack.is(Items.GOLD_INGOT), new ShrineWaves(waves)),
				new Objectives.Choice(stack -> stack.is(Items.EMERALD), new ShrineWaves(wispWaves)),
				new Objectives.Choice(stack -> stack.is(WayshrineItems.SHRINE_SHARD), new ShrineWaves(acolyteWaves), ACOLYTE_EXTRA_ROLLS))))
			.activationRadius(ACTIVATION_RADIUS)
			.vaultLoot(VAULT_LOOT)
			.unique(() -> new ItemStack(WayshrineRewards.censer()))
			.clueWeight(CLUE_WEIGHT)
			.leads("proving_grounds")
			.register();
	}
}
