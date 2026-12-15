package com.stella.villages.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.stella.villages.McStellaVillages;
import com.stella.villages.network.BossTelegraphPayload;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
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
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** Renders 3D diegetic boss AoE telegraphs as layered illuminated ground quads with a contracting inner ring. */
public final class BossTelegraphRenderer {
	private static final double BASE_Y_OFFSET = 0.03;
	private static final double LAYER_Y_STEP = 0.004;
	private static final int FADE_IN_TICKS = 3;
	private static final int FADE_OUT_TICKS = 4;

	private static final Identifier TEX_HUNT_CIRCLE = Identifier.fromNamespaceAndPath(
		McStellaVillages.MOD_ID, "textures/effect/telegraph/hunt_circle.png"
	);
	private static final Identifier TEX_HUNT_RING = Identifier.fromNamespaceAndPath(
		McStellaVillages.MOD_ID, "textures/effect/telegraph/hunt_ring.png"
	);
	private static final Identifier TEX_PILLAR = Identifier.fromNamespaceAndPath(
		McStellaVillages.MOD_ID, "textures/effect/telegraph/pillar.png"
	);
	private static final Identifier TEX_SHOCKWAVE = Identifier.fromNamespaceAndPath(
		McStellaVillages.MOD_ID, "textures/effect/telegraph/shockwave.png"
	);

	private static final List<ActiveTelegraph> ACTIVE = new CopyOnWriteArrayList<>();

	private static final class ActiveTelegraph {
		final byte shape;
		final double x;
		final double y;
		final double z;
		final float radius;
		final int color;
		final int durationTicks;
		final int anchorEntityId;
		int ageTicks;

		ActiveTelegraph(final BossTelegraphPayload payload) {
			this.shape = payload.shape();
			this.x = payload.x();
			this.y = payload.y();
			this.z = payload.z();
			this.radius = payload.radius();
			this.color = payload.color();
			this.durationTicks = Math.max(1, payload.durationTicks());
			this.anchorEntityId = payload.anchorEntityId();
		}

		float alphaFactor(final float partial) {
			float age = ageTicks + partial;
			float fadeIn = Mth.clamp(age / FADE_IN_TICKS, 0.0F, 1.0F);
			float remaining = durationTicks - age;
			float fadeOut = Mth.clamp(remaining / FADE_OUT_TICKS, 0.0F, 1.0F);
			return Math.min(fadeIn, fadeOut);
		}
	}

	private BossTelegraphRenderer() {
	}

	public static void register() {
		ClientPlayNetworking.registerGlobalReceiver(BossTelegraphPayload.TYPE, (payload, context) ->
			context.client().execute(() -> ACTIVE.add(new ActiveTelegraph(payload)))
		);
		ClientTickEvents.END_CLIENT_TICK.register(BossTelegraphRenderer::tick);
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> ACTIVE.clear());
		LevelRenderEvents.COLLECT_SUBMITS.register(BossTelegraphRenderer::submit);
	}

	private static void tick(final Minecraft client) {
		if (client.level == null) {
			ACTIVE.clear();
			return;
		}
		Iterator<ActiveTelegraph> it = ACTIVE.iterator();
		while (it.hasNext()) {
			ActiveTelegraph telegraph = it.next();
			telegraph.ageTicks++;
			if (telegraph.ageTicks >= telegraph.durationTicks) {
				ACTIVE.remove(telegraph);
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
			float fadeAlpha = telegraph.alphaFactor(partial);
			if (fadeAlpha <= 0.005F) {
				continue;
			}
			Vec3 pos = resolveGroundPosition(minecraft.level, telegraph, partial);
			float age = telegraph.ageTicks + partial;
			float progress = Mth.clamp(age / telegraph.durationTicks, 0.0F, 1.0F);
			float ageSeconds = age / 20.0F;
			renderTelegraph(poseStack, collector, camera, pos, telegraph.shape, telegraph.radius, telegraph.color, progress, ageSeconds, fadeAlpha);
		}
	}

	private static Vec3 resolveGroundPosition(
		final Level level, final ActiveTelegraph telegraph, final float partial
	) {
		double px = telegraph.x;
		double py = telegraph.y;
		double pz = telegraph.z;
		if (telegraph.anchorEntityId != BossTelegraphPayload.NO_ANCHOR) {
			Entity anchor = level.getEntity(telegraph.anchorEntityId);
			if (anchor != null && anchor.isAlive()) {
				px = Mth.lerp(partial, anchor.xOld, anchor.getX());
				py = Mth.lerp(partial, anchor.yOld, anchor.getY());
				pz = Mth.lerp(partial, anchor.zOld, anchor.getZ());
			}
		}
		BlockPos.MutableBlockPos cursor = BlockPos.containing(px, py, pz).mutable();
		for (int dy = 0; dy <= 8; dy++) {
			if (!level.getBlockState(cursor).isAir()) {
				return new Vec3(px, cursor.getY() + 1.0, pz);
			}
			cursor.move(0, -1, 0);
		}
		return new Vec3(px, py, pz);
	}

	private static void renderTelegraph(
		final PoseStack poseStack,
		final SubmitNodeCollector collector,
		final CameraRenderState camera,
		final Vec3 worldPos,
		final byte shape,
		final float radius,
		final int color,
		final float progress,
		final float ageSeconds,
		final float fadeAlpha
	) {
		Vec3 rel = worldPos.subtract(camera.pos);

		poseStack.pushPose();
		poseStack.translate(rel.x, rel.y + BASE_Y_OFFSET, rel.z);

		if (shape == BossTelegraphPayload.SHAPE_SHOCKWAVE) {
			float easeOut = 1.0F - (1.0F - progress) * (1.0F - progress);
			float fadeOut = 1.0F - progress;
			float outerRadius = Mth.lerp(easeOut, radius * 0.25F, radius * 1.2F);
			submitLayer(poseStack, collector, TEX_SHOCKWAVE, outerRadius, ageSeconds * 32.0F, color, 0.94F * fadeOut, 0);
			float innerRadius = Mth.lerp(easeOut, radius * 0.14F, radius * 0.80F);
			submitLayer(poseStack, collector, TEX_SHOCKWAVE, innerRadius, -ageSeconds * 48.0F, color, 0.65F * fadeOut * fadeOut, 1);
			poseStack.popPose();
			return;
		}
		if (shape == BossTelegraphPayload.SHAPE_PILLAR) {
			float height = Math.max(6.0F, radius * 2.5F);
			float grow = Mth.clamp(progress * 4.0F, 0.2F, 1.0F);
			float fadeOut = (1.0F - progress) * (1.0F - progress);
			float halfWidth = Math.max(0.65F, radius * 0.45F) * (0.85F + 0.30F * progress);
			submitPillar(poseStack, collector, TEX_PILLAR, halfWidth, height * grow, ageSeconds * 50.0F, color, 0.92F * fadeOut);
			poseStack.popPose();
			return;
		}

		float pulse = 0.86F + 0.14F * Mth.sin(ageSeconds * 10.0F);
		float contractingRadius = Mth.lerp(progress, radius * 1.02F, radius * 0.22F);

		// Layer 0: outer hunting mark / impact boundary ring
		submitLayer(poseStack, collector, TEX_HUNT_CIRCLE, radius, ageSeconds * 18.0F, color, 0.85F * pulse * fadeAlpha, 0);
		// Layer 1: contracting inner crimson/gold seal ring
		submitLayer(poseStack, collector, TEX_HUNT_RING, contractingRadius, -ageSeconds * 42.0F, color, (0.72F + 0.28F * progress) * fadeAlpha, 1);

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

	private static void submitLayer(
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
			(pose, consumer) -> emitQuad(pose, consumer, halfSize, r, g, b, a)
		);
		poseStack.popPose();
	}

	private static void emitQuad(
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
}
