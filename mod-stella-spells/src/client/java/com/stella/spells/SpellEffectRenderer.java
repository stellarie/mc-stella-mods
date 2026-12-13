package com.stella.spells;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.Random;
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
import net.minecraft.world.phys.Vec3;

/** Renders active 3D spell VFX (beams, chains, flares, pillars, shockwaves) as illuminated geometry. */
final class SpellEffectRenderer {
	private static final int CORE_IVORY = 0xFFF7E2;
	private static final double CHAIN_MAX_DISPLACEMENT = 0.35;

	private static final Identifier TEX_BEAM_CORE = tex("textures/effect/vfx/beam_core.png");
	private static final Identifier TEX_BEAM_BODY = tex("textures/effect/vfx/beam_body.png");
	private static final Identifier TEX_BEAM_HALO = tex("textures/effect/vfx/beam_halo.png");
	private static final Identifier TEX_LIGHTNING_ARC = tex("textures/effect/vfx/lightning_arc.png");
	private static final Identifier TEX_STAR_FLARE = tex("textures/effect/vfx/star_flare.png");
	private static final Identifier TEX_RUNE_PILLAR = tex("textures/effect/vfx/rune_pillar.png");
	private static final Identifier TEX_SHOCKWAVE_RING = tex("textures/effect/vfx/shockwave_ring.png");

	private SpellEffectRenderer() {
	}

	static void register() {
		LevelRenderEvents.COLLECT_SUBMITS.register(SpellEffectRenderer::submit);
	}

	private static Identifier tex(final String path) {
		return Identifier.fromNamespaceAndPath(Spellbooks.MOD_ID, path);
	}

	static void submit(final LevelRenderContext context) {
		Minecraft minecraft = Minecraft.getInstance();
		if (minecraft.level == null) {
			return;
		}
		CameraRenderState camera = context.levelState().cameraRenderState;
		float partial = minecraft.getDeltaTracker().getGameTimeDeltaPartialTick(false);
		PoseStack poseStack = context.poseStack();
		SubmitNodeCollector collector = context.submitNodeCollector();

		for (SpellEffectManager.ActiveEffect effect : SpellEffectManager.activeEffects()) {
			float progress = effect.progress(partial);
			if (progress >= 1.0F) {
				continue;
			}
			float ageSeconds = effect.ageSeconds(partial);
			switch (effect.kind) {
				case SpellEffectPayload.KIND_BEAM ->
					renderBeam(poseStack, collector, camera, effect, progress, ageSeconds);
				case SpellEffectPayload.KIND_CHAIN ->
					renderChain(poseStack, collector, camera, effect, progress);
				case SpellEffectPayload.KIND_FLARE ->
					renderFlare(poseStack, collector, camera, effect.start, effect.radius, effect.color, progress);
				case SpellEffectPayload.KIND_PILLAR ->
					renderPillar(poseStack, collector, camera, effect, progress);
				case SpellEffectPayload.KIND_SHOCKWAVE ->
					renderShockwave(poseStack, collector, camera, effect, progress);
				default -> {
				}
			}
		}
	}

	private static void renderBeam(
		final PoseStack poseStack,
		final SubmitNodeCollector collector,
		final CameraRenderState camera,
		final SpellEffectManager.ActiveEffect effect,
		final float progress,
		final float ageSeconds
	) {
		Vec3 start = effect.start.subtract(camera.pos);
		Vec3 end = effect.end.subtract(camera.pos);
		Vec3 delta = end.subtract(start);
		double length = delta.length();
		if (length < 1.0E-4) {
			return;
		}
		Vec3 dir = delta.scale(1.0 / length);
		Vec3 mid = start.add(delta.scale(0.5));
		Vec3 camSide = cameraSide(dir, mid);
		Vec3 perpA = arbitraryPerp(dir);
		Vec3 perpB = dir.cross(perpA).normalize();

		float widthScale = progress > 0.8F ? Mth.clamp((1.0F - progress) / 0.2F, 0.0F, 1.0F) : 1.0F;
		float alphaScale = progress > 0.75F ? Mth.clamp((1.0F - progress) / 0.25F, 0.0F, 1.0F) : 1.0F;
		float w = Math.max(0.25F, effect.radius) * widthScale;

		float scrollDir = "soul_siphon".equals(effect.spellId) ? -1.0F : 1.0F;
		float v0 = ageSeconds * 3.5F * scrollDir;
		float v1 = v0 + (float) Math.max(1.0, length * 0.5);

		// Layer 1: camera-facing core
		submitRibbon(poseStack, collector, TEX_BEAM_CORE, start, end, camSide, 0.045F * w, CORE_IVORY, 0.95F * alphaScale, v0, v1);
		// Layer 2: crossed body ribbons
		submitRibbon(poseStack, collector, TEX_BEAM_BODY, start, end, perpA, 0.13F * w, effect.color, 0.80F * alphaScale, v0, v1);
		submitRibbon(poseStack, collector, TEX_BEAM_BODY, start, end, perpB, 0.13F * w, effect.color, 0.80F * alphaScale, v0, v1);
		// Layer 3: camera-facing outer halo
		submitRibbon(poseStack, collector, TEX_BEAM_HALO, start, end, camSide, 0.32F * w, effect.color, 0.42F * alphaScale, v0, v1);
		// End-point star flare
		renderFlare(poseStack, collector, camera, effect.end, 0.24F * w, effect.color, progress);
	}

	private static void renderChain(
		final PoseStack poseStack,
		final SubmitNodeCollector collector,
		final CameraRenderState camera,
		final SpellEffectManager.ActiveEffect effect,
		final float progress
	) {
		Vec3 start = effect.start.subtract(camera.pos);
		Vec3 end = effect.end.subtract(camera.pos);
		Vec3 delta = end.subtract(start);
		double length = delta.length();
		if (length < 1.0E-4) {
			return;
		}
		Vec3 dir = delta.scale(1.0 / length);
		Vec3 perpA = arbitraryPerp(dir);
		Vec3 perpB = dir.cross(perpA).normalize();

		int segments = Mth.clamp((int) Math.ceil(length * 1.5), 6, 24);
		long jitterSeed = effect.seed ^ ((effect.ageTicks / 2) * 0x9E3779B9L);
		Random random = new Random(jitterSeed);

		Vec3[] points = new Vec3[segments + 1];
		points[0] = start;
		points[segments] = end;
		double maxDisp = Math.min(CHAIN_MAX_DISPLACEMENT, Math.max(0.15, effect.radius));
		for (int i = 1; i < segments; i++) {
			double u = (double) i / segments;
			double envelope = Math.sin(Math.PI * u);
			double offA = (random.nextDouble() * 2.0 - 1.0) * maxDisp * envelope;
			double offB = (random.nextDouble() * 2.0 - 1.0) * maxDisp * envelope;
			points[i] = start.add(delta.scale(u)).add(perpA.scale(offA)).add(perpB.scale(offB));
		}

		float alpha = progress > 0.7F ? Mth.clamp((1.0F - progress) / 0.3F, 0.0F, 1.0F) : 1.0F;
		float halfWidth = 0.09F * (progress > 0.8F ? (1.0F - progress) / 0.2F : 1.0F);
		int a = Mth.clamp((int) (alpha * 235.0F), 0, 255);
		if (a <= 0 || halfWidth <= 0.002F) {
			return;
		}
		int r = (effect.color >> 16) & 0xFF;
		int g = (effect.color >> 8) & 0xFF;
		int b = effect.color & 0xFF;

		collector.submitCustomGeometry(
			poseStack,
			RenderTypes.entityTranslucent(TEX_LIGHTNING_ARC),
			(pose, consumer) -> {
				for (int i = 0; i < segments; i++) {
					Vec3 p0 = points[i];
					Vec3 p1 = points[i + 1];
					Vec3 segDir = p1.subtract(p0);
					double segLen = segDir.length();
					if (segLen < 1.0E-4) {
						continue;
					}
					Vec3 side = cameraSide(segDir.scale(1.0 / segLen), p0.add(segDir.scale(0.5)));
					emitDoubleSidedRibbon(pose, consumer, p0, p1, side, halfWidth, r, g, b, a, 0.0F, 1.0F);
				}
			}
		);
	}

	private static void renderFlare(
		final PoseStack poseStack,
		final SubmitNodeCollector collector,
		final CameraRenderState camera,
		final Vec3 worldPos,
		final float baseRadius,
		final int color,
		final float progress
	) {
		float popIn = Mth.clamp(progress / 0.2F, 0.0F, 1.0F);
		float fadeOut = Mth.clamp((1.0F - progress) / 0.8F, 0.0F, 1.0F);
		float scale = baseRadius * (0.45F + 0.55F * popIn) * (0.75F + 0.25F * fadeOut);
		int a = Mth.clamp((int) (fadeOut * 240.0F), 0, 255);
		if (a <= 0 || scale <= 0.01F) {
			return;
		}
		int r = (color >> 16) & 0xFF;
		int g = (color >> 8) & 0xFF;
		int b = color & 0xFF;

		Vec3 rel = worldPos.subtract(camera.pos);
		poseStack.pushPose();
		poseStack.translate(rel.x, rel.y, rel.z);
		collector.submitCustomGeometry(
			poseStack,
			RenderTypes.entityTranslucent(TEX_STAR_FLARE),
			(pose, consumer) -> {
				emitCrossedQuad(pose, consumer, scale, r, g, b, a, 1.0F, 0.0F, 0.0F, 0.0F, 1.0F, 0.0F);
				emitCrossedQuad(pose, consumer, scale, r, g, b, a, 0.0F, 0.0F, 1.0F, 0.0F, 1.0F, 0.0F);
				emitCrossedQuad(pose, consumer, scale, r, g, b, a, 1.0F, 0.0F, 0.0F, 0.0F, 0.0F, 1.0F);
			}
		);
		poseStack.popPose();
	}

	private static void renderPillar(
		final PoseStack poseStack,
		final SubmitNodeCollector collector,
		final CameraRenderState camera,
		final SpellEffectManager.ActiveEffect effect,
		final float progress
	) {
		float rise = Mth.clamp(progress / 0.25F, 0.0F, 1.0F);
		float fadeOut = progress > 0.6F ? Mth.clamp((1.0F - progress) / 0.4F, 0.0F, 1.0F) : 1.0F;
		int a = Mth.clamp((int) (fadeOut * 225.0F), 0, 255);
		if (a <= 0) {
			return;
		}
		int r = (effect.color >> 16) & 0xFF;
		int g = (effect.color >> 8) & 0xFF;
		int b = effect.color & 0xFF;

		float halfWidth = Math.max(0.35F, effect.radius * 0.45F);
		float height = Math.max(1.0F, effect.radius * 2.5F) * rise;
		Vec3 rel = effect.start.subtract(camera.pos);

		poseStack.pushPose();
		poseStack.translate(rel.x, rel.y, rel.z);
		collector.submitCustomGeometry(
			poseStack,
			RenderTypes.entityTranslucent(TEX_RUNE_PILLAR),
			(pose, consumer) -> {
				emitVerticalPlane(pose, consumer, halfWidth, height, r, g, b, a, 1.0F, 0.0F);
				emitVerticalPlane(pose, consumer, halfWidth, height, r, g, b, a, 0.0F, 1.0F);
			}
		);
		poseStack.popPose();
	}

	private static void renderShockwave(
		final PoseStack poseStack,
		final SubmitNodeCollector collector,
		final CameraRenderState camera,
		final SpellEffectManager.ActiveEffect effect,
		final float progress
	) {
		float eased = 1.0F - (1.0F - progress) * (1.0F - progress);
		float halfSize = effect.radius * (0.25F + 0.75F * eased);
		float alpha = Mth.clamp(1.0F - progress, 0.0F, 1.0F);
		int a = Mth.clamp((int) (alpha * 220.0F), 0, 255);
		if (a <= 0 || halfSize <= 0.01F) {
			return;
		}
		int r = (effect.color >> 16) & 0xFF;
		int g = (effect.color >> 8) & 0xFF;
		int b = effect.color & 0xFF;

		Vec3 rel = effect.start.subtract(camera.pos);
		poseStack.pushPose();
		poseStack.translate(rel.x, rel.y + 0.04, rel.z);
		collector.submitCustomGeometry(
			poseStack,
			RenderTypes.entityTranslucent(TEX_SHOCKWAVE_RING),
			(pose, consumer) -> emitHorizontalQuad(pose, consumer, halfSize, r, g, b, a)
		);
		poseStack.popPose();
	}

	private static void submitRibbon(
		final PoseStack poseStack,
		final SubmitNodeCollector collector,
		final Identifier texture,
		final Vec3 start,
		final Vec3 end,
		final Vec3 side,
		final float halfWidth,
		final int rgb,
		final float alpha,
		final float v0,
		final float v1
	) {
		int a = Mth.clamp((int) (alpha * 255.0F), 0, 255);
		if (a <= 0 || halfWidth <= 0.001F) {
			return;
		}
		int r = (rgb >> 16) & 0xFF;
		int g = (rgb >> 8) & 0xFF;
		int b = rgb & 0xFF;

		collector.submitCustomGeometry(
			poseStack,
			RenderTypes.entityTranslucent(texture),
			(pose, consumer) -> emitDoubleSidedRibbon(pose, consumer, start, end, side, halfWidth, r, g, b, a, v0, v1)
		);
	}

	private static void emitDoubleSidedRibbon(
		final PoseStack.Pose pose,
		final VertexConsumer consumer,
		final Vec3 p0,
		final Vec3 p1,
		final Vec3 side,
		final float halfWidth,
		final int r, final int g, final int b, final int a,
		final float v0, final float v1
	) {
		float sx = (float) (side.x * halfWidth);
		float sy = (float) (side.y * halfWidth);
		float sz = (float) (side.z * halfWidth);

		float x0 = (float) p0.x;
		float y0 = (float) p0.y;
		float z0 = (float) p0.z;
		float x1 = (float) p1.x;
		float y1 = (float) p1.y;
		float z1 = (float) p1.z;

		// Front face
		consumer.addVertex(pose, x0 - sx, y0 - sy, z0 - sz).setColor(r, g, b, a).setUv(0.0F, v0)
			.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
		consumer.addVertex(pose, x1 - sx, y1 - sy, z1 - sz).setColor(r, g, b, a).setUv(0.0F, v1)
			.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
		consumer.addVertex(pose, x1 + sx, y1 + sy, z1 + sz).setColor(r, g, b, a).setUv(1.0F, v1)
			.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
		consumer.addVertex(pose, x0 + sx, y0 + sy, z0 + sz).setColor(r, g, b, a).setUv(1.0F, v0)
			.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);

		// Back face
		consumer.addVertex(pose, x0 + sx, y0 + sy, z0 + sz).setColor(r, g, b, a).setUv(1.0F, v0)
			.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
		consumer.addVertex(pose, x1 + sx, y1 + sy, z1 + sz).setColor(r, g, b, a).setUv(1.0F, v1)
			.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
		consumer.addVertex(pose, x1 - sx, y1 - sy, z1 - sz).setColor(r, g, b, a).setUv(0.0F, v1)
			.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
		consumer.addVertex(pose, x0 - sx, y0 - sy, z0 - sz).setColor(r, g, b, a).setUv(0.0F, v0)
			.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
	}

	private static void emitCrossedQuad(
		final PoseStack.Pose pose,
		final VertexConsumer consumer,
		final float half,
		final int r, final int g, final int b, final int a,
		final float ux, final float uy, final float uz,
		final float vx, final float vy, final float vz
	) {
		float ax = (-ux - vx) * half, ay = (-uy - vy) * half, az = (-uz - vz) * half;
		float bx = (-ux + vx) * half, by = (-uy + vy) * half, bz = (-uz + vz) * half;
		float cx = (ux + vx) * half, cy = (uy + vy) * half, cz = (uz + vz) * half;
		float dx = (ux - vx) * half, dy = (uy - vy) * half, dz = (uz - vz) * half;

		consumer.addVertex(pose, ax, ay, az).setColor(r, g, b, a).setUv(0.0F, 0.0F)
			.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
		consumer.addVertex(pose, bx, by, bz).setColor(r, g, b, a).setUv(0.0F, 1.0F)
			.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
		consumer.addVertex(pose, cx, cy, cz).setColor(r, g, b, a).setUv(1.0F, 1.0F)
			.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
		consumer.addVertex(pose, dx, dy, dz).setColor(r, g, b, a).setUv(1.0F, 0.0F)
			.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);

		consumer.addVertex(pose, dx, dy, dz).setColor(r, g, b, a).setUv(1.0F, 0.0F)
			.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
		consumer.addVertex(pose, cx, cy, cz).setColor(r, g, b, a).setUv(1.0F, 1.0F)
			.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
		consumer.addVertex(pose, bx, by, bz).setColor(r, g, b, a).setUv(0.0F, 1.0F)
			.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
		consumer.addVertex(pose, ax, ay, az).setColor(r, g, b, a).setUv(0.0F, 0.0F)
			.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
	}

	private static void emitVerticalPlane(
		final PoseStack.Pose pose,
		final VertexConsumer consumer,
		final float halfWidth,
		final float height,
		final int r, final int g, final int b, final int a,
		final float axisX, final float axisZ
	) {
		float x0 = -axisX * halfWidth;
		float z0 = -axisZ * halfWidth;
		float x1 = axisX * halfWidth;
		float z1 = axisZ * halfWidth;

		consumer.addVertex(pose, x0, 0.0F, z0).setColor(r, g, b, a).setUv(0.0F, 1.0F)
			.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
		consumer.addVertex(pose, x0, height, z0).setColor(r, g, b, a).setUv(0.0F, 0.0F)
			.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
		consumer.addVertex(pose, x1, height, z1).setColor(r, g, b, a).setUv(1.0F, 0.0F)
			.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
		consumer.addVertex(pose, x1, 0.0F, z1).setColor(r, g, b, a).setUv(1.0F, 1.0F)
			.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);

		consumer.addVertex(pose, x1, 0.0F, z1).setColor(r, g, b, a).setUv(1.0F, 1.0F)
			.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
		consumer.addVertex(pose, x1, height, z1).setColor(r, g, b, a).setUv(1.0F, 0.0F)
			.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
		consumer.addVertex(pose, x0, height, z0).setColor(r, g, b, a).setUv(0.0F, 0.0F)
			.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
		consumer.addVertex(pose, x0, 0.0F, z0).setColor(r, g, b, a).setUv(0.0F, 1.0F)
			.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
	}

	private static void emitHorizontalQuad(
		final PoseStack.Pose pose,
		final VertexConsumer consumer,
		final float half,
		final int r, final int g, final int b, final int a
	) {
		consumer.addVertex(pose, -half, 0.0F, -half).setColor(r, g, b, a).setUv(0.0F, 0.0F)
			.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
		consumer.addVertex(pose, -half, 0.0F, half).setColor(r, g, b, a).setUv(0.0F, 1.0F)
			.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
		consumer.addVertex(pose, half, 0.0F, half).setColor(r, g, b, a).setUv(1.0F, 1.0F)
			.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
		consumer.addVertex(pose, half, 0.0F, -half).setColor(r, g, b, a).setUv(1.0F, 0.0F)
			.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
	}

	private static Vec3 cameraSide(final Vec3 dir, final Vec3 relMid) {
		Vec3 toCam = relMid.scale(-1.0);
		Vec3 side = dir.cross(toCam);
		if (side.lengthSqr() < 1.0E-6) {
			return arbitraryPerp(dir);
		}
		return side.normalize();
	}

	private static Vec3 arbitraryPerp(final Vec3 dir) {
		Vec3 helper = Math.abs(dir.y) > 0.9 ? new Vec3(1.0, 0.0, 0.0) : new Vec3(0.0, 1.0, 0.0);
		return dir.cross(helper).normalize();
	}
}
