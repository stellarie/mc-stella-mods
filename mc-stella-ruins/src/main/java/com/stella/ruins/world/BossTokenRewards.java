package com.stella.ruins.world;

import com.stella.ruins.StellaRuins;
import com.stella.ruins.reward.RuinItems;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/**
 * Authoritative boss token awards for the eight boss-bearing ruin encounters.
 * Guarantees exactly one token per eligible completion, suppresses duplicate
 * callbacks for the same completion, and allows subsequent legitimate clears.
 */
public final class BossTokenRewards {
	public static final Set<String> ELIGIBLE_SITES = Set.of(
		"ambush_camp",
		"deep_forge",
		"fallen_watchtower",
		"proving_grounds",
		"ruined_keep",
		"sealed_vault",
		"spider_nest",
		"wayshrine"
	);

	private static final int MAX_TRACKED_COMPLETIONS = 4096;
	private static final Map<CompletionKey, Boolean> AWARDED_COMPLETIONS = Collections.synchronizedMap(
		new LinkedHashMap<>(256, 0.75f, false) {
			@Override
			protected boolean removeEldestEntry(final Map.Entry<CompletionKey, Boolean> eldest) {
				return size() > MAX_TRACKED_COMPLETIONS;
			}
		}
	);

	private static final AtomicLong ELIGIBLE_CLEARS = new AtomicLong();
	private static final AtomicLong TOKENS_AWARDED = new AtomicLong();
	private static final AtomicLong DUPLICATES_SUPPRESSED = new AtomicLong();
	private static final AtomicLong INELIGIBLE_REJECTED = new AtomicLong();

	private BossTokenRewards() {
	}

	/** True when the given site is one of the eight boss-token-eligible encounters. */
	public static boolean isEligible(final RuinSite site) {
		return site != null && isEligible(site.id());
	}

	/** True when the given site id is one of the eight boss-token-eligible encounters. */
	public static boolean isEligible(final String siteId) {
		return siteId != null && ELIGIBLE_SITES.contains(siteId);
	}

	/**
	 * Awards one boss token for an authoritative completion using the vault's persistent
	 * completion identifier to deduplicate repeated completion callbacks.
	 */
	public static boolean award(final ServerLevel level, final RuinSite site, final RuinVaultBlockEntity vault) {
		if (level == null || site == null || vault == null) {
			INELIGIBLE_REJECTED.incrementAndGet();
			return false;
		}
		return award(level, site, vault, vault.completionId());
	}

	/**
	 * Awards one boss token for an authoritative completion identified by {@code completionId}.
	 * Repeated calls with the same (dimension, vaultPos, siteId, completionId) are suppressed.
	 * Subsequent legitimate clears with a new {@code completionId} award a new token.
	 */
	public static boolean award(
		final ServerLevel level,
		final RuinSite site,
		final RuinVaultBlockEntity vault,
		final String completionId
	) {
		if (level == null || site == null || vault == null || completionId == null || completionId.isBlank()) {
			INELIGIBLE_REJECTED.incrementAndGet();
			return false;
		}
		if (!isEligible(site)) {
			INELIGIBLE_REJECTED.incrementAndGet();
			return false;
		}
		CompletionKey key = new CompletionKey(level.dimension(), vault.getBlockPos().immutable(), site.id(), completionId);
		synchronized (AWARDED_COMPLETIONS) {
			if (AWARDED_COMPLETIONS.containsKey(key)) {
				DUPLICATES_SUPPRESSED.incrementAndGet();
				StellaRuins.LOGGER.debug("[RUINS] boss_token duplicate suppressed site={} pos={} key={}", site.id(), vault.getBlockPos().toShortString(), completionId);
				return false;
			}
			AWARDED_COMPLETIONS.put(key, Boolean.TRUE);
		}
		long clears = ELIGIBLE_CLEARS.incrementAndGet();
		ItemStack token = new ItemStack(RuinItems.bossToken(), 1);
		if (!vault.addReward(token)) {
			AWARDED_COMPLETIONS.remove(key);
			return false;
		}
		long awarded = TOKENS_AWARDED.incrementAndGet();
		StellaRuins.LOGGER.info(
			"[RUINS] boss_token awarded site={} pos={} tokensAwarded={} eligibleClears={} tokensPerClear={}",
			site.id(),
			vault.getBlockPos().toShortString(),
			awarded,
			clears,
			tokensPerEligibleClear()
		);
		return true;
	}

	public static long eligibleClears() {
		return ELIGIBLE_CLEARS.get();
	}

	public static long tokensAwarded() {
		return TOKENS_AWARDED.get();
	}

	public static long duplicatesSuppressed() {
		return DUPLICATES_SUPPRESSED.get();
	}

	public static long ineligibleRejected() {
		return INELIGIBLE_REJECTED.get();
	}

	/** Measured ratio of boss tokens awarded per eligible clear. */
	public static double tokensPerEligibleClear() {
		long clears = ELIGIBLE_CLEARS.get();
		return clears == 0L ? 0.0 : (double) TOKENS_AWARDED.get() / (double) clears;
	}

	/** Clears deduplication history and metrics (intended for deterministic tests). */
	public static void resetTracking() {
		AWARDED_COMPLETIONS.clear();
		ELIGIBLE_CLEARS.set(0L);
		TOKENS_AWARDED.set(0L);
		DUPLICATES_SUPPRESSED.set(0L);
		INELIGIBLE_REJECTED.set(0L);
	}

	private record CompletionKey(
		ResourceKey<Level> dimension,
		BlockPos vaultPos,
		String siteId,
		String completionId
	) {
		private CompletionKey {
			Objects.requireNonNull(dimension, "dimension");
			Objects.requireNonNull(vaultPos, "vaultPos");
			Objects.requireNonNull(siteId, "siteId");
			Objects.requireNonNull(completionId, "completionId");
		}
	}
}
