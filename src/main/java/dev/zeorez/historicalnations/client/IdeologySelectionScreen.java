package dev.zeorez.historicalnations.client;

import com.mojang.blaze3d.systems.RenderSystem;
import dev.zeorez.historicalnations.core.Politics;
import dev.zeorez.historicalnations.ideology.IdeologyModels.ElectionPolicyMode;
import dev.zeorez.historicalnations.ideology.IdeologyNetwork;
import dev.zeorez.historicalnations.ideology.IdeologyNetwork.Op;
import dev.zeorez.historicalnations.ideology.IdeologyNetwork.Request;
import dev.zeorez.historicalnations.ideology.IdeologyNetwork.ScreenMode;
import dev.zeorez.historicalnations.ideology.ModifierType;
import dev.zeorez.historicalnations.party.PartyColorUtil;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.lwjgl.glfw.GLFW;

import java.util.*;

/**
 * Professional grand-strategy Ideology Selection, Government Configuration & Confirmation Screen
 * styled after Hearts of Steel II / Historical Nations Core.
 *
 * Strictly client-side presentation: never mutates national political state without server authorization.
 */
public final class IdeologySelectionScreen extends Screen {
    // Hearts of Steel II & HNC Visual Identity Palette
    private static final int BG_STEEL = 0xFF131B22;
    private static final int CARD_DARK = 0xFF1A232B;
    private static final int CARD_HOVER = 0xFF24303B;
    private static final int CARD_SELECTED = 0xFF28352B;
    private static final int OLIVE_FILL = 0xFF354332;
    private static final int OLIVE_HOVER = 0xFF455742;
    private static final int GOLD_BRIGHT = 0xFFE5C579;
    private static final int GOLD_ANTIQUE = 0xFFC8A85A;
    private static final int GOLD_BORDER = 0xFF7C6942;
    private static final int IVORY = 0xFFEDE6D5;
    private static final int PARCHMENT = 0xFFC8BFA9;
    private static final int MUTED = 0xFF8C97A2;
    private static final int GOOD = 0xFF7CD87C;
    private static final int BAD = 0xFFE87A7A;
    private static final int WARN = 0xFFE8BE63;
    private static final int LOCK_BG = 0xFF1D2024;
    private static final int LOCK_TEXT = 0xFF737B84;

    private static int serial = (int) (System.currentTimeMillis() & 0xFFFF);

    private final Screen parent;
    private CompoundTag data;
    private Component feedback = Component.empty();
    private boolean feedbackOk = true;

    private int left, top, panelW, panelH;
    private int listX, listY, listW, listH;
    private int detailX, detailY, detailW, detailH;
    private int configX, configY, configW, configH;

    private EditBox searchBox;
    private String searchQuery = "";
    private final List<CompoundTag> filteredIdeologies = new ArrayList<>();
    private final Map<String, Float> hoverAnim = new HashMap<>();

    private String selectedIdeologyId = "NON_ALIGNED";
    private Politics.Government selectedGov = Politics.Government.PRESIDENTIAL_REPUBLIC;
    private ElectionPolicyMode selectedOptionalElection = ElectionPolicyMode.OPTIONAL;

    private int listScroll = 0;
    private int listMaxScroll = 0;
    private int detailScroll = 0;
    private int detailMaxScroll = 0;

    private boolean confirming = false;
    private int confirmScroll = 0;

    private final List<RectAction> clickTargets = new ArrayList<>();
    private final List<HoverTip> hoverTips = new ArrayList<>();

    private record RectAction(int x, int y, int w, int h, Runnable action) {
        boolean contains(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }

    private record HoverTip(int x, int y, int w, int h, List<Component> lines) {
        boolean contains(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }

    Screen parentScreen() { return parent; }

    public IdeologySelectionScreen(Screen parent, CompoundTag snapshot) {
        super(Component.translatable("hn.ideology.screen.title"));
        this.parent = parent;
        this.data = snapshot == null ? new CompoundTag() : snapshot;
        syncSelectionFromSnapshot(true);
    }

    public void accept(CompoundTag snapshot, Component fb, boolean ok) {
        this.data = snapshot == null ? new CompoundTag() : snapshot;
        if (fb != null && !fb.getString().isEmpty()) {
            this.feedback = fb;
            this.feedbackOk = ok;
        }
        this.confirming = false;
        syncSelectionFromSnapshot(false);
        rebuildFilter();
    }

    /** Visual-test helper to deterministically select an ideology & open confirmation overlay. */
    public void selectForPreview(String ideologyId, Politics.Government gov, boolean openConfirm) {
        this.selectedIdeologyId = ideologyId;
        if (gov != null) this.selectedGov = gov;
        else autoPickCompatibleGovernment(findIdeology(ideologyId));
        this.detailScroll = 0;
        this.confirming = openConfirm;
        this.confirmScroll = 0;
    }

    private void syncSelectionFromSnapshot(boolean initial) {
        if (initial) {
            String curIdeo = data.getString("currentIdeology");
            selectedIdeologyId = curIdeo.isBlank() ? "LIBERALISM" : curIdeo;
            String curGov = data.getString("currentGovernment");
            if (!curGov.isBlank()) {
                try { selectedGov = Politics.Government.valueOf(curGov); } catch (Exception ignored) {}
            } else {
                autoPickCompatibleGovernment(findIdeology(selectedIdeologyId));
            }
            String optMode = data.getString("optionalElectionChoice");
            selectedOptionalElection = ElectionPolicyMode.parse(optMode, ElectionPolicyMode.OPTIONAL);
        }
        CompoundTag def = findIdeology(selectedIdeologyId);
        if (def != null && !isGovCompatible(def, selectedGov)) {
            autoPickCompatibleGovernment(def);
        }
    }

    private void autoPickCompatibleGovernment(CompoundTag def) {
        if (def == null) return;
        String defGovStr = def.getString("defaultGov");
        try {
            Politics.Government dg = Politics.Government.valueOf(defGovStr);
            if (isGovCompatible(def, dg)) {
                selectedGov = dg;
                return;
            }
        } catch (Exception ignored) {}
        for (Politics.Government g : Politics.Government.values()) {
            if (isGovCompatible(def, g)) {
                selectedGov = g;
                return;
            }
        }
    }

    private CompoundTag findIdeology(String id) {
        if (id == null) return null;
        ListTag list = data.getList("ideologies", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag t = list.getCompound(i);
            if (id.equalsIgnoreCase(t.getString("id"))) return t;
        }
        return list.isEmpty() ? null : list.getCompound(0);
    }

    private boolean isGovCompatible(CompoundTag def, Politics.Government g) {
        if (def == null || g == null) return false;
        return def.getCompound("govCompat").getBoolean(g.name());
    }

    private String govElectionMode(CompoundTag def, Politics.Government g) {
        if (def == null || g == null) return "OPTIONAL";
        String m = def.getCompound("govElecMode").getString(g.name());
        return m.isBlank() ? "OPTIONAL" : m;
    }

    private boolean govElectionLocked(CompoundTag def, Politics.Government g) {
        return def != null && g != null && def.getCompound("govElecLocked").getBoolean(g.name());
    }

    private String govElectionReasonKey(CompoundTag def, Politics.Government g) {
        return def == null || g == null ? "" : def.getCompound("govElecReason").getString(g.name());
    }

    private void rebuildFilter() {
        filteredIdeologies.clear();
        String q = searchQuery == null ? "" : searchQuery.trim().toLowerCase(Locale.ROOT);
        ListTag list = data.getList("ideologies", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag t = list.getCompound(i);
            String id = t.getString("id");
            String title = Component.translatable(t.getString("titleKey")).getString();
            if (q.isEmpty() || id.toLowerCase(Locale.ROOT).contains(q) || title.toLowerCase(Locale.ROOT).contains(q)) {
                filteredIdeologies.add(t);
            }
        }
        int cardStep = cardHeight() + 4;
        listMaxScroll = Math.max(0, filteredIdeologies.size() * cardStep - listH + 4);
        listScroll = Math.max(0, Math.min(listScroll, listMaxScroll));
    }

    private int cardHeight() {
        return panelH < 260 ? 34 : 40;
    }

    @Override
    protected void init() {
        panelW = Math.min(604, width - 12);
        panelH = Math.min(344, height - 10);
        left = (width - panelW) / 2;
        top = (height - panelH) / 2;

        int pad = 10;
        int headerH = 26;
        configH = panelH < 260 ? 64 : 74;
        int mainY = top + headerH + 6;
        int mainH = Math.max(96, panelH - headerH - configH - 18);

        listW = Math.max(132, Math.min(204, (int) (panelW * 0.34)));
        listX = left + pad;
        listY = mainY + 18;
        listH = Math.max(60, mainH - 18);

        detailX = listX + listW + 8;
        detailY = mainY;
        detailW = (left + panelW - pad) - detailX;
        detailH = mainH;

        configX = left + pad;
        configY = mainY + mainH + 6;
        configW = panelW - pad * 2;

        searchBox = addRenderableWidget(new EditBox(font, listX + 1, mainY, listW - 2, 14,
                Component.translatable("hn.ideology.search")));
        searchBox.setMaxLength(32);
        searchBox.setHint(Component.translatable("hn.ideology.search").withStyle(ChatFormatting.DARK_GRAY));
        searchBox.setValue(searchQuery);
        searchBox.setResponder(s -> {
            searchQuery = s;
            rebuildFilter();
        });
        rebuildFilter();
    }

    @Override
    public void render(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        renderBackground(gg);
        clickTargets.clear();
        hoverTips.clear();

        // Outer grand-strategy frame
        Hoi4Assets.drawTiledPanel(gg, left, top, panelW, panelH);
        gg.renderOutline(left + 1, top + 1, panelW - 2, panelH - 2, GOLD_BORDER);

        // Header bar
        Hoi4Assets.drawHeaderBar(gg, left + 8, top + 6, panelW - 16, 22);
        String nationName = data.getString("nationName");
        String histDate = data.getString("histDateStr");
        Component headerTitle = Component.translatable("hn.ideology.screen.header");
        gg.drawString(font, headerTitle, left + 16, top + 13, GOLD_BRIGHT, true);
        if (!nationName.isEmpty()) {
            String meta = nationName + (histDate.isEmpty() ? "" : "  |  " + histDate);
            int maxMetaW = Math.max(60, panelW - font.width(headerTitle) - 135);
            String trimmedMeta = font.plainSubstrByWidth(meta, maxMetaW);
            gg.drawString(font, trimmedMeta, left + panelW - 110 - font.width(trimmedMeta), top + 13, PARCHMENT, false);
        }

        // Back button & Close button
        int closeX = left + panelW - 26;
        int closeY = top + 8;
        boolean closeHov = !confirming && mouseX >= closeX && mouseX < closeX + 18 && mouseY >= closeY && mouseY < closeY + 18;
        Hoi4Assets.drawCloseButton(gg, closeX, closeY, 18, closeHov);
        if (!confirming) clickTargets.add(new RectAction(closeX, closeY, 18, 18, this::onClose));

        int backW = 72;
        int backX = closeX - backW - 4;
        boolean backHov = !confirming && mouseX >= backX && mouseX < backX + backW && mouseY >= closeY && mouseY < closeY + 18;
        drawStyledButton(gg, backX, closeY, backW, 18, Component.translatable("hn.ideology.btn.overview"), backHov, false, false);
        if (!confirming) {
            clickTargets.add(new RectAction(backX, closeY, backW, 18, () -> {
                if (parent instanceof PoliticalOverviewScreen) {
                    minecraft.setScreen(parent);
                } else {
                    UUID nid = data.hasUUID("nationId") ? data.getUUID("nationId") : null;
                    IdeologyNetwork.sendToServer(Request.open(ScreenMode.OVERVIEW, nid));
                }
            }));
        }

        // Render widgets (search box)
        searchBox.visible = !confirming;
        super.render(gg, mouseX, mouseY, partialTick);

        // 1. Left Pane: Ideology Cards List
        renderIdeologyList(gg, confirming ? -999 : mouseX, confirming ? -999 : mouseY);

        // 2. Right Pane: Detailed Ideology Dossier
        CompoundTag selectedDef = findIdeology(selectedIdeologyId);
        renderIdeologyDetail(gg, selectedDef, confirming ? -999 : mouseX, confirming ? -999 : mouseY);

        // 3. Bottom Pane: Government Configuration & Election Policy
        renderGovernmentConfig(gg, selectedDef, confirming ? -999 : mouseX, confirming ? -999 : mouseY);

        // Feedback banner if any
        if (!feedback.getString().isEmpty() && !confirming) {
            int fy = top + panelH - 13;
            int col = feedbackOk ? GOOD : BAD;
            gg.drawCenteredString(font, font.plainSubstrByWidth(feedback.getString(), panelW - 30), left + panelW / 2, fy, col);
        }

        // 4. Confirmation Modal Overlay
        if (confirming && selectedDef != null) {
            renderConfirmationOverlay(gg, selectedDef, mouseX, mouseY);
        }

        // Tooltips (drawn strictly last!)
        for (HoverTip tip : hoverTips) {
            if (tip.contains(mouseX, mouseY) && !tip.lines().isEmpty()) {
                gg.renderComponentTooltip(font, tip.lines(), mouseX, mouseY);
                break;
            }
        }
    }

    private void renderIdeologyList(GuiGraphics gg, int mouseX, int mouseY) {
        gg.fill(listX, listY, listX + listW, listY + listH, BG_STEEL);
        gg.renderOutline(listX, listY, listW, listH, GOLD_BORDER);

        boolean neutralIcons = data.getBoolean("useNeutralIcons");
        String currentIdeo = data.getString("currentIdeology");
        boolean configured = data.getBoolean("configured");
        int ch = cardHeight();
        int step = ch + 4;

        gg.enableScissor(listX + 1, listY + 1, listX + listW - 1, listY + listH - 1);
        int y = listY + 3 - listScroll;
        for (CompoundTag def : filteredIdeologies) {
            String id = def.getString("id");
            if (y + ch >= listY && y <= listY + listH) {
                int cx = listX + 3;
                int cw = listW - 10;
                boolean isSel = id.equalsIgnoreCase(selectedIdeologyId);
                boolean isCur = configured && id.equalsIgnoreCase(currentIdeo);
                boolean enabled = def.getBoolean("enabled");
                boolean hov = mouseX >= cx && mouseX < cx + cw && mouseY >= Math.max(y, listY) && mouseY < Math.min(y + ch, listY + listH);

                // Smooth hover glow interpolation
                float targetAnim = (hov || isSel) ? 1.0f : 0.0f;
                float prevAnim = hoverAnim.getOrDefault(id, 0.0f);
                float nextAnim = prevAnim + (targetAnim - prevAnim) * 0.25f;
                hoverAnim.put(id, nextAnim);

                int bg = !enabled ? LOCK_BG : (isSel ? CARD_SELECTED : (hov ? CARD_HOVER : CARD_DARK));
                gg.fill(cx, y, cx + cw, y + ch, bg);
                if (nextAnim > 0.05f && enabled) {
                    int alpha = (int) (nextAnim * 38);
                    gg.fill(cx, y, cx + cw, y + ch, (alpha << 24) | 0xE5C579);
                }

                // Balanced ideology color strip on left edge
                int ideoRgb = PartyColorUtil.parseRgb(def.getString("colorHex"), 0x7D848A);
                gg.fill(cx, y, cx + 4, y + ch, 0xFF000000 | ideoRgb);

                // Border highlight
                int borderCol = isSel ? GOLD_BRIGHT : (hov ? GOLD_ANTIQUE : 0xFF39444E);
                gg.renderOutline(cx, y, cw, ch, borderCol);

                // Wikimedia Medallion Icon
                int iconSize = ch - 8;
                String iconId = neutralIcons ? def.getString("neutralIconId") : def.getString("iconId");
                IdeologyIcons.drawIcon(gg, iconId, neutralIcons, cx + 7, y + 4, iconSize);

                // Title & subtitle
                int tx = cx + 11 + iconSize;
                int availW = cw - (tx - cx) - 4;
                String title = Component.translatable(def.getString("titleKey")).getString();
                gg.drawString(font, font.plainSubstrByWidth(title, availW), tx, y + 5,
                        !enabled ? LOCK_TEXT : (isSel ? GOLD_BRIGHT : IVORY), isSel);

                // Current / Disabled / Economic badge
                if (isCur) {
                    String badge = Component.translatable("hn.ideology.badge.current").getString();
                    int bw = Math.min(availW, font.width(badge) + 8);
                    int by = y + ch - 13;
                    gg.fill(tx, by, tx + bw, by + 10, OLIVE_FILL);
                    gg.renderOutline(tx, by, bw, 10, GOLD_ANTIQUE);
                    gg.drawString(font, font.plainSubstrByWidth(badge, bw - 4), tx + 3, by + 1, GOLD_BRIGHT, false);
                } else if (!enabled) {
                    String badge = Component.translatable("hn.ideology.badge.disabled").getString();
                    gg.drawString(font, font.plainSubstrByWidth(badge, availW), tx, y + ch - 12, BAD, false);
                } else {
                    String econKey = "hn.ideology.econ." + def.getString("economicModel").toLowerCase(Locale.ROOT);
                    String econTxt = Component.translatable(econKey).getString();
                    gg.drawString(font, font.plainSubstrByWidth(econTxt, availW), tx, y + ch - 12, MUTED, false);
                }

                if (!confirming) {
                    final String pickedId = id;
                    clickTargets.add(new RectAction(cx, Math.max(y, listY), cw,
                            Math.min(y + ch, listY + listH) - Math.max(y, listY), () -> {
                        selectedIdeologyId = pickedId;
                        detailScroll = 0;
                        CompoundTag pickedDef = findIdeology(pickedId);
                        if (pickedDef != null && !isGovCompatible(pickedDef, selectedGov)) {
                            autoPickCompatibleGovernment(pickedDef);
                        }
                    }));
                }
            }
            y += step;
        }
        gg.disableScissor();

        // Scrollbar indicator
        if (listMaxScroll > 0) {
            int sbX = listX + listW - 5;
            gg.fill(sbX, listY + 2, sbX + 3, listY + listH - 2, 0xFF0E1419);
            int thumbH = Math.max(18, (int) ((listH - 4) * ((float) listH / (listH + listMaxScroll))));
            int thumbY = listY + 2 + (int) ((listH - 4 - thumbH) * ((float) listScroll / listMaxScroll));
            gg.fill(sbX, thumbY, sbX + 3, thumbY + thumbH, GOLD_ANTIQUE);
        }
    }

    private void renderIdeologyDetail(GuiGraphics gg, CompoundTag def, int mouseX, int mouseY) {
        gg.fill(detailX, detailY, detailX + detailW, detailY + detailH, BG_STEEL);
        gg.renderOutline(detailX, detailY, detailW, detailH, GOLD_BORDER);
        if (def == null) return;

        boolean neutralIcons = data.getBoolean("useNeutralIcons");
        int ideoRgb = PartyColorUtil.parseRgb(def.getString("colorHex"), 0x7D848A);

        gg.enableScissor(detailX + 1, detailY + 1, detailX + detailW - 1, detailY + detailH - 1);
        int pad = 8;
        int ix = detailX + pad;
        int iw = detailW - pad * 2 - 6;
        int y = detailY + 6 - detailScroll;
        int startY = y;

        // 1. Hero Header with Paper-tinted parchment sheen + Large Emblem
        int emblemSize = panelH < 260 ? 38 : 48;
        int heroH = Math.max(emblemSize + 10, 56);
        gg.fill(ix, y, ix + iw, y + heroH, CARD_DARK);
        gg.fill(ix, y, ix + iw, y + heroH, 0x14EDE6D5); // Subtle historical paper warmth
        gg.fill(ix, y, ix + iw, y + 3, 0xFF000000 | ideoRgb);
        gg.renderOutline(ix, y, iw, heroH, GOLD_BORDER);

        String iconId = neutralIcons ? def.getString("neutralIconId") : def.getString("iconId");
        gg.fill(ix + 5, y + 6, ix + 5 + emblemSize + 4, y + 6 + emblemSize + 4, 0xFF10161C);
        gg.renderOutline(ix + 5, y + 6, emblemSize + 4, emblemSize + 4, GOLD_ANTIQUE);
        IdeologyIcons.drawIcon(gg, iconId, neutralIcons, ix + 7, y + 8, emblemSize);

        int htx = ix + emblemSize + 15;
        int htw = iw - (htx - ix) - 6;
        Component titleComp = Component.translatable(def.getString("titleKey"));
        gg.drawString(font, font.plainSubstrByWidth(titleComp.getString(), htw), htx, y + 8, GOLD_BRIGHT, true);

        // Diplomatic group + economic model chips
        String econStr = Component.translatable("hn.ideology.econ." + def.getString("economicModel").toLowerCase(Locale.ROOT)).getString();
        String dipStr = Component.translatable("hn.ideology.group." + def.getString("diplomaticGroup").toLowerCase(Locale.ROOT)).getString();
        gg.drawString(font, font.plainSubstrByWidth(econStr + "  •  " + dipStr, htw), htx, y + 20, PARCHMENT, false);

        // Reform summary stats inline in hero
        String reformMeta = Component.translatable("hn.ideology.reform_meta_short",
                def.getInt("reformDays"), def.getInt("cooldownDays"), def.getInt("stabCost")).getString();
        gg.drawString(font, font.plainSubstrByWidth(reformMeta, htw), htx, y + 32, WARN, false);

        y += heroH + 6;

        // 2. Neutral Historical Description
        List<FormattedCharSequence> descLines = font.split(Component.translatable(def.getString("descKey")), iw - 4);
        for (FormattedCharSequence line : descLines) {
            gg.drawString(font, line, ix + 2, y, IVORY, false);
            y += 10;
        }
        y += 5;

        // 3. Actual Numerical Gameplay Modifiers Box
        y = drawSectionHeader(gg, ix, y, iw, Component.translatable("hn.ideology.section.modifiers"));
        CompoundTag mods = def.getCompound("modifiers");
        CompoundTag statuses = def.getCompound("modifierStatuses");
        List<String> modKeys = new ArrayList<>(mods.getAllKeys());
        modKeys.sort(Comparator.comparingInt(k -> {
            ModifierType mt = ModifierType.parse(k);
            return mt == null ? 999 : mt.ordinal();
        }));
        if (modKeys.isEmpty()) {
            gg.drawString(font, Component.translatable("hn.ideology.none_modifiers"), ix + 4, y, MUTED, false);
            y += 12;
        } else {
            boolean twoCol = iw >= 270;
            int colW = twoCol ? (iw - 6) / 2 : iw;
            int rowIdx = 0;
            for (String mk : modKeys) {
                ModifierType mt = ModifierType.parse(mk);
                if (mt == null) continue;
                double val = mods.getDouble(mk);
                String statusStr = statuses.getString(mk);
                boolean apiOnly = "EXTERNAL_API_ONLY".equals(statusStr);
                int mx = twoCol ? (ix + (rowIdx % 2) * (colW + 6)) : ix;
                int my = y + (twoCol ? (rowIdx / 2) * 14 : rowIdx * 14);

                gg.fill(mx, my, mx + colW, my + 12, CARD_DARK);
                String valTxt = mt.formatSigned(val) + (apiOnly ? " [API]" : "");
                int valCol = apiOnly ? MUTED : (mt.isBeneficial(val) ? GOOD : BAD);
                String lbl = Component.translatable(mt.titleKey).getString();
                int vw = font.width(valTxt);
                gg.drawString(font, font.plainSubstrByWidth(lbl, Math.max(24, colW - vw - 10)), mx + 4, my + 2, IVORY, false);
                gg.drawString(font, valTxt, mx + colW - vw - 4, my + 2, valCol, false);

                // Hover tooltip explaining actual gameplay hook & integration status
                if (my + 12 >= detailY && my <= detailY + detailH) {
                    List<Component> tip = new ArrayList<>();
                    tip.add(Component.translatable(mt.titleKey).withStyle(ChatFormatting.GOLD));
                    tip.add(Component.translatable(mt.hookKey).withStyle(ChatFormatting.GRAY));
                    tip.add(Component.translatable("hn.ideology.mod_status." + statusStr.toLowerCase(Locale.ROOT))
                            .withStyle(apiOnly ? ChatFormatting.YELLOW : ChatFormatting.GREEN));
                    hoverTips.add(new HoverTip(mx, Math.max(my, detailY), colW, 12, tip));
                }
                rowIdx++;
            }
            y += (twoCol ? ((rowIdx + 1) / 2) * 14 : rowIdx * 14) + 4;
        }

        // 4. Advantages & Disadvantages
        y = drawSectionHeader(gg, ix, y, iw, Component.translatable("hn.ideology.section.tradeoffs"));
        ListTag advs = def.getList("advs", Tag.TAG_STRING);
        for (int i = 0; i < advs.size(); i++) {
            List<FormattedCharSequence> lines = font.split(Component.literal("+ ").append(Component.translatable(advs.getString(i))), iw - 6);
            for (FormattedCharSequence ln : lines) {
                gg.drawString(font, ln, ix + 4, y, GOOD, false);
                y += 10;
            }
        }
        ListTag disadvs = def.getList("disadvs", Tag.TAG_STRING);
        for (int i = 0; i < disadvs.size(); i++) {
            List<FormattedCharSequence> lines = font.split(Component.literal("- ").append(Component.translatable(disadvs.getString(i))), iw - 6);
            for (FormattedCharSequence ln : lines) {
                gg.drawString(font, ln, ix + 4, y, BAD, false);
                y += 10;
            }
        }
        y += 4;

        // 5. Political Characteristics & Compatible Governments
        y = drawSectionHeader(gg, ix, y, iw, Component.translatable("hn.ideology.section.characteristics"));
        ListTag chars = def.getList("chars", Tag.TAG_STRING);
        for (int i = 0; i < chars.size(); i++) {
            List<FormattedCharSequence> lines = font.split(Component.literal("• ").append(Component.translatable(chars.getString(i))), iw - 6);
            for (FormattedCharSequence ln : lines) {
                gg.drawString(font, ln, ix + 4, y, PARCHMENT, false);
                y += 10;
            }
        }
        y += 4;

        // 6. Default Policies & Adoption Procedures
        y = drawSectionHeader(gg, ix, y, iw, Component.translatable("hn.ideology.section.procedures"));
        List<String> reqs = new ArrayList<>();
        if (def.getBoolean("reqParl")) reqs.add(Component.translatable("hn.ideology.req.parliament").getString());
        if (def.getBoolean("reqRef")) reqs.add(Component.translatable("hn.ideology.req.referendum").getString());
        if (def.getBoolean("reqCong")) reqs.add(Component.translatable("hn.ideology.req.party_congress").getString());
        if (reqs.isEmpty()) reqs.add(Component.translatable("hn.ideology.req.executive").getString());
        String procLine = Component.translatable("hn.ideology.req.label", String.join(", ", reqs)).getString();
        for (FormattedCharSequence ln : font.split(Component.literal(procLine), iw - 6)) {
            gg.drawString(font, ln, ix + 4, y, IVORY, false);
            y += 10;
        }

        // Default National Policies preview
        CompoundTag defPols = def.getCompound("defaultPolicies");
        if (!defPols.isEmpty()) {
            List<String> polLabels = new ArrayList<>();
            for (String dk : defPols.getAllKeys()) {
                String optId = defPols.getString(dk);
                polLabels.add(Component.translatable("hn.policy.opt." + optId.toLowerCase(Locale.ROOT) + ".title").getString());
            }
            String polSummary = Component.translatable("hn.ideology.default_policies_line", String.join(" · ", polLabels)).getString();
            for (FormattedCharSequence ln : font.split(Component.literal(polSummary), iw - 6)) {
                gg.drawString(font, ln, ix + 4, y, MUTED, false);
                y += 10;
            }
        }

        int totalContentH = (y - startY) + 10;
        detailMaxScroll = Math.max(0, totalContentH - detailH);
        detailScroll = Math.max(0, Math.min(detailScroll, detailMaxScroll));
        gg.disableScissor();

        if (detailMaxScroll > 0) {
            int sbX = detailX + detailW - 5;
            gg.fill(sbX, detailY + 2, sbX + 3, detailY + detailH - 2, 0xFF0E1419);
            int thumbH = Math.max(18, (int) ((detailH - 4) * ((float) detailH / (detailH + detailMaxScroll))));
            int thumbY = detailY + 2 + (int) ((detailH - 4 - thumbH) * ((float) detailScroll / detailMaxScroll));
            gg.fill(sbX, thumbY, sbX + 3, thumbY + thumbH, GOLD_ANTIQUE);
        }
    }

    private void renderGovernmentConfig(GuiGraphics gg, CompoundTag def, int mouseX, int mouseY) {
        gg.fill(configX, configY, configX + configW, configY + configH, CARD_DARK);
        gg.renderOutline(configX, configY, configW, configH, GOLD_BORDER);

        // Header line inside Government Config
        gg.drawString(font, Component.translatable("hn.ideology.gov_config.title"), configX + 8, configY + 5, GOLD_BRIGHT, false);

        // Row of 6 government chips
        Politics.Government[] govs = Politics.Government.values();
        int gx = configX + 6;
        int gy = configY + 17;
        int gap = 3;
        int gw = (configW - 12 - gap * (govs.length - 1)) / govs.length;
        int gh = configH < 68 ? 20 : 22;

        for (int i = 0; i < govs.length; i++) {
            Politics.Government g = govs[i];
            int bx = gx + i * (gw + gap);
            boolean compat = isGovCompatible(def, g);
            boolean sel = g == selectedGov;
            boolean hov = mouseX >= bx && mouseX < bx + gw && mouseY >= gy && mouseY < gy + gh;

            int fill = !compat ? LOCK_BG : (sel ? OLIVE_FILL : (hov ? CARD_HOVER : BG_STEEL));
            int out = !compat ? 0xFF333940 : (sel ? GOLD_BRIGHT : (hov ? GOLD_ANTIQUE : 0xFF47535E));
            gg.fill(bx, gy, bx + gw, gy + gh, fill);
            gg.renderOutline(bx, gy, gw, gh, out);

            String shortLbl = Component.translatable("hn.gov.short." + g.name().toLowerCase(Locale.ROOT)).getString();
            String drawTxt = (!compat ? "[X] " : "") + shortLbl;
            int col = !compat ? LOCK_TEXT : (sel ? GOLD_BRIGHT : IVORY);
            gg.drawCenteredString(font, font.plainSubstrByWidth(drawTxt, gw - 4), bx + gw / 2, gy + (gh - 8) / 2, col);

            String eMode = govElectionMode(def, g);
            List<Component> tip = new ArrayList<>();
            tip.add(Component.translatable("hn.gov." + g.name().toLowerCase(Locale.ROOT)).withStyle(ChatFormatting.GOLD));
            if (!compat) {
                tip.add(Component.translatable("hn.ideology.gov_incompatible",
                        Component.translatable(def != null ? def.getString("titleKey") : "hn.ideology.non_aligned.title"))
                        .withStyle(ChatFormatting.RED));
            } else {
                tip.add(Component.translatable("hn.ideology.election_mode." + eMode.toLowerCase(Locale.ROOT))
                        .withStyle("MANDATORY".equals(eMode) ? ChatFormatting.GREEN
                                : ("DISABLED".equals(eMode) ? ChatFormatting.RED : ChatFormatting.YELLOW)));
                String rKey = govElectionReasonKey(def, g);
                if (!rKey.isEmpty()) tip.add(Component.translatable(rKey).withStyle(ChatFormatting.GRAY));
            }
            hoverTips.add(new HoverTip(bx, gy, gw, gh, tip));

            if (compat && !confirming) {
                clickTargets.add(new RectAction(bx, gy, gw, gh, () -> selectedGov = g));
            }
        }

        // Bottom control row: Election Policy badge/toggle (left) + Adopt/Reform Action button (right)
        int rowY = gy + gh + 5;
        int rowH = Math.max(18, configY + configH - rowY - 5);

        String eMode = govElectionMode(def, selectedGov);
        boolean eLocked = govElectionLocked(def, selectedGov);
        int elecW = Math.min(260, (configW - 24) / 2);
        boolean elecHov = mouseX >= gx && mouseX < gx + elecW && mouseY >= rowY && mouseY < rowY + rowH;

        Component elecLabel;
        int elecFill, elecText;
        if ("MANDATORY".equals(eMode)) {
            elecLabel = Component.translatable("hn.ideology.elec_pill.mandatory_locked");
            elecFill = 0xFF213627;
            elecText = GOOD;
        } else if ("DISABLED".equals(eMode)) {
            elecLabel = Component.translatable("hn.ideology.elec_pill.disabled_locked");
            elecFill = 0xFF332022;
            elecText = BAD;
        } else {
            boolean on = selectedOptionalElection != ElectionPolicyMode.DISABLED;
            elecLabel = Component.translatable(on ? "hn.ideology.elec_pill.optional_on" : "hn.ideology.elec_pill.optional_off");
            elecFill = elecHov ? OLIVE_HOVER : (on ? OLIVE_FILL : CARD_HOVER);
            elecText = on ? GOLD_BRIGHT : PARCHMENT;
        }
        gg.fill(gx, rowY, gx + elecW, rowY + rowH, elecFill);
        gg.renderOutline(gx, rowY, elecW, rowH, eLocked ? 0xFF55606A : GOLD_ANTIQUE);
        gg.drawCenteredString(font, font.plainSubstrByWidth(elecLabel.getString(), elecW - 8),
                gx + elecW / 2, rowY + (rowH - 8) / 2, elecText);

        List<Component> elecTip = new ArrayList<>();
        elecTip.add(Component.translatable("hn.ideology.election_policy_heading").withStyle(ChatFormatting.GOLD));
        String rKey = govElectionReasonKey(def, selectedGov);
        if (!rKey.isEmpty()) elecTip.add(Component.translatable(rKey).withStyle(ChatFormatting.GRAY));
        if (!eLocked) {
            elecTip.add(Component.translatable("hn.ideology.elec_pill.click_toggle").withStyle(ChatFormatting.YELLOW));
            if (!confirming) {
                clickTargets.add(new RectAction(gx, rowY, elecW, rowH, () -> {
                    selectedOptionalElection = (selectedOptionalElection == ElectionPolicyMode.DISABLED)
                            ? ElectionPolicyMode.OPTIONAL : ElectionPolicyMode.DISABLED;
                }));
            }
        }
        hoverTips.add(new HoverTip(gx, rowY, elecW, rowH, elecTip));

        // Primary Adopt / Initiate Reform Button
        int btnW = Math.min(220, configW - elecW - 22);
        int btnX = configX + configW - btnW - 6;
        boolean configured = data.getBoolean("configured");
        boolean canReform = data.getBoolean("canReform");
        boolean hasActiveReform = data.contains("activeReform", Tag.TAG_COMPOUND);
        long cdDays = data.getLong("reformCooldownDays");
        boolean ideoEnabled = def != null && def.getBoolean("enabled");
        boolean compatNow = isGovCompatible(def, selectedGov);
        boolean unchanged = configured
                && selectedIdeologyId.equalsIgnoreCase(data.getString("currentIdeology"))
                && selectedGov.name().equalsIgnoreCase(data.getString("currentGovernment"))
                && (!"OPTIONAL".equals(eMode) || selectedOptionalElection.name().equalsIgnoreCase(data.getString("optionalElectionChoice")));

        String blockReason = null;
        if (!canReform) blockReason = Component.translatable("hn.ideology.err.no_authority").getString();
        else if (!ideoEnabled) blockReason = Component.translatable("hn.ideology.err.disabled").getString();
        else if (!compatNow) blockReason = Component.translatable("hn.ideology.err.incompatible").getString();
        else if (configured && hasActiveReform) blockReason = Component.translatable("hn.ideology.err.reform_active").getString();
        else if (configured && cdDays > 0) blockReason = Component.translatable("hn.ideology.err.cooldown", cdDays).getString();
        else if (unchanged) blockReason = Component.translatable("hn.ideology.err.no_change").getString();

        boolean enabledBtn = blockReason == null;
        boolean btnHov = enabledBtn && mouseX >= btnX && mouseX < btnX + btnW && mouseY >= rowY && mouseY < rowY + rowH;
        Component btnLabel = Component.translatable(configured ? "hn.ideology.btn.review_reform" : "hn.ideology.btn.adopt_initial");
        drawStyledButton(gg, btnX, rowY, btnW, rowH, btnLabel, btnHov, !enabledBtn, true);

        if (blockReason != null) {
            hoverTips.add(new HoverTip(btnX, rowY, btnW, rowH, List.of(Component.literal(blockReason).withStyle(ChatFormatting.RED))));
        } else if (!confirming) {
            clickTargets.add(new RectAction(btnX, rowY, btnW, rowH, () -> {
                confirming = true;
                confirmScroll = 0;
            }));
        }
    }

    private void renderConfirmationOverlay(GuiGraphics gg, CompoundTag proposedDef, int mouseX, int mouseY) {
        // Flush all buffered background font & GUI draws BEFORE elevating the confirmation modal layer!
        gg.flush();
        gg.pose().pushPose();
        gg.pose().translate(0.0f, 0.0f, 260.0f);

        gg.fill(0, 0, width, height, 0xCC06090D);

        int mw = Math.min(440, width - 24);
        int mh = Math.min(280, height - 20);
        int mx = (width - mw) / 2;
        int my = (height - mh) / 2;

        gg.fill(mx + 2, my + 2, mx + mw - 2, my + mh - 2, 0xFF131A22);
        Hoi4Assets.drawTiledPanel(gg, mx, my, mw, mh);
        gg.fill(mx + 6, my + 27, mx + mw - 6, my + mh - 6, 0xF0131A22);
        gg.renderOutline(mx + 1, my + 1, mw - 2, mh - 2, GOLD_BRIGHT);

        boolean configured = data.getBoolean("configured");
        boolean neutralIcons = data.getBoolean("useNeutralIcons");
        Hoi4Assets.drawHeaderBar(gg, mx + 8, my + 6, mw - 16, 20);
        gg.drawCenteredString(font, Component.translatable(configured ? "hn.ideology.confirm.title_reform" : "hn.ideology.confirm.title_initial"),
                mx + mw / 2, my + 12, GOLD_BRIGHT);

        int y = my + 32;
        int ix = mx + 12;
        int iw = mw - 24;

        // Side-by-side comparison boxes: Current -> Proposed
        int halfW = (iw - 22) / 2;
        int boxH = 44;
        CompoundTag curDef = findIdeology(data.getString("currentIdeology"));

        // Left: Current
        gg.fill(ix, y, ix + halfW, y + boxH, CARD_DARK);
        gg.renderOutline(ix, y, halfW, boxH, 0xFF4C5660);
        if (configured && curDef != null) {
            String curIcon = neutralIcons ? curDef.getString("neutralIconId") : curDef.getString("iconId");
            IdeologyIcons.drawIcon(gg, curIcon, neutralIcons, ix + 5, y + 6, 32);
            gg.drawString(font, Component.translatable("hn.ideology.confirm.current"), ix + 42, y + 5, MUTED, false);
            gg.drawString(font, font.plainSubstrByWidth(Component.translatable(curDef.getString("titleKey")).getString(), halfW - 46),
                    ix + 42, y + 16, IVORY, false);
            String curGov = data.getString("currentGovernment");
            gg.drawString(font, font.plainSubstrByWidth(Component.translatable("hn.gov.short." + curGov.toLowerCase(Locale.ROOT)).getString(), halfW - 46),
                    ix + 42, y + 28, PARCHMENT, false);
        } else {
            gg.drawCenteredString(font, Component.translatable("hn.ideology.confirm.unconfigured"), ix + halfW / 2, y + 18, MUTED);
        }

        // Center arrow
        gg.drawCenteredString(font, ">>>", ix + halfW + 11, y + 18, GOLD_BRIGHT);

        // Right: Proposed
        int rx = ix + halfW + 22;
        gg.fill(rx, y, rx + halfW, y + boxH, CARD_SELECTED);
        gg.renderOutline(rx, y, halfW, boxH, GOLD_BRIGHT);
        String propIcon = neutralIcons ? proposedDef.getString("neutralIconId") : proposedDef.getString("iconId");
        IdeologyIcons.drawIcon(gg, propIcon, neutralIcons, rx + 5, y + 6, 32);
        gg.drawString(font, Component.translatable("hn.ideology.confirm.proposed"), rx + 42, y + 5, GOLD_ANTIQUE, false);
        gg.drawString(font, font.plainSubstrByWidth(Component.translatable(proposedDef.getString("titleKey")).getString(), halfW - 46),
                rx + 42, y + 16, GOLD_BRIGHT, true);
        gg.drawString(font, font.plainSubstrByWidth(Component.translatable("hn.gov.short." + selectedGov.name().toLowerCase(Locale.ROOT)).getString(), halfW - 46),
                rx + 42, y + 28, IVORY, false);

        y += boxH + 8;

        // Modifier Diff Columns (Removed vs Newly Applied)
        int diffH = Math.max(58, mh - 166);
        int colW = (iw - 8) / 2;
        gg.fill(ix, y, ix + colW, y + diffH, BG_STEEL);
        gg.renderOutline(ix, y, colW, diffH, 0xFF6B3E3E);
        gg.drawString(font, Component.translatable("hn.ideology.confirm.removed_mods"), ix + 5, y + 4, BAD, false);

        int rColX = ix + colW + 8;
        gg.fill(rColX, y, rColX + colW, y + diffH, BG_STEEL);
        gg.renderOutline(rColX, y, colW, diffH, 0xFF3E6B47);
        gg.drawString(font, Component.translatable("hn.ideology.confirm.new_mods"), rColX + 5, y + 4, GOOD, false);

        CompoundTag oldMods = (configured && curDef != null) ? curDef.getCompound("modifiers") : new CompoundTag();
        CompoundTag newMods = proposedDef.getCompound("modifiers");

        int ly = y + 16;
        for (String k : oldMods.getAllKeys()) {
            if (ly + 10 > y + diffH - 2) break;
            ModifierType mt = ModifierType.parse(k);
            if (mt == null) continue;
            String line = mt.formatSigned(oldMods.getDouble(k)) + " " + Component.translatable(mt.titleKey).getString();
            gg.drawString(font, font.plainSubstrByWidth(line, colW - 10), ix + 5, ly, PARCHMENT, false);
            ly += 10;
        }
        int ry = y + 16;
        for (String k : newMods.getAllKeys()) {
            if (ry + 10 > y + diffH - 2) break;
            ModifierType mt = ModifierType.parse(k);
            if (mt == null) continue;
            double v = newMods.getDouble(k);
            String line = mt.formatSigned(v) + " " + Component.translatable(mt.titleKey).getString();
            gg.drawString(font, font.plainSubstrByWidth(line, colW - 10), rColX + 5, ry, mt.isBeneficial(v) ? GOOD : BAD, false);
            ry += 10;
        }

        y += diffH + 6;

        // Consequences & Election Rule Summary
        String eMode = govElectionMode(proposedDef, selectedGov);
        String effElec = "OPTIONAL".equals(eMode) ? selectedOptionalElection.name() : eMode;
        String elecLine = Component.translatable("hn.ideology.confirm.elec_rule",
                Component.translatable("hn.ideology.election_mode." + effElec.toLowerCase(Locale.ROOT))).getString();
        gg.drawString(font, font.plainSubstrByWidth(elecLine, iw - 4), ix + 2, y, GOLD_BRIGHT, false);
        y += 11;
        if (configured) {
            String consLine = Component.translatable("hn.ideology.confirm.consequences",
                    proposedDef.getInt("stabCost"), proposedDef.getInt("reformDays"), proposedDef.getInt("cooldownDays")).getString();
            gg.drawString(font, font.plainSubstrByWidth(consLine, iw - 4), ix + 2, y, WARN, false);
        } else {
            String initLine = Component.translatable("hn.ideology.confirm.initial_note").getString();
            gg.drawString(font, font.plainSubstrByWidth(initLine, iw - 4), ix + 2, y, GOOD, false);
        }

        // Confirm / Cancel Buttons
        int btnY = my + mh - 28;
        int btnW = 118;
        int cancelX = mx + mw / 2 - btnW - 8;
        int okX = mx + mw / 2 + 8;

        boolean cancelHov = mouseX >= cancelX && mouseX < cancelX + btnW && mouseY >= btnY && mouseY < btnY + 20;
        boolean okHov = mouseX >= okX && mouseX < okX + btnW && mouseY >= btnY && mouseY < btnY + 20;

        drawStyledButton(gg, cancelX, btnY, btnW, 20, Component.translatable("gui.cancel"), cancelHov, false, false);
        drawStyledButton(gg, okX, btnY, btnW, 20, Component.translatable("hn.ideology.confirm.execute"), okHov, false, true);

        gg.flush();
        gg.pose().popPose();

        clickTargets.add(new RectAction(cancelX, btnY, btnW, 20, () -> confirming = false));
        clickTargets.add(new RectAction(okX, btnY, btnW, 20, () -> submitSelectionToServer(proposedDef)));
    }

    private void submitSelectionToServer(CompoundTag proposedDef) {
        UUID nid = data.hasUUID("nationId") ? data.getUUID("nationId") : null;
        boolean configured = data.getBoolean("configured");
        String eMode = govElectionMode(proposedDef, selectedGov);
        String sendElec = "OPTIONAL".equals(eMode) ? selectedOptionalElection.name() : eMode;
        Op op = configured ? Op.INITIATE_REFORM : Op.INITIAL_CONFIGURE;
        IdeologyNetwork.sendToServer(new Request(
                ScreenMode.IDEOLOGY_SELECTOR,
                op,
                nid,
                proposedDef.getString("id"),
                selectedGov.name(),
                sendElec,
                "",
                ++serial
        ));
        confirming = false;
    }

    private int drawSectionHeader(GuiGraphics gg, int x, int y, int w, Component title) {
        gg.fill(x, y, x + w, y + 12, 0xFF212C35);
        gg.fill(x, y + 11, x + w, y + 12, GOLD_BORDER);
        gg.drawString(font, title, x + 4, y + 2, GOLD_BRIGHT, false);
        return y + 15;
    }

    private void drawStyledButton(GuiGraphics gg, int x, int y, int w, int h, Component label, boolean hovered, boolean disabled, boolean primary) {
        int bg = disabled ? LOCK_BG : (primary ? (hovered ? OLIVE_HOVER : OLIVE_FILL) : (hovered ? CARD_HOVER : CARD_DARK));
        int border = disabled ? 0xFF39414A : (hovered ? GOLD_BRIGHT : (primary ? GOLD_ANTIQUE : GOLD_BORDER));
        int txt = disabled ? LOCK_TEXT : (hovered ? GOLD_BRIGHT : IVORY);
        gg.fill(x, y, x + w, y + h, bg);
        gg.renderOutline(x, y, w, h, border);
        gg.drawCenteredString(font, font.plainSubstrByWidth(label.getString(), w - 6), x + w / 2, y + (h - 8) / 2, txt);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0) {
            for (int i = clickTargets.size() - 1; i >= 0; i--) {
                RectAction r = clickTargets.get(i);
                if (r.contains(mouseX, mouseY)) {
                    r.action().run();
                    return true;
                }
            }
        }
        return !confirming && super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if (confirming) {
            confirmScroll = Math.max(0, confirmScroll - (int) (delta * 14));
            return true;
        }
        if (mouseX >= listX && mouseX < listX + listW && mouseY >= listY && mouseY < listY + listH) {
            listScroll = Math.max(0, Math.min(listMaxScroll, listScroll - (int) (delta * 20)));
            return true;
        }
        if (mouseX >= detailX && mouseX < detailX + detailW && mouseY >= detailY && mouseY < detailY + detailH) {
            detailScroll = Math.max(0, Math.min(detailMaxScroll, detailScroll - (int) (delta * 18)));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, delta);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            if (confirming) {
                confirming = false;
                return true;
            }
            onClose();
            return true;
        }
        if (!confirming && !searchBox.isFocused() && !filteredIdeologies.isEmpty()) {
            if (keyCode == GLFW.GLFW_KEY_DOWN || keyCode == GLFW.GLFW_KEY_UP) {
                int idx = 0;
                for (int i = 0; i < filteredIdeologies.size(); i++) {
                    if (filteredIdeologies.get(i).getString("id").equalsIgnoreCase(selectedIdeologyId)) {
                        idx = i;
                        break;
                    }
                }
                int next = Math.floorMod(idx + (keyCode == GLFW.GLFW_KEY_DOWN ? 1 : -1), filteredIdeologies.size());
                CompoundTag picked = filteredIdeologies.get(next);
                selectedIdeologyId = picked.getString("id");
                detailScroll = 0;
                if (!isGovCompatible(picked, selectedGov)) autoPickCompatibleGovernment(picked);
                return true;
            }
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void onClose() {
        if (minecraft != null) minecraft.setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
