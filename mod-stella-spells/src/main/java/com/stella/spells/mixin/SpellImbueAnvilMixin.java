package com.stella.spells.mixin;

import com.stella.spells.BookRefine;
import com.stella.spells.SpellImbue;
import com.stella.spells.SpellbookItem;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.DataSlot;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A weapon or a Compendium on the left and a spellbook on the right make the imbued piece; the book is used up whole.
 * An imbued piece on the left and a plain book on the right extract the most recently imbued spell back into a
 * spellbook, returning the un-imbued piece in the output slot and granting the extracted book on take.
 * A spellbook on the left and an identical one on the right make the left book one refine level higher; the right
 * book is used up whole, and the price is the level the left book reaches.
 */
@Mixin(AnvilMenu.class)
public abstract class SpellImbueAnvilMixin {
	@Unique
	private ItemStack modStellaSpells$pendingExtractedBook = ItemStack.EMPTY;
	@Unique
	private String modStellaSpells$pendingExtractedItemName = "";

	@Accessor("cost")
	protected abstract DataSlot modStellaSpells$imbueCost();

	@Accessor("repairItemCountCost")
	protected abstract void modStellaSpells$setRepairItemCountCost(int count);

	@Inject(method = "createResult", at = @At("HEAD"), cancellable = true)
	private void modStellaSpells$imbue(final CallbackInfo ci) {
		this.modStellaSpells$pendingExtractedBook = ItemStack.EMPTY;
		this.modStellaSpells$pendingExtractedItemName = "";

		AnvilMenu menu = (AnvilMenu) (Object) this;
		ItemStack weapon = menu.getSlot(AnvilMenu.INPUT_SLOT).getItem();
		ItemStack book = menu.getSlot(AnvilMenu.ADDITIONAL_SLOT).getItem();
		if (!(book.getItem() instanceof SpellbookItem) || !SpellImbue.canHold(weapon)) {
			return;
		}

		ItemStack result = SpellImbue.imbue(weapon, book);
		menu.getSlot(AnvilMenu.RESULT_SLOT).set(result);
		this.modStellaSpells$setRepairItemCountCost(0);
		this.modStellaSpells$imbueCost().set(result.isEmpty() ? 0 : SpellImbue.imbueCost(weapon));
		ci.cancel();
	}

	@Inject(method = "createResult", at = @At("HEAD"), cancellable = true)
	private void modStellaSpells$extract(final CallbackInfo ci) {
		AnvilMenu menu = (AnvilMenu) (Object) this;
		ItemStack gear = menu.getSlot(AnvilMenu.INPUT_SLOT).getItem();
		ItemStack right = menu.getSlot(AnvilMenu.ADDITIONAL_SLOT).getItem();
		if (!SpellImbue.canExtract(gear, right)) {
			return;
		}

		Player player = this.modStellaSpells$player(menu);
		if (player != null && !SpellImbue.hasEmeralds(player, SpellImbue.EXTRACT_EMERALD_COST)) {
			menu.getSlot(AnvilMenu.RESULT_SLOT).set(ItemStack.EMPTY);
			this.modStellaSpells$setRepairItemCountCost(0);
			this.modStellaSpells$imbueCost().set(0);
			if (player instanceof ServerPlayer serverPlayer) {
				serverPlayer.sendSystemMessage(
					Component.literal("Need " + SpellImbue.EXTRACT_EMERALD_COST + " Emeralds to extract imbue.")
						.withStyle(ChatFormatting.RED),
					true
				);
			}
			ci.cancel();
			return;
		}

		ItemStack resultGear = SpellImbue.extractGear(gear);
		ItemStack extractedBook = SpellImbue.extractBook(gear);
		if (resultGear.isEmpty() || extractedBook.isEmpty()) {
			return;
		}

		menu.getSlot(AnvilMenu.RESULT_SLOT).set(resultGear);
		this.modStellaSpells$setRepairItemCountCost(1);
		this.modStellaSpells$imbueCost().set(0);
		this.modStellaSpells$pendingExtractedBook = extractedBook;
		this.modStellaSpells$pendingExtractedItemName = gear.getHoverName().getString();
		ci.cancel();
	}

	@Inject(method = "mayPickup", at = @At("HEAD"), cancellable = true)
	private void modStellaSpells$allowExtractPickup(
		final Player player,
		final boolean hasItem,
		final CallbackInfoReturnable<Boolean> cir
	) {
		if (!this.modStellaSpells$pendingExtractedBook.isEmpty()) {
			cir.setReturnValue(hasItem && SpellImbue.hasEmeralds(player, SpellImbue.EXTRACT_EMERALD_COST));
		}
	}

	@Unique
	private Player modStellaSpells$player(final AnvilMenu menu) {
		for (Slot slot : menu.slots) {
			if (slot.container instanceof Inventory inv) {
				return inv.player;
			}
		}
		return null;
	}

	@Inject(method = "createResult", at = @At("HEAD"), cancellable = true)
	private void modStellaSpells$refine(final CallbackInfo ci) {
		AnvilMenu menu = (AnvilMenu) (Object) this;
		ItemStack left = menu.getSlot(AnvilMenu.INPUT_SLOT).getItem();
		ItemStack right = menu.getSlot(AnvilMenu.ADDITIONAL_SLOT).getItem();
		if (!(left.getItem() instanceof SpellbookItem) || !(right.getItem() instanceof SpellbookItem)) {
			return;
		}

		ItemStack result = BookRefine.combine(left, right);
		menu.getSlot(AnvilMenu.RESULT_SLOT).set(result);
		this.modStellaSpells$setRepairItemCountCost(0);
		this.modStellaSpells$imbueCost().set(result.isEmpty() ? 0 : BookRefine.anvilCost(left));
		ci.cancel();
	}

	@Inject(method = "onTake", at = @At("HEAD"))
	private void modStellaSpells$giveExtractedBook(
		final Player player, final ItemStack taken, final CallbackInfo ci
	) {
		if (this.modStellaSpells$pendingExtractedBook.isEmpty()) {
			return;
		}

		ItemStack bookToGive = this.modStellaSpells$pendingExtractedBook.copy();
		String spellName = bookToGive.getHoverName().getString();
		String itemName = this.modStellaSpells$pendingExtractedItemName;
		this.modStellaSpells$pendingExtractedBook = ItemStack.EMPTY;
		this.modStellaSpells$pendingExtractedItemName = "";

		if (!(player instanceof ServerPlayer serverPlayer)) {
			return;
		}
		if (!SpellImbue.spendEmeralds(serverPlayer, SpellImbue.EXTRACT_EMERALD_COST)) {
			return;
		}

		if (!serverPlayer.getInventory().add(bookToGive) && !bookToGive.isEmpty()) {
			serverPlayer.spawnAtLocation(serverPlayer.level(), bookToGive);
		}
		serverPlayer.level().playSound(
			null,
			serverPlayer.getX(), serverPlayer.getY(), serverPlayer.getZ(),
			SoundEvents.ENCHANTMENT_TABLE_USE,
			SoundSource.PLAYERS,
			1.0F,
			1.0F
		);
		serverPlayer.sendSystemMessage(
			Component.literal("Extracted " + spellName + " from " + itemName + "! (-" + SpellImbue.EXTRACT_EMERALD_COST + " Emeralds)")
				.withStyle(ChatFormatting.AQUA),
			true
		);
	}
}
