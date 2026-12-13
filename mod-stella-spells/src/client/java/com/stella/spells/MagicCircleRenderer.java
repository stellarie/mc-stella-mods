package com.stella.spells;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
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

/** Renders active cast magic circles and held-spellbook circles as layered illuminated 3D quads. */
final class MagicCircleRenderer {
	private static final double BASE_Y_OFFSET = 0.02;
	private static final double LAYER_Y_STEP = 0.002;
	private static final int ANTIQUE_GOLD = 0xD8AF62;

	private static final Identifier TEX_HALO = tex("textures/effect/circle/halo.png");
	private static final Identifier TEX_FRAME = tex("textures/effect/circle/frame.png");
	private static final Identifier TEX_RUNES = tex("textures/effect/circle/runes.png");
	private static final Identifier TEX_HEXAGRAM = tex("textures/effect/circle/hexagram.png");
	private static final Identifier TEX_CONSTELLATION = tex("textures/effect/circle/constellation.png");

	private static final Identifier SEAL_STORM = tex("textures/effect/circle/seal/storm.png");
	private static final Identifier SEAL_VOID = tex("textures/effect/circle/seal/void.png");
	private static final Identifier SEAL_FLAME = tex("textures/effect/circle/seal/flame.png");
	private static final Identifier SEAL_FROST = tex("textures/effect/circle/seal/frost.png");
	private static final Identifier SEAL_PLAGUE = tex("textures/effect/circle/seal/plague.png");
	private static final Identifier SEAL_SANCTUARY = tex("textures/effect/circle/seal/sanctuary.png");
	private static final Identifier SEAL_WARD = tex("textures/effect/circle/seal/ward.png");
	private static final Identifier SEAL_ASTRAL = tex("textures/effect/circle/seal/astral.png");

	private MagicCircleRenderer() {
	}

	static void register() {
		LevelRenderEvents.COLLECT_SUBMITS.register(MagicCircleRenderer::submit);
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

		for (MagicCircleManager.ActiveCircle circle : MagicCircleManager.activeCircles()) {
			float alpha = circle.alphaFactor(partial);
			if (alpha <= 0.005F) {
				continue;
			}
			Vec3 pos = resolvePosition(minecraft, circle, partial);
			float ageSeconds = (circle.ageTicks + partial) / 20.0F;
			renderCircle(poseStack, collector, camera, pos, circle.radius, circle.color, circle.spellId, ageSeconds, alpha);
		}

		for (MagicCircleManager.HeldCircle circle : MagicCircleManager.heldCircles()) {
			float alpha = circle.alphaFactor(partial);
			if (alpha <= 0.005F) {
				continue;
			}
			Entity owner = minecraft.level.getEntity(circle.entityId);
			if (owner == null || !owner.isAlive()) {
				continue;
			}
			Vec3 pos = new Vec3(
				Mth.lerp(partial, owner.xOld, owner.getX()),
				Mth.lerp(partial, owner.yOld, owner.getY()),
				Mth.lerp(partial, owner.zOld, owner.getZ())
			);
			float ageSeconds = (circle.ageTicks + partial) / 20.0F;
			renderCircle(
				poseStack, collector, camera, pos, MagicCircleManager.HELD_RADIUS,
				circle.color, circle.spellId, ageSeconds, alpha
			);
		}
	}

	private static Vec3 resolvePosition(
		final Minecraft minecraft, final MagicCircleManager.ActiveCircle circle, final float partial
	) {
		if (circle.anchorEntityId != MagicCirclePayload.NO_ANCHOR && minecraft.level != null) {
			Entity anchor = minecraft.level.getEntity(circle.anchorEntityId);
			if (anchor != null && anchor.isAlive()) {
				return new Vec3(
					Mth.lerp(partial, anchor.xOld, anchor.getX()),
					Mth.lerp(partial, anchor.yOld, anchor.getY()),
					Mth.lerp(partial, anchor.zOld, anchor.getZ())
				);
			}
		}
		return new Vec3(circle.x, circle.y, circle.z);
	}

	private static void renderCircle(
		final PoseStack poseStack,
		final SubmitNodeCollector collector,
		final CameraRenderState camera,
		final Vec3 worldPos,
		final float radius,
		final int color,
		final String spellId,
		final float ageSeconds,
		final float fadeAlpha
	) {
		Vec3 rel = worldPos.subtract(camera.pos);
		float breath = 0.85F + 0.15F * Mth.sin(ageSeconds * 3.0F);
		float sealPulse = 0.88F + 0.12F * Mth.sin(ageSeconds * 4.2F);

		poseStack.pushPose();
		poseStack.translate(rel.x, rel.y + BASE_Y_OFFSET, rel.z);

		// Layer 0: tinted breathing halo
		submitLayer(poseStack, collector, TEX_HALO, radius * 1.12F, 0.0F, color, 0.22F * breath * fadeAlpha, 0);
		// Layer 1: stationary antique gold frame
		submitLayer(poseStack, collector, TEX_FRAME, radius, 0.0F, ANTIQUE_GOLD, 0.85F * fadeAlpha, 1);
		// Layer 2: tinted runes rotating +8 deg/s
		submitLayer(poseStack, collector, TEX_RUNES, radius * 0.96F, ageSeconds * 8.0F, color, 0.85F * fadeAlpha, 2);
		// Layer 3: tinted hexagram rotating -12 deg/s
		submitLayer(poseStack, collector, TEX_HEXAGRAM, radius * 0.88F, -ageSeconds * 12.0F, color, 0.80F * fadeAlpha, 3);
		// Layer 4: tinted constellation rotating +4 deg/s
		submitLayer(poseStack, collector, TEX_CONSTELLATION, radius * 0.82F, ageSeconds * 4.0F, color, 0.55F * fadeAlpha, 4);
		// Layer 5: central spell-family seal with gentle pulse
		submitLayer(poseStack, collector, sealTexture(spellId), radius * 0.52F, 0.0F, color, 0.90F * sealPulse * fadeAlpha, 5);

		poseStack.popPose();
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

	private static Identifier sealTexture(final String spellId) {
		if (spellId == null) {
			return SEAL_ASTRAL;
		}
		return switch (spellId) {
			case "chainstorm", "static_lash", "spark_shot", "gale_step", "tailwind", "battle_hymn" -> SEAL_STORM;
			case "void_well", "gravity", "riftwalk", "wither_seal", "shadow_veil", "time_lock" -> SEAL_VOID;
			case "flame_ring", "dragonfall", "ember_brand", "phoenix_mantle", "berserk", "explosive_arrow" -> SEAL_FLAME;
			case "frost_nova", "frostbind", "ice_lance", "tidal_push", "tide_lungs" -> SEAL_FROST;
			case "plague_cloud", "venom_dart", "sapping_hex", "briar_snare", "slimebound" -> SEAL_PLAGUE;
			case "sanctuary", "purify", "consecrate", "mending_word", "life_bloom", "holy_light",
				"prayer_of_mending", "renew", "guardian_angel" -> SEAL_SANCTUARY;
			case "wardens_roar", "stoneguard", "aegis_of_the_deep", "bulwark_hymn", "divine_shield",
				"resurrection_ward", "iron_skin", "counter_stance", "unbroken_vow" -> SEAL_WARD;
			default -> SEAL_ASTRAL;
		};
	}
}
