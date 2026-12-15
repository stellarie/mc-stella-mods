package com.stella.spells;

import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.WolfRenderer;
import net.minecraft.client.renderer.entity.state.WolfRenderState;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;

/**
 * Draws the summoned astral direwolf with a translucent spectral tint so it reads as a spirit wolf.
 */
final class SummonedWolfRenderer extends WolfRenderer {
	/** ARGB: alpha 0x94 (~0.58) with a pale astral-blue wash. */
	private static final int SPECTRAL_TINT = 0x94B8E4FF;

	SummonedWolfRenderer(final EntityRendererProvider.Context context) {
		super(context);
	}

	@Override
	protected int getModelTint(final WolfRenderState state) {
		return SPECTRAL_TINT;
	}

	@Override
	protected RenderType getRenderType(
		final WolfRenderState state, final boolean bodyVisible, final boolean translucent, final boolean glowing
	) {
		return RenderTypes.entityTranslucent(this.getTextureLocation(state));
	}
}
