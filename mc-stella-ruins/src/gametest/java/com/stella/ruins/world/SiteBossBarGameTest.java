package com.stella.ruins.world;

import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundBossEventPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.BossEvent;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

/** AC01: server-managed encounter bossbars per dimension and core, viewer lifecycle, independence and reload. */
public class SiteBossBarGameTest {
	static final int TICKS = 6000;

	record ObservedPlayer(ServerPlayer player, EmbeddedChannel channel) {
	}

	private static ObservedPlayer joinObserved(final WorldTestSupport.Arena arena, final Vec3 at) {
		CommonListenerCookie cookie = CommonListenerCookie.createInitial(new GameProfile(UUID.randomUUID(), "bar-viewer"), false);
		ServerPlayer player = new ServerPlayer(arena.level().getServer(), arena.level(), cookie.gameProfile(), cookie.clientInformation());
		Connection connection = new Connection(PacketFlow.SERVERBOUND);
		EmbeddedChannel channel = new EmbeddedChannel(connection);
		arena.level().getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
		player.setGameMode(GameType.SURVIVAL);
		player.teleportTo(arena.level(), at.x, at.y, at.z, Set.of(), 0.0F, 0.0F, true);
		arena.players().add(player);
		return new ObservedPlayer(player, channel);
	}

	private static List<ClientboundBossEventPacket> drainBossPackets(final EmbeddedChannel channel) {
		List<ClientboundBossEventPacket> packets = new ArrayList<>();
		Object msg;
		while ((msg = channel.readOutbound()) != null) {
			if (msg instanceof ClientboundBossEventPacket packet) {
				packets.add(packet);
			}
		}
		return packets;
	}

	private static final class BarTracker implements ClientboundBossEventPacket.Handler {
		final Set<UUID> added = new LinkedHashSet<>();
		final Set<UUID> removed = new LinkedHashSet<>();
		final List<String> titles = new ArrayList<>();
		final List<Float> progresses = new ArrayList<>();

		void consume(final List<ClientboundBossEventPacket> packets) {
			for (ClientboundBossEventPacket packet : packets) {
				packet.dispatch(this);
			}
		}

		@Override
		public void add(final UUID id, final Component name, final float progress, final BossEvent.BossBarColor color, final BossEvent.BossBarOverlay overlay,
			final boolean darkenScreen, final boolean playMusic, final boolean createWorldFog) {
			this.added.add(id);
			this.titles.add(name.getString());
			this.progresses.add(progress);
		}

		@Override
		public void remove(final UUID id) {
			this.removed.add(id);
		}

		@Override
		public void updateProgress(final UUID id, final float progress) {
			this.progresses.add(progress);
		}

		@Override
		public void updateName(final UUID id, final Component name) {
			this.titles.add(name.getString());
		}

		@Override
		public void updateStyle(final UUID id, final BossEvent.BossBarColor color, final BossEvent.BossBarOverlay overlay) {
		}

		@Override
		public void updateProperties(final UUID id, final boolean darkenScreen, final boolean playMusic, final boolean createWorldFog) {
		}
	}

	@GameTest(maxTicks = TICKS)
	public void activeEncounterShowsBoundedBossBarAndRemovesItOnCompletion(final GameTestHelper helper) {
		WorldTestSupport.inArena(helper, WorldTestInit.surface, arena -> {
			ObservedPlayer viewer = joinObserved(arena, arena.standAt(3, 3));
			drainBossPackets(viewer.channel());
			arena.core().pulse(arena.level());
			BarTracker active = new BarTracker();
			active.consume(drainBossPackets(viewer.channel()));
			boolean bounded = !active.progresses.isEmpty() && active.progresses.stream().allMatch(p -> p >= 0.0F && p <= 1.0F);
			boolean hasTitle = active.titles.stream().anyMatch(t -> !t.isBlank());
			arena.freeze();
			arena.killRoster(viewer.player());
			arena.core().pulse(arena.level());
			BarTracker after = new BarTracker();
			after.consume(drainBossPackets(viewer.channel()));
			WorldTestSupport.result("bossBarLifecycle", "added=" + active.added.size() + " bounded=" + bounded + " hasTitle=" + hasTitle + " removed=" + after.removed.size());
			helper.assertTrue(active.added.size() == 1, "expected 1 bossbar add packet on wake, saw " + active.added.size());
			helper.assertTrue(hasTitle, "bossbar title was empty");
			helper.assertTrue(bounded, "bossbar progress was missing or out of [0,1]: " + active.progresses);
			helper.assertTrue(after.removed.containsAll(active.added), "bossbar was not removed after completion");
		});
	}

	@GameTest(maxTicks = TICKS)
	public void departingPlayerLosesBossBarWithoutDroppingEncounter(final GameTestHelper helper) {
		WorldTestSupport.inArena(helper, WorldTestInit.surface, arena -> {
			ObservedPlayer viewer = joinObserved(arena, arena.standAt(3, 3));
			drainBossPackets(viewer.channel());
			arena.core().pulse(arena.level());
			BarTracker active = new BarTracker();
			active.consume(drainBossPackets(viewer.channel()));
			Vec3 far = arena.standAt(arena.site().activationRadius() + 80, 0);
			viewer.player().teleportTo(arena.level(), far.x, far.y, far.z, Set.of(), 0.0F, 0.0F, true);
			arena.core().pulse(arena.level());
			BarTracker left = new BarTracker();
			left.consume(drainBossPackets(viewer.channel()));
			WorldTestSupport.result("bossBarDeparture", "added=" + active.added.size() + " removedOnDepart=" + left.removed.size());
			helper.assertTrue(active.added.size() == 1, "expected 1 bossbar add packet on wake, saw " + active.added.size());
			helper.assertTrue(left.removed.containsAll(active.added), "stale bossbar remained after player departed");
		});
	}

	@GameTest(maxTicks = TICKS)
	public void reloadingActiveEncounterReconstructsBossBarFromSavedState(final GameTestHelper helper) {
		WorldTestSupport.inArena(helper, WorldTestInit.surface, arena -> {
			ObservedPlayer first = joinObserved(arena, arena.standAt(3, 3));
			arena.core().pulse(arena.level());
			arena.leave(first.player());
			arena.core().pulse(arena.level());
			ObservedPlayer returning = joinObserved(arena, arena.standAt(3, 3));
			drainBossPackets(returning.channel());
			arena.core().pulse(arena.level());
			BarTracker rebuilt = new BarTracker();
			rebuilt.consume(drainBossPackets(returning.channel()));
			WorldTestSupport.result("bossBarReload", "phase=" + arena.phase() + " reconstructed=" + rebuilt.added.size());
			helper.assertTrue(arena.phase() == RuinPhase.ACTIVE, "encounter did not remain active for reload check");
			helper.assertTrue(rebuilt.added.size() == 1, "expected reconstructed bossbar for returning player, saw " + rebuilt.added.size());
		});
	}
}
