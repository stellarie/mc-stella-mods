package com.stella.rpg.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.stella.rpg.StellaRpg;
import com.stella.rpg.job.WardVisualPayload;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/** Renders 6 orbiting hexagonal astral ward plates and shatter bursts for Mage Arcane Ward. */
@Environment(EnvType.CLIENT)
final class ArcaneWardRenderer {
	private static final int PLATE_COUNT = 6;
	private static final float ORBIT_RADIUS = 0.95F;
	private static final float SHATTER_END_RADIUS = 2.2F;
	private static final int SHATTER_DURATION = 10;
	private static final int STALE_TICKS = 40;
	private static final float ORBIT_DEG_PER_SEC = 36.0F;
	private static final float TORSO_HEIGHT_RATIO = 0.52F;
	private static final float PLATE_HALF_WIDTH = 0.24F;
	private static final float PLATE_HALF_HEIGHT = 0.28F;
	private static final float BOB_AMPLITUDE = 0.06F;
	private static final float BOB_SPEED = 3.0F;

	private static final int WARD_TINT = 0xD8F8FF;
	private static final int SHATTER_IVORY = 0xF5FDFF;
	private static final int SHATTER_CYAN = 0x5CE6FF;

	private static final Identifier TEX_PLATE = StellaRpg.id("textures/effect/ward/hex_plate.png");
	private static final Identifier TEX_SHATTER = StellaRpg.id("textures/effect/ward/hex_shatter.png");

	private static final Map<Integer, WardState> ACTIVE = new ConcurrentHashMap<>();
	private static final Map<Integer, ShatterState> SHATTERS = new ConcurrentHashMap<>();

	private static final class WardState {
		int ageTicks;
		int ticksSinceRefresh;

		WardState refresh() {
			this.ticksSinceRefresh = 0;
			return this;
		}
	}

	private static final class ShatterState {
		final float startAngleDeg;
		int ageTicks;

		ShatterState(final float startAngleDeg) {
			this.startAngleDeg = startAngleDeg;
		}
	}

	private ArcaneWardRenderer() {
	}

	static void register() {
		ClientPlayNetworking.registerGlobalReceiver(
			WardVisualPayload.TYPE,
			(payload, context) -> context.client().execute(() -> handlePayload(payload))
		);
		ClientTickEvents.END_CLIENT_TICK.register(ArcaneWardRenderer::tick);
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> clear());
		LevelRenderEvents.COLLECT_SUBMITS.register(ArcaneWardRenderer::submit);
	}

	private static void handlePayload(final WardVisualPayload payload) {
		int id = payload.entityId();
		if (payload.shatter()) {
			WardState prev = ACTIVE.remove(id);
			float startAngle = prev != null ? (prev.ageTicks / 20.0F) * ORBIT_DEG_PER_SEC : 0.0F;
			SHATTERS.put(id, new ShatterState(startAngle));
			return;
		}
		if (payload.active()) {
			ACTIVE.compute(id, (key, existing) -> existing == null ? new WardState() : existing.refresh());
		} else {
			ACTIVE.remove(id);
		}
	}

	private static void tick(final Minecraft client) {
		if (client.level == null) {
			clear();
			return;
		}
		if (client.isPaused()) {
			return;
		}
		ACTIVE.entrySet().removeIf(entry -> {
			WardState state = entry.getValue();
			state.ageTicks++;
			state.ticksSinceRefresh++;
			if (state.ticksSinceRefresh > STALE_TICKS) {
				return true;
			}
			Entity entity = client.level.getEntity(entry.getKey());
			return entity == null || !entity.isAlive();
		});
		SHATTERS.entrySet().removeIf(entry -> {
			ShatterState state = entry.getValue();
			state.ageTicks++;
			return state.ageTicks >= SHATTER_DURATION;
		});
	}

	private static void clear() {
		ACTIVE.clear();
		SHATTERS.clear();
	}

	private static void submit(final LevelRenderContext context) {
		Minecraft minecraft = Minecraft.getInstance();
		if (minecraft.level == null || (ACTIVE.isEmpty() && SHATTERS.isEmpty())) {
			return;
		}
		CameraRenderState camera = context.levelState().cameraRenderState;
		float partial = minecraft.getDeltaTracker().getGameTimeDeltaPartialTick(false);
		PoseStack poseStack = context.poseStack();
		SubmitNodeCollector collector = context.submitNodeCollector();
		boolean firstPerson = minecraft.options.getCameraType().isFirstPerson();

		for (Map.Entry<Integer, WardState> entry : ACTIVE.entrySet()) {
			Entity entity = minecraft.level.getEntity(entry.getKey());
			if (entity == null || !entity.isAlive()) {
				continue;
			}
			if (firstPerson && entity == minecraft.player) {
				continue;
			}
			WardState state = entry.getValue();
			Vec3 center = torsoCenter(entity, partial);
			float ageSeconds = (state.ageTicks + partial) / 20.0F;
			float baseAngleDeg = ageSeconds * ORBIT_DEG_PER_SEC;
			float pulse = 0.82F + 0.14F * Mth.sin(ageSeconds * 3.5F);
			renderPlates(poseStack, collector, camera, center, TEX_PLATE, ORBIT_RADIUS, baseAngleDeg, ageSeconds, WARD_TINT, pulse, 1.0F, true);
		}

		for (Map.Entry<Integer, ShatterState> entry : SHATTERS.entrySet()) {
			Entity entity = minecraft.level.getEntity(entry.getKey());
			if (entity == null) {
				continue;
			}
			if (firstPerson && entity == minecraft.player) {
				continue;
			}
			ShatterState state = entry.getValue();
			float progress = Mth.clamp((state.ageTicks + partial) / (float) SHATTER_DURATION, 0.0F, 1.0F);
			float alpha = (1.0F - progress) * (1.0F - progress * 0.35F);
			if (alpha <= 0.005F) {
				continue;
			}
			float eased = 1.0F - (1.0F - progress) * (1.0F - progress);
			float radius = Mth.lerp(eased, ORBIT_RADIUS, SHATTER_END_RADIUS);
			float angleDeg = state.startAngleDeg + progress * 24.0F;
			int color = lerpColor(SHATTER_IVORY, SHATTER_CYAN, progress);
			float scale = Mth.lerp(eased, 1.05F, 1.35F);
			Vec3 center = torsoCenter(entity, partial);
			renderPlates(poseStack, collector, camera, center, TEX_SHATTER, radius, angleDeg, 0.0F, color, alpha, scale, false);
		}
	}

	private static Vec3 torsoCenter(final Entity entity, final float partial) {
		return new Vec3(
			Mth.lerp(partial, entity.xOld, entity.getX()),
			Mth.lerp(partial, entity.yOld, entity.getY()) + entity.getBbHeight() * TORSO_HEIGHT_RATIO,
			Mth.lerp(partial, entity.zOld, entity.getZ())
		);
	}

	private static void renderPlates(
		final PoseStack poseStack,
		final SubmitNodeCollector collector,
		final CameraRenderState camera,
		final Vec3 center,
		final Identifier texture,
		final float radius,
		final float baseAngleDeg,
		final float ageSeconds,
		final int rgb,
		final float alpha,
		final float scale,
		final boolean bobbing
	) {
		int a = Mth.clamp((int) (alpha * 255.0F), 0, 255);
		if (a <= 0) {
			return;
		}
		int r = (rgb >> 16) & 0xFF;
		int g = (rgb >> 8) & 0xFF;
		int b = rgb & 0xFF;
		float halfW = PLATE_HALF_WIDTH * scale;
		float halfH = PLATE_HALF_HEIGHT * scale;

		Vec3 rel = center.subtract(camera.pos);
		poseStack.pushPose();
		poseStack.translate(rel.x, rel.y, rel.z);

		for (int i = 0; i < PLATE_COUNT; i++) {
			float angleRad = (float) Math.toRadians(baseAngleDeg + i * (360.0F / PLATE_COUNT));
			float px = Mth.cos(angleRad) * radius;
			float pz = Mth.sin(angleRad) * radius;
			float py = bobbing ? BOB_AMPLITUDE * Mth.sin(ageSeconds * BOB_SPEED + i * (Mth.TWO_PI / PLATE_COUNT)) : 0.0F;

			poseStack.pushPose();
			poseStack.translate(px, py, pz);
			// Face radially outward from the torso center.
			poseStack.last().pose().rotateY((float) (Math.PI * 0.5 - angleRad));
			collector.submitCustomGeometry(
				poseStack,
				RenderTypes.entityTranslucent(texture),
				(pose, consumer) -> emitPlate(pose, consumer, halfW, halfH, r, g, b, a)
			);
			poseStack.popPose();
		}

		poseStack.popPose();
	}

	private static void emitPlate(
		final PoseStack.Pose pose,
		final VertexConsumer consumer,
		final float halfW,
		final float halfH,
		final int r, final int g, final int b, final int a
	) {
		// Outward-facing side (+Z)
		consumer.addVertex(pose, -halfW, halfH, 0.0F).setColor(r, g, b, a).setUv(0.0F, 0.0F)
			.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 0.0F, 1.0F);
		consumer.addVertex(pose, -halfW, -halfH, 0.0F).setColor(r, g, b, a).setUv(0.0F, 1.0F)
			.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 0.0F, 1.0F);
		consumer.addVertex(pose, halfW, -halfH, 0.0F).setColor(r, g, b, a).setUv(1.0F, 1.0F)
			.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 0.0F, 1.0F);
		consumer.addVertex(pose, halfW, halfH, 0.0F).setColor(r, g, b, a).setUv(1.0F, 0.0F)
			.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 0.0F, 1.0F);

		// Inward-facing side (-Z) so plates are visible from all camera angles
		consumer.addVertex(pose, halfW, halfH, 0.0F).setColor(r, g, b, a).setUv(1.0F, 0.0F)
			.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 0.0F, -1.0F);
		consumer.addVertex(pose, halfW, -halfH, 0.0F).setColor(r, g, b, a).setUv(1.0F, 1.0F)
			.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 0.0F, -1.0F);
		consumer.addVertex(pose, -halfW, -halfH, 0.0F).setColor(r, g, b, a).setUv(0.0F, 1.0F)
			.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 0.0F, -1.0F);
		consumer.addVertex(pose, -halfW, halfH, 0.0F).setColor(r, g, b, a).setUv(0.0F, 0.0F)
			.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 0.0F, -1.0F);
	}

	private static int lerpColor(final int from, final int to, final float t) {
		int r = Mth.clamp((int) Mth.lerp(t, (from >> 16) & 0xFF, (to >> 16) & 0xFF), 0, 255);
		int g = Mth.clamp((int) Mth.lerp(t, (from >> 8) & 0xFF, (to >> 8) & 0xFF), 0, 255);
		int b = Mth.clamp((int) Mth.lerp(t, from & 0xFF, to & 0xFF), 0, 255);
		return (r << 16) | (g << 8) | b;
	}
}
