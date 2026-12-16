package com.stella.end;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.Vec3;

/** Where a player lands when the End portal sends them: in the Castle Courtyard on floor 1, facing the stepped citadel entrance. */
public final class CastleArrival {
	/** Facing north across the courtyard toward the stepped citadel entrance. */
	private static final float YAW = 180.0F;

	private CastleArrival() {
	}

	/** The crossing into the castle, building the castle first when the world has none. */
	public static TeleportTransition transition(final ServerLevel end) {
		EndCastles.ensureBuilt(end);
		CastleLayout.FloorPlan plan = EndCastles.layout(end).floor(1);
		Vec3 at = new Vec3(EndCastle.MIN_X + plan.landingX() + 0.5, EndCastle.standY(1), EndCastle.MIN_Z + plan.landingZ() + 0.5);
		return new TeleportTransition(end, at, Vec3.ZERO, YAW, 0.0F, TeleportTransition.PLAY_PORTAL_SOUND.then(TeleportTransition.PLACE_PORTAL_TICKET));
	}
}
