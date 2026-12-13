package com.stella.spells;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;

/** Manages active 3D cast magic circles and held-spellbook circles on the client. */
final class MagicCircleManager {
	static final float HELD_RADIUS = 0.9F;
	static final int FADE_IN_TICKS = 5;
	static final int FADE_OUT_TICKS = 10;
	private static final int MAX_ACTIVE_CIRCLES = 128;

	private static final List<ActiveCircle> ACTIVE = new ArrayList<>();
	private static final Map<UUID, HeldCircle> HELD = new HashMap<>();

	private MagicCircleManager() {
	}

	static void register() {
		ClientPlayNetworking.registerGlobalReceiver(
			MagicCirclePayload.TYPE,
			(payload, context) -> context.client().execute(() -> addCastCircle(payload))
		);
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> clear());
		ClientTickEvents.END_CLIENT_TICK.register(MagicCircleManager::tick);
	}

	private static void addCastCircle(final MagicCirclePayload payload) {
		if (ACTIVE.size() >= MAX_ACTIVE_CIRCLES) {
			ACTIVE.remove(0);
		}
		ACTIVE.add(new ActiveCircle(
			payload.spellId(),
			payload.x(),
			payload.y(),
			payload.z(),
			Math.max(0.25F, payload.radius()),
			payload.color(),
			Math.max(1, payload.durationTicks()),
			payload.anchorEntityId()
		));
	}

	private static void clear() {
		ACTIVE.clear();
		HELD.clear();
	}

	private static void tick(final Minecraft minecraft) {
		if (minecraft.level == null) {
			clear();
			return;
		}
		if (minecraft.isPaused()) {
			return;
		}
		for (Iterator<ActiveCircle> it = ACTIVE.iterator(); it.hasNext(); ) {
			ActiveCircle circle = it.next();
			circle.ageTicks++;
			if (circle.ageTicks >= circle.durationTicks) {
				it.remove();
			}
		}
		tickHeldCircles(minecraft);
	}

	private static void tickHeldCircles(final Minecraft minecraft) {
		for (HeldCircle circle : HELD.values()) {
			circle.seenThisTick = false;
		}
		for (AbstractClientPlayer player : minecraft.level.players()) {
			if (!player.isAlive() || player.isSpectator()) {
				continue;
			}
			SpellbookItem book = heldBook(player);
			if (book == null) {
				continue;
			}
			Identifier spellId = book.definition().id();
			int color = SpellVisuals.heldIconColor(spellId);
			HeldCircle circle = HELD.computeIfAbsent(
				player.getUUID(),
				id -> new HeldCircle(player.getId(), spellId.getPath(), color)
			);
			circle.entityId = player.getId();
			circle.spellId = spellId.getPath();
			circle.color = color;
			circle.seenThisTick = true;
			circle.ageTicks++;
			circle.fadeTicks = Math.min(FADE_IN_TICKS, circle.fadeTicks + 1);
			circle.fadeOutTicks = 0;
		}
		for (Iterator<HeldCircle> it = HELD.values().iterator(); it.hasNext(); ) {
			HeldCircle circle = it.next();
			if (!circle.seenThisTick) {
				circle.ageTicks++;
				circle.fadeOutTicks++;
				if (circle.fadeOutTicks >= FADE_OUT_TICKS) {
					it.remove();
				}
			}
		}
	}

	private static SpellbookItem heldBook(final AbstractClientPlayer player) {
		if (player.getMainHandItem().getItem() instanceof SpellbookItem book) {
			return book;
		}
		return player.getOffhandItem().getItem() instanceof SpellbookItem book ? book : null;
	}

	static List<ActiveCircle> activeCircles() {
		return ACTIVE;
	}

	static Iterable<HeldCircle> heldCircles() {
		return HELD.values();
	}

	static final class ActiveCircle {
		final String spellId;
		final double x;
		final double y;
		final double z;
		final float radius;
		final int color;
		final int durationTicks;
		final int anchorEntityId;
		int ageTicks;

		ActiveCircle(
			final String spellId, final double x, final double y, final double z,
			final float radius, final int color, final int durationTicks, final int anchorEntityId
		) {
			this.spellId = spellId;
			this.x = x;
			this.y = y;
			this.z = z;
			this.radius = radius;
			this.color = color;
			this.durationTicks = durationTicks;
			this.anchorEntityId = anchorEntityId;
		}

		float alphaFactor(final float partialTick) {
			float age = this.ageTicks + partialTick;
			float fadeIn = Mth.clamp(age / FADE_IN_TICKS, 0.0F, 1.0F);
			float remaining = this.durationTicks - age;
			float fadeOut = Mth.clamp(remaining / FADE_OUT_TICKS, 0.0F, 1.0F);
			return Math.min(fadeIn, fadeOut);
		}
	}

	static final class HeldCircle {
		int entityId;
		String spellId;
		int color;
		int ageTicks;
		int fadeTicks;
		int fadeOutTicks;
		boolean seenThisTick;

		HeldCircle(final int entityId, final String spellId, final int color) {
			this.entityId = entityId;
			this.spellId = spellId;
			this.color = color;
		}

		float alphaFactor(final float partialTick) {
			if (!this.seenThisTick) {
				float out = 1.0F - (this.fadeOutTicks + partialTick) / FADE_OUT_TICKS;
				return Mth.clamp(out, 0.0F, 1.0F);
			}
			float in = (this.fadeTicks + partialTick) / FADE_IN_TICKS;
			return Mth.clamp(in, 0.0F, 1.0F);
		}
	}
}
