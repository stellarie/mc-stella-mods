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

/** Renders active 3D spell VFX (beams, chains, flares, pillars, shockwaves, soul orbs, crescents) as illuminated geometry. */
final class SpellEffectRenderer {
	private static final int CORE_IVORY = 0xFFF7E2;
	private static final int ORB_CORE_IVORY = 0xFFFDF2;
	private static final int ORB_SHELL_PEARL = 0xDCEBFF;
	private static final double CHAIN_MAX_DISPLACEMENT = 0.35;

	private static final Identifier TEX_BEAM_CORE = tex("textures/effect/vfx/beam_core.png");
	private static final Identifier TEX_BEAM_BODY = tex("textures/effect/vfx/beam_body.png");
	private static final Identifier TEX_BEAM_HALO = tex("textures/effect/vfx/beam_halo.png");
	private static final Identifier TEX_LIGHTNING_ARC = tex("textures/effect/vfx/lightning_arc.png");
	private static final Identifier TEX_STAR_FLARE = tex("textures/effect/vfx/star_flare.png");
	private static final Identifier TEX_RUNE_PILLAR = tex("textures/effect/vfx/rune_pillar.png");
	private static final Identifier TEX_SHOCKWAVE_RING = tex("textures/effect/vfx/shockwave_ring.png");
	private static final Identifier TEX_SOUL_ORB = tex("textures/effect/vfx/soul_orb.png");
	private static final Identifier TEX_CRESCENT = tex("textures/effect/vfx/crescent_blade.png");
	private static final Identifier TEX_SMOKE_DOME = tex("textures/effect/vfx/smoke_dome.png");
	private static final Identifier TEX_NEGATIVE_FIELD_WALL = tex("textures/effect/vfx/negative_field_wall.png");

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
				case SpellEffectPayload.KIND_SOUL_ORB ->
					renderSoulOrb(poseStack, collector, camera, effect, progress);
				case SpellEffectPayload.KIND_CRESCENT ->
					renderCrescent(poseStack, collector, camera, effect, progress);
				case SpellEffectPayload.KIND_SILENT_DOME ->
					renderSilentDome(poseStack, collector, camera, effect, ageSeconds, partial);
				case SpellEffectPayload.KIND_NEGATIVE_FIELD ->
					renderNegativeField(poseStack, collector, camera, effect, ageSeconds, partial);
				case SpellEffectPayload.KIND_SHIELD_PLATES ->
					renderShieldPlates(poseStack, collector, camera, effect, progress, ageSeconds);
				case SpellEffectPayload.KIND_VORTEX_RIBBONS ->
					renderVortexRibbons(poseStack, collector, camera, effect, progress, ageSeconds);
				case SpellEffectPayload.KIND_RAIN_STREAKS ->
					renderRainStreaks(poseStack, collector, camera, effect, progress);
				case SpellEffectPayload.KIND_HALO_RINGS ->
					renderHaloRings(poseStack, collector, camera, effect, progress);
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

		if ("prismatic_ray".equals(effect.spellId)) {
			renderPrismaticBeam(
				poseStack, collector, camera, effect,
				start, delta, length, perpA, perpB,
				w, alphaScale, progress, ageSeconds, v0, v1
			);
			return;
		}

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

	private static void renderPrismaticBeam(
		final PoseStack poseStack,
		final SubmitNodeCollector collector,
		final CameraRenderState camera,
		final SpellEffectManager.ActiveEffect effect,
		final Vec3 start,
		final Vec3 delta,
		final double length,
		final Vec3 perpA,
		final Vec3 perpB,
		final float width,
		final float alphaScale,
		final float progress,
		final float ageSeconds,
		final float v0,
		final float v1
	) {
		int lengthSegments = Mth.clamp((int) Math.ceil(length * 1.5), 4, 24);
		float coreRadius = 0.085F * width;
		float shellRadius = 0.22F * width;
		int coreAlpha = Mth.clamp((int) (0.95F * alphaScale * 255.0F), 0, 255);
		int shellAlpha = Mth.clamp((int) (0.62F * alphaScale * 255.0F), 0, 255);

		// Inner bright white-cyan 6-sided core tube
		if (coreAlpha > 0 && coreRadius > 0.001F) {
			float coreTwist = -ageSeconds * 3.0F;
			collector.submitCustomGeometry(
				poseStack,
				RenderTypes.entityTranslucent(TEX_BEAM_CORE),
				(pose, consumer) -> emitCylinderTube(
					pose, consumer, start, delta, perpA, perpB,
					6, lengthSegments, coreRadius, coreTwist,
					coreAlpha, ageSeconds, v0, v1, false
				)
			);
		}

		// Outer translucent 8-sided rainbow-cycling prism shell
		if (shellAlpha > 0 && shellRadius > 0.001F) {
			float shellTwist = ageSeconds * 2.2F;
			collector.submitCustomGeometry(
				poseStack,
				RenderTypes.entityTranslucent(TEX_BEAM_BODY),
				(pose, consumer) -> emitCylinderTube(
					pose, consumer, start, delta, perpA, perpB,
					8, lengthSegments, shellRadius, shellTwist,
					shellAlpha, ageSeconds, v0, v1, true
				)
			);
		}

		// End-point star flare with live rainbow hue
		int flareColor = hsvToRgb(1.25F - ageSeconds * 1.4F, 0.75F, 1.0F);
		renderFlare(poseStack, collector, camera, effect.end, 0.28F * width, flareColor, progress);
	}

	private static void emitCylinderTube(
		final PoseStack.Pose pose,
		final VertexConsumer consumer,
		final Vec3 start,
		final Vec3 delta,
		final Vec3 perpA,
		final Vec3 perpB,
		final int sides,
		final int lengthSegments,
		final float radius,
		final float angleOffset,
		final int alpha,
		final float ageSeconds,
		final float v0,
		final float v1,
		final boolean rainbow
	) {
		double stepAngle = (Math.PI * 2.0) / sides;
		float[] nx = new float[sides + 1];
		float[] ny = new float[sides + 1];
		float[] nz = new float[sides + 1];
		for (int i = 0; i <= sides; i++) {
			double angle = angleOffset + i * stepAngle;
			double cos = Math.cos(angle);
			double sin = Math.sin(angle);
			nx[i] = (float) (perpA.x * cos + perpB.x * sin);
			ny[i] = (float) (perpA.y * cos + perpB.y * sin);
			nz[i] = (float) (perpA.z * cos + perpB.z * sin);
		}

		for (int s = 0; s < lengthSegments; s++) {
			float t0 = (float) s / lengthSegments;
			float t1 = (float) (s + 1) / lengthSegments;
			float segV0 = Mth.lerp(t0, v0, v1);
			float segV1 = Mth.lerp(t1, v0, v1);

			float cx0 = (float) (start.x + delta.x * t0);
			float cy0 = (float) (start.y + delta.y * t0);
			float cz0 = (float) (start.z + delta.z * t0);
			float cx1 = (float) (start.x + delta.x * t1);
			float cy1 = (float) (start.y + delta.y * t1);
			float cz1 = (float) (start.z + delta.z * t1);

			for (int i = 0; i < sides; i++) {
				float u0 = (float) i / sides;
				float u1 = (float) (i + 1) / sides;

				int rgb00;
				int rgb10;
				int rgb11;
				int rgb01;
				if (rainbow) {
					float sideHue0 = u0 * 0.25F;
					float sideHue1 = u1 * 0.25F;
					rgb00 = hsvToRgb(t0 * 1.25F - ageSeconds * 1.4F + sideHue0, 0.85F, 1.0F);
					rgb10 = hsvToRgb(t1 * 1.25F - ageSeconds * 1.4F + sideHue0, 0.85F, 1.0F);
					rgb11 = hsvToRgb(t1 * 1.25F - ageSeconds * 1.4F + sideHue1, 0.85F, 1.0F);
					rgb01 = hsvToRgb(t0 * 1.25F - ageSeconds * 1.4F + sideHue1, 0.85F, 1.0F);
				} else {
					// Bright white-cyan core with subtle shimmer along length
					float pulse0 = 0.5F + 0.5F * Mth.sin(t0 * 8.0F - ageSeconds * 7.0F);
					float pulse1 = 0.5F + 0.5F * Mth.sin(t1 * 8.0F - ageSeconds * 7.0F);
					int r0 = Mth.clamp((int) Mth.lerp(pulse0, 210.0F, 255.0F), 0, 255);
					int r1 = Mth.clamp((int) Mth.lerp(pulse1, 210.0F, 255.0F), 0, 255);
					rgb00 = (r0 << 16) | 0xFFFF;
					rgb01 = rgb00;
					rgb10 = (r1 << 16) | 0xFFFF;
					rgb11 = rgb10;
				}

				float x00 = cx0 + nx[i] * radius;
				float y00 = cy0 + ny[i] * radius;
				float z00 = cz0 + nz[i] * radius;

				float x10 = cx1 + nx[i] * radius;
				float y10 = cy1 + ny[i] * radius;
				float z10 = cz1 + nz[i] * radius;

				float x11 = cx1 + nx[i + 1] * radius;
				float y11 = cy1 + ny[i + 1] * radius;
				float z11 = cz1 + nz[i + 1] * radius;

				float x01 = cx0 + nx[i + 1] * radius;
				float y01 = cy0 + ny[i + 1] * radius;
				float z01 = cz0 + nz[i + 1] * radius;

				// Outer face
				consumer.addVertex(pose, x00, y00, z00)
					.setColor((rgb00 >> 16) & 0xFF, (rgb00 >> 8) & 0xFF, rgb00 & 0xFF, alpha)
					.setUv(u0, segV0).setOverlay(OverlayTexture.NO_OVERLAY)
					.setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, nx[i], ny[i], nz[i]);
				consumer.addVertex(pose, x10, y10, z10)
					.setColor((rgb10 >> 16) & 0xFF, (rgb10 >> 8) & 0xFF, rgb10 & 0xFF, alpha)
					.setUv(u0, segV1).setOverlay(OverlayTexture.NO_OVERLAY)
					.setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, nx[i], ny[i], nz[i]);
				consumer.addVertex(pose, x11, y11, z11)
					.setColor((rgb11 >> 16) & 0xFF, (rgb11 >> 8) & 0xFF, rgb11 & 0xFF, alpha)
					.setUv(u1, segV1).setOverlay(OverlayTexture.NO_OVERLAY)
					.setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, nx[i + 1], ny[i + 1], nz[i + 1]);
				consumer.addVertex(pose, x01, y01, z01)
					.setColor((rgb01 >> 16) & 0xFF, (rgb01 >> 8) & 0xFF, rgb01 & 0xFF, alpha)
					.setUv(u1, segV0).setOverlay(OverlayTexture.NO_OVERLAY)
					.setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, nx[i + 1], ny[i + 1], nz[i + 1]);

				// Inner face (double-sided so the translucent tube stays volumetric from every angle)
				consumer.addVertex(pose, x01, y01, z01)
					.setColor((rgb01 >> 16) & 0xFF, (rgb01 >> 8) & 0xFF, rgb01 & 0xFF, alpha)
					.setUv(u1, segV0).setOverlay(OverlayTexture.NO_OVERLAY)
					.setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, -nx[i + 1], -ny[i + 1], -nz[i + 1]);
				consumer.addVertex(pose, x11, y11, z11)
					.setColor((rgb11 >> 16) & 0xFF, (rgb11 >> 8) & 0xFF, rgb11 & 0xFF, alpha)
					.setUv(u1, segV1).setOverlay(OverlayTexture.NO_OVERLAY)
					.setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, -nx[i + 1], -ny[i + 1], -nz[i + 1]);
				consumer.addVertex(pose, x10, y10, z10)
					.setColor((rgb10 >> 16) & 0xFF, (rgb10 >> 8) & 0xFF, rgb10 & 0xFF, alpha)
					.setUv(u0, segV1).setOverlay(OverlayTexture.NO_OVERLAY)
					.setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, -nx[i], -ny[i], -nz[i]);
				consumer.addVertex(pose, x00, y00, z00)
					.setColor((rgb00 >> 16) & 0xFF, (rgb00 >> 8) & 0xFF, rgb00 & 0xFF, alpha)
					.setUv(u0, segV0).setOverlay(OverlayTexture.NO_OVERLAY)
					.setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, -nx[i], -ny[i], -nz[i]);
			}
		}
	}

	private static int hsvToRgb(final float hue, final float saturation, final float value) {
		float h = (hue - (float) Math.floor(hue)) * 6.0F;
		int sector = (int) h;
		float f = h - sector;
		float p = value * (1.0F - saturation);
		float q = value * (1.0F - saturation * f);
		float t = value * (1.0F - saturation * (1.0F - f));
		float r;
		float g;
		float b;
		switch (sector % 6) {
			case 0 -> { r = value; g = t; b = p; }
			case 1 -> { r = q; g = value; b = p; }
			case 2 -> { r = p; g = value; b = t; }
			case 3 -> { r = p; g = q; b = value; }
			case 4 -> { r = t; g = p; b = value; }
			default -> { r = value; g = p; b = q; }
		}
		int ri = Mth.clamp((int) (r * 255.0F), 0, 255);
		int gi = Mth.clamp((int) (g * 255.0F), 0, 255);
		int bi = Mth.clamp((int) (b * 255.0F), 0, 255);
		return (ri << 16) | (gi << 8) | bi;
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

	private static void renderSoulOrb(
		final PoseStack poseStack,
		final SubmitNodeCollector collector,
		final CameraRenderState camera,
		final SpellEffectManager.ActiveEffect effect,
		final float progress
	) {
		Vec3 p0 = effect.start;
		Vec3 p3 = effect.end;
		Vec3 horiz = new Vec3(p3.x - p0.x, 0.0, p3.z - p0.z);
		Vec3 forward = horiz.lengthSqr() > 1.0E-4 ? horiz.normalize() : new Vec3(1.0, 0.0, 0.0);
		Vec3 lateral = new Vec3(-forward.z, 0.0, forward.x);

		double sideSign = (effect.seed & 1) == 0 ? 1.0 : -1.0;
		int varBits = (effect.seed >>> 1) & 7;
		double lateralArc = (2.0 + 1.4 * (varBits / 7.0)) * sideSign;
		double upwardArc = 2.0 + 1.1 * (((varBits * 5) & 7) / 7.0);

		Vec3 apex = p0.lerp(p3, 0.18).add(lateral.scale(lateralArc)).add(0.0, upwardArc, 0.0);
		Vec3 diveCtrl = apex.lerp(p3, 0.55).add(lateral.scale(lateralArc * 0.25)).add(0.0, 0.6, 0.0);

		float popIn = Mth.clamp(progress / 0.08F, 0.0F, 1.0F);
		float endFade = progress > 0.92F ? Mth.clamp((1.0F - progress) / 0.08F, 0.0F, 1.0F) : 1.0F;
		float orbFade = popIn * endFade;

		// 3-phase staged path: 0..0.34 rise to apex, 0.34..0.58 hover pause at top, 0.58..1.00 converge onto target
		int segments = 8;
		double trailSpan = 0.22;
		double tStart = Math.max(0.0, progress - trailSpan);
		Vec3[] trailPts = new Vec3[segments + 1];
		for (int i = 0; i <= segments; i++) {
			double t = Mth.lerp((double) i / segments, tStart, progress);
			trailPts[i] = stagedSoulPoint(p0, apex, diveCtrl, p3, t).subtract(camera.pos);
		}

		int haloR = (effect.color >> 16) & 0xFF;
		int haloG = (effect.color >> 8) & 0xFF;
		int haloB = effect.color & 0xFF;
		int coreR = (CORE_IVORY >> 16) & 0xFF;
		int coreG = (CORE_IVORY >> 8) & 0xFF;
		int coreB = CORE_IVORY & 0xFF;

		if (orbFade > 0.01F && progress > 0.01F) {
			collector.submitCustomGeometry(
				poseStack,
				RenderTypes.entityTranslucent(TEX_BEAM_HALO),
				(pose, consumer) -> {
					for (int i = 0; i < segments; i++) {
						Vec3 seg0 = trailPts[i];
						Vec3 seg1 = trailPts[i + 1];
						Vec3 segDelta = seg1.subtract(seg0);
						double segLen = segDelta.length();
						if (segLen < 1.0E-4) {
							continue;
						}
						float frac = (float) (i + 1) / segments;
						Vec3 side = cameraSide(segDelta.scale(1.0 / segLen), seg0.add(segDelta.scale(0.5)));
						float halfW = 0.16F * effect.radius * frac;
						int a = Mth.clamp((int) (0.22F * frac * orbFade * 255.0F), 0, 255);
						if (a > 0) {
							emitDoubleSidedRibbon(pose, consumer, seg0, seg1, side, halfW, haloR, haloG, haloB, a, 0.0F, 1.0F);
						}
					}
				}
			);
			collector.submitCustomGeometry(
				poseStack,
				RenderTypes.entityTranslucent(TEX_BEAM_CORE),
				(pose, consumer) -> {
					for (int i = 0; i < segments; i++) {
						Vec3 seg0 = trailPts[i];
						Vec3 seg1 = trailPts[i + 1];
						Vec3 segDelta = seg1.subtract(seg0);
						double segLen = segDelta.length();
						if (segLen < 1.0E-4) {
							continue;
						}
						float frac = (float) (i + 1) / segments;
						Vec3 side = cameraSide(segDelta.scale(1.0 / segLen), seg0.add(segDelta.scale(0.5)));
						float halfW = 0.07F * effect.radius * frac;
						int a = Mth.clamp((int) (0.55F * frac * orbFade * 255.0F), 0, 255);
						if (a > 0) {
							emitDoubleSidedRibbon(pose, consumer, seg0, seg1, side, halfW, coreR, coreG, coreB, a, 0.0F, 1.0F);
						}
					}
				}
			);
		}

		// Huge glowing white orb (0.85 * radius ivory core + 1.35 * radius pearl-blue outer shell)
		Vec3 orbRel = trailPts[segments];
		if (orbFade > 0.01F) {
			Vec3 look = orbRel.lengthSqr() > 1.0E-6 ? orbRel.normalize() : new Vec3(0.0, 0.0, 1.0);
			Vec3 right = arbitraryPerp(look);
			Vec3 up = look.cross(right).normalize();
			float diag = 0.70710678F;
			Vec3 dRight = right.scale(diag).add(up.scale(diag));
			Vec3 dUp = up.scale(diag).subtract(right.scale(diag));

			float coreRadius = 0.34F * effect.radius * (0.6F + 0.4F * popIn);
			float shellRadius = 0.62F * effect.radius * (0.6F + 0.4F * popIn);
			int coreAlpha = Mth.clamp((int) (0.78F * orbFade * 255.0F), 0, 255);
			int shellAlpha = Mth.clamp((int) (0.28F * orbFade * 255.0F), 0, 255);

			int cr = (ORB_CORE_IVORY >> 16) & 0xFF;
			int cg = (ORB_CORE_IVORY >> 8) & 0xFF;
			int cb = ORB_CORE_IVORY & 0xFF;
			int sr = (ORB_SHELL_PEARL >> 16) & 0xFF;
			int sg = (ORB_SHELL_PEARL >> 8) & 0xFF;
			int sb = ORB_SHELL_PEARL & 0xFF;

			poseStack.pushPose();
			poseStack.translate(orbRel.x, orbRel.y, orbRel.z);
			collector.submitCustomGeometry(
				poseStack,
				RenderTypes.entityTranslucent(TEX_SOUL_ORB),
				(pose, consumer) -> {
					emitCrossedQuad(
						pose, consumer, shellRadius, sr, sg, sb, shellAlpha,
						(float) right.x, (float) right.y, (float) right.z,
						(float) up.x, (float) up.y, (float) up.z
					);
					emitCrossedQuad(
						pose, consumer, shellRadius, sr, sg, sb, shellAlpha,
						(float) dRight.x, (float) dRight.y, (float) dRight.z,
						(float) dUp.x, (float) dUp.y, (float) dUp.z
					);
					emitCrossedQuad(
						pose, consumer, coreRadius, cr, cg, cb, coreAlpha,
						(float) right.x, (float) right.y, (float) right.z,
						(float) up.x, (float) up.y, (float) up.z
					);
					emitCrossedQuad(
						pose, consumer, coreRadius, cr, cg, cb, coreAlpha,
						(float) dRight.x, (float) dRight.y, (float) dRight.z,
						(float) dUp.x, (float) dUp.y, (float) dUp.z
					);
				}
			);
			poseStack.popPose();
		}

		// Crisp star-flare impact pop at end when progress >= 0.88F
		if (progress >= 0.88F) {
			float impactProgress = Mth.clamp((progress - 0.88F) / 0.12F, 0.0F, 1.0F);
			renderFlare(poseStack, collector, camera, effect.end, effect.radius * 1.4F, effect.color, impactProgress);
		}
	}

	private static void renderCrescent(
		final PoseStack poseStack,
		final SubmitNodeCollector collector,
		final CameraRenderState camera,
		final SpellEffectManager.ActiveEffect effect,
		final float progress
	) {
		float fadeIn = Mth.clamp(progress / 0.12F, 0.0F, 1.0F);
		float fadeOut = Mth.clamp((1.0F - progress) / 0.55F, 0.0F, 1.0F);
		int a = Mth.clamp((int) (fadeIn * fadeOut * 240.0F), 0, 255);
		float halfSize = effect.radius * (0.75F + 0.35F * Mth.clamp(progress / 0.3F, 0.0F, 1.0F));
		if (a <= 0 || halfSize <= 0.01F) {
			return;
		}
		int r = (effect.color >> 16) & 0xFF;
		int g = (effect.color >> 8) & 0xFF;
		int b = effect.color & 0xFF;

		Vec3 delta = effect.end.subtract(effect.start);
		double baseYaw = (delta.x * delta.x + delta.z * delta.z) > 1.0E-6 ? Math.atan2(delta.x, delta.z) : 0.0;
		double spinSign = (effect.seed & 1) == 0 ? 1.0 : -1.0;
		double angle = baseYaw + spinSign * (-0.75 + progress * Math.PI * 2.25);
		float cos = (float) Math.cos(angle);
		float sin = (float) Math.sin(angle);

		Vec3 rel = effect.start.subtract(camera.pos);
		poseStack.pushPose();
		poseStack.translate(rel.x, rel.y, rel.z);
		collector.submitCustomGeometry(
			poseStack,
			RenderTypes.entityTranslucent(TEX_CRESCENT),
			(pose, consumer) -> emitCrossedQuad(
				pose, consumer, halfSize, r, g, b, a,
				cos, 0.0F, -sin,
				sin, 0.0F, cos
			)
		);
		poseStack.popPose();
	}

	private static void renderSilentDome(
		final PoseStack poseStack,
		final SubmitNodeCollector collector,
		final CameraRenderState camera,
		final SpellEffectManager.ActiveEffect effect,
		final float ageSeconds,
		final float partial
	) {
		float ageTicks = effect.ageTicks + partial;
		float remainingTicks = effect.durationTicks - ageTicks;
		float fadeIn = Mth.clamp(ageTicks / 10.0F, 0.0F, 1.0F);
		float fadeOut = Mth.clamp(remainingTicks / 15.0F, 0.0F, 1.0F);
		float fade = fadeIn * fadeOut;
		if (fade <= 0.001F) {
			return;
		}

		float radius = Math.max(1.0F, effect.radius);
		float height = radius * 0.72F;
		int domeAlpha = Mth.clamp((int) (0.42F * fade * 255.0F), 0, 255);
		int rimAlpha = Mth.clamp((int) (0.68F * fade * 255.0F), 0, 255);
		if (domeAlpha <= 0 && rimAlpha <= 0) {
			return;
		}

		float uDrift = ageSeconds * 0.045F + (effect.seed & 0xFF) * 0.0039F;
		Vec3 rel = effect.start.subtract(camera.pos);

		poseStack.pushPose();
		poseStack.translate(rel.x, rel.y, rel.z);
		collector.submitCustomGeometry(
			poseStack,
			RenderTypes.entityTranslucent(TEX_SMOKE_DOME),
			(pose, consumer) -> {
				int segments = 16;
				int rings = 5;
				float twoPi = (float) (Math.PI * 2.0);
				float halfPi = (float) (Math.PI * 0.5);

				// Hemispherical smoky dome (16 azimuth segments x 5 elevation rings)
				if (domeAlpha > 0) {
					for (int ring = 0; ring < rings; ring++) {
						float t0 = (float) ring / rings;
						float t1 = (float) (ring + 1) / rings;
						float phi0 = t0 * halfPi;
						float phi1 = t1 * halfPi;
						float r0 = radius * Mth.cos(phi0);
						float r1 = radius * Mth.cos(phi1);
						float y0 = height * Mth.sin(phi0) + 0.04F;
						float y1 = height * Mth.sin(phi1) + 0.04F;
						float v0 = 1.0F - t0;
						float v1 = 1.0F - t1;

						for (int seg = 0; seg < segments; seg++) {
							float a0 = twoPi * seg / segments;
							float a1 = twoPi * (seg + 1) / segments;
							float c0 = Mth.cos(a0);
							float s0 = Mth.sin(a0);
							float c1 = Mth.cos(a1);
							float s1 = Mth.sin(a1);

							float u0 = (float) seg / segments * 2.0F + uDrift;
							float u1 = (float) (seg + 1) / segments * 2.0F + uDrift;

							float x00 = c0 * r0, z00 = s0 * r0;
							float x10 = c1 * r0, z10 = s1 * r0;
							float x11 = c1 * r1, z11 = s1 * r1;
							float x01 = c0 * r1, z01 = s0 * r1;

							// Outer face
							consumer.addVertex(pose, x00, y0, z00).setColor(255, 255, 255, domeAlpha).setUv(u0, v0)
								.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
							consumer.addVertex(pose, x01, y1, z01).setColor(255, 255, 255, domeAlpha).setUv(u0, v1)
								.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
							consumer.addVertex(pose, x11, y1, z11).setColor(255, 255, 255, domeAlpha).setUv(u1, v1)
								.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
							consumer.addVertex(pose, x10, y0, z10).setColor(255, 255, 255, domeAlpha).setUv(u1, v0)
								.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);

							// Inner face (double-sided)
							consumer.addVertex(pose, x10, y0, z10).setColor(255, 255, 255, domeAlpha).setUv(u1, v0)
								.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
							consumer.addVertex(pose, x11, y1, z11).setColor(255, 255, 255, domeAlpha).setUv(u1, v1)
								.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
							consumer.addVertex(pose, x01, y1, z01).setColor(255, 255, 255, domeAlpha).setUv(u0, v1)
								.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
							consumer.addVertex(pose, x00, y0, z00).setColor(255, 255, 255, domeAlpha).setUv(u0, v0)
								.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
						}
					}
				}

				// Crisp ground-level smoky rim
				if (rimAlpha > 0) {
					float innerR = radius * 0.90F;
					float outerR = radius * 1.02F;
					float rimY = 0.06F;
					float rimDrift = -uDrift * 1.4F;
					for (int seg = 0; seg < segments; seg++) {
						float a0 = twoPi * seg / segments;
						float a1 = twoPi * (seg + 1) / segments;
						float c0 = Mth.cos(a0);
						float s0 = Mth.sin(a0);
						float c1 = Mth.cos(a1);
						float s1 = Mth.sin(a1);

						float u0 = (float) seg / segments * 2.0F + rimDrift;
						float u1 = (float) (seg + 1) / segments * 2.0F + rimDrift;

						float ix0 = c0 * innerR, iz0 = s0 * innerR;
						float ix1 = c1 * innerR, iz1 = s1 * innerR;
						float ox1 = c1 * outerR, oz1 = s1 * outerR;
						float ox0 = c0 * outerR, oz0 = s0 * outerR;

						// Top face
						consumer.addVertex(pose, ix0, rimY, iz0).setColor(255, 255, 255, rimAlpha).setUv(u0, 0.87F)
							.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
						consumer.addVertex(pose, ox0, rimY, oz0).setColor(255, 255, 255, rimAlpha).setUv(u0, 0.96F)
							.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
						consumer.addVertex(pose, ox1, rimY, oz1).setColor(255, 255, 255, rimAlpha).setUv(u1, 0.96F)
							.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
						consumer.addVertex(pose, ix1, rimY, iz1).setColor(255, 255, 255, rimAlpha).setUv(u1, 0.87F)
							.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);

						// Bottom face (double-sided)
						consumer.addVertex(pose, ix1, rimY, iz1).setColor(255, 255, 255, rimAlpha).setUv(u1, 0.87F)
							.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
						consumer.addVertex(pose, ox1, rimY, oz1).setColor(255, 255, 255, rimAlpha).setUv(u1, 0.96F)
							.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
						consumer.addVertex(pose, ox0, rimY, oz0).setColor(255, 255, 255, rimAlpha).setUv(u0, 0.96F)
							.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
						consumer.addVertex(pose, ix0, rimY, iz0).setColor(255, 255, 255, rimAlpha).setUv(u0, 0.87F)
							.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
					}
				}
			}
		);
		poseStack.popPose();
	}

	private static void renderNegativeField(
		final PoseStack poseStack,
		final SubmitNodeCollector collector,
		final CameraRenderState camera,
		final SpellEffectManager.ActiveEffect effect,
		final float ageSeconds,
		final float partial
	) {
		float ageTicks = effect.ageTicks + partial;
		float remainingTicks = effect.durationTicks - ageTicks;
		float fadeIn = Mth.clamp(ageTicks / 8.0F, 0.0F, 1.0F);
		float fadeOut = Mth.clamp(remainingTicks / 15.0F, 0.0F, 1.0F);
		float fade = fadeIn * fadeOut;
		if (fade <= 0.001F) {
			return;
		}

		float radius = Math.max(1.0F, effect.radius);
		float wallHeight = 3.2F;
		float pylonHeight = 3.4F;
		float baseY = 0.04F;
		float ringY = 0.06F;
		int wallAlpha = Mth.clamp((int) (0.78F * fade * 255.0F), 0, 255);
		int pylonCoreAlpha = Mth.clamp((int) (0.92F * fade * 255.0F), 0, 255);
		int pylonHaloAlpha = Mth.clamp((int) (0.48F * fade * 255.0F), 0, 255);
		int ringAlpha = Mth.clamp((int) (0.90F * fade * 255.0F), 0, 255);

		float vScroll = ageSeconds * 0.14F;
		float twoPi = (float) (Math.PI * 2.0);
		int sides = 6;
		float[] vx = new float[sides];
		float[] vz = new float[sides];
		for (int i = 0; i < sides; i++) {
			float angle = twoPi * i / sides;
			vx[i] = Mth.cos(angle) * radius;
			vz[i] = Mth.sin(angle) * radius;
		}

		Vec3 rel = effect.start.subtract(camera.pos);
		poseStack.pushPose();
		poseStack.translate(rel.x, rel.y, rel.z);

		// 1. 6 translucent double-sided hexagonal prism walls with gentle upward UV scroll
		if (wallAlpha > 0) {
			collector.submitCustomGeometry(
				poseStack,
				RenderTypes.entityTranslucent(TEX_NEGATIVE_FIELD_WALL),
				(pose, consumer) -> {
					float vBottom = 1.0F + vScroll;
					float vTop = vScroll;
					for (int i = 0; i < sides; i++) {
						int next = (i + 1) % sides;
						float x0 = vx[i], z0 = vz[i];
						float x1 = vx[next], z1 = vz[next];
						float y0 = baseY;
						float y1 = baseY + wallHeight;

						// Outer face
						consumer.addVertex(pose, x0, y0, z0).setColor(255, 255, 255, wallAlpha).setUv(0.0F, vBottom)
							.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
						consumer.addVertex(pose, x0, y1, z0).setColor(255, 255, 255, 0).setUv(0.0F, vTop)
							.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
						consumer.addVertex(pose, x1, y1, z1).setColor(255, 255, 255, 0).setUv(1.0F, vTop)
							.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
						consumer.addVertex(pose, x1, y0, z1).setColor(255, 255, 255, wallAlpha).setUv(1.0F, vBottom)
							.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);

						// Inner face (double-sided)
						consumer.addVertex(pose, x1, y0, z1).setColor(255, 255, 255, wallAlpha).setUv(1.0F, vBottom)
							.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
						consumer.addVertex(pose, x1, y1, z1).setColor(255, 255, 255, 0).setUv(1.0F, vTop)
							.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
						consumer.addVertex(pose, x0, y1, z0).setColor(255, 255, 255, 0).setUv(0.0F, vTop)
							.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
						consumer.addVertex(pose, x0, y0, z0).setColor(255, 255, 255, wallAlpha).setUv(0.0F, vBottom)
							.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
					}
				}
			);
		}

		// 2. 6 glowing corner pylons (phase-cyan core + ultraviolet outer rib) + ground hexagonal perimeter line
		if (pylonCoreAlpha > 0 || ringAlpha > 0) {
			collector.submitCustomGeometry(
				poseStack,
				RenderTypes.entityTranslucent(TEX_BEAM_CORE),
				(pose, consumer) -> {
					// Corner pylon cores (phase-cyan #5CE1E6)
					if (pylonCoreAlpha > 0) {
						float coreHalf = 0.055F;
						for (int i = 0; i < sides; i++) {
							Vec3 p0 = new Vec3(vx[i], baseY, vz[i]);
							Vec3 p1 = new Vec3(vx[i], baseY + pylonHeight, vz[i]);
							emitDoubleSidedRibbon(pose, consumer, p0, p1, new Vec3(1.0, 0.0, 0.0), coreHalf, 92, 225, 230, pylonCoreAlpha, 0.0F, 1.0F);
							emitDoubleSidedRibbon(pose, consumer, p0, p1, new Vec3(0.0, 0.0, 1.0), coreHalf, 92, 225, 230, pylonCoreAlpha, 0.0F, 1.0F);
						}
					}

					// Ground hexagonal perimeter line hugging y + 0.06
					if (ringAlpha > 0) {
						float innerScale = (radius - 0.10F) / radius;
						float outerScale = (radius + 0.10F) / radius;
						for (int i = 0; i < sides; i++) {
							int next = (i + 1) % sides;
							float ix0 = vx[i] * innerScale, iz0 = vz[i] * innerScale;
							float ox0 = vx[i] * outerScale, oz0 = vz[i] * outerScale;
							float ix1 = vx[next] * innerScale, iz1 = vz[next] * innerScale;
							float ox1 = vx[next] * outerScale, oz1 = vz[next] * outerScale;

							// Top face
							consumer.addVertex(pose, ix0, ringY, iz0).setColor(92, 225, 230, ringAlpha).setUv(0.0F, 0.0F)
								.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
							consumer.addVertex(pose, ox0, ringY, oz0).setColor(92, 225, 230, ringAlpha).setUv(1.0F, 0.0F)
								.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
							consumer.addVertex(pose, ox1, ringY, oz1).setColor(92, 225, 230, ringAlpha).setUv(1.0F, 1.0F)
								.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
							consumer.addVertex(pose, ix1, ringY, iz1).setColor(92, 225, 230, ringAlpha).setUv(0.0F, 1.0F)
								.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);

							// Bottom face (double-sided)
							consumer.addVertex(pose, ix1, ringY, iz1).setColor(92, 225, 230, ringAlpha).setUv(0.0F, 1.0F)
								.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
							consumer.addVertex(pose, ox1, ringY, oz1).setColor(92, 225, 230, ringAlpha).setUv(1.0F, 1.0F)
								.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
							consumer.addVertex(pose, ox0, ringY, oz0).setColor(92, 225, 230, ringAlpha).setUv(1.0F, 0.0F)
								.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
							consumer.addVertex(pose, ix0, ringY, iz0).setColor(92, 225, 230, ringAlpha).setUv(0.0F, 0.0F)
								.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
						}
					}
				}
			);
		}

		// 3. Ultraviolet outer halo ribs on the 6 corner pylons (#C084FC)
		if (pylonHaloAlpha > 0) {
			collector.submitCustomGeometry(
				poseStack,
				RenderTypes.entityTranslucent(TEX_BEAM_HALO),
				(pose, consumer) -> {
					float haloHalf = 0.14F;
					for (int i = 0; i < sides; i++) {
						Vec3 p0 = new Vec3(vx[i], baseY, vz[i]);
						Vec3 p1 = new Vec3(vx[i], baseY + pylonHeight, vz[i]);
						emitDoubleSidedRibbon(pose, consumer, p0, p1, new Vec3(1.0, 0.0, 0.0), haloHalf, 192, 132, 252, pylonHaloAlpha, 0.0F, 1.0F);
						emitDoubleSidedRibbon(pose, consumer, p0, p1, new Vec3(0.0, 0.0, 1.0), haloHalf, 192, 132, 252, pylonHaloAlpha, 0.0F, 1.0F);
					}
				}
			);
		}

		poseStack.popPose();
	}

	private static void renderShieldPlates(
		final PoseStack poseStack,
		final SubmitNodeCollector collector,
		final CameraRenderState camera,
		final SpellEffectManager.ActiveEffect effect,
		final float progress,
		final float ageSeconds
	) {
		float rise = Mth.clamp(progress / 0.18F, 0.0F, 1.0F);
		float fadeOut = progress > 0.72F ? Mth.clamp((1.0F - progress) / 0.28F, 0.0F, 1.0F) : 1.0F;
		float fade = rise * fadeOut;
		int plateAlpha = Mth.clamp((int) (fade * 205.0F), 0, 255);
		int rimAlpha = Mth.clamp((int) (fade * 235.0F), 0, 255);
		if (plateAlpha <= 0) {
			return;
		}
		int r = (effect.color >> 16) & 0xFF;
		int g = (effect.color >> 8) & 0xFF;
		int b = effect.color & 0xFF;
		int cr = (CORE_IVORY >> 16) & 0xFF;
		int cg = (CORE_IVORY >> 8) & 0xFF;
		int cb = CORE_IVORY & 0xFF;

		float ringRadius = Mth.clamp(effect.radius * 0.65F, 1.35F, 4.5F);
		float plateHeight = 1.9F * rise;
		float baseY = 0.18F + 0.22F * Mth.sin(progress * (float) Math.PI);
		int plateCount = 6;
		float twoPi = (float) (Math.PI * 2.0);
		float orbitOffset = ageSeconds * 1.15F + (effect.seed & 0xFF) * 0.025F;
		float plateHalfArc = twoPi / (plateCount * 3.0F);

		Vec3 rel = effect.start.subtract(camera.pos);
		poseStack.pushPose();
		poseStack.translate(rel.x, rel.y, rel.z);

		collector.submitCustomGeometry(
			poseStack,
			RenderTypes.entityTranslucent(TEX_RUNE_PILLAR),
			(pose, consumer) -> {
				for (int i = 0; i < plateCount; i++) {
					float centerAngle = orbitOffset + twoPi * i / plateCount;
					float a0 = centerAngle - plateHalfArc;
					float a1 = centerAngle + plateHalfArc;
					float x0 = Mth.cos(a0) * ringRadius;
					float z0 = Mth.sin(a0) * ringRadius;
					float x1 = Mth.cos(a1) * ringRadius;
					float z1 = Mth.sin(a1) * ringRadius;
					float y0 = baseY;
					float y1 = baseY + plateHeight;

					// Outer face
					consumer.addVertex(pose, x0, y0, z0).setColor(r, g, b, plateAlpha).setUv(0.0F, 1.0F)
						.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
					consumer.addVertex(pose, x0, y1, z0).setColor(r, g, b, plateAlpha).setUv(0.0F, 0.0F)
						.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
					consumer.addVertex(pose, x1, y1, z1).setColor(r, g, b, plateAlpha).setUv(1.0F, 0.0F)
						.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
					consumer.addVertex(pose, x1, y0, z1).setColor(r, g, b, plateAlpha).setUv(1.0F, 1.0F)
						.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);

					// Inner face (double-sided)
					consumer.addVertex(pose, x1, y0, z1).setColor(r, g, b, plateAlpha).setUv(1.0F, 1.0F)
						.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
					consumer.addVertex(pose, x1, y1, z1).setColor(r, g, b, plateAlpha).setUv(1.0F, 0.0F)
						.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
					consumer.addVertex(pose, x0, y1, z0).setColor(r, g, b, plateAlpha).setUv(0.0F, 0.0F)
						.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
					consumer.addVertex(pose, x0, y0, z0).setColor(r, g, b, plateAlpha).setUv(0.0F, 1.0F)
						.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
				}
			}
		);

		// Luminous top trim on each shield plate
		collector.submitCustomGeometry(
			poseStack,
			RenderTypes.entityTranslucent(TEX_BEAM_CORE),
			(pose, consumer) -> {
				Vec3 upSide = new Vec3(0.0, 1.0, 0.0);
				float yTop = baseY + plateHeight;
				for (int i = 0; i < plateCount; i++) {
					float centerAngle = orbitOffset + twoPi * i / plateCount;
					float a0 = centerAngle - plateHalfArc;
					float a1 = centerAngle + plateHalfArc;
					Vec3 p0 = new Vec3(Mth.cos(a0) * ringRadius, yTop, Mth.sin(a0) * ringRadius);
					Vec3 p1 = new Vec3(Mth.cos(a1) * ringRadius, yTop, Mth.sin(a1) * ringRadius);
					emitDoubleSidedRibbon(pose, consumer, p0, p1, upSide, 0.06F, cr, cg, cb, rimAlpha, 0.0F, 1.0F);
				}
			}
		);

		poseStack.popPose();
	}

	private static void renderVortexRibbons(
		final PoseStack poseStack,
		final SubmitNodeCollector collector,
		final CameraRenderState camera,
		final SpellEffectManager.ActiveEffect effect,
		final float progress,
		final float ageSeconds
	) {
		float fadeIn = Mth.clamp(progress / 0.15F, 0.0F, 1.0F);
		float fadeOut = progress > 0.65F ? Mth.clamp((1.0F - progress) / 0.35F, 0.0F, 1.0F) : 1.0F;
		float fade = fadeIn * fadeOut;
		int bodyAlpha = Mth.clamp((int) (fade * 215.0F), 0, 255);
		int coreAlpha = Mth.clamp((int) (fade * 235.0F), 0, 255);
		if (bodyAlpha <= 0) {
			return;
		}
		int r = (effect.color >> 16) & 0xFF;
		int g = (effect.color >> 8) & 0xFF;
		int b = effect.color & 0xFF;
		int cr = (CORE_IVORY >> 16) & 0xFF;
		int cg = (CORE_IVORY >> 8) & 0xFF;
		int cb = CORE_IVORY & 0xFF;

		float maxRadius = Math.max(1.2F, effect.radius);
		float maxHeight = Math.min(3.2F, 1.4F + maxRadius * 0.25F);
		int arms = 5;
		int segments = 8;
		float twoPi = (float) (Math.PI * 2.0);
		float spin = ageSeconds * 4.5F + (effect.seed & 0xFF) * 0.025F;
		Vec3 upSide = new Vec3(0.0, 1.0, 0.0);

		Vec3 rel = effect.start.subtract(camera.pos);
		poseStack.pushPose();
		poseStack.translate(rel.x, rel.y, rel.z);

		collector.submitCustomGeometry(
			poseStack,
			RenderTypes.entityTranslucent(TEX_BEAM_BODY),
			(pose, consumer) -> {
				for (int arm = 0; arm < arms; arm++) {
					float armAngle = spin + twoPi * arm / arms;
					for (int s = 0; s < segments; s++) {
						float u0 = (float) s / segments;
						float u1 = (float) (s + 1) / segments;
						float r0 = maxRadius * (1.0F - 0.72F * u0) * (1.05F - 0.25F * progress);
						float r1 = maxRadius * (1.0F - 0.72F * u1) * (1.05F - 0.25F * progress);
						float a0 = armAngle + u0 * 2.4F;
						float a1 = armAngle + u1 * 2.4F;
						float y0 = 0.15F + u0 * maxHeight;
						float y1 = 0.15F + u1 * maxHeight;
						Vec3 p0 = new Vec3(Mth.cos(a0) * r0, y0, Mth.sin(a0) * r0);
						Vec3 p1 = new Vec3(Mth.cos(a1) * r1, y1, Mth.sin(a1) * r1);
						float halfW = 0.16F * (1.0F - 0.35F * u0);
						emitDoubleSidedRibbon(pose, consumer, p0, p1, upSide, halfW, r, g, b, bodyAlpha, u0, u1);
					}
				}
			}
		);

		collector.submitCustomGeometry(
			poseStack,
			RenderTypes.entityTranslucent(TEX_BEAM_CORE),
			(pose, consumer) -> {
				for (int arm = 0; arm < arms; arm++) {
					float armAngle = spin + twoPi * arm / arms;
					for (int s = 0; s < segments; s++) {
						float u0 = (float) s / segments;
						float u1 = (float) (s + 1) / segments;
						float r0 = maxRadius * (1.0F - 0.72F * u0) * (1.05F - 0.25F * progress);
						float r1 = maxRadius * (1.0F - 0.72F * u1) * (1.05F - 0.25F * progress);
						float a0 = armAngle + u0 * 2.4F;
						float a1 = armAngle + u1 * 2.4F;
						float y0 = 0.15F + u0 * maxHeight;
						float y1 = 0.15F + u1 * maxHeight;
						Vec3 p0 = new Vec3(Mth.cos(a0) * r0, y0, Mth.sin(a0) * r0);
						Vec3 p1 = new Vec3(Mth.cos(a1) * r1, y1, Mth.sin(a1) * r1);
						float halfW = 0.055F * (1.0F - 0.35F * u0);
						emitDoubleSidedRibbon(pose, consumer, p0, p1, upSide, halfW, cr, cg, cb, coreAlpha, u0, u1);
					}
				}
			}
		);

		poseStack.popPose();
	}

	private static void renderRainStreaks(
		final PoseStack poseStack,
		final SubmitNodeCollector collector,
		final CameraRenderState camera,
		final SpellEffectManager.ActiveEffect effect,
		final float progress
	) {
		float fadeOut = progress > 0.75F ? Mth.clamp((1.0F - progress) / 0.25F, 0.0F, 1.0F) : 1.0F;
		int haloAlpha = Mth.clamp((int) (fadeOut * 195.0F), 0, 255);
		int coreAlpha = Mth.clamp((int) (fadeOut * 240.0F), 0, 255);
		if (haloAlpha <= 0) {
			return;
		}
		int r = (effect.color >> 16) & 0xFF;
		int g = (effect.color >> 8) & 0xFF;
		int b = effect.color & 0xFF;
		int cr = (CORE_IVORY >> 16) & 0xFF;
		int cg = (CORE_IVORY >> 8) & 0xFF;
		int cb = CORE_IVORY & 0xFF;

		float radius = Math.max(1.5F, effect.radius);
		int streakCount = 18;
		float dropHeight = 7.5F;
		float streakLen = 2.1F;
		Vec3 slantDir = new Vec3(0.22, -1.0, 0.12).normalize();
		Vec3 rel = effect.start.subtract(camera.pos);

		Random rng = new Random(effect.seed * 31L + 7L);
		Vec3[] starts = new Vec3[streakCount];
		Vec3[] ends = new Vec3[streakCount];
		int activeCount = 0;
		for (int i = 0; i < streakCount; i++) {
			double angle = rng.nextDouble() * Math.PI * 2.0;
			double dist = Math.sqrt(rng.nextDouble()) * radius;
			float phase = rng.nextFloat() * 0.45F;
			float localP = (progress - phase) / (1.0F - phase);
			if (localP <= 0.0F || localP >= 1.0F) {
				continue;
			}
			double tx = Math.cos(angle) * dist;
			double tz = Math.sin(angle) * dist;
			double headY = Mth.lerp(localP, dropHeight, 0.1);
			Vec3 head = rel.add(tx + (dropHeight - headY) * 0.22, headY, tz + (dropHeight - headY) * 0.12);
			Vec3 tail = head.subtract(slantDir.scale(streakLen));
			starts[activeCount] = tail;
			ends[activeCount] = head;
			activeCount++;
		}
		if (activeCount == 0) {
			return;
		}

		final int count = activeCount;
		collector.submitCustomGeometry(
			poseStack,
			RenderTypes.entityTranslucent(TEX_BEAM_HALO),
			(pose, consumer) -> {
				for (int i = 0; i < count; i++) {
					Vec3 p0 = starts[i];
					Vec3 p1 = ends[i];
					Vec3 side = cameraSide(slantDir, p0.lerp(p1, 0.5));
					emitDoubleSidedRibbon(pose, consumer, p0, p1, side, 0.13F, r, g, b, haloAlpha, 0.0F, 1.0F);
				}
			}
		);
		collector.submitCustomGeometry(
			poseStack,
			RenderTypes.entityTranslucent(TEX_BEAM_CORE),
			(pose, consumer) -> {
				for (int i = 0; i < count; i++) {
					Vec3 p0 = starts[i];
					Vec3 p1 = ends[i];
					Vec3 side = cameraSide(slantDir, p0.lerp(p1, 0.5));
					emitDoubleSidedRibbon(pose, consumer, p0, p1, side, 0.045F, cr, cg, cb, coreAlpha, 0.0F, 1.0F);
				}
			}
		);
	}

	private static void renderHaloRings(
		final PoseStack poseStack,
		final SubmitNodeCollector collector,
		final CameraRenderState camera,
		final SpellEffectManager.ActiveEffect effect,
		final float progress
	) {
		int r = (effect.color >> 16) & 0xFF;
		int g = (effect.color >> 8) & 0xFF;
		int b = effect.color & 0xFF;
		int cr = (CORE_IVORY >> 16) & 0xFF;
		int cg = (CORE_IVORY >> 8) & 0xFF;
		int cb = CORE_IVORY & 0xFF;

		float maxRadius = Mth.clamp(effect.radius, 1.8F, 9.0F);
		int ringCount = 3;
		int segments = 24;
		float twoPi = (float) (Math.PI * 2.0);
		Vec3 rel = effect.start.subtract(camera.pos);

		poseStack.pushPose();
		poseStack.translate(rel.x, rel.y, rel.z);

		collector.submitCustomGeometry(
			poseStack,
			RenderTypes.entityTranslucent(TEX_BEAM_CORE),
			(pose, consumer) -> {
				for (int ring = 0; ring < ringCount; ring++) {
					float rp = Mth.clamp(progress * 1.4F - ring * 0.2F, 0.0F, 1.0F);
					if (rp <= 0.01F || rp >= 0.99F) {
						continue;
					}
					float ringFade = Mth.sin(rp * (float) Math.PI);
					int alpha = Mth.clamp((int) (ringFade * 225.0F), 0, 255);
					if (alpha <= 0) {
						continue;
					}
					float rad = maxRadius * (0.35F + 0.65F * rp);
					float halfBand = 0.14F;
					float innerR = Math.max(0.1F, rad - halfBand);
					float outerR = rad + halfBand;
					float y = 0.25F + rp * 3.0F + ring * 0.25F;
					int rr = ring == 1 ? cr : r;
					int gg = ring == 1 ? cg : g;
					int bb = ring == 1 ? cb : b;

					for (int seg = 0; seg < segments; seg++) {
						float a0 = twoPi * seg / segments;
						float a1 = twoPi * (seg + 1) / segments;
						float c0 = Mth.cos(a0), s0 = Mth.sin(a0);
						float c1 = Mth.cos(a1), s1 = Mth.sin(a1);
						float ix0 = c0 * innerR, iz0 = s0 * innerR;
						float ox0 = c0 * outerR, oz0 = s0 * outerR;
						float ix1 = c1 * innerR, iz1 = s1 * innerR;
						float ox1 = c1 * outerR, oz1 = s1 * outerR;

						// Top face
						consumer.addVertex(pose, ix0, y, iz0).setColor(rr, gg, bb, alpha).setUv(0.0F, 0.0F)
							.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
						consumer.addVertex(pose, ox0, y, oz0).setColor(rr, gg, bb, alpha).setUv(1.0F, 0.0F)
							.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
						consumer.addVertex(pose, ox1, y, oz1).setColor(rr, gg, bb, alpha).setUv(1.0F, 1.0F)
							.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
						consumer.addVertex(pose, ix1, y, iz1).setColor(rr, gg, bb, alpha).setUv(0.0F, 1.0F)
							.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);

						// Bottom face (double-sided)
						consumer.addVertex(pose, ix1, y, iz1).setColor(rr, gg, bb, alpha).setUv(0.0F, 1.0F)
							.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
						consumer.addVertex(pose, ox1, y, oz1).setColor(rr, gg, bb, alpha).setUv(1.0F, 1.0F)
							.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
						consumer.addVertex(pose, ox0, y, oz0).setColor(rr, gg, bb, alpha).setUv(1.0F, 0.0F)
							.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
						consumer.addVertex(pose, ix0, y, iz0).setColor(rr, gg, bb, alpha).setUv(0.0F, 0.0F)
							.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
					}
				}
			}
		);

		poseStack.popPose();
	}

	private static Vec3 stagedSoulPoint(final Vec3 p0, final Vec3 apex, final Vec3 diveCtrl, final Vec3 p3, final double t) {
		if (t < 0.34) {
			double u = t / 0.34;
			double easeOut = 1.0 - Math.pow(1.0 - u, 3.0);
			return p0.lerp(apex, easeOut);
		}
		if (t < 0.58) {
			double u = (t - 0.34) / 0.24;
			double bob = Math.sin(u * Math.PI) * 0.12;
			return apex.add(0.0, bob, 0.0);
		}
		double u = (t - 0.58) / 0.42;
		double dive = Math.pow(u, 2.1);
		double inv = 1.0 - dive;
		// Quadratic Bezier dive from apex -> diveCtrl -> p3
		return new Vec3(
			inv * inv * apex.x + 2.0 * inv * dive * diveCtrl.x + dive * dive * p3.x,
			inv * inv * apex.y + 2.0 * inv * dive * diveCtrl.y + dive * dive * p3.y,
			inv * inv * apex.z + 2.0 * inv * dive * diveCtrl.z + dive * dive * p3.z
		);
	}

	private static Vec3 cubicBezier(final Vec3 p0, final Vec3 p1, final Vec3 p2, final Vec3 p3, final double t) {
		double u = 1.0 - t;
		double tt = t * t;
		double uu = u * u;
		double uuu = uu * u;
		double ttt = tt * t;
		return p0.scale(uuu)
			.add(p1.scale(3.0 * uu * t))
			.add(p2.scale(3.0 * u * tt))
			.add(p3.scale(ttt));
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
