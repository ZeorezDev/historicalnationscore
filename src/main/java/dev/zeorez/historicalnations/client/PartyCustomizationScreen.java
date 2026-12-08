package dev.zeorez.historicalnations.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import dev.zeorez.historicalnations.HistoricalNations;
import dev.zeorez.historicalnations.core.Politics;
import dev.zeorez.historicalnations.party.PartyBrandingNetwork;
import dev.zeorez.historicalnations.party.PartyColorUtil;
import dev.zeorez.historicalnations.party.PartyLogoImageProcessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;

import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/**
 * Full HOI4-styled POLITICAL PARTY CUSTOMIZATION screen:
 * - Method A: Drag-and-drop image upload via {@link Screen#onFilesDrop(List)}
 * - Method B: Non-blocking native OS file picker via {@link NativeFilePicker}
 * - Aspect-ratio-preserving image preview & adjustment (zoom, pan/reposition, square crop vs fit entire image,
 *   reset adjustments, checkerboard transparency canvas, zero artwork recoloring)
 * - Unrestricted 24-bit RGB/HEX color customization (2D Saturation/Brightness picker, Hue slider,
 *   editable #RRGGBB input with validation, RGB preview, 12 historical swatches, current vs new swatch)
 * - Ideology selector overlay displaying all 9 existing ideologies with recognizable icons & neutral descriptions
 * - Multi-context live preview (Party Profile Card, Physical Election Ballot, Parliament Seat, Government Label, Party List)
 * - Responsive layout across all Minecraft GUI Scale settings (3-column studio on standard/wide viewports,
 *   automatic tabbed layout on ultra-compact high-GUI-scale viewports).
 */
public final class PartyCustomizationScreen extends Screen {
    private static final ResourceLocation BALLOT_RING =
            ResourceLocation.fromNamespaceAndPath(HistoricalNations.ID, "textures/gui/ballot_circle.png");
    private static final String[] PREVIEW_MODES = {"CARD", "BALLOT", "SEAT", "GOV", "LIST"};

    private final Screen parent;
    private CompoundTag snap;

    // Editable working copy (only synced to server when Save Changes is confirmed!)
    private String draftName;
    private String draftAbbr;
    private String draftIdeology;
    private String draftDescription;
    private final String originalColorHex;
    private String draftColorHex;
    private float hue;
    private float sat;
    private float val;
    private boolean hexInputValid = true;

    // Logo staging & interactive crop adjustment
    private String savedLogoHash;
    private boolean markLogoRemoved = false;
    private PartyLogoImageProcessor.DecodedSource stagedSource = null;
    private PartyLogoImageProcessor.NormalizedLogo stagedNormalized = null;
    private float cropZoom = 1.0F;
    private float cropPanX = 0.0F;
    private float cropPanY = 0.0F;
    private boolean fitEntireImage = true;

    // Local preview GPU texture (strictly closed on screen exit / update!)
    private DynamicTexture previewDynamicTexture = null;
    private ResourceLocation previewTextureLocation = null;

    // Active chunked upload state
    private UUID activeUploadSessionId = null;
    private boolean savingInProgress = false;
    private boolean pendingIdentitySaveAfterUpload = false;

    // UI state
    private boolean compactTabbedMode = false;
    private int compactTab = 0; // 0=Identity, 1=Logo, 2=Color & Preview
    private int previewTab = 0;
    private boolean ideologyDrawerOpen = false;
    private int ideologyScroll = 0;
    private boolean draggingSv = false;
    private boolean draggingHue = false;
    private boolean draggingLogoPan = false;
    private double lastMouseX, lastMouseY;

    private Component statusMessage = Component.empty();
    private int statusColor = 0xFFC9C2B0;

    // Widgets
    private EditBox nameBox;
    private EditBox abbrBox;
    private EditBox descBox;
    private EditBox hexBox;
    private boolean suppressBoxCallbacks = false;

    // Layout geometry
    private int panelX, panelY, panelW, panelH;
    private int closeX, closeY, closeSize = 18;
    private final int[][] topTabRects = new int[3][4];

    private int col1X, col1W, col2X, col2W, col3X, col3W, contentTop, contentBottom;
    private int ideologyBtnX, ideologyBtnY, ideologyBtnW, ideologyBtnH;
    private int logoCanvasX, logoCanvasY, logoCanvasSize;
    private int browseBtnX, browseBtnY, browseBtnW, browseBtnH;
    private int removeLogoBtnX, removeLogoBtnY, removeLogoBtnW, removeLogoBtnH;
    private int zoomOutBtnX, zoomInBtnX, cropModeBtnX, cropModeBtnW, resetCropBtnX, resetCropBtnW, cropToolbarY, cropBtnH;

    private int svX, svY, svW, svH;
    private int hueX, hueY, hueW, hueH;
    private int swatchStartX, swatchStartY, swatchCellW, swatchCellH;
    private final int[][] previewTabRects = new int[PREVIEW_MODES.length][4];
    private int previewBoxX, previewBoxY, previewBoxW, previewBoxH;

    // Footer buttons
    private int saveBtnX, resetLogoBtnX, resetColorBtnX, cancelBtnX, footerY, footerBtnW, footerBtnH;

    public PartyCustomizationScreen(Screen parent, CompoundTag snapshot, boolean focusLogo) {
        super(Component.translatable("hn.party.customize.title"));
        this.parent = parent;
        this.snap = snapshot == null ? new CompoundTag() : snapshot;

        String pid = this.snap.getString("PartyId");
        this.draftName = this.snap.getString("Name");
        this.draftAbbr = this.snap.getString("Abbr");
        this.draftIdeology = this.snap.getString("Ideology").isEmpty() ? "NON_ALIGNED" : this.snap.getString("Ideology");
        this.draftDescription = this.snap.getString("Description");
        this.originalColorHex = ClientPartyLogoCache.INSTANCE.resolveCurrentColorHex(pid, this.snap.getString("Color"));
        this.draftColorHex = this.originalColorHex;
        this.savedLogoHash = ClientPartyLogoCache.INSTANCE.resolveCurrentLogoHash(pid, this.snap.getString("LogoHash"));

        int rgb = PartyColorUtil.parseRgb(this.draftColorHex, PartyColorUtil.DEFAULT_PARTY_RGB);
        float[] hsv = PartyColorUtil.rgbToHsv(rgb);
        this.hue = hsv[0];
        this.sat = hsv[1];
        this.val = hsv[2];
        if (focusLogo) {
            this.compactTab = 1;
        }
    }

    // ==================== PUBLIC TEST & NETWORK HOOKS ====================

    public String currentDraftColorHex() {
        return draftColorHex;
    }

    public boolean isHexInputValid() {
        return hexInputValid;
    }

    public boolean hasStagedLogo() {
        return stagedNormalized != null;
    }

    public PartyLogoImageProcessor.NormalizedLogo stagedNormalizedLogo() {
        return stagedNormalized;
    }

    public Component currentStatusMessage() {
        return statusMessage;
    }

    public void triggerBrowseFiles() {
        onBrowseFilesClicked();
    }

    public void setHexInputForTest(String rawHex) {
        if (hexBox != null) {
            hexBox.setValue(rawHex);
        } else {
            applyHexInput(rawHex);
        }
    }

    public void adjustCropForTest(float zoom, float panX, float panY, boolean fitEntire) {
        this.cropZoom = zoom;
        this.cropPanX = panX;
        this.cropPanY = panY;
        this.fitEntireImage = fitEntire;
        rebuildNormalizedPreview();
    }

    public void triggerSaveChanges() {
        onSaveChangesClicked();
    }

    @Override
    protected void init() {
        panelW = Math.min(568, Math.max(308, this.width - 10));
        panelH = Math.min(348, Math.max(172, this.height - 8));
        panelX = (this.width - panelW) / 2;
        panelY = (this.height - panelH) / 2;

        closeSize = 18;
        closeX = panelX + panelW - closeSize - 10;
        closeY = panelY + 7;

        compactTabbedMode = (panelW < 470 || panelH < 252);
        int tabBarH = compactTabbedMode ? 19 : 0;
        if (compactTabbedMode) {
            int tw = (panelW - 24) / 3;
            for (int i = 0; i < 3; i++) {
                topTabRects[i][0] = panelX + 12 + i * tw;
                topTabRects[i][1] = panelY + 30;
                topTabRects[i][2] = tw - 2;
                topTabRects[i][3] = 17;
            }
        }

        contentTop = panelY + 31 + tabBarH;
        footerBtnH = 18;
        footerY = panelY + panelH - footerBtnH - 8;
        contentBottom = footerY - 5;
        int contentH = Math.max(96, contentBottom - contentTop);

        int gap = 5;
        footerBtnW = (panelW - 24 - gap * 3) / 4;
        saveBtnX = panelX + 12;
        resetLogoBtnX = saveBtnX + footerBtnW + gap;
        resetColorBtnX = resetLogoBtnX + footerBtnW + gap;
        cancelBtnX = resetColorBtnX + footerBtnW + gap;

        if (compactTabbedMode) {
            int fullX = panelX + 12;
            int fullW = panelW - 24;
            col1X = fullX; col1W = fullW;
            col2X = fullX; col2W = fullW;
            col3X = fullX; col3W = fullW;
        } else {
            int innerW = panelW - 24;
            col1W = (int) (innerW * 0.29F);
            col2W = (int) (innerW * 0.33F);
            col3W = innerW - col1W - col2W - 12;
            col1X = panelX + 12;
            col2X = col1X + col1W + 6;
            col3X = col2X + col2W + 6;
        }

        // 1. Column 1 Widgets: Party Name, Abbreviation, Ideology, Description
        boolean showCol1 = !compactTabbedMode || compactTab == 0;
        boolean elecLocked = snap.getBoolean("ElectionActive") && !snap.getBoolean("IsAdmin");

        nameBox = addRenderableWidget(new EditBox(this.font, col1X + 6, contentTop + 26, col1W - 12, 15,
                Component.translatable("hn.party.field.name")));
        nameBox.setMaxLength(64);
        nameBox.setValue(draftName);
        nameBox.setEditable(!elecLocked);
        nameBox.setVisible(showCol1 && !ideologyDrawerOpen);
        nameBox.setResponder(v -> { if (!suppressBoxCallbacks) draftName = v; });

        abbrBox = addRenderableWidget(new EditBox(this.font, col1X + 6, contentTop + 55, Math.min(84, col1W - 12), 15,
                Component.translatable("hn.party.field.abbr")));
        abbrBox.setMaxLength(8);
        abbrBox.setValue(draftAbbr);
        abbrBox.setEditable(!elecLocked);
        abbrBox.setVisible(showCol1 && !ideologyDrawerOpen);
        abbrBox.setResponder(v -> { if (!suppressBoxCallbacks) draftAbbr = v; });

        ideologyBtnX = col1X + 6;
        ideologyBtnY = contentTop + 84;
        ideologyBtnW = col1W - 12;
        ideologyBtnH = 22;

        int descY = compactTabbedMode ? (contentTop + 84) : (contentTop + 122);
        if (compactTabbedMode) {
            ideologyBtnX = col1X + 98;
            ideologyBtnY = contentTop + 52;
            ideologyBtnW = Math.max(80, col1W - 104);
            ideologyBtnH = 19;
            descY = contentTop + 82;
        }
        descBox = addRenderableWidget(new EditBox(this.font, col1X + 6, descY, col1W - 12, 15,
                Component.translatable("hn.party.field.manifesto")));
        descBox.setMaxLength(160);
        descBox.setValue(draftDescription);
        descBox.setVisible(showCol1 && !ideologyDrawerOpen);
        descBox.setResponder(v -> { if (!suppressBoxCallbacks) draftDescription = v; });

        // 2. Column 2 Geometry: Drag & Drop Logo Canvas + Browse / Remove + Crop Toolbar
        int maxLogoSz = compactTabbedMode ? Math.min(72, contentH - 42) : Math.min(col2W - 16, contentH - 96);
        logoCanvasSize = Math.max(46, Math.min(112, maxLogoSz));
        logoCanvasX = compactTabbedMode ? (col2X + 10) : (col2X + (col2W - logoCanvasSize) / 2);
        logoCanvasY = contentTop + (compactTabbedMode ? 18 : 20);

        cropBtnH = 15;
        if (compactTabbedMode) {
            int rightCtrlX = logoCanvasX + logoCanvasSize + 10;
            int rightCtrlW = Math.max(80, col2X + col2W - 8 - rightCtrlX);
            browseBtnX = rightCtrlX;
            browseBtnY = logoCanvasY;
            browseBtnW = (rightCtrlW - 4) / 2;
            browseBtnH = 16;

            removeLogoBtnX = browseBtnX + browseBtnW + 4;
            removeLogoBtnY = logoCanvasY;
            removeLogoBtnW = rightCtrlW - browseBtnW - 4;
            removeLogoBtnH = 16;

            cropToolbarY = logoCanvasY + 20;
            zoomOutBtnX = rightCtrlX;
            zoomInBtnX = zoomOutBtnX + 18;
            cropModeBtnX = zoomInBtnX + 20;
            cropModeBtnW = Math.max(46, (rightCtrlW - 42) * 3 / 5);
            resetCropBtnX = cropModeBtnX + cropModeBtnW + 3;
            resetCropBtnW = Math.max(32, rightCtrlX + rightCtrlW - resetCropBtnX);
        } else {
            int btnY = logoCanvasY + logoCanvasSize + 5;
            browseBtnX = col2X + 6;
            browseBtnY = btnY;
            browseBtnW = (col2W - 16) / 2;
            browseBtnH = 16;

            removeLogoBtnX = browseBtnX + browseBtnW + 4;
            removeLogoBtnY = btnY;
            removeLogoBtnW = col2W - 12 - browseBtnW - 4;
            removeLogoBtnH = 16;

            cropToolbarY = btnY + 19;
            zoomOutBtnX = col2X + 6;
            zoomInBtnX = zoomOutBtnX + 18;
            cropModeBtnX = zoomInBtnX + 20;
            cropModeBtnW = Math.max(44, (col2W - 54) * 3 / 5);
            resetCropBtnX = cropModeBtnX + cropModeBtnW + 3;
            resetCropBtnW = Math.max(28, col2X + col2W - 6 - resetCropBtnX);
        }

        // 3. Column 3 Widgets & Geometry: HSV Picker + #RRGGBB Input + Swatches + 5-Mode Live Preview
        boolean showCol3 = !compactTabbedMode || compactTab == 2;
        boolean allowColors = !snap.contains("ConfigAllowColors") || snap.getBoolean("ConfigAllowColors") || snap.getBoolean("IsAdmin");

        if (compactTabbedMode) {
            int halfW = (col3W - 18) / 2;
            svX = col3X + 6;
            svY = contentTop + 17;
            svW = Math.max(64, halfW - 16);
            svH = Math.max(42, contentH - 44);

            hueX = svX + svW + 4;
            hueY = svY;
            hueW = 10;
            hueH = svH;

            hexBox = addRenderableWidget(new EditBox(this.font, svX, svY + svH + 4, 62, 14, Component.literal("#RRGGBB")));
            swatchStartX = svX + 66;
            swatchStartY = svY + svH + 4;
            swatchCellW = 10;
            swatchCellH = 7;

            int pvX = col3X + halfW + 6;
            int pvW = col3X + col3W - 6 - pvX;
            int pTabW = Math.max(18, pvW / PREVIEW_MODES.length);
            for (int i = 0; i < PREVIEW_MODES.length; i++) {
                previewTabRects[i][0] = pvX + i * pTabW;
                previewTabRects[i][1] = contentTop + 16;
                previewTabRects[i][2] = pTabW - 1;
                previewTabRects[i][3] = 13;
            }
            previewBoxX = pvX;
            previewBoxY = contentTop + 31;
            previewBoxW = pvW;
            previewBoxH = Math.max(48, contentBottom - 4 - previewBoxY);
        } else {
            svX = col3X + 6;
            svY = contentTop + 18;
            svH = Math.max(52, Math.min(76, (contentH - 134)));
            hueW = 11;
            svW = Math.max(68, col3W - 12 - hueW - 4);
            hueX = svX + svW + 4;
            hueY = svY;
            hueH = svH;

            int hexY = svY + svH + 5;
            hexBox = addRenderableWidget(new EditBox(this.font, col3X + 6, hexY, 64, 15, Component.literal("#RRGGBB")));

            swatchStartX = col3X + 6;
            swatchStartY = hexY + 19;
            swatchCellW = Math.max(11, (col3W - 12) / 6);
            swatchCellH = 9;

            int pvTop = swatchStartY + swatchCellH * 2 + 6;
            int pvW = col3W - 12;
            int pTabW = Math.max(20, pvW / PREVIEW_MODES.length);
            for (int i = 0; i < PREVIEW_MODES.length; i++) {
                previewTabRects[i][0] = col3X + 6 + i * pTabW;
                previewTabRects[i][1] = pvTop;
                previewTabRects[i][2] = pTabW - 1;
                previewTabRects[i][3] = 13;
            }
            previewBoxX = col3X + 6;
            previewBoxY = pvTop + 15;
            previewBoxW = pvW;
            previewBoxH = Math.max(52, contentBottom - 4 - previewBoxY);
        }

        hexBox.setMaxLength(7);
        hexBox.setValue(draftColorHex);
        hexBox.setEditable(allowColors);
        hexBox.setVisible(showCol3 && !ideologyDrawerOpen);
        hexBox.setResponder(valStr -> {
            if (!suppressBoxCallbacks) {
                applyHexInput(valStr);
            }
        });
    }

    private void syncWidgetVisibility() {
        boolean showCol1 = (!compactTabbedMode || compactTab == 0) && !ideologyDrawerOpen;
        boolean showCol3 = (!compactTabbedMode || compactTab == 2) && !ideologyDrawerOpen;
        if (nameBox != null) nameBox.setVisible(showCol1);
        if (abbrBox != null) abbrBox.setVisible(showCol1);
        if (descBox != null) descBox.setVisible(showCol1);
        if (hexBox != null) hexBox.setVisible(showCol3);
    }

    private void applyHexInput(String raw) {
        String norm = PartyColorUtil.normalizeHex(raw);
        if (norm == null) {
            hexInputValid = false;
            setStatus(Component.translatable("hn.party.color.invalid_hex"), 0xFFFF7B72);
            return;
        }
        hexInputValid = true;
        draftColorHex = norm;
        int rgb = PartyColorUtil.parseRgb(norm, PartyColorUtil.DEFAULT_PARTY_RGB);
        float[] hsv = PartyColorUtil.rgbToHsv(rgb);
        this.hue = hsv[0];
        this.sat = hsv[1];
        this.val = hsv[2];
        if (statusColor == 0xFFFF7B72) {
            statusMessage = Component.empty();
        }
    }

    private void updateColorFromHsv() {
        int rgb = PartyColorUtil.hsvToRgb(this.hue, this.sat, this.val);
        this.draftColorHex = PartyColorUtil.formatHex(rgb);
        this.hexInputValid = true;
        if (hexBox != null) {
            suppressBoxCallbacks = true;
            hexBox.setValue(this.draftColorHex);
            suppressBoxCallbacks = false;
        }
        if (statusColor == 0xFFFF7B72) {
            statusMessage = Component.empty();
        }
    }

    // ==================== METHOD A (DRAG & DROP) & METHOD B (FILE PICKER) ====================

    @Override
    public void onFilesDrop(List<Path> paths) {
        if (paths == null || paths.isEmpty()) return;
        loadCandidateImageFromPath(paths.get(0));
    }

    private void onBrowseFilesClicked() {
        if (NativeFilePicker.isDialogOpen() || savingInProgress) return;
        boolean allowPng = !snap.contains("ConfigAllowPng") || snap.getBoolean("ConfigAllowPng");
        boolean allowJpeg = !snap.contains("ConfigAllowJpeg") || snap.getBoolean("ConfigAllowJpeg");
        setStatus(Component.translatable("hn.party.logo.browsing"), 0xFFE5C579);
        NativeFilePicker.openLogoFileDialogAsync(
                Component.translatable("hn.party.logo.dialog_title").getString(),
                allowPng,
                allowJpeg,
                this::loadCandidateImageFromPath,
                () -> setStatus(Component.translatable("hn.party.logo.browse_cancelled"), 0xFFC9C2B0)
        );
    }

    public void loadCandidateImageFromPath(Path filePath) {
        if (filePath == null) return;
        boolean allowLogos = !snap.contains("ConfigAllowLogos") || snap.getBoolean("ConfigAllowLogos") || snap.getBoolean("IsAdmin");
        if (!allowLogos) {
            setStatus(Component.translatable("hn.party.logo.err.disabled"), 0xFFFF7B72);
            return;
        }
        try {
            if (!Files.isRegularFile(filePath)) {
                setStatus(Component.translatable("hn.party.logo.err.empty"), 0xFFFF7B72);
                return;
            }
            int maxBytes = snap.contains("ConfigMaxBytes") ? snap.getInt("ConfigMaxBytes") : 2_097_152;
            long actualSize = Files.size(filePath);
            if (actualSize > maxBytes) {
                setStatus(Component.translatable("hn.party.logo.err.too_large"), 0xFFFF7B72);
                return;
            }
            byte[] rawBytes = Files.readAllBytes(filePath);
            loadCandidateImageFromBytes(rawBytes);
        } catch (Exception e) {
            setStatus(Component.translatable("hn.party.logo.err.malformed"), 0xFFFF7B72);
        }
    }

    public void loadCandidateImageFromBytes(byte[] rawBytes) {
        int maxBytes = snap.contains("ConfigMaxBytes") ? snap.getInt("ConfigMaxBytes") : 2_097_152;
        int maxW = snap.contains("ConfigMaxW") ? snap.getInt("ConfigMaxW") : 2048;
        int maxH = snap.contains("ConfigMaxH") ? snap.getInt("ConfigMaxH") : 2048;
        boolean allowPng = !snap.contains("ConfigAllowPng") || snap.getBoolean("ConfigAllowPng");
        boolean allowJpeg = !snap.contains("ConfigAllowJpeg") || snap.getBoolean("ConfigAllowJpeg");
        try {
            PartyLogoImageProcessor.DecodedSource decoded = PartyLogoImageProcessor.validateAndDecodeSource(
                    rawBytes, maxBytes, maxW, maxH, allowPng, allowJpeg);
            this.stagedSource = decoded;
            this.markLogoRemoved = false;
            this.cropZoom = 1.0F;
            this.cropPanX = 0.0F;
            this.cropPanY = 0.0F;
            this.fitEntireImage = true;
            rebuildNormalizedPreview();
            setStatus(Component.translatable("hn.party.logo.ready_preview",
                    decoded.format().name(), decoded.width(), decoded.height()), 0xFF8CE09A);
        } catch (PartyLogoImageProcessor.LogoValidationException lve) {
            // Keep existing valid logo / previous valid staged state untouched!
            setStatus(Component.translatable(lve.reason().translationKey()), 0xFFFF7B72);
        }
    }

    private void rebuildNormalizedPreview() {
        if (stagedSource == null) return;
        int targetSize = snap.contains("ConfigNormSize") ? snap.getInt("ConfigNormSize") : 256;
        try {
            PartyLogoImageProcessor.CropParams cp = new PartyLogoImageProcessor.CropParams(
                    cropZoom, cropPanX, cropPanY, fitEntireImage);
            this.stagedNormalized = PartyLogoImageProcessor.renderNormalized(stagedSource, cp, targetSize);
            updatePreviewGpuTexture(this.stagedNormalized.pngBytes());
        } catch (PartyLogoImageProcessor.LogoValidationException lve) {
            setStatus(Component.translatable(lve.reason().translationKey()), 0xFFFF7B72);
        }
    }

    private void updatePreviewGpuTexture(byte[] pngBytes) {
        closePreviewGpuTexture();
        if (pngBytes == null || pngBytes.length == 0) return;
        try {
            NativeImage img = NativeImage.read(new ByteArrayInputStream(pngBytes));
            previewDynamicTexture = new DynamicTexture(img);
            previewDynamicTexture.setFilter(false, false);
            previewTextureLocation = ResourceLocation.fromNamespaceAndPath(
                    HistoricalNations.ID, "party_logo_preview/live");
            Minecraft.getInstance().getTextureManager().register(previewTextureLocation, previewDynamicTexture);
        } catch (Exception ignored) {
            closePreviewGpuTexture();
        }
    }

    private void closePreviewGpuTexture() {
        if (previewTextureLocation != null) {
            try { Minecraft.getInstance().getTextureManager().release(previewTextureLocation); } catch (Exception ignored) {}
            previewTextureLocation = null;
        }
        if (previewDynamicTexture != null) {
            try { previewDynamicTexture.close(); } catch (Exception ignored) {}
            previewDynamicTexture = null;
        }
    }

    // ==================== SAVE & UPLOAD WORKFLOW ====================

    private void onSaveChangesClicked() {
        if (savingInProgress) return;
        if (!hexInputValid || PartyColorUtil.normalizeHex(draftColorHex) == null) {
            setStatus(Component.translatable("hn.party.color.invalid_hex"), 0xFFFF7B72);
            return;
        }
        if (draftName == null || draftName.strip().isEmpty() || draftName.strip().length() > 64) {
            setStatus(Component.translatable("hn.party.err.invalid_name"), 0xFFFF7B72);
            return;
        }
        if (draftAbbr == null || !draftAbbr.strip().matches("[\\p{L}0-9]{1,8}")) {
            setStatus(Component.translatable("hn.party.err.invalid_abbr"), 0xFFFF7B72);
            return;
        }
        if (!snap.hasUUID("NationId")) return;
        UUID nationId = snap.getUUID("NationId");
        String partyId = snap.getString("PartyId");

        savingInProgress = true;
        if (stagedNormalized != null && !markLogoRemoved) {
            // Upload normalized 256x256 PNG via bounded chunks, then save identity/color!
            byte[] payload = stagedNormalized.pngBytes();
            String sha = stagedNormalized.sha256Hex();
            int chunkMax = snap.contains("ConfigChunkBytes") ? Math.max(4096, snap.getInt("ConfigChunkBytes")) : 16_384;
            int totalChunks = (payload.length + chunkMax - 1) / chunkMax;
            UUID sid = UUID.randomUUID();
            activeUploadSessionId = sid;
            pendingIdentitySaveAfterUpload = true;
            setStatus(Component.translatable("hn.party.logo.uploading", totalChunks), 0xFFE5C579);

            PartyBrandingNetwork.CHANNEL.sendToServer(
                    new PartyBrandingNetwork.LogoUploadBeginPacket(sid, nationId, partyId, payload.length, totalChunks, sha));
            for (int i = 0; i < totalChunks; i++) {
                int st = i * chunkMax;
                int len = Math.min(chunkMax, payload.length - st);
                byte[] slice = Arrays.copyOfRange(payload, st, st + len);
                PartyBrandingNetwork.CHANNEL.sendToServer(
                        new PartyBrandingNetwork.LogoUploadChunkPacket(sid, i, slice));
            }
        } else {
            sendIdentitySavePacket(markLogoRemoved);
        }
    }

    private void sendIdentitySavePacket(boolean removeLogoNow) {
        if (!snap.hasUUID("NationId")) {
            savingInProgress = false;
            return;
        }
        setStatus(Component.translatable("hn.party.saving"), 0xFFE5C579);
        PartyBrandingNetwork.CHANNEL.sendToServer(new PartyBrandingNetwork.SavePartyIdentityPacket(
                snap.getUUID("NationId"),
                snap.getString("PartyId"),
                draftName.strip(),
                draftAbbr.strip(),
                draftIdeology,
                PartyColorUtil.normalizeHex(draftColorHex),
                draftDescription == null ? "" : draftDescription.strip(),
                removeLogoNow
        ));
    }

    public void handleUploadResult(UUID sessionId, boolean success, String errorKey, String detail,
                                   String newLogoHash, int newLogoRevision, CompoundTag updatedSnapshot) {
        if (activeUploadSessionId != null && !activeUploadSessionId.equals(sessionId)) return;
        activeUploadSessionId = null;
        if (!success) {
            savingInProgress = false;
            pendingIdentitySaveAfterUpload = false;
            String base = (errorKey == null || errorKey.isEmpty())
                    ? "Upload failed."
                    : Component.translatable(errorKey).getString();
            setStatus(Component.literal(detail == null || detail.isEmpty() ? base : (base + " (" + detail + ")")), 0xFFFF7B72);
            return;
        }

        // Pre-warm local GPU cache immediately with our verified normalized PNG bytes!
        if (stagedNormalized != null && newLogoHash != null && newLogoHash.equals(stagedNormalized.sha256Hex())) {
            ClientPartyLogoCache.INSTANCE.registerPngOnRenderThread(newLogoHash, stagedNormalized.pngBytes());
        }
        this.savedLogoHash = newLogoHash == null ? "" : newLogoHash;
        this.stagedSource = null;
        this.stagedNormalized = null;
        this.markLogoRemoved = false;
        closePreviewGpuTexture();
        if (updatedSnapshot != null && !updatedSnapshot.isEmpty()) {
            this.snap = updatedSnapshot;
        }

        if (pendingIdentitySaveAfterUpload) {
            pendingIdentitySaveAfterUpload = false;
            sendIdentitySavePacket(false);
        } else {
            savingInProgress = false;
            setStatus(Component.translatable("hn.party.saved"), 0xFF8CE09A);
        }
    }

    public void handleServerActionAck(boolean success, String messageKey, String detail, CompoundTag updatedSnapshot) {
        savingInProgress = false;
        pendingIdentitySaveAfterUpload = false;
        if (updatedSnapshot != null && !updatedSnapshot.isEmpty()) {
            this.snap = updatedSnapshot;
            this.savedLogoHash = updatedSnapshot.getString("LogoHash");
        }
        if (success) {
            if (markLogoRemoved) {
                savedLogoHash = "";
                markLogoRemoved = false;
            }
            setStatus(Component.translatable(messageKey == null || messageKey.isEmpty() ? "hn.party.saved" : messageKey), 0xFF8CE09A);
            if (parent instanceof PartyProfileScreen pps && updatedSnapshot != null && !updatedSnapshot.isEmpty()) {
                pps.handleServerActionAck(true, "hn.party.saved", "", updatedSnapshot);
            }
        } else {
            String base = (messageKey == null || messageKey.isEmpty())
                    ? "Error"
                    : Component.translatable(messageKey).getString();
            setStatus(Component.literal(detail == null || detail.isEmpty() ? base : (base + " " + detail)), 0xFFFF7B72);
        }
    }

    private void setStatus(Component msg, int color) {
        this.statusMessage = msg == null ? Component.empty() : msg;
        this.statusColor = color;
    }

    // ==================== RENDERING ====================

    @Override
    public void render(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(gg);
        syncWidgetVisibility();

        // 1. HOI4 Metallic Panel & Header
        Hoi4Assets.drawTiledPanel(gg, panelX, panelY, panelW, panelH);
        Hoi4Assets.drawHeaderBar(gg, panelX + 8, panelY + 5, panelW - 16, 23);
        gg.drawString(this.font, Component.translatable("hn.party.customize.title"), panelX + 16, panelY + 13, 0xFFFFE7A8, true);
        Hoi4Assets.drawCloseButton(gg, closeX, closeY, closeSize, inRect(mouseX, mouseY, closeX, closeY, closeSize, closeSize));

        if (compactTabbedMode) {
            String[] tabNames = {
                    Component.translatable("hn.party.tab.identity").getString(),
                    Component.translatable("hn.party.tab.logo").getString(),
                    Component.translatable("hn.party.tab.color_preview").getString()
            };
            for (int i = 0; i < 3; i++) {
                int tx = topTabRects[i][0], ty = topTabRects[i][1], tw = topTabRects[i][2], th = topTabRects[i][3];
                Hoi4Assets.drawTab(gg, tx, ty, tw, th, compactTab == i, inRect(mouseX, mouseY, tx, ty, tw, th));
                gg.drawCenteredString(this.font, this.font.plainSubstrByWidth(tabNames[i], tw - 6),
                        tx + tw / 2, ty + 5, compactTab == i ? 0xFFFFE7A8 : 0xFFCFC8B8);
            }
        }

        if (!compactTabbedMode || compactTab == 0) {
            renderIdentityColumn(gg, mouseX, mouseY);
        }
        if (!compactTabbedMode || compactTab == 1) {
            renderLogoUploadColumn(gg, mouseX, mouseY);
        }
        if (!compactTabbedMode || compactTab == 2) {
            renderColorAndPreviewColumn(gg, mouseX, mouseY);
        }

        renderFooterBar(gg, mouseX, mouseY);

        super.render(gg, mouseX, mouseY, partialTick);

        if (ideologyDrawerOpen) {
            renderIdeologySelectorOverlay(gg, mouseX, mouseY);
        }
    }

    private void renderIdentityColumn(GuiGraphics gg, int mouseX, int mouseY) {
        int h = contentBottom - contentTop;
        gg.fill(col1X, contentTop, col1X + col1W, contentTop + h, 0xBB131819);
        gg.renderOutline(col1X, contentTop, col1W, h, 0xFF6B6049);

        gg.drawString(this.font, Component.translatable("hn.party.section.identity"), col1X + 6, contentTop + 5, 0xFFD9BC78, true);
        gg.drawString(this.font, Component.translatable("hn.party.field.name"), col1X + 6, contentTop + 16, 0xFFB8C0C4, false);
        gg.drawString(this.font, Component.translatable("hn.party.field.abbr"), col1X + 6, contentTop + 45, 0xFFB8C0C4, false);

        if (!compactTabbedMode) {
            gg.drawString(this.font, Component.translatable("hn.party.field.ideology"), col1X + 6, contentTop + 74, 0xFFB8C0C4, false);
        }

        // Ideology Selector Card Button
        PartyColorUtil.IdeologyVisual idVis = PartyColorUtil.visualFor(draftIdeology);
        boolean elecLocked = snap.getBoolean("ElectionActive") && !snap.getBoolean("IsAdmin");
        boolean hovId = !elecLocked && inRect(mouseX, mouseY, ideologyBtnX, ideologyBtnY, ideologyBtnW, ideologyBtnH);
        gg.fill(ideologyBtnX, ideologyBtnY, ideologyBtnX + ideologyBtnW, ideologyBtnY + ideologyBtnH,
                hovId ? 0xDD2A3438 : 0xCC1D2427);
        gg.renderOutline(ideologyBtnX, ideologyBtnY, ideologyBtnW, ideologyBtnH, hovId ? 0xFFFFDF8E : 0xFF8C7B56);
        int icSz = Math.max(14, ideologyBtnH - 4);
        PartyLogoRenderer.drawIdeologyIcon(gg, draftIdeology, ideologyBtnX + 3, ideologyBtnY + 2, icSz);
        String idTitle = Component.translatable(idVis.titleKey()).getString();
        gg.drawString(this.font, this.font.plainSubstrByWidth(idTitle + " ▾", ideologyBtnW - icSz - 10),
                ideologyBtnX + icSz + 6, ideologyBtnY + (ideologyBtnH - 8) / 2, 0xFFFFE7A8, false);

        int descLblY = compactTabbedMode ? (contentTop + 72) : (contentTop + 112);
        gg.drawString(this.font, Component.translatable("hn.party.field.manifesto"), col1X + 6, descLblY, 0xFFB8C0C4, false);

        // Read-only Leader & Founded info
        int infoY = (descBox != null ? descBox.getY() + descBox.getHeight() + 7 : descLblY + 26);
        if (infoY + 20 <= contentBottom - 3) {
            gg.fill(col1X + 6, infoY - 2, col1X + col1W - 6, infoY - 1, 0x447B6D4E);
            gg.drawString(this.font, this.font.plainSubstrByWidth(
                    Component.translatable("hn.party.field.leader").getString() + ": " + snap.getString("LeaderName"),
                    col1W - 12), col1X + 6, infoY + 2, 0xFFC9C2B0, false);
            if (infoY + 23 <= contentBottom - 2) {
                gg.drawString(this.font, this.font.plainSubstrByWidth(
                        Component.translatable("hn.party.field.founded").getString() + ": " + snap.getString("FoundedLabel"),
                        col1W - 12), col1X + 6, infoY + 13, 0xFFA6B0B5, false);
            }
            if (infoY + 46 <= contentBottom - 2 && !compactTabbedMode) {
                List<FormattedCharSequence> idDesc = this.font.split(Component.translatable(idVis.descKey()), col1W - 12);
                int dy = infoY + 27;
                for (int i = 0; i < Math.min(3, idDesc.size()) && dy + 9 <= contentBottom - 3; i++) {
                    gg.drawString(this.font, idDesc.get(i), col1X + 6, dy, 0xFF9BA6AB, false);
                    dy += 9;
                }
            }
        }
    }

    private void renderLogoUploadColumn(GuiGraphics gg, int mouseX, int mouseY) {
        int h = contentBottom - contentTop;
        gg.fill(col2X, contentTop, col2X + col2W, contentTop + h, 0xBB131819);
        gg.renderOutline(col2X, contentTop, col2W, h, 0xFF6B6049);

        gg.drawString(this.font, Component.translatable("hn.party.section.logo"), col2X + 6, contentTop + 5, 0xFFD9BC78, true);

        // Checkerboard transparency canvas + drop zone highlight
        boolean hovDrop = inRect(mouseX, mouseY, logoCanvasX, logoCanvasY, logoCanvasSize, logoCanvasSize);
        PartyLogoRenderer.drawCheckerboard(gg, logoCanvasX, logoCanvasY, logoCanvasSize, logoCanvasSize, 8);
        int borderCol = (hovDrop || stagedNormalized != null) ? 0xFFFFDF85 : 0xFF8C7B56;
        gg.renderOutline(logoCanvasX - 1, logoCanvasY - 1, logoCanvasSize + 2, logoCanvasSize + 2, borderCol);

        ResourceLocation activePreviewTex = markLogoRemoved ? null : previewTextureLocation;
        String effectiveHash = (markLogoRemoved || activePreviewTex != null) ? "" : savedLogoHash;
        PartyLogoRenderer.drawPartyLogoOrFallback(
                gg, this.font, activePreviewTex, snap.getString("PartyId"), effectiveHash,
                draftIdeology, draftAbbr, draftColorHex,
                logoCanvasX, logoCanvasY, logoCanvasSize, true);

        // Drag & Drop overlay banner along bottom of drop box when hovered or empty
        if (hovDrop || (activePreviewTex == null && effectiveHash.isEmpty())) {
            gg.fill(logoCanvasX, logoCanvasY + logoCanvasSize - 13, logoCanvasX + logoCanvasSize, logoCanvasY + logoCanvasSize, 0xBB101416);
            String dropTxt = Component.translatable("hn.party.logo.drag_drop_short").getString();
            gg.drawCenteredString(this.font, this.font.plainSubstrByWidth(dropTxt, logoCanvasSize - 4),
                    logoCanvasX + logoCanvasSize / 2, logoCanvasY + logoCanvasSize - 10, 0xFFFFE599);
        }

        // Browse Files & Remove Logo buttons
        boolean canBrowse = !NativeFilePicker.isDialogOpen() && !savingInProgress;
        Hoi4Assets.drawButton(gg, browseBtnX, browseBtnY, browseBtnW, browseBtnH,
                canBrowse && inRect(mouseX, mouseY, browseBtnX, browseBtnY, browseBtnW, browseBtnH), !canBrowse);
        gg.drawCenteredString(this.font, this.font.plainSubstrByWidth(
                Component.translatable("hn.party.logo.browse").getString(), browseBtnW - 4),
                browseBtnX + browseBtnW / 2, browseBtnY + 4, 0xFFFFE7A8);

        boolean hasRemovable = (stagedNormalized != null) || (!markLogoRemoved && !savedLogoHash.isEmpty());
        Hoi4Assets.drawButton(gg, removeLogoBtnX, removeLogoBtnY, removeLogoBtnW, removeLogoBtnH,
                hasRemovable && inRect(mouseX, mouseY, removeLogoBtnX, removeLogoBtnY, removeLogoBtnW, removeLogoBtnH), !hasRemovable);
        gg.drawCenteredString(this.font, this.font.plainSubstrByWidth(
                Component.translatable("hn.party.logo.remove").getString(), removeLogoBtnW - 4),
                removeLogoBtnX + removeLogoBtnW / 2, removeLogoBtnY + 4, hasRemovable ? 0xFFF2C6BC : 0xFF777777);

        // Interactive Crop / Zoom / Fit / Reset Adjustment Controls
        boolean hasStaged = stagedSource != null;
        Hoi4Assets.drawButton(gg, zoomOutBtnX, cropToolbarY, 16, cropBtnH,
                hasStaged && inRect(mouseX, mouseY, zoomOutBtnX, cropToolbarY, 16, cropBtnH), !hasStaged);
        gg.drawCenteredString(this.font, "-", zoomOutBtnX + 8, cropToolbarY + 4, hasStaged ? 0xFFEFE6D0 : 0xFF777777);

        Hoi4Assets.drawButton(gg, zoomInBtnX, cropToolbarY, 16, cropBtnH,
                hasStaged && inRect(mouseX, mouseY, zoomInBtnX, cropToolbarY, 16, cropBtnH), !hasStaged);
        gg.drawCenteredString(this.font, "+", zoomInBtnX + 8, cropToolbarY + 4, hasStaged ? 0xFFEFE6D0 : 0xFF777777);

        String modeLbl = Component.translatable(fitEntireImage ? "hn.party.logo.mode_fit" : "hn.party.logo.mode_crop").getString();
        Hoi4Assets.drawButton(gg, cropModeBtnX, cropToolbarY, cropModeBtnW, cropBtnH,
                hasStaged && inRect(mouseX, mouseY, cropModeBtnX, cropToolbarY, cropModeBtnW, cropBtnH), !hasStaged);
        gg.drawCenteredString(this.font, this.font.plainSubstrByWidth(modeLbl, cropModeBtnW - 4),
                cropModeBtnX + cropModeBtnW / 2, cropToolbarY + 4, hasStaged ? 0xFFEFE6D0 : 0xFF777777);

        Hoi4Assets.drawButton(gg, resetCropBtnX, cropToolbarY, resetCropBtnW, cropBtnH,
                hasStaged && inRect(mouseX, mouseY, resetCropBtnX, cropToolbarY, resetCropBtnW, cropBtnH), !hasStaged);
        gg.drawCenteredString(this.font, this.font.plainSubstrByWidth(
                Component.translatable("hn.party.logo.reset_adj").getString(), resetCropBtnW - 4),
                resetCropBtnX + resetCropBtnW / 2, cropToolbarY + 4, hasStaged ? 0xFFEFE6D0 : 0xFF777777);

        // Supported Formats, Max Size, and Upload Status Readout
        int metaX = compactTabbedMode ? browseBtnX : (col2X + 6);
        int metaW = compactTabbedMode ? (col2X + col2W - 6 - metaX) : (col2W - 12);
        int metaY = cropToolbarY + cropBtnH + 4;
        if (metaY + 9 <= contentBottom - 2) {
            boolean allowPng = !snap.contains("ConfigAllowPng") || snap.getBoolean("ConfigAllowPng");
            boolean allowJpeg = !snap.contains("ConfigAllowJpeg") || snap.getBoolean("ConfigAllowJpeg");
            String fmts = (allowPng && allowJpeg) ? "PNG, JPG, JPEG" : (allowPng ? "PNG" : "JPG, JPEG");
            int maxMb = Math.max(1, (snap.contains("ConfigMaxBytes") ? snap.getInt("ConfigMaxBytes") : 2_097_152) / (1024 * 1024));
            String fmtLine = fmts + " · Max " + maxMb + " MB";
            gg.drawString(this.font, this.font.plainSubstrByWidth(fmtLine, metaW), metaX, metaY, 0xFFA5B0B5, false);
            metaY += 10;
        }
        if (metaY + 9 <= contentBottom - 2) {
            String dragHint = hasStaged
                    ? String.format(Locale.ROOT, "Zoom %.2fx · Drag image to pan", cropZoom)
                    : Component.translatable("hn.party.logo.drag_drop_hint").getString();
            gg.drawString(this.font, this.font.plainSubstrByWidth(dragHint, metaW), metaX, metaY, 0xFFC9C2B0, false);
            metaY += 10;
        }
        if (!statusMessage.getString().isEmpty() && metaY + 9 <= contentBottom - 1) {
            gg.drawString(this.font, this.font.plainSubstrByWidth(statusMessage.getString(), metaW), metaX, metaY, statusColor, false);
        }
    }

    private void renderColorAndPreviewColumn(GuiGraphics gg, int mouseX, int mouseY) {
        int h = contentBottom - contentTop;
        gg.fill(col3X, contentTop, col3X + col3W, contentTop + h, 0xBB131819);
        gg.renderOutline(col3X, contentTop, col3W, h, 0xFF6B6049);

        gg.drawString(this.font, Component.translatable("hn.party.section.color_preview"), col3X + 6, contentTop + 5, 0xFFD9BC78, true);

        // 2D Saturation (X) x Brightness/Value (Y) Picker
        drawSaturationValueSquare(gg, svX, svY, svW, svH, this.hue);
        gg.renderOutline(svX - 1, svY - 1, svW + 2, svH + 2, 0xFF8C7B56);
        int curX = svX + Math.round(this.sat * (svW - 1));
        int curY = svY + Math.round((1.0F - this.val) * (svH - 1));
        gg.renderOutline(curX - 2, curY - 2, 5, 5, this.val > 0.5F ? 0xFF111111 : 0xFFFFFFFF);

        // Vertical Hue Slider (0..360)
        drawHueBar(gg, hueX, hueY, hueW, hueH);
        gg.renderOutline(hueX - 1, hueY - 1, hueW + 2, hueH + 2, 0xFF8C7B56);
        int hueMarkerY = hueY + Math.round((this.hue / 360.0F) * (hueH - 1));
        gg.fill(hueX - 1, hueMarkerY - 1, hueX + hueW + 1, hueMarkerY + 2, 0xFFFFFFFF);

        // Current vs New Swatches + RGB Readout next to hexBox
        int rgb = PartyColorUtil.parseRgb(draftColorHex, PartyColorUtil.DEFAULT_PARTY_RGB);
        if (hexBox != null && !compactTabbedMode) {
            int swX = hexBox.getX() + hexBox.getWidth() + 5;
            int swY = hexBox.getY();
            // Current (left half) vs New (right half)
            PartyLogoRenderer.drawColorSwatch(gg, originalColorHex, swX, swY, 13, 15, true);
            PartyLogoRenderer.drawColorSwatch(gg, draftColorHex, swX + 13, swY, 13, 15, true);
            String rgbTxt = ((rgb >> 16) & 0xFF) + "," + ((rgb >> 8) & 0xFF) + "," + (rgb & 0xFF);
            if (swX + 30 + this.font.width(rgbTxt) <= col3X + col3W - 4) {
                gg.drawString(this.font, rgbTxt, swX + 29, swY + 4, hexInputValid ? 0xFFC9C2B0 : 0xFFFF7B72, false);
            }
        }

        // 12 Predefined Historical Swatches (2 rows of 6)
        for (int i = 0; i < PartyColorUtil.HISTORICAL_SWATCHES.length; i++) {
            int row = i / 6;
            int col = i % 6;
            int sx = swatchStartX + col * swatchCellW;
            int sy = swatchStartY + row * (swatchCellH + 1);
            String swHex = PartyColorUtil.HISTORICAL_SWATCHES[i];
            PartyLogoRenderer.drawColorSwatch(gg, swHex, sx, sy, swatchCellW - 1, swatchCellH, true);
            if (swHex.equalsIgnoreCase(draftColorHex)) {
                gg.renderOutline(sx - 1, sy - 1, swatchCellW + 1, swatchCellH + 2, 0xFFFFE7A8);
            }
        }

        // 5-Context Live Preview Tabs
        String[] pvLabels = {"Card", "Ballot", "Seat", "Gov", "List"};
        for (int i = 0; i < PREVIEW_MODES.length; i++) {
            int tx = previewTabRects[i][0], ty = previewTabRects[i][1], tw = previewTabRects[i][2], th = previewTabRects[i][3];
            boolean act = (previewTab == i);
            gg.fill(tx, ty, tx + tw, ty + th, act ? 0xFF36403B : 0xFF1B2123);
            gg.renderOutline(tx, ty, tw, th, act ? 0xFFD9BC78 : 0xFF5A5240);
            gg.drawCenteredString(this.font, this.font.plainSubstrByWidth(pvLabels[i], tw - 2),
                    tx + tw / 2, ty + 3, act ? 0xFFFFE7A8 : 0xFFB5B0A4);
        }

        // Live Preview Viewport
        renderMultiContextLivePreview(gg);
    }

    private void renderMultiContextLivePreview(GuiGraphics gg) {
        gg.fill(previewBoxX, previewBoxY, previewBoxX + previewBoxW, previewBoxY + previewBoxH, 0xDD101415);
        gg.renderOutline(previewBoxX, previewBoxY, previewBoxW, previewBoxH, 0xFF7B6D4E);

        boolean liveColor = !snap.contains("ConfigLiveColorPreview") || snap.getBoolean("ConfigLiveColorPreview");
        String pvHex = liveColor ? draftColorHex : originalColorHex;
        int pvRgb = PartyColorUtil.parseRgb(pvHex, PartyColorUtil.DEFAULT_PARTY_RGB);
        ResourceLocation activePreviewTex = markLogoRemoved ? null : previewTextureLocation;
        String effectiveHash = (markLogoRemoved || activePreviewTex != null) ? "" : savedLogoHash;
        String pvName = (draftName == null || draftName.isBlank()) ? "Party Name" : draftName.strip();
        String pvAbbr = (draftAbbr == null || draftAbbr.isBlank()) ? "PRT" : draftAbbr.strip();

        int x = previewBoxX + 5;
        int y = previewBoxY + 5;
        int w = previewBoxW - 10;
        int h = previewBoxH - 10;

        switch (previewTab) {
            case 0 -> { // 1) Political Party Card
                gg.fill(x, y, x + w, y + 3, 0xFF000000 | pvRgb);
                int lsz = Math.min(28, Math.max(18, h - 8));
                PartyLogoRenderer.drawPartyLogoOrFallback(gg, this.font, activePreviewTex,
                        snap.getString("PartyId"), effectiveHash, draftIdeology, pvAbbr, pvHex,
                        x + 2, y + 6, lsz, true);
                int tx = x + lsz + 7;
                int tw = Math.max(20, x + w - tx);
                gg.drawString(this.font, this.font.plainSubstrByWidth(pvName, tw), tx, y + 6, 0xFFF5EFE0, false);
                gg.drawString(this.font, this.font.plainSubstrByWidth("[" + pvAbbr + "] · " + pvHex, tw),
                        tx, y + 17, PartyColorUtil.readableLabelOnDark(pvRgb), false);
            }
            case 1 -> { // 2) Physical Election Ballot Column
                int colW = Math.min(82, w - 4);
                int cx = x + (w - colW) / 2;
                gg.fill(cx, y, cx + colW, y + h, 0xFFF3EBDC); // Parchment ballot paper
                gg.renderOutline(cx, y, colW, h, 0xFF8C7E68);
                gg.fill(cx + 2, y + 2, cx + colW - 2, y + 5, 0xFF000000 | pvRgb);
                int lsz = Math.min(18, Math.max(12, h / 3));
                PartyLogoRenderer.drawPartyLogoOrFallback(gg, this.font, activePreviewTex,
                        snap.getString("PartyId"), effectiveHash, draftIdeology, pvAbbr, pvHex,
                        cx + (colW - lsz) / 2, y + 7, lsz, true);
                gg.drawCenteredString(this.font, this.font.plainSubstrByWidth(pvAbbr, colW - 6),
                        cx + colW / 2, y + 8 + lsz, 0xFF2B2721);
                if (this.minecraft != null && this.minecraft.player != null && y + 18 + lsz + 12 < y + h) {
                    PlayerFaceRenderer.draw(gg, this.minecraft.player.getSkinTextureLocation(),
                            cx + (colW - 10) / 2, y + 17 + lsz, 10);
                }
                int ringSz = Math.min(12, Math.max(8, h / 5));
                RenderSystem.enableBlend();
                gg.blit(BALLOT_RING, cx + (colW - ringSz) / 2, y + h - ringSz - 2, 0, 0, ringSz, ringSz, ringSz, ringSz);
                RenderSystem.disableBlend();
            }
            case 2 -> { // 3) Parliamentary Semicircle Seat Color
                int cx = x + w / 2;
                int cy = y + h - 8;
                int rad = Math.max(16, Math.min(w / 2 - 10, h - 14));
                int outline = PartyColorUtil.contrastOutlineArgb(pvRgb, true);
                for (int i = 0; i < 9; i++) {
                    double ang = Math.PI - (i / 8.0) * Math.PI;
                    int sx = cx + (int) Math.round(Math.cos(ang) * rad) - 3;
                    int sy = cy - (int) Math.round(Math.sin(ang) * rad) - 3;
                    int col = (i < 5) ? (0xFF000000 | pvRgb) : 0xFF474E54;
                    gg.fill(sx, sy, sx + 7, sy + 7, col);
                    gg.renderOutline(sx, sy, 7, 7, (i < 5) ? outline : 0xFF222629);
                }
                gg.drawCenteredString(this.font, pvAbbr + " (5/9)", cx, cy - 8, PartyColorUtil.readableLabelOnDark(pvRgb));
            }
            case 3 -> { // 4) Government Party Label
                int lsz = Math.min(20, Math.max(14, h - 10));
                PartyLogoRenderer.drawPartyLogoOrFallback(gg, this.font, activePreviewTex,
                        snap.getString("PartyId"), effectiveHash, draftIdeology, pvAbbr, pvHex,
                        x + 2, y + (h - lsz) / 2, lsz, true);
                int bx = x + lsz + 6;
                int bw = Math.max(30, w - lsz - 8);
                int by = y + (h - 16) / 2;
                gg.fill(bx, by, bx + bw, by + 16, 0xFF000000 | pvRgb);
                gg.renderOutline(bx, by, bw, 16, PartyColorUtil.contrastOutlineArgb(pvRgb, true));
                gg.drawCenteredString(this.font, this.font.plainSubstrByWidth(
                        Component.translatable("hn.party.status.government_party").getString() + ": " + pvAbbr, bw - 6),
                        bx + bw / 2, by + 4, PartyColorUtil.readableTextOn(pvRgb));
            }
            default -> { // 5) Political Party List Row
                int rh = Math.min(22, h);
                int ry = y + (h - rh) / 2;
                gg.fill(x, ry, x + w, ry + rh, 0xCC1E2628);
                gg.fill(x, ry, x + 3, ry + rh, 0xFF000000 | pvRgb);
                int lsz = Math.max(12, rh - 4);
                PartyLogoRenderer.drawPartyLogoOrFallback(gg, this.font, activePreviewTex,
                        snap.getString("PartyId"), effectiveHash, draftIdeology, pvAbbr, pvHex,
                        x + 6, ry + 2, lsz, true);
                gg.drawString(this.font, this.font.plainSubstrByWidth(pvName + " [" + pvAbbr + "]", Math.max(20, w - lsz - 14)),
                        x + lsz + 10, ry + (rh - 8) / 2, 0xFFEFE6D0, false);
            }
        }
    }

    private void renderFooterBar(GuiGraphics gg, int mouseX, int mouseY) {
        boolean canSave = !savingInProgress && hexInputValid;
        Hoi4Assets.drawButton(gg, saveBtnX, footerY, footerBtnW, footerBtnH,
                canSave && inRect(mouseX, mouseY, saveBtnX, footerY, footerBtnW, footerBtnH), !canSave);
        gg.drawCenteredString(this.font, this.font.plainSubstrByWidth(
                Component.translatable("hn.party.btn.save").getString(), footerBtnW - 6),
                saveBtnX + footerBtnW / 2, footerY + 5, canSave ? 0xFFFFE7A8 : 0xFF777777);

        boolean canResetLogo = !savingInProgress && (stagedNormalized != null || markLogoRemoved);
        Hoi4Assets.drawButton(gg, resetLogoBtnX, footerY, footerBtnW, footerBtnH,
                canResetLogo && inRect(mouseX, mouseY, resetLogoBtnX, footerY, footerBtnW, footerBtnH), !canResetLogo);
        gg.drawCenteredString(this.font, this.font.plainSubstrByWidth(
                Component.translatable("hn.party.btn.reset_logo").getString(), footerBtnW - 6),
                resetLogoBtnX + footerBtnW / 2, footerY + 5, canResetLogo ? 0xFFEFE6D0 : 0xFF777777);

        boolean canResetColor = !savingInProgress && !draftColorHex.equalsIgnoreCase(originalColorHex);
        Hoi4Assets.drawButton(gg, resetColorBtnX, footerY, footerBtnW, footerBtnH,
                canResetColor && inRect(mouseX, mouseY, resetColorBtnX, footerY, footerBtnW, footerBtnH), !canResetColor);
        gg.drawCenteredString(this.font, this.font.plainSubstrByWidth(
                Component.translatable("hn.party.btn.reset_color").getString(), footerBtnW - 6),
                resetColorBtnX + footerBtnW / 2, footerY + 5, canResetColor ? 0xFFEFE6D0 : 0xFF777777);

        Hoi4Assets.drawButton(gg, cancelBtnX, footerY, footerBtnW, footerBtnH,
                inRect(mouseX, mouseY, cancelBtnX, footerY, footerBtnW, footerBtnH), false);
        gg.drawCenteredString(this.font, this.font.plainSubstrByWidth(
                Component.translatable("hn.party.btn.cancel").getString(), footerBtnW - 6),
                cancelBtnX + footerBtnW / 2, footerY + 5, 0xFFF2D2C8);
    }

    private void renderIdeologySelectorOverlay(GuiGraphics gg, int mouseX, int mouseY) {
        gg.pose().pushPose();
        gg.pose().translate(0, 0, 250);
        gg.fill(0, 0, this.width, this.height, 0xAA000000);

        int dw = Math.min(440, panelW - 16);
        int dh = Math.min(268, panelH - 16);
        int dx = (this.width - dw) / 2;
        int dy = (this.height - dh) / 2;
        Hoi4Assets.drawTiledPanel(gg, dx, dy, dw, dh);
        Hoi4Assets.drawHeaderBar(gg, dx + 8, dy + 5, dw - 16, 22);
        gg.drawString(this.font, Component.translatable("hn.party.ideology.select_title"), dx + 16, dy + 12, 0xFFFFE7A8, true);
        Hoi4Assets.drawCloseButton(gg, dx + dw - 26, dy + 7, 16, inRect(mouseX, mouseY, dx + dw - 26, dy + 7, 16, 16));

        Politics.Ideology[] all = Politics.Ideology.values();
        int listX = dx + 12;
        int listY = dy + 31;
        int listW = dw - 24;
        int listH = dh - 41;
        int cardH = 34;
        int vis = Math.max(1, listH / cardH);
        int start = Math.max(0, Math.min(ideologyScroll, Math.max(0, all.length - vis)));

        for (int i = 0; i < vis && (start + i) < all.length; i++) {
            Politics.Ideology id = all[start + i];
            PartyColorUtil.IdeologyVisual visMeta = PartyColorUtil.visualFor(id);
            int cy = listY + i * cardH;
            boolean selected = id.name().equalsIgnoreCase(draftIdeology);
            boolean hov = inRect(mouseX, mouseY, listX, cy, listW, cardH - 2);
            gg.fill(listX, cy, listX + listW, cy + cardH - 2,
                    selected ? 0xEE2B3632 : (hov ? 0xDD242D2F : 0xCC161C1E));
            gg.renderOutline(listX, cy, listW, cardH - 2, selected ? 0xFFFFDF85 : (hov ? 0xFFB89E64 : 0xFF5A5240));
            gg.fill(listX + 1, cy + 1, listX + 4, cy + cardH - 3, 0xFF000000 | visMeta.defaultRgb());

            PartyLogoRenderer.drawIdeologyIcon(gg, id.name(), listX + 8, cy + 4, 24);
            String title = Component.translatable(visMeta.titleKey()).getString()
                    + (selected ? ("  [" + Component.translatable("hn.party.ideology.selected").getString() + "]") : "");
            gg.drawString(this.font, this.font.plainSubstrByWidth(title, listW - 42),
                    listX + 38, cy + 5, selected ? 0xFFFFE7A8 : 0xFFF2ECE0, true);
            gg.drawString(this.font, this.font.plainSubstrByWidth(
                    Component.translatable(visMeta.descKey()).getString(), listW - 42),
                    listX + 38, cy + 18, 0xFFB4BEC2, false);
        }
        gg.pose().popPose();
    }

    private static void drawSaturationValueSquare(GuiGraphics gg, int x, int y, int w, int h, float hue) {
        int cols = Math.min(24, Math.max(8, w / 4));
        int rows = Math.min(18, Math.max(6, h / 4));
        for (int r = 0; r < rows; r++) {
            int y0 = y + (r * h) / rows;
            int y1 = y + ((r + 1) * h) / rows;
            float v = 1.0F - ((r + 0.5F) / rows);
            for (int c = 0; c < cols; c++) {
                int x0 = x + (c * w) / cols;
                int x1 = x + ((c + 1) * w) / cols;
                float s = (c + 0.5F) / cols;
                int rgb = PartyColorUtil.hsvToRgb(hue, s, v);
                gg.fill(x0, y0, x1, y1, 0xFF000000 | rgb);
            }
        }
    }

    private static void drawHueBar(GuiGraphics gg, int x, int y, int w, int h) {
        int steps = Math.min(36, Math.max(12, h / 2));
        for (int i = 0; i < steps; i++) {
            int y0 = y + (i * h) / steps;
            int y1 = y + ((i + 1) * h) / steps;
            float hh = (i * 360.0F) / steps;
            int rgb = PartyColorUtil.hsvToRgb(hh, 1.0F, 1.0F);
            gg.fill(x, y0, x + w, y1, 0xFF000000 | rgb);
        }
    }

    // ==================== INPUT HANDLING ====================

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0) {
            if (ideologyDrawerOpen) {
                int dw = Math.min(440, panelW - 16);
                int dh = Math.min(268, panelH - 16);
                int dx = (this.width - dw) / 2;
                int dy = (this.height - dh) / 2;
                if (inRect(mouseX, mouseY, dx + dw - 26, dy + 7, 16, 16)
                        || !inRect(mouseX, mouseY, dx, dy, dw, dh)) {
                    ideologyDrawerOpen = false;
                    syncWidgetVisibility();
                    return true;
                }
                Politics.Ideology[] all = Politics.Ideology.values();
                int listX = dx + 12, listY = dy + 31, listW = dw - 24, listH = dh - 41, cardH = 34;
                int vis = Math.max(1, listH / cardH);
                int start = Math.max(0, Math.min(ideologyScroll, Math.max(0, all.length - vis)));
                if (inRect(mouseX, mouseY, listX, listY, listW, listH)) {
                    int idx = start + (int) ((mouseY - listY) / cardH);
                    if (idx >= 0 && idx < all.length) {
                        draftIdeology = all[idx].name();
                        ideologyDrawerOpen = false;
                        syncWidgetVisibility();
                        return true;
                    }
                }
                return true;
            }

            if (inRect(mouseX, mouseY, closeX, closeY, closeSize, closeSize)
                    || inRect(mouseX, mouseY, cancelBtnX, footerY, footerBtnW, footerBtnH)) {
                this.onClose();
                return true;
            }

            if (compactTabbedMode) {
                for (int i = 0; i < 3; i++) {
                    if (inRect(mouseX, mouseY, topTabRects[i][0], topTabRects[i][1], topTabRects[i][2], topTabRects[i][3])) {
                        compactTab = i;
                        syncWidgetVisibility();
                        return true;
                    }
                }
            }

            // Footer actions
            if (!savingInProgress && hexInputValid && inRect(mouseX, mouseY, saveBtnX, footerY, footerBtnW, footerBtnH)) {
                onSaveChangesClicked();
                return true;
            }
            if (!savingInProgress && (stagedNormalized != null || markLogoRemoved)
                    && inRect(mouseX, mouseY, resetLogoBtnX, footerY, footerBtnW, footerBtnH)) {
                stagedSource = null;
                stagedNormalized = null;
                markLogoRemoved = false;
                closePreviewGpuTexture();
                setStatus(Component.translatable("hn.party.logo.reset_done"), 0xFFC9C2B0);
                return true;
            }
            if (!savingInProgress && !draftColorHex.equalsIgnoreCase(originalColorHex)
                    && inRect(mouseX, mouseY, resetColorBtnX, footerY, footerBtnW, footerBtnH)) {
                applyHexInput(originalColorHex);
                if (hexBox != null) {
                    suppressBoxCallbacks = true;
                    hexBox.setValue(originalColorHex);
                    suppressBoxCallbacks = false;
                }
                setStatus(Component.translatable("hn.party.color.reset_done"), 0xFFC9C2B0);
                return true;
            }

            // Column 1: Ideology selector
            boolean elecLocked = snap.getBoolean("ElectionActive") && !snap.getBoolean("IsAdmin");
            if ((!compactTabbedMode || compactTab == 0) && !elecLocked
                    && inRect(mouseX, mouseY, ideologyBtnX, ideologyBtnY, ideologyBtnW, ideologyBtnH)) {
                ideologyDrawerOpen = true;
                syncWidgetVisibility();
                return true;
            }

            // Column 2: Logo Upload, Remove, Pan & Crop Controls
            if (!compactTabbedMode || compactTab == 1) {
                if (inRect(mouseX, mouseY, browseBtnX, browseBtnY, browseBtnW, browseBtnH)) {
                    onBrowseFilesClicked();
                    return true;
                }
                boolean hasRemovable = (stagedNormalized != null) || (!markLogoRemoved && !savedLogoHash.isEmpty());
                if (hasRemovable && inRect(mouseX, mouseY, removeLogoBtnX, removeLogoBtnY, removeLogoBtnW, removeLogoBtnH)) {
                    stagedSource = null;
                    stagedNormalized = null;
                    closePreviewGpuTexture();
                    markLogoRemoved = !savedLogoHash.isEmpty();
                    setStatus(Component.translatable("hn.party.logo.marked_remove"), 0xFFE5C579);
                    return true;
                }
                if (stagedSource != null) {
                    if (inRect(mouseX, mouseY, zoomOutBtnX, cropToolbarY, 16, cropBtnH)) {
                        cropZoom = Math.max(0.25F, cropZoom - 0.15F);
                        rebuildNormalizedPreview();
                        return true;
                    }
                    if (inRect(mouseX, mouseY, zoomInBtnX, cropToolbarY, 16, cropBtnH)) {
                        cropZoom = Math.min(4.0F, cropZoom + 0.15F);
                        rebuildNormalizedPreview();
                        return true;
                    }
                    if (inRect(mouseX, mouseY, cropModeBtnX, cropToolbarY, cropModeBtnW, cropBtnH)) {
                        fitEntireImage = !fitEntireImage;
                        rebuildNormalizedPreview();
                        return true;
                    }
                    if (inRect(mouseX, mouseY, resetCropBtnX, cropToolbarY, resetCropBtnW, cropBtnH)) {
                        cropZoom = 1.0F;
                        cropPanX = 0.0F;
                        cropPanY = 0.0F;
                        fitEntireImage = true;
                        rebuildNormalizedPreview();
                        return true;
                    }
                    if (inRect(mouseX, mouseY, logoCanvasX, logoCanvasY, logoCanvasSize, logoCanvasSize)) {
                        draggingLogoPan = true;
                        lastMouseX = mouseX;
                        lastMouseY = mouseY;
                        return true;
                    }
                }
            }

            // Column 3: HSV Color Picker, Swatches, and Preview Mode Tabs
            boolean allowColors = !snap.contains("ConfigAllowColors") || snap.getBoolean("ConfigAllowColors") || snap.getBoolean("IsAdmin");
            if (!compactTabbedMode || compactTab == 2) {
                if (allowColors && inRect(mouseX, mouseY, svX, svY, svW, svH)) {
                    draggingSv = true;
                    pickSvAt(mouseX, mouseY);
                    return true;
                }
                if (allowColors && inRect(mouseX, mouseY, hueX, hueY, hueW, hueH)) {
                    draggingHue = true;
                    pickHueAt(mouseY);
                    return true;
                }
                if (allowColors) {
                    for (int i = 0; i < PartyColorUtil.HISTORICAL_SWATCHES.length; i++) {
                        int row = i / 6, col = i % 6;
                        int sx = swatchStartX + col * swatchCellW;
                        int sy = swatchStartY + row * (swatchCellH + 1);
                        if (inRect(mouseX, mouseY, sx, sy, swatchCellW - 1, swatchCellH)) {
                            String picked = PartyColorUtil.HISTORICAL_SWATCHES[i];
                            applyHexInput(picked);
                            if (hexBox != null) {
                                suppressBoxCallbacks = true;
                                hexBox.setValue(picked);
                                suppressBoxCallbacks = false;
                            }
                            return true;
                        }
                    }
                }
                for (int i = 0; i < PREVIEW_MODES.length; i++) {
                    if (inRect(mouseX, mouseY, previewTabRects[i][0], previewTabRects[i][1], previewTabRects[i][2], previewTabRects[i][3])) {
                        previewTab = i;
                        return true;
                    }
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (button == 0) {
            if (draggingSv) {
                pickSvAt(mouseX, mouseY);
                return true;
            }
            if (draggingHue) {
                pickHueAt(mouseY);
                return true;
            }
            if (draggingLogoPan && stagedSource != null && logoCanvasSize > 0) {
                float dx = (float) ((mouseX - lastMouseX) / logoCanvasSize);
                float dy = (float) ((mouseY - lastMouseY) / logoCanvasSize);
                lastMouseX = mouseX;
                lastMouseY = mouseY;
                cropPanX = Mth.clamp(cropPanX + dx, -1.5F, 1.5F);
                cropPanY = Mth.clamp(cropPanY + dy, -1.5F, 1.5F);
                rebuildNormalizedPreview();
                return true;
            }
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        draggingSv = false;
        draggingHue = false;
        draggingLogoPan = false;
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if (ideologyDrawerOpen) {
            ideologyScroll = Math.max(0, ideologyScroll - (int) Math.signum(delta));
            return true;
        }
        if ((!compactTabbedMode || compactTab == 1) && stagedSource != null
                && inRect(mouseX, mouseY, logoCanvasX, logoCanvasY, logoCanvasSize, logoCanvasSize)) {
            cropZoom = Mth.clamp(cropZoom + (float) (delta * 0.12D), 0.25F, 4.0F);
            rebuildNormalizedPreview();
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, delta);
    }

    private void pickSvAt(double mx, double my) {
        this.sat = Mth.clamp((float) ((mx - svX) / Math.max(1, svW - 1)), 0.0F, 1.0F);
        this.val = 1.0F - Mth.clamp((float) ((my - svY) / Math.max(1, svH - 1)), 0.0F, 1.0F);
        updateColorFromHsv();
    }

    private void pickHueAt(double my) {
        this.hue = Mth.clamp((float) (((my - hueY) / Math.max(1, hueH - 1)) * 360.0D), 0.0F, 359.9F);
        updateColorFromHsv();
    }

    @Override
    public void tick() {
        if (nameBox != null) nameBox.tick();
        if (abbrBox != null) abbrBox.tick();
        if (descBox != null) descBox.tick();
        if (hexBox != null) hexBox.tick();
    }

    @Override
    public void removed() {
        closePreviewGpuTexture();
        super.removed();
    }

    @Override
    public void onClose() {
        closePreviewGpuTexture();
        if (this.minecraft != null) {
            this.minecraft.setScreen(parent);
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private static boolean inRect(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx <= x + w && my >= y && my <= y + h;
    }
}
