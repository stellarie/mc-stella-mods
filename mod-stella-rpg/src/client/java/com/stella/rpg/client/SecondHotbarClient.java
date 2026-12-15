package com.stella.rpg.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.stella.rpg.SecondHotbar;
import com.stella.rpg.StellaRpg;
import com.stella.rpg.client.mixin.client.ContainerScreenPositionAccessor;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.inventory.Slot;

/**
 * The second hotbar's way in: one toggle at the right end of the inventory screen's hotbar row. The rows
 * exchange in place, so the vanilla hotbar draws the selected one and the HUD carries a single row. A server
 * without this mod leaves the toggle out, because the rows come from the server attachment.
 */
@Environment(EnvType.CLIENT)
public final class SecondHotbarClient {
	private static final KeyMapping.Category CATEGORY = KeyMapping.Category.register(StellaRpg.id("second_hotbar"));
	private static final int WIDTH = 24;
	private static final int HEIGHT = 20;
	/** The gap between the toggle and the hotbar row's top. */
	private static final int GAP = 2;
	private static final int FILL = 0xFF6C6C6C;
	private static final int FILL_HOVER = 0xFF8B8B8B;
	private static final int EDGE = 0xFF000000;
	private static final int TEXT = 0xFFFFFFFF;
	private static KeyMapping swapKey;

	private SecondHotbarClient() {
	}

	public static void register() {
		swapKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
			"key.mod-stella-rpg.swap_hotbar", InputConstants.KEY_X, CATEGORY
		));
		ClientTickEvents.END_CLIENT_TICK.register(SecondHotbarClient::pollSwapKey);
		ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
			if (screen instanceof InventoryScreen || screen instanceof CreativeModeInventoryScreen) {
				ScreenEvents.afterExtract(screen).register((rendered, graphics, mouseX, mouseY, delta) -> draw(graphics, screen, mouseX, mouseY));
				ScreenMouseEvents.allowMouseClick(screen).register((clicked, event) -> !press(clicked, event.x(), event.y()));
			}
		});
	}

	private static void pollSwapKey(final Minecraft client) {
		while (swapKey.consumeClick()) {
			if (client.player != null && client.gui.screen() == null && !client.player.isSpectator() && active()) {
				ClientPlayNetworking.send(new SecondHotbar.SwapPayload());
			}
		}
	}

	/** A server with this mod, and an inventory to read the rows from. */
	public static boolean active() {
		Minecraft client = Minecraft.getInstance();
		return client.player != null && ClientPlayNetworking.canSend(SecondHotbar.SwapPayload.TYPE);
	}

	/**
	 * The toggle's own box, or null: at the top left corner of the hotbar row, so it ends where the row begins
	 * and its bottom sits just above the row's top. It covers the panel's own left margin and the space beyond
	 * it, never a slot, and it clears the effect column and the creative inventory's scrollbar, which are both
	 * at the panel's right. The row is the bottom row of the player's own slots, which is where both inventories
	 * lay their hotbar out. The creative inventory wraps its menu slots, so the row is read by position and
	 * never by slot index.
	 */
	private static int[] box(final Screen screen) {
		Minecraft client = Minecraft.getInstance();
		if (client.player == null || !(screen instanceof AbstractContainerScreen<?> container)
			|| !(container instanceof ContainerScreenPositionAccessor position) || !active()) {
			return null;
		}
		Slot first = null;
		for (Slot slot : container.getMenu().slots) {
			if (slot.container != client.player.getInventory()) {
				continue;
			}
			if (first == null || slot.y > first.y || (slot.y == first.y && slot.x < first.x)) {
				first = slot;
			}
		}
		if (first == null) {
			return null;
		}
		return new int[] {
			// A panel narrower than the toggle plus its margin would push the box off the window's left edge,
			// where it could not be pressed at all, so the box keeps a margin on screen.
			Math.max(GAP, position.stellaRpgLeftPos() + first.x - WIDTH),
			position.stellaRpgTopPos() + first.y - HEIGHT - GAP
		};
	}

	private static void draw(final GuiGraphicsExtractor graphics, final Screen screen, final int mouseX, final int mouseY) {
		int[] box = box(screen);
		if (box == null) {
			return;
		}
		int x = box[0];
		int y = box[1];
		boolean hovered = mouseX >= x && mouseX < x + WIDTH && mouseY >= y && mouseY < y + HEIGHT;
		graphics.fill(x, y, x + WIDTH, y + HEIGHT, hovered ? FILL_HOVER : FILL);
		graphics.outline(x, y, WIDTH, HEIGHT, EDGE);
		Font font = Minecraft.getInstance().font;
		Component label = Component.translatable("screen.mod-stella-rpg.second_hotbar");
		graphics.text(font, label, x + (WIDTH - font.width(label)) / 2, y + (HEIGHT - font.lineHeight) / 2 + 1, TEXT, false);
		if (hovered) {
			graphics.setTooltipForNextFrame(font, Component.translatable("screen.mod-stella-rpg.second_hotbar.tooltip"), mouseX, mouseY);
		}
	}

	/** A click inside the toggle asks the server to exchange the rows: true when the click was taken. */
	private static boolean press(final Screen screen, final double mouseX, final double mouseY) {
		int[] box = box(screen);
		if (box == null || mouseX < box[0] || mouseX >= box[0] + WIDTH || mouseY < box[1] || mouseY >= box[1] + HEIGHT) {
			return false;
		}
		Minecraft client = Minecraft.getInstance();
		client.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
		if (active()) {
			ClientPlayNetworking.send(new SecondHotbar.SwapPayload());
		}
		return true;
	}
}
