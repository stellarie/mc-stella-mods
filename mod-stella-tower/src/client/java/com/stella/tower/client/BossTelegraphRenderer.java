package com.stella.tower.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.stella.tower.StellaTower;
import com.stella.tower.colosseum.BossTelegraphPayload;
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

/** Renders 3D diegetic ground telegraphs for boss AoE windups with 1:1 progress fill and impact flash. */
public final class BossTelegraphRenderer {
	private static final double BASE_Y_OFFSET = 0.03;
	private static final double LAYER_Y_STEP = 0.003;
	private static final int IMPACT_FLASH_TICKS = 4;
	private static final int MAX_ACTIVE = 64;
	private static final float TAN_30 = (float) Math.tan(Math.toRadians(30.0));

	private static final Identifier TEX_CIRCLE = StellaTower.id("textures/effect/telegraph/circle.png");
	private static final Identifier TEX_CORRIDOR = StellaTower.id("textures/effect/telegraph/corridor.png");
	private static final Identifier TEX_SECTOR = StellaTower.id("textures/effect/telegraph/sector.png");
	private static final Identifier TEX_DESTINATION = StellaTower.id("textures/effect/telegraph/destination.png");
	private static final Identifier TEX_PILLAR = StellaTower.id("textures/effect/telegraph/pillar.png");
	private static final Identifier TEX_SHOCKWAVE = StellaTower.id("textures/effect/telegraph/shockwave.png");
	private static final Identifier TEX_SLASH = StellaTower.id("textures/effect/telegraph/slash.png");

	private static final List<ActiveTelegraph> ACTIVE = new ArrayList<>();

	private BossTelegraphRenderer() {
	}

	public static void register() {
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
		ACTIVE.add(new ActiveTelegraph(payload));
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
			telegraph.ageTicks++;
			if (telegraph.sourceEntityId != BossTelegraphPayload.NO_SOURCE) {
				Entity source = minecraft.level.getEntity(telegraph.sourceEntityId);
				if (source == null || !source.isAlive() || source.isRemoved()) {
					it.remove();
					continue;
				}
			}
			if (telegraph.ageTicks >= telegraph.totalTicks) {
				it.remove();
			}
		}
	}

	private static void submit(final LevelRenderContext context) {
		if (ACTIVE.isEmpty()) {
			return;
		}
		Minecraft minecraft = Minecraft.getInstance();
		if (minecraft.level == null) {
			return;
		}
		CameraRenderState camera = context.levelState().cameraRenderState;
		float partial = minecraft.getDeltaTracker().getGameTimeDeltaPartialTick(false);
		PoseStack poseStack = context.poseStack();
		SubmitNodeCollector collector = context.submitNodeCollector();

		for (ActiveTelegraph telegraph : ACTIVE) {
			renderTelegraph(poseStack, collector, camera, telegraph, partial);
		}
	}

	private static void renderTelegraph(
		final PoseStack poseStack,
		final SubmitNodeCollector collector,
		final CameraRenderState camera,
		final ActiveTelegraph t,
		final float partial
	) {
		float age = t.ageTicks + partial;
		if (age >= t.totalTicks) {
			return;
		}
		float progress = Mth.clamp(age / t.windupTicks, 0.0F, 1.0F);
		boolean inImpact = age >= t.windupTicks;
		float flashBlend = 0.0F;
		float fadeAlpha = 1.0F;
		if (inImpact) {
			float after = age - t.windupTicks;
			if (after < IMPACT_FLASH_TICKS) {
				flashBlend = 1.0F - (after / IMPACT_FLASH_TICKS);
			}
			float tail = Math.max(1.0F, t.activeTicks + IMPACT_FLASH_TICKS);
			fadeAlpha = Mth.clamp(1.0F - (after / tail), 0.0F, 1.0F);
		} else {
			fadeAlpha = Mth.clamp(age / 3.0F, 0.35F, 1.0F);
		}
		if (fadeAlpha <= 0.01F) {
			return;
		}

		int color = blendToWhite(t.color, flashBlend * 0.75F);
		float baseAlpha = (0.48F + 0.38F * progress) * fadeAlpha;
		float fillAlpha = (0.35F + 0.50F * progress) * fadeAlpha;

		Vec3 rel = new Vec3(t.x - camera.pos.x, t.y - camera.pos.y + BASE_Y_OFFSET, t.z - camera.pos.z);
		poseStack.pushPose();
		poseStack.translate(rel.x, rel.y, rel.z);
		if (t.yawDeg != 0.0F) {
			poseStack.last().pose().rotateY((float) Math.toRadians(t.yawDeg));
		}

		switch (t.shape) {
			case BossTelegraphPayload.SHAPE_CORRIDOR -> {
				float length = Math.max(0.5F, t.radiusOrLength);
				float halfWidth = Math.max(0.25F, t.widthOrHalfAngle * 0.5F);
				submitRect(poseStack, collector, TEX_CORRIDOR, -halfWidth, halfWidth, 0.0F, length, color, baseAlpha, 0);
				if (!inImpact || flashBlend > 0.05F) {
					float fillLen = length * progress;
					submitRect(poseStack, collector, TEX_CORRIDOR, -halfWidth * 0.92F, halfWidth * 0.92F, 0.0F, fillLen, color, fillAlpha, 1);
				}
			}
			case BossTelegraphPayload.SHAPE_SECTOR -> {
				float range = Math.max(0.5F, t.radiusOrLength);
				float halfAngle = Mth.clamp(t.widthOrHalfAngle > 0.0F ? t.widthOrHalfAngle : 30.0F, 5.0F, 80.0F);
				float widthScale = (float) Math.tan(Math.toRadians(halfAngle)) / TAN_30;
				float halfSpan = range * 0.55F * widthScale;
				submitRect(poseStack, collector, TEX_SECTOR, -halfSpan, halfSpan, -range * 0.04F, range * 1.04F, color, baseAlpha, 0);
				if (!inImpact || flashBlend > 0.05F) {
					float fillScale = 0.15F + 0.85F * progress;
					float fillRange = range * fillScale;
					float fillSpan = halfSpan * fillScale;
					submitRect(poseStack, collector, TEX_SECTOR, -fillSpan, fillSpan, -fillRange * 0.04F, fillRange * 1.04F, color, fillAlpha, 1);
				}
			}
			case BossTelegraphPayload.SHAPE_DESTINATION -> {
				float radius = Math.max(0.4F, t.radiusOrLength);
				float spin = age * 4.5F;
				submitRotatedSquare(poseStack, collector, TEX_DESTINATION, radius, spin, color, baseAlpha, 0);
				if (!inImpact || flashBlend > 0.05F) {
					float innerRadius = radius * (1.0F - 0.72F * progress);
					submitRotatedSquare(poseStack, collector, TEX_DESTINATION, innerRadius, -spin * 1.4F, color, fillAlpha, 1);
				}
			}
			case BossTelegraphPayload.SHAPE_PILLAR -> {
				float life = Mth.clamp(age / t.totalTicks, 0.0F, 1.0F);
				float radius = Math.max(0.35F, t.radiusOrLength);
				float height = Math.max(2.0F, t.widthOrHalfAngle > 0.0F ? t.widthOrHalfAngle : radius * 3.5F);
				float rise = Mth.clamp(age / Math.max(2.0F, t.windupTicks), 0.25F, 1.0F);
				float vfxAlpha = (1.0F - life * life) * 0.92F;
				int hotColor = blendToWhite(t.color, Math.max(0.0F, 1.0F - life * 2.5F) * 0.55F);
				submitCrossedPillar(poseStack, collector, TEX_PILLAR, radius, height * rise, age * 3.0F, hotColor, vfxAlpha);
				submitCrossedPillar(poseStack, collector, TEX_PILLAR, radius * 0.52F, height * rise * 1.05F, -age * 4.5F, blendToWhite(t.color, 0.7F), vfxAlpha * 0.85F);
			}
			case BossTelegraphPayload.SHAPE_SHOCKWAVE -> {
				float life = Mth.clamp(age / t.totalTicks, 0.0F, 1.0F);
				float ease = 1.0F - (1.0F - life) * (1.0F - life);
				float maxRadius = Math.max(0.5F, t.radiusOrLength);
				float currentRadius = maxRadius * (0.18F + 0.82F * ease);
				float vfxAlpha = (1.0F - life) * 0.95F;
				int hotColor = blendToWhite(t.color, Math.max(0.0F, 1.0F - life * 3.0F) * 0.65F);
				poseStack.pushPose();
				poseStack.translate(0.0, 0.14, 0.0);
				submitRotatedSquare(poseStack, collector, TEX_SHOCKWAVE, currentRadius, age * 2.5F, hotColor, vfxAlpha, 0);
				submitRotatedSquare(poseStack, collector, TEX_SHOCKWAVE, currentRadius * 0.78F, -age * 3.5F, t.color, vfxAlpha * 0.65F, 2);
				poseStack.popPose();
			}
			case BossTelegraphPayload.SHAPE_SLASH -> {
				float life = Mth.clamp(age / t.totalTicks, 0.0F, 1.0F);
				float ease = 1.0F - (1.0F - life) * (1.0F - life);
				float radius = Math.max(0.8F, t.radiusOrLength);
				float sweepDeg = t.widthOrHalfAngle > 0.0F ? t.widthOrHalfAngle : 95.0F;
				float angleDeg = Mth.lerp(ease, -sweepDeg * 0.5F, sweepDeg * 0.5F);
				float vfxAlpha = Mth.sin(life * Mth.PI) * 0.95F;
				int hotColor = blendToWhite(t.color, Math.max(0.0F, 1.0F - life * 2.0F) * 0.6F);
				submitSlashArc(poseStack, collector, TEX_SLASH, radius, 1.15F, angleDeg, 12.0F, hotColor, vfxAlpha);
				submitSlashArc(poseStack, collector, TEX_SLASH, radius * 0.92F, 1.15F, angleDeg - 18.0F, 12.0F, t.color, vfxAlpha * 0.5F);
			}
			case BossTelegraphPayload.SHAPE_BURST -> {
				float life = Mth.clamp(age / t.totalTicks, 0.0F, 1.0F);
				float ease = 1.0F - (1.0F - life) * (1.0F - life);
				float radius = Math.max(0.5F, t.radiusOrLength);
				float curRadius = radius * (0.35F + 0.75F * ease);
				float height = radius * (1.2F + 1.4F * ease);
				float vfxAlpha = (1.0F - life) * 0.95F;
				int hotColor = blendToWhite(t.color, Math.max(0.0F, 1.0F - life * 2.2F) * 0.8F);
				submitStarBurst(poseStack, collector, TEX_PILLAR, curRadius, height, age * 5.0F, hotColor, vfxAlpha);
				poseStack.pushPose();
				poseStack.translate(0.0, 0.9, 0.0);
				submitRotatedSquare(poseStack, collector, TEX_SHOCKWAVE, curRadius * 1.1F, -age * 6.0F, hotColor, vfxAlpha * 0.85F, 0);
				poseStack.popPose();
			}
			default -> {
				float radius = Math.max(0.4F, t.radiusOrLength);
				submitRotatedSquare(poseStack, collector, TEX_CIRCLE, radius, age * 1.2F, color, baseAlpha, 0);
				if (!inImpact || flashBlend > 0.05F) {
					float innerRadius = radius * (0.15F + 0.85F * progress);
					submitRotatedSquare(poseStack, collector, TEX_CIRCLE, innerRadius, -age * 2.0F, color, fillAlpha, 1);
				}
			}
		}

		poseStack.popPose();
	}

	private static void submitRotatedSquare(
		final PoseStack poseStack,
		final SubmitNodeCollector collector,
		final Identifier texture,
		final float halfSize,
		final float rotationDeg,
		final int rgb,
		final float alpha,
		final int layerIndex
	) {
		poseStack.pushPose();
		poseStack.translate(0.0, layerIndex * LAYER_Y_STEP, 0.0);
		if (rotationDeg != 0.0F) {
			poseStack.last().pose().rotateY((float) Math.toRadians(rotationDeg));
		}
		submitQuad(poseStack, collector, texture, -halfSize, halfSize, -halfSize, halfSize, rgb, alpha);
		poseStack.popPose();
	}

	private static void submitRect(
		final PoseStack poseStack,
		final SubmitNodeCollector collector,
		final Identifier texture,
		final float minX,
		final float maxX,
		final float minZ,
		final float maxZ,
		final int rgb,
		final float alpha,
		final int layerIndex
	) {
		poseStack.pushPose();
		poseStack.translate(0.0, layerIndex * LAYER_Y_STEP, 0.0);
		submitQuad(poseStack, collector, texture, minX, maxX, minZ, maxZ, rgb, alpha);
		poseStack.popPose();
	}

	private static void submitQuad(
		final PoseStack poseStack,
		final SubmitNodeCollector collector,
		final Identifier texture,
		final float minX,
		final float maxX,
		final float minZ,
		final float maxZ,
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
		collector.submitCustomGeometry(
			poseStack,
			RenderTypes.entityTranslucent(texture),
			(pose, consumer) -> emitQuad(pose, consumer, minX, maxX, minZ, maxZ, r, g, b, a)
		);
	}

	private static void emitQuad(
		final PoseStack.Pose pose,
		final VertexConsumer consumer,
		final float minX,
		final float maxX,
		final float minZ,
		final float maxZ,
		final int r,
		final int g,
		final int b,
		final int a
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

	private static void submitCrossedPillar(
		final PoseStack poseStack,
		final SubmitNodeCollector collector,
		final Identifier texture,
		final float halfWidth,
		final float height,
		final float rotationDeg,
		final int rgb,
		final float alpha
	) {
		for (int i = 0; i < 2; i++) {
			poseStack.pushPose();
			poseStack.last().pose().rotateY((float) Math.toRadians(rotationDeg + i * 90.0F));
			submitVerticalQuad(poseStack, collector, texture, -halfWidth, halfWidth, 0.0F, height, rgb, alpha);
			poseStack.popPose();
		}
	}

	private static void submitStarBurst(
		final PoseStack poseStack,
		final SubmitNodeCollector collector,
		final Identifier texture,
		final float halfWidth,
		final float height,
		final float rotationDeg,
		final int rgb,
		final float alpha
	) {
		for (int i = 0; i < 3; i++) {
			poseStack.pushPose();
			poseStack.last().pose().rotateY((float) Math.toRadians(rotationDeg + i * 60.0F));
			submitVerticalQuad(poseStack, collector, texture, -halfWidth, halfWidth, 0.0F, height, rgb, alpha);
			poseStack.popPose();
		}
	}

	private static void submitSlashArc(
		final PoseStack poseStack,
		final SubmitNodeCollector collector,
		final Identifier texture,
		final float halfSize,
		final float yOffset,
		final float yawOffsetDeg,
		final float tiltDeg,
		final int rgb,
		final float alpha
	) {
		poseStack.pushPose();
		poseStack.translate(0.0, yOffset, 0.0);
		poseStack.last().pose().rotateY((float) Math.toRadians(yawOffsetDeg));
		poseStack.last().pose().rotateX((float) Math.toRadians(tiltDeg));
		submitDoubleSidedHorizontalQuad(poseStack, collector, texture, -halfSize, halfSize, -halfSize, halfSize, rgb, alpha);
		poseStack.popPose();
	}

	private static void submitDoubleSidedHorizontalQuad(
		final PoseStack poseStack,
		final SubmitNodeCollector collector,
		final Identifier texture,
		final float minX,
		final float maxX,
		final float minZ,
		final float maxZ,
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
		collector.submitCustomGeometry(
			poseStack,
			RenderTypes.entityTranslucent(texture),
			(pose, consumer) -> {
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
		);
	}

	private static void submitVerticalQuad(
		final PoseStack poseStack,
		final SubmitNodeCollector collector,
		final Identifier texture,
		final float minX,
		final float maxX,
		final float minY,
		final float maxY,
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
		collector.submitCustomGeometry(
			poseStack,
			RenderTypes.entityTranslucent(texture),
			(pose, consumer) -> {
				consumer.addVertex(pose, minX, minY, 0.0F).setColor(r, g, b, a).setUv(0.0F, 1.0F)
					.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 0.0F, 1.0F);
				consumer.addVertex(pose, maxX, minY, 0.0F).setColor(r, g, b, a).setUv(1.0F, 1.0F)
					.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 0.0F, 1.0F);
				consumer.addVertex(pose, maxX, maxY, 0.0F).setColor(r, g, b, a).setUv(1.0F, 0.0F)
					.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 0.0F, 1.0F);
				consumer.addVertex(pose, minX, maxY, 0.0F).setColor(r, g, b, a).setUv(0.0F, 0.0F)
					.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 0.0F, 1.0F);
				consumer.addVertex(pose, minX, maxY, 0.0F).setColor(r, g, b, a).setUv(0.0F, 0.0F)
					.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 0.0F, -1.0F);
				consumer.addVertex(pose, maxX, maxY, 0.0F).setColor(r, g, b, a).setUv(1.0F, 0.0F)
					.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 0.0F, -1.0F);
				consumer.addVertex(pose, maxX, minY, 0.0F).setColor(r, g, b, a).setUv(1.0F, 1.0F)
					.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 0.0F, -1.0F);
				consumer.addVertex(pose, minX, minY, 0.0F).setColor(r, g, b, a).setUv(0.0F, 1.0F)
					.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0F, 0.0F, -1.0F);
			}
		);
	}

	private static int blendToWhite(final int rgb, final float amount) {
		if (amount <= 0.0F) {
			return rgb;
		}
		int r = (rgb >> 16) & 0xFF;
		int g = (rgb >> 8) & 0xFF;
		int b = rgb & 0xFF;
		int nr = Mth.clamp((int) Mth.lerp(amount, r, 255.0F), 0, 255);
		int ng = Mth.clamp((int) Mth.lerp(amount, g, 255.0F), 0, 255);
		int nb = Mth.clamp((int) Mth.lerp(amount, b, 255.0F), 0, 255);
		return (nr << 16) | (ng << 8) | nb;
	}

	private static final class ActiveTelegraph {
		final byte shape;
		final double x;
		final double y;
		final double z;
		final float yawDeg;
		final float radiusOrLength;
		final float widthOrHalfAngle;
		final int color;
		final int windupTicks;
		final int activeTicks;
		final int totalTicks;
		final int sourceEntityId;
		int ageTicks;

		ActiveTelegraph(final BossTelegraphPayload payload) {
			this.shape = payload.shape();
			this.x = payload.x();
			this.y = payload.y();
			this.z = payload.z();
			this.yawDeg = payload.yawDeg();
			this.radiusOrLength = payload.radiusOrLength();
			this.widthOrHalfAngle = payload.widthOrHalfAngle();
			this.color = payload.color();
			this.windupTicks = Math.max(1, payload.windupTicks());
			this.activeTicks = Math.max(0, payload.activeTicks());
			this.totalTicks = this.windupTicks + this.activeTicks + IMPACT_FLASH_TICKS;
			this.sourceEntityId = payload.sourceEntityId();
		}
	}
}
