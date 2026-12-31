package dev.zeorez.historicalnations.client;
import dev.zeorez.historicalnations.industry.IndustryMap;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.zeorez.historicalnations.TerritoryConfig;
import dev.zeorez.historicalnations.client.ClientMapState.BorderSegment;
import dev.zeorez.historicalnations.client.ClientMapState.FillRect;
import dev.zeorez.historicalnations.client.ClientMapState.NationBounds;
import dev.zeorez.historicalnations.client.ClientMapState.RegionMesh;
import dev.zeorez.historicalnations.client.ClientMapState.SearchHit;
import dev.zeorez.historicalnations.client.ClientTileCache.TileSlice;
import dev.zeorez.historicalnations.gui.PanelQuery.View;
import dev.zeorez.historicalnations.map.MapCalibration;
import dev.zeorez.historicalnations.map.MapModels.FocusKind;
import dev.zeorez.historicalnations.map.MapModels.NationSummary;
import dev.zeorez.historicalnations.map.MapModels.ServerMapSettings;
import dev.zeorez.historicalnations.map.MapModels.TownSummary;
import dev.zeorez.historicalnations.map.MapNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import dev.zeorez.historicalnations.geography.AtlasNetwork;
import dev.zeorez.historicalnations.geography.AtlasNetwork.Marker;
import org.joml.Matrix4f;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Full-screen interactive Political World Map (1930-1950 geopolitical strategic aesthetic).
 *
 * Implements the 6 ordered map layers:
 *   1. Terrain Layer (multi-LOD streamed Anvil tiles + strategic nautical chart graticule fallback)
 *   2. Political Layer (semi-transparent sovereign & independent territory fills)
 *   3. Nation Border Layer (thick sovereign borders, omitted between towns of the same nation)
 *   4. Town Border Layer (thin municipal boundaries + close-zoom 16x16 chunk grid)
 *   5. Settlement Label Layer (zoom-adaptive collision-culled Nation & Town labels + Capital stars)
 *   6. Player Location Layer (live compass marker)
 */
public final class PoliticalMapScreen extends Screen {
    // 1930s-1950s War Room Strategic Palette
    private static final int OCEAN_BG = 0xFF13222B;
    private static final int GRATICULE_MAJOR = 0x33496675;
    private static final int GRATICULE_MINOR = 0x1A3B5461;
    private static final int TOP_BAR_BG = 0xF2171E21;
    private static final int BOTTOM_BAR_BG = 0xEB151B1E;
    private static final int CARD_BG = 0xFF1B2225;
    private static final int GOLD = 0xFFE5C579;
    private static final int CREAM = 0xFFEDE6D5;
    private static final int MUTED = 0xFFA4B0B2;
    private static final int BORDER = 0xFF71654C;

    private static final double MIN_ZOOM = 0.005D; // Fits entire 73,728 x 36,864 Earth 1:500 even at GUI Scale 4
    private static final double MAX_ZOOM = 8.000D; // 128 px per chunk close-up
    private int toolbarHeight = 26;
    private static final int BOTTOM_BAR_H = 18;

    private final Screen returnScreen;

    // Camera state in exact Minecraft world block coordinates
    private double centerX = 0.0D;
    private double centerZ = 0.0D;
    private double pixelsPerBlock = 0.25D; // 4 px per chunk regional default
    private boolean initializedCamera = false;
    private boolean settingsApplied = false;

    // Layer toggles
    private TerritoryConfig.MapMode mapMode = TerritoryConfig.MapMode.POLITICAL;
    private CustomMapLayerRegistry.Layer activeCustomLayer = null;
    private boolean showIdeologies;
    private boolean showNationBorders = true;
    private boolean showTownBorders = true;

    // Drag & interaction state
    private boolean dragging = false;
    private double dragStartX, dragStartY;
    private boolean dragMoved = false;
    final ClaimSelection claims = new ClaimSelection();
    private boolean claimable() { return activeCustomLayer == null && mapMode != TerritoryConfig.MapMode.HISTORICAL; }

    // Pending focus target (from /map, VIEW ON MAP, or search)
    private FocusKind pendingFocus = FocusKind.NONE;
    private UUID pendingTargetId;
    private int pendingBlockX, pendingBlockZ;

    // Highlight state (search / VIEW ON MAP)
    private UUID highlightedNationId;
    private UUID highlightedTownId;
    private Integer markerBlockX, markerBlockZ;
    static Marker waypoint;
    private Marker atlasPopup,zone;
    private List<Marker> visibleCities=List.of(),lastAtlasSearch=List.of();
    private final Map<ScreenBox,Marker> cityHits=new java.util.LinkedHashMap<>();
    private List<IndustryMap.Marker> industryMarkers = List.of();
    private List<Long> industryPlotChunks = List.of();
    private IndustryMap.Marker popupFactory;
    private int factoryPopupX, factoryPopupY, factoryPopupW, factoryPopupH;
    private int factoryViewBtnY, factoryWaypointBtnY;

    void industryResult(IndustryMap.Result r) {
        if (mapMode == TerritoryConfig.MapMode.INDUSTRY && r.serial() == geoSerial) {
            industryMarkers = r.markers();
            industryPlotChunks = r.industrialChunks();
        }
    }

    private void requestIndustryViewport() {
        if (mapMode == TerritoryConfig.MapMode.INDUSTRY && ClientMapState.INSTANCE.mapId() != null) {
            MapNetwork.CHANNEL.sendToServer(new IndustryMap.Query(
                    ++geoSerial,
                    (int) Math.floor(screenToWorldX(0)),
                    (int) Math.floor(screenToWorldZ(toolbarHeight)),
                    (int) Math.ceil(screenToWorldX(width)),
                    (int) Math.ceil(screenToWorldZ(height - BOTTOM_BAR_H))
            ));
        }
    }
    private int geographyTicks,geoCost,geoSerial;
    private boolean atlasVisible=true;
    private AtlasNetwork.Filter atlasFilter=AtlasNetwork.Filter.ALL;
    private String sentQuery="";
    void atlasResult(AtlasNetwork.Result r){
        if(r.serial()!=geoSerial) return;
        visibleCities=r.visible();
        geoCost=r.cost();
        lastAtlasSearch=r.matches();
        if(atlasPopup!=null){
            int id=atlasPopup.id();
            var updated=visibleCities.stream().filter(city->city.id()==id).findFirst();
            if(updated.isPresent()) atlasPopup=updated.get().town()==null?updated.get():null;
        }
        if(!searchVisible || !searchText.equals(sentQuery)) return;
        var combined=new ArrayList<SearchHit>();
        if(atlasFilter==AtlasNetwork.Filter.ALL || atlasFilter==AtlasNetwork.Filter.FOUNDED)
            combined.addAll(ClientMapState.INSTANCE.search(searchText).stream().filter(hit->atlasFilter==AtlasNetwork.Filter.ALL || hit.kind()==FocusKind.TOWN).toList());
        for(var m:r.matches()){
            if(combined.size()>=10) break;
            combined.add(new SearchHit(m.town()==null?FocusKind.COORDS:FocusKind.TOWN,m.town(),m.name(),m.region()+" · "+m.status(),m.x(),m.z()));
        }
        searchResults=combined;
    }
    private int highlightTicks = 0;

    // Right-click Town Info / OP Coordinate Teleport Popup state
    private UUID popupTownId;
    private boolean coordPopupOpen = false;
    private int popupCoordX, popupCoordZ;
    private int popupX, popupY, popupW, popupH;
    private float popupScale = 1.0f;
    private int popupHeaderH = 18;
    private int viewTownBtnX, viewTownBtnY, viewTownBtnW, viewTownBtnH;
    private int viewMarketBtnY = -1;
    private int viewParliamentBtnY = -1;
    private int evalCityBtnY;
    private int teleportBtnX, teleportBtnY, teleportBtnW, teleportBtnH;
    private record PopupBtn(int x, int y, int w, int h, Runnable action) {}
    private final List<PopupBtn> townPopupButtons = new ArrayList<>();

    // Clickable Nation labels & Active War Flag icons rendered in the current frame
    private record LabelHitBox(int x1, int y1, int x2, int y2, UUID nationId) {}
    private record FlagHitBox(int x1, int y1, int x2, int y2, UUID flagId) {}
    private final List<LabelHitBox> nationLabelBoxes = new ArrayList<>();
    private final List<FlagHitBox> flagHitBoxes = new ArrayList<>();
    private UUID selectedFlagId;
    private int flagPopupX, flagPopupY, flagPopupW, flagPopupH;
    private int peaceBtnY = -1;
    private UUID popupWarId;

    // Search UI
    private boolean searchVisible = false;
    private EditBox searchBox;
    private String searchText = "";
    private List<SearchHit> searchResults = List.of();

    public PoliticalMapScreen(Screen returnScreen) {
        super(Component.translatable("hn.map.title"));
        this.returnScreen = returnScreen;
    }

    public static void openDefault() {
        openWithFocus(FocusKind.PLAYER, null, 0, 0, null);
    }

    public static void openWithFocus(FocusKind focus, UUID targetId, int blockX, int blockZ) {
        openWithFocus(focus, targetId, blockX, blockZ, null);
    }

    // Historical Map Mode state (v13.1.0)
    private long historicalTargetSec = Long.MIN_VALUE;
    private String histHoverTitle = null;
    private String histHoverSub = null;
    private int histHoverX, histHoverY;
    private final int[][] histCtrlRects = new int[9][4];

    public static void openHistoricalAt(long epochSeconds, Screen returnTo) {
        openWithFocus(FocusKind.PLAYER, null, 0, 0, returnTo);
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof PoliticalMapScreen s) {
            s.mapMode = TerritoryConfig.MapMode.HISTORICAL;
            s.settingsApplied = true;
            s.historicalTargetSec = epochSeconds;
            s.popupTownId = null;
            s.coordPopupOpen = false;
            s.selectedFlagId = null;
            s.popupFactory = null;
            s.atlasPopup = null;
            s.histHoverTitle = null;
            s.rebuildWidgets();
            s.requestHistoricalMap(epochSeconds);
        }
    }

    public void onHistoricalMapUpdated() {
        if (ClientCalendarState.INSTANCE.historicalMapRequestedSec() != Long.MIN_VALUE) {
            this.historicalTargetSec = ClientCalendarState.INSTANCE.historicalMapRequestedSec();
        }
    }

    private void requestHistoricalMap(long epochSeconds) {
        this.historicalTargetSec = epochSeconds;
        dev.zeorez.historicalnations.chronicle.ChronicleNetwork.sendToServer(
                new dev.zeorez.historicalnations.chronicle.ChronicleNetwork.HistoricalMapQueryPacket(epochSeconds));
    }

    private void shiftHistoricalDate(int dYears, int dMonths, int dDays) {
        long base = historicalTargetSec == Long.MIN_VALUE
                ? ClientCalendarState.INSTANCE.currentInterpolatedEpochSeconds()
                : historicalTargetSec;
        var dt = dev.zeorez.historicalnations.chronicle.HistoricalCalendar.fromEpochSeconds(base)
                .plusYears(dYears).plusMonths(dMonths).plusDays(dDays);
        long maxSec = ClientCalendarState.INSTANCE.currentInterpolatedEpochSeconds();
        long nextSec = Math.min(maxSec, dev.zeorez.historicalnations.chronicle.HistoricalCalendar.toEpochSeconds(dt));
        requestHistoricalMap(nextSec);
    }

    private void stepHistoricalMilestone(int dir) {
        long[] ms = ClientCalendarState.INSTANCE.historicalMapMilestones();
        if (ms == null || ms.length == 0) return;
        long cur = historicalTargetSec == Long.MIN_VALUE
                ? ClientCalendarState.INSTANCE.currentInterpolatedEpochSeconds()
                : historicalTargetSec;
        if (dir < 0) {
            for (int i = ms.length - 1; i >= 0; i--) {
                if (ms[i] < cur - 60L) {
                    requestHistoricalMap(ms[i]);
                    return;
                }
            }
            requestHistoricalMap(ms[0]);
        } else {
            for (long m : ms) {
                if (m > cur + 60L) {
                    requestHistoricalMap(m);
                    return;
                }
            }
            requestHistoricalMap(ms[ms.length - 1]);
        }
    }

    public static void openInMode(TerritoryConfig.MapMode mode, Screen returnTo) {
        openWithFocus(FocusKind.WAR_MODE, null, 0, 0, returnTo);
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof PoliticalMapScreen s) {
            s.mapMode = mode;
            s.settingsApplied = true;
            s.rebuildWidgets();
        }
    }

    public static void openWithFocus(FocusKind focus, UUID targetId, int blockX, int blockZ, Screen returnTo) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        PoliticalMapScreen screen = mc.screen instanceof PoliticalMapScreen existing
                ? existing
                : new PoliticalMapScreen(returnTo);
        screen.pendingFocus = focus;
        screen.pendingTargetId = targetId;
        screen.pendingBlockX = blockX;
        screen.pendingBlockZ = blockZ;
        if (mc.screen != screen) {
            mc.setScreen(screen);
        }
        ClientMapState.INSTANCE.tiles.resetTransientState();
        ClientMapState.INSTANCE.requestSyncFromServer();
        screen.applyPendingFocusIfReady();
    }

    public void onMapDataUpdated(boolean fullSnapshot) {
        ServerMapSettings s = ClientMapState.INSTANCE.settings();
        if (!settingsApplied) {
            mapMode = s.defaultMode();
            showNationBorders = s.showNationBorders();
            showTownBorders = s.showTownBorders();
            settingsApplied = true;
            rebuildWidgets();
        }
        if (popupTownId != null && ClientMapState.INSTANCE.town(popupTownId) == null) {
            popupTownId = null;
        }
        if (searchVisible && !searchText.isBlank()) {
            searchResults = ClientMapState.INSTANCE.search(searchText);
        }
        applyPendingFocusIfReady();
        clampCamera();
    }

    dev.zeorez.historicalnations.gui.TravelNetwork.Status travelStatus;
    private int travelY;
    private void applyPendingFocusIfReady() {
        if (pendingFocus == FocusKind.NONE) return;
        Minecraft mc = Minecraft.getInstance();
        ClientMapState state = ClientMapState.INSTANCE;

        switch (pendingFocus) {
            case PLAYER -> {
                if (mc.player != null) {
                    centerX = mc.player.getX();
                    centerZ = mc.player.getZ();
                    if (!initializedCamera) {
                        pixelsPerBlock = 0.35D;
                        initializedCamera = true;
                    }
                }
                pendingFocus = FocusKind.NONE;
            }
            case COORDS -> {
                centerX = pendingBlockX;
                centerZ = pendingBlockZ;
                pixelsPerBlock = 0.75D;
                markerBlockX = pendingBlockX;
                markerBlockZ = pendingBlockZ;
                highlightTicks = 200;
                initializedCamera = true;
                pendingFocus = FocusKind.NONE;
            }
            case TOWN -> {
                TownSummary t = state.town(pendingTargetId);
                if (t == null) return; // Wait until snapshot arrives
                if (t.hasClaims()) {
                    centerX = t.homeBlockX();
                    centerZ = t.homeBlockZ();
                    pixelsPerBlock = 1.25D;
                }
                highlightedTownId = t.id();
                highlightedNationId = null;
                highlightTicks = 200;
                popupTownId = state.settings().enableTownInfoPopup() ? t.id() : null;
                travelStatus=null;
                if(popupTownId!=null) dev.zeorez.historicalnations.gui.PanelNetwork.CHANNEL.sendToServer(new dev.zeorez.historicalnations.gui.TravelNetwork.Lookup(popupTownId));
                coordPopupOpen = false;
                popupCoordX = t.homeBlockX();
                popupCoordZ = t.homeBlockZ();
                popupX = width / 2 + 18;
                popupY = height / 2 - 40;
                initializedCamera = true;
                pendingFocus = FocusKind.NONE;
            }
            case NATION -> {
                NationSummary n = state.nation(pendingTargetId);
                if (n == null) return; // Wait until snapshot arrives
                NationBounds nb = state.nationBounds().get(n.id());
                if (nb != null) {
                    centerX = (nb.minBlockX() + nb.maxBlockX()) * 0.5D;
                    centerZ = (nb.minBlockZ() + nb.maxBlockZ()) * 0.5D;
                    double spanX = Math.max(128.0D, (nb.maxBlockX() - nb.minBlockX()) * 1.45D);
                    double spanZ = Math.max(128.0D, (nb.maxBlockZ() - nb.minBlockZ()) * 1.45D);
                    int viewH = Math.max(100, height - toolbarHeight - BOTTOM_BAR_H);
                    pixelsPerBlock = clampZoom(Math.min(width / spanX, viewH / spanZ));
                } else {
                    TownSummary cap = state.town(n.capitalTownId());
                    if (cap != null && cap.hasClaims()) {
                        centerX = cap.homeBlockX();
                        centerZ = cap.homeBlockZ();
                    }
                    pixelsPerBlock = 0.5D;
                }
                highlightedNationId = n.id();
                highlightedTownId = null;
                highlightTicks = 240;
                initializedCamera = true;
                pendingFocus = FocusKind.NONE;
            }
            case WAR_MODE -> {
                mapMode = TerritoryConfig.MapMode.WAR;
                settingsApplied = true;
                if (mc.player != null && !initializedCamera) {
                    centerX = mc.player.getX();
                    centerZ = mc.player.getZ();
                    pixelsPerBlock = 0.25D;
                    initializedCamera = true;
                }
                pendingFocus = FocusKind.NONE;
                rebuildWidgets();
            }
            default -> {}
        }
        clampCamera();
    }

    @Override
    protected void init() {
        if (!initializedCamera && minecraft != null && minecraft.player != null && pendingFocus == FocusKind.NONE) {
            centerX = minecraft.player.getX();
            centerZ = minecraft.player.getZ();
            initializedCamera = true;
        }
        List<Button> controls = new ArrayList<>();

        int y = 4;
        int h = 18;
        int gap = 3;

        // 1. Political Map
        controls.add(addBarBtn(0, y, btnWidth(tr("mode_political"), 62), h, tr("mode_political"), activeCustomLayer == null && mapMode == TerritoryConfig.MapMode.POLITICAL, () -> {
            activeCustomLayer = null;
            mapMode = TerritoryConfig.MapMode.POLITICAL;
            rebuildWidgets();
        }));

        // 2. Terrain Map
        controls.add(addBarBtn(0, y, btnWidth(tr("mode_terrain"), 60), h, tr("mode_terrain"), activeCustomLayer == null && mapMode == TerritoryConfig.MapMode.TERRAIN, () -> {
            activeCustomLayer = null;
            mapMode = TerritoryConfig.MapMode.TERRAIN;
            rebuildWidgets();
        }));

        // 3. War Map Mode (v11.0.0)
        controls.add(addBarBtn(0, y, btnWidth(tr("mode_war"), 52), h, tr("mode_war"), activeCustomLayer == null && mapMode == TerritoryConfig.MapMode.WAR, () -> {
            activeCustomLayer = null;
            mapMode = TerritoryConfig.MapMode.WAR;
            rebuildWidgets();
        }));

        // 3B. Trade & Markets Map Mode (v12.3.0)
        controls.add(addBarBtn(0, y, btnWidth(tr("mode_trade"), 76), h, tr("mode_trade"), activeCustomLayer == null && mapMode == TerritoryConfig.MapMode.TRADE, () -> {
            activeCustomLayer = null;
            mapMode = TerritoryConfig.MapMode.TRADE;
            rebuildWidgets();
        }));

        // 3C. Industry & Infrastructure Map Mode (v12.7.0)
        if (dev.zeorez.historicalnations.compat.create.CreateCompat.isCreateLoaded()) {
            controls.add(addBarBtn(0, y, btnWidth(tr("mode_industry"), 78), h, tr("mode_industry"), activeCustomLayer == null && mapMode == TerritoryConfig.MapMode.INDUSTRY, () -> {
                activeCustomLayer = null;
                mapMode = TerritoryConfig.MapMode.INDUSTRY;
                popupFactory = null;
                rebuildWidgets();
                requestIndustryViewport();
            }));
        }

        // 3D. Historical Political Map Mode (v13.1.0)
        controls.add(addBarBtn(0, y, btnWidth(tr("mode_population"), 64), h, tr("mode_population"), activeCustomLayer == null && mapMode == TerritoryConfig.MapMode.POPULATION, () -> {
            activeCustomLayer = null;
            mapMode = TerritoryConfig.MapMode.POPULATION;
            popupTownId = null;
            coordPopupOpen = false;
            selectedFlagId = null;
            popupFactory = null;
            atlasPopup = null;
            histHoverTitle = null;
            rebuildWidgets();
        }));
        controls.add(addBarBtn(0, y, btnWidth(tr("mode_historical"), 64), h, tr("mode_historical"), activeCustomLayer == null && mapMode == TerritoryConfig.MapMode.HISTORICAL, () -> {
            activeCustomLayer = null;
            mapMode = TerritoryConfig.MapMode.HISTORICAL;
            popupTownId = null;
            coordPopupOpen = false;
            selectedFlagId = null;
            popupFactory = null;
            atlasPopup = null;
            histHoverTitle = null;
            long target = historicalTargetSec == Long.MIN_VALUE
                    ? ClientCalendarState.INSTANCE.currentInterpolatedEpochSeconds()
                    : historicalTargetSec;
            rebuildWidgets();
            requestHistoricalMap(target);
        }));

        // 3E. External Companion Mod Map Layers (e.g. Water & Sanitation Infrastructure)
        for (CustomMapLayerRegistry.Layer extLayer : CustomMapLayerRegistry.layers()) {
            if (!extLayer.isAvailable()) continue;
            Component label = extLayer.buttonLabel();
            controls.add(addBarBtn(0, y, btnWidth(label, 68), h, label, activeCustomLayer == extLayer, () -> {
                activeCustomLayer = extLayer;
                mapMode = TerritoryConfig.MapMode.POLITICAL;
                popupTownId = null;
                coordPopupOpen = false;
                selectedFlagId = null;
                popupFactory = null;
                atlasPopup = null;
                rebuildWidgets();
                extLayer.onActivated(createCustomViewport());
            }));
        }

        // 4. Nation Borders
        controls.add(addBarBtn(0, y, btnWidth(tr("nation_borders"), 74), h, tr("nation_borders"), showNationBorders, () -> {
            showNationBorders = !showNationBorders;
            rebuildWidgets();
        }));

        // 4. Town Borders
        controls.add(addBarBtn(0, y, btnWidth(tr("town_borders"), 72), h, tr("town_borders"), showTownBorders, () -> {
            showTownBorders = !showTownBorders;
            rebuildWidgets();
        }));

        // 4B. Multi-select claiming: the right button selects chunks only while this is on
        if (claimable()) {
            controls.add(addBarBtn(0, y, btnWidth(tr("claim_mode"), 72), h, tr("claim_mode"), claims.active(), () -> {
                claims.toggle();
                popupTownId = null;
                coordPopupOpen = false;
                selectedFlagId = null;
                popupFactory = null;
                atlasPopup = null;
                rebuildWidgets();
            }));
        }

        // 5. My Location
        controls.add(addBarBtn(0, y, btnWidth(tr("my_location"), 60), h, tr("my_location"), false, this::focusMyLocation));

        // 6. Search
        if (ClientMapState.INSTANCE.settings().enableSearch()) {
            controls.add(addBarBtn(0, y, btnWidth(tr("search_btn"), 44), h, tr("search_btn"), searchVisible, () -> {
                searchVisible = !searchVisible;
                rebuildWidgets();
            }));
        }

        // Right-aligned Zoom In (+), Zoom Out (-), and Close/Back
        int right = width - 6;
        if (returnScreen != null) {
            right -= 42;
            addBarBtn(right, y, 42, h, Component.translatable("hn.panel.back"), false, this::onClose);
            right -= gap;
        }
        right -= 20;
        addBarBtn(right, y, 20, h, Component.literal("−"), false, () -> zoomAt(width * 0.5D, height * 0.5D, 1.0D / 1.45D));
        right -= (20 + gap);
        addBarBtn(right, y, 20, h, Component.literal("+"), false, () -> zoomAt(width * 0.5D, height * 0.5D, 1.45D));

        int fullWidth = controls.stream().mapToInt(button -> button.getWidth() + gap).sum();
        if (6 + fullWidth > right) {
            for (Button control : controls) {
                control.setWidth(font.width(control.getMessage()) + 6);
            }
        }

        int rowX = 6;
        int rowY = y;
        for (Button control : controls) {
            int rowEnd = rowY == y ? right - gap : width - 6;
            if (rowX + control.getWidth() > rowEnd) {
                rowX = 6;
                rowY += h + gap;
            }
            control.setX(rowX);
            control.setY(rowY);
            rowX += control.getWidth() + gap;
        }
        toolbarHeight = rowY + h + 4;
        clampCamera();

        if (searchVisible && ClientMapState.INSTANCE.settings().enableSearch()) {
            int boxW = Math.min(240, Math.max(140, width - 32));
            int boxX = (width - boxW) / 2;
            int boxY = toolbarHeight + 5;
            searchBox = addRenderableWidget(new EditBox(font, boxX + 4, boxY + 3, boxW - 8, 14, tr("search_hint")));
            searchBox.setMaxLength(64);
            searchBox.setBordered(false);
            searchBox.setHint(tr("search_hint"));
            searchBox.setValue(searchText);
            searchBox.setResponder(val -> {
                searchText = val;
                searchResults = ClientMapState.INSTANCE.search(val);
            });
            setInitialFocus(searchBox);
            searchResults = ClientMapState.INSTANCE.search(searchText);
        } else {
            searchBox = null;
        }
    }

    private int btnWidth(Component label, int minWidth) {
        return Math.max(minWidth, font.width(label) + 12);
    }

    private Button addBarBtn(int x, int y, int w, int h, Component label, boolean toggled, Runnable onClick) {
        Button btn = new Button(x, y, w, h, label, b -> onClick.run(), s -> s.get()) {
            @Override
            protected void renderWidget(GuiGraphics g, int mx, int my, float pt) {
                int bx = getX(), by = getY();
                int bg = isHoveredOrFocused() ? 0xFF3E4B4C : (toggled ? 0xFF353E35 : 0xFF242C2F);
                g.fill(bx, by, bx + width, by + height, bg);
                g.renderOutline(bx, by, width, height, toggled ? GOLD : BORDER);
                if (toggled) {
                    g.fill(bx + 1, by + height - 2, bx + width - 1, by + height - 1, GOLD);
                }
                String txt = font.plainSubstrByWidth(getMessage().getString(), Math.max(0, width - 6));
                int tx = bx + (width - font.width(txt)) / 2;
                g.drawString(font, txt, tx, by + 5, toggled ? GOLD : CREAM, false);
            }
        };
        btn.setTooltip(Tooltip.create(label));
        addRenderableWidget(btn);
        return btn;
    }

    private void focusMyLocation() {
        if (minecraft != null && minecraft.player != null) {
            centerX = minecraft.player.getX();
            centerZ = minecraft.player.getZ();
            if (pixelsPerBlock < 0.25D) pixelsPerBlock = 0.5D;
            clampCamera();
        }
    }

    private void zoomAt(double screenX, double screenY, double factor) {
        double beforeWorldX = screenToWorldX(screenX);
        double beforeWorldZ = screenToWorldZ(screenY);
        pixelsPerBlock = clampZoom(pixelsPerBlock * factor);
        double afterWorldX = screenToWorldX(screenX);
        double afterWorldZ = screenToWorldZ(screenY);
        centerX += (beforeWorldX - afterWorldX);
        centerZ += (beforeWorldZ - afterWorldZ);
        clampCamera();
    }

    private double clampZoom(double z) {
        return Math.max(minAllowedZoom(), Math.min(MAX_ZOOM, z));
    }

    private double minAllowedZoom() {
        ClientMapState state = ClientMapState.INSTANCE;
        if (!state.settings().lockCameraToBounds() || width <= 0 || height <= toolbarHeight + BOTTOM_BAR_H) {
            return MIN_ZOOM;
        }
        MapCalibration cal = state.calibration();
        double spanX = Math.max(16.0D, (cal.eastBlockX() + 1.0D) - cal.westBlockX());
        double spanZ = Math.max(16.0D, (cal.southBlockZ() + 1.0D) - cal.northBlockZ());
        int viewH = Math.max(1, height - toolbarHeight - BOTTOM_BAR_H);
        double coverZoom = Math.max((double) width / spanX, (double) viewH / spanZ);
        return Math.min(MAX_ZOOM, Math.max(MIN_ZOOM, coverZoom));
    }

    /**
     * Strictly locks both zoom and camera center inside the configured Earth map bounds so
     * out-of-bounds void space can never enter the viewport.
     */
    private void clampCamera() {
        if (width <= 0 || height <= toolbarHeight + BOTTOM_BAR_H) return;
        pixelsPerBlock = clampZoom(pixelsPerBlock);
        ClientMapState state = ClientMapState.INSTANCE;
        if (!state.settings().lockCameraToBounds()) return;

        MapCalibration cal = state.calibration();
        double mapMinX = cal.westBlockX();
        double mapMaxX = cal.eastBlockX() + 1.0D;
        double mapMinZ = cal.northBlockZ();
        double mapMaxZ = cal.southBlockZ() + 1.0D;

        int viewH = Math.max(1, height - toolbarHeight - BOTTOM_BAR_H);
        double halfW = (width * 0.5D) / pixelsPerBlock;
        double halfH = (viewH * 0.5D) / pixelsPerBlock;

        double minCx = mapMinX + halfW;
        double maxCx = mapMaxX - halfW;
        centerX = minCx <= maxCx
                ? Math.max(minCx, Math.min(maxCx, centerX))
                : (mapMinX + mapMaxX) * 0.5D;

        double minCz = mapMinZ + halfH;
        double maxCz = mapMaxZ - halfH;
        centerZ = minCz <= maxCz
                ? Math.max(minCz, Math.min(maxCz, centerZ))
                : (mapMinZ + mapMaxZ) * 0.5D;
    }

    private double mapCenterScreenY() {
        return toolbarHeight + (height - toolbarHeight - BOTTOM_BAR_H) * 0.5D;
    }

    private double screenToWorldX(double sx) {
        return centerX + (sx - width * 0.5D) / pixelsPerBlock;
    }

    private double screenToWorldZ(double sy) {
        return centerZ + (sy - mapCenterScreenY()) / pixelsPerBlock;
    }

    private float worldToScreenX(double wx) {
        return (float) (width * 0.5D + (wx - centerX) * pixelsPerBlock);
    }

    private float worldToScreenY(double wz) {
        return (float) (mapCenterScreenY() + (wz - centerZ) * pixelsPerBlock);
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float partialTick) {
        ClientMapState state = ClientMapState.INSTANCE;
        state.tiles.beginFrame();
        nationLabelBoxes.clear();
        flagHitBoxes.clear();

        int viewTop = toolbarHeight;
        int viewBottom = height - BOTTOM_BAR_H;

        // Ocean backdrop
        g.fill(0, 0, width, height, OCEAN_BG);

        if (!state.settings().enabled()) {
            g.drawCenteredString(font, tr("disabled"), width / 2, height / 2 - 4, MUTED);
            renderTopAndBottomChrome(g, mx, my, state);
            super.render(g, mx, my, partialTick);
            return;
        }

        clampCamera();
        MapCalibration cal = state.calibration();
        boolean locked = state.settings().lockCameraToBounds();

        int minBlockX = (int) Math.floor(screenToWorldX(0)) - 16;
        int maxBlockX = (int) Math.ceil(screenToWorldX(width)) + 16;
        int minBlockZ = (int) Math.floor(screenToWorldZ(viewTop)) - 16;
        int maxBlockZ = (int) Math.ceil(screenToWorldZ(viewBottom)) + 16;
        if (locked) {
            minBlockX = Math.max(cal.westBlockX(), minBlockX);
            maxBlockX = Math.min(cal.eastBlockX(), maxBlockX);
            minBlockZ = Math.max(cal.northBlockZ(), minBlockZ);
            maxBlockZ = Math.min(cal.southBlockZ(), maxBlockZ);
        }

        int clipX0 = locked ? Math.max(0, Math.round(worldToScreenX(cal.westBlockX()))) : 0;
        int clipY0 = locked ? Math.max(viewTop, Math.round(worldToScreenY(cal.northBlockZ()))) : viewTop;
        int clipX1 = locked ? Math.min(width, Math.round(worldToScreenX(cal.eastBlockX() + 1))) : width;
        int clipY1 = locked ? Math.min(viewBottom, Math.round(worldToScreenY(cal.southBlockZ() + 1))) : viewBottom;

        g.enableScissor(clipX0, clipY0, Math.max(clipX0, clipX1), Math.max(clipY0, clipY1));

        // LAYER 1: Terrain Layer (streamed multi-LOD tiles + nautical strategic graticule)
        renderTerrainLayer(g, state, minBlockX, minBlockZ, maxBlockX, maxBlockZ);

        if (mapMode == TerritoryConfig.MapMode.HISTORICAL) {
            renderHistoricalPoliticalLayer(g, minBlockX, minBlockZ, maxBlockX, maxBlockZ);
        } else {
            List<RegionMesh> visibleMeshes = state.visibleRegions(minBlockX, minBlockZ, maxBlockX, maxBlockZ);

            // LAYER 2: Political Layer (sovereign & independent territory fills)
            renderPoliticalLayer(g, state, visibleMeshes);

            // LAYER 2B: War Occupation & Active Capture Flag Layer (v11.0.0)
            renderWarOverlayLayer(g, state, minBlockX, minBlockZ, maxBlockX, maxBlockZ);

            // LAYER 3: Nation Border Layer (thick sovereign borders)
            if (showNationBorders) {
                renderNationBorderLayer(g, visibleMeshes);
            }

            // LAYER 4: Town Border Layer (thin municipal borders + close-zoom 16x16 chunk grid)
            if (showTownBorders) {
                renderTownBorderLayer(g, visibleMeshes, minBlockX, minBlockZ, maxBlockX, maxBlockZ);
            }

            if (claimable()) claims.renderWorld(g, this::worldToScreenX, this::worldToScreenY);

            // LAYER 5: Settlement Label Layer (zoom-adaptive Nation & Town names + Capital stars)
            renderAtlasTargets(g);
            renderSettlementLabelLayer(g, state, minBlockX, minBlockZ, maxBlockX, maxBlockZ);

            // LAYER 5B: Trade & Markets Overlay Layer (v12.3.0)
            if (mapMode == TerritoryConfig.MapMode.TRADE) {
                renderTradeOverlayLayer(g, state);
            }

            // LAYER 6: Player Location Layer (+ coordinate search reticle if active)
            renderPlayerLocationLayer(g, state);

            // LAYER 5C: Industry & Infrastructure Overlay Layer (v12.7.0)
            if (activeCustomLayer == null && mapMode == TerritoryConfig.MapMode.INDUSTRY) {
                renderIndustryOverlayLayer(g);
            }
            if (activeCustomLayer != null) {
                activeCustomLayer.renderWorldOverlay(g, createCustomViewport(), mx, my);
            }
        }
        g.disableScissor();

        // Search dropdown & Right-Click Town Info / OP Teleport Card
        renderTopAndBottomChrome(g, mx, my, state);
        if (activeCustomLayer != null) {
            activeCustomLayer.renderScreenChrome(g, createCustomViewport(), mx, my);
        } else if (mapMode == TerritoryConfig.MapMode.HISTORICAL) {
            renderHistoricalTimelineBar(g, mx, my);
        } else if (mapMode == TerritoryConfig.MapMode.INDUSTRY) {
            renderIndustryLegend(g);
        }
        super.render(g, mx, my, partialTick);
        renderSearchDropdown(g, mx, my);
        g.pose().pushPose();
        g.pose().translate(0, 0, 100);
        if (mapMode == TerritoryConfig.MapMode.HISTORICAL) {
            renderHistoricalPopup(g);
        } else {
            renderAtlasCard(g);
            renderTownPopup(g, mx, my, state);
            renderCoordPopup(g, mx, my, state);
            renderFlagPopup(g, mx, my, state);
            renderFactoryPopup(g, mx, my);
        }
        if (claimable()) {
            g.pose().translate(0, 0, 100);
            claims.renderChrome(g, font, mx, my, width, height, BOTTOM_BAR_H);
        }
        g.pose().popPose();
    }

    private void renderTerrainLayer(GuiGraphics g, ClientMapState state, int minBx, int minBz, int maxBx, int maxBz) {
        // Choose LOD whose blocksPerPixel best matches 1 / pixelsPerBlock
        double desiredBpp = 1.0D / pixelsPerBlock;
        int lod = 0;
        while (lod < MapCalibration.MAX_LOD && MapCalibration.blocksPerPixel(lod + 1) <= desiredBpp * 1.15D) {
            lod++;
        }

        int bpt = MapCalibration.blocksPerTile(lod);
        int minTx = MapCalibration.blockToTile(minBx, lod);
        int maxTx = MapCalibration.blockToTile(maxBx, lod);
        int minTz = MapCalibration.blockToTile(minBz, lod);
        int maxTz = MapCalibration.blockToTile(maxBz, lod);

        // Draw subtle Earth map bounds frame
        MapCalibration cal = state.calibration();
        int bx0 = Math.round(worldToScreenX(cal.minBlockX()));
        int bz0 = Math.round(worldToScreenY(cal.minBlockZ()));
        int bx1 = Math.round(worldToScreenX(cal.maxBlockX() + 1));
        int bz1 = Math.round(worldToScreenY(cal.maxBlockZ() + 1));
        if (bx1 > bx0 && bz1 > bz0) {
            g.fill(Math.max(0, bx0), Math.max(toolbarHeight, bz0), Math.min(width, bx1), Math.min(height - BOTTOM_BAR_H, bz1), 0xFF172A36);
        }

        // Strategic graticule grid (so unrendered ocean or non-generated areas always look clean and calibrated)
        renderGraticule(g, minBx, minBz, maxBx, maxBz);

        // Stream & blit visible tiles
        long tileSpan = (long) (maxTx - minTx + 1) * (long) (maxTz - minTz + 1);
        if (tileSpan <= 2500) {
            Matrix4f pose = g.pose().last().pose();
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.setShader(GameRenderer::getPositionTexShader);
            RenderSystem.setShaderColor(1f, 1f, 1f, 1f);

            for (int tz = minTz; tz <= maxTz; tz++) {
                double wz0 = (double) tz * bpt;
                double wz1 = wz0 + bpt;
                float sy0 = worldToScreenY(wz0);
                float sy1 = worldToScreenY(wz1);
                if (sy1 < toolbarHeight || sy0 > height - BOTTOM_BAR_H) continue;

                for (int tx = minTx; tx <= maxTx; tx++) {
                    double wx0 = (double) tx * bpt;
                    double wx1 = wx0 + bpt;
                    float sx0 = worldToScreenX(wx0);
                    float sx1 = worldToScreenX(wx1);
                    if (sx1 < 0 || sx0 > width) continue;

                    TileSlice slice = state.tiles.resolveOrRequest(lod, tx, tz);
                    if (slice != null) {
                        blitTileQuad(pose, slice.texture(), sx0, sy0, sx1, sy1, slice.u0(), slice.v0(), slice.u1(), slice.v1());
                    } else if (lod > 0) {
                        blitLoadedChildrenFallback(pose, state, lod, tx, tz, wx0, wz0, bpt);
                    }
                }
            }
            RenderSystem.disableBlend();
        }

        // Warm planetary root z7 tiles with any remaining request budget so World View is always ready
        state.tiles.preloadWorldOverview(cal);

        // World border outline
        if (bx1 - bx0 >= 4 && bz1 - bz0 >= 4) {
            drawClippedRectOutline(g, bx0, bz0, bx1, bz1, 1, 0x5571654C);
        }
    }

    private static void blitTileQuad(Matrix4f pose, ResourceLocation texture,
                                     float sx0, float sy0, float sx1, float sy1,
                                     float u0, float v0, float u1, float v1) {
        RenderSystem.setShaderTexture(0, texture);
        BufferBuilder bb = Tesselator.getInstance().getBuilder();
        bb.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
        bb.vertex(pose, sx0, sy1, 0f).uv(u0, v1).endVertex();
        bb.vertex(pose, sx1, sy1, 0f).uv(u1, v1).endVertex();
        bb.vertex(pose, sx1, sy0, 0f).uv(u1, v0).endVertex();
        bb.vertex(pose, sx0, sy0, 0f).uv(u0, v0).endVertex();
        Tesselator.getInstance().end();
    }

    /**
     * When zooming out from Regional View into World View before a coarser LOD tile finishes streaming,
     * renders any already-cached child tiles (lod-1 or lod-2) so terrain never disappears during zoom.
     */
    private void blitLoadedChildrenFallback(Matrix4f pose, ClientMapState state, int lod, int tx, int tz,
                                            double wx0, double wz0, int bpt) {
        for (int step = 1; step <= 2 && lod - step >= MapCalibration.MIN_LOD; step++) {
            int childLod = lod - step;
            int grid = 1 << step;
            double childBpt = (double) bpt / grid;
            int baseChildTx = tx * grid;
            int baseChildTz = tz * grid;
            boolean drewAny = false;
            for (int dz = 0; dz < grid; dz++) {
                double cwz0 = wz0 + dz * childBpt;
                float csy0 = worldToScreenY(cwz0);
                float csy1 = worldToScreenY(cwz0 + childBpt);
                if (csy1 < toolbarHeight || csy0 > height - BOTTOM_BAR_H) continue;
                for (int dx = 0; dx < grid; dx++) {
                    double cwx0 = wx0 + dx * childBpt;
                    float csx0 = worldToScreenX(cwx0);
                    float csx1 = worldToScreenX(cwx0 + childBpt);
                    if (csx1 < 0 || csx0 > width) continue;
                    ResourceLocation tex = state.tiles.peekLoaded(childLod, baseChildTx + dx, baseChildTz + dz);
                    if (tex != null) {
                        blitTileQuad(pose, tex, csx0, csy0, csx1, csy1, 0f, 0f, 1f, 1f);
                        drewAny = true;
                    }
                }
            }
            if (drewAny) return;
        }
    }

    private void renderGraticule(GuiGraphics g, int minBx, int minBz, int maxBx, int maxBz) {
        int stepBlocks;
        if (pixelsPerBlock < 0.03D) stepBlocks = 8192;
        else if (pixelsPerBlock < 0.12D) stepBlocks = 2048;
        else if (pixelsPerBlock < 0.50D) stepBlocks = 512;
        else stepBlocks = 128;

        int startX = Math.floorDiv(minBx, stepBlocks) * stepBlocks;
        for (int wx = startX; wx <= maxBx; wx += stepBlocks) {
            int sx = Math.round(worldToScreenX(wx));
            if (sx >= 0 && sx < width) {
                int col = (wx == 0) ? 0x448A7B56 : ((wx % (stepBlocks * 4) == 0) ? GRATICULE_MAJOR : GRATICULE_MINOR);
                g.fill(sx, toolbarHeight, sx + 1, height - BOTTOM_BAR_H, col);
            }
        }
        int startZ = Math.floorDiv(minBz, stepBlocks) * stepBlocks;
        for (int wz = startZ; wz <= maxBz; wz += stepBlocks) {
            int sy = Math.round(worldToScreenY(wz));
            if (sy >= toolbarHeight && sy < height - BOTTOM_BAR_H) {
                int col = (wz == 0) ? 0x448A7B56 : ((wz % (stepBlocks * 4) == 0) ? GRATICULE_MAJOR : GRATICULE_MINOR);
                g.fill(0, sy, width, sy + 1, col);
            }
        }
    }

    private void renderPoliticalLayer(GuiGraphics g, ClientMapState state, List<RegionMesh> meshes) {
        boolean terrainMode = mapMode == TerritoryConfig.MapMode.TERRAIN;
        boolean warMode = mapMode == TerritoryConfig.MapMode.WAR;
        boolean tradeMode = mapMode == TerritoryConfig.MapMode.TRADE;
        int baseAlpha = terrainMode ? 0x1E : 0x78; // Semi-transparent so terrain geography shines through
        int minPx = pixelsPerBlock < 0.12D ? 2 : 1;

        for (RegionMesh rm : meshes) {
            for (FillRect rect : rm.fills) {
                boolean isHighlighted = (highlightedNationId != null && highlightedNationId.equals(rect.nationId()))
                        || (highlightedTownId != null && highlightedTownId.equals(rect.townId()));
                if (terrainMode && !isHighlighted) continue;

                int x0 = Math.round(worldToScreenX(rect.minBlockX()));
                int y0 = Math.round(worldToScreenY(rect.minBlockZ()));
                int x1 = Math.max(x0 + minPx, Math.round(worldToScreenX(rect.maxBlockX())));
                int y1 = Math.max(y0 + minPx, Math.round(worldToScreenY(rect.maxBlockZ())));
                if (x1 < 0 || x0 > width || y1 < toolbarHeight || y0 > height - BOTTOM_BAR_H) continue;

                int alpha;
                int rgb = rect.colorRgb() & 0xFFFFFF;
                if (isHighlighted) {
                    alpha = 0xB4;
                } else if (warMode) {
                    if (state.isNationAtWar(rect.nationId())) {
                        alpha = 0x8E;
                    } else {
                        alpha = 0x2E;
                        rgb = darken(rgb, 36);
                    }
                } else if (tradeMode) {
                    var market = state.townMarket(rect.townId());
                    if (market != null && market.activeShops() > 0) {
                        alpha = 0xA2;
                        rgb = 0xE5B454;
                    } else {
                        alpha = 0x34;
                        rgb = darken(rgb, 30);
                    }
                } else {
                    alpha = baseAlpha;
                }
                int argb = (alpha << 24) | rgb;
                g.fill(x0, y0, x1, y1, argb);
            }
        }
    }

    private void renderTradeOverlayLayer(GuiGraphics g, ClientMapState state) {
        for (TownSummary t : state.towns()) {
            if (!t.hasClaims()) continue;
            var m = state.townMarket(t.id());
            if (m == null || (m.activeShops() <= 0 && m.shoppingDistricts() <= 0)) continue;

            int sx = Math.round(worldToScreenX(t.homeBlockX()));
            int sy = Math.round(worldToScreenY(t.homeBlockZ())) - 12;
            if (sx < 12 || sx > width - 12 || sy < toolbarHeight + 8 || sy > height - BOTTOM_BAR_H - 8) continue;

            String badge = "⚖ " + m.activeShops();
            int bw = font.width(badge) + 8;
            g.fill(sx - bw / 2, sy - 6, sx + bw / 2, sy + 6, 0xE81C2119);
            g.renderOutline(sx - bw / 2, sy - 6, bw, 12, m.activeShops() > 0 ? GOLD : BORDER);
            g.drawCenteredString(font, badge, sx, sy - 4, m.activeShops() > 0 ? GOLD : MUTED);
        }
    }

    /**
     * Renders occupied chunks (diagonal stripes in Occupying Nation color + dashed occupation border)
     * and active War Capture Flags (pulsing crimson zone + clickable battle icon).
     */
    private void renderWarOverlayLayer(GuiGraphics g, ClientMapState state, int minBx, int minBz, int maxBx, int maxBz) {
        if (!state.enableOccupationOverlay() && mapMode != TerritoryConfig.MapMode.WAR) return;
        int minCx = minBx >> 4;
        int maxCx = maxBx >> 4;
        int minCz = minBz >> 4;
        int maxCz = maxBz >> 4;
        int minPx = pixelsPerBlock < 0.12D ? 2 : 1;

        // 1. Occupied Chunks (diagonal hatching + dashed border so occupation != permanent annexation)
        for (var occ : state.occupations()) {
            if (occ.chunkX() < minCx || occ.chunkX() > maxCx || occ.chunkZ() < minCz || occ.chunkZ() > maxCz) continue;
            int bx0 = occ.chunkX() * 16;
            int bz0 = occ.chunkZ() * 16;
            int x0 = Math.round(worldToScreenX(bx0));
            int y0 = Math.round(worldToScreenY(bz0));
            int x1 = Math.max(x0 + minPx, Math.round(worldToScreenX(bx0 + 16)));
            int y1 = Math.max(y0 + minPx, Math.round(worldToScreenY(bz0 + 16)));
            if (x1 < 0 || x0 > width || y1 < toolbarHeight || y0 > height - BOTTOM_BAR_H) continue;

            NationSummary occNat = state.nation(occ.occupyingNationId());
            int occRgb = occNat != null ? occNat.colorRgb() : 0xD4553E;
            int stripeArgb = 0xCC000000 | brighten(occRgb, 20);

            int spanW = x1 - x0;
            int spanH = y1 - y0;
            if (spanW >= 5 && spanH >= 5) {
                // Diagonal stepped hatching stripes inside the occupied chunk
                int step = Math.max(3, Math.min(6, spanW / 3));
                for (int py = y0; py < y1; py++) {
                    for (int px = x0; px < x1; px++) {
                        if (Math.floorMod((px - x0) + (py - y0), step) < 2) {
                            g.fill(px, py, px + 1, py + 1, stripeArgb);
                        }
                    }
                }
                // Dashed outer occupation border where adjacent chunk is not occupied by the same nation
                int dashArgb = 0xEE000000 | brighten(occRgb, 48);
                var north = state.occupationAtChunk(occ.chunkX(), occ.chunkZ() - 1);
                var south = state.occupationAtChunk(occ.chunkX(), occ.chunkZ() + 1);
                var west = state.occupationAtChunk(occ.chunkX() - 1, occ.chunkZ());
                var east = state.occupationAtChunk(occ.chunkX() + 1, occ.chunkZ());
                if (north == null || !Objects.equals(north.occupyingNationId(), occ.occupyingNationId())) {
                    drawDashedHorizontal(g, x0, x1, y0, dashArgb);
                }
                if (south == null || !Objects.equals(south.occupyingNationId(), occ.occupyingNationId())) {
                    drawDashedHorizontal(g, x0, x1, y1 - 1, dashArgb);
                }
                if (west == null || !Objects.equals(west.occupyingNationId(), occ.occupyingNationId())) {
                    drawDashedVertical(g, x0, y0, y1, dashArgb);
                }
                if (east == null || !Objects.equals(east.occupyingNationId(), occ.occupyingNationId())) {
                    drawDashedVertical(g, x1 - 1, y0, y1, dashArgb);
                }
            } else {
                g.fill(x0, y0, x1, y1, stripeArgb);
            }
        }

        // 2. Active Capture Flags (crimson frontline highlight + clickable battle icon)
        boolean pulse = ((System.currentTimeMillis() / 450L) & 1L) == 0L;
        for (var flag : state.activeFlags()) {
            int cbx = flag.chunkX() * 16;
            int cbz = flag.chunkZ() * 16;
            int cx0 = Math.round(worldToScreenX(cbx));
            int cy0 = Math.round(worldToScreenY(cbz));
            int cx1 = Math.max(cx0 + 2, Math.round(worldToScreenX(cbx + 16)));
            int cy1 = Math.max(cy0 + 2, Math.round(worldToScreenY(cbz + 16)));
            if (cx1 >= 0 && cx0 <= width && cy1 >= toolbarHeight && cy0 <= height - BOTTOM_BAR_H) {
                g.fill(cx0, cy0, cx1, cy1, pulse ? 0x55FF3B3B : 0x33FF3B3B);
                drawClippedRectOutline(g, cx0, cy0, cx1, cy1, 1, pulse ? 0xFFFF5E5E : 0xFFCC3333);
            }

            int fx = Math.round(worldToScreenX(flag.blockX() + 0.5D));
            int fy = Math.round(worldToScreenY(flag.blockZ() + 0.5D));
            if (fx < -12 || fx > width + 12 || fy < toolbarHeight - 12 || fy > height - BOTTOM_BAR_H + 12) continue;

            int half = 6;
            g.fill(fx - half, fy - half, fx + half + 1, fy + half + 1, 0xF01C1414);
            g.renderOutline(fx - half, fy - half, half * 2 + 1, half * 2 + 1,
                    Objects.equals(selectedFlagId, flag.flagId()) ? GOLD : 0xFFFF5E5E);
            g.drawCenteredString(font, "⚔", fx, fy - 4, pulse ? 0xFFFF7A7A : GOLD);

            // Mini capture progress bar directly below the icon
            int barW = 14;
            int fillW = Math.round((flag.progressPct() / 100.0F) * barW);
            g.fill(fx - barW / 2, fy + half + 2, fx + barW / 2, fy + half + 4, 0xCC111618);
            if (fillW > 0) {
                g.fill(fx - barW / 2, fy + half + 2, fx - barW / 2 + fillW, fy + half + 4, 0xFFFF5252);
            }
            flagHitBoxes.add(new FlagHitBox(fx - half - 2, fy - half - 2, fx + half + 2, fy + half + 5, flag.flagId()));
        }
    }

    private static void drawDashedHorizontal(GuiGraphics g, int x0, int x1, int y, int argb) {
        for (int x = x0; x < x1; x += 4) {
            g.fill(x, y, Math.min(x1, x + 2), y + 1, argb);
        }
    }

    private static void drawDashedVertical(GuiGraphics g, int x, int y0, int y1, int argb) {
        for (int y = y0; y < y1; y += 4) {
            g.fill(x, y, x + 1, Math.min(y1, y + 2), argb);
        }
    }

    private void renderNationBorderLayer(GuiGraphics g, List<RegionMesh> meshes) {
        int thickness = pixelsPerBlock >= 0.30D ? 2 : 1;
        for (RegionMesh rm : meshes) {
            for (BorderSegment seg : rm.nationBorders) {
                int x0 = Math.round(worldToScreenX(seg.x1()));
                int y0 = Math.round(worldToScreenY(seg.z1()));
                int x1 = Math.round(worldToScreenX(seg.x2()));
                int y1 = Math.round(worldToScreenY(seg.z2()));

                boolean highlighted = highlightedNationId != null && highlightedNationId.equals(seg.nationId());
                int borderRgb = highlighted ? 0xFFF3D98B : brighten(seg.colorRgb(), 28);
                int stroke = 0xEE000000 | borderRgb;

                if (seg.z1() == seg.z2()) {
                    int minX = Math.min(x0, x1);
                    int maxX = Math.max(minX + 1, Math.max(x0, x1));
                    if (maxX < 0 || minX > width || y0 < toolbarHeight - 2 || y0 > height - BOTTOM_BAR_H + 2) continue;
                    g.fill(minX, y0 - thickness / 2, maxX, y0 - thickness / 2 + thickness, stroke);
                } else {
                    int minY = Math.min(y0, y1);
                    int maxY = Math.max(minY + 1, Math.max(y0, y1));
                    if (x0 < -2 || x0 > width + 2 || maxY < toolbarHeight || minY > height - BOTTOM_BAR_H) continue;
                    g.fill(x0 - thickness / 2, minY, x0 - thickness / 2 + thickness, maxY, stroke);
                }
            }
        }
    }

    private void renderTownBorderLayer(GuiGraphics g, List<RegionMesh> meshes, int minBx, int minBz, int maxBx, int maxBz) {
        // Close-zoom 16x16 chunk grid (>= 0.65 px/block -> >= 10.4 px per chunk)
        if (pixelsPerBlock >= 0.65D) {
            int startCx = minBx >> 4;
            int endCx = maxBx >> 4;
            int startCz = minBz >> 4;
            int endCz = maxBz >> 4;
            if ((endCx - startCx) <= 220 && (endCz - startCz) <= 160) {
                for (int cx = startCx; cx <= endCx; cx++) {
                    int sx = Math.round(worldToScreenX(cx * 16));
                    if (sx >= 0 && sx < width) g.fill(sx, toolbarHeight, sx + 1, height - BOTTOM_BAR_H, 0x1EEDE6D5);
                }
                for (int cz = startCz; cz <= endCz; cz++) {
                    int sy = Math.round(worldToScreenY(cz * 16));
                    if (sy >= toolbarHeight && sy < height - BOTTOM_BAR_H) g.fill(0, sy, width, sy + 1, 0x1EEDE6D5);
                }
            }
        }

        // Municipal boundary lines (rendered at Regional & Close zoom, or when zoomed >= 0.08 px/block)
        if (pixelsPerBlock < 0.08D) return;
        for (RegionMesh rm : meshes) {
            for (BorderSegment seg : rm.townBorders) {
                int x0 = Math.round(worldToScreenX(seg.x1()));
                int y0 = Math.round(worldToScreenY(seg.z1()));
                int x1 = Math.round(worldToScreenX(seg.x2()));
                int y1 = Math.round(worldToScreenY(seg.z2()));
                int stroke = 0xAA000000 | darken(seg.colorRgb(), 24);

                if (seg.z1() == seg.z2()) {
                    int minX = Math.min(x0, x1);
                    int maxX = Math.max(minX + 1, Math.max(x0, x1));
                    if (maxX < 0 || minX > width || y0 < toolbarHeight || y0 > height - BOTTOM_BAR_H) continue;
                    g.fill(minX, y0, maxX, y0 + 1, stroke);
                } else {
                    int minY = Math.min(y0, y1);
                    int maxY = Math.max(minY + 1, Math.max(y0, y1));
                    if (x0 < 0 || x0 > width || maxY < toolbarHeight || minY > height - BOTTOM_BAR_H) continue;
                    g.fill(x0, minY, x0 + 1, maxY, stroke);
                }
            }
        }
    }

    private record ScreenBox(int x1, int y1, int x2, int y2) {
        boolean intersects(ScreenBox o) {
            return x1 < o.x2 && x2 > o.x1 && y1 < o.y2 && y2 > o.y1;
        }
    }

    private void renderSettlementLabelLayer(GuiGraphics g, ClientMapState state, int minBx, int minBz, int maxBx, int maxBz) {
        ServerMapSettings s = state.settings();
        int maxLabels = s.maxVisibleLabels();
        List<ScreenBox> occupied = new ArrayList<>();
        int placed = 0;
        var focused = state.label(highlightedTownId);
        if (focused != null && s.showTownNames() && drawTownLabel(g, state, focused, occupied, true)) placed++;

        // 1. Nation Names (World & Regional views; subtle header at Close view)
        if (s.showNationNames() && pixelsPerBlock <= 1.8D) {
            Map<UUID, NationBounds> nbMap = state.nationBounds();
            List<NationSummary> orderedNations = new ArrayList<>(state.nations());
            orderedNations.sort(Comparator.comparingInt(NationSummary::claimCount).reversed());

            for (NationSummary n : orderedNations) {
                if (placed >= maxLabels) break;
                NationBounds nb = nbMap.get(n.id());
                if (nb == null) continue;
                // In very far World View, hide tiny 1-chunk micro-nations only if overcrowded via collision
                int sx = Math.round(worldToScreenX(nb.labelBlockX()));
                int sy = Math.round(worldToScreenY(nb.labelBlockZ()));
                if (sx < 20 || sx > width - 20 || sy < toolbarHeight + 10 || sy > height - BOTTOM_BAR_H - 10) continue;

                String text = n.name().toUpperCase(Locale.ROOT);
                if(showIdeologies && !n.ideology().isEmpty()) text += " / "+n.ideology().replace('_',' ')+(n.electionActive()?" [V]":"");
                float scale = pixelsPerBlock < 0.15D ? 1.15f : 1.0f;
                int tw = Math.round(font.width(text) * scale) + 8;
                int th = Math.round(10 * scale) + 4;
                ScreenBox box = new ScreenBox(sx - tw / 2, sy - th / 2, sx + tw / 2, sy + th / 2);
                if (collides(box, occupied)) continue;

                occupied.add(box);
                placed++;
                nationLabelBoxes.add(new LabelHitBox(box.x1(), box.y1(), box.x2(), box.y2(), n.id()));

                g.pose().pushPose();
                g.pose().translate(sx, sy - (4 * scale), 0f);
                g.pose().scale(scale, scale, 1f);
                int labelW = font.width(text);
                g.fill(-labelW / 2 - 3, -2, labelW / 2 + 3, 9, 0x9912181B);
                g.fill(-labelW / 2 - 3, 8, labelW / 2 + 3, 9, 0xCC000000 | (showIdeologies && !n.ideology().isEmpty()?ideologyColor(n.ideology()):n.colorRgb()));
                g.drawString(font, text, -labelW / 2, 0, CREAM, true);
                g.pose().popPose();
            }
        }

        cityHits.clear();
        if (!s.showTownNames()) return;
        int minimum = pixelsPerBlock < 0.10 ? 5 : pixelsPerBlock < 0.75 ? 3 : 1;
        for (var label : state.labels()) {
            if (placed >= maxLabels || label.town().level() < minimum) break;
            if (label != focused && drawTownLabel(g, state, label, occupied, false)) placed++;
        }
        if(atlasVisible) for(var m:visibleCities){
            if(placed>=maxLabels) break;
            if(m.town()!=null) continue;
            int x=Math.round(worldToScreenX(m.x())),y=Math.round(worldToScreenY(m.z()));
            var box=new ScreenBox(x-3,y-5,x+font.width(m.name())+7,y+8);
            if(x<0 || box.x2()>width || y<toolbarHeight+6 || y>=height-BOTTOM_BAR_H-8 || collides(box,occupied)) continue;
            occupied.add(box);cityHits.put(box,m);placed++;
            int color=m.status().equals("Available")?0xffb4bab8:0xffcf807a;
            g.fill(x-1,y-1,x+2,y+2,color);g.drawString(font,m.name(),x+5,y-4,color,true);
        }
    }

    private static final int[] LEVEL_COLORS = {0, 0xffa5aaad, 0xffb8deb0, 0xffead69b, 0xffffb55a, 0xffffdc60};
    private boolean drawTownLabel(GuiGraphics g, ClientMapState state, ClientMapState.TownLabel label,
                                  List<ScreenBox> occupied, boolean focused) {
        var t = label.town();
        int sx = Math.round(worldToScreenX(t.homeBlockX())), sy = Math.round(worldToScreenY(t.homeBlockZ()));
        if (sx < 0 || sx > width || sy < toolbarHeight || sy >= height - BOTTOM_BAR_H - 15) return false;
        float scale = 0.58f + t.level() * 0.13f;
        Component caption = mapMode==TerritoryConfig.MapMode.POPULATION ? Component.literal(t.name()+" · "+(t.population()+t.npcPopulation())) : label.text();
        int lw = font.width(caption), tw = Math.round((lw+8)*scale);
        int left = Math.max(2,Math.min(width-tw-2,sx-tw/2)), top = sy+5;
        var box = new ScreenBox(left, top-2, left+tw, top+(int)Math.ceil(11*scale));
        if (collides(box, occupied)) return false;
        occupied.add(box);
        g.fill(sx-2,sy-2,sx+2,sy+2,isCapital(state,t)?GOLD:LEVEL_COLORS[t.level()]);
        g.pose().pushPose();
        g.pose().translate(left+tw/2f,top,0); g.pose().scale(scale,scale,1);
        g.fill(-lw/2-3,-1,(lw+1)/2+3,10,focused?0xee3a4038:0x99151b1c);
        if (t.level()>=4) {
            int radius=t.level()==5?2:1;
            for(int dx=-1;dx<=1;dx++) for(int dy=-1;dy<=1;dy++)
                if(dx!=0 || dy!=0) g.drawString(font,caption,-lw/2+dx*radius,dy*radius,0xff322819,false);
        }
        g.drawString(font,caption,-lw/2,0,LEVEL_COLORS[t.level()],t.level()>1 && t.level()<4);
        if(focused) g.fill(-lw/2-2,9,(lw+1)/2+2,10,GOLD);
        g.pose().popPose();
        return true;
    }

    private void renderPlayerLocationLayer(GuiGraphics g, ClientMapState state) {
        if (markerBlockX != null && markerBlockZ != null && highlightTicks > 0) {
            int mx = Math.round(worldToScreenX(markerBlockX));
            int my = Math.round(worldToScreenY(markerBlockZ));
            drawClippedRectOutline(g, mx - 6, my - 6, mx + 7, my + 7, 1, GOLD);
            g.fill(mx - 1, my - 9, mx + 2, my + 10, 0xAAFFE082);
            g.fill(mx - 9, my - 1, mx + 10, my + 2, 0xAAFFE082);
        }

        if (coordPopupOpen || popupTownId != null) {
            int rx = Math.round(worldToScreenX(popupCoordX + 0.5D));
            int ry = Math.round(worldToScreenY(popupCoordZ + 0.5D));
            if (rx >= -8 && rx <= width + 8 && ry >= toolbarHeight - 8 && ry <= height - BOTTOM_BAR_H + 8) {
                drawClippedRectOutline(g, rx - 4, ry - 4, rx + 5, ry + 5, 1, GOLD);
                g.fill(rx - 1, ry - 6, rx + 2, ry + 7, 0xBBFFE082);
                g.fill(rx - 6, ry - 1, rx + 7, ry + 2, 0xBBFFE082);
            }
        }

        if (minecraft == null || minecraft.player == null) return;
        if (!minecraft.player.level().dimension().location().equals(state.calibration().dimension())) return;

        int px = Math.round(worldToScreenX(minecraft.player.getX()));
        int py = Math.round(worldToScreenY(minecraft.player.getZ()));
        if (px < -10 || px > width + 10 || py < toolbarHeight - 10 || py > height - BOTTOM_BAR_H + 10) return;

        // Crisp tactical player locator emblem
        g.fill(px - 4, py - 4, px + 5, py + 5, 0xFF101619);
        g.renderOutline(px - 4, py - 4, 9, 9, GOLD);
        g.fill(px - 2, py - 2, px + 3, py + 3, 0xFF63E2B7);
    }

    private void renderTopAndBottomChrome(GuiGraphics g, int mx, int my, ClientMapState state) {
        // Top toolbar background
        g.fill(0, 0, width, toolbarHeight, TOP_BAR_BG);
        g.fill(0, toolbarHeight - 1, width, toolbarHeight, BORDER);

        // Bottom telemetry bar
        int by = height - BOTTOM_BAR_H;
        g.fill(0, by, width, height, BOTTOM_BAR_BG);
        g.fill(0, by, width, by + 1, BORDER);

        int wx = (int) Math.floor(screenToWorldX(mx));
        int wz = (int) Math.floor(screenToWorldZ(my));
        int cx = wx >> 4;
        int cz = wz >> 4;

        String tier = pixelsPerBlock < 0.12D ? tr("zoom_world").getString()
                : pixelsPerBlock < 0.75D ? tr("zoom_regional").getString()
                : tr("zoom_close").getString();
        String geo = state.calibration().formatGeo(wx, wz);
        String leftInfo = String.format(Locale.ROOT, "X: %d  Z: %d  [%d, %d]%s  •  1:%d  •  %s",
                wx, wz, cx, cz,
                geo.isEmpty() ? "" : "  (" + geo + ")",
                state.calibration().scale(),
                tier);
        g.drawString(font, leftInfo, 8, by + 5, CREAM, false);

        // Hovered territory indicator on the right
        if (my >= toolbarHeight && my < by) {
            TownSummary hovered = state.townAtChunk(cx, cz);
            String rightInfo;
            int rightCol = MUTED;
            if (hovered != null) {
                NationSummary nat = state.nation(hovered.nationId());
                rightInfo = nat != null ? (nat.name() + " — " + hovered.name()) : hovered.name();
                rightCol = GOLD;
            } else {
                rightInfo = tr("unclaimed_land").getString();
            }
            g.drawString(font, rightInfo, width - font.width(rightInfo) - 8, by + 5, rightCol, false);
        }

        // Search box frame if open
        if (searchBox != null) {
            int bx = searchBox.getX() - 4;
            int sy = searchBox.getY() - 3;
            int bw = searchBox.getWidth() + 8;
            g.fill(bx, sy, bx + bw, sy + 18, 0xF0182023);
            g.renderOutline(bx, sy, bw, 18, GOLD);
        }
    }

    private void renderSearchDropdown(GuiGraphics g, int mx, int my) {
        if (searchBox == null || searchText.isBlank()) return;
        int bx = searchBox.getX() - 4;
        int by = searchBox.getY() + 16;
        int bw = searchBox.getWidth() + 8;

        if (searchResults.isEmpty()) {
            g.fill(bx, by, bx + bw, by + 18, CARD_BG);
            g.renderOutline(bx, by, bw, 18, BORDER);
            g.drawString(font, tr("no_results"), bx + 6, by + 5, MUTED, false);
            return;
        }

        int rowH = 18;
        int totalH = searchResults.size() * rowH + 2;
        g.fill(bx, by, bx + bw, by + totalH, CARD_BG);
        g.renderOutline(bx, by, bw, totalH, BORDER);

        for (int i = 0; i < searchResults.size(); i++) {
            SearchHit hit = searchResults.get(i);
            int ry = by + 1 + i * rowH;
            boolean hov = mx >= bx && mx < bx + bw && my >= ry && my < ry + rowH;
            if (hov) g.fill(bx + 1, ry, bx + bw - 1, ry + rowH, 0xFF334042);
            String badge = switch (hit.kind()) {
                case NATION -> "[N] ";
                case TOWN -> "[T] ";
                default -> "[⌖] ";
            };
            String left = font.plainSubstrByWidth(badge + hit.primary(), bw - 80);
            g.drawString(font, left, bx + 5, ry + 5, hit.kind() == FocusKind.NATION ? GOLD : CREAM, false);
            if (!hit.secondary().isEmpty()) {
                String right = font.plainSubstrByWidth(hit.secondary(), 72);
                g.drawString(font, right, bx + bw - font.width(right) - 5, ry + 5, MUTED, false);
            }
        }
    }

    private record PopupActionSpec(String label, int bg, int hoverBg, int border, int hoverBorder, int textCol,
                                   boolean enabled, boolean isViewTown, boolean isOpTp, Runnable action) {}

    private String formatTravelButtonLabel(boolean national, boolean ready, String rawLabel, boolean enabled) {
        String statusText;
        if (!ready || rawLabel == null || rawLabel.isEmpty()) {
            statusText = "…";
        } else if (rawLabel.equals("DOMESTIC · FREE")) {
            statusText = tr("travel_status_domestic_free").getString();
        } else if (rawLabel.equals("PUBLIC · FREE")) {
            statusText = tr("travel_status_public_free").getString();
        } else if (rawLabel.startsWith("PUBLIC · ")) {
            statusText = Component.translatable("hn.map.travel_status_public_paid", rawLabel.substring("PUBLIC · ".length())).getString();
        } else if (rawLabel.equals("PRIVATE")) {
            statusText = tr("travel_status_private").getString();
        } else if (rawLabel.equals("NO SPAWN")) {
            statusText = tr("travel_status_no_spawn").getString();
        } else if (rawLabel.equals("OUTLAWED")) {
            statusText = tr("travel_status_outlawed").getString();
        } else if (rawLabel.startsWith("BLOCKED")) {
            statusText = tr("travel_status_war").getString();
        } else {
            statusText = rawLabel;
        }
        String key = enabled
                ? (national ? "hn.map.travel_nation" : "hn.map.travel_town")
                : (national ? "hn.map.travel_nation_disabled" : "hn.map.travel_town_disabled");
        return Component.translatable(key, statusText).getString();
    }

    private void drawPairRow(GuiGraphics g, int x, int y, int innerW, String left, int leftColor, String right, int rightColor) {
        String r = font.plainSubstrByWidth(right, Math.max(40, innerW / 2 + 16));
        int rw = font.width(r);
        String l = font.plainSubstrByWidth(left, Math.max(24, innerW - rw - 8));
        g.drawString(font, l, x, y, leftColor, false);
        g.drawString(font, r, x + innerW - rw, y, rightColor, false);
    }

    private void renderTownPopup(GuiGraphics g, int mx, int my, ClientMapState state) {
        townPopupButtons.clear();
        if (popupTownId == null || !state.settings().enableTownInfoPopup()) return;
        TownSummary town = state.town(popupTownId);
        if (town == null) {
            popupTownId = null;
            return;
        }

        NationSummary nation = state.nation(town.nationId());
        boolean capital = nation != null && nation.capitalTownId().equals(town.id());
        String nationHeader = nation != null
                ? nation.name().toUpperCase(Locale.ROOT)
                : tr("independent_header").getString().toUpperCase(Locale.ROOT);
        int headerColor = state.territoryColor(town);

        String townTitle = (capital ? "★ " : "") + town.name().toUpperCase(Locale.ROOT);
        String lineMayor = Component.translatable("hn.map.popup_mayor", town.mayorName()).getString();
        String linePop = Component.translatable("hn.map.demographics",
                town.population(), town.npcPopulation(), town.population() + town.npcPopulation(),
                town.housingCapacity(),
                String.format(Locale.ROOT, "%.1f", (town.population() + town.npcPopulation()) / (double) Math.max(1, town.claimCount()))
        ).getString();
        String lineLand = Component.translatable("hn.map.popup_territory",
                town.claimCount(), TerritoryConfig.claimLimitForLevel(town.level())).getString();
        Component statusVal = nation == null ? tr("status_independent") : (capital ? tr("status_capital") : tr("status_member"));
        String lineStatus = Component.translatable("hn.map.popup_status", statusVal).getString();

        Component development = Component.translatable("hn.panel.level_" + town.level());
        Component score = town.score() < 0 ? Component.translatable("hn.panel.unevaluated") : Component.literal(town.score() + "/100");
        Component rating = town.rating() == 0 ? Component.translatable("hn.panel.unrated")
                : Component.literal(dev.zeorez.historicalnations.core.CityEvaluation.stars(town.rating()));
        String lineDev = Component.translatable("hn.panel.map_level", development, town.level()).getString();
        String lineScore = Component.translatable("hn.panel.map_score", score).getString();
        String lineRating = Component.translatable("hn.panel.final_rating", rating).getString();

        var marketInfo = state.townMarket(town.id());
        int activeShops = marketInfo == null ? 0 : marketInfo.activeShops();
        long marketTxs = marketInfo == null ? 0L : marketInfo.totalTransactions();
        int shopDistricts = marketInfo == null ? 0 : marketInfo.shoppingDistricts();
        String lineActiveShops = Component.translatable("hn.map.popup_active_shops", activeShops).getString();
        String lineMarketTx = Component.translatable("hn.map.popup_market_tx", marketTxs).getString();
        String lineShopDistricts = Component.translatable("hn.map.popup_shop_districts", shopDistricts).getString();

        var occ = state.occupationAtChunk(popupCoordX >> 4, popupCoordZ >> 4);
        String lineOccNation = null;
        String lineOccStatus = null;
        String lineOccWar = null;
        popupWarId = null;
        if (occ != null) {
            NationSummary occNat = state.nation(occ.occupyingNationId());
            String occNatName = occNat != null ? occNat.name() : "?";
            lineOccNation = Component.translatable("hn.map.popup_occupying_nation", occNatName).getString();
            lineOccStatus = Component.translatable("hn.map.popup_occ_status").getString();
            lineOccWar = Component.translatable("hn.map.popup_war_info", occ.warTitle()).getString();
            popupWarId = occ.warId();
        }

        boolean canEval = minecraft != null && minecraft.player != null && minecraft.player.hasPermissions(4);
        boolean canTp = isOpPlayer();
        boolean showPeaceBtn = popupWarId != null;
        boolean hasParliament = nation != null && nation.totalSeats() > 0;
        boolean hasRulingParty = nation != null && !nation.rulingPartyId().isEmpty();

        String viewBtnLabel = tr("view_town").getString();
        String marketBtnLabel = tr("view_market").getString();
        String parlBtnLabel = Component.translatable("hn.map.view_parliament").getString();
        String peaceBtnLabel = Component.translatable("hn.war.peace_btn").getString();
        String evalBtnLabel = Component.translatable("hn.panel.evaluate_city").getString();
        String opTpLabel = "✦ " + tr("teleport_here").getString();

        boolean readyTravel = travelStatus != null && town.id().equals(travelStatus.town());
        boolean allowTownTravel = readyTravel && travelStatus.allowTown();
        String townTravelLabel = formatTravelButtonLabel(false, readyTravel, readyTravel ? travelStatus.townLabel() : null, allowTownTravel);
        boolean hasNationTravel = town.nationId() != null;
        boolean allowNationTravel = hasNationTravel && readyTravel && travelStatus.allowNation();
        String nationTravelLabel = hasNationTravel
                ? formatTravelButtonLabel(true, readyTravel, readyTravel ? travelStatus.nationLabel() : null, allowNationTravel)
                : "";

        // Build 2-column dossier/management button group & full-width teleport/travel button group
        List<PopupActionSpec> gridBtns = new ArrayList<>();
        gridBtns.add(new PopupActionSpec(viewBtnLabel, 0xFF2B3538, 0xFF425150, BORDER, GOLD, GOLD,
                true, true, false, () -> PoliticalScreen.openDossier(View.TOWN, town.id(), this)));
        gridBtns.add(new PopupActionSpec(marketBtnLabel, 0xFF312E22, 0xFF47422E, BORDER, GOLD, GOLD,
                true, false, false, () -> PoliticalScreen.openDossier(View.TOWN_MARKET, town.id(), this)));
        if (hasParliament) {
            gridBtns.add(new PopupActionSpec(parlBtnLabel, 0xFF253038, 0xFF3A4954, BORDER, GOLD, GOLD,
                    true, false, false, () -> dev.zeorez.historicalnations.parliament.ParliamentNetwork.sendToServer(
                            new dev.zeorez.historicalnations.parliament.ParliamentNetwork.RequestOpenPacket(town.nationId(), 0, null))));
        }
        if (showPeaceBtn) {
            UUID warId = popupWarId;
            gridBtns.add(new PopupActionSpec(peaceBtnLabel, 0xFF392826, 0xFF4B3735, 0xFFB85A4F, GOLD, GOLD,
                    true, false, false, () -> PeaceTreatyScreen.requestOpen(warId, this)));
        }
        if (canEval) {
            gridBtns.add(new PopupActionSpec(evalBtnLabel, 0xFF474232, 0xFF56503C, BORDER, GOLD, GOLD,
                    true, false, false, () -> CityEvaluationScreen.openTown(town.id(), this)));
        }

        List<PopupActionSpec> teleportBtns = new ArrayList<>();
        teleportBtns.add(new PopupActionSpec(
                townTravelLabel,
                allowTownTravel ? 0xFF1F3830 : 0xFF22282B,
                allowTownTravel ? 0xFF2C4F43 : 0xFF22282B,
                allowTownTravel ? 0xFF52C9A2 : BORDER,
                allowTownTravel ? 0xFF7DF2CB : BORDER,
                allowTownTravel ? 0xFF9DF5D6 : MUTED,
                allowTownTravel, false, false,
                allowTownTravel ? () -> {
                    popupTownId = null;
                    coordPopupOpen = false;
                    if (minecraft != null && minecraft.player != null) {
                        minecraft.setScreen(null);
                        minecraft.player.connection.sendCommand("town spawn visit " + town.id());
                    }
                } : null
        ));
        if (hasNationTravel) {
            UUID natId = town.nationId();
            teleportBtns.add(new PopupActionSpec(
                    nationTravelLabel,
                    allowNationTravel ? 0xFF1F3830 : 0xFF22282B,
                    allowNationTravel ? 0xFF2C4F43 : 0xFF22282B,
                    allowNationTravel ? 0xFF52C9A2 : BORDER,
                    allowNationTravel ? 0xFF7DF2CB : BORDER,
                    allowNationTravel ? 0xFF9DF5D6 : MUTED,
                    allowNationTravel, false, false,
                    allowNationTravel ? () -> {
                        popupTownId = null;
                        coordPopupOpen = false;
                        if (minecraft != null && minecraft.player != null) {
                            minecraft.setScreen(null);
                            minecraft.player.connection.sendCommand("nation spawn visit " + natId);
                        }
                    } : null
            ));
        }
        if (canTp) {
            int tx = popupCoordX, tz = popupCoordZ;
            teleportBtns.add(new PopupActionSpec(
                    opTpLabel,
                    0xFF224236, 0xFF305C4B, 0xFF63E2B7, GOLD, 0xFFA6F7DA,
                    true, false, true, () -> triggerOpTeleport(tx, tz)
            ));
        }

        int maxGridLabelW = gridBtns.stream().mapToInt(b -> font.width(b.label())).max().orElse(80);
        int maxTpLabelW = teleportBtns.stream().mapToInt(b -> font.width(b.label())).max().orElse(120);
        int contentW = Math.max(244, Math.max(
                maxGridLabelW * 2 + 28,
                Math.max(maxTpLabelW + 22, Math.max(
                        font.width(nationHeader) + 38,
                        Math.max(font.width(townTitle) + font.width(lineStatus) + 46,
                                Math.max(font.width(lineMayor) + font.width(lineLand) + 24,
                                        font.width(lineDev) + font.width(lineScore) + 24))
                ))
        ));
        if (occ != null) {
            contentW = Math.max(contentW, Math.max(font.width(lineOccNation), font.width(lineOccWar)) + 18);
        }

        popupW = Math.min(Math.max(180, width - 16), Math.min(292, contentW));
        popupHeaderH = 18;

        int gridRows = (gridBtns.size() + 1) / 2;
        int btnH = 15;
        int btnRowStep = 17;

        int infoEndY = popupHeaderH + 4 + 13 // town title row
                + 45 // divider + 4 core/dev rows (mayor/land, pop, dev/score, rating)
                + 24 // divider + 2 market rows (shops/tx, districts)
                + (hasRulingParty ? 16 : 0)
                + (hasParliament ? 24 : 0)
                + (occ != null ? 35 : 0);

        int buttonsBlockH = gridRows * btnRowStep + 3 + teleportBtns.size() * btnRowStep;
        popupH = infoEndY + 3 + buttonsBlockH + 4;

        // Auto-fit scale fallback so 3x (or 4x) GUI scale on any window resolution never clips bottom teleport buttons
        int availW = Math.max(140, width - 12);
        int availH = Math.max(110, height - toolbarHeight - BOTTOM_BAR_H - 8);
        popupScale = Math.min(1.0f, Math.min((float) availW / (float) popupW, (float) availH / (float) popupH));

        int scaledW = Math.round(popupW * popupScale);
        int scaledH = Math.round(popupH * popupScale);

        int clampedX = Math.max(6, Math.min(width - scaledW - 6, popupX));
        int clampedY = Math.max(toolbarHeight + 4, Math.min(height - BOTTOM_BAR_H - scaledH - 4, popupY));
        popupX = clampedX;
        popupY = clampedY;

        double lx = (mx - popupX) / popupScale;
        double ly = (my - popupY) / popupScale;
        int innerX = 6;
        int innerW = popupW - 12;

        g.pose().pushPose();
        g.pose().translate(popupX, popupY, 0.0f);
        if (popupScale != 1.0f) {
            g.pose().scale(popupScale, popupScale, 1.0f);
        }

        // Drop shadow + card body
        g.fill(3, 3, popupW + 3, popupH + 3, 0x88000000);
        g.fill(0, 0, popupW, popupH, CARD_BG);

        // Top Nation Header Bar (clickable when town belongs to a nation)
        boolean hoverHeader = nation != null && lx >= 0 && lx < popupW && ly >= 0 && ly < popupHeaderH;
        int bannerBg = 0xFF000000 | (hoverHeader ? brighten(headerColor, 20) : darken(headerColor, 15));
        g.fill(1, 1, popupW - 1, popupHeaderH, bannerBg);
        g.fill(1, popupHeaderH, popupW - 1, popupHeaderH + 1, GOLD);
        g.renderOutline(0, 0, popupW, popupH, BORDER);

        int nationInset = FlagRenderer.draw(g, true, town.nationId(), 5, 3, 19, 12) ? 22 : 0;
        int townInset = FlagRenderer.draw(g, false, town.id(), 5, popupHeaderH + 3, 19, 12) ? 22 : 0;
        String trimmedHeader = font.plainSubstrByWidth(nationHeader, popupW - 10 - nationInset);
        g.drawString(font, trimmedHeader, innerX + nationInset, 5, CREAM, true);

        int ty = popupHeaderH + 5;
        drawPairRow(g, innerX + townInset, ty, innerW - townInset, townTitle, LEVEL_COLORS[town.level()], lineStatus, MUTED);
        ty += 12;

        // Core & Development block (4 compact rows)
        g.fill(innerX, ty, innerX + innerW, ty + 1, 0x5571654C);
        ty += 2;
        drawPairRow(g, innerX, ty, innerW, lineMayor, CREAM, lineLand, 0xFFC7D3D4);
        ty += 11;
        g.drawString(font, font.plainSubstrByWidth(linePop, innerW), innerX, ty, 0xFFC7D3D4, false);
        ty += 11;
        drawPairRow(g, innerX, ty, innerW, lineDev, CREAM, lineScore, CREAM);
        ty += 11;
        g.drawString(font, font.plainSubstrByWidth(lineRating, innerW), innerX, ty, GOLD, false);
        ty += 10;

        // Market block (2 compact rows)
        g.fill(innerX, ty, innerX + innerW, ty + 1, 0x5571654C);
        ty += 2;
        drawPairRow(g, innerX, ty, innerW, lineActiveShops, activeShops > 0 ? 0xFF78D996 : MUTED, lineMarketTx, CREAM);
        ty += 11;
        g.drawString(font, font.plainSubstrByWidth(lineShopDistricts, innerW), innerX, ty, GOLD, false);
        ty += 11;

        if (hasRulingParty) {
            g.fill(innerX, ty, innerX + innerW, ty + 1, 0x5571654C);
            ty += 2;
            String rPid = nation.rulingPartyId();
            String rHex = ClientPartyLogoCache.INSTANCE.resolveCurrentColorHex(rPid, nation.rulingPartyColor());
            int rRgb = dev.zeorez.historicalnations.party.PartyColorUtil.parseRgb(rHex, GOLD);
            PartyLogoRenderer.drawPartyLogoOrFallback(g, font, null, rPid, nation.rulingPartyLogoHash(),
                    nation.ideology(), nation.rulingPartyName(), rHex,
                    innerX, ty, 12,
                    dev.zeorez.historicalnations.core.PoliticsConfig.showLogosInNationInfo()
                            && dev.zeorez.historicalnations.core.PoliticsConfig.customLogosEnabled());
            g.drawString(font, font.plainSubstrByWidth(nation.rulingPartyName() + " (" + rHex + ")", innerW - 16),
                    innerX + 15, ty + 2,
                    dev.zeorez.historicalnations.party.PartyColorUtil.readableLabelOnDark(rRgb), false);
            ty += 14;
        }

        if (hasParliament) {
            g.fill(innerX, ty, innerX + innerW, ty + 1, 0x5571654C);
            ty += 2;
            String govLine = (nation.governmentType().isEmpty() ? "PARLIAMENT" : nation.governmentType().replace('_', ' '))
                    + (nation.ideology().isEmpty() ? "" : " · " + nation.ideology());
            String pmLine = "PM: " + (nation.primeMinisterName().isEmpty() ? nation.leaderName() : nation.primeMinisterName());
            String seatLine = "Parliament: " + nation.govSeats() + "/" + nation.totalSeats()
                    + (nation.coalitionSummary().isEmpty() ? "" : " (" + nation.coalitionSummary() + ")");
            g.drawString(font, font.plainSubstrByWidth(govLine, innerW), innerX, ty, GOLD, false);
            ty += 11;
            drawPairRow(g, innerX, ty, innerW, pmLine, CREAM, seatLine, 0xFF9AC5E8);
            ty += 11;
        }

        if (occ != null) {
            g.fill(innerX, ty, innerX + innerW, ty + 1, 0x66C44536);
            ty += 2;
            g.drawString(font, font.plainSubstrByWidth(lineOccStatus, innerW), innerX, ty, 0xFFFF7A6B, false);
            ty += 11;
            g.drawString(font, font.plainSubstrByWidth(lineOccNation, innerW), innerX, ty, GOLD, false);
            ty += 11;
            g.drawString(font, font.plainSubstrByWidth(lineOccWar, innerW), innerX, ty, MUTED, false);
            ty += 11;
        }

        int btnY = ty + 3;
        int colGap = 4;
        int halfW = (innerW - colGap) / 2;
        teleportBtnW = 0;
        teleportBtnH = 0;

        // Group A: 2-column Dossier & Management grid
        for (int i = 0; i < gridBtns.size(); i++) {
            PopupActionSpec spec = gridBtns.get(i);
            boolean lastSingle = (i == gridBtns.size() - 1) && (i % 2 == 0);
            int col = i % 2;
            int bx = lastSingle ? innerX : (col == 0 ? innerX : innerX + halfW + colGap);
            int bw = lastSingle ? innerW : (col == 0 ? halfW : innerW - halfW - colGap);
            int by = btnY + (i / 2) * btnRowStep;

            boolean hov = spec.enabled() && lx >= bx && lx < bx + bw && ly >= by && ly < by + btnH;
            g.fill(bx, by, bx + bw, by + btnH, hov ? spec.hoverBg() : spec.bg());
            g.renderOutline(bx, by, bw, btnH, hov ? spec.hoverBorder() : spec.border());
            g.drawCenteredString(font, font.plainSubstrByWidth(spec.label(), bw - 6), bx + bw / 2, by + 4, spec.textCol());

            townPopupButtons.add(new PopupBtn(bx, by, bw, btnH, spec.action()));
            if (spec.isViewTown()) {
                viewTownBtnX = popupX + Math.round(bx * popupScale);
                viewTownBtnY = popupY + Math.round(by * popupScale);
                viewTownBtnW = Math.max(1, Math.round(bw * popupScale));
                viewTownBtnH = Math.max(1, Math.round(btnH * popupScale));
            }
        }

        // Subtle separator before Teleport / Travel section
        int tpStartY = btnY + gridRows * btnRowStep + 3;
        g.fill(innerX, tpStartY - 2, innerX + innerW, tpStartY - 1, 0x5552C9A2);

        // Group B: Prominent full-width Teleport / Travel buttons
        for (int i = 0; i < teleportBtns.size(); i++) {
            PopupActionSpec spec = teleportBtns.get(i);
            int bx = innerX;
            int bw = innerW;
            int by = tpStartY + i * btnRowStep;

            boolean hov = spec.enabled() && lx >= bx && lx < bx + bw && ly >= by && ly < by + btnH;
            g.fill(bx, by, bx + bw, by + btnH, hov ? spec.hoverBg() : spec.bg());
            g.renderOutline(bx, by, bw, btnH, hov ? spec.hoverBorder() : spec.border());
            g.drawCenteredString(font, font.plainSubstrByWidth(spec.label(), bw - 8), bx + bw / 2, by + 4, spec.textCol());

            townPopupButtons.add(new PopupBtn(bx, by, bw, btnH, spec.action()));
            if (spec.isOpTp()) {
                teleportBtnX = popupX + Math.round(bx * popupScale);
                teleportBtnY = popupY + Math.round(by * popupScale);
                teleportBtnW = Math.max(1, Math.round(bw * popupScale));
                teleportBtnH = Math.max(1, Math.round(btnH * popupScale));
            }
        }

        g.pose().popPose();
    }

    private void renderAtlasTargets(GuiGraphics g){
        if(zone!=null){
            int cx=Math.round(worldToScreenX(zone.x())),cy=Math.round(worldToScreenY(zone.z()));
            int r=Math.max(1,(int)Math.ceil(zone.radius()*pixelsPerBlock));
            if(!zone.boundary().isEmpty()) renderZoneBoundary(g,zone.boundary(),cy-r,cy+r);
            else for(int dy=-r;dy<=r;dy++){
                int dx=(int)Math.sqrt(r*r-dy*dy);g.fill(cx-dx,cy+dy,cx+dx+1,cy+dy+1,0x5537ae72);
                if((dy&3)<2){
                    g.fill(cx-dx,cy+dy,cx-dx+1,cy+dy+1,0xff64c98e);
                    g.fill(cx+dx,cy+dy,cx+dx+1,cy+dy+1,0xff64c98e);
                }
            }
            g.renderOutline(cx-2,cy-2,5,5,GOLD);
        }
        if(waypoint!=null && minecraft.player!=null){
            int x=Math.round(worldToScreenX(waypoint.x())),y=Math.round(worldToScreenY(waypoint.z()));
            g.renderOutline(x-4,y-4,9,9,GOLD);
            double dx=waypoint.x()-minecraft.player.getX(),dz=waypoint.z()-minecraft.player.getZ();
            String direction=(dz<0?"N":"S")+(dx<0?"W":"E");
            g.drawString(font,waypoint.name()+"  "+(int)Math.hypot(dx,dz)+" blocks "+direction,6,height-BOTTOM_BAR_H-12,GOLD,true);
        }
    }
    private void renderZoneBoundary(GuiGraphics g,List<dev.zeorez.historicalnations.geography.SettlementAtlas.Vertex> vertices,int top,int bottom){
        int n=vertices.size();
        float[] xs=new float[n],ys=new float[n],crossings=new float[n];
        for(int i=0;i<n;i++){
            xs[i]=worldToScreenX(vertices.get(i).x());
            ys[i]=worldToScreenY(vertices.get(i).z());
        }
        for(int y=Math.max(toolbarHeight,top);y<=Math.min(height-BOTTOM_BAR_H-1,bottom);y++){
            int count=0;
            for(int a=0,b=n-1;a<n;b=a++){
                if((ys[a]>y)!=(ys[b]>y)) crossings[count++]=xs[a]+(xs[b]-xs[a])*(y-ys[a])/(ys[b]-ys[a]);
            }
            java.util.Arrays.sort(crossings,0,count);
            for(int i=0;i+1<count;i+=2){
                int x0=(int)Math.floor(crossings[i]),x1=(int)Math.ceil(crossings[i+1]);
                g.fill(x0,y,x1,y+1,0x5537ae72);
                if((y&3)<2){g.fill(x0,y,x0+1,y+1,0xff64c98e);g.fill(x1,y,x1+1,y+1,0xff64c98e);}
            }
        }
    }
    private int atlasCardY(){return Math.max(toolbarHeight,height-BOTTOM_BAR_H-100);}
    private void renderAtlasCard(GuiGraphics g){
        g.drawString(font,(atlasVisible?"[✓] ":"[ ] ")+"Real world settlements",6,toolbarHeight+3,MUTED,true);
        if(searchVisible) g.drawString(font,"Filter: "+atlasFilter.name(),6,toolbarHeight+17,GOLD,true);
        if(atlasPopup==null) return;
        int y=atlasCardY();
        g.fill(4,y,Math.min(width-4,245),y+98,CARD_BG);
        g.drawString(font,"REAL WORLD SETTLEMENT",10,y+5,GOLD,false);
        g.drawString(font,atlasPopup.name()+" · "+atlasPopup.region(),10,y+18,CREAM,false);
        g.drawString(font,atlasPopup.status()+" | "+geoCost+" gold ingots",10,y+31,MUTED,false);
        g.drawString(font,"X "+atlasPopup.x()+"  Z "+atlasPopup.z()+"   r "+atlasPopup.radius(),10,y+44,MUTED,false);
        g.drawString(font,"[Show founding zone]    [Set waypoint]",10,y+60,GOLD,false);
        if(isOpPlayer()) g.drawString(font,"[Edit settlement]",10,y+78,GOLD,false);
    }
    private void renderCoordPopup(GuiGraphics g, int mx, int my, ClientMapState state) {
        if (!coordPopupOpen || popupTownId != null) return;
        if (!isOpPlayer()) {
            coordPopupOpen = false;
            return;
        }

        String header = tr("coord_header").getString().toUpperCase(Locale.ROOT);
        String lineCoords = String.format(Locale.ROOT, "X: %d   Z: %d", popupCoordX, popupCoordZ);
        String geo = state.calibration().formatGeo(popupCoordX, popupCoordZ);
        String lineSub = String.format(Locale.ROOT, "Chunk: [%d, %d]%s",
                popupCoordX >> 4, popupCoordZ >> 4, geo.isEmpty() ? "" : " • " + geo);
        String tpLabel = tr("teleport_here").getString();

        int contentW = Math.max(158, Math.max(
                font.width(header) + 16,
                Math.max(font.width(lineCoords) + 16, Math.max(font.width(lineSub) + 16, font.width(tpLabel) + 28))
        ));
        popupW = Math.min(250, contentW);
        popupH = 70;
        popupHeaderH = 18;

        int clampedX = Math.max(8, Math.min(width - popupW - 8, popupX));
        int clampedY = Math.max(toolbarHeight + 6, Math.min(height - BOTTOM_BAR_H - popupH - 6, popupY));
        popupX = clampedX;
        popupY = clampedY;

        g.fill(clampedX + 3, clampedY + 3, clampedX + popupW + 3, clampedY + popupH + 3, 0x88000000);
        g.fill(clampedX, clampedY, clampedX + popupW, clampedY + popupH, CARD_BG);
        g.fill(clampedX + 1, clampedY + 1, clampedX + popupW - 1, clampedY + popupHeaderH, 0xFF233036);
        g.fill(clampedX + 1, clampedY + popupHeaderH, clampedX + popupW - 1, clampedY + popupHeaderH + 1, GOLD);
        g.renderOutline(clampedX, clampedY, popupW, popupH, BORDER);

        g.drawString(font, font.plainSubstrByWidth(header, popupW - 12), clampedX + 6, clampedY + 5, GOLD, true);
        g.drawString(font, font.plainSubstrByWidth(lineCoords, popupW - 12), clampedX + 6, clampedY + popupHeaderH + 5, CREAM, false);
        g.drawString(font, font.plainSubstrByWidth(lineSub, popupW - 12), clampedX + 6, clampedY + popupHeaderH + 17, MUTED, false);

        teleportBtnX = clampedX + 6;
        teleportBtnY = clampedY + popupH - 21;
        teleportBtnW = popupW - 12;
        teleportBtnH = 16;
        boolean hovTp = mx >= teleportBtnX && mx < teleportBtnX + teleportBtnW
                && my >= teleportBtnY && my < teleportBtnY + teleportBtnH;
        g.fill(teleportBtnX, teleportBtnY, teleportBtnX + teleportBtnW, teleportBtnY + teleportBtnH,
                hovTp ? 0xFF2D4A3E : 0xFF21362E);
        g.renderOutline(teleportBtnX, teleportBtnY, teleportBtnW, teleportBtnH, hovTp ? 0xFF63E2B7 : GOLD);
        g.drawCenteredString(font, tpLabel, teleportBtnX + teleportBtnW / 2, teleportBtnY + 4, 0xFF8FF0CA);
    }

    private void renderFlagPopup(GuiGraphics g, int mx, int my, ClientMapState state) {
        if (selectedFlagId == null) return;
        dev.zeorez.historicalnations.war.WarModels.MapFlagOverlay flag = null;
        for (var f : state.activeFlags()) {
            if (f.flagId().equals(selectedFlagId)) {
                flag = f;
                break;
            }
        }
        if (flag == null) {
            selectedFlagId = null;
            return;
        }

        NationSummary attNat = state.nation(flag.attackingNationId());
        NationSummary defNat = state.nation(flag.defendingNationId());
        TownSummary targetTown = state.town(flag.targetTownId());

        String header = tr("flag_popup_header").getString().toUpperCase(Locale.ROOT);
        String lineAtt = Component.translatable("hn.map.flag_attacker", attNat != null ? attNat.name() : "?").getString();
        String lineDef = Component.translatable("hn.map.flag_defender",
                defNat != null ? defNat.name() : tr("independent_header").getString()).getString();
        String lineTown = Component.translatable("hn.map.flag_town", targetTown != null ? targetTown.name() : "?").getString();
        String lineChunk = Component.translatable("hn.map.flag_chunk", flag.chunkX(), flag.chunkZ()).getString();
        String lineProg = Component.translatable("hn.map.flag_progress", flag.progressPct(), flag.runState().name()).getString();
        String mmss = String.format(Locale.ROOT, "%02d:%02d", flag.remainingSeconds() / 60, flag.remainingSeconds() % 60);
        String lineRem = Component.translatable("hn.map.flag_remaining", mmss).getString();

        int maxLine = Math.max(font.width(header), Math.max(font.width(lineAtt),
                Math.max(font.width(lineDef), Math.max(font.width(lineTown), font.width(lineProg)))));
        flagPopupW = Math.min(250, Math.max(176, maxLine + 16));
        flagPopupH = 102;

        int cx = Math.max(8, Math.min(width - flagPopupW - 8, flagPopupX));
        int cy = Math.max(toolbarHeight + 6, Math.min(height - BOTTOM_BAR_H - flagPopupH - 6, flagPopupY));
        flagPopupX = cx;
        flagPopupY = cy;

        g.fill(cx + 3, cy + 3, cx + flagPopupW + 3, cy + flagPopupH + 3, 0x88000000);
        g.fill(cx, cy, cx + flagPopupW, cy + flagPopupH, CARD_BG);
        g.fill(cx + 1, cy + 1, cx + flagPopupW - 1, cy + 18, 0xFF471E1E);
        g.fill(cx + 1, cy + 18, cx + flagPopupW - 1, cy + 19, 0xFFFF5E5E);
        g.renderOutline(cx, cy, flagPopupW, flagPopupH, BORDER);

        g.drawString(font, font.plainSubstrByWidth(header, flagPopupW - 12), cx + 6, cy + 5, GOLD, true);
        int ty = cy + 23;
        g.drawString(font, font.plainSubstrByWidth(lineAtt, flagPopupW - 12), cx + 6, ty, 0xFFFF8F80, false);
        g.drawString(font, font.plainSubstrByWidth(lineDef, flagPopupW - 12), cx + 6, ty + 12, CREAM, false);
        g.drawString(font, font.plainSubstrByWidth(lineTown, flagPopupW - 12), cx + 6, ty + 24, CREAM, false);
        g.drawString(font, font.plainSubstrByWidth(lineChunk, flagPopupW - 12), cx + 6, ty + 36, MUTED, false);
        g.drawString(font, font.plainSubstrByWidth(lineProg, flagPopupW - 12), cx + 6, ty + 48, GOLD, false);
        g.drawString(font, font.plainSubstrByWidth(lineRem, flagPopupW - 12), cx + 6, ty + 60, 0xFF8FF0CA, false);
    }

    private void renderIndustryOverlayLayer(GuiGraphics g) {
        // 1. Industrial Plot semi-transparent amber/steel overlay (does not alter normal political fills outside Industry mode)
        for (long packed : industryPlotChunks) {
            int cx = net.minecraft.world.level.ChunkPos.getX(packed);
            int cz = net.minecraft.world.level.ChunkPos.getZ(packed);
            int sx0 = Math.round(worldToScreenX(cx * 16));
            int sz0 = Math.round(worldToScreenY(cz * 16));
            int sx1 = Math.round(worldToScreenX(cx * 16 + 16));
            int sz1 = Math.round(worldToScreenY(cz * 16 + 16));
            if (sx1 < 0 || sx0 > width || sz1 < toolbarHeight || sz0 > height - BOTTOM_BAR_H) continue;
            g.fill(sx0, sz0, Math.max(sx0 + 1, sx1), Math.max(sz0 + 1, sz1), 0x55D99B38);
            if (sx1 - sx0 >= 4 && sz1 - sz0 >= 4) {
                g.renderOutline(sx0, sz0, sx1 - sx0, sz1 - sz0, 0xAAE5C579);
            }
        }

        // 2. Factory & Cluster Markers (3-tier LOD: nation cluster -> town cluster -> individual factory)
        for (var m : industryMarkers) {
            int sx = Math.round(worldToScreenX(m.x()));
            int sy = Math.round(worldToScreenY(m.z()));
            if (sx < -16 || sx > width + 16 || sy < toolbarHeight - 16 || sy > height - BOTTOM_BAR_H + 16) continue;
            int color = industryStatusColor(m.status());
            if (m.count() > 1 || m.id() == null) {
                // Cluster badge
                String badge = String.valueOf(m.count());
                int bw = Math.max(14, font.width(badge) + 6);
                g.fill(sx - bw / 2, sy - 7, sx + bw / 2, sy + 7, 0xE6222B2E);
                g.renderOutline(sx - bw / 2, sy - 7, bw, 14, GOLD);
                g.drawCenteredString(font, badge, sx, sy - 4, GOLD);
                if (!m.name().isEmpty()) {
                    g.drawCenteredString(font, m.name(), sx, sy + 9, CREAM);
                }
            } else {
                // Individual factory icon (factory chimney + silhouette + 2-char sector tag)
                g.fill(sx - 6, sy - 3, sx + 6, sy + 5, 0xDD1A2124);
                g.fill(sx - 5, sy - 2, sx + 5, sy + 4, color);
                g.fill(sx - 4, sy - 7, sx - 2, sy - 1, color);
                g.fill(sx + 1, sy - 5, sx + 3, sy - 1, color);
                g.renderOutline(sx - 6, sy - 3, 12, 8, 0xFF14181A);
                String tag = sectorShortTag(m.sector());
                if (pixelsPerBlock >= 0.35D) {
                    g.drawCenteredString(font, tag, sx, sy + 6, CREAM);
                }
            }
        }
    }

    private void renderIndustryLegend(GuiGraphics g) {
        int lw = 148;
        int lh = 90;
        int lx = 6;
        int ly = height - BOTTOM_BAR_H - lh - (waypoint != null ? 18 : 6);
        g.fill(lx, ly, lx + lw, ly + lh, 0xE6181F22);
        g.renderOutline(lx, ly, lw, lh, BORDER);
        g.drawString(font, Component.translatable("hn.map.industry_legend"), lx + 6, ly + 5, GOLD, false);
        int ry = ly + 17;
        legendRow(g, lx + 6, ry, 0xFF7BC896, "ACTIVE"); ry += 11;
        legendRow(g, lx + 6, ry, 0xFFE5B869, "IDLE"); ry += 11;
        legendRow(g, lx + 6, ry, 0xFFB09A8C, "INACTIVE"); ry += 11;
        legendRow(g, lx + 6, ry, 0xFFE07A68, "SUSPENDED"); ry += 11;
        legendRow(g, lx + 6, ry, 0xFF96A4AA, "UNKNOWN"); ry += 12;
        legendRow(g, lx + 6, ry, 0xFFD99B38, Component.translatable("hn.map.industry_plot_swatch").getString());
    }

    private void legendRow(GuiGraphics g, int x, int y, int color, String label) {
        g.fill(x, y + 1, x + 8, y + 8, color);
        g.renderOutline(x, y + 1, 8, 7, 0xFF101416);
        g.drawString(font, label, x + 12, y, CREAM, false);
    }

    private void renderFactoryPopup(GuiGraphics g, int mx, int my) {
        if (popupFactory == null) return;
        IndustryMap.Marker m = popupFactory;
        factoryPopupW = 200;
        boolean hasCounts = m.employees() >= 0 && m.machines() >= 0;
        factoryPopupH = hasCounts ? 148 : 134;

        int cx = Math.max(8, Math.min(width - factoryPopupW - 8, factoryPopupX));
        int cy = Math.max(toolbarHeight + 6, Math.min(height - BOTTOM_BAR_H - factoryPopupH - 6, factoryPopupY));
        factoryPopupX = cx;
        factoryPopupY = cy;

        g.fill(cx + 3, cy + 3, cx + factoryPopupW + 3, cy + factoryPopupH + 3, 0x88000000);
        g.fill(cx, cy, cx + factoryPopupW, cy + factoryPopupH, CARD_BG);
        g.fill(cx + 1, cy + 1, cx + factoryPopupW - 1, cy + 18, 0xFF2B3538);
        g.fill(cx + 1, cy + 18, cx + factoryPopupW - 1, cy + 19, GOLD);
        g.renderOutline(cx, cy, factoryPopupW, factoryPopupH, BORDER);

        g.drawString(font, font.plainSubstrByWidth(m.name(), factoryPopupW - 12), cx + 6, cy + 5, GOLD, true);
        int ty = cy + 23;
        g.drawString(font, font.plainSubstrByWidth("Town: " + m.townName() + " (" + m.nationName() + ")", factoryPopupW - 12), cx + 6, ty, CREAM, false);
        ty += 12;
        g.drawString(font, font.plainSubstrByWidth("Sector: " + m.sector(), factoryPopupW - 12), cx + 6, ty, MUTED, false);
        ty += 12;
        g.drawString(font, font.plainSubstrByWidth("Owner: " + m.ownership() + " · " + m.ownerName(), factoryPopupW - 12), cx + 6, ty, CREAM, false);
        ty += 12;
        g.drawString(font, "Status: " + (m.status().isEmpty() ? "UNKNOWN" : m.status()), cx + 6, ty, industryStatusColor(m.status()), false);
        ty += 12;
        if (hasCounts) {
            g.drawString(font, "Staff: " + m.employees() + "  ·  Machines: " + m.machines(), cx + 6, ty, MUTED, false);
            ty += 14;
        }

        int btnX = cx + 8;
        int btnW = factoryPopupW - 16;
        factoryViewBtnY = ty + 2;
        boolean hovView = mx >= btnX && mx < btnX + btnW && my >= factoryViewBtnY && my < factoryViewBtnY + 16;
        g.fill(btnX, factoryViewBtnY, btnX + btnW, factoryViewBtnY + 16, hovView ? 0xFF47544D : 0xFF313C3D);
        g.renderOutline(btnX, factoryViewBtnY, btnW, 16, GOLD);
        g.drawCenteredString(font, Component.translatable("hn.map.view_factory"), btnX + btnW / 2, factoryViewBtnY + 4, GOLD);

        factoryWaypointBtnY = factoryViewBtnY + 20;
        boolean hovWp = mx >= btnX && mx < btnX + btnW && my >= factoryWaypointBtnY && my < factoryWaypointBtnY + 16;
        g.fill(btnX, factoryWaypointBtnY, btnX + btnW, factoryWaypointBtnY + 16, hovWp ? 0xFF47544D : 0xFF2B3537);
        g.renderOutline(btnX, factoryWaypointBtnY, btnW, 16, BORDER);
        g.drawCenteredString(font, Component.translatable("hn.map.set_waypoint"), btnX + btnW / 2, factoryWaypointBtnY + 4, CREAM);
    }

    private static int industryStatusColor(String status) {
        if (status == null) return 0xFF96A4AA;
        return switch (status) {
            case "ACTIVE", "@industry_active" -> 0xFF7BC896;
            case "IDLE", "@industry_idle", "PENDING_APPROVAL", "@industry_pending" -> 0xFFE5B869;
            case "INACTIVE", "@industry_inactive" -> 0xFFB09A8C;
            case "SUSPENDED", "@industry_suspended", "UNAPPROVED", "@industry_unapproved", "REJECTED", "@industry_rejected" -> 0xFFE07A68;
            default -> 0xFF96A4AA;
        };
    }

    private static String sectorShortTag(String sector) {
        if (sector == null || sector.isEmpty()) return "IN";
        return switch (sector) {
            case "HEAVY_INDUSTRY" -> "HV";
            case "METALLURGY" -> "MT";
            case "MINING_PROCESSING" -> "MN";
            case "FOOD_PROCESSING" -> "FD";
            case "TEXTILES" -> "TX";
            case "LUMBER_WOODWORK" -> "LM";
            case "CONSTRUCTION_MATERIALS" -> "CN";
            case "ENGINEERING_MACHINERY" -> "EN";
            case "CHEMICALS" -> "CH";
            case "RAIL_INFRASTRUCTURE" -> "RL";
            case "LOGISTICS_PACKAGING" -> "LG";
            default -> "GN";
        };
    }

    private boolean isOpPlayer() {
        return minecraft != null && minecraft.player != null && minecraft.player.hasPermissions(2);
    }

    private void renderHistoricalPoliticalLayer(GuiGraphics g, int minBx, int minBz, int maxBx, int maxBz) {
        ClientCalendarState cal = ClientCalendarState.INSTANCE;
        var snap = cal.historicalMapSnapshot();
        if (!cal.historicalMapHasData() || snap == null) {
            return;
        }
        String dim = ClientMapState.INSTANCE.calibration().dimension().toString();
        int minCx = minBx >> 4;
        int maxCx = maxBx >> 4;
        int minCz = minBz >> 4;
        int maxCz = maxBz >> 4;

        // Track historical nation & town centroids for readable labels
        Map<UUID, double[]> nationCentroids = new java.util.HashMap<>();
        Map<UUID, double[]> townCentroids = new java.util.HashMap<>();

        for (var e : snap.claims.entrySet()) {
            var ck = e.getKey();
            if (!ck.dimension().equals(dim)) continue;
            if (ck.x() < minCx - 1 || ck.x() > maxCx + 1 || ck.z() < minCz - 1 || ck.z() > maxCz + 1) continue;
            UUID townId = e.getValue();
            var town = snap.towns.get(townId);
            UUID nationId = town != null ? town.nationId : null;
            var nation = nationId != null ? snap.nations.get(nationId) : null;
            int rgb = nation != null ? (nation.colorRgb & 0xFFFFFF) : dev.zeorez.historicalnations.map.NationPalette.INDEPENDENT_COLOR;

            int x0 = Math.round(worldToScreenX(ck.x() * 16.0D));
            int z0 = Math.round(worldToScreenY(ck.z() * 16.0D));
            int x1 = Math.max(x0 + 1, Math.round(worldToScreenX((ck.x() + 1) * 16.0D)));
            int z1 = Math.max(z0 + 1, Math.round(worldToScreenY((ck.z() + 1) * 16.0D)));

            g.fill(x0, z0, x1, z1, 0x8A000000 | rgb);

            // Historical occupation tint if chunk was occupied on that date
            UUID occNat = snap.occupations.get(ck);
            if (occNat != null) {
                var occN = snap.nations.get(occNat);
                int occRgb = occN != null ? (occN.colorRgb & 0xFFFFFF) : 0xCC3333;
                g.fill(x0, z0, x1, z1, 0x66000000 | occRgb);
                if (x1 - x0 >= 4 && z1 - z0 >= 4) {
                    g.renderOutline(x0, z0, x1 - x0, z1 - z0, 0xDDFF5555);
                }
            }

            if (showNationBorders) {
                int borderCol = 0xEE000000 | ((Math.max(0, ((rgb >> 16) & 255) - 45) << 16)
                        | (Math.max(0, ((rgb >> 8) & 255) - 45) << 8)
                        | Math.max(0, (rgb & 255) - 45));
                if (!Objects.equals(nationId, historicalNationAt(snap, dim, ck.x(), ck.z() - 1))) g.fill(x0, z0, x1, z0 + 2, borderCol);
                if (!Objects.equals(nationId, historicalNationAt(snap, dim, ck.x(), ck.z() + 1))) g.fill(x0, z1 - 2, x1, z1, borderCol);
                if (!Objects.equals(nationId, historicalNationAt(snap, dim, ck.x() - 1, ck.z()))) g.fill(x0, z0, x0 + 2, z1, borderCol);
                if (!Objects.equals(nationId, historicalNationAt(snap, dim, ck.x() + 1, ck.z()))) g.fill(x1 - 2, z0, x1, z1, borderCol);
            }

            if (showTownBorders && x1 - x0 >= 3) {
                int tbCol = 0x77EDE6D5;
                if (!Objects.equals(townId, snap.claims.get(new dev.zeorez.historicalnations.chronicle.ChronicleModels.ChunkKey(dim, ck.x(), ck.z() - 1)))) g.fill(x0, z0, x1, z0 + 1, tbCol);
                if (!Objects.equals(townId, snap.claims.get(new dev.zeorez.historicalnations.chronicle.ChronicleModels.ChunkKey(dim, ck.x() - 1, ck.z())))) g.fill(x0, z0, x0 + 1, z1, tbCol);
            }

            double bx = ck.x() * 16.0D + 8.0D;
            double bz = ck.z() * 16.0D + 8.0D;
            if (nationId != null) {
                double[] acc = nationCentroids.computeIfAbsent(nationId, k -> new double[3]);
                acc[0] += bx; acc[1] += bz; acc[2] += 1.0D;
            }
            if (townId != null) {
                double[] acc = townCentroids.computeIfAbsent(townId, k -> new double[3]);
                acc[0] += bx; acc[1] += bz; acc[2] += 1.0D;
            }
        }

        // Draw historical nation labels
        for (var e : nationCentroids.entrySet()) {
            var n = snap.nations.get(e.getKey());
            if (n == null || e.getValue()[2] <= 0) continue;
            int sx = Math.round(worldToScreenX(e.getValue()[0] / e.getValue()[2]));
            int sy = Math.round(worldToScreenY(e.getValue()[1] / e.getValue()[2]));
            g.drawCenteredString(font, n.name.toUpperCase(Locale.ROOT), sx, sy - 6, 0xFFFFE7A8);
        }
        // Draw historical town labels when zoomed in reasonably
        if (pixelsPerBlock >= 0.12D) {
            for (var e : townCentroids.entrySet()) {
                var t = snap.towns.get(e.getKey());
                if (t == null || e.getValue()[2] <= 0) continue;
                var n = t.nationId != null ? snap.nations.get(t.nationId) : null;
                boolean isCap = n != null && t.id.equals(n.capitalTownId);
                int sx = Math.round(worldToScreenX(e.getValue()[0] / e.getValue()[2]));
                int sy = Math.round(worldToScreenY(e.getValue()[1] / e.getValue()[2]));
                g.drawCenteredString(font, (isCap ? "★ " : "") + t.name, sx, sy + 4, 0xFFEFE6D5);
            }
        }
    }

    private static UUID historicalNationAt(dev.zeorez.historicalnations.chronicle.ChronicleModels.MapStateSnapshot snap, String dim, int cx, int cz) {
        UUID tid = snap.claims.get(new dev.zeorez.historicalnations.chronicle.ChronicleModels.ChunkKey(dim, cx, cz));
        if (tid == null) return null;
        var t = snap.towns.get(tid);
        return t != null ? t.nationId : null;
    }

    private void renderHistoricalTimelineBar(GuiGraphics g, int mx, int my) {
        ClientCalendarState cal = ClientCalendarState.INSTANCE;
        long targetSec = historicalTargetSec == Long.MIN_VALUE ? cal.currentInterpolatedEpochSeconds() : historicalTargetSec;
        String dateLabel = dev.zeorez.historicalnations.chronicle.HistoricalCalendar.formatFullDate(targetSec);

        // Top HISTORICAL VIEW badge right beneath toolbar
        String banner = "HISTORICAL VIEW — " + dateLabel + " (READ-ONLY)";
        int bw = Math.min(width - 16, font.width(banner) + 22);
        int bx = (width - bw) / 2;
        int by = toolbarHeight + 4;
        g.fill(bx, by, bx + bw, by + 16, 0xE6231F18);
        g.renderOutline(bx, by, bw, 16, GOLD);
        g.drawCenteredString(font, banner, width / 2, by + 4, GOLD);

        if (!cal.historicalMapHasData()) {
            String noData = "NO HISTORICAL DATA";
            String sub = "Earliest recorded archive baseline: "
                    + dev.zeorez.historicalnations.chronicle.HistoricalCalendar.formatFullDate(cal.baselineEpochSeconds());
            int ndW = Math.min(width - 24, Math.max(font.width(noData), font.width(sub)) + 28);
            int ndX = (width - ndW) / 2;
            int ndY = height / 2 - 22;
            Hoi4Assets.drawTiledPanel(g, ndX, ndY, ndW, 44);
            g.drawCenteredString(font, noData, width / 2, ndY + 11, 0xFFF2ACA2);
            g.drawCenteredString(font, sub, width / 2, ndY + 24, 0xFFDAD4C4);
        }

        // Bottom HOI4-framed Timeline Bar right above BOTTOM_BAR_H
        int barH = 28;
        int barW = Math.min(width - 12, 460);
        int barX = (width - barW) / 2;
        int barY = height - BOTTOM_BAR_H - barH - 4;
        Hoi4Assets.drawHeaderBar(g, barX, barY, barW, barH);

        String[] labels = {"-1Y", "-1M", "-1D", "<Prev", "Next>", "+1D", "+1M", "+1Y", "Present"};
        int pad = 4;
        int gap = 2;
        int btnW = Math.max(28, (barW - pad * 2 - gap * (labels.length - 1)) / labels.length);
        int btnH = 18;
        int btnY = barY + 5;
        for (int i = 0; i < labels.length; i++) {
            int cx = barX + pad + i * (btnW + gap);
            histCtrlRects[i][0] = cx;
            histCtrlRects[i][1] = btnY;
            histCtrlRects[i][2] = btnW;
            histCtrlRects[i][3] = btnH;
            boolean hov = mx >= cx && mx <= cx + btnW && my >= btnY && my <= btnY + btnH;
            Hoi4Assets.drawButton(g, cx, btnY, btnW, btnH, hov, false);
            g.drawCenteredString(font, font.plainSubstrByWidth(labels[i], btnW - 2), cx + btnW / 2, btnY + 5,
                    i == 8 ? 0xFFFFE599 : 0xFFEFE6D0);
        }
    }

    private boolean handleHistoricalBarClick(double mx, double my) {
        for (int i = 0; i < histCtrlRects.length; i++) {
            int x = histCtrlRects[i][0], y = histCtrlRects[i][1], w = histCtrlRects[i][2], h = histCtrlRects[i][3];
            if (mx >= x && mx <= x + w && my >= y && my <= y + h) {
                histHoverTitle = null;
                switch (i) {
                    case 0 -> shiftHistoricalDate(-1, 0, 0);
                    case 1 -> shiftHistoricalDate(0, -1, 0);
                    case 2 -> shiftHistoricalDate(0, 0, -1);
                    case 3 -> stepHistoricalMilestone(-1);
                    case 4 -> stepHistoricalMilestone(1);
                    case 5 -> shiftHistoricalDate(0, 0, 1);
                    case 6 -> shiftHistoricalDate(0, 1, 0);
                    case 7 -> shiftHistoricalDate(1, 0, 0);
                    case 8 -> {
                        mapMode = TerritoryConfig.MapMode.POLITICAL;
                        histHoverTitle = null;
                        rebuildWidgets();
                    }
                }
                return true;
            }
        }
        return false;
    }

    private void inspectHistoricalAt(double mx, double my) {
        var snap = ClientCalendarState.INSTANCE.historicalMapSnapshot();
        if (!ClientCalendarState.INSTANCE.historicalMapHasData() || snap == null) {
            histHoverTitle = null;
            return;
        }
        int wx = (int) Math.floor(screenToWorldX(mx));
        int wz = (int) Math.floor(screenToWorldZ(my));
        String dim = ClientMapState.INSTANCE.calibration().dimension().toString();
        var ck = new dev.zeorez.historicalnations.chronicle.ChronicleModels.ChunkKey(dim, wx >> 4, wz >> 4);
        UUID tid = snap.claims.get(ck);
        if (tid == null) {
            histHoverTitle = "Unclaimed Wilderness";
            histHoverSub = "Chunk " + (wx >> 4) + ", " + (wz >> 4) + " (Read-Only Historical View)";
        } else {
            var town = snap.towns.get(tid);
            var nation = (town != null && town.nationId != null) ? snap.nations.get(town.nationId) : null;
            UUID occ = snap.occupations.get(ck);
            var occN = occ != null ? snap.nations.get(occ) : null;
            histHoverTitle = (town != null ? town.name : "Unknown Town")
                    + (nation != null ? (" — " + nation.name) : " (Independent)");
            histHoverSub = occN != null
                    ? ("Occupied by " + occN.name + " on " + dev.zeorez.historicalnations.chronicle.HistoricalCalendar.formatShortDate(snap.historicalEpochSeconds))
                    : ("Historical Territory · " + dev.zeorez.historicalnations.chronicle.HistoricalCalendar.formatShortDate(snap.historicalEpochSeconds));
        }
        histHoverX = (int) mx + 10;
        histHoverY = (int) my - 10;
    }

    private void renderHistoricalPopup(GuiGraphics g) {
        if (histHoverTitle == null) return;
        int pw = Math.max(font.width(histHoverTitle), font.width(histHoverSub == null ? "" : histHoverSub)) + 16;
        int ph = 32;
        int px = Math.max(6, Math.min(width - pw - 6, histHoverX));
        int py = Math.max(toolbarHeight + 24, Math.min(height - BOTTOM_BAR_H - 38 - ph, histHoverY));
        g.fill(px, py, px + pw, py + ph, 0xEB1A1F1D);
        g.renderOutline(px, py, pw, ph, GOLD);
        g.drawString(font, histHoverTitle, px + 8, py + 6, GOLD, true);
        if (histHoverSub != null) g.drawString(font, histHoverSub, px + 8, py + 18, CREAM, false);
    }

    private void triggerOpTeleport(int targetX, int targetZ) {
        if (!isOpPlayer()) return;
        MapNetwork.CHANNEL.sendToServer(new MapNetwork.MapTeleportPacket(targetX, targetZ));
        popupTownId = null;
        coordPopupOpen = false;
        onClose();
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (claimable() && claims.click(mx, my, button)) return true;
        // 0. Check Historical Timeline Bar clicks first in HISTORICAL mode
        if (activeCustomLayer != null && my >= toolbarHeight && my < height - BOTTOM_BAR_H) {
            if (activeCustomLayer.mouseClicked(createCustomViewport(), mx, my, button)) return true;
        }
        if (mapMode == TerritoryConfig.MapMode.HISTORICAL && button == 0) {
            if (handleHistoricalBarClick(mx, my)) return true;
        }

        // 0. Check Factory Info Popup clicks first
        if (popupFactory != null && button == 0
                && mx >= factoryPopupX && mx < factoryPopupX + factoryPopupW
                && my >= factoryPopupY && my < factoryPopupY + factoryPopupH) {
            int btnX = factoryPopupX + 8;
            int btnW = factoryPopupW - 16;
            if (mx >= btnX && mx < btnX + btnW && my >= factoryViewBtnY && my < factoryViewBtnY + 16 && popupFactory.id() != null) {
                dev.zeorez.historicalnations.industry.FactoryNetwork.CHANNEL.sendToServer(
                        new dev.zeorez.historicalnations.industry.FactoryNetwork.ActionPacket(
                                popupFactory.id(),
                                dev.zeorez.historicalnations.industry.FactoryNetwork.Action.REFRESH,
                                "", "", 0
                        ));
                return true;
            }
            if (mx >= btnX && mx < btnX + btnW && my >= factoryWaypointBtnY && my < factoryWaypointBtnY + 16) {
                waypoint = new Marker(0, popupFactory.name(), popupFactory.townName(), popupFactory.x(), popupFactory.z(), 0, popupFactory.status(), null, List.of());
                return true;
            }
            return true;
        }
        if (mapMode == TerritoryConfig.MapMode.INDUSTRY && button == 0) {
            for (var m : industryMarkers) {
                if (m.id() != null && Math.abs(mx - worldToScreenX(m.x())) <= 8 && Math.abs(my - worldToScreenY(m.z())) <= 8) {
                    popupFactory = m;
                    popupTownId = null;
                    coordPopupOpen = false;
                    atlasPopup = null;
                    factoryPopupX = (int) mx + 10;
                    factoryPopupY = (int) my - 10;
                    return true;
                }
            }
        }
        // 1a. Check Unclaimed Coordinate OP Teleport Popup clicks
        if (coordPopupOpen && popupTownId == null && button == 0
                && mx >= popupX && mx < popupX + popupW
                && my >= popupY && my < popupY + popupH) {
            if (isOpPlayer() && teleportBtnW > 0
                    && mx >= teleportBtnX && mx < teleportBtnX + teleportBtnW
                    && my >= teleportBtnY && my < teleportBtnY + teleportBtnH) {
                triggerOpTeleport(popupCoordX, popupCoordZ);
            }
            return true;
        }

        // 1b. Check Town Info Popup clicks first so it stays crisp and interactive
        int townPopupScreenW = Math.round(popupW * popupScale);
        int townPopupScreenH = Math.round(popupH * popupScale);
        if (popupTownId != null && button == 0
                && mx >= popupX && mx < popupX + townPopupScreenW
                && my >= popupY && my < popupY + townPopupScreenH) {
            double lx = (mx - popupX) / popupScale;
            double ly = (my - popupY) / popupScale;
            for (PopupBtn btn : townPopupButtons) {
                if (btn.action() != null
                        && lx >= btn.x() && lx < btn.x() + btn.w()
                        && ly >= btn.y() && ly < btn.y() + btn.h()) {
                    btn.action().run();
                    return true;
                }
            }
            TownSummary town = ClientMapState.INSTANCE.town(popupTownId);
            if (town != null && town.nationId() != null && ly >= 0 && ly < popupHeaderH) {
                PoliticalScreen.openDossier(View.NATION, town.nationId(), this);
                return true;
            }
            return true;
        }

        if (button == 0 && selectedFlagId != null
                && mx >= flagPopupX && mx < flagPopupX + flagPopupW
                && my >= flagPopupY && my < flagPopupY + flagPopupH) {
            return true;
        }

        if(button==0 && searchVisible && mx<126 && my>=toolbarHeight+15 && my<toolbarHeight+28) {
            var options=AtlasNetwork.Filter.values();
            atlasFilter=options[(atlasFilter.ordinal()+1)%options.length];return true;
        }
        if(button==0 && my>=toolbarHeight && my<toolbarHeight+14 && mx<130){
            atlasVisible=!atlasVisible;return true;
        }
        if(button==0 && atlasPopup!=null && mx>=4 && mx<245 && my>=atlasCardY() && my<atlasCardY()+98){
            int row=(int)my-atlasCardY();
            if(row>=56 && row<75){if(mx<118) zone=zone==atlasPopup?null:atlasPopup;else waypoint=atlasPopup;}
            if(row>=75 && isOpPlayer()) minecraft.player.connection.sendCommand("hnc admin geography "+atlasPopup.id());
            return true;
        }

        // 2. Check Search Dropdown clicks
        if (button == 0 && searchBox != null && !searchText.isBlank() && !searchResults.isEmpty()) {
            int bx = searchBox.getX() - 4;
            int by = searchBox.getY() + 16;
            int bw = searchBox.getWidth() + 8;
            int rowH = 18;
            if (mx >= bx && mx < bx + bw && my >= by + 1 && my < by + 1 + searchResults.size() * rowH) {
                int idx = (int) ((my - (by + 1)) / rowH);
                if (idx >= 0 && idx < searchResults.size()) {
                    activateSearchHit(searchResults.get(idx));
                    return true;
                }
            }
        }

        // 3. Toolbar & Search Box widgets
        if (super.mouseClicked(mx, my, button)) {
            return true;
        }

        if (my < toolbarHeight || my >= height - BOTTOM_BAR_H) {
            return false;
        }

        // 4. Right-click: read-only inspect in HISTORICAL mode; normal popups in present modes
        if (button == 1) {
            if (mapMode == TerritoryConfig.MapMode.HISTORICAL) {
                inspectHistoricalAt(mx, my);
                return true;
            }
            if (claimable() && claims.active()) {
                claims.press(mx, my, (int) Math.floor(screenToWorldX(mx)) >> 4, (int) Math.floor(screenToWorldZ(my)) >> 4);
                return true;
            }
            if (mapMode == TerritoryConfig.MapMode.INDUSTRY) {
                for (var m : industryMarkers) {
                    if (m.id() != null && Math.abs(mx - worldToScreenX(m.x())) <= 9 && Math.abs(my - worldToScreenY(m.z())) <= 9) {
                        popupFactory = m;
                        popupTownId = null;
                        coordPopupOpen = false;
                        atlasPopup = null;
                        factoryPopupX = (int) mx + 10;
                        factoryPopupY = (int) my - 10;
                        return true;
                    }
                }
            }
            popupFactory = null;
            int wx = (int) Math.floor(screenToWorldX(mx));
            int wz = (int) Math.floor(screenToWorldZ(my));
            MapCalibration cal = ClientMapState.INSTANCE.calibration();
            if (cal.enforceWorldBounds()) {
                wx = Math.max(cal.westBlockX(), Math.min(cal.eastBlockX(), wx));
                wz = Math.max(cal.northBlockZ(), Math.min(cal.southBlockZ(), wz));
            }
            popupCoordX = wx;
            popupCoordZ = wz;
            TownSummary clicked = ClientMapState.INSTANCE.townAtBlock(wx, wz);
            atlasPopup=null;
            if(clicked==null && atlasVisible) for(var e:cityHits.entrySet()){
                var b=e.getKey();
                if(mx>=b.x1() && mx<=b.x2() && my>=b.y1() && my<=b.y2()){
                    atlasPopup=e.getValue();popupTownId=null;coordPopupOpen=false;return true;
                }
            }
            if (clicked != null && ClientMapState.INSTANCE.settings().enableTownInfoPopup()) {
                popupTownId = clicked.id();
                travelStatus=null;
                if(popupTownId!=null) dev.zeorez.historicalnations.gui.PanelNetwork.CHANNEL.sendToServer(new dev.zeorez.historicalnations.gui.TravelNetwork.Lookup(popupTownId));
                coordPopupOpen = false;
                popupX = (int) mx + 10;
                popupY = (int) my - 10;
            } else if (isOpPlayer()) {
                popupTownId = null;
                coordPopupOpen = true;
                popupX = (int) mx + 10;
                popupY = (int) my - 10;
            } else {
                popupTownId = null;
                coordPopupOpen = false;
            }
            return true;
        }

        // 5. Left-click: start map drag (or click Nation label on mouse release if not dragged)
        if (button == 0) {
            if (searchBox != null) searchBox.setFocused(false);
            dragging = true;
            dragMoved = false;
            dragStartX = mx;
            dragStartY = my;
            return true;
        }

        return false;
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        if (button == 1 && claimable() && claims.active()) {
            claims.drag(mx, my, (int) Math.floor(screenToWorldX(mx)) >> 4, (int) Math.floor(screenToWorldZ(my)) >> 4);
            return true;
        }
        if (dragging && button == 0) {
            if (Math.hypot(mx - dragStartX, my - dragStartY) > 3.0D) {
                dragMoved = true;
            }
            centerX -= dx / pixelsPerBlock;
            centerZ -= dy / pixelsPerBlock;
            clampCamera();
            return true;
        }
        return super.mouseDragged(mx, my, button, dx, dy);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        if (button == 1) return claims.release();
        if (button == 0 && dragging) {
            dragging = false;
            if (!dragMoved) {
                // Click without dragging: check Active War Flag icon first, then Nation label, otherwise dismiss popups
                for (FlagHitBox fbox : flagHitBoxes) {
                    if (mx >= fbox.x1() && mx <= fbox.x2() && my >= fbox.y1() && my <= fbox.y2()) {
                        selectedFlagId = fbox.flagId();
                        popupTownId = null;
                        coordPopupOpen = false;
                        flagPopupX = (int) mx + 10;
                        flagPopupY = (int) my - 10;
                        return true;
                    }
                }
                for (LabelHitBox box : nationLabelBoxes) {
                    if (mx >= box.x1() && mx <= box.x2() && my >= box.y1() && my <= box.y2()) {
                        PoliticalScreen.openDossier(showIdeologies?View.GOVERNMENT:View.NATION, box.nationId(), this);
                        return true;
                    }
                }
                popupTownId = null;
                coordPopupOpen = false;
                selectedFlagId = null;
            }
            return true;
        }
        return super.mouseReleased(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double delta) {
        if (delta == 0.0D || claims.confirming()) return false;
        double factor = delta > 0 ? 1.25D : (1.0D / 1.25D);
        zoomAt(mx, my, factor);
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (claims.confirming() && keyCode != GLFW.GLFW_KEY_ESCAPE) return true;
        if(!searchVisible && keyCode==GLFW.GLFW_KEY_I) { showIdeologies=!showIdeologies; return true; }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            if (claimable() && claims.escape()) {
                rebuildWidgets();
                return true;
            }
            if (popupTownId != null || coordPopupOpen || selectedFlagId != null) {
                popupTownId = null;
                coordPopupOpen = false;
                selectedFlagId = null;
                return true;
            }
            if (searchVisible) {
                searchVisible = false;
                rebuildWidgets();
                return true;
            }
            onClose();
            return true;
        }
        if (searchBox != null && searchBox.isFocused()
                && (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER)) {
            if (!searchResults.isEmpty()) {
                activateSearchHit(searchResults.get(0));
            }
            return true;
        }
        // Pressing M again while not typing in search closes the map cleanly
        if ((searchBox == null || !searchBox.isFocused()) && MapClientInit.OPEN_MAP_KEY.matches(keyCode, scanCode)) {
            onClose();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    private static int ideologyColor(String ideology) {
        return switch(ideology) {
            case "LIBERALISM" -> 0xf1c84e;
            case "CONSERVATISM" -> 0x557ec8;
            case "SOCIAL_DEMOCRACY" -> 0xe78d8b;
            case "SOCIALISM" -> 0xe16847;
            case "COMMUNISM" -> 0xb84c51;
            case "FASCISM" -> 0x956e54;
            case "MONARCHISM" -> 0xa57dcc;
            case "NATIONALISM" -> 0x68947c;
            default -> 0xa6adaf;
        };
    }
    private void activateSearchHit(SearchHit hit) {
        String name=hit.primary();
        atlasPopup=null;
        searchVisible = false;
        rebuildWidgets();
        if(hit.kind()==FocusKind.COORDS && !name.isEmpty()){
            atlasPopup=lastAtlasSearch.stream().filter(m->m.x()==hit.blockX() && m.z()==hit.blockZ() && m.name().equals(name))
                    .findFirst().orElse(null);
            if(atlasPopup!=null){coordPopupOpen=false;popupTownId=null;}
        }
        pendingFocus = hit.kind();
        pendingTargetId = hit.id();
        pendingBlockX = hit.blockX();
        pendingBlockZ = hit.blockZ();
        applyPendingFocusIfReady();
    }

    @Override
    public void tick() {
        claims.tick();
        if(geographyTicks++%30==0 && ClientMapState.INSTANCE.mapId()!=null){
            sentQuery=searchVisible?searchText:"";
            MapNetwork.CHANNEL.sendToServer(new AtlasNetwork.Query(++geoSerial,(int)Math.floor(screenToWorldX(0)),
                    (int)Math.floor(screenToWorldZ(toolbarHeight)),(int)Math.ceil(screenToWorldX(width)),(int)Math.ceil(screenToWorldZ(height-BOTTOM_BAR_H)),sentQuery,-1,atlasFilter));
            if (activeCustomLayer == null && mapMode == TerritoryConfig.MapMode.INDUSTRY) {
                MapNetwork.CHANNEL.sendToServer(new IndustryMap.Query(geoSerial, (int) Math.floor(screenToWorldX(0)), (int) Math.floor(screenToWorldZ(toolbarHeight)), (int) Math.ceil(screenToWorldX(width)), (int) Math.ceil(screenToWorldZ(height - BOTTOM_BAR_H))));
            }
            if (activeCustomLayer != null) {
                activeCustomLayer.onViewportTick(createCustomViewport());
            }
        }
        if (searchBox != null) searchBox.tick();
        if (highlightTicks > 0) {
            highlightTicks--;
            if (highlightTicks == 0) {
                highlightedNationId = null;
                highlightedTownId = null;
                markerBlockX = null;
                markerBlockZ = null;
            }
        }
    }

    @Override
    public void onClose() {
        if (minecraft != null) {
            minecraft.setScreen(returnScreen);
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private static boolean isCapital(ClientMapState state, TownSummary town) {
        if (town.nationId() == null) return false;
        NationSummary n = state.nation(town.nationId());
        return n != null && Objects.equals(n.capitalTownId(), town.id());
    }

    private static boolean collides(ScreenBox candidate, List<ScreenBox> existing) {
        for (ScreenBox box : existing) {
            if (candidate.intersects(box)) return true;
        }
        return false;
    }

    private static void drawClippedRectOutline(GuiGraphics g, int x0, int y0, int x1, int y1, int w, int argb) {
        g.fill(x0, y0, x1, y0 + w, argb);
        g.fill(x0, y1 - w, x1, y1, argb);
        g.fill(x0, y0, x0 + w, y1, argb);
        g.fill(x1 - w, y0, x1, y1, argb);
    }

    private static int brighten(int rgb, int delta) {
        int r = Math.min(255, ((rgb >> 16) & 0xFF) + delta);
        int gr = Math.min(255, ((rgb >> 8) & 0xFF) + delta);
        int b = Math.min(255, (rgb & 0xFF) + delta);
        return (r << 16) | (gr << 8) | b;
    }

    private static int darken(int rgb, int delta) {
        int r = Math.max(0, ((rgb >> 16) & 0xFF) - delta);
        int gr = Math.max(0, ((rgb >> 8) & 0xFF) - delta);
        int b = Math.max(0, (rgb & 0xFF) - delta);
        return (r << 16) | (gr << 8) | b;
    }

    private CustomMapLayerRegistry.MapViewport createCustomViewport() {
        return new CustomMapLayerRegistry.MapViewport() {
            @Override public float worldToScreenX(double wx) { return PoliticalMapScreen.this.worldToScreenX(wx); }
            @Override public float worldToScreenY(double wz) { return PoliticalMapScreen.this.worldToScreenY(wz); }
            @Override public double screenToWorldX(double sx) { return PoliticalMapScreen.this.screenToWorldX(sx); }
            @Override public double screenToWorldZ(double sy) { return PoliticalMapScreen.this.screenToWorldZ(sy); }
            @Override public double pixelsPerBlock() { return pixelsPerBlock; }
            @Override public int width() { return width; }
            @Override public int height() { return height; }
            @Override public int toolbarHeight() { return toolbarHeight; }
            @Override public int bottomBarHeight() { return BOTTOM_BAR_H; }
            @Override public int minBlockX() { return (int) Math.floor(PoliticalMapScreen.this.screenToWorldX(0)) - 16; }
            @Override public int minBlockZ() { return (int) Math.floor(PoliticalMapScreen.this.screenToWorldZ(toolbarHeight)) - 16; }
            @Override public int maxBlockX() { return (int) Math.ceil(PoliticalMapScreen.this.screenToWorldX(width)) + 16; }
            @Override public int maxBlockZ() { return (int) Math.ceil(PoliticalMapScreen.this.screenToWorldZ(height - BOTTOM_BAR_H)) + 16; }
        };
    }

    public static void openCustomLayer(String layerId, Screen returnTo) {
        openWithFocus(FocusKind.PLAYER, null, 0, 0, returnTo);
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof PoliticalMapScreen s) {
            for (CustomMapLayerRegistry.Layer l : CustomMapLayerRegistry.layers()) {
                if (l.id().equals(layerId) && l.isAvailable()) {
                    s.activeCustomLayer = l;
                    s.settingsApplied = true;
                    s.rebuildWidgets();
                    l.onActivated(s.createCustomViewport());
                    break;
                }
            }
        }
    }

    private static Component tr(String key) {
        return Component.translatable("hn.map." + key);
    }
}
