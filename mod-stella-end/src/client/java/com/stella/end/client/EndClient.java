package com.stella.end.client;

import com.stella.end.BehaviorLog;
import net.fabricmc.api.ClientModInitializer;

/** Client entrypoint for the End castle mod: registers 3D boss AoE telegraph rendering. */
public final class EndClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		BossTelegraphRenderer.register();
		BehaviorLog.info("[END] client ready");
	}
}
