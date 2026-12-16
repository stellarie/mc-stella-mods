package com.stella.tower.client;

import com.stella.tower.runesmith.RunecraftGrade;
import com.stella.tower.runesmith.RunesmithMenu;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Inventory;

/**
 * Client screen for the Runesmith's Table: vanilla-style 3x3 crafting panel,
 * toggleable Recipe Book (All / Gear / Special tabs), and live Predicted Grade banner.
 */
@Environment(EnvType.CLIENT)
public final class RunesmithScreen extends AbstractContainerScreen<RunesmithMenu> {
	private static final Identifier BACKGROUND = Identifier.withDefaultNamespace(
		"textures/gui/container/crafting_table.png"
	);
	private static final int BOOK_WIDTH = 136;
	private static final int BOOK_GAP = 4;
	private static final int ENTRY_HEIGHT = 13;
	private static final int MAX_VISIBLE_ENTRIES = 10;

	private enum Tab {
		ALL("All"),
		GEAR("Gear"),
		SPECIAL("Special");

		final String label;

		Tab(final String label) {
			this.label = label;
		}
	}

	private record RecipeEntry(String name, String ingredients, Tab category) {
	}

	private static final List<RecipeEntry> RECIPES = List.of(
		new RecipeEntry("Runecraft Sword", "1 Diamond/Netherite + 1 Stick + 2+ Runes", Tab.GEAR),
		new RecipeEntry("Runecraft Greatsword", "2+ Diamond/Netherite + 1 Stick + 2+ Runes", Tab.GEAR),
		new RecipeEntry("Runecraft Bow", "1 String + 1 Stick + 2+ Runes", Tab.GEAR),
		new RecipeEntry("Runecraft Staff", "1 Blaze Rod/Amethyst + 1 Stick + 2+ Runes", Tab.GEAR),
		new RecipeEntry("Runecraft Armor", "1+ Ingot + 1-4 Leather (Boots/Helm/Legs/Chest) + 2+ Runes", Tab.GEAR),
		new RecipeEntry("Runeforged Shovel", "1 Ingot + 2 Sticks + 2+ Runes (or upgrade Shovel)", Tab.GEAR),
		new RecipeEntry("Runeforged Hoe", "2 Ingots + 2 Sticks + 2+ Runes (or upgrade Hoe)", Tab.GEAR),
		new RecipeEntry("Runeforged Pickaxe", "3 Ingots + 2 Sticks + 2+ Runes (or upgrade Pickaxe)", Tab.GEAR),
		new RecipeEntry("Runeforged Axe", "4 Ingots + 2 Sticks + 2+ Runes (or upgrade Axe)", Tab.GEAR),
		new RecipeEntry("Aegis Crest", "1 Shield + 2+ Runes (Offhand)", Tab.GEAR),
		new RecipeEntry("Grimoire Focus", "1 Book + 1 Amethyst/Lapis + 2+ Runes (Offhand)", Tab.GEAR),
		new RecipeEntry("Quiver Charm", "1 Feather + 1 Emerald + 2+ Runes (Offhand)", Tab.GEAR),
		new RecipeEntry("Prospector Lantern", "1 Lantern/Diamond + 1 Glowstone + 2+ Runes (Offhand)", Tab.GEAR),
		new RecipeEntry("Gear Upgrade", "Center: Diamond/Netherite Gear/Tool + 2+ Runes (+Aetherial Catalyst)", Tab.SPECIAL),
		new RecipeEntry("Tri-Realm Forge", "Overworld + Nether + End mats + Core + 2+ Runes", Tab.SPECIAL),
		new RecipeEntry("Tri-Realm Converge", "Center: Tri-Realm Gear + Realm mats + Floor 50+/90+ Rune", Tab.SPECIAL),
		new RecipeEntry("Ascension +11..+20", "+10..+19 Gear + Rune Dust (+Whetstone/Deepstone/Starforge)", Tab.SPECIAL),
		new RecipeEntry("Diamond-Cut Dust", "4 Diamond + 1 Rune -> 16 Dust", Tab.SPECIAL),
		new RecipeEntry("Diamond Block", "+8% Ascension", Tab.SPECIAL)
	);

	private boolean bookOpen = true;
	private Tab activeTab = Tab.ALL;
	private final List<Button> bookWidgets = new ArrayList<>();

	public RunesmithScreen(
		final RunesmithMenu menu,
		final Inventory inventory,
		final Component title
	) {
		super(menu, inventory, title);
	}

	@Override
	protected void init() {
		super.init();
		this.titleLabelX = 29;
		this.inventoryLabelY = -1000;
		rebuildLayout();
	}

	private void rebuildLayout() {
		this.clearWidgets();
		this.bookWidgets.clear();

		if (this.bookOpen) {
			int combinedWidth = BOOK_WIDTH + BOOK_GAP + this.imageWidth;
			this.leftPos = Math.max(
				BOOK_WIDTH + BOOK_GAP,
				(this.width - combinedWidth) / 2 + BOOK_WIDTH + BOOK_GAP
			);
		} else {
			this.leftPos = (this.width - this.imageWidth) / 2;
		}

		// Recipe Book toggle button on the left side of the 3x3 panel
		Button toggleButton = Button.builder(Component.literal("?"), ignored -> {
				this.bookOpen = !this.bookOpen;
				rebuildLayout();
			})
			.bounds(this.leftPos + 6, this.topPos + 35, 18, 18)
			.tooltip(Tooltip.create(Component.literal(this.bookOpen ? "Hide Recipe Book" : "Show Recipe Book")))
			.build();
		this.addRenderableWidget(toggleButton);

		if (!this.bookOpen) {
			return;
		}

		int bookLeft = this.leftPos - BOOK_WIDTH - BOOK_GAP;
		int tabWidth = (BOOK_WIDTH - 8) / 3;
		int tabY = this.topPos + 17;
		Tab[] tabs = Tab.values();
		for (int i = 0; i < tabs.length; i++) {
			Tab tab = tabs[i];
			String label = tab == this.activeTab ? "[" + tab.label + "]" : tab.label;
			Button tabButton = Button.builder(Component.literal(label), ignored -> {
					this.activeTab = tab;
					rebuildLayout();
				})
				.bounds(bookLeft + 4 + i * tabWidth, tabY, tabWidth, 14)
				.build();
			this.addRenderableWidget(tabButton);
			this.bookWidgets.add(tabButton);
		}

		List<RecipeEntry> visible = filteredRecipes();
		int listY = this.topPos + 35;
		for (int i = 0; i < Math.min(visible.size(), MAX_VISIBLE_ENTRIES); i++) {
			RecipeEntry entry = visible.get(i);
			Button row = Button.builder(Component.literal(entry.name()), ignored -> {})
				.bounds(bookLeft + 4, listY + i * ENTRY_HEIGHT, BOOK_WIDTH - 8, ENTRY_HEIGHT - 1)
				.tooltip(Tooltip.create(Component.literal(entry.ingredients())))
				.build();
			this.addRenderableWidget(row);
			this.bookWidgets.add(row);
		}
	}

	private List<RecipeEntry> filteredRecipes() {
		if (this.activeTab == Tab.ALL) {
			return RECIPES;
		}
		List<RecipeEntry> result = new ArrayList<>();
		for (RecipeEntry entry : RECIPES) {
			if (entry.category() == this.activeTab) {
				result.add(entry);
			}
		}
		return result;
	}

	@Override
	public void extractBackground(
		final GuiGraphicsExtractor graphics,
		final int mouseX,
		final int mouseY,
		final float partialTick
	) {
		super.extractBackground(graphics, mouseX, mouseY, partialTick);
		graphics.blit(
			RenderPipelines.GUI_TEXTURED,
			BACKGROUND,
			this.leftPos,
			this.topPos,
			0.0F,
			0.0F,
			this.imageWidth,
			this.imageHeight,
			256,
			256
		);

		// Live Predicted Equipment Grade or Ascension Refinement banner right below the 3x3 grid
		int bannerLeft = this.leftPos + 7;
		int bannerTop = this.topPos + 72;
		int bannerRight = this.leftPos + this.imageWidth - 7;
		int bannerBottom = bannerTop + 11;
		graphics.fill(bannerLeft, bannerTop, bannerRight, bannerBottom, 0xFF202028);

		Component bannerText;
		int textColor;
		if (this.menu.isAscensionMode()) {
			int cur = this.menu.ascensionCurrentLevel();
			int next = cur + 1;
			int pct = this.menu.ascensionChancePercent();
			int dust = this.menu.ascensionDustCost();
			bannerText = Component.literal("Ascend +" + cur + "->+" + next + " | " + pct + "% | " + dust + " Dust");
			textColor = next == 20 ? 0xFFFFAA00 : 0xFFFF55FF;
		} else {
			RunecraftGrade predicted = this.menu.predictedGrade();
			if (predicted != null) {
				bannerText = Component.literal("Predicted Grade: " + predicted.label());
				textColor = predicted.argb();
			} else {
				bannerText = Component.literal("Predicted Grade: Place Runes");
				textColor = 0xFFAAAAAA;
			}
		}
		graphics.text(this.font, bannerText, bannerLeft + 4, bannerTop + 2, textColor, false);

		// Recipe Book side panel
		if (this.bookOpen) {
			int bookLeft = this.leftPos - BOOK_WIDTH - BOOK_GAP;
			graphics.fill(bookLeft, this.topPos, bookLeft + BOOK_WIDTH, this.topPos + this.imageHeight, 0xFF373737);
			graphics.fill(bookLeft + 2, this.topPos + 2, bookLeft + BOOK_WIDTH - 2, this.topPos + 15, 0xFFC6C6C6);
			graphics.text(
				this.font,
				Component.translatable("screen.mod-stella-tower.runesmith_recipes"),
				bookLeft + 6,
				this.topPos + 4,
				0xFF404040,
				false
			);
		}
	}

	@Override
	protected boolean hasClickedOutside(
		final double mouseX,
		final double mouseY,
		final int left,
		final int top
	) {
		if (!this.bookOpen) {
			return super.hasClickedOutside(mouseX, mouseY, left, top);
		}
		int bookLeft = this.leftPos - BOOK_WIDTH - BOOK_GAP;
		boolean outsideBook = mouseX < bookLeft || mouseX >= this.leftPos - BOOK_GAP
			|| mouseY < this.topPos || mouseY >= this.topPos + this.imageHeight;
		return outsideBook && super.hasClickedOutside(mouseX, mouseY, left, top);
	}
}
