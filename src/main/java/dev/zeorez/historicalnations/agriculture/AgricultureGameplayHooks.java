package dev.zeorez.historicalnations.agriculture;

import dev.zeorez.historicalnations.agriculture.AgricultureModifierEngine.NationalFarmProfile;
import dev.zeorez.historicalnations.agriculture.FarmModels.FarmEnterprise;
import dev.zeorez.historicalnations.agriculture.FarmModels.HarvestSource;
import dev.zeorez.historicalnations.core.WorldRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.Chicken;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.entity.animal.Sheep;
import net.minecraft.world.entity.animal.goat.Goat;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ShearsItem;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.Tags;
import net.minecraftforge.event.entity.living.BabyEntitySpawnEvent;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.*;

/**
 * Authoritative server-side gameplay hooks for Crops, Harvest Yield, and Livestock.
 *
 * Anti-exploit & fairness guarantees:
 * 1. Ideological & enterprise bonuses apply STRICTLY inside eligible FARM plots and 3D FARM quarters.
 * 2. Never overrides HNS absolute climate restrictions (frost / dormancy -> 0 growth).
 * 3. Never double-applies HNS climate multiplier (CropGrowEvent.Post fires ONLY after HNS Pre succeeded).
 * 4. Single authoritative harvest yield path (CropHarvestYieldMixin -> applyAuthoritativeHarvestYield)
 *    with per-tick position deduplication, Silk Touch rejection, maturity checks, seed exclusion,
 *    and player-placed block tracking (prevents melon/pumpkin/sugar cane place-and-break duplication).
 * 5. Livestock breeding cooldown is scaled ONCE post-breed (never reset by walking across parcel borders);
 *    milk & wool bonuses enforce strict per-animal cooldowns and consume real buckets where required.
 */
public final class AgricultureGameplayHooks {
    private AgricultureGameplayHooks() {}

    private static final ThreadLocal<HarvestSource> ACTIVE_HARVEST_SOURCE = ThreadLocal.withInitial(() -> HarvestSource.PLAYER);
    private static final ThreadLocal<Boolean> ADVANCING_EXTRA_GROWTH = ThreadLocal.withInitial(() -> Boolean.FALSE);

    // Bounded tracker of player-placed blocks that drop themselves/produce without growth stages (prevents dupe!)
    private static final Map<String, Long> PLAYER_PLACED_PRODUCE = new LinkedHashMap<>(512, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Long> eldest) {
            return size() > 8192;
        }
    };

    // Bounded per-tick harvest deduplication set: "dim|posLong|gameTime" -> true
    private static final Map<String, Boolean> HARVEST_TICK_DEDUP = new LinkedHashMap<>(256, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Boolean> eldest) {
            return size() > 2048;
        }
    };

    public static HarvestSource currentHarvestSource() {
        HarvestSource src = ACTIVE_HARVEST_SOURCE.get();
        return src == null ? HarvestSource.PLAYER : src;
    }

    public static HarvestSource pushHarvestSource(HarvestSource next) {
        HarvestSource prev = ACTIVE_HARVEST_SOURCE.get();
        ACTIVE_HARVEST_SOURCE.set(next == null ? HarvestSource.PLAYER : next);
        return prev;
    }

    public static void popHarvestSource(HarvestSource prev) {
        if (prev == null) ACTIVE_HARVEST_SOURCE.remove();
        else ACTIVE_HARVEST_SOURCE.set(prev);
    }

    public static void clearRuntimeCaches() {
        synchronized (PLAYER_PLACED_PRODUCE) {
            PLAYER_PLACED_PRODUCE.clear();
        }
        synchronized (HARVEST_TICK_DEDUP) {
            HARVEST_TICK_DEDUP.clear();
        }
    }

    private static String blockKey(ResourceLocation dim, BlockPos pos) {
        return dim + "|" + pos.asLong();
    }

    // ==================== ANTI-DUPE PLACED PRODUCE TRACKING ====================

    @SubscribeEvent(priority = EventPriority.MONITOR)
    public static void onBlockPlaced(BlockEvent.EntityPlaceEvent event) {
        if (event.isCanceled()) return;
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        Block b = event.getPlacedBlock().getBlock();
        if (b == Blocks.MELON || b == Blocks.PUMPKIN || b == Blocks.SUGAR_CANE || b == Blocks.CACTUS) {
            synchronized (PLAYER_PLACED_PRODUCE) {
                PLAYER_PLACED_PRODUCE.put(blockKey(level.dimension().location(), event.getPos()), level.getGameTime());
            }
        }
    }

    public static boolean wasPlayerPlacedProduce(ResourceLocation dim, BlockPos pos) {
        synchronized (PLAYER_PLACED_PRODUCE) {
            return PLAYER_PLACED_PRODUCE.containsKey(blockKey(dim, pos));
        }
    }

    private static void consumePlayerPlacedMarker(ResourceLocation dim, BlockPos pos) {
        synchronized (PLAYER_PLACED_PRODUCE) {
            PLAYER_PLACED_PRODUCE.remove(blockKey(dim, pos));
        }
    }

    // ==================== CROP GROWTH HOOKS (HNS-COMPATIBLE, ZERO DOUBLE-CLIMATE) ====================

    /**
     * Runs at LOW priority (after HNS's NORMAL CropGrowEvent.Pre):
     * - Never overrides a DENY from HNS or another mod.
     * - Enforces HNS absolute zero-suitability climate restriction if HNS is loaded.
     * - Applies negative non-climate agricultural modifiers if any (< 1.0) without touching wilderness.
     */
    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onCropGrowPre(BlockEvent.CropGrowEvent.Pre event) {
        if (event.getResult() == Event.Result.DENY) return;
        if (Boolean.TRUE.equals(ADVANCING_EXTRA_GROWTH.get())) return;
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        if (!AgricultureConfig.enabled()) return;

        BlockPos pos = event.getPos();
        BlockState state = event.getState();
        Block block = state.getBlock();

        // Enforce absolute HNS climate restriction (ideology/infra can NEVER override zero outdoor growth)
        if (AgricultureConfig.respectHnsClimate() && HnsClimateBridge.isHnsActiveAt(level, pos)) {
            double suit = HnsClimateBridge.cropSuitability(level, pos, block, false);
            if (suit <= 0.001) {
                event.setResult(Event.Result.DENY);
                return;
            }
        }

        NationalFarmProfile profile = AgricultureModifierEngine.resolveParcelProfile(
                level.getServer(), level.dimension().location(), pos);
        if (!profile.eligible()) return;

        double mult = profile.nonClimateGrowthMultiplier();
        if (mult < 1.0) {
            double denyChance = Math.max(0.0, Math.min(0.85, 1.0 - mult));
            if (level.random.nextDouble() < denyChance) {
                event.setResult(Event.Result.DENY);
            }
        }
    }

    /**
     * Runs ONLY after a crop growth step genuinely succeeded (meaning vanilla random tick AND HNS climate check passed!).
     * Advances extra growth stages proportionally to {@code nonClimateGrowthMultiplier - 1.0}, producing the exact
     * deterministic expected rate: {@code Base * Climate(HNS) * National * Infrastructure}, with ZERO double climate
     * multiplication and ZERO global randomTickSpeed inflation.
     */
    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onCropGrowPost(BlockEvent.CropGrowEvent.Post event) {
        if (Boolean.TRUE.equals(ADVANCING_EXTRA_GROWTH.get())) return;
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        if (!AgricultureConfig.enabled()) return;

        BlockPos pos = event.getPos();
        BlockState current = level.getBlockState(pos);
        Block block = current.getBlock();

        // Verify climate still allows growth (never bypasses frost/dormancy)
        if (AgricultureConfig.respectHnsClimate() && HnsClimateBridge.isHnsActiveAt(level, pos)) {
            if (HnsClimateBridge.cropSuitability(level, pos, block, false) <= 0.001) {
                return;
            }
        }

        NationalFarmProfile profile = AgricultureModifierEngine.resolveParcelProfile(
                level.getServer(), level.dimension().location(), pos);
        if (!profile.eligible()) return;

        double extra = profile.nonClimateGrowthMultiplier() - 1.0;
        if (extra <= 1e-4) return;

        int whole = (int) Math.floor(extra);
        double frac = extra - whole;
        int extraSteps = whole + (level.random.nextDouble() < frac ? 1 : 0);
        if (extraSteps <= 0) return;

        ADVANCING_EXTRA_GROWTH.set(Boolean.TRUE);
        try {
            advanceCropStages(level, pos, current, Math.min(3, extraSteps));
        } finally {
            ADVANCING_EXTRA_GROWTH.set(Boolean.FALSE);
        }
    }

    private static void advanceCropStages(ServerLevel level, BlockPos pos, BlockState state, int steps) {
        Block block = state.getBlock();
        if (block instanceof CropBlock crop) {
            int age = crop.getAge(state);
            int max = crop.getMaxAge();
            if (age < max) {
                int next = Math.min(max, age + steps);
                level.setBlock(pos, crop.getStateForAge(next), 2);
            }
            return;
        }
        if (block instanceof CocoaBlock) {
            int age = state.getValue(CocoaBlock.AGE);
            if (age < 2) {
                level.setBlock(pos, state.setValue(CocoaBlock.AGE, Math.min(2, age + steps)), 2);
            }
            return;
        }
        if (block instanceof NetherWartBlock) {
            int age = state.getValue(NetherWartBlock.AGE);
            if (age < 3) {
                level.setBlock(pos, state.setValue(NetherWartBlock.AGE, Math.min(3, age + steps)), 2);
            }
            return;
        }
        if (block instanceof SweetBerryBushBlock) {
            int age = state.getValue(SweetBerryBushBlock.AGE);
            if (age < 3) {
                level.setBlock(pos, state.setValue(SweetBerryBushBlock.AGE, Math.min(3, age + steps)), 2);
            }
            return;
        }
        if (block instanceof StemBlock) {
            int age = state.getValue(StemBlock.AGE);
            if (age < 7) {
                level.setBlock(pos, state.setValue(StemBlock.AGE, Math.min(7, age + steps)), 2);
            }
            return;
        }
        if (block instanceof SugarCaneBlock) {
            // Check height of cane column (max 3 blocks tall, vanilla limit)
            int height = 1;
            BlockPos below = pos.below();
            while (height < 3 && level.getBlockState(below).is(Blocks.SUGAR_CANE)) {
                height++;
                below = below.below();
            }
            if (height < 3 && level.isEmptyBlock(pos.above())) {
                level.setBlockAndUpdate(pos.above(), Blocks.SUGAR_CANE.defaultBlockState());
                // Natural cane growth — make sure it is NOT marked as player-placed
                consumePlayerPlacedMarker(level.dimension().location(), pos.above());
            }
        }
    }

    // ==================== SINGLE AUTHORITATIVE HARVEST YIELD ENGINE ====================

    /**
     * Called exclusively by {@link dev.zeorez.historicalnations.mixin.CropHarvestYieldMixin} at
     * {@code BlockBehaviour.getDrops RETURN} (priority 1100, AFTER HNS YieldMixin).
     *
     * Every harvesting pathway (Player, NPC Villager Worker, Create Harvester, HNA/MTS Implement)
     * routes through {@code getDrops}, ensuring ONE authoritative yield application and ZERO double-stacking!
     */
    public static List<ItemStack> applyAuthoritativeHarvestYield(
            BlockState state,
            LootParams.Builder params,
            List<ItemStack> drops
    ) {
        if (drops == null || drops.isEmpty() || !AgricultureConfig.enabled()) return drops;
        ServerLevel level = params.getLevel();
        if (level == null || !level.getServer().isSameThread()) return drops;
        Vec3 origin = params.getOptionalParameter(LootContextParams.ORIGIN);
        if (origin == null) return drops;

        BlockPos pos = BlockPos.containing(origin);
        ResourceLocation dim = level.dimension().location();
        Block block = state.getBlock();

        // 1. Strict crop eligibility & maturity check (blocks immature crops and player-placed melons/pumpkins/cane)
        boolean eligibleCrop = isEligibleMatureHarvestBlock(dim, pos, state);
        if (block == Blocks.MELON || block == Blocks.PUMPKIN || block == Blocks.SUGAR_CANE) {
            // Clear placed marker once broken so future natural growth at same coordinates works normally
            consumePlayerPlacedMarker(dim, pos);
        }
        if (!eligibleCrop) return drops;

        // 2. Reject Silk Touch harvesting (prevents melon/pumpkin/crop silk-touch duplication!)
        ItemStack tool = params.getOptionalParameter(LootContextParams.TOOL);
        if (tool != null && !tool.isEmpty()
                && EnchantmentHelper.getItemEnchantmentLevel(Enchantments.SILK_TOUCH, tool) > 0) {
            return drops;
        }

        // 3. Per-tick position deduplication (guarantees at most ONE bonus calculation per block per tick!)
        String dedupKey = dim + "|" + pos.asLong() + "|" + level.getGameTime();
        synchronized (HARVEST_TICK_DEDUP) {
            if (HARVEST_TICK_DEDUP.putIfAbsent(dedupKey, Boolean.TRUE) != null) {
                return drops;
            }
        }

        // 4. Resolve authoritative parcel profile at EXACT crop position (quarter-first, plot-second!)
        NationalFarmProfile profile = AgricultureModifierEngine.resolveParcelProfile(level.getServer(), dim, pos);
        if (!profile.eligible()) return drops;

        WorldRegistry data = WorldRegistry.get(level.getServer());
        double yieldBonus = profile.finalHarvestYield();
        String scopePrefix = (profile.enterpriseId() != null ? profile.enterpriseId().toString()
                : (profile.parcelId() != null ? profile.parcelId().toString() : "farm")) + "|";

        List<ItemStack> result = new ArrayList<>(drops.size() + 2);
        int totalProduceRecorded = 0;
        int totalBonusAwarded = 0;
        String primaryItemId = null;

        for (ItemStack raw : drops) {
            if (raw.isEmpty()) continue;
            ItemStack copy = raw.copy();
            boolean isPureSeed = isSeedOnlyItem(copy);
            ResourceLocation itemKey = ForgeRegistries.ITEMS.getKey(copy.getItem());
            String itemId = itemKey == null ? "" : itemKey.toString();

            if (!isPureSeed) {
                if (primaryItemId == null && !itemId.isBlank()) primaryItemId = itemId;
                if (yieldBonus > 1e-4) {
                    double expectedExtra = copy.getCount() * yieldBonus;
                    int extra = data.agriculture.accumulateBonusDrops(scopePrefix + itemId, expectedExtra);
                    if (extra > 0) {
                        int maxAdd = Math.max(0, copy.getMaxStackSize() - copy.getCount());
                        int toAdd = Math.min(extra, maxAdd);
                        copy.grow(toAdd);
                        totalBonusAwarded += toAdd;
                        int overflow = extra - toAdd;
                        if (overflow > 0) {
                            result.add(copy.copyWithCount(overflow));
                            totalBonusAwarded += overflow;
                        }
                    }
                }
                totalProduceRecorded += copy.getCount();
            }
            result.add(copy);
        }

        // 5. Record REAL production telemetry on enterprise (never invents virtual production!)
        if (profile.enterpriseId() != null && totalProduceRecorded > 0) {
            FarmEnterprise ent = data.agriculture.enterprise(profile.enterpriseId());
            if (ent != null && ent.active) {
                long histDay = data.chronicle.calendar().currentEpochSeconds() / 86_400L;
                ent.recordCropHarvest(histDay, primaryItemId, totalProduceRecorded, totalBonusAwarded, currentHarvestSource());
                data.setDirty();
            }
        }
        return result;
    }

    /** True ONLY for mature agricultural crops or naturally grown melons/pumpkins/sugar cane. */
    public static boolean isEligibleMatureHarvestBlock(ResourceLocation dim, BlockPos pos, BlockState state) {
        Block block = state.getBlock();
        if (block instanceof CropBlock crop) {
            return crop.isMaxAge(state);
        }
        if (block instanceof CocoaBlock) {
            return state.getValue(CocoaBlock.AGE) >= 2;
        }
        if (block instanceof NetherWartBlock) {
            return state.getValue(NetherWartBlock.AGE) >= 3;
        }
        if (block instanceof SweetBerryBushBlock) {
            return state.getValue(SweetBerryBushBlock.AGE) >= 3;
        }
        if (block == Blocks.MELON || block == Blocks.PUMPKIN || block == Blocks.SUGAR_CANE) {
            return !wasPlayerPlacedProduce(dim, pos);
        }
        return false;
    }

    private static boolean isSeedOnlyItem(ItemStack stack) {
        if (stack.isEmpty()) return true;
        // Potatoes & Carrots are both edible crops AND planted items; never treat edible tubers/roots as pure seeds!
        if (stack.is(Items.CARROT) || stack.is(Items.POTATO) || stack.is(Items.BEETROOT)
                || stack.is(Items.WHEAT) || stack.is(Items.MELON_SLICE) || stack.is(Items.PUMPKIN)
                || stack.is(Items.SUGAR_CANE) || stack.is(Items.COCOA_BEANS) || stack.is(Items.SWEET_BERRIES)
                || stack.is(Items.NETHER_WART)) {
            return false;
        }
        return stack.is(Tags.Items.SEEDS);
    }

    // ==================== LIVESTOCK & ANIMAL HUSBANDRY HOOKS (SECTION 12) ====================

    /**
     * Runs at LOW priority (after HNS livestock stress cancellation):
     * Marks parents bred inside an eligible FARM parcel so their vanilla 6000-tick breeding cooldown
     * is reduced ONCE on the next livestock tick (prevents boundary-hopping cooldown reset exploits!).
     */
    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onAnimalBreed(BabyEntitySpawnEvent event) {
        if (event.isCanceled()) return;
        if (!AgricultureConfig.enabled()) return;
        if (!(event.getParentA() instanceof Animal parentA) || !(parentA.level() instanceof ServerLevel level)) return;

        NationalFarmProfile profA = AgricultureModifierEngine.resolveParcelProfile(
                level.getServer(), level.dimension().location(), parentA.blockPosition());
        if (!profA.eligible()) return;

        // Validate parentB is also in an eligible FARM parcel (prevents straddling border exploit)
        if (event.getParentB() instanceof Animal parentB) {
            NationalFarmProfile profB = AgricultureModifierEngine.resolveParcelProfile(
                    level.getServer(), level.dimension().location(), parentB.blockPosition());
            if (!profB.eligible()) return;
            markPostBreedCooldownScale(parentB, profB);
        }
        markPostBreedCooldownScale(parentA, profA);

        // Record real breeding offspring on enterprise
        if (profA.enterpriseId() != null) {
            WorldRegistry data = WorldRegistry.get(level.getServer());
            FarmEnterprise ent = data.agriculture.enterprise(profA.enterpriseId());
            if (ent != null && ent.active) {
                long histDay = data.chronicle.calendar().currentEpochSeconds() / 86_400L;
                ent.recordLivestockOutput(histDay, "offspring", 1);
                data.setDirty();
            }
        }
    }

    private static void markPostBreedCooldownScale(Animal parent, NationalFarmProfile prof) {
        double mult = prof.breedingCooldownMultiplier();
        if (mult < 0.999) {
            CompoundTag pd = parent.getPersistentData();
            pd.putDouble("HncBreedCdMult", mult);
            pd.putBoolean("HncBreedCdPending", true);
        }
    }

    /**
     * Sampled animal tick (every 40 ticks per animal — zero global world scanning!):
     * - Applies pending post-breed cooldown scaling ONCE (never resets cooldown on boundary crossing).
     * - Accelerates baby animal maturation and chicken egg timers cleanly inside eligible FARM parcels.
     */
    @SubscribeEvent
    public static void onAnimalTick(LivingEvent.LivingTickEvent event) {
        if (!(event.getEntity() instanceof Animal animal)) return;
        if (animal.level().isClientSide || !(animal.level() instanceof ServerLevel level)) return;
        if (!AgricultureConfig.enabled()) return;

        int interval = AgricultureConfig.livestockTickInterval();
        CompoundTag pd = animal.getPersistentData();

        // 1. One-shot post-breed cooldown scaling (runs right after vanilla sets age = 6000)
        if (pd.getBoolean("HncBreedCdPending")) {
            int age = animal.getAge();
            if (age > 0) {
                double mult = Math.max(0.50, Math.min(1.0, pd.getDouble("HncBreedCdMult")));
                int scaled = Math.max(600, (int) Math.round(age * mult));
                animal.setAge(scaled);
                pd.remove("HncBreedCdPending");
                pd.remove("HncBreedCdMult");
            } else if (animal.tickCount % 40 == 0) {
                // Clean stale flag if breed was aborted before setting cooldown
                pd.remove("HncBreedCdPending");
                pd.remove("HncBreedCdMult");
            }
        }

        if (animal.tickCount % interval != 0) return;

        NationalFarmProfile prof = AgricultureModifierEngine.resolveParcelProfile(
                level.getServer(), level.dimension().location(), animal.blockPosition());
        if (!prof.eligible()) return;

        double liveBonus = prof.finalLivestock();
        if (liveBonus <= 1e-4) return;

        // 2. Baby growth acceleration (negative age -> approaches 0 faster, bounded strictly <= 0)
        if (animal.isBaby()) {
            int age = animal.getAge();
            if (age < -20) {
                int boost = (int) Math.round(interval * liveBonus);
                if (boost > 0) {
                    animal.setAge(Math.min(-1, age + boost));
                }
            }
        }

        // 3. Chicken egg laying productivity (unified inside finalLivestock — NOT double-counted for Agrarianism!)
        if (animal instanceof Chicken hen && !hen.isBaby() && !hen.isChickenJockey()) {
            if (hen.eggTime > 60) {
                int boost = (int) Math.round(interval * liveBonus);
                if (boost > 0) {
                    hen.eggTime = Math.max(20, hen.eggTime - boost);
                }
            }
        }
    }

    /**
     * Bounded anti-spam Milk & Wool bonuses on eligible FARM parcels:
     * - Milk: requires a real extra empty bucket in player's inventory + 6000-tick per-cow cooldown.
     * - Wool: requires sheep readyForShearing + 2400-tick per-sheep cooldown + deterministic fractional accumulator.
     */
    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onAnimalInteract(PlayerInteractEvent.EntityInteract event) {
        if (event.isCanceled()) return;
        if (!(event.getLevel() instanceof ServerLevel level) || !(event.getEntity() instanceof ServerPlayer player)) return;
        if (!AgricultureConfig.enabled()) return;

        ItemStack held = event.getItemStack();
        if (held.isEmpty()) return;

        // A. Bounded Milk Productivity Bonus (Cow or Goat)
        if ((event.getTarget() instanceof Cow || event.getTarget() instanceof Goat) && held.is(Items.BUCKET)) {
            Animal animal = (Animal) event.getTarget();
            if (animal.isBaby()) return;
            NationalFarmProfile prof = AgricultureModifierEngine.resolveParcelProfile(
                    level.getServer(), level.dimension().location(), animal.blockPosition());
            if (!prof.eligible() || prof.finalLivestock() <= 1e-4) return;

            long now = level.getGameTime();
            CompoundTag pd = animal.getPersistentData();
            if (now < pd.getLong("HncMilkBonusUntil")) return;

            // Only grant bonus milk if player holds at least 2 empty buckets (1 for vanilla milk + 1 real bucket consumed for bonus!)
            int emptyBuckets = countItem(player, Items.BUCKET);
            if (emptyBuckets < 2) return;

            WorldRegistry data = WorldRegistry.get(level.getServer());
            String scope = (prof.enterpriseId() != null ? prof.enterpriseId().toString() : prof.parcelId().toString()) + "|milk";
            int bonus = data.agriculture.accumulateBonusDrops(scope, prof.finalLivestock());
            pd.putLong("HncMilkBonusUntil", now + AgricultureConfig.milkBonusCooldownTicks());
            if (bonus > 0 && consumeOneExtraBucket(player)) {
                ItemStack extraMilk = new ItemStack(Items.MILK_BUCKET);
                if (!player.getInventory().add(extraMilk)) {
                    player.drop(extraMilk, false);
                }
                recordLivestock(data, prof, "milk", 1);
            }
            return;
        }

        // B. Bounded Wool Shearing Productivity Bonus (Sheep)
        if (event.getTarget() instanceof Sheep sheep && held.getItem() instanceof ShearsItem) {
            if (sheep.isBaby() || !sheep.readyForShearing()) return;
            NationalFarmProfile prof = AgricultureModifierEngine.resolveParcelProfile(
                    level.getServer(), level.dimension().location(), sheep.blockPosition());
            if (!prof.eligible() || prof.finalLivestock() <= 1e-4) return;

            long now = level.getGameTime();
            CompoundTag pd = sheep.getPersistentData();
            if (now < pd.getLong("HncShearBonusUntil")) return;

            WorldRegistry data = WorldRegistry.get(level.getServer());
            String scope = (prof.enterpriseId() != null ? prof.enterpriseId().toString() : prof.parcelId().toString()) + "|wool";
            int bonus = data.agriculture.accumulateBonusDrops(scope, prof.finalLivestock());
            pd.putLong("HncShearBonusUntil", now + AgricultureConfig.shearBonusCooldownTicks());
            if (bonus > 0) {
                ItemStack wool = new ItemStack(woolForColor(sheep.getColor()), Math.min(2, bonus));
                ItemEntity drop = new ItemEntity(level, sheep.getX(), sheep.getY() + 0.5, sheep.getZ(), wool);
                level.addFreshEntity(drop);
                recordLivestock(data, prof, "wool", wool.getCount());
            }
        }
    }

    private static void recordLivestock(WorldRegistry data, NationalFarmProfile prof, String category, int count) {
        if (prof.enterpriseId() == null || count <= 0) return;
        FarmEnterprise ent = data.agriculture.enterprise(prof.enterpriseId());
        if (ent != null && ent.active) {
            long histDay = data.chronicle.calendar().currentEpochSeconds() / 86_400L;
            ent.recordLivestockOutput(histDay, category, count);
            data.setDirty();
        }
    }

    private static int countItem(ServerPlayer player, net.minecraft.world.item.Item item) {
        int total = 0;
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack s = player.getInventory().getItem(i);
            if (s.is(item)) total += s.getCount();
        }
        return total;
    }

    private static boolean consumeOneExtraBucket(ServerPlayer player) {
        // Consume 1 empty bucket from non-held slot first, else shrink a stack of >= 2 so vanilla's bucket remains intact
        int selected = player.getInventory().selected;
        for (int i = 0; i < player.getInventory().items.size(); i++) {
            if (i == selected) continue;
            ItemStack s = player.getInventory().items.get(i);
            if (s.is(Items.BUCKET) && !s.isEmpty()) {
                s.shrink(1);
                return true;
            }
        }
        ItemStack main = player.getInventory().items.get(selected);
        if (main.is(Items.BUCKET) && main.getCount() >= 2) {
            main.shrink(1);
            return true;
        }
        return false;
    }

    private static Block woolForColor(DyeColor color) {
        return switch (color == null ? DyeColor.WHITE : color) {
            case ORANGE -> Blocks.ORANGE_WOOL;
            case MAGENTA -> Blocks.MAGENTA_WOOL;
            case LIGHT_BLUE -> Blocks.LIGHT_BLUE_WOOL;
            case YELLOW -> Blocks.YELLOW_WOOL;
            case LIME -> Blocks.LIME_WOOL;
            case PINK -> Blocks.PINK_WOOL;
            case GRAY -> Blocks.GRAY_WOOL;
            case LIGHT_GRAY -> Blocks.LIGHT_GRAY_WOOL;
            case CYAN -> Blocks.CYAN_WOOL;
            case PURPLE -> Blocks.PURPLE_WOOL;
            case BLUE -> Blocks.BLUE_WOOL;
            case BROWN -> Blocks.BROWN_WOOL;
            case GREEN -> Blocks.GREEN_WOOL;
            case RED -> Blocks.RED_WOOL;
            case BLACK -> Blocks.BLACK_WOOL;
            default -> Blocks.WHITE_WOOL;
        };
    }
}
