package dev.zeorez.historicalnations.client;

import dev.zeorez.historicalnations.industry.FactoryNetwork;
import dev.zeorez.historicalnations.industry.FactoryNetwork.*;
import dev.zeorez.historicalnations.industry.FactoryRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.network.chat.Component;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * 5-tab INDUSTRIAL MANAGEMENT GUI matching Historical Nations Core's dark anthracite & gold aesthetic:
 *   Tab 0: OVERVIEW
 *   Tab 1: EMPLOYEES
 *   Tab 2: MACHINERY
 *   Tab 3: PRODUCTION (with real 7-day bar chart + "No Data Available" empty state)
 *   Tab 4: SETTINGS
 */
public final class FactoryManagementScreen extends Screen {
    private static final int BG = 0xFF1B2224;
    private static final int CARD = 0xFF252E30;
    private static final int ROW_A = 0xFF2A3335;
    private static final int ROW_B = 0xFF232B2E;
    private static final int ROW_SEL = 0xFF394647;
    private static final int GOLD = 0xFFE5C579;
    private static final int CREAM = 0xFFEDE6D5;
    private static final int MUTED = 0xFFA4B0B2;
    private static final int BORDER = 0xFF71654C;
    private static final int GREEN = 0xFF7BC896;
    private static final int RED = 0xFFE07A68;
    private static final int AMBER = 0xFFE5B869;
    private static final int BLUE = 0xFF7CA7C9;

    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneOffset.UTC);
    private static final String[] TAB_KEYS = {"overview", "employees", "machinery", "production", "settings"};

    private final Screen parent;
    private FactorySnapshotPacket snap;
    private int activeTab;
    private int left, top, panelW, panelH, bottom;
    private int scroll = 0;

    // Interactive state
    private UUID selectedEmployee;
    private EditBox inviteBox;
    private EditBox renameBox;
    private EditBox descBox;
    private String inviteText = "";
    private String renameText = "";
    private String descText = "";
    private int sectorIndex = 0;
    private boolean confirmDelete = false;

    public FactoryManagementScreen(Screen parent, FactorySnapshotPacket snap) {
        super(Component.translatable("hn.industry.gui.title"));
        this.parent = parent;
        this.snap = snap;
        this.activeTab = Math.max(0, Math.min(4, snap.initialTab()));
        syncDraftFields();
    }

    public static void handleSnapshot(FactorySnapshotPacket pkt) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        if (mc.screen instanceof FactoryManagementScreen existing && existing.snap.factoryId().equals(pkt.factoryId())) {
            existing.snap = pkt;
            existing.activeTab = Math.max(0, Math.min(4, pkt.initialTab()));
            existing.confirmDelete = false;
            existing.syncDraftFields();
            existing.rebuildWidgets();
        } else {
            mc.setScreen(new FactoryManagementScreen(mc.screen, pkt));
        }
    }

    public static void handleClose(ClosePacket pkt) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof FactoryManagementScreen screen) {
            mc.setScreen(screen.parent);
        }
    }

    private void syncDraftFields() {
        if (renameText.isEmpty() || !renameText.equals(snap.name())) {
            renameText = snap.name();
        }
        if (descText.isEmpty() || !descText.equals(snap.description())) {
            descText = snap.description();
        }
        FactoryRegistry.Sector[] sectors = FactoryRegistry.Sector.values();
        for (int i = 0; i < sectors.length; i++) {
            if (sectors[i].name().equalsIgnoreCase(snap.sector())) {
                sectorIndex = i;
                break;
            }
        }
        if (selectedEmployee != null && snap.employees().stream().noneMatch(e -> e.id().equals(selectedEmployee))) {
            selectedEmployee = null;
        }
        if (selectedEmployee == null && !snap.employees().isEmpty()) {
            selectedEmployee = snap.employees().get(0).id();
        }
    }

    private static Component tr(String key, Object... args) {
        return Component.translatable("hn.industry." + key, args);
    }

    private void sendAction(Action action, String arg1, String arg2) {
        FactoryNetwork.CHANNEL.sendToServer(new ActionPacket(snap.factoryId(), action, arg1, arg2, activeTab));
    }

    private Button flatBtn(int x, int y, int w, int h, Component label, boolean selected, Runnable onClick) {
        return addRenderableWidget(new Button(x, y, w, h, label, b -> onClick.run(), supplier -> supplier.get()) {
            @Override
            protected void renderWidget(GuiGraphics g, int mx, int my, float pt) {
                int bx = getX(), by = getY();
                int fill = !active ? 0xFF212728 : isHoveredOrFocused() ? 0xFF445250 : selected ? 0xFF3E453B : 0xFF2D3638;
                g.fill(bx, by, bx + width, by + height, fill);
                g.fill(bx, by + height - 1, bx + width, by + height, selected ? GOLD : BORDER);
                String t = trim(getMessage().getString(), width - 6);
                g.drawCenteredString(font, t, bx + width / 2, by + (height - 8) / 2, !active ? MUTED : selected ? GOLD : CREAM);
            }
        });
    }

    @Override
    protected void init() {
        panelW = Math.min(760, width - 16);
        panelH = Math.min(410, height - 14);
        left = (width - panelW) / 2;
        top = (height - panelH) / 2;
        bottom = top + panelH;

        // Top-right Refresh & Close buttons
        flatBtn(left + panelW - 48, top + 5, 42, 16, Component.translatable("hn.panel.back"), false, this::onClose);
        flatBtn(left + panelW - 108, top + 5, 56, 16, tr("gui.refresh"), false, () -> sendAction(Action.REFRESH, "", ""));

        // 5 Navigation Tabs
        int tx = left + 8;
        int tw = panelW - 16;
        for (int i = 0; i < TAB_KEYS.length; i++) {
            final int tabIdx = i;
            int a = tx + tw * i / TAB_KEYS.length;
            int b = tx + tw * (i + 1) / TAB_KEYS.length;
            flatBtn(a, top + 25, b - a - 2, 17, tr("gui.tab." + TAB_KEYS[i]), activeTab == tabIdx, () -> {
                activeTab = tabIdx;
                scroll = 0;
                confirmDelete = false;
                rebuildWidgets();
            });
        }

        int bodyTop = top + 48;
        int bodyX = left + 10;
        int bodyW = panelW - 20;

        switch (activeTab) {
            case 1 -> initEmployeesTab(bodyX, bodyTop, bodyW);
            case 2 -> initMachineryTab(bodyX, bodyTop, bodyW);
            case 3 -> initProductionTab(bodyX, bodyTop, bodyW);
            case 4 -> initSettingsTab(bodyX, bodyTop, bodyW);
            default -> {}
        }
    }

    private void initEmployeesTab(int x, int y, int w) {
        if (snap.canManageStaff()) {
            inviteBox = addRenderableWidget(new EditBox(font, x, y, 160, 16, tr("gui.invite_placeholder")));
            inviteBox.setMaxLength(32);
            inviteBox.setHint(tr("gui.invite_placeholder"));
            inviteBox.setValue(inviteText);
            inviteBox.setResponder(v -> inviteText = v);

            flatBtn(x + 164, y, 76, 16, tr("gui.invite"), true, () -> {
                if (!inviteText.isBlank()) {
                    sendAction(Action.INVITE_STAFF, inviteText.trim(), "");
                    inviteText = "";
                }
            });
        }

        // Scroll buttons
        if (snap.employees().size() > 6) {
            flatBtn(x + w - 58, bottom - 22, 26, 16, Component.literal("▲"), false, () -> { scroll = Math.max(0, scroll - 1); rebuildWidgets(); });
            flatBtn(x + w - 28, bottom - 22, 26, 16, Component.literal("▼"), false, () -> { scroll = Math.min(Math.max(0, snap.employees().size() - 6), scroll + 1); rebuildWidgets(); });
        }

        // Selected employee controls (right column)
        if (snap.canManageStaff() && selectedEmployee != null) {
            EmployeeDto emp = snap.employees().stream().filter(e -> e.id().equals(selectedEmployee)).findFirst().orElse(null);
            if (emp != null) {
                int rx = x + (int) (w * 0.56f) + 6;
                int rw = w - (int) (w * 0.56f) - 6;
                int ry = y + 36;

                // Cycle role button
                flatBtn(rx, ry, rw / 2 - 2, 16, tr("gui.cycle_role"), false, () -> {
                    FactoryRegistry.Role[] roles = FactoryRegistry.Role.values();
                    int idx = 0;
                    for (int i = 0; i < roles.length; i++) {
                        if (roles[i].name().equals(emp.role())) {
                            idx = (i + 1) % roles.length;
                            break;
                        }
                    }
                    sendAction(Action.SET_ROLE, emp.id().toString(), roles[idx].name());
                });

                // Remove button
                flatBtn(rx + rw / 2 + 2, ry, rw / 2 - 2, 16, tr("gui.remove_staff"), false, () -> {
                    sendAction(Action.REMOVE_STAFF, emp.id().toString(), "");
                });
                ry += 20;

                if (!"—".equals(emp.salarySummary())) {
                    flatBtn(rx, ry, rw, 16, tr("gui.cancel_salary"), false, () -> {
                        sendAction(Action.CANCEL_SALARY, emp.id().toString(), "");
                    });
                    ry += 20;
                }

                // Granular permission toggles (2 columns)
                FactoryRegistry.Permission[] perms = FactoryRegistry.Permission.values();
                int colW = (rw - 4) / 2;
                for (int i = 0; i < perms.length; i++) {
                    FactoryRegistry.Permission p = perms[i];
                    boolean has = emp.permissions().contains(p.name());
                    int px = rx + (i % 2) * (colW + 4);
                    int py = ry + 14 + (i / 2) * 19;
                    if (py + 16 > bottom - 26) break;
                    Button pb = flatBtn(px, py, colW, 16,
                            Component.literal((has ? "✓ " : "✕ ") + shortPerm(p.name())),
                            has,
                            () -> sendAction(Action.TOGGLE_PERM, emp.id().toString(), p.name()));
                    pb.setTooltip(Tooltip.create(Component.literal(p.name())));
                }
            }
        }
    }

    private void initMachineryTab(int x, int y, int w) {
        int maxRows = Math.max(1, (bottom - 28 - (y + 38)) / 18);
        if (snap.machines().size() > maxRows) {
            flatBtn(x + w - 58, bottom - 22, 26, 16, Component.literal("▲"), false, () -> scroll = Math.max(0, scroll - 1));
            flatBtn(x + w - 28, bottom - 22, 26, 16, Component.literal("▼"), false, () -> scroll = Math.min(Math.max(0, snap.machines().size() - maxRows), scroll + 1));
        }
    }

    private void initProductionTab(int x, int y, int w) {
        int tableTop = y + 128;
        int maxRows = Math.max(1, (bottom - 28 - tableTop) / 16);
        if (snap.outputs().size() > maxRows) {
            flatBtn(x + w - 58, bottom - 22, 26, 16, Component.literal("▲"), false, () -> scroll = Math.max(0, scroll - 1));
            flatBtn(x + w - 28, bottom - 22, 26, 16, Component.literal("▼"), false, () -> scroll = Math.min(Math.max(0, snap.outputs().size() - maxRows), scroll + 1));
        }
    }

    private void initSettingsTab(int x, int y, int w) {
        int leftW = (int) (w * 0.54f);
        int ry = y;
        if (snap.canManage()) {
            renameBox = addRenderableWidget(new EditBox(font, x, ry + 12, leftW - 76, 16, tr("gui.rename")));
            renameBox.setMaxLength(48);
            renameBox.setValue(renameText);
            renameBox.setResponder(v -> renameText = v);
            flatBtn(x + leftW - 72, ry + 12, 72, 16, tr("gui.rename"), false, () -> {
                if (!renameText.isBlank()) sendAction(Action.RENAME, renameText.trim(), "");
            });
            ry += 36;

            descBox = addRenderableWidget(new EditBox(font, x, ry + 12, leftW - 76, 16, tr("gui.description")));
            descBox.setMaxLength(160);
            descBox.setValue(descText);
            descBox.setResponder(v -> descText = v);
            flatBtn(x + leftW - 72, ry + 12, 72, 16, tr("gui.save"), false, () -> {
                sendAction(Action.SET_DESCRIPTION, descText.trim(), "");
            });
            ry += 36;

            FactoryRegistry.Sector[] sectors = FactoryRegistry.Sector.values();
            String secName = sectors[sectorIndex % sectors.length].name();
            flatBtn(x, ry + 12, leftW - 76, 16, Component.literal(secName), false, () -> {
                sectorIndex = (sectorIndex + 1) % sectors.length;
                rebuildWidgets();
            });
            flatBtn(x + leftW - 72, ry + 12, 72, 16, tr("gui.set_sector"), false, () -> {
                sendAction(Action.SET_SECTOR, sectors[sectorIndex % sectors.length].name(), "");
            });
            ry += 38;

            // Safe two-step delete button
            flatBtn(x, ry + 8, leftW, 18,
                    confirmDelete ? tr("gui.confirm_delete") : tr("gui.delete_factory"),
                    confirmDelete,
                    () -> {
                        if (!confirmDelete) {
                            confirmDelete = true;
                            rebuildWidgets();
                        } else {
                            sendAction(Action.DELETE_FACTORY, "", "");
                        }
                    });
            ry += 32;
        }

        if (snap.isAdmin()) {
            flatBtn(x, ry + 6, leftW / 2 - 2, 17,
                    snap.suspended() ? tr("gui.admin_resume") : tr("gui.admin_suspend"),
                    snap.suspended(),
                    () -> sendAction(Action.ADMIN_TOGGLE_SUSPEND, "", ""));
            flatBtn(x + leftW / 2 + 2, ry + 6, leftW / 2 - 2, 17,
                    tr("gui.admin_repair"),
                    false,
                    () -> sendAction(Action.ADMIN_REPAIR, "", ""));
        }

        // Right column: unlink buttons for linked shops
        if (snap.canManage() && !snap.linkedShops().isEmpty()) {
            int rx = x + leftW + 10;
            int rw = w - leftW - 10;
            int shopY = y + 130;
            for (int i = 0; i < Math.min(4, snap.linkedShops().size()); i++) {
                String entry = snap.linkedShops().get(i);
                String prefix = entry.split(" ")[0];
                int py = shopY + i * 20;
                if (py + 16 > bottom - 26) break;
                flatBtn(rx + rw - 46, py, 46, 15, tr("gui.unlink"), false, () -> sendAction(Action.UNLINK_SHOP, prefix, ""));
            }
        }
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float pt) {
        renderBackground(g);
        g.fill(left, top, left + panelW, bottom, BG);
        g.renderOutline(left, top, panelW, panelH, BORDER);
        g.fill(left + 1, top + 1, left + panelW - 1, top + 3, GOLD);
        g.fillGradient(left + 2, top + 3, left + panelW - 2, top + 24, 0xFF393B31, 0xFF252D2E);

        String header = tr("gui.title").getString() + "  —  " + snap.name();
        g.drawString(font, trim(header, panelW - 130), left + 10, top + 9, GOLD, false);

        int bx = left + 10;
        int by = top + 48;
        int bw = panelW - 20;

        switch (activeTab) {
            case 0 -> renderOverview(g, bx, by, bw);
            case 1 -> renderEmployees(g, bx, by, bw, mx, my);
            case 2 -> renderMachinery(g, bx, by, bw);
            case 3 -> renderProduction(g, bx, by, bw);
            case 4 -> renderSettings(g, bx, by, bw);
            default -> {}
        }

        // Footer bar
        g.fill(left + 6, bottom - 25, left + panelW - 6, bottom - 24, 0xFF4A5350);
        String foot = snap.townName() + " · " + snap.nationName() + " · " + snap.sector() + " · " + snap.status();
        g.drawString(font, trim(foot, panelW - 90), left + 10, bottom - 16, MUTED, false);

        super.render(g, mx, my, pt);
    }

    private void renderOverview(GuiGraphics g, int x, int y, int w) {
        int colW = (w - 10) / 2;
        // Left card: Identity & Governance
        int cardH = bottom - 30 - y;
        g.fill(x, y, x + colW, y + cardH, CARD);
        g.renderOutline(x, y, colW, cardH, BORDER);
        int ly = y + 8;
        g.drawString(font, tr("gui.section_identity"), x + 8, ly, GOLD, false);
        ly += 15;
        ly = kv(g, x + 8, ly, colW - 16, tr("gui.status").getString(), snap.status(), statusColor(snap.status()));
        if (snap.suspended()) {
            ly = kv(g, x + 8, ly, colW - 16, tr("gui.suspended_reason").getString(), snap.suspendedReason(), RED);
        }
        ly = kv(g, x + 8, ly, colW - 16, tr("gui.ownership").getString(), snap.ownership(), CREAM);
        ly = kv(g, x + 8, ly, colW - 16, tr("gui.owner").getString(), snap.ownerName(), CREAM);
        ly = kv(g, x + 8, ly, colW - 16, tr("gui.manager").getString(), snap.managerName(), CREAM);
        ly = kv(g, x + 8, ly, colW - 16, tr("gui.town").getString(), snap.townName(), CREAM);
        ly = kv(g, x + 8, ly, colW - 16, tr("gui.nation").getString(), snap.nationName(), CREAM);
        ly = kv(g, x + 8, ly, colW - 16, tr("gui.sector").getString(), snap.sector(), GOLD);
        ly = kv(g, x + 8, ly, colW - 16, tr("gui.founded").getString(), formatTime(snap.foundedMs()), MUTED);
        ly = kv(g, x + 8, ly, colW - 16, tr("gui.linked_land").getString(),
                snap.lands().size() + " (" + snap.lands().stream().filter(LandDto::valid).count() + " valid)", CREAM);
        if (!snap.description().isBlank()) {
            ly += 4;
            g.drawString(font, tr("gui.description"), x + 8, ly, GOLD, false);
            ly += 11;
            for (var line : font.split(Component.literal(snap.description()), colW - 16)) {
                if (ly + 10 > y + cardH - 4) break;
                g.drawString(font, line, x + 8, ly, MUTED, false);
                ly += 10;
            }
        }

        // Right card: Operations, Stress & Production Summary
        int rx = x + colW + 10;
        g.fill(rx, y, rx + colW, y + cardH, CARD);
        g.renderOutline(rx, y, colW, cardH, BORDER);
        int ry = y + 8;
        g.drawString(font, tr("gui.section_operations"), rx + 8, ry, GOLD, false);
        ry += 15;
        if (!snap.canViewPrivate()) {
            g.drawString(font, tr("gui.private_restricted"), rx + 8, ry + 6, MUTED, false);
            return;
        }
        ry = kv(g, rx + 8, ry, colW - 16, tr("gui.workforce").getString(), String.valueOf(snap.employees().size()), CREAM);
        ry = kv(g, rx + 8, ry, colW - 16, tr("gui.machines").getString(), String.valueOf(snap.machines().size()), CREAM);
        ry = kv(g, rx + 8, ry, colW - 16, tr("gui.stress_usage").getString(),
                String.format(Locale.ROOT, "%.0f / %.0f SU", snap.stressUsage(), snap.stressCapacity()),
                snap.overstressedCount() > 0 ? RED : GREEN);
        ry = kv(g, rx + 8, ry, colW - 16, tr("gui.max_rpm").getString(),
                String.format(Locale.ROOT, "%.1f RPM", snap.maxRpm()), CREAM);
        ry = kv(g, rx + 8, ry, colW - 16, tr("gui.overstressed").getString(),
                String.valueOf(snap.overstressedCount()), snap.overstressedCount() > 0 ? RED : MUTED);
        ry += 6;
        g.drawString(font, tr("gui.section_output"), rx + 8, ry, GOLD, false);
        ry += 14;
        ry = kv(g, rx + 8, ry, colW - 16, tr("gui.prod_24h").getString(), String.valueOf(snap.prod24h()), GREEN);
        ry = kv(g, rx + 8, ry, colW - 16, tr("gui.prod_7d").getString(), String.valueOf(snap.prod7d()), CREAM);
        ry = kv(g, rx + 8, ry, colW - 16, tr("gui.prod_total").getString(), String.valueOf(snap.prodTotal()), GOLD);
        ry = kv(g, rx + 8, ry, colW - 16, tr("gui.last_prod").getString(),
                snap.lastProductionMs() > 0 ? formatTime(snap.lastProductionMs()) : "—", MUTED);
        ry = kv(g, rx + 8, ry, colW - 16, tr("gui.linked_shops").getString(), String.valueOf(snap.linkedShops().size()), CREAM);
    }

    private void renderEmployees(GuiGraphics g, int x, int y, int w, int mx, int my) {
        if (!snap.canViewPrivate()) {
            g.drawCenteredString(font, tr("gui.private_restricted"), x + w / 2, y + 40, MUTED);
            return;
        }
        int listW = (int) (w * 0.56f);
        int listTop = y + (snap.canManageStaff() ? 24 : 4);
        int listBottom = bottom - 30;
        g.fill(x, listTop, x + listW, listBottom, CARD);
        g.renderOutline(x, listTop, listW, listBottom - listTop, BORDER);

        List<EmployeeDto> list = snap.employees();
        if (list.isEmpty()) {
            g.drawCenteredString(font, tr("gui.no_employees"), x + listW / 2, listTop + 26, MUTED);
        } else {
            int rowH = 26;
            int maxVis = Math.max(1, (listBottom - listTop - 4) / rowH);
            for (int i = 0; i < maxVis && scroll + i < list.size(); i++) {
                EmployeeDto e = list.get(scroll + i);
                int ry = listTop + 2 + i * rowH;
                boolean sel = e.id().equals(selectedEmployee);
                boolean hov = mx >= x + 2 && mx < x + listW - 2 && my >= ry && my < ry + rowH - 2;
                g.fill(x + 2, ry, x + listW - 2, ry + rowH - 2, sel ? ROW_SEL : hov ? 0xFF344042 : (i % 2 == 0 ? ROW_A : ROW_B));
                if (sel) g.fill(x + 2, ry, x + 4, ry + rowH - 2, GOLD);

                if (minecraft != null && minecraft.getConnection() != null) {
                    var info = minecraft.getConnection().getPlayerInfo(e.id());
                    PlayerFaceRenderer.draw(g, info == null ? DefaultPlayerSkin.getDefaultSkin(e.id()) : info.getSkinLocation(), x + 7, ry + 5, 14);
                }
                g.drawString(font, trim(e.name(), listW - 110), x + 26, ry + 4, CREAM, false);
                g.drawString(font, e.role(), x + 26, ry + 14, GOLD, false);
                String sal = trim(e.salarySummary(), 95);
                g.drawString(font, sal, x + listW - font.width(sal) - 6, ry + 9, MUTED, false);
            }
        }

        // Right detail panel for selected employee
        int rx = x + listW + 6;
        int rw = w - listW - 6;
        g.fill(rx, listTop, rx + rw, listBottom, CARD);
        g.renderOutline(rx, listTop, rw, listBottom - listTop, BORDER);
        EmployeeDto selEmp = selectedEmployee == null ? null : list.stream().filter(e -> e.id().equals(selectedEmployee)).findFirst().orElse(null);
        if (selEmp != null) {
            g.drawString(font, trim(selEmp.name() + " · " + selEmp.role(), rw - 12), rx + 6, listTop + 6, GOLD, false);
            g.drawString(font, tr("gui.permissions"), rx + 6, y + (snap.canManageStaff() ? ("—".equals(selEmp.salarySummary()) ? 60 : 80) : 26), MUTED, false);
            if (!snap.canManageStaff()) {
                int py = listTop + 36;
                for (String p : selEmp.permissions()) {
                    if (py + 10 > listBottom - 4) break;
                    g.drawString(font, "• " + shortPerm(p), rx + 8, py, CREAM, false);
                    py += 11;
                }
            }
        } else {
            g.drawCenteredString(font, tr("gui.select_employee"), rx + rw / 2, listTop + 30, MUTED);
        }
    }

    private void renderMachinery(GuiGraphics g, int x, int y, int w) {
        if (!snap.canViewPrivate()) {
            g.drawCenteredString(font, tr("gui.private_restricted"), x + w / 2, y + 40, MUTED);
            return;
        }
        // Summary strip
        g.fill(x, y, x + w, y + 22, CARD);
        g.renderOutline(x, y, w, 22, BORDER);
        String summary = String.format(Locale.ROOT,
                "Machines: %d  ·  Stress: %.0f / %.0f SU  ·  Max RPM: %.1f  ·  Overstressed: %d",
                snap.machines().size(), snap.stressUsage(), snap.stressCapacity(), snap.maxRpm(), snap.overstressedCount());
        g.drawString(font, trim(summary, w - 12), x + 6, y + 7, snap.overstressedCount() > 0 ? AMBER : GOLD, false);

        int tableY = y + 26;
        int tableH = bottom - 30 - tableY;
        g.fill(x, tableY, x + w, tableY + tableH, CARD);
        g.renderOutline(x, tableY, w, tableH, BORDER);

        // Header
        g.fill(x + 1, tableY + 1, x + w - 1, tableY + 15, 0xFF303A3C);
        g.drawString(font, tr("gui.col_machine"), x + 6, tableY + 4, GOLD, false);
        g.drawString(font, tr("gui.col_coords"), x + (int) (w * 0.36f), tableY + 4, GOLD, false);
        g.drawString(font, tr("gui.col_state"), x + (int) (w * 0.56f), tableY + 4, GOLD, false);
        g.drawString(font, tr("gui.col_kinetics"), x + (int) (w * 0.77f), tableY + 4, GOLD, false);

        if (snap.machines().isEmpty()) {
            g.drawCenteredString(font, tr("gui.no_machines"), x + w / 2, tableY + 34, MUTED);
            return;
        }

        int rowY = tableY + 17;
        int rowH = 18;
        int maxRows = Math.max(1, (tableH - 19) / rowH);
        for (int i = 0; i < maxRows && scroll + i < snap.machines().size(); i++) {
            MachineDto m = snap.machines().get(scroll + i);
            int ry = rowY + i * rowH;
            g.fill(x + 2, ry, x + w - 2, ry + rowH - 1, i % 2 == 0 ? ROW_A : ROW_B);
            String shortId = m.blockId().contains(":") ? m.blockId().substring(m.blockId().indexOf(':') + 1) : m.blockId();
            g.drawString(font, trim(shortId, (int) (w * 0.34f)), x + 6, ry + 5, CREAM, false);
            g.drawString(font, m.x() + ", " + m.y() + ", " + m.z(), x + (int) (w * 0.36f), ry + 5, MUTED, false);
            g.drawString(font, m.state(), x + (int) (w * 0.56f), ry + 5, machineStateColor(m.state()), false);
            String kin = String.format(Locale.ROOT, "%.0f RPM · %.0f SU", m.rpm(), m.stressUsage() > 0 ? m.stressUsage() : m.stressCapacity());
            g.drawString(font, trim(kin, (int) (w * 0.22f)), x + (int) (w * 0.77f), ry + 5, m.overstressed() ? RED : CREAM, false);
        }
    }

    private void renderProduction(GuiGraphics g, int x, int y, int w) {
        if (!snap.canViewPrivate()) {
            g.drawCenteredString(font, tr("gui.private_restricted"), x + w / 2, y + 40, MUTED);
            return;
        }

        // Top section: Real 7-day daily verified production bar chart
        int chartH = 112;
        g.fill(x, y, x + w, y + chartH, CARD);
        g.renderOutline(x, y, w, chartH, BORDER);
        g.drawString(font, tr("gui.chart_7d_title"), x + 8, y + 6, GOLD, false);
        String totals = "24h: " + snap.prod24h() + "  ·  7d: " + snap.prod7d() + "  ·  Total: " + snap.prodTotal();
        g.drawString(font, totals, x + w - font.width(totals) - 8, y + 6, CREAM, false);

        long[] daily = snap.daily7d();
        long max = 0L;
        if (daily != null) {
            for (long v : daily) max = Math.max(max, v);
        }
        if (daily == null || daily.length < 7 || max <= 0L) {
            g.drawCenteredString(font, tr("gui.no_data"), x + w / 2, y + chartH / 2, MUTED);
        } else {
            int plotL = x + 16;
            int plotR = x + w - 16;
            int plotB = y + chartH - 18;
            int plotT = y + 24;
            int plotH = Math.max(10, plotB - plotT);
            g.fill(plotL, plotB, plotR, plotB + 1, BORDER);
            int slotW = (plotR - plotL) / 7;
            int barW = Math.max(12, slotW - 14);
            for (int i = 0; i < 7; i++) {
                long v = daily[i];
                int bh = (int) Math.round((v / (double) max) * plotH);
                int bx = plotL + i * slotW + (slotW - barW) / 2;
                int by = plotB - bh;
                g.fill(bx, by, bx + barW, plotB, i == 6 ? GOLD : GREEN);
                String lbl = i == 6 ? "Today" : ("-" + (6 - i) + "d");
                g.drawCenteredString(font, lbl, bx + barW / 2, plotB + 4, MUTED);
                if (v > 0) {
                    g.drawCenteredString(font, String.valueOf(v), bx + barW / 2, Math.max(plotT - 9, by - 9), CREAM);
                }
            }
        }

        // Bottom section: Verified output items table
        int tableY = y + chartH + 8;
        int tableH = bottom - 30 - tableY;
        g.fill(x, tableY, x + w, tableY + tableH, CARD);
        g.renderOutline(x, tableY, w, tableH, BORDER);
        g.fill(x + 1, tableY + 1, x + w - 1, tableY + 15, 0xFF303A3C);
        g.drawString(font, tr("gui.col_item"), x + 6, tableY + 4, GOLD, false);
        g.drawString(font, "24h", x + (int) (w * 0.65f), tableY + 4, GOLD, false);
        g.drawString(font, "7d", x + (int) (w * 0.82f), tableY + 4, GOLD, false);

        if (snap.outputs().isEmpty()) {
            g.drawCenteredString(font, tr("gui.no_data"), x + w / 2, tableY + tableH / 2, MUTED);
            return;
        }
        int rowY = tableY + 17;
        int rowH = 16;
        int maxRows = Math.max(1, (tableH - 19) / rowH);
        for (int i = 0; i < maxRows && scroll + i < snap.outputs().size(); i++) {
            OutputDto o = snap.outputs().get(scroll + i);
            int ry = rowY + i * rowH;
            g.fill(x + 2, ry, x + w - 2, ry + rowH - 1, i % 2 == 0 ? ROW_A : ROW_B);
            g.drawString(font, trim(o.itemId(), (int) (w * 0.62f)), x + 6, ry + 4, CREAM, false);
            g.drawString(font, String.valueOf(o.count24h()), x + (int) (w * 0.65f), ry + 4, GREEN, false);
            g.drawString(font, String.valueOf(o.count7d()), x + (int) (w * 0.82f), ry + 4, GOLD, false);
        }
    }

    private void renderSettings(GuiGraphics g, int x, int y, int w) {
        int leftW = (int) (w * 0.54f);
        if (snap.canManage()) {
            g.drawString(font, tr("gui.rename"), x, y + 2, GOLD, false);
            g.drawString(font, tr("gui.description"), x, y + 38, GOLD, false);
            g.drawString(font, tr("gui.sector"), x, y + 74, GOLD, false);
            g.drawString(font, tr("gui.delete_hint"), x, y + 112, MUTED, false);
        } else {
            g.drawString(font, tr("gui.read_only_settings"), x, y + 10, MUTED, false);
        }

        // Right column: Linked Land & Linked Shops
        int rx = x + leftW + 10;
        int rw = w - leftW - 10;
        int landH = 114;
        g.fill(rx, y, rx + rw, y + landH, CARD);
        g.renderOutline(rx, y, rw, landH, BORDER);
        g.drawString(font, tr("gui.linked_land") + " (" + snap.lands().size() + ")", rx + 6, y + 6, GOLD, false);
        int ly = y + 20;
        for (LandDto l : snap.lands()) {
            if (ly + 12 > y + landH - 4) break;
            g.drawString(font, trim(l.name() + " [" + l.kind() + "]", rw - 54), rx + 6, ly, CREAM, false);
            String st = l.valid() ? "VALID" : "INVALID";
            g.drawString(font, st, rx + rw - font.width(st) - 6, ly, l.valid() ? GREEN : RED, false);
            ly += 13;
        }

        int shopY = y + landH + 8;
        int shopH = bottom - 30 - shopY;
        g.fill(rx, shopY, rx + rw, shopY + shopH, CARD);
        g.renderOutline(rx, shopY, rw, shopH, BORDER);
        g.drawString(font, tr("gui.linked_shops") + " (" + snap.linkedShops().size() + ")", rx + 6, shopY + 6, GOLD, false);
        if (snap.linkedShops().isEmpty()) {
            g.drawString(font, tr("gui.no_shops"), rx + 6, shopY + 24, MUTED, false);
        } else {
            int sy = shopY + 20;
            for (int i = 0; i < Math.min(4, snap.linkedShops().size()); i++) {
                if (sy + 14 > shopY + shopH - 4) break;
                g.drawString(font, trim(snap.linkedShops().get(i), rw - 58), rx + 6, sy + 2, CREAM, false);
                sy += 20;
            }
        }
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (super.mouseClicked(mx, my, button)) return true;
        if (activeTab == 1 && button == 0 && snap.canViewPrivate()) {
            int x = left + 10;
            int w = panelW - 20;
            int listW = (int) (w * 0.56f);
            int listTop = top + 48 + (snap.canManageStaff() ? 24 : 4);
            int listBottom = bottom - 30;
            if (mx >= x + 2 && mx < x + listW - 2 && my >= listTop + 2 && my < listBottom) {
                int idx = scroll + (int) ((my - (listTop + 2)) / 26);
                if (idx >= 0 && idx < snap.employees().size()) {
                    selectedEmployee = snap.employees().get(idx).id();
                    rebuildWidgets();
                    return true;
                }
            }
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double delta) {
        int step = delta > 0 ? -1 : 1;
        if (activeTab == 1) {
            scroll = Math.max(0, Math.min(Math.max(0, snap.employees().size() - 6), scroll + step));
            return true;
        }
        if (activeTab == 2) {
            scroll = Math.max(0, Math.min(Math.max(0, snap.machines().size() - 8), scroll + step));
            return true;
        }
        if (activeTab == 3) {
            scroll = Math.max(0, Math.min(Math.max(0, snap.outputs().size() - 6), scroll + step));
            return true;
        }
        return super.mouseScrolled(mx, my, delta);
    }

    @Override
    public void tick() {
        if (inviteBox != null) inviteBox.tick();
        if (renameBox != null) renameBox.tick();
        if (descBox != null) descBox.tick();
    }

    @Override
    public void onClose() {
        if (minecraft != null) minecraft.setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private int kv(GuiGraphics g, int x, int y, int w, String label, String value, int valColor) {
        g.drawString(font, label, x, y, MUTED, false);
        String v = trim(value == null ? "—" : value, Math.max(40, w - font.width(label) - 8));
        g.drawString(font, v, x + w - font.width(v), y, valColor, false);
        return y + 13;
    }

    private String trim(String s, int maxW) {
        if (s == null) return "";
        if (font.width(s) <= maxW) return s;
        return font.plainSubstrByWidth(s, Math.max(0, maxW - font.width("…"))) + "…";
    }

    private static String shortPerm(String p) {
        return p.replace("MANAGE_FACTORY_SETTINGS", "SETTINGS")
                .replace("MANAGE_EMPLOYEES", "STAFF")
                .replace("VIEW_PRODUCTION_REPORTS", "REPORTS")
                .replace("CONFIGURE_MACHINES", "CONFIG")
                .replace("ACCESS_MACHINES", "MACHINES")
                .replace("ACCESS_STORAGE", "STORAGE")
                .replace("BUILD_INSIDE", "BUILD")
                .replace("RECEIVE_SALARY", "SALARY");
    }

    private static String formatTime(long epochMs) {
        if (epochMs <= 0L) return "—";
        return DATE_FMT.format(Instant.ofEpochMilli(epochMs));
    }

    private static int statusColor(String status) {
        return switch (status) {
            case "ACTIVE" -> GREEN;
            case "IDLE" -> AMBER;
            case "SUSPENDED" -> RED;
            case "INACTIVE" -> 0xFFC08A78;
            default -> MUTED;
        };
    }

    private static int machineStateColor(String state) {
        return switch (state) {
            case "OPERATIONAL" -> GREEN;
            case "IDLE" -> AMBER;
            case "OVERSTRESSED", "BLOCKED", "PERMISSION_DENIED" -> RED;
            case "UNLOADED" -> BLUE;
            default -> MUTED;
        };
    }
}
