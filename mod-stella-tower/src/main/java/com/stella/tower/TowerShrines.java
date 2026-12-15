package com.stella.tower;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.phys.BlockHitResult;

/**
 * Interactive floor shrines (including Surprise #1: Whispering Astral Obelisk) and
 * Surprise #2 (Hidden Secret Alcove Chest) for composed Endless Tower floors.
 */
public final class TowerShrines {
	private static final long SHRINE_SALT = 0x534852494E455301L;
	private static final long SECRET_SALT = 0x5345435245544348L;
	/** Chance (~15%) that a floor's shrine is the rare Whispering Astral Obelisk. */
	public static final double OBELISK_CHANCE = 0.15;
	/** Chance (~25%) that a composed floor hides a weathered secret alcove chest. */
	public static final double SECRET_ALCOVE_CHANCE = 0.25;

	public enum ShrineType {
		HEALING_BRAZIER("Healing Brazier"),
		ARCANE_LEYLINE_PAD("Arcane Leyline Pad"),
		CRYSTAL_CACHE("Crystal Cache"),
		CURSED_ALTAR("Cursed Altar"),
		WHISPERING_ASTRAL_OBELISK("Whispering Astral Obelisk");

		public final String displayName;

		ShrineType(final String displayName) {
			this.displayName = displayName;
		}
	}

	private TowerShrines() {
	}

	public static void register() {
		UseBlockCallback.EVENT.register(TowerShrines::onUseBlock);
	}

	/** Deterministically selects the shrine type for a tower floor (~15% Whispering Astral Obelisk). */
	public static ShrineType typeFor(final long seed, final int floor) {
		Random random = new Random(TowerPlan.mix(seed ^ SHRINE_SALT ^ (floor * 0x9E3779B97F4A7C15L)));
		if (random.nextDouble() < OBELISK_CHANCE) {
			return ShrineType.WHISPERING_ASTRAL_OBELISK;
		}
		return switch (random.nextInt(4)) {
			case 0 -> ShrineType.HEALING_BRAZIER;
			case 1 -> ShrineType.ARCANE_LEYLINE_PAD;
			case 2 -> ShrineType.CRYSTAL_CACHE;
			default -> ShrineType.CURSED_ALTAR;
		};
	}

	/** Whether a composed floor includes Surprise #2: Hidden Secret Alcove Chest (~25%). */
	public static boolean hasSecretAlcove(final long seed, final int floor) {
		Random random = new Random(TowerPlan.mix(seed ^ SECRET_SALT ^ (floor * 0xC2B2AE3D27D4EB4FL)));
		return random.nextDouble() < SECRET_ALCOVE_CHANCE;
	}

	private static InteractionResult onUseBlock(final Player player, final Level level, final InteractionHand hand, final BlockHitResult hit) {
		if (hand != InteractionHand.MAIN_HAND || level.isClientSide() || !(level instanceof ServerLevel serverLevel)
			|| !(player instanceof ServerPlayer serverPlayer)) {
			return InteractionResult.PASS;
		}
		if (!serverLevel.dimension().equals(TowerTravel.TOWER)) {
			return InteractionResult.PASS;
		}
		BlockPos pos = hit.getBlockPos();
		if (!serverLevel.getBlockState(pos).is(Blocks.LODESTONE)) {
			return InteractionResult.PASS;
		}
		int floor = TowerLayout.floorAt(pos);
		if (floor <= 0) {
			return InteractionResult.PASS;
		}
		ShrineData data = ShrineData.get(serverLevel);
		if (data.isClaimed(floor, serverPlayer.getUUID())) {
			serverPlayer.sendSystemMessage(Component.literal("This shrine has already granted you its blessing."));
			return InteractionResult.SUCCESS;
		}
		data.claim(floor, serverPlayer.getUUID());
		ShrineType type = typeFor(serverLevel.getSeed(), floor);
		applyShrine(serverLevel, serverPlayer, pos, floor, type);
		return InteractionResult.SUCCESS;
	}

	private static void applyShrine(final ServerLevel level, final ServerPlayer player, final BlockPos pos, final int floor, final ShrineType type) {
		RandomSource random = RandomSource.create(level.getSeed() ^ (floor * 0x9E3779B97F4A7C15L) ^ player.getUUID().getLeastSignificantBits());
		switch (type) {
			case HEALING_BRAZIER -> {
				player.heal(player.getMaxHealth() * 0.5F);
				player.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 200, 1));
				level.playSound(null, pos, SoundEvents.CAMPFIRE_CRACKLE, SoundSource.PLAYERS, 1.0F, 1.1F);
				level.playSound(null, pos, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 0.9F, 1.2F);
				player.sendSystemMessage(Component.literal("Healing Brazier: Restored 50% HP and granted Regeneration II (10s)."));
			}
			case ARCANE_LEYLINE_PAD -> {
				player.addEffect(new MobEffectInstance(MobEffects.SPEED, 1200, 1));
				player.addEffect(new MobEffectInstance(MobEffects.HASTE, 1200, 1));
				level.playSound(null, pos, SoundEvents.ENCHANTMENT_TABLE_USE, SoundSource.PLAYERS, 1.0F, 1.25F);
				player.sendSystemMessage(Component.literal("Arcane Leyline Pad: Granted Speed II and Haste II (60s)."));
			}
			case CRYSTAL_CACHE -> {
				int emeralds = 10 + random.nextInt(7);
				giveOrDrop(player, new ItemStack(Items.EMERALD, emeralds));
				TowerElement element = TowerElement.values()[random.nextInt(TowerElement.values().length)];
				giveOrDrop(player, RuneShards.shard(element));
				level.playSound(null, pos, SoundEvents.AMETHYST_CLUSTER_BREAK, SoundSource.PLAYERS, 1.0F, 1.2F);
				player.sendSystemMessage(Component.literal("Crystal Cache: Claimed " + emeralds + " Emeralds and 1 Rune Shard!"));
			}
			case CURSED_ALTAR -> {
				float cost = player.getHealth() * 0.25F;
				player.setHealth(Math.max(1.0F, player.getHealth() - cost));
				player.addEffect(new MobEffectInstance(MobEffects.STRENGTH, 1800, 1));
				player.addEffect(new MobEffectInstance(MobEffects.ABSORPTION, 1800, 1));
				int emeralds = 8 + random.nextInt(7);
				giveOrDrop(player, new ItemStack(Items.EMERALD, emeralds));
				level.playSound(null, pos, SoundEvents.WITHER_AMBIENT, SoundSource.PLAYERS, 0.6F, 1.3F);
				player.sendSystemMessage(Component.literal("Cursed Altar: Paid 25% HP for Strength II, Absorption II (90s), and " + emeralds + " Emeralds."));
			}
			case WHISPERING_ASTRAL_OBELISK -> {
				int duration = 6000;
				player.addEffect(new MobEffectInstance(MobEffects.SPEED, duration, 0));
				player.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, duration, 0));
				player.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, duration, 0));
				player.addEffect(new MobEffectInstance(MobEffects.ABSORPTION, duration, 1));
				level.playSound(null, pos, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 1.2F, 1.5F);
				level.playSound(null, pos, SoundEvents.BEACON_ACTIVATE, SoundSource.PLAYERS, 0.9F, 1.25F);
				player.sendSystemMessage(Component.literal("Whispering Astral Obelisk: Starlight Blessing bestowed for 5 minutes!"));
			}
		}
	}

	private static void giveOrDrop(final ServerPlayer player, final ItemStack stack) {
		if (!player.getInventory().add(stack)) {
			if (player.level() instanceof ServerLevel sl) {
				player.spawnAtLocation(sl, stack);
			}
		}
	}

	/**
	 * Converts any {@link BiomeBlocks#SECRET_CHEST_MARKER} in the built volume into an indestructible
	 * secret alcove chest stocked with bonus emeralds and a guaranteed rune shard.
	 */
	static void placeSecretChests(final ServerLevel tower, final int floor, final TowerPlan plan, final TowerVolume volume) {
		if (!plan.isBiome()) {
			return;
		}
		BlockPos origin = plan.origin();
		int found = 0;
		for (int x = 0; x < plan.width(); x++) {
			for (int z = 0; z < plan.depth(); z++) {
				for (int y = plan.low(); y <= plan.roofY(); y++) {
					if (volume.kind(x, y, z) == TowerVolume.BIOME_BLOCK && volume.code(x, y, z) == BiomeBlocks.SECRET_CHEST_MARKER) {
						BlockPos pos = origin.offset(x, y, z);
						Direction facing = x < plan.width() / 2 ? Direction.EAST : Direction.WEST;
						BlockState chestState = TowerBlocks.TOWER_CHEST.defaultBlockState()
							.setValue(ChestBlock.FACING, facing)
							.setValue(ChestBlock.TYPE, ChestType.SINGLE);
						tower.setBlock(pos, chestState, Block.UPDATE_ALL);
						RandomSource random = RandomSource.create(tower.getSeed() ^ (floor * 0x9E3779B97F4A7C15L) ^ (found * 0x517CC1B727220A95L) ^ SECRET_SALT);
						int emeralds = 10 + random.nextInt(9);
						TowerElement element = TowerElement.values()[random.nextInt(TowerElement.values().length)];
						List<ItemStack> given = List.of(
							new ItemStack(Items.EMERALD, emeralds),
							RuneShards.shard(element)
						);
						TowerChests.fill(tower, pos, floor, false, 4, given, random);
						found++;
					}
				}
			}
		}
	}

	/** Persistent per-player, per-floor shrine claim tracking. */
	public static final class ShrineData extends SavedData {
		public static final Codec<ShrineData> CODEC = RecordCodecBuilder.create(instance -> instance.group(
			Codec.STRING.listOf().fieldOf("claims").forGetter(data -> new ArrayList<>(data.claims))
		).apply(instance, ShrineData::new));

		public static final SavedDataType<ShrineData> TYPE = new SavedDataType<>(
			StellaTower.id("shrines"), ShrineData::new, CODEC, DataFixTypes.LEVEL
		);

		private final Set<String> claims = new HashSet<>();

		public ShrineData() {
		}

		private ShrineData(final List<String> saved) {
			this.claims.addAll(saved);
		}

		public static ShrineData get(final ServerLevel level) {
			return level.getDataStorage().computeIfAbsent(TYPE);
		}

		public boolean isClaimed(final int floor, final UUID playerId) {
			return this.claims.contains(key(floor, playerId));
		}

		public void claim(final int floor, final UUID playerId) {
			if (this.claims.add(key(floor, playerId))) {
				setDirty();
			}
		}

		private static String key(final int floor, final UUID playerId) {
			return floor + ":" + playerId;
		}
	}
}
