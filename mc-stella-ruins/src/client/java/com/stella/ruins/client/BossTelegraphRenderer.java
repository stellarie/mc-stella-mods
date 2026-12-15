package com.stella.ruins.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.stella.ruins.BossTelegraphPayload;
import com.stella.ruins.StellaRuins;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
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

/** Receives boss AoE telegraph payloads and renders 3D ground-aligned telegraphs with impact flash. */
public final class BossTelegraphRenderer {
	private static final double BASE_Y_OFFSET = 0.03;
	private static final double LAYER_Y_STEP = 0.004;
	private static final int IMPACT_FLASH_TICKS = 6;
	private static final int MAX_ACTIVE = 64;
	private static final int STARLIGHT_CYAN = 0x82EBFF;
	private static final int IMPACT_FLASH_COLOR = 0xFFF6D6;

	private static final Identifier TEX_ASTROLABE = StellaRuins.id("textures/effect/telegraph/astrolabe.png");
	private static final Identifier TEX_SEAL_CIRCLE = StellaRuins.id("textures/effect/telegraph/seal_circle.png");
	private static final Identifier TEX_CORRIDOR = StellaRuins.id("textures/effect/telegraph/corridor.png");
	private static final Identifier TEX_COMET = StellaRuins.id("textures/effect/telegraph/comet.png");
	private static final Identifier TEX_PILLAR = StellaRuins.id("textures/effect/telegraph/pillar.png");
	private static final Identifier TEX_SHOCKWAVE = StellaRuins.id("textures/effect/telegraph/shockwave.png");

	private static final List<ActiveTelegraph> ACTIVE = new ArrayList<>();

	private BossTelegraphRenderer() {
	}

	static void register() {
		ClientPlayNetworking.registerGlobalReceiver(
			BossTelegraphPayload.TYPE,
			(payload, context) -> context.client().execute(() -> addTelegraph(payload))
		);
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> ACTIVE.clear());
		ClientTickEvents.END_CLIENT_TICK.register(BossTelegraphRenderer::tick);
		LevelRenderEvents.COLLECT_SUBMITS.register(BossTelegraphRenderer::submit);
	}

	private static void addTelegraph(final BossTelegraphPayload payload) {
		if (ACTIVE.size() >= MAX_ACTIVE) {
			ACTIVE.remove(0);
		}
		ACTIVE.add(new ActiveTelegraph(
			payload.shape(),
			payload.x(),
			payload.y(),
			payload.z(),
			payload.yawDeg(),
			Math.max(0.25F, payload.radiusOrLength()),
			Math.max(0.25F, payload.width()),
			payload.color(),
			Math.max(1, payload.windupTicks()),
			payload.sourceEntityId()
		));
	}

	private static void tick(final Minecraft minecraft) {
		if (minecraft.level == null) {
			ACTIVE.clear();
			return;
		}
		if (minecraft.isPaused()) {
			return;
		}
		for (Iterator<ActiveTelegraph> it = ACTIVE.iterator(); it.hasNext(); ) {
			ActiveTelegraph telegraph = it.next();
			if (telegraph.ageTicks < telegraph.windupTicks && telegraph.sourceEntityId != BossTelegraphPayload.NO_SOURCE) {
				Entity source = minecraft.level.getEntity(telegraph.sourceEntityId);
				if (source == null || !source.isAlive() || source.isRemoved()) {
					it.remove();
					continue;
				}
			}
			telegraph.ageTicks++;
			if (telegraph.ageTicks >= telegraph.windupTicks + IMPACT_FLASH_TICKS) {
				it.remove();
			}
		}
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

		for (ActiveTelegraph telegraph : ACTIVE) {
			float exactAge = telegraph.ageTicks + partial;
			float windup = telegraph.windupTicks;
			Vec3 rel = new Vec3(telegraph.x, telegraph.y, telegraph.z).subtract(camera.pos);

			poseStack.pushPose();
			poseStack.translate(rel.x, rel.y + BASE_Y_OFFSET, rel.z);

			if (exactAge < windup) {
				float progress = Mth.clamp(exactAge / windup, 0.0F, 1.0F);
				float fadeIn = Mth.clamp(exactAge / 3.0F, 0.0F, 1.0F);
				float ageSeconds = exactAge / 20.0F;
				renderWindup(poseStack, collector, telegraph, progress, fadeIn, ageSeconds);
			} else {
				float flashProgress = Mth.clamp((exactAge - windup) / IMPACT_FLASH_TICKS, 0.0F, 1.0F);
				renderImpactFlash(poseStack, collector, telegraph, flashProgress);
			}

			poseStack.popPose();
		}
	}

	private static void renderWindup(
		final PoseStack poseStack,
		final SubmitNodeCollector collector,
		final ActiveTelegraph telegraph,
		final float progress,
		final float fadeIn,
		final float ageSeconds
	) {
		float urgency = 0.72F + 0.28F * progress;
		if (telegraph.shape == BossTelegraphPayload.SHAPE_COMET) {
			float startHeight = telegraph.width > 1.0F ? telegraph.width : 12.0F;
			float dropY = startHeight * (1.0F - progress);
			float orbSize = telegraph.radiusOrLength * (0.85F + 0.30F * progress);
			float spin = ageSeconds * 160.0F;
			submitCometOrb(poseStack, collector, TEX_COMET, dropY, orbSize, spin, telegraph.color, 0.95F * fadeIn);
			return;
		}
		if (telegraph.shape == BossTelegraphPayload.SHAPE_PILLAR) {
			float height = telegraph.width > 1.0F ? telegraph.width : 8.0F;
			float grow = Mth.clamp(progress * 4.0F, 0.2F, 1.0F);
			float fadeOut = (1.0F - progress) * (1.0F - progress);
			float halfWidth = telegraph.radiusOrLength * (0.85F + 0.35F * progress);
			submitPillar(poseStack, collector, TEX_PILLAR, halfWidth, height * grow, ageSeconds * 55.0F, telegraph.color, 0.92F * fadeOut);
			return;
		}
		if (telegraph.shape == BossTelegraphPayload.SHAPE_SHOCKWAVE) {
			float easeOut = 1.0F - (1.0F - progress) * (1.0F - progress);
			float fadeOut = 1.0F - progress;
			float outerRadius = Mth.lerp(easeOut, telegraph.radiusOrLength * 0.22F, telegraph.radiusOrLength * 1.15F);
			submitSquare(poseStack, collector, TEX_SHOCKWAVE, outerRadius, ageSeconds * 36.0F, telegraph.color, 0.92F * fadeOut, 0);
			float innerRadius = Mth.lerp(easeOut, telegraph.radiusOrLength * 0.12F, telegraph.radiusOrLength * 0.78F);
			submitSquare(poseStack, collector, TEX_SHOCKWAVE, innerRadius, -ageSeconds * 54.0F, IMPACT_FLASH_COLOR, 0.65F * fadeOut * fadeOut, 1);
			return;
		}
		if (telegraph.shape == BossTelegraphPayload.SHAPE_CORRIDOR) {
			float halfWidth = telegraph.width * 0.5F;
			float length = telegraph.radiusOrLength;
			submitCorridor(poseStack, collector, TEX_CORRIDOR, telegraph.yawDeg, halfWidth, length, telegraph.color, 0.62F * fadeIn, 0);
			float fillLength = Math.max(0.25F, length * progress);
			submitCorridor(poseStack, collector, TEX_CORRIDOR, telegraph.yawDeg, halfWidth * 0.92F, fillLength, IMPACT_FLASH_COLOR, 0.50F * urgency * fadeIn, 1);
			return;
		}

		boolean isAstrolabe = telegraph.shape == BossTelegraphPayload.SHAPE_ASTROLABE;
		Identifier tex = isAstrolabe ? TEX_ASTROLABE : TEX_SEAL_CIRCLE;
		float radius = telegraph.radiusOrLength;

		// Outer boundary ring
		float outerSpin = isAstrolabe ? ageSeconds * 24.0F : ageSeconds * 10.0F;
		submitSquare(poseStack, collector, tex, radius, outerSpin, telegraph.color, 0.78F * urgency * fadeIn, 0);

		// Inner contracting (astrolabe) or filling (circle) telegraph
		float innerRadius = isAstrolabe
			? Mth.lerp(progress, radius, radius * 0.22F)
			: Mth.lerp(progress, radius * 0.16F, radius);
		float innerSpin = isAstrolabe ? -ageSeconds * 42.0F : -ageSeconds * 18.0F;
		int innerColor = isAstrolabe ? STARLIGHT_CYAN : telegraph.color;
		float innerAlpha = (isAstrolabe ? 0.85F : 0.60F) * urgency * fadeIn;
		submitSquare(poseStack, collector, tex, innerRadius, innerSpin, innerColor, innerAlpha, 1);
	}

	private static void renderImpactFlash(
		final PoseStack poseStack,
		final SubmitNodeCollector collector,
		final ActiveTelegraph telegraph,
		final float flashProgress
	) {
		float alpha = (1.0F - flashProgress) * (1.0F - flashProgress);
		if (alpha <= 0.01F) {
			return;
		}
		float scale = 1.0F + 0.12F * flashProgress;
		if (telegraph.shape == BossTelegraphPayload.SHAPE_PILLAR || telegraph.shape == BossTelegraphPayload.SHAPE_SHOCKWAVE) {
			return;
		}
		if (telegraph.shape == BossTelegraphPayload.SHAPE_COMET) {
			submitSquare(poseStack, collector, TEX_COMET, telegraph.radiusOrLength * (1.0F + 0.65F * flashProgress), 0.0F, IMPACT_FLASH_COLOR, 0.95F * alpha, 2);
			return;
		}
		if (telegraph.shape == BossTelegraphPayload.SHAPE_CORRIDOR) {
			submitCorridor(
				poseStack, collector, TEX_CORRIDOR, telegraph.yawDeg,
				telegraph.width * 0.5F * scale, telegraph.radiusOrLength * scale,
				IMPACT_FLASH_COLOR, 0.95F * alpha, 2
			);
			return;
		}
		Identifier tex = telegraph.shape == BossTelegraphPayload.SHAPE_ASTROLABE ? TEX_ASTROLABE : TEX_SEAL_CIRCLE;
		submitSquare(poseStack, collector, tex, telegraph.radiusOrLength * scale, 0.0F, IMPACT_FLASH_COLOR, 0.95F * alpha, 2);
	}

	private static void submitSquare(
		final PoseStack poseStack,
		final SubmitNodeCollector collector,
		final Identifier texture,
		final float halfSize,
		final float rotationDeg,
		final int rgb,
		final float alpha,
		final int layerIndex
	) {
		int a = Mth.clamp((int) (alpha * 255.0F), 0, 255);
		if (a <= 0) {
			return;
		}
		int r = (rgb >> 16) & 0xFF;
		int g = (rgb >> 8) & 0xFF;
		int b = rgb & 0xFF;

		poseStack.pushPose();
		poseStack.translate(0.0, layerIndex * LAYER_Y_STEP, 0.0);
		if (rotationDeg != 0.0F) {
			poseStack.last().pose().rotateY((float) Math.toRadians(rotationDeg));
		}
		collector.submitCustomGeometry(
			poseStack,
			RenderTypes.entityTranslucent(texture),
			(pose, consumer) -> emitQuad(pose, consumer, -halfSize, halfSize, -halfSize, halfSize, r, g, b, a)
		);
		poseStack.popPose();
	}

	private static void submitCorridor(
		final PoseStack poseStack,
		final SubmitNodeCollector collector,
		final Identifier texture,
		final float yawDeg,
		final float halfWidth,
		final float length,
		final int rgb,
		final float alpha,
		final int layerIndex
	) {
		int a = Mth.clamp((int) (alpha * 255.0F), 0, 255);
		if (a <= 0) {
			return;
		}
		int r = (rgb >> 16) & 0xFF;
		int g = (rgb >> 8) & 0xFF;
		int b = rgb & 0xFF;

		poseStack.pushPose();
		poseStack.translate(0.0, layerIndex * LAYER_Y_STEP, 0.0);
		// Entity yaw: 0 faces +Z, 90 faces -X. Rotate around Y by -yawDeg so +Z aligns with entity forward.
		poseStack.last().pose().rotateY((float) Math.toRadians(-yawDeg));
		collector.submitCustomGeometry(
			poseStack,
			RenderTypes.entityTranslucent(texture),
			(pose, consumer) -> emitQuad(pose, consumer, -halfWidth, halfWidth, 0.0F, length, r, g, b, a)
		);
		poseStack.popPose();
	}

	private static void submitCometOrb(
		final PoseStack poseStack,
		final SubmitNodeCollector collector,
		final Identifier texture,
		final float yOffset,
		final float halfSize,
		final float spinDeg,
		final int rgb,
		final float alpha
	) {
		int a = Mth.clamp((int) (alpha * 255.0F), 0, 255);
		if (a <= 0) {
			return;
		}
		int r = (rgb >> 16) & 0xFF;
		int g = (rgb >> 8) & 0xFF;
		int b = rgb & 0xFF;

		poseStack.pushPose();
		poseStack.translate(0.0, yOffset, 0.0);
		poseStack.last().pose().rotateY((float) Math.toRadians(spinDeg));
		collector.submitCustomGeometry(
			poseStack,
			RenderTypes.entityTranslucent(texture),
			(pose, consumer) -> {
				emitVerticalQuad(pose, consumer, -halfSize, halfSize, -halfSize, halfSize, 0.0F, r, g, b, a);
				emitVerticalQuadZ(pose, consumer, -halfSize, halfSize, -halfSize, halfSize, 0.0F, r, g, b, a);
				emitQuad(pose, consumer, -halfSize, halfSize, -halfSize, halfSize, r, g, b, a);
			}
		);
		poseStack.popPose();
	}

	private static void submitPillar(
		final PoseStack poseStack,
		final SubmitNodeCollector collector,
		final Identifier texture,
		final float halfWidth,
		final float height,
		final float spinDeg,
		final int rgb,
		final float alpha
	) {
		int a = Mth.clamp((int) (alpha * 255.0F), 0, 255);
		if (a <= 0) {
			return;
		}
		int r = (rgb >> 16) & 0xFF;
		int g = (rgb >> 8) & 0xFF;
		int b = rgb & 0xFF;

		poseStack.pushPose();
		poseStack.last().pose().rotateY((float) Math.toRadians(spinDeg));
		collector.submitCustomGeometry(
			poseStack,
			RenderTypes.entityTranslucent(texture),
			(pose, consumer) -> {
				emitVerticalQuad(pose, consumer, -halfWidth, halfWidth, 0.0F, height, 0.0F, r, g, b, a);
				emitVerticalQuadZ(pose, consumer, -halfWidth, halfWidth, 0.0F, height, 0.0F, r, g, b, a);
			}
		);
		poseStack.popPose();
	}

	private static void emitVerticalQuad(
		final PoseStack.Pose pose,
		final VertexConsumer consumer,
		final float minX, final float maxX,
		final float minY, final float maxY,
		final float z,
		final int r, final int g, final int b, final int a
	) {
		consumer.addVertex(pose, minX, minY, z).setColor(r, g, b, a).setUv(0.0F, 1.0F)
			.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 0.0F, 1.0F);
		consumer.addVertex(pose, minX, maxY, z).setColor(r, g, b, a).setUv(0.0F, 0.0F)
			.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 0.0F, 1.0F);
		consumer.addVertex(pose, maxX, maxY, z).setColor(r, g, b, a).setUv(1.0F, 0.0F)
			.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 0.0F, 1.0F);
		consumer.addVertex(pose, maxX, minY, z).setColor(r, g, b, a).setUv(1.0F, 1.0F)
			.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 0.0F, 1.0F);
	}

	private static void emitVerticalQuadZ(
		final PoseStack.Pose pose,
		final VertexConsumer consumer,
		final float minZ, final float maxZ,
		final float minY, final float maxY,
		final float x,
		final int r, final int g, final int b, final int a
	) {
		consumer.addVertex(pose, x, minY, minZ).setColor(r, g, b, a).setUv(0.0F, 1.0F)
			.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 1.0F, 0.0F, 0.0F);
		consumer.addVertex(pose, x, maxY, minZ).setColor(r, g, b, a).setUv(0.0F, 0.0F)
			.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 1.0F, 0.0F, 0.0F);
		consumer.addVertex(pose, x, maxY, maxZ).setColor(r, g, b, a).setUv(1.0F, 0.0F)
			.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 1.0F, 0.0F, 0.0F);
		consumer.addVertex(pose, x, minY, maxZ).setColor(r, g, b, a).setUv(1.0F, 1.0F)
			.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 1.0F, 0.0F, 0.0F);
	}

	private static void emitQuad(
		final PoseStack.Pose pose,
		final VertexConsumer consumer,
		final float minX, final float maxX,
		final float minZ, final float maxZ,
		final int r, final int g, final int b, final int a
	) {
		consumer.addVertex(pose, minX, 0.0F, minZ).setColor(r, g, b, a).setUv(0.0F, 1.0F)
			.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
		consumer.addVertex(pose, minX, 0.0F, maxZ).setColor(r, g, b, a).setUv(0.0F, 0.0F)
			.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
		consumer.addVertex(pose, maxX, 0.0F, maxZ).setColor(r, g, b, a).setUv(1.0F, 0.0F)
			.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
		consumer.addVertex(pose, maxX, 0.0F, minZ).setColor(r, g, b, a).setUv(1.0F, 1.0F)
			.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
	}

	private static final class ActiveTelegraph {
		final byte shape;
		final double x;
		final double y;
		final double z;
		final float yawDeg;
		final float radiusOrLength;
		final float width;
		final int color;
		final int windupTicks;
		final int sourceEntityId;
		int ageTicks;

		ActiveTelegraph(
			final byte shape,
			final double x,
			final double y,
			final double z,
			final float yawDeg,
			final float radiusOrLength,
			final float width,
			final int color,
			final int windupTicks,
			final int sourceEntityId
		) {
			this.shape = shape;
			this.x = x;
			this.y = y;
			this.z = z;
			this.yawDeg = yawDeg;
			this.radiusOrLength = radiusOrLength;
			this.width = width;
			this.color = color;
			this.windupTicks = windupTicks;
			this.sourceEntityId = sourceEntityId;
		}
	}
}
