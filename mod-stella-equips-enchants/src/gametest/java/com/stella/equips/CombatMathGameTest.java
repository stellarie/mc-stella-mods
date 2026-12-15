package com.stella.equips;

import com.stella.equips.enchant.Auras;
import com.stella.equips.enchant.HealthScale;
import com.stella.equips.guardian.BoneShield;
import com.stella.equips.refine.Refine;
import com.stella.equips.refine.RefineEffects;
import com.stella.equips.refine.RefineTier;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.projectile.arrow.Arrow;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Combat math regression suite: projectile velocity normalization for refined bows, BoneShield tier scaling,
 * primary and secondary health deltas with controlled targets, and HealthScale under real sibling configurations
 * plus isolated scale fixtures.
 */
public class CombatMathGameTest {
	private static final Logger LOG = LoggerFactory.getLogger("mod-stella-equips-test.combat-math");
	private static final double TOLERANCE = 1.0e-3;
	private static final double HEALTH_TOLERANCE = 1.0e-2;
	private static final float HIT = 100.0F;
	private static final double TARGET_HEALTH = 1000.0;
	private static final int PADDING = 20;

	static {
		RefineRolls.install();
	}

	@GameTest
	public void refinedBowGainNormalizesByProjectileVelocity(final GameTestHelper helper) {
		int level = 10;
		ItemStack refinedBow = refined(Items.BOW, level);
		ItemStack plainBow = new ItemStack(Items.BOW);
		ServerPlayer player = holder(helper, refinedBow);
		ServerLevel levelWorld = helper.getLevel();
		double[] speeds = {1.5, 3.0};
		double expectedPotentialGain = level * Refine.DAMAGE_PER_LEVEL;

		for (double speed : speeds) {
			Arrow refinedArrow = new Arrow(levelWorld, player, new ItemStack(Items.ARROW), refinedBow);
			refinedArrow.setDeltaMovement(speed, 0.0, 0.0);
			Arrow plainArrow = new Arrow(levelWorld, player, new ItemStack(Items.ARROW), plainBow);
			plainArrow.setDeltaMovement(speed, 0.0, 0.0);
			levelWorld.addFreshEntity(refinedArrow);
			levelWorld.addFreshEntity(plainArrow);

			double baseGain = RefineEffects.baseDamage(refinedArrow) - RefineEffects.baseDamage(plainArrow);
			double potentialGain = RefineEffects.baseDamage(refinedArrow) * refinedArrow.getDeltaMovement().length()
				- RefineEffects.baseDamage(plainArrow) * plainArrow.getDeltaMovement().length();
			refinedArrow.discard();
			plainArrow.discard();

			LOG.info("[BEHAVIOR] test=refinedBowGainNormalizesByProjectileVelocity RESULT speed={} baseGain={} potentialGain={} expected={}",
				speed, baseGain, potentialGain, expectedPotentialGain);
			helper.assertTrue(Math.abs(potentialGain - expectedPotentialGain) < TOLERANCE,
				"at speed " + speed + ", potential gain was " + potentialGain + ", expected " + expectedPotentialGain);
			helper.assertTrue(Math.abs(baseGain - expectedPotentialGain / speed) < TOLERANCE,
				"at speed " + speed + ", baseDamage gain was " + baseGain + ", expected " + (expectedPotentialGain / speed));
		}
		helper.succeed();
	}

	@GameTest
	public void boneShieldUsesNetheriteTierForParryAndOrdinaryShieldStaysBaseline(final GameTestHelper helper) {
		ItemStack boneShield = refined(BoneShield.item(), Refine.MILESTONE_FIRST);
		ItemStack ordinaryShield = refined(Items.SHIELD, Refine.MILESTONE_FIRST);
		double netheriteFactor = RefineTier.factor(new ItemStack(Items.NETHERITE_SWORD));
		double boneFactor = RefineTier.factor(boneShield);
		double shieldFactor = RefineTier.factor(ordinaryShield);
		double boneParry = RefineEffects.parryShare(boneShield);
		double shieldParry = RefineEffects.parryShare(ordinaryShield);
		double expectedBoneParry = Math.min(1.0, RefineEffects.PARRY_SHARE_FIRST * netheriteFactor);
		double expectedShieldParry = Math.min(1.0, RefineEffects.PARRY_SHARE_FIRST * RefineTier.BASELINE);

		LOG.info("[BEHAVIOR] test=boneShieldUsesNetheriteTierForParryAndOrdinaryShieldStaysBaseline RESULT boneFactor={} shieldFactor={} boneParry={} shieldParry={}",
			boneFactor, shieldFactor, boneParry, shieldParry);
		helper.assertTrue(Math.abs(boneFactor - netheriteFactor) < TOLERANCE, "BoneShield tier factor was " + boneFactor + ", expected " + netheriteFactor);
		helper.assertTrue(Math.abs(shieldFactor - RefineTier.BASELINE) < TOLERANCE, "ordinary shield tier factor was " + shieldFactor);
		helper.assertTrue(Math.abs(boneParry - expectedBoneParry) < TOLERANCE, "BoneShield +10 parry share was " + boneParry + ", expected " + expectedBoneParry);
		helper.assertTrue(Math.abs(shieldParry - expectedShieldParry) < TOLERANCE, "ordinary shield +10 parry share was " + shieldParry + ", expected " + expectedShieldParry);
		helper.succeed();
	}

	@GameTest(padding = PADDING)
	public void primaryAndSecondaryHealthChangesFollowShippedConstants(final GameTestHelper helper) {
		ItemStack sword = refined(Items.DIAMOND_SWORD, Refine.ASCENDED_LEVEL);
		double swordFactor = RefineTier.factor(sword);
		ServerPlayer wielder = holder(helper, sword);
		RefineRolls.force(wielder, false);

		Mob primary = target(helper, 3, 3);
		Mob secondary = target(helper, 5, 3);
		float primaryBefore = primary.getHealth();
		float secondaryBefore = secondary.getHealth();
		primary.hurtServer(helper.getLevel(), helper.getLevel().damageSources().playerAttack(wielder), HIT);
		float primaryLoss = primaryBefore - primary.getHealth();
		float secondaryLoss = secondaryBefore - secondary.getHealth();
		float expectedSecondary = primaryLoss * (float) (RefineEffects.SHOCKWAVE_SHARE * swordFactor);

		Mob wearer = target(helper, 3, 6);
		ItemStack plate = refined(Items.DIAMOND_CHESTPLATE, Refine.RENDING_LEVEL);
		double plateFactor = RefineTier.factor(plate);
		wearer.setItemSlot(EquipmentSlot.CHEST, plate);
		Mob attacker = target(helper, 5, 6);
		float wearerBefore = wearer.getHealth();
		float attackerBefore = attacker.getHealth();
		wearer.hurtServer(helper.getLevel(), helper.getLevel().damageSources().mobAttack(attacker), HIT);
		float wearerLoss = wearerBefore - wearer.getHealth();
		float attackerLoss = attackerBefore - attacker.getHealth();
		float expectedReflected = HIT * (float) (RefineEffects.THORN_SHARE * plateFactor);

		LOG.info("[BEHAVIOR] test=primaryAndSecondaryHealthChangesFollowShippedConstants RESULT primaryLoss={} secondaryLoss={} expectedSecondary={} wearerLoss={} attackerLoss={} expectedReflected={}",
			primaryLoss, secondaryLoss, expectedSecondary, wearerLoss, attackerLoss, expectedReflected);
		helper.assertTrue(Math.abs(primaryLoss - HIT) < HEALTH_TOLERANCE, "primary target lost " + primaryLoss + " instead of " + HIT);
		helper.assertTrue(Math.abs(secondaryLoss - expectedSecondary) < HEALTH_TOLERANCE, "secondary shockwave target lost " + secondaryLoss + ", expected " + expectedSecondary);
		helper.assertTrue(wearerLoss > 0.0F, "wearer took no primary damage");
		helper.assertTrue(Math.abs(attackerLoss - expectedReflected) < HEALTH_TOLERANCE, "thorned attacker lost " + attackerLoss + ", expected " + expectedReflected);
		helper.succeed();
	}

	@GameTest(padding = PADDING)
	public void healthScaleMatchesSiblingConfigurationAndBoundaryFixtures(final GameTestHelper helper) {
		boolean rpgLoaded = FabricLoader.getInstance().isModLoaded("mod-stella-rpg");
		double liveFactor = HealthScale.factor();
		ServerPlayer wearer = auraWearer(helper, "armor/blaze_armor", 1, 300.0);
		double liveVanillaMax = HealthScale.vanillaMaxHealth(wearer);

		if (!rpgLoaded) {
			helper.assertTrue(Math.abs(liveFactor - 1.0) < TOLERANCE, "without mod-stella-rpg, HealthScale.factor() was " + liveFactor);
			helper.assertTrue(Math.abs(liveVanillaMax - wearer.getMaxHealth()) < HEALTH_TOLERANCE,
				"without mod-stella-rpg, vanillaMaxHealth was " + liveVanillaMax + " vs " + wearer.getMaxHealth());
		} else {
			helper.assertTrue(Double.isFinite(liveFactor) && liveFactor > 0.0, "with mod-stella-rpg, HealthScale.factor() was " + liveFactor);
			helper.assertTrue(Math.abs(liveVanillaMax - wearer.getMaxHealth() / liveFactor) < HEALTH_TOLERANCE,
				"with mod-stella-rpg, vanillaMaxHealth was " + liveVanillaMax);
		}

		Object previous = FabricLoader.getInstance().getObjectShare().get(HealthScale.OBJECT_SHARE_KEY);
		try {
			for (double scale : new double[] {0.5, 5.0, 15.0}) {
				FabricLoader.getInstance().getObjectShare().put(HealthScale.OBJECT_SHARE_KEY, scale);
				Mob foe = target(helper, 3, 3);
				float before = foe.getHealth();
				Auras.pulse(wearer);
				float pulseLoss = before - foe.getHealth();
				float expectedPulse = (float) (Auras.BLAZE_SHARE * wearer.getMaxHealth() / scale);
				helper.assertTrue(Math.abs(pulseLoss - expectedPulse) < HEALTH_TOLERANCE,
					"at scale " + scale + ", blaze pulse dealt " + pulseLoss + ", expected " + expectedPulse);
			}

			for (Object invalid : List.of(0.0, -2.5, Double.NaN, Double.POSITIVE_INFINITY, "invalid")) {
				FabricLoader.getInstance().getObjectShare().put(HealthScale.OBJECT_SHARE_KEY, invalid);
				helper.assertTrue(HealthScale.factor() == 1.0, "invalid scale " + invalid + " produced " + HealthScale.factor());
			}
			FabricLoader.getInstance().getObjectShare().remove(HealthScale.OBJECT_SHARE_KEY);
			helper.assertTrue(HealthScale.factor() == 1.0, "removed scale produced " + HealthScale.factor());
		} finally {
			if (previous == null) {
				FabricLoader.getInstance().getObjectShare().remove(HealthScale.OBJECT_SHARE_KEY);
			} else {
				FabricLoader.getInstance().getObjectShare().put(HealthScale.OBJECT_SHARE_KEY, previous);
			}
		}

		LOG.info("[BEHAVIOR] test=healthScaleMatchesSiblingConfigurationAndBoundaryFixtures RESULT rpgLoaded={} liveFactor={}", rpgLoaded, liveFactor);
		helper.succeed();
	}

	private static ItemStack refined(final Item item, final int level) {
		ItemStack stack = new ItemStack(item);
		Refine.setLevel(stack, level);
		return stack;
	}

	private static ServerPlayer holder(final GameTestHelper helper, final ItemStack held) {
		ServerPlayer player = helper.makeMockServerPlayerInLevel();
		Vec3 at = helper.absoluteVec(new Vec3(1.5, 2.0, 1.5));
		player.setPos(at.x, at.y, at.z);
		player.setItemInHand(InteractionHand.MAIN_HAND, held);
		return player;
	}

	private static ServerPlayer auraWearer(final GameTestHelper helper, final String path, final int rank, final double maxHealth) {
		ServerPlayer player = helper.makeMockServerPlayerInLevel();
		Vec3 at = helper.absoluteVec(new Vec3(1.5, 2.0, 3.5));
		player.setPos(at.x, at.y, at.z);
		player.getAttribute(Attributes.MAX_HEALTH).setBaseValue(maxHealth);
		player.setHealth((float) maxHealth);
		Holder<Enchantment> holder = helper.getLevel().registryAccess().lookupOrThrow(Registries.ENCHANTMENT)
			.getOrThrow(ResourceKey.create(Registries.ENCHANTMENT, Identifier.fromNamespaceAndPath(StellaEquips.MOD_ID, path)));
		ItemStack chest = new ItemStack(Items.IRON_CHESTPLATE);
		chest.enchant(holder, rank);
		player.setItemSlot(EquipmentSlot.CHEST, chest);
		return player;
	}

	private static Mob target(final GameTestHelper helper, final int x, final int z) {
		Mob spider = helper.spawnMob(EntityTypes.SPIDER, x, 2, z).withNoFreeWill().spawn();
		spider.setPersistenceRequired();
		spider.getAttribute(Attributes.ARMOR).setBaseValue(0.0);
		spider.getAttribute(Attributes.MAX_HEALTH).setBaseValue(TARGET_HEALTH);
		spider.setHealth((float) TARGET_HEALTH);
		spider.damageCooldownTime = 0;
		return spider;
	}
}
