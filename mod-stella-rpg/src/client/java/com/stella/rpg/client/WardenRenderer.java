package com.stella.rpg.client;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.WitherSkeletonRenderer;
import net.minecraft.client.renderer.entity.state.SkeletonRenderState;
import net.minecraft.resources.Identifier;

@Environment(EnvType.CLIENT)
final class WardenRenderer extends WitherSkeletonRenderer {
	private final Identifier texture;

	WardenRenderer(final EntityRendererProvider.Context context, final Identifier texture) {
		super(context);
		this.texture = texture;
	}

	@Override
	public Identifier getTextureLocation(final SkeletonRenderState state) {
		return this.texture;
	}
}
