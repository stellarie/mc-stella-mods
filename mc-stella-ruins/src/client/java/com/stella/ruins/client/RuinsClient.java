package com.stella.ruins.client;

import net.fabricmc.api.ClientModInitializer;

/** Client hooks. Gameplay stays on the server. */
public final class RuinsClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		BossTelegraphRenderer.register();
	}
}
