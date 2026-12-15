package com.stella.nether.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.stella.nether.BossTelegraphPayload;
import com.stella.nether.StellaNether;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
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
import net.minecraft.world.phys.Vec3;

/** Renders 3D diegetic magma boss AoE telegraphs on the ground during attack windups. */
public final class BossTelegraphRenderer {
	private static final double BASE_Y_OFFSET = 0.03;
	private static final double FILL_Y_OFFSET = 0.004;
	private static final int FADE_OUT_TICKS = 6;

	private static final Identifier TEX_CIRCLE = Identifier.fromNamespaceAndPath(
		StellaNether.MOD_ID, "textures/effect/telegraph/magma_circle.png");
	private static final Identifier TEX_CORRIDOR = Identifier.fromNamespaceAndPath(
		StellaNether.MOD_ID, "textures/effect/telegraph/magma_corridor.png");
	private static final Identifier TEX_PILLAR = Identifier.fromNamespaceAndPath(
		StellaNether.MOD_ID, "textures/effect/telegraph/pillar.png");
	private static final Identifier TEX_SHOCKWAVE = Identifier.fromNamespaceAndPath(
		StellaNether.MOD_ID, "textures/effect/telegraph/shockwave.png");
	private static final Identifier TEX_SLASH = Identifier.fromNamespaceAndPath(
		StellaNether.MOD_ID, "textures/effect/telegraph/slash.png");

	private static final List<ActiveTelegraph> ACTIVE = new CopyOnWriteArrayList<>();

	private static final class ActiveTelegraph {
		final BossTelegraphPayload payload;
		int ageTicks;

		ActiveTelegraph(final BossTelegraphPayload payload) {
			this.payload = payload;
		}
	}

	private BossTelegraphRenderer() {
	}

	public static void register() {
		ClientPlayNetworking.registerGlobalReceiver(BossTelegraphPayload.TYPE,
			(payload, context) -> context.client().execute(() -> ACTIVE.add(new ActiveTelegraph(payload))));
		ClientTickEvents.END_CLIENT_TICK.register(BossTelegraphRenderer::tick);
		LevelRenderEvents.COLLECT_SUBMITS.register(BossTelegraphRenderer::submit);
	}

	private static void tick(final Minecraft client) {
		if (client.level == null) {
			ACTIVE.clear();
			return;
		}
		for (ActiveTelegraph entry : ACTIVE) {
			entry.ageTicks++;
		}
		ACTIVE.removeIf(entry -> entry.ageTicks >= entry.payload.durationTicks() + FADE_OUT_TICKS);
	}

	private static void submit(final LevelRenderContext context) {
		Minecraft minecraft = Minecraft.getInstance();
		if (minecraft.level == null || ACTIVE.isEmpty()) {
			return;
		}
		CameraRenderState camera = context.levelState().cameraRenderState;
		float partial = minecraft.getDeltaTracker().getGameTimeDeltaPartialTick(false);
		PoseStack poseStack = context.poseStack();
		SubmitNodeCollector collector = context.submitNodeCollector();

		for (ActiveTelegraph entry : ACTIVE) {
			BossTelegraphPayload p = entry.payload;
			float age = entry.ageTicks + partial;
			float duration = Math.max(1.0F, p.durationTicks());
			float progress = Mth.clamp(age / duration, 0.0F, 1.0F);
			float fadeIn = Mth.clamp(age / 3.0F, 0.0F, 1.0F);
			float fadeOut = age > duration ? Mth.clamp(1.0F - (age - duration) / FADE_OUT_TICKS, 0.0F, 1.0F) : 1.0F;
			float pulse = 0.82F + 0.18F * Mth.sin(age * (0.28F + 0.45F * progress));
			float alpha = fadeIn * fadeOut * pulse;
			if (alpha <= 0.01F) {
				continue;
			}
			Vec3 rel = new Vec3(p.x(), p.y(), p.z()).subtract(camera.pos);
			switch (p.shape()) {
				case BossTelegraphPayload.SHAPE_CORRIDOR -> renderCorridor(
					poseStack, collector, rel, p.radiusOrHalfWidth(), p.length(), p.yawDeg(), p.color(), progress, alpha);
				case BossTelegraphPayload.SHAPE_PILLAR -> renderPillar(
					poseStack, collector, rel, p.radiusOrHalfWidth(), p.length(), p.color(), age, progress, alpha);
				case BossTelegraphPayload.SHAPE_SHOCKWAVE -> renderShockwave(
					poseStack, collector, rel, p.radiusOrHalfWidth(), p.color(), age, progress, alpha);
				case BossTelegraphPayload.SHAPE_SLASH -> renderSlash(
					poseStack, collector, rel, p.radiusOrHalfWidth(), p.length(), p.yawDeg(), p.color(), progress, alpha);
				default -> renderCircle(
					poseStack, collector, rel, p.radiusOrHalfWidth(), p.color(), age, progress, alpha);
			}
		}
	}

	private static void renderCircle(
		final PoseStack poseStack,
		final SubmitNodeCollector collector,
		final Vec3 rel,
		final float radius,
		final int rgb,
		final float age,
		final float progress,
		final float alpha
	) {
		poseStack.pushPose();
		poseStack.translate(rel.x, rel.y + BASE_Y_OFFSET, rel.z);

		// Outer static-rotating danger boundary
		submitCircleQuad(poseStack, collector, radius, age * 0.6F, rgb, 0.85F * alpha, 0.0);
		// Inner expanding countdown fill
		float innerRadius = Math.max(0.15F, radius * progress);
		submitCircleQuad(poseStack, collector, innerRadius, -age * 1.1F, rgb, 0.65F * alpha, FILL_Y_OFFSET);

		poseStack.popPose();
	}

	private static void submitCircleQuad(
		final PoseStack poseStack,
		final SubmitNodeCollector collector,
		final float half,
		final float rotationDeg,
		final int rgb,
		final float alpha,
		final double yOffset
	) {
		int a = Mth.clamp((int) (alpha * 255.0F), 0, 255);
		if (a <= 0) {
			return;
		}
		int r = (rgb >> 16) & 0xFF;
		int g = (rgb >> 8) & 0xFF;
		int b = rgb & 0xFF;

		poseStack.pushPose();
		if (yOffset != 0.0) {
			poseStack.translate(0.0, yOffset, 0.0);
		}
		if (rotationDeg != 0.0F) {
			poseStack.last().pose().rotateY((float) Math.toRadians(rotationDeg));
		}
		collector.submitCustomGeometry(
			poseStack,
			RenderTypes.entityTranslucent(TEX_CIRCLE),
			(pose, consumer) -> emitQuad(pose, consumer, -half, half, -half, half, r, g, b, a)
		);
		poseStack.popPose();
	}

	private static void renderCorridor(
		final PoseStack poseStack,
		final SubmitNodeCollector collector,
		final Vec3 rel,
		final float halfWidth,
		final float length,
		final float yawDeg,
		final int rgb,
		final float progress,
		final float alpha
	) {
		if (length <= 0.01F) {
			return;
		}
		int r = (rgb >> 16) & 0xFF;
		int g = (rgb >> 8) & 0xFF;
		int b = rgb & 0xFF;
		int outerA = Mth.clamp((int) (0.82F * alpha * 255.0F), 0, 255);
		int innerA = Mth.clamp((int) (0.65F * alpha * 255.0F), 0, 255);

		poseStack.pushPose();
		poseStack.translate(rel.x, rel.y + BASE_Y_OFFSET, rel.z);
		poseStack.last().pose().rotateY((float) Math.toRadians(yawDeg));

		if (outerA > 0) {
			collector.submitCustomGeometry(
				poseStack,
				RenderTypes.entityTranslucent(TEX_CORRIDOR),
				(pose, consumer) -> emitQuad(pose, consumer, -halfWidth, halfWidth, 0.0F, length, r, g, b, outerA)
			);
		}
		if (innerA > 0) {
			float fillLen = Math.max(0.1F, length * progress);
			float innerHalf = halfWidth * 0.90F;
			poseStack.pushPose();
			poseStack.translate(0.0, FILL_Y_OFFSET, 0.0);
			collector.submitCustomGeometry(
				poseStack,
				RenderTypes.entityTranslucent(TEX_CORRIDOR),
				(pose, consumer) -> emitQuad(pose, consumer, -innerHalf, innerHalf, 0.0F, fillLen, r, g, b, innerA)
			);
			poseStack.popPose();
		}

		poseStack.popPose();
	}

	private static void renderPillar(
		final PoseStack poseStack,
		final SubmitNodeCollector collector,
		final Vec3 rel,
		final float radius,
		final float height,
		final int rgb,
		final float age,
		final float progress,
		final float alpha
	) {
		float h = Math.max(2.0F, height);
		float scale = 0.85F + 0.25F * Mth.sin(progress * Mth.PI);
		float halfW = radius * scale;
		int r = (rgb >> 16) & 0xFF;
		int g = (rgb >> 8) & 0xFF;
		int b = rgb & 0xFF;
		int a = Mth.clamp((int) (0.90F * alpha * 255.0F), 0, 255);
		if (a <= 0) {
			return;
		}
		poseStack.pushPose();
		poseStack.translate(rel.x, rel.y, rel.z);
		poseStack.last().pose().rotateY((float) Math.toRadians(age * 2.4F));
		for (int i = 0; i < 3; i++) {
			poseStack.pushPose();
			poseStack.last().pose().rotateY((float) Math.toRadians(i * 60.0F));
			collector.submitCustomGeometry(
				poseStack,
				RenderTypes.entityTranslucent(TEX_PILLAR),
				(pose, consumer) -> emitDoubleSidedVerticalQuad(pose, consumer, -halfW, halfW, 0.0F, h, r, g, b, a)
			);
			poseStack.popPose();
		}
		poseStack.popPose();
	}

	private static void renderShockwave(
		final PoseStack poseStack,
		final SubmitNodeCollector collector,
		final Vec3 rel,
		final float maxRadius,
		final int rgb,
		final float age,
		final float progress,
		final float alpha
	) {
		float eased = 1.0F - (1.0F - progress) * (1.0F - progress);
		float radius = Math.max(0.25F, maxRadius * (0.20F + 0.80F * eased));
		float fade = (1.0F - progress * 0.75F) * alpha;
		int a = Mth.clamp((int) (0.95F * fade * 255.0F), 0, 255);
		if (a <= 0) {
			return;
		}
		int r = (rgb >> 16) & 0xFF;
		int g = (rgb >> 8) & 0xFF;
		int b = rgb & 0xFF;

		poseStack.pushPose();
		poseStack.translate(rel.x, rel.y + BASE_Y_OFFSET + 0.08, rel.z);
		poseStack.last().pose().rotateY((float) Math.toRadians(age * 1.8F));
		collector.submitCustomGeometry(
			poseStack,
			RenderTypes.entityTranslucent(TEX_SHOCKWAVE),
			(pose, consumer) -> emitDoubleSidedQuad(pose, consumer, -radius, radius, -radius, radius, r, g, b, a)
		);
		int echoA = Mth.clamp((int) (0.55F * fade * 255.0F), 0, 255);
		if (echoA > 0) {
			float echoRadius = radius * 0.78F;
			poseStack.translate(0.0, 0.35 * eased, 0.0);
			poseStack.last().pose().rotateY((float) Math.toRadians(-age * 2.6F));
			collector.submitCustomGeometry(
				poseStack,
				RenderTypes.entityTranslucent(TEX_SHOCKWAVE),
				(pose, consumer) -> emitDoubleSidedQuad(pose, consumer, -echoRadius, echoRadius, -echoRadius, echoRadius, r, g, b, echoA)
			);
		}
		poseStack.popPose();
	}

	private static void renderSlash(
		final PoseStack poseStack,
		final SubmitNodeCollector collector,
		final Vec3 rel,
		final float radius,
		final float tiltDeg,
		final float yawDeg,
		final int rgb,
		final float progress,
		final float alpha
	) {
		float eased = 1.0F - (1.0F - progress) * (1.0F - progress);
		float half = Math.max(0.5F, radius * (0.65F + 0.45F * eased));
		float fade = (1.0F - progress * 0.80F) * alpha;
		int a = Mth.clamp((int) (0.95F * fade * 255.0F), 0, 255);
		if (a <= 0) {
			return;
		}
		int r = (rgb >> 16) & 0xFF;
		int g = (rgb >> 8) & 0xFF;
		int b = rgb & 0xFF;

		poseStack.pushPose();
		poseStack.translate(rel.x, rel.y, rel.z);
		poseStack.last().pose().rotateY((float) Math.toRadians(yawDeg));
		if (tiltDeg != 0.0F) {
			poseStack.last().pose().rotateZ((float) Math.toRadians(tiltDeg));
		}
		poseStack.translate(0.0, 0.0, radius * 0.35F * eased);
		collector.submitCustomGeometry(
			poseStack,
			RenderTypes.entityTranslucent(TEX_SLASH),
			(pose, consumer) -> emitDoubleSidedQuad(pose, consumer, -half, half, -half, half, r, g, b, a)
		);
		poseStack.popPose();
	}

	private static void emitDoubleSidedQuad(
		final PoseStack.Pose pose,
		final VertexConsumer consumer,
		final float minX, final float maxX,
		final float minZ, final float maxZ,
		final int r, final int g, final int b, final int a
	) {
		emitQuad(pose, consumer, minX, maxX, minZ, maxZ, r, g, b, a);
		consumer.addVertex(pose, maxX, 0.0F, minZ).setColor(r, g, b, a).setUv(1.0F, 0.0F)
			.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, -1.0F, 0.0F);
		consumer.addVertex(pose, maxX, 0.0F, maxZ).setColor(r, g, b, a).setUv(1.0F, 1.0F)
			.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, -1.0F, 0.0F);
		consumer.addVertex(pose, minX, 0.0F, maxZ).setColor(r, g, b, a).setUv(0.0F, 1.0F)
			.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, -1.0F, 0.0F);
		consumer.addVertex(pose, minX, 0.0F, minZ).setColor(r, g, b, a).setUv(0.0F, 0.0F)
			.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, -1.0F, 0.0F);
	}

	private static void emitDoubleSidedVerticalQuad(
		final PoseStack.Pose pose,
		final VertexConsumer consumer,
		final float minX, final float maxX,
		final float minY, final float maxY,
		final int r, final int g, final int b, final int a
	) {
		consumer.addVertex(pose, minX, maxY, 0.0F).setColor(r, g, b, a).setUv(0.0F, 0.0F)
			.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 0.0F, 1.0F);
		consumer.addVertex(pose, minX, minY, 0.0F).setColor(r, g, b, a).setUv(0.0F, 1.0F)
			.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 0.0F, 1.0F);
		consumer.addVertex(pose, maxX, minY, 0.0F).setColor(r, g, b, a).setUv(1.0F, 1.0F)
			.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 0.0F, 1.0F);
		consumer.addVertex(pose, maxX, maxY, 0.0F).setColor(r, g, b, a).setUv(1.0F, 0.0F)
			.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 0.0F, 1.0F);

		consumer.addVertex(pose, maxX, maxY, 0.0F).setColor(r, g, b, a).setUv(1.0F, 0.0F)
			.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 0.0F, -1.0F);
		consumer.addVertex(pose, maxX, minY, 0.0F).setColor(r, g, b, a).setUv(1.0F, 1.0F)
			.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 0.0F, -1.0F);
		consumer.addVertex(pose, minX, minY, 0.0F).setColor(r, g, b, a).setUv(0.0F, 1.0F)
			.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 0.0F, -1.0F);
		consumer.addVertex(pose, minX, maxY, 0.0F).setColor(r, g, b, a).setUv(0.0F, 0.0F)
			.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 0.0F, -1.0F);
	}

	private static void emitQuad(
		final PoseStack.Pose pose,
		final VertexConsumer consumer,
		final float minX, final float maxX,
		final float minZ, final float maxZ,
		final int r, final int g, final int b, final int a
	) {
		consumer.addVertex(pose, minX, 0.0F, minZ).setColor(r, g, b, a).setUv(0.0F, 0.0F)
			.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
		consumer.addVertex(pose, minX, 0.0F, maxZ).setColor(r, g, b, a).setUv(0.0F, 1.0F)
			.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
		consumer.addVertex(pose, maxX, 0.0F, maxZ).setColor(r, g, b, a).setUv(1.0F, 1.0F)
			.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
		consumer.addVertex(pose, maxX, 0.0F, minZ).setColor(r, g, b, a).setUv(1.0F, 0.0F)
			.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
	}
}
