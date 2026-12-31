package dev.zeorez.historicalnations.agriculture;

import com.mojang.logging.LogUtils;
import dev.zeorez.historicalnations.core.WorldRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.AbstractFurnaceBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.FarmBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraftforge.common.Tags;
import net.minecraftforge.fml.ModList;
import org.slf4j.Logger;

import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Isolated reflection bridge to Historical Nations Seasons ({@code modid = "hns"}).
 *
 * Guarantees:
 * - Zero compile-time dependency on HNS; 100% safe when HNS is absent.
 * - Never creates a second seasonal calendar.
 * - Reads real {@code dev.zeorez.hns.HNS.at}, {@code HNS.active}, {@code Farms.crop},
 *   {@code Farms.score}, and {@code Farms.stress} directly when HNS is loaded.
 */
public final class HnsClimateBridge {
    private static final Logger LOG = LogUtils.getLogger();
    private static final TagKey<Block> SERENE_GREENHOUSE_GLASS = TagKey.create(
            net.minecraft.core.registries.Registries.BLOCK,
            ResourceLocation.fromNamespaceAndPath("sereneseasons", "greenhouse_glass")
    );

    private static volatile boolean initialized = false;
    private static volatile boolean available = false;

    // Exact HNS reflection targets verified against dev.zeorez.hns.{HNS, Climate, Farms}
    private static Method mHnsActive;       // HNS.active(ServerLevel, BlockPos) -> boolean
    private static Method mHnsAt;           // HNS.at(ServerLevel, BlockPos) -> Climate.Snapshot
    private static Method mFarmsCrop;       // Farms.crop(Block) -> Climate.Crop
    private static Method mFarmsScore;      // Farms.score(ServerLevel, BlockPos, Climate.Crop, boolean) -> double
    private static Method mFarmsStress;     // Farms.stress(Entity) -> double

    // Climate.Snapshot record accessors
    private static Method sDate, sSite, sRegion, sSeason, sPhase, sWeather, sTemp, sMoisture, sFrost, sDrought;
    // Climate.Site record accessors
    private static Method siteLat, siteLon;

    private HnsClimateBridge() {}

    public record ShelterStatus(boolean greenhouseProtected, boolean heated) {}

    public record ClimateSnapshot(
            boolean hnsLoaded,
            String dateLabel,
            double latitude,
            double longitude,
            String regionName,
            String seasonName,
            String phaseName,
            String weatherName,
            double temperatureC,
            double soilMoisture,
            boolean frost,
            boolean drought,
            boolean greenhouseProtected,
            boolean heatedGreenhouse,
            boolean irrigated,
            double cropSuitability,
            boolean forbidsOutdoorGrowth,
            double livestockStress,
            Map<String, Double> cropSuitabilities
    ) {
        public static ClimateSnapshot fallback(String dateLabel, ShelterStatus shelter, boolean irrigated) {
            Map<String, Double> suits = new LinkedHashMap<>();
            suits.put("minecraft:wheat", 1.0);
            suits.put("minecraft:carrots", 1.0);
            suits.put("minecraft:potatoes", 1.0);
            suits.put("minecraft:beetroots", 1.0);
            suits.put("minecraft:sugar_cane", 1.0);
            suits.put("minecraft:melon_stem", 1.0);
            suits.put("minecraft:pumpkin_stem", 1.0);
            suits.put("minecraft:cocoa", 1.0);
            return new ClimateSnapshot(
                    false, dateLabel == null ? "" : dateLabel,
                    0.0, 0.0, "TEMPERATE", "NORMAL", "MIDDLE", "CLEAR",
                    18.0, irrigated ? 0.85 : 0.45,
                    false, false,
                    shelter != null && shelter.greenhouseProtected(),
                    shelter != null && shelter.heated(),
                    irrigated,
                    1.0, false, 0.0, suits
            );
        }
    }

    private static void ensureInit() {
        if (initialized) return;
        synchronized (HnsClimateBridge.class) {
            if (initialized) return;
            try {
                boolean loaded = ModList.get() != null && ModList.get().isLoaded("hns");
                if (loaded) {
                    Class<?> cHns = Class.forName("dev.zeorez.hns.HNS");
                    Class<?> cFarms = Class.forName("dev.zeorez.hns.Farms");
                    Class<?> cCrop = Class.forName("dev.zeorez.hns.Climate$Crop");
                    Class<?> cSnap = Class.forName("dev.zeorez.hns.Climate$Snapshot");
                    Class<?> cSite = Class.forName("dev.zeorez.hns.Climate$Site");

                    mHnsActive = cHns.getMethod("active", net.minecraft.world.level.Level.class, BlockPos.class);
                    mHnsAt = cHns.getMethod("at", net.minecraft.world.level.Level.class, BlockPos.class);
                    mFarmsCrop = cFarms.getMethod("crop", Block.class);
                    mFarmsScore = cFarms.getMethod("score", ServerLevel.class, BlockPos.class, cCrop, boolean.class);
                    mFarmsStress = cFarms.getMethod("stress", Entity.class);

                    sDate = cSnap.getMethod("date");
                    sSite = cSnap.getMethod("site");
                    sRegion = cSnap.getMethod("region");
                    sSeason = cSnap.getMethod("season");
                    sPhase = cSnap.getMethod("phase");
                    sWeather = cSnap.getMethod("weather");
                    sTemp = cSnap.getMethod("temperature");
                    sMoisture = cSnap.getMethod("moisture");
                    sFrost = cSnap.getMethod("frost");
                    sDrought = cSnap.getMethod("drought");

                    siteLat = cSite.getMethod("lat");
                    siteLon = cSite.getMethod("lon");

                    available = true;
                    LOG.info("[HNC-Agriculture] Connected cleanly to Historical Nations Seasons (HNS) API.");
                }
            } catch (Throwable ex) {
                available = false;
                LOG.warn("[HNC-Agriculture] HNS bridge unavailable ({}); using vanilla climate fallback.", ex.toString());
            } finally {
                initialized = true;
            }
        }
    }

    public static boolean isHnsLoaded() {
        ensureInit();
        return available;
    }

    public static boolean isHnsActiveAt(ServerLevel level, BlockPos pos) {
        if (level == null || pos == null) return false;
        ensureInit();
        if (!available || mHnsActive == null) return false;
        try {
            Object res = mHnsActive.invoke(null, level, pos);
            return Boolean.TRUE.equals(res);
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** Evaluates crop suitability [0..1] via HNS Farms.score(level, pos, crop, planting). Returns 1.0 when HNS absent or crop untracked. */
    public static double cropSuitability(ServerLevel level, BlockPos pos, Block cropBlock, boolean planting) {
        if (level == null || pos == null) return 1.0;
        ensureInit();
        if (!available || mFarmsCrop == null || mFarmsScore == null) return 1.0;
        try {
            Block query = cropBlock != null ? cropBlock : Blocks.WHEAT;
            Object cropObj = mFarmsCrop.invoke(null, query);
            if (cropObj == null) return 1.0;
            Object res = mFarmsScore.invoke(null, level, pos, cropObj, planting);
            if (res instanceof Number num) {
                double v = num.doubleValue();
                return Double.isFinite(v) ? Math.max(0.0, Math.min(1.5, v)) : 1.0;
            }
        } catch (Throwable ignored) {}
        return 1.0;
    }

    public static double cropSuitability(ServerLevel level, BlockPos pos, Block cropBlock) {
        return cropSuitability(level, pos, cropBlock, false);
    }

    /** Checks whether planting {@code cropBlock} is permitted under HNS climate/greenhouse conditions. */
    public static boolean canPlantCrop(ServerLevel level, BlockPos pos, Block cropBlock) {
        if (level == null || pos == null || cropBlock == null) return true;
        if (!AgricultureConfig.respectHnsClimate()) return true;
        if (!isHnsActiveAt(level, pos)) return true;
        return cropSuitability(level, pos, cropBlock, true) > 0.001;
    }

    /** Evaluates HNS livestock stress [0..0.45] for an animal entity. */
    public static double livestockStress(Entity entity) {
        if (entity == null) return 0.0;
        ensureInit();
        if (!available || mFarmsStress == null) return 0.0;
        try {
            Object res = mFarmsStress.invoke(null, entity);
            if (res instanceof Number num) {
                double v = num.doubleValue();
                return Double.isFinite(v) ? Math.max(0.0, Math.min(1.0, v)) : 0.0;
            }
        } catch (Throwable ignored) {}
        return 0.0;
    }

    /** Evaluates physical greenhouse shelter & heat matching HNS Farms.shelter without force-loading chunks. */
    public static ShelterStatus inspectShelter(ServerLevel level, BlockPos pos) {
        if (level == null || pos == null || !level.hasChunkAt(pos)) {
            return new ShelterStatus(false, false);
        }
        boolean roof = false;
        boolean heat = false;
        if (!level.canSeeSky(pos) || level.getHeight(Heightmap.Types.WORLD_SURFACE, pos.getX(), pos.getZ()) > pos.getY() + 1) {
            for (int y = 1; y <= 10; y++) {
                BlockPos q = pos.above(y);
                if (q.getY() >= level.getMaxBuildHeight()) break;
                BlockState b = level.getBlockState(q);
                if (b.is(SERENE_GREENHOUSE_GLASS) || b.is(Tags.Blocks.GLASS) || b.is(Tags.Blocks.GLASS_PANES) || b.isSolidRender(level, q)) {
                    roof = true;
                    break;
                }
            }
            if (roof) {
                int walls = 0;
                for (Direction d : Direction.Plane.HORIZONTAL) {
                    for (int i = 1; i <= 6; i++) {
                        BlockPos q = pos.relative(d, i);
                        if (!level.hasChunkAt(q)) break;
                        BlockState b = level.getBlockState(q);
                        if (b.is(SERENE_GREENHOUSE_GLASS) || b.is(Tags.Blocks.GLASS) || b.is(Tags.Blocks.GLASS_PANES) || b.isSolidRender(level, q)) {
                            walls++;
                            break;
                        }
                    }
                }
                roof = walls >= 3;
                if (roof) {
                    for (BlockPos q : BlockPos.betweenClosed(pos.offset(-3, -1, -3), pos.offset(3, 1, 3))) {
                        if (!level.hasChunkAt(q)) continue;
                        BlockState b = level.getBlockState(q);
                        if (b.is(Blocks.MAGMA_BLOCK)
                                || (b.hasProperty(AbstractFurnaceBlock.LIT) && b.getValue(AbstractFurnaceBlock.LIT)
                                && (b.getBlock() instanceof AbstractFurnaceBlock || b.getBlock() instanceof CampfireBlock))) {
                            heat = true;
                            break;
                        }
                    }
                }
            }
        }
        return new ShelterStatus(roof, heat);
    }

    /** Checks whether pos has hydrated farmland or water source within 4 blocks without chunk loading. */
    public static boolean isIrrigated(ServerLevel level, BlockPos pos) {
        if (level == null || pos == null || !level.hasChunkAt(pos)) return false;
        BlockState here = level.getBlockState(pos);
        if (here.getBlock() instanceof FarmBlock && here.getValue(FarmBlock.MOISTURE) > 0) return true;
        BlockState below = level.getBlockState(pos.below());
        if (below.getBlock() instanceof FarmBlock && below.getValue(FarmBlock.MOISTURE) > 0) return true;
        for (int dx = -4; dx <= 4; dx += 2) {
            for (int dz = -4; dz <= 4; dz += 2) {
                BlockPos check = pos.offset(dx, -1, dz);
                if (level.hasChunkAt(check) && level.getFluidState(check).is(FluidTags.WATER)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Full climate snapshot for Farm Overview / Climate Conditions GUI & modifier resolution. */
    public static ClimateSnapshot evaluate(ServerLevel level, BlockPos pos, Block focusCrop) {
        String fallbackDate = "";
        if (level != null) {
            MinecraftServer server = level.getServer();
            try {
                fallbackDate = dev.zeorez.historicalnations.chronicle.HistoricalCalendar.formatIsoDate(
                        WorldRegistry.get(server).chronicle.calendar().currentEpochSeconds());
            } catch (Throwable ignored) {}
        }
        ShelterStatus shelter = inspectShelter(level, pos);
        boolean irr = isIrrigated(level, pos);
        if (level == null || pos == null || !isHnsActiveAt(level, pos)) {
            return ClimateSnapshot.fallback(fallbackDate, shelter, irr);
        }
        try {
            Object snap = mHnsAt.invoke(null, level, pos);
            Object site = sSite.invoke(snap);
            String dateLabel = String.valueOf(sDate.invoke(snap));
            double lat = ((Number) siteLat.invoke(site)).doubleValue();
            double lon = ((Number) siteLon.invoke(site)).doubleValue();
            double temp = ((Number) sTemp.invoke(snap)).doubleValue();
            double moist = ((Number) sMoisture.invoke(snap)).doubleValue();
            boolean frost = Boolean.TRUE.equals(sFrost.invoke(snap));
            boolean drought = Boolean.TRUE.equals(sDrought.invoke(snap));
            String region = String.valueOf(sRegion.invoke(snap));
            String season = String.valueOf(sSeason.invoke(snap));
            String phase = String.valueOf(sPhase.invoke(snap));
            String weather = String.valueOf(sWeather.invoke(snap));

            Block query = focusCrop != null ? focusCrop : Blocks.WHEAT;
            double mainSuit = cropSuitability(level, pos, query, false);
            boolean forbids = AgricultureConfig.respectHnsClimate() && mainSuit <= 0.001;
            double stress = (drought || temp < 0.0 || temp > 32.0) ? 0.20 : 0.0;

            Map<String, Double> suits = new LinkedHashMap<>();
            suits.put("minecraft:wheat", cropSuitability(level, pos, Blocks.WHEAT, false));
            suits.put("minecraft:carrots", cropSuitability(level, pos, Blocks.CARROTS, false));
            suits.put("minecraft:potatoes", cropSuitability(level, pos, Blocks.POTATOES, false));
            suits.put("minecraft:beetroots", cropSuitability(level, pos, Blocks.BEETROOTS, false));
            suits.put("minecraft:sugar_cane", cropSuitability(level, pos, Blocks.SUGAR_CANE, false));
            suits.put("minecraft:melon_stem", cropSuitability(level, pos, Blocks.MELON_STEM, false));
            suits.put("minecraft:pumpkin_stem", cropSuitability(level, pos, Blocks.PUMPKIN_STEM, false));
            suits.put("minecraft:cocoa", cropSuitability(level, pos, Blocks.COCOA, false));

            return new ClimateSnapshot(
                    true, dateLabel, lat, lon, region, season, phase, weather,
                    temp, moist, frost, drought,
                    shelter.greenhouseProtected(), shelter.heated(), irr,
                    mainSuit, forbids, stress, suits
            );
        } catch (Throwable ex) {
            return ClimateSnapshot.fallback(fallbackDate, shelter, irr);
        }
    }
}
