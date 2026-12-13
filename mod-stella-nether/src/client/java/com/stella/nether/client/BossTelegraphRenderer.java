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
			if (p.shape() == BossTelegraphPayload.SHAPE_CORRIDOR) {
				renderCorridor(poseStack, collector, rel, p.radiusOrHalfWidth(), p.length(), p.yawDeg(), p.color(), progress, alpha);
			} else {
				renderCircle(poseStack, collector, rel, p.radiusOrHalfWidth(), p.color(), age, progress, alpha);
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
