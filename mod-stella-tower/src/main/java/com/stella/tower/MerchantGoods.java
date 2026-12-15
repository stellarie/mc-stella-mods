package com.stella.tower;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.Supplier;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

/**
 * Everything the ghost merchant can sell, in one place. A merchant offers {@value #MIN_OFFERS} or {@value #MAX_OFFERS} of
 * these, drawn at random when it appears. Another task adds goods with {@link #register}: a good is an id, a price in
 * emeralds, the item shown on the shelf, and what the buyer is handed.
 */
public final class MerchantGoods {
	public static final int MIN_OFFERS = 6;
	public static final int MAX_OFFERS = 8;
	/** The floors above a player's best that a bought Floor Key may open, at most. */
	public static final int KEY_REACH = 5;
	public static final int PHANTOM_ARROWS = 32;
	public static final Identifier SHIELD_GENERATOR_ID = Identifier.fromNamespaceAndPath("mod-stella-mobs", "shield_generator");

	/** What a sale knows: where it happens, who buys, and a source of chance. */
	public record Sale(ServerLevel level, ServerPlayer buyer, RandomSource random) {
	}

	/**
	 * One good. {@code shown} is the item on the shelf; {@code make} is what the buyer receives, rolled at the sale; {@code stocked}
	 * is false for a good whose item this install does not have, and a merchant never offers one.
	 */
	public record Good(Identifier id, int price, Supplier<ItemStack> shown, Function<Sale, ItemStack> make, BooleanSupplier stocked) {
		/** A good that is the same item every time. */
		public static Good fixed(final Identifier id, final int price, final Supplier<ItemStack> item) {
			return new Good(id, price, item, sale -> item.get(), () -> true);
		}
	}

	private static final Map<Identifier, Good> GOODS = new LinkedHashMap<>();

	public static final Good PERFECT_INVISIBILITY = register(Good.fixed(StellaTower.id("perfect_invisibility"), 32, PerfectVeil::potion));
	public static final Good SOUL_TONIC = register(Good.fixed(StellaTower.id("soul_tonic"), 24, () -> new ItemStack(MerchantItems.SOUL_TONIC)));
	public static final Good PHANTOM_ARROWS_GOOD = register(Good.fixed(StellaTower.id("phantom_arrow"), 16,
		() -> new ItemStack(MerchantItems.PHANTOM_ARROW, PHANTOM_ARROWS)));
	public static final Good GHOST_LANTERN = register(Good.fixed(StellaTower.id("ghost_lantern"), 64, () -> new ItemStack(MerchantItems.GHOST_LANTERN)));
	/** A rune of a random element, of the floor the buyer has climbed to. */
	public static final Good TOWER_RUNE = register(new Good(StellaTower.id("tower_rune"), 64, () -> new ItemStack(TowerItems.RUNE),
		sale -> TowerRunes.rune(TowerElement.values()[sale.random().nextInt(TowerElement.values().length)], TowerMerchants.bestFloor(sale.buyer())),
		() -> true));
	/** An overleveled rune of a random element, five to twelve floors above the buyer's best. */
	public static final Good ANY_FLOOR_RUNE_OVERLEVEL = register(new Good(StellaTower.id("any_floor_rune_overlevel"), 160,
		() -> new ItemStack(TowerItems.RUNE),
		sale -> TowerRunes.rune(TowerElement.values()[sale.random().nextInt(TowerElement.values().length)],
			TowerMerchants.bestFloor(sale.buyer()) + 5 + sale.random().nextInt(8)),
		() -> true));
	/** A surge rune of a random element, thirteen to twenty floors above the buyer's best. */
	public static final Good ANY_FLOOR_RUNE_SURGE = register(new Good(StellaTower.id("any_floor_rune_surge"), 256,
		() -> new ItemStack(TowerItems.RUNE),
		sale -> TowerRunes.rune(TowerElement.values()[sale.random().nextInt(TowerElement.values().length)],
			TowerMerchants.bestFloor(sale.buyer()) + 13 + sale.random().nextInt(8)),
		() -> true));
	/** A key to a floor from one to {@value #KEY_REACH} above the buyer's best. */
	public static final Good FLOOR_KEY = register(new Good(StellaTower.id("floor_key"), 48, () -> new ItemStack(TowerItems.FLOOR_KEY),
		sale -> FloorKeyItem.forFloor(TowerMerchants.bestFloor(sale.buyer()) + 1 + sale.random().nextInt(KEY_REACH)), () -> true));
	public static final Good ECTOPLASM_CHARM = register(Good.fixed(StellaTower.id("ectoplasm_charm"), 128, () -> new ItemStack(MerchantItems.ECTOPLASM_CHARM)));
	public static final Good TOWER_WHETSTONE = register(Good.fixed(StellaTower.id("tower_whetstone"), 192, () -> new ItemStack(MerchantItems.TOWER_WHETSTONE)));
	public static final Good ASTRAL_ELIXIR_MENDING = register(Good.fixed(StellaTower.id("astral_elixir_mending"), 24,
		() -> new ItemStack(MerchantItems.ASTRAL_ELIXIR_MENDING)));
	public static final Good ASTRAL_ELIXIR_OVERDRIVE = register(Good.fixed(StellaTower.id("astral_elixir_overdrive"), 48,
		() -> new ItemStack(MerchantItems.ASTRAL_ELIXIR_OVERDRIVE)));
	public static final Good GAMBLERS_BLADE = register(Good.fixed(StellaTower.id("gamblers_blade"), 256,
		() -> new ItemStack(MerchantItems.GAMBLERS_BLADE)));
	public static final Good BLINK_DAGGER = register(Good.fixed(StellaTower.id("blink_dagger"), 224,
		() -> new ItemStack(MerchantItems.BLINK_DAGGER)));
	public static final Good GRAVITY_HAMMER = register(Good.fixed(StellaTower.id("gravity_hammer"), 320,
		() -> new ItemStack(MerchantItems.GRAVITY_HAMMER)));
	public static final Good ASTRAL_GRIMOIRE_FOCUS = register(Good.fixed(StellaTower.id("astral_grimoire_focus"), 256,
		() -> new ItemStack(MerchantItems.ASTRAL_GRIMOIRE_FOCUS)));
	public static final Good VAMPIRIC_CHALICE = register(Good.fixed(StellaTower.id("vampiric_chalice"), 240,
		() -> new ItemStack(MerchantItems.VAMPIRIC_CHALICE)));
	public static final Good PHANTOM_CLOAK_CLASP = register(Good.fixed(StellaTower.id("phantom_cloak_clasp"), 224,
		() -> new ItemStack(MerchantItems.PHANTOM_CLOAK_CLASP)));
	public static final Good GLASS_CANNON_PRISM = register(Good.fixed(StellaTower.id("glass_cannon_prism"), 288,
		() -> new ItemStack(MerchantItems.GLASS_CANNON_PRISM)));
	public static final Good MERCHANTS_LUCKY_COIN = register(Good.fixed(StellaTower.id("merchants_lucky_coin"), 256,
		() -> new ItemStack(MerchantItems.MERCHANTS_LUCKY_COIN)));
	public static final int CALAMITY_BELL_PRICE = 6000;
	public static final int TIER2_WEAPON_PRICE = 3000;
	public static final Good CALAMITY_BELL = register(Good.fixed(StellaTower.id("calamity_bell"), CALAMITY_BELL_PRICE,
		() -> new ItemStack(MerchantItems.CALAMITY_BELL)));
	public static final Good SOVEREIGNS_WORLDBREAKER = register(Good.fixed(StellaTower.id("sovereigns_worldbreaker"), TIER2_WEAPON_PRICE,
		() -> new ItemStack(MerchantItems.SOVEREIGNS_WORLDBREAKER)));
	public static final Good ASTRAL_SINGULARITY_STAFF = register(Good.fixed(StellaTower.id("astral_singularity_staff"), TIER2_WEAPON_PRICE,
		() -> new ItemStack(MerchantItems.ASTRAL_SINGULARITY_STAFF)));
	public static final Good SERAPHIMS_DAWNBLADE = register(Good.fixed(StellaTower.id("seraphims_dawnblade"), TIER2_WEAPON_PRICE,
		() -> new ItemStack(MerchantItems.SERAPHIMS_DAWNBLADE)));
	public static final Good ECLIPSE_RAILBOW = register(Good.fixed(StellaTower.id("eclipse_railbow"), TIER2_WEAPON_PRICE,
		() -> new ItemStack(MerchantItems.ECLIPSE_RAILBOW)));
	/** Optional cross-mod treasures: only stocked when their providing mod is present. */
	public static final Identifier RETURN_SCROLL_ID = Identifier.fromNamespaceAndPath("mod-stella-spells", "return_scroll");
	public static final Good RETURN_SCROLL = register(ofItem(StellaTower.id("return_scroll"), RETURN_SCROLL_ID, 16));
	public static final Identifier REFINE_CATALYST_ID = Identifier.fromNamespaceAndPath("mod-stella-equips-enchants", "refine_catalyst");
	public static final Good REFINE_CATALYST = register(ofItem(StellaTower.id("refine_catalyst"), REFINE_CATALYST_ID, 96));
	public static final Identifier TOME_OF_KNOWLEDGE_ID = Identifier.fromNamespaceAndPath("mod-stella-spells", "tome_of_knowledge");
	public static final Good TOME_OF_KNOWLEDGE = register(ofItem(StellaTower.id("tome_of_knowledge"), TOME_OF_KNOWLEDGE_ID, 160));
	/** Utility goods guaranteed to have at least one slot in every merchant roll. */
	public static final List<Good> UTILITY_GOODS = List.of(TOWER_WHETSTONE, FLOOR_KEY, TOWER_RUNE);
	/** The mobs mod's block, by id: a merchant offers it only where that mod is present. */
	public static final Good SHIELD_GENERATOR = register(ofItem(StellaTower.id("shield_generator"), SHIELD_GENERATOR_ID, 192));
	/** The equips mod's Arcane Shortsword: a weapon of one damage per hit and 100 MATK, so it costs far less than the six. */
	public static final Identifier ARCANE_SHORTSWORD_ID = Identifier.fromNamespaceAndPath("mod-stella-equips-enchants", "arcane_shortsword");
	public static final Good ARCANE_SHORTSWORD = register(ofItem(StellaTower.id("arcane_shortsword"), ARCANE_SHORTSWORD_ID, 96));
	/** The equips mod's Arcane Bow: no arrows needed, one damage per arrow hit, 100 MATK. */
	public static final Identifier ARCANE_BOW_ID = Identifier.fromNamespaceAndPath("mod-stella-equips-enchants", "arcane_bow");
	public static final Good ARCANE_BOW = register(ofItem(StellaTower.id("arcane_bow"), ARCANE_BOW_ID, 96));
	/** The equips mod's six merchant weapons, ten stacks of emeralds each; absent without that mod. */
	public static final int WEAPON_PRICE = 640;
	public static final List<String> WEAPONS = List.of("soulreaver", "gravecleaver", "wraithstring", "hexbolt", "wraithpike", "archmage_staff");

	static {
		for (String weapon : WEAPONS) {
			register(ofItem(StellaTower.id(weapon), Identifier.fromNamespaceAndPath("mod-stella-equips-enchants", weapon), WEAPON_PRICE));
		}
	}

	private MerchantGoods() {
	}

	/** A good that is another mod's item, found by its id; where that mod is absent the good is not in stock. */
	public static Good ofItem(final Identifier id, final Identifier item, final int price) {
		Supplier<ItemStack> stack = () -> BuiltInRegistries.ITEM.getOptional(item).map(ItemStack::new).orElse(ItemStack.EMPTY);
		return new Good(id, price, stack, sale -> stack.get(), () -> BuiltInRegistries.ITEM.containsKey(item));
	}

	/** Adds a good to the list every merchant draws from; a good of the same id replaces the old one. */
	public static Good register(final Good good) {
		GOODS.put(good.id(), good);
		return good;
	}

	/** Every good, in the order they were registered. */
	public static List<Good> all() {
		return List.copyOf(GOODS.values());
	}

	/** The goods this install can hand over. */
	public static List<Good> stocked() {
		List<Good> stocked = new ArrayList<>();
		for (Good good : GOODS.values()) {
			if (good.stocked().getAsBoolean()) {
				stocked.add(good);
			}
		}
		return stocked;
	}

	public static @Nullable Good byId(final Identifier id) {
		return GOODS.get(id);
	}

	/** The goods one merchant offers: five or six different ones of those in stock, with at least one utility good. */
	public static List<Good> roll(final RandomSource random) {
		List<Good> pool = stocked();
		Collections.shuffle(pool, new java.util.Random(random.nextLong()));
		int count = Math.min(pool.size(), MIN_OFFERS + random.nextInt(MAX_OFFERS - MIN_OFFERS + 1));
		List<Good> picked = new ArrayList<>(pool.subList(0, count));
		boolean hasUtility = false;
		for (Good good : picked) {
			if (UTILITY_GOODS.contains(good)) {
				hasUtility = true;
				break;
			}
		}
		if (!hasUtility && !picked.isEmpty()) {
			List<Good> stockedUtilities = new ArrayList<>();
			for (Good utility : UTILITY_GOODS) {
				if (pool.contains(utility)) {
					stockedUtilities.add(utility);
				}
			}
			if (!stockedUtilities.isEmpty()) {
				Good guaranteed = stockedUtilities.get(random.nextInt(stockedUtilities.size()));
				picked.set(picked.size() - 1, guaranteed);
			}
		}
		return List.copyOf(picked);
	}
}
