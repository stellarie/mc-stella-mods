package com.stella.spells;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/** Manages active transient 3D spell VFX on the client. */
final class SpellEffectManager {
	private static final int MAX_ACTIVE_EFFECTS = 128;
	private static final List<ActiveEffect> ACTIVE = new ArrayList<>();

	private SpellEffectManager() {
	}

	static void register() {
		ClientPlayNetworking.registerGlobalReceiver(
			SpellEffectPayload.TYPE,
			(payload, context) -> context.client().execute(() -> addEffect(payload))
		);
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> clear());
		ClientTickEvents.END_CLIENT_TICK.register(SpellEffectManager::tick);
	}

	private static void addEffect(final SpellEffectPayload payload) {
		if (ACTIVE.size() >= MAX_ACTIVE_EFFECTS) {
			ACTIVE.remove(0);
		}
		ACTIVE.add(new ActiveEffect(
			payload.kind(),
			payload.spellId(),
			new Vec3(payload.startX(), payload.startY(), payload.startZ()),
			new Vec3(payload.endX(), payload.endY(), payload.endZ()),
			Math.max(0.1F, payload.radius()),
			payload.color(),
			Math.max(1, payload.durationTicks()),
			payload.seed()
		));
	}

	private static void clear() {
		ACTIVE.clear();
	}

	private static void tick(final Minecraft minecraft) {
		if (minecraft.level == null) {
			clear();
			return;
		}
		if (minecraft.isPaused()) {
			return;
		}
		for (Iterator<ActiveEffect> it = ACTIVE.iterator(); it.hasNext(); ) {
			ActiveEffect effect = it.next();
			effect.ageTicks++;
			if (effect.ageTicks >= effect.durationTicks) {
				it.remove();
			}
		}
	}

	static List<ActiveEffect> activeEffects() {
		return ACTIVE;
	}

	static final class ActiveEffect {
		final byte kind;
		final String spellId;
		final Vec3 start;
		final Vec3 end;
		final float radius;
		final int color;
		final int durationTicks;
		final int seed;
		int ageTicks;

		ActiveEffect(
			final byte kind,
			final String spellId,
			final Vec3 start,
			final Vec3 end,
			final float radius,
			final int color,
			final int durationTicks,
			final int seed
		) {
			this.kind = kind;
			this.spellId = spellId;
			this.start = start;
			this.end = end;
			this.radius = radius;
			this.color = color;
			this.durationTicks = durationTicks;
			this.seed = seed;
		}

		float progress(final float partialTick) {
			return Mth.clamp((this.ageTicks + partialTick) / this.durationTicks, 0.0F, 1.0F);
		}

		float ageSeconds(final float partialTick) {
			return (this.ageTicks + partialTick) / 20.0F;
		}
	}
}
