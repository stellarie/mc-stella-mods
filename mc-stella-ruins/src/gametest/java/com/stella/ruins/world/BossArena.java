package com.stella.ruins.world;

import com.mojang.authlib.GameProfile;
import com.stella.ruins.StellaRuins;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * Shared controlled server arena fixture for the boss overhaul regression suite.
 * Uses framework ticks, deterministic targets, subject-specific entity identities,
 * and structured INFO logging through the mod logger.
 */
public final class BossArena {
	public static final int HEARTBEAT_INTERVAL = 5;

	private final GameTestHelper helper;
	private final ServerLevel level;
	private final List<ServerPlayer> players = new ArrayList<>();
	private final List<Entity> spawned = new ArrayList<>();

	private BossArena(final GameTestHelper helper) {
		this.helper = helper;
		this.level = helper.getLevel();
		buildFloor();
	}

	public static BossArena open(final GameTestHelper helper) {
		return new BossArena(helper);
	}

	private void buildFloor() {
		for (int x = -6; x <= 14; x++) {
			for (int z = -6; z <= 14; z++) {
				BlockPos pos = this.helper.absolutePos(new BlockPos(x, 0, z));
				this.level.setBlockAndUpdate(pos, Blocks.STONE_BRICKS.defaultBlockState());
				this.level.setBlockAndUpdate(pos.above(), Blocks.AIR.defaultBlockState());
				this.level.setBlockAndUpdate(pos.above(2), Blocks.AIR.defaultBlockState());
				this.level.setBlockAndUpdate(pos.above(3), Blocks.AIR.defaultBlockState());
			}
		}
	}

	public ServerLevel level() {
		return this.level;
	}

	public Vec3 spot(final double x, final double y, final double z) {
		return this.helper.absoluteVec(new Vec3(x, y, z));
	}

	/** Spawns a registered production RuinMobKind at a safe height above the arena floor. */
	public Mob spawnBoss(final String kindId, final double x, final double z) {
		RuinMobKind kind = RuinMobKind.get(kindId);
		this.helper.assertTrue(kind != null, "production RuinMobKind missing: " + kindId);
		Vec3 at = spot(x, 2.0, z);
		Mob mob = kind.spawn(this.level, at);
		this.helper.assertTrue(mob != null && this.level.getEntity(mob.getUUID()) == mob, "failed to spawn boss: " + kindId);
		this.spawned.add(mob);
		return mob;
	}

	/** Joins a deterministic Survival ServerPlayer target that ticks every framework tick. */
	public ServerPlayer joinTarget(final String name, final double x, final double z) {
		CommonListenerCookie cookie = CommonListenerCookie.createInitial(new GameProfile(UUID.randomUUID(), name), false);
		ServerPlayer player = new ServerPlayer(this.level.getServer(), this.level, cookie.gameProfile(), cookie.clientInformation());
		Connection connection = new Connection(PacketFlow.SERVERBOUND);
		new EmbeddedChannel(connection);
		this.level.getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
		player.setGameMode(GameType.SURVIVAL);
		Vec3 at = spot(x, 2.0, z);
		player.teleportTo(this.level, at.x, at.y, at.z, Set.of(), 0.0F, 0.0F, true);
		player.getAttribute(Attributes.MAX_HEALTH).setBaseValue(200.0);
		player.setHealth(200.0F);
		makeVulnerable(player);
		this.players.add(player);
		this.helper.onEachTick(() -> {
			if (!player.isRemoved()) {
				player.doTick();
			}
		});
		return player;
	}

	private static void makeVulnerable(final ServerPlayer player) {
		player.hasChangedDimension();
		for (int i = 0; i < 200 && !player.connection.hasClientLoaded(); i++) {
			player.connection.tickClientLoadTimeout();
		}
	}

	public void cleanup() {
		for (ServerPlayer player : new ArrayList<>(this.players)) {
			this.level.getServer().getPlayerList().remove(player);
		}
		this.players.clear();
		for (Entity entity : new ArrayList<>(this.spawned)) {
			if (!entity.isRemoved()) {
				entity.discard();
			}
		}
		this.spawned.clear();
	}

	public static void state(final String test, final int tick, final String transition) {
		StellaRuins.LOGGER.info("[BEHAVIOR] test={} tick={} STATE {}", test, tick, transition);
	}

	public static void heartbeat(final String test, final int tick, final String details) {
		if (tick % HEARTBEAT_INTERVAL == 0) {
			StellaRuins.LOGGER.info("[BEHAVIOR] test={} tick={} HEARTBEAT {}", test, tick, details);
		}
	}

	public static void result(final String test, final String outcome) {
		StellaRuins.LOGGER.info("[BEHAVIOR] test={} RESULT {}", test, outcome);
	}
}
