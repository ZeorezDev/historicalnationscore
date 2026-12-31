package dev.zeorez.historicalnations.client;

import com.mojang.blaze3d.systems.RenderSystem;
import dev.zeorez.historicalnations.military.MilitaryNetwork;
import dev.zeorez.historicalnations.military.MilitaryNetwork.Op;
import dev.zeorez.historicalnations.military.MilitaryNetwork.Request;
import dev.zeorez.historicalnations.military.MilitaryNetwork.Tab;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Military Command: Overview, Recruitment, Army and Laws. Renders only what the server sent; every
 * action is an intent the server validates again. Built from the original HOI4 window, tab, button,
 * idea frame, manpower and conscription-law textures.
 */
public final class MilitaryScreen extends Screen {
    private static MilitaryScreen current;
    private static int serial = (int) (System.currentTimeMillis() & 0xFFFF);
    private static int classIndex;
    private static boolean showCommanders;

    private CompoundTag data = new CompoundTag();
    private Tab tab;
    private int page;
    private String search = "";
    private UUID focus;
    private Component feedback = Component.empty();
    private boolean feedbackOk = true;
    private int debounce = -1;
    private boolean refitting;
    private boolean focusSearch;
    private int left, top, panelW, panelH;
    private EditBox searchBox;
    private final List<Hover> hovers = new ArrayList<>();

    private record Hover(int x, int y, int w, int h, List<Component> lines) {}

    private MilitaryScreen(Tab tab, UUID focus) {
        super(Component.translatable("hn.military.title"));
        this.tab = tab;
        this.focus = focus;
    }

    // ------------------------------------------------------------------ networking

    public static void open(Tab tab) {
        var mc = Minecraft.getInstance();
        if (mc.player == null) return;
        var screen = new MilitaryScreen(tab, null);
        current = screen;
        mc.setScreen(screen);
        screen.request(Op.NONE, null, "");
    }

    public static void receive(CompoundTag data, Component feedback, boolean success, boolean open) {
        var mc = Minecraft.getInstance();
        if (open) {
            Tab tab = Tab.OVERVIEW;
            try { tab = Tab.valueOf(data.getString("tab")); } catch (IllegalArgumentException ignored) {}
            var screen = mc.screen == current && current != null ? current : new MilitaryScreen(tab, null);
            screen.tab = tab;
            screen.focus = data.hasUUID("focus") ? data.getUUID("focus") : null;
            current = screen;
            screen.accept(data, feedback, success);
            if (mc.screen != screen) mc.setScreen(screen);
            return;
        }
        if (current == null || mc.screen != current) return;
        current.accept(data, feedback, success);
    }

    private void accept(CompoundTag data, Component feedback, boolean success) {
        this.data = data;
        this.page = data.getInt("page");
        if (!feedback.getString().isEmpty()) { this.feedback = feedback; this.feedbackOk = success; }
        refitting = false;
        if (minecraft != null) rebuildWidgets();
    }

    private void request(Op op, UUID subject, String value) {
        int s = op == Op.NONE ? 0 : ++serial;
        try {
            MilitaryNetwork.CHANNEL.sendToServer(new Request(tab, page, rowsFit(), search, focus, op, subject, value, s));
        } catch (IllegalArgumentException invalid) {
            feedback = Component.translatable("hn.military.error.client");
            feedbackOk = false;
        }
    }

    /** Rows of 22 px that fit between the list header and the pager at the current GUI scale. */
    private int rowsFit() {
        int h = Math.min(306, height - 16);
        return Math.max(1, Math.min(MilitaryNetwork.PAGE_SIZE, (h - 54 - 40 - 44) / 22));
    }

    private void switchTab(Tab t) {
        tab = t; page = 0; search = ""; focus = null; feedback = Component.empty();
        request(Op.NONE, null, "");
        rebuildWidgets();
    }

    // ------------------------------------------------------------------ layout

    @Override
    protected void init() {
        hovers.clear();
        panelW = Math.min(468, width - 16);
        panelH = Math.min(306, height - 16);
        left = (width - panelW) / 2;
        top = (height - panelH) / 2;
        addRenderableWidget(new HButton(left + panelW - 26, top + 6, 18, 18, Component.literal("✕"), true, this::onClose).tooltip("gui.done"));
        Tab[] tabs = Tab.values();
        int tx = left + 12, tw = (panelW - 24) / tabs.length;
        for (int i = 0; i < tabs.length; i++) {
            Tab t = tabs[i];
            addRenderableWidget(new TabButton(tx + tw * i, top + 30, tw - 2, 18, Component.translatable("hn.military.tab." + t.name().toLowerCase(Locale.ROOT)),
                    t == tab, () -> switchTab(t)));
        }
        searchBox = null;
        if (!data.contains("tab")) return;
        // A page opened by the server uses the full page size; ask once for what fits this window.
        if (!refitting && minecraft.getConnection() != null && data.getList("rows", Tag.TAG_COMPOUND).size() > rowsFit()) {
            refitting = true;
            request(Op.NONE, null, "");
        }
        if (data.getBoolean("noNation") || !data.getBoolean("available")) return;
        int x = left + 14, y = top + 54, w = panelW - 28;
        switch (tab) {
            case OVERVIEW -> overviewWidgets(x, y, w);
            case RECRUITMENT -> recruitmentWidgets(x, y, w);
            case ARMY -> armyWidgets(x, y, w);
            case LAWS -> lawWidgets(x, y, w);
        }
    }

    private void addSearch(int x, int y, int w) {
        searchBox = addRenderableWidget(new EditBox(font, x, y, w, 14, Component.translatable("hn.military.search")));
        searchBox.setMaxLength(32);
        searchBox.setHint(Component.translatable("hn.military.search").withStyle(ChatFormatting.DARK_GRAY));
        searchBox.setValue(search);
        if (focusSearch) { setInitialFocus(searchBox); searchBox.setFocused(true); }
        searchBox.setResponder(s -> { search = s; debounce = 6; focusSearch = true; });
    }

    private void addPager(int x, int y, int w) {
        int pages = Math.max(1, data.getInt("pages"));
        if (pages <= 1) return;
        addRenderableWidget(new HButton(x, y, 22, 14, Component.literal("<"), page > 0, () -> { page--; focus = null; request(Op.NONE, null, ""); }).tooltip("hn.military.page_previous"));
        addRenderableWidget(new HButton(x + w - 22, y, 22, 14, Component.literal(">"), page < pages - 1, () -> { page++; focus = null; request(Op.NONE, null, ""); }).tooltip("hn.military.page_next"));
    }

    private void overviewWidgets(int x, int y, int w) {
        int by = top + panelH - 40;
        boolean command = data.getBoolean("command");
        int bw = Math.min(150, (w - 12) / 3);
        addRenderableWidget(new HButton(x, by, bw, 18, Component.translatable("hn.military.recruit_soldier"), command, () -> switchTab(Tab.RECRUITMENT))
                .tooltip(command ? "hn.military.tip.recruit" : "hn.military.error.no_authority"));
        addRenderableWidget(new HButton(x + bw + 6, by, bw, 18, Component.translatable("hn.military.laws_button"), true, () -> switchTab(Tab.LAWS)));
        addRenderableWidget(new HButton(x + w - bw, by, bw, 18, Component.translatable("hn.military.open_native"), command,
                () -> request(Op.OPEN_NATIVE, null, "")).tooltip("hn.military.tip.open_native"));
    }

    private ListTag classes() { return data.getList("classes", Tag.TAG_COMPOUND); }

    private void recruitmentWidgets(int x, int y, int w) {
        var classes = classes();
        if (!classes.isEmpty()) {
            classIndex = Math.floorMod(classIndex, classes.size());
            addRenderableWidget(new HButton(x, y, 18, 16, Component.literal("<"), classes.size() > 1, () -> { classIndex--; rebuildWidgets(); }).tooltip("hn.military.class_previous"));
            addRenderableWidget(new HButton(x + 164, y, 18, 16, Component.literal(">"), classes.size() > 1, () -> { classIndex++; rebuildWidgets(); }).tooltip("hn.military.class_next"));
        }
        addSearch(x + w - 150, y + 1, 150);
        if (!data.getBoolean("command")) return;
        var rows = data.getList("rows", Tag.TAG_COMPOUND);
        int ry = y + 40;
        String classKey = classes.isEmpty() ? "" : classes.getCompound(classIndex).getString("key");
        for (int i = 0; i < Math.min(rows.size(), rowsFit()); i++) {
            var r = rows.getCompound(i);
            boolean eligible = r.getString("reason").isEmpty() && !classKey.isEmpty() && data.getCompound("stats").getInt("manpower") > 0;
            UUID id = r.getUUID("id");
            var b = new HButton(x + w - 74, ry + i * 22 + 2, 72, 16, Component.translatable("hn.military.recruit"), eligible,
                    () -> request(Op.RECRUIT, id, classKey));
            b.setTooltip(Tooltip.create(eligible ? Component.translatable("hn.military.tip.recruit_row", r.getString("name"))
                    : reasonText(r.getString("reason").isEmpty() ? "insufficient_manpower" : r.getString("reason"))));
            addRenderableWidget(b);
        }
        addPager(x, top + panelH - 40, w);
    }

    private void armyWidgets(int x, int y, int w) {
        int searchX = Math.max(x + w - 150, x + 262);
        if (x + w - searchX >= 60) addSearch(searchX, y + 1, x + w - searchX);
        boolean command = data.getBoolean("command");
        boolean high = data.getBoolean("high");
        if (high) addRenderableWidget(new HButton(x, y, 120, 16, Component.translatable(showCommanders ? "hn.military.show_soldiers" : "hn.military.commanders"),
                true, () -> { showCommanders = !showCommanders; rebuildWidgets(); }));
        int ry = y + 40;
        if (high && showCommanders) {
            var list = data.getList("commanders", Tag.TAG_COMPOUND);
            for (int i = 0; i < Math.min(list.size(), rowsFit()); i++) {
                var c = list.getCompound(i);
                UUID id = c.getUUID("id");
                boolean appointed = c.getBoolean("appointed");
                addRenderableWidget(new HButton(x + w - 94, ry + i * 22 + 2, 92, 16,
                        Component.translatable(appointed ? "hn.military.revoke" : "hn.military.appoint"), true,
                        () -> request(appointed ? Op.REVOKE : Op.APPOINT, id, "")));
            }
        } else if (command) {
            var rows = data.getList("rows", Tag.TAG_COMPOUND);
            boolean demob = data.getBoolean("demobilization");
            for (int i = 0; i < Math.min(rows.size(), rowsFit()); i++) {
                var r = rows.getCompound(i);
                UUID id = r.getUUID("id");
                boolean loaded = !"unloaded".equals(r.getString("status"));
                var discharge = new HButton(x + w - 74, ry + i * 22 + 2, 72, 16, Component.translatable("hn.military.discharge"), demob && loaded,
                        () -> request(Op.DISCHARGE, id, ""));
                discharge.setTooltip(Tooltip.create(!demob ? Component.translatable("hn.military.error.demobilization_disabled")
                        : !loaded ? Component.translatable("hn.military.error.not_loaded") : Component.translatable("hn.military.tip.discharge")));
                addRenderableWidget(discharge);
                if (!r.getBoolean("mine")) {
                    var cmd = new HButton(x + w - 150, ry + i * 22 + 2, 72, 16, Component.translatable("hn.military.take_command"), loaded,
                            () -> request(Op.COMMAND, id, ""));
                    cmd.setTooltip(Tooltip.create(Component.translatable("hn.military.tip.take_command")));
                    addRenderableWidget(cmd);
                }
            }
            addPager(x, top + panelH - 40, w);
        }
        if (command) addRenderableWidget(new HButton(x + 126, y, 130, 16, Component.translatable("hn.military.open_native"), true,
                () -> request(Op.OPEN_NATIVE, null, "")).tooltip("hn.military.tip.open_native"));
    }

    /** Law card height: full 50 px cards when the window allows, compact two-line cards otherwise. */
    private int lawCardHeight() {
        int avail = top + panelH - 44 - (top + 54);
        return Math.max(26, Math.min(50, (avail - 12) / 4));
    }

    private void lawWidgets(int x, int y, int w) {
        boolean high = data.getBoolean("high");
        boolean parliament = data.getBoolean("parliament");
        var laws = data.getList("laws", Tag.TAG_COMPOUND);
        int cw = (w - 6) / 2, ch = lawCardHeight();
        for (int i = 0; i < laws.size(); i++) {
            var l = laws.getCompound(i);
            if (!"AVAILABLE".equals(l.getString("state")) || !high) continue;
            int cx = x + (i % 2) * (cw + 6), cy = y + (i / 2) * (ch + 4);
            String id = l.getString("id");
            int bh = ch >= 44 ? 15 : 13;
            var b = new HButton(cx + cw - 70, ch >= 44 ? cy + ch - 19 : cy + (ch - bh) / 2, 64, bh,
                    Component.translatable(parliament ? "hn.military.propose" : "hn.military.enact"), true, () -> proposeLaw(id));
            b.setTooltip(Tooltip.create(Component.translatable(parliament ? "hn.military.tip.propose" : "hn.military.tip.enact")));
            addRenderableWidget(b);
        }
    }

    private void proposeLaw(String id) {
        String title = Component.translatable("hn.military.bill_title", Component.translatable(lawKey(id))).getString();
        if (title.length() > 64) title = title.substring(0, 64);
        request(Op.PROPOSE_LAW, null, id + "|" + title);
    }

    // ------------------------------------------------------------------ rendering

    @Override
    public void render(GuiGraphics gg, int mouseX, int mouseY, float partial) {
        renderBackground(gg);
        hovers.clear();
        Hoi4Assets.drawTiledPanel(gg, left, top, panelW, panelH);
        Hoi4Assets.drawHeaderBar(gg, left + 8, top + 5, panelW - 40, 22);
        MutableComponent heading = Component.translatable("hn.military.title");
        if (data.contains("nationName")) heading.append(Component.literal(" — " + data.getString("nationName")));
        int inset=data.hasUUID("nation") && FlagRenderer.draw(gg,true,data.getUUID("nation"),left+14,top+9,21,14)?25:0;
        gg.drawString(font, fit(heading.getString(), panelW - 60 - inset), left + 16 + inset, top + 12, 0xFFF1E3B8, true);
        int x = left + 14, y = top + 54, w = panelW - 28;
        if (!data.contains("tab")) {
            center(gg, Component.translatable("hn.military.loading"), y + 60, 0xFFBFB59A);
        } else if (!data.getBoolean("available")) {
            center(gg, Component.translatable("hn.military.error.unavailable"), y + 60, 0xFFE0A070);
        } else if (data.getBoolean("noNation")) {
            center(gg, Component.translatable("hn.military.stateless"), y + 60, 0xFFE0A070);
        } else {
            switch (tab) {
                case OVERVIEW -> renderOverview(gg, x, y, w);
                case RECRUITMENT -> renderRecruitment(gg, x, y, w);
                case ARMY -> renderArmy(gg, x, y, w);
                case LAWS -> renderLaws(gg, x, y, w);
            }
        }
        super.render(gg, mouseX, mouseY, partial);   // widgets above the page content
        if (!feedback.getString().isEmpty()) {
            Component line = Component.literal(feedbackOk ? "✔ " : "✖ ").append(feedback);
            gg.drawString(font, fit(line.getString(), panelW - 28), left + 14, top + panelH - 18, feedbackOk ? 0xFF9ED38A : 0xFFE88A7A, true);
        }
        for (var h : hovers) {
            if (mouseX >= h.x && mouseX < h.x + h.w && mouseY >= h.y && mouseY < h.y + h.h) {
                gg.renderComponentTooltip(font, h.lines, mouseX, mouseY);
                break;
            }
        }
    }

    private CompoundTag stats() { return data.getCompound("stats"); }
    private static String lawKey(String id) { return "hn.military.law." + id.toLowerCase(Locale.ROOT); }

    private void renderOverview(GuiGraphics gg, int x, int y, int w) {
        var s = stats();
        String law = s.getString("law");
        // Current conscription law in the original idea frame.
        boolean compact = panelH < 280;
        int bottom = top + panelH - 44;
        int cardW = Math.min(250, w * 3 / 5), cardH = compact ? 38 : 56;
        drawIdeaCard(gg, x, y, cardW, cardH, law, true);
        int tx = x + Math.min(40, cardH - 8) + 12, tw = cardW - (tx - x) - 6;
        gg.drawString(font, fit(Component.translatable(lawKey(law)).getString(), tw), tx, y + (compact ? 6 : 10), 0xFFF1E3B8, true);
        gg.drawString(font, fit(Component.translatable("hn.military.law_percent", s.getInt("percent")).getString(), tw), tx, y + (compact ? 17 : 22), 0xFFCFC4A0, false);
        gg.drawString(font, fit(Component.translatable("hn.military.conscription_law").getString(), tw), tx, y + (compact ? 27 : 36), 0xFF9E957A, false);
        hovers.add(new Hover(x, y, cardW, cardH, List.of(Component.translatable(lawKey(law)).withStyle(ChatFormatting.GOLD),
                Component.translatable(lawKey(law) + ".desc"))));
        // Available manpower headline.
        int hx = x + cardW + 10, hw = w - cardW - 10;
        if (hw > 90) {
            gg.fill(hx, y, hx + hw, y + cardH, 0x90101010);
            gg.renderOutline(hx, y, hw, cardH, 0xFF6E6047);
            RenderSystem.enableBlend();
            if (data.getBoolean("originalIcons")) gg.blit(Hoi4Assets.MANPOWER_ICON, hx + 8, y + (cardH - 27) / 2, 27, 27, 0, 0, 27, 27, 27, 27);
            RenderSystem.disableBlend();
            gg.drawString(font, fit(Component.translatable("hn.military.available_manpower").getString(), hw - 46), hx + 42, y + (compact ? 6 : 12), 0xFFCFC4A0, false);
            int manpower = s.getInt("manpower");
            gg.drawString(font, Integer.toString(manpower), hx + 42, y + (compact ? 18 : 28), manpower > 0 ? 0xFFF1E3B8 : 0xFFE88A7A, true);
            if (manpower <= 0 && !compact) gg.drawString(font, fit(Component.translatable("hn.military.error.insufficient_manpower").getString(), hw - 46), hx + 42, y + 40, 0xFFE88A7A, false);
            hovers.add(new Hover(hx, y, hw, cardH, List.of(Component.translatable("hn.military.available_manpower").withStyle(ChatFormatting.GOLD),
                    Component.translatable("hn.military.formula", s.getInt("adults"), s.getInt("percent"), s.getInt("quota"),
                            s.getInt("soldiers"), s.getInt("reserved"), s.getInt("manpower")))));
        }
        // Statistics grid.
        String[][] rows = {
                {"adult_population", "adults"}, {"children", "children"}, {"civilians", "civilians"},
                {"employed_workers", "employed"}, {"active_soldiers", "soldiers"}, {"military_quota", "quota"},
                {"reserved", "reserved"}, {"eligible", "eligible"}, {"casualties", "casualties"}, {"players", "humans"}};
        int step = compact ? 11 : 15, cell = compact ? 10 : 13, textY = compact ? 1 : 3;
        int gy = y + cardH + (compact ? 5 : 10), colW = (w - 10) / 2;
        for (int i = 0; i < rows.length; i++) {
            int cx = x + (i % 2) * (colW + 10), cy = gy + (i / 2) * step;
            gg.fill(cx, cy, cx + colW, cy + cell, i / 2 % 2 == 0 ? 0x50000000 : 0x30000000);
            gg.drawString(font, fit(Component.translatable("hn.military.stat." + rows[i][0]).getString(), colW - 50), cx + 4, cy + textY, 0xFFCFC4A0, false);
            String v = Integer.toString(stats().getInt(rows[i][1]));
            gg.drawString(font, v, cx + colW - 4 - font.width(v), cy + textY, 0xFFF1E3B8, false);
            hovers.add(new Hover(cx, cy, colW, cell, List.of(Component.translatable("hn.military.stat." + rows[i][0] + ".tip"))));
        }
        int fy = gy + 5 * step + 3;
        var notes = new ArrayList<Component>();
        notes.add(Component.translatable("hn.military.formula", s.getInt("adults"), s.getInt("percent"), s.getInt("quota"),
                s.getInt("soldiers"), s.getInt("reserved"), s.getInt("manpower")).withStyle(st -> st.withColor(0x9E957A)));
        if (data.contains("pendingLaw"))
            notes.add(0, Component.translatable("hn.military.pending_law", Component.translatable(lawKey(data.getString("pendingLaw"))),
                    data.getInt("pendingBill")).withStyle(st -> st.withColor(0xE8C770)));
        if (!data.getBoolean("command")) notes.add(0, Component.translatable("hn.military.view_only").withStyle(st -> st.withColor(0x9E957A)));
        for (var note : notes) {                     // only the lines that fit above the buttons
            if (fy + 9 > bottom) break;
            gg.drawString(font, fit(note.getString(), w), x, fy, note.getStyle().getColor() == null ? 0xFF9E957A : 0xFF000000 | note.getStyle().getColor().getValue(), false);
            fy += 12;
        }
    }

    private void renderRecruitment(GuiGraphics gg, int x, int y, int w) {
        var classes = classes();
        if (classes.isEmpty()) {
            gg.drawString(font, Component.translatable("hn.military.no_classes"), x, y + 4, 0xFFE88A7A, false);
        } else {
            var c = classes.getCompound(Math.floorMod(classIndex, classes.size()));
            String name = Component.translatable(c.getString("name")).getString();
            gg.fill(x + 20, y, x + 162, y + 16, 0x90101010);
            gg.drawCenteredString(font, fit(name, 138), x + 91, y + 4, 0xFFF1E3B8);
            Component cost = data.getBoolean("treasury")
                    ? Component.translatable("hn.military.cost_treasury", c.getInt("cost"))
                    : Component.translatable("hn.military.cost_native", c.getInt("cost"), currencyName(c.getString("currency")), data.getInt("wallet"));
            gg.drawString(font, fit(Component.translatable("hn.military.recruitment_cost").getString() + ": " + cost.getString(), w - 160), x, y + 22, 0xFFCFC4A0, false);
        }
        String mp = Component.translatable("hn.military.available_manpower").getString() + ": " + stats().getInt("manpower");
        gg.drawString(font, mp, x + w - font.width(mp), y + 22, stats().getInt("manpower") > 0 ? 0xFFF1E3B8 : 0xFFE88A7A, false);
        if (!data.getBoolean("command")) {
            center(gg, Component.translatable("hn.military.error.no_authority"), y + 80, 0xFFE0A070);
            return;
        }
        var rows = data.getList("rows", Tag.TAG_COMPOUND);
        int ry = y + 40;
        if (rows.isEmpty()) center(gg, Component.translatable("hn.military.no_citizens"), ry + 30, 0xFFBFB59A);
        UUID focusId = data.hasUUID("focus") ? data.getUUID("focus") : null;
        for (int i = 0; i < Math.min(rows.size(), rowsFit()); i++) {
            var r = rows.getCompound(i);
            int cy = ry + i * 22;
            boolean focused = focusId != null && focusId.equals(r.getUUID("id"));
            gg.fill(x, cy, x + w, cy + 20, focused ? 0x70604A20 : i % 2 == 0 ? 0x60000000 : 0x38000000);
            if (focused) gg.renderOutline(x, cy, w, 20, 0xFFD0B272);
            boolean eligible = r.getString("reason").isEmpty();
            gg.drawString(font, fit(r.getString("name"), 110), x + 4, cy + 2, 0xFFF1E3B8, false);
            gg.drawString(font, fit(r.getString("town"), 110), x + 4, cy + 11, 0xFF9E957A, false);
            gg.drawString(font, fit(jobText(r.getString("job")).getString(), 100), x + 120, cy + 6, 0xFFCFC4A0, false);
            Component status = eligible ? Component.literal("✔ ").append(Component.translatable("hn.military.eligible"))
                    : Component.literal("✖ ").append(reasonText(r.getString("reason")));
            gg.drawString(font, fit(status.getString(), w - 310), x + 226, cy + 6, eligible ? 0xFF9ED38A : 0xFFD49A80, false);
        }
        pagerLabel(gg, x, w);
    }

    private void renderArmy(GuiGraphics gg, int x, int y, int w) {
        var groups = data.getList("groups", Tag.TAG_COMPOUND);
        var summary = new StringBuilder(Component.translatable("hn.military.stat.active_soldiers").getString()).append(": ").append(stats().getInt("soldiers"));
        summary.append("   ").append(Component.translatable("hn.military.stat.casualties").getString()).append(": ").append(stats().getInt("casualties"));
        gg.drawString(font, fit(summary.toString(), w), x, y + 22, 0xFFCFC4A0, false);
        int ry = y + 40;
        if (data.getBoolean("high") && showCommanders) {
            var list = data.getList("commanders", Tag.TAG_COMPOUND);
            if (list.isEmpty()) center(gg, Component.translatable("hn.military.no_commanders"), ry + 30, 0xFFBFB59A);
            for (int i = 0; i < Math.min(list.size(), rowsFit()); i++) {
                var c = list.getCompound(i);
                int cy = ry + i * 22;
                gg.fill(x, cy, x + w, cy + 20, i % 2 == 0 ? 0x60000000 : 0x38000000);
                gg.drawString(font, fit(c.getString("name"), 160), x + 4, cy + 6, 0xFFF1E3B8, false);
                Component role = c.getBoolean("appointed") ? Component.literal("★ ").append(Component.translatable("hn.military.commander"))
                        : Component.translatable("hn.military.citizen");
                gg.drawString(font, role, x + 170, cy + 6, c.getBoolean("appointed") ? 0xFFE8C770 : 0xFF9E957A, false);
            }
            return;
        }
        if (!data.getBoolean("command")) {
            int gy = ry;
            for (int i = 0; i < Math.min(groups.size(), 8); i++) {
                var g = groups.getCompound(i);
                String who = "-".equals(g.getString("commander")) ? Component.translatable("hn.military.status.no_commander").getString() : g.getString("commander");
                gg.drawString(font, fit(who + " — " + g.getInt("count"), w), x, gy + i * 12, 0xFFCFC4A0, false);
            }
            center(gg, Component.translatable("hn.military.view_only"), ry + 110, 0xFF9E957A);
            return;
        }
        var rows = data.getList("rows", Tag.TAG_COMPOUND);
        if (rows.isEmpty()) center(gg, Component.translatable("hn.military.no_soldiers"), ry + 30, 0xFFBFB59A);
        for (int i = 0; i < Math.min(rows.size(), rowsFit()); i++) {
            var r = rows.getCompound(i);
            int cy = ry + i * 22;
            gg.fill(x, cy, x + w, cy + 20, i % 2 == 0 ? 0x60000000 : 0x38000000);
            RenderSystem.enableBlend();
            gg.blit(Hoi4Assets.ARMY_EXPERIENCE, x + 3, cy + 3, 14, 14, 0, 0, 14, 14, 14, 14);
            RenderSystem.disableBlend();
            gg.drawString(font, fit(r.getString("name"), 104), x + 20, cy + 2, 0xFFF1E3B8, false);
            gg.drawString(font, fit(Component.translatable(r.getString("class")).getString(), 104), x + 20, cy + 11, 0xFF9E957A, false);
            String commander = r.getString("commander").isEmpty() ? "-" : r.getString("commander");
            gg.drawString(font, fit(Component.translatable("hn.military.commander").getString() + ": " + commander, w - 290), x + 130, cy + 2, 0xFFCFC4A0, false);
            String status = r.getString("status");
            Component st = Component.literal("active".equals(status) ? "● " : "○ ").append(Component.translatable("hn.military.status." + status));
            gg.drawString(font, fit(st.getString() + " · " + r.getString("home"), w - 290), x + 130, cy + 11,
                    "active".equals(status) ? 0xFF9ED38A : 0xFFD49A80, false);
        }
        pagerLabel(gg, x, w);
    }

    private void renderLaws(GuiGraphics gg, int x, int y, int w) {
        var laws = data.getList("laws", Tag.TAG_COMPOUND);
        boolean parliament = data.getBoolean("parliament");
        int cw = (w - 6) / 2, ch = lawCardHeight();
        boolean compact = ch < 44;
        int iconRoom = Math.min(40, ch - 8) + 10;
        for (int i = 0; i < laws.size(); i++) {
            var l = laws.getCompound(i);
            int cx = x + (i % 2) * (cw + 6), cy = y + (i / 2) * (ch + 4);
            String id = l.getString("id"), state = l.getString("state");
            boolean currentLaw = "CURRENT".equals(state);
            boolean hasButton = "AVAILABLE".equals(state) && data.getBoolean("high");
            drawIdeaCard(gg, cx, cy, cw, ch, id, currentLaw || "AVAILABLE".equals(state));
            Component badge = Component.literal(switch (state) {
                case "CURRENT" -> "★ ";
                case "AVAILABLE" -> "○ ";
                case "LOCKED" -> "⛔ ";
                default -> "⌛ ";
            }).append(Component.translatable("hn.military.law_state." + state.toLowerCase(Locale.ROOT)));
            int color = switch (state) { case "CURRENT" -> 0xFFE8C770; case "AVAILABLE" -> 0xFF9ED38A; case "LOCKED" -> 0xFFB07A6A; default -> 0xFF8FB8E0; };
            int tx = cx + iconRoom, textW = cw - iconRoom - (hasButton ? 74 : 8);
            String quota = Component.translatable("hn.military.law_card_quota", l.getInt("percent"), l.getInt("quota")).getString();
            if (compact) {
                gg.drawString(font, fit(Component.translatable(lawKey(id)).getString(), textW), tx, cy + (ch / 2) - 10, currentLaw ? 0xFFF8E7A8 : 0xFFE6DCC0, true);
                String line = badge.getString() + " · " + quota;
                gg.drawString(font, fit(line, textW), tx, cy + (ch / 2) + 1, color, false);
            } else {
                gg.drawString(font, fit(Component.translatable(lawKey(id)).getString(), cw - iconRoom - 8), tx, cy + 6, currentLaw ? 0xFFF8E7A8 : 0xFFE6DCC0, true);
                gg.drawString(font, fit(quota, cw - iconRoom - 8), tx, cy + 18, 0xFFCFC4A0, false);
                gg.drawString(font, fit(badge.getString(), textW), tx, cy + 34, color, false);
            }
            var tip = new ArrayList<Component>();
            tip.add(Component.translatable(lawKey(id)).withStyle(ChatFormatting.GOLD));
            tip.add(Component.translatable("hn.military.law_card_quota", l.getInt("percent"), l.getInt("quota")));
            tip.add(Component.translatable(lawKey(id) + ".desc").withStyle(ChatFormatting.GRAY));
            tip.add(badge.copy().withStyle(ChatFormatting.WHITE));
            if (l.getBoolean("needsWar")) tip.add(Component.translatable("hn.military.requires_war").withStyle(ChatFormatting.RED));
            tip.add(Component.translatable(parliament ? "hn.military.requires_parliament" : "hn.military.requires_executive").withStyle(ChatFormatting.DARK_AQUA));
            tip.add(Component.translatable("hn.military.law_no_spawn").withStyle(ChatFormatting.DARK_GRAY));
            hovers.add(new Hover(cx, cy, hasButton ? cw - 72 : cw, ch, tip));
        }
        int fy = y + 4 * (ch + 4) + 2;
        if (data.contains("pendingLaw"))
            gg.drawString(font, fit(Component.translatable("hn.military.pending_law", Component.translatable(lawKey(data.getString("pendingLaw"))),
                    data.getInt("pendingBill")).getString(), w), x, Math.min(fy, top + panelH - 30), 0xFFE8C770, false);
        else if (!data.getBoolean("high"))
            gg.drawString(font, fit(Component.translatable("hn.military.laws_view_only").getString(), w), x, Math.min(fy, top + panelH - 30), 0xFF9E957A, false);
    }

    private void drawIdeaCard(GuiGraphics gg, int x, int y, int w, int h, String lawId, boolean bright) {
        RenderSystem.enableBlend();
        if (!bright) RenderSystem.setShaderColor(0.62F, 0.62F, 0.62F, 1F);
        gg.blit(Hoi4Assets.IDEA_ENTRY_BG, x, y, w, h, 0, 0, 337, 75, 337, 75);
        int icon = Math.min(40, h - 8);
        if (data.getBoolean("originalIcons")) gg.blit(Hoi4Assets.lawIcon(lawId), x + 5, y + (h - icon) / 2, icon, icon, 0, 0, 64, 64, 64, 64);
        else gg.fill(x + 5, y + (h - icon) / 2, x + 5 + icon, y + (h + icon) / 2, 0xFF5A5040);
        RenderSystem.setShaderColor(1F, 1F, 1F, 1F);
        RenderSystem.disableBlend();
    }

    private void pagerLabel(GuiGraphics gg, int x, int w) {
        int pages = Math.max(1, data.getInt("pages"));
        String label = Component.translatable("hn.military.page", page + 1, pages, data.getInt("total")).getString();
        gg.drawString(font, label, x + (w - font.width(label)) / 2, top + panelH - 37, 0xFFBFB59A, false);
    }

    private static Component currencyName(String id) {
        var item = net.minecraftforge.registries.ForgeRegistries.ITEMS.getValue(net.minecraft.resources.ResourceLocation.tryParse(id));
        return item == null ? Component.literal(id) : item.getDescription();
    }

    private static Component reasonText(String reason) { return Component.translatable("hn.military.error." + reason); }

    private static Component jobText(String job) {
        return switch (job) {
            case "civilian", "child", "dismissed_worker" -> Component.translatable("hn.military.job." + job);
            default -> {
                String key = "entity." + job.replace(':', '.');
                yield net.minecraft.client.resources.language.I18n.exists(key) ? Component.translatable(key) : Component.literal(job);
            }
        };
    }

    private void center(GuiGraphics gg, Component c, int y, int color) {
        gg.drawCenteredString(font, fit(c.getString(), panelW - 30), left + panelW / 2, y, color);
    }

    private String fit(String s, int width) {
        if (width <= 0) return "";
        if (font.width(s) <= width) return s;
        return font.plainSubstrByWidth(s, Math.max(0, width - font.width("…"))) + "…";
    }

    @Override
    public void tick() {
        if (searchBox != null) searchBox.tick();
        if (debounce > 0 && --debounce == 0) { page = 0; focus = null; request(Op.NONE, null, ""); }
    }

    @Override
    public boolean isPauseScreen() { return false; }

    @Override
    public void removed() { if (current == this) current = null; }

    // ------------------------------------------------------------------ widgets

    private class HButton extends AbstractButton {
        private final Runnable action;
        HButton(int x, int y, int w, int h, Component label, boolean enabled, Runnable action) {
            super(x, y, w, h, label);
            this.active = enabled;
            this.action = action;
        }
        HButton tooltip(String key) { setTooltip(Tooltip.create(Component.translatable(key))); return this; }
        @Override public void onPress() { action.run(); }
        @Override
        protected void renderWidget(GuiGraphics gg, int mouseX, int mouseY, float partial) {
            Hoi4Assets.drawButton(gg, getX(), getY(), width, height, isHoveredOrFocused(), !active);
            int color = active ? 0xFFF1E3B8 : 0xFF8A8270;
            gg.drawCenteredString(font, fit(getMessage().getString(), width - 6), getX() + width / 2, getY() + (height - 8) / 2, color);
        }
        @Override protected void updateWidgetNarration(NarrationElementOutput out) { defaultButtonNarrationText(out); }
    }

    private class TabButton extends HButton {
        private final boolean selected;
        TabButton(int x, int y, int w, int h, Component label, boolean selected, Runnable action) {
            super(x, y, w, h, label, true, action);
            this.selected = selected;
        }
        @Override
        protected void renderWidget(GuiGraphics gg, int mouseX, int mouseY, float partial) {
            Hoi4Assets.drawTab(gg, getX(), getY(), width, height, selected, isHoveredOrFocused());
            Component label = selected ? Component.literal("▸ ").append(getMessage()) : getMessage();
            gg.drawCenteredString(font, fit(label.getString(), width - 6), getX() + width / 2, getY() + (height - 8) / 2, selected ? 0xFFF8E7A8 : 0xFFCFC4A0);
        }
    }
}
