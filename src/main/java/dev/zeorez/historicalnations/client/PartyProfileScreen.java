package dev.zeorez.historicalnations.client;

import dev.zeorez.historicalnations.parliament.ParliamentNetwork;
import dev.zeorez.historicalnations.party.PartyBrandingNetwork;
import dev.zeorez.historicalnations.party.PartyColorUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Overhauled HOI4-styled Political Party Profile screen displaying prominent custom party logos,
 * contrast-safe HEX party color accents, ideology card & neutral description, leadership,
 * historical founding date, parliamentary representation, political status, membership cards,
 * and integrated administrative logo moderation controls.
 */
public final class PartyProfileScreen extends Screen {
    private final Screen parent;
    private CompoundTag snap;

    private int panelX, panelY, panelW, panelH;
    private int closeX, closeY, closeSize = 18;
    private int memberScroll = 0;

    // Action buttons
    private int customizeBtnX, customizeBtnY, customizeBtnW, customizeBtnH;
    private int joinLeaveBtnX, joinLeaveBtnY, joinLeaveBtnW, joinLeaveBtnH;
    private int parlBtnX, parlBtnY, parlBtnW, parlBtnH;
    private int adminRemoveX, adminRemoveY, adminRemoveW, adminRemoveH;
    private int adminRestoreX, adminRestoreY, adminRestoreW, adminRestoreH;
    private int membersBoxX, membersBoxY, membersBoxW, membersBoxH;
    private int ideologyBoxX, ideologyBoxY, ideologyBoxW, ideologyBoxH;

    private Component statusFeedback = Component.empty();
    private boolean feedbackError = false;

    public PartyProfileScreen(Screen parent, CompoundTag snapshot) {
        super(Component.translatable("hn.party.profile.title"));
        this.parent = parent;
        this.snap = snapshot == null ? new CompoundTag() : snapshot;
    }

    public void handleServerActionAck(boolean success, String messageKey, String detail, CompoundTag updatedSnapshot) {
        this.feedbackError = !success;
        if (updatedSnapshot != null && !updatedSnapshot.isEmpty()) {
            this.snap = updatedSnapshot;
        }
        if (messageKey != null && !messageKey.isEmpty()) {
            String base = Component.translatable(messageKey).getString();
            this.statusFeedback = Component.literal(detail == null || detail.isEmpty() ? base : (base + " " + detail));
        }
    }

    @Override
    protected void init() {
        panelW = Math.min(510, Math.max(306, this.width - 12));
        panelH = Math.min(328, Math.max(170, this.height - 10));
        panelX = (this.width - panelW) / 2;
        panelY = (this.height - panelH) / 2;

        closeSize = 18;
        closeX = panelX + panelW - closeSize - 10;
        closeY = panelY + 8;

        int footerY = panelY + panelH - 27;
        int btnGap = 5;
        int btnW = Math.min(116, (panelW - 28 - btnGap * 2) / 3);
        int btnH = 18;

        customizeBtnX = panelX + 12;
        customizeBtnY = footerY;
        customizeBtnW = btnW;
        customizeBtnH = btnH;

        joinLeaveBtnX = customizeBtnX + btnW + btnGap;
        joinLeaveBtnY = footerY;
        joinLeaveBtnW = btnW;
        joinLeaveBtnH = btnH;

        parlBtnX = joinLeaveBtnX + btnW + btnGap;
        parlBtnY = footerY;
        parlBtnW = panelX + panelW - 12 - parlBtnX;
        parlBtnH = btnH;

        // Admin moderation buttons inside right column bottom when IsAdmin
        int rightX = panelX + (int) (panelW * 0.54F);
        int rightW = panelX + panelW - 12 - rightX;
        int adminY = footerY - 22;
        int halfRight = (rightW - 4) / 2;
        adminRemoveX = rightX;
        adminRemoveY = adminY;
        adminRemoveW = halfRight;
        adminRemoveH = 17;

        adminRestoreX = rightX + halfRight + 4;
        adminRestoreY = adminY;
        adminRestoreW = rightW - halfRight - 4;
        adminRestoreH = 17;
    }

    @Override
    public void render(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(gg);

        Hoi4Assets.drawTiledPanel(gg, panelX, panelY, panelW, panelH);
        Hoi4Assets.drawHeaderBar(gg, panelX + 8, panelY + 5, panelW - 16, 23);

        String partyId = snap.getString("PartyId");
        String partyName = snap.getString("Name");
        String abbr = snap.getString("Abbr");
        String ideology = snap.getString("Ideology");
        String colorHex = ClientPartyLogoCache.INSTANCE.resolveCurrentColorHex(partyId, snap.getString("Color"));
        String logoHash = ClientPartyLogoCache.INSTANCE.resolveCurrentLogoHash(partyId, snap.getString("LogoHash"));
        int partyRgb = PartyColorUtil.parseRgb(colorHex, PartyColorUtil.DEFAULT_PARTY_RGB);
        boolean allowLogos = !snap.contains("ConfigAllowLogos") || snap.getBoolean("ConfigAllowLogos");

        // Header title
        String hdr = partyName.isEmpty()
                ? Component.translatable("hn.party.profile.title").getString()
                : partyName.toUpperCase(Locale.ROOT);
        gg.drawString(this.font, this.font.plainSubstrByWidth(hdr, closeX - panelX - 24),
                panelX + 16, panelY + 13, 0xFFFFE7A8, true);
        Hoi4Assets.drawCloseButton(gg, closeX, closeY, closeSize, inRect(mouseX, mouseY, closeX, closeY, closeSize, closeSize));

        boolean compact = panelH < 235;
        int contentTop = panelY + 32;
        int contentBottom = panelY + panelH - 31;
        int leftX = panelX + 12;
        int leftW = (int) ((panelW - 30) * 0.52F);
        int rightX = leftX + leftW + 6;
        int rightW = panelX + panelW - 12 - rightX;

        // Left Card: Party Banner, Prominent Logo, Key Political Attributes & Ideology Card
        int leftH = contentBottom - contentTop;
        gg.fill(leftX, contentTop, leftX + leftW, contentTop + leftH, 0xBB131819);
        gg.renderOutline(leftX, contentTop, leftW, leftH, 0xFF6B6049);
        // Party color top accent strip (subtle & readable, never recoloring entire screen)
        gg.fill(leftX + 1, contentTop + 1, leftX + leftW - 1, contentTop + 4, 0xFF000000 | partyRgb);

        int logoSize = compact ? 36 : 56;
        int logoX = leftX + 8;
        int logoY = contentTop + 9;
        gg.fill(logoX - 2, logoY - 2, logoX + logoSize + 2, logoY + logoSize + 2, 0xFF1D2326);
        gg.renderOutline(logoX - 2, logoY - 2, logoSize + 4, logoSize + 4, 0xFF8C7B56);
        PartyLogoRenderer.drawPartyLogoOrFallback(
                gg, this.font, null, partyId, logoHash, ideology, abbr, colorHex,
                logoX, logoY, logoSize, allowLogos);

        int metaX = logoX + logoSize + 8;
        int metaW = Math.max(40, leftX + leftW - 6 - metaX);
        int my = logoY;
        gg.drawString(this.font, this.font.plainSubstrByWidth(partyName, metaW), metaX, my, 0xFFF5EFE0, true);
        my += 11;
        gg.drawString(this.font, this.font.plainSubstrByWidth(
                Component.translatable("hn.party.field.abbr").getString() + ": " + abbr, metaW),
                metaX, my, PartyColorUtil.readableLabelOnDark(partyRgb), false);
        my += 10;

        // Political Status Badge
        String statusRaw = snap.getString("PoliticalStatus");
        String statusText = Component.translatable("hn.party.status." + statusRaw.toLowerCase(Locale.ROOT)).getString();
        int badgeW = Math.min(metaW, this.font.width(statusText) + 10);
        gg.fill(metaX, my, metaX + badgeW, my + 12, 0xFF000000 | partyRgb);
        gg.renderOutline(metaX, my, badgeW, 12, PartyColorUtil.contrastOutlineArgb(partyRgb, true));
        gg.drawString(this.font, this.font.plainSubstrByWidth(statusText, badgeW - 6),
                metaX + 4, my + 2, PartyColorUtil.readableTextOn(partyRgb), false);

        int fy = logoY + logoSize + 7;
        int lineStep = compact ? 10 : 12;
        int fieldW = leftW - 16;

        drawKeyValue(gg, leftX + 8, fy, fieldW, Component.translatable("hn.party.field.nation").getString(), snap.getString("NationName"));
        fy += lineStep;
        drawKeyValue(gg, leftX + 8, fy, fieldW, Component.translatable("hn.party.field.leader").getString(), snap.getString("LeaderName"));
        fy += lineStep;
        drawKeyValue(gg, leftX + 8, fy, fieldW, Component.translatable("hn.party.field.founded").getString(), snap.getString("FoundedLabel"));
        fy += lineStep;
        drawKeyValue(gg, leftX + 8, fy, fieldW, Component.translatable("hn.party.field.members").getString(), String.valueOf(snap.getInt("MemberCount")));
        fy += lineStep;
        String seatsVal = snap.getBoolean("HasParliament")
                ? (snap.getInt("ParliamentSeats") + " / " + snap.getInt("TotalParliamentSeats"))
                : String.valueOf(snap.getInt("ParliamentSeats"));
        drawKeyValue(gg, leftX + 8, fy, fieldW, Component.translatable("hn.party.field.seats").getString(), seatsVal);
        fy += lineStep;

        // Party HEX Color row with swatch
        if (fy + 11 <= contentTop + leftH - 4) {
            String colKey = Component.translatable("hn.party.field.color").getString() + ": ";
            gg.drawString(this.font, colKey, leftX + 8, fy, 0xFFA7B0B5, false);
            int swX = leftX + 8 + this.font.width(colKey);
            PartyLogoRenderer.drawColorSwatch(gg, colorHex, swX, fy, 12, 9, true);
            gg.drawString(this.font, colorHex, swX + 16, fy, 0xFFEFE6D0, false);
            fy += lineStep + 2;
        }

        // Ideology Identity Card inside Left Pane (separate ideology icon + title + neutral historical description)
        PartyColorUtil.IdeologyVisual idVis = PartyColorUtil.visualFor(ideology);
        int remLeftH = (contentTop + leftH - 5) - fy;
        if (remLeftH >= 26) {
            ideologyBoxX = leftX + 6;
            ideologyBoxY = fy;
            ideologyBoxW = leftW - 12;
            ideologyBoxH = Math.min(54, remLeftH);
            gg.fill(ideologyBoxX, ideologyBoxY, ideologyBoxX + ideologyBoxW, ideologyBoxY + ideologyBoxH, 0xCC1B2225);
            gg.renderOutline(ideologyBoxX, ideologyBoxY, ideologyBoxW, ideologyBoxH, 0xFF7B6D4E);
            int icSz = Math.min(24, ideologyBoxH - 6);
            PartyLogoRenderer.drawIdeologyIcon(gg, ideology, ideologyBoxX + 4, ideologyBoxY + 4, icSz);
            String idTitle = Component.translatable(idVis.titleKey()).getString();
            gg.drawString(this.font, this.font.plainSubstrByWidth(
                    Component.translatable("hn.party.field.ideology").getString() + ": " + idTitle,
                    ideologyBoxW - icSz - 12), ideologyBoxX + icSz + 8, ideologyBoxY + 4, 0xFFFFDF8E, false);
            if (ideologyBoxH >= 36) {
                List<FormattedCharSequence> descLines = this.font.split(Component.translatable(idVis.descKey()), ideologyBoxW - icSz - 12);
                int dy = ideologyBoxY + 15;
                for (int i = 0; i < Math.min(2, descLines.size()) && dy + 9 <= ideologyBoxY + ideologyBoxH - 2; i++) {
                    gg.drawString(this.font, descLines.get(i), ideologyBoxX + icSz + 8, dy, 0xFFB8C0C4, false);
                    dy += 9;
                }
            }
        } else {
            ideologyBoxW = 0;
            ideologyBoxH = 0;
        }

        // Right Pane: Party Manifesto / Description, Membership Cards, and Admin Moderation Info
        boolean isAdmin = snap.getBoolean("IsAdmin");
        int rightH = contentBottom - contentTop;
        gg.fill(rightX, contentTop, rightX + rightW, contentTop + rightH, 0xBB131819);
        gg.renderOutline(rightX, contentTop, rightW, rightH, 0xFF6B6049);

        int ry = contentTop + 6;
        String desc = snap.getString("Description");
        if (!desc.isBlank() && !compact) {
            gg.drawString(this.font, Component.translatable("hn.party.field.manifesto"), rightX + 6, ry, 0xFFD9BC78, false);
            ry += 10;
            for (FormattedCharSequence ln : this.font.split(Component.literal(desc), rightW - 12)) {
                if (ry + 9 > contentTop + 48) break;
                gg.drawString(this.font, ln, rightX + 6, ry, 0xFFD6D2C4, false);
                ry += 9;
            }
            ry += 3;
            gg.fill(rightX + 6, ry, rightX + rightW - 6, ry + 1, 0x557B6D4E);
            ry += 4;
        }

        gg.drawString(this.font, Component.translatable("hn.party.profile.members_header", snap.getInt("MemberCount")),
                rightX + 6, ry, 0xFFD9BC78, false);
        ry += 11;

        int adminAreaH = isAdmin ? (compact ? 24 : 46) : 0;
        membersBoxX = rightX + 5;
        membersBoxY = ry;
        membersBoxW = rightW - 10;
        membersBoxH = Math.max(24, (contentTop + rightH - 5 - adminAreaH) - membersBoxY);
        gg.fill(membersBoxX, membersBoxY, membersBoxX + membersBoxW, membersBoxY + membersBoxH, 0x990E1213);
        gg.renderOutline(membersBoxX, membersBoxY, membersBoxW, membersBoxH, 0xFF494334);

        ListTag members = snap.getList("Members", Tag.TAG_COMPOUND);
        int rowH = 14;
        int visRows = Math.max(1, membersBoxH / rowH);
        int start = Math.max(0, Math.min(memberScroll, Math.max(0, members.size() - visRows)));
        for (int i = 0; i < visRows && (start + i) < members.size(); i++) {
            CompoundTag m = members.getCompound(start + i);
            int mry = membersBoxY + i * rowH;
            gg.fill(membersBoxX + 1, mry + 1, membersBoxX + membersBoxW - 1, mry + rowH - 1,
                    ((i & 1) == 0) ? 0x661C2325 : 0x66222A2C);
            // Party color membership card accent stripe
            gg.fill(membersBoxX + 1, mry + 1, membersBoxX + 4, mry + rowH - 1, 0xFF000000 | partyRgb);
            String mName = m.getString("Name") + (m.getBoolean("IsLeader") ? " ★" : "");
            gg.drawString(this.font, this.font.plainSubstrByWidth(mName, membersBoxW - 10),
                    membersBoxX + 8, mry + 3, m.getBoolean("IsLeader") ? 0xFFFFDF8E : 0xFFE6E0D2, false);
        }

        // Admin Logo Moderation Panel
        if (isAdmin) {
            int ay = membersBoxY + membersBoxH + 3;
            if (!compact) {
                int bytes = snap.getInt("LogoBytes");
                String uploader = snap.getString("LogoUploaderName");
                long upAt = snap.getLong("LogoUpdatedAt");
                String metaLine = logoHash.isEmpty()
                        ? Component.translatable("hn.party.admin.no_logo").getString()
                        : ((bytes / 1024) + " KB · " + (uploader.isEmpty() ? "-" : uploader)
                        + (upAt > 0L ? (" · " + Instant.ofEpochMilli(upAt).toString().substring(0, 10)) : ""));
                gg.drawString(this.font, this.font.plainSubstrByWidth("Admin: " + metaLine, rightW - 12),
                        rightX + 6, ay, 0xFFB5C4CE, false);
            }
            adminRemoveY = contentTop + rightH - 20;
            adminRestoreY = adminRemoveY;
            adminRemoveX = rightX + 5;
            adminRemoveW = (rightW - 14) / 2;
            adminRestoreX = adminRemoveX + adminRemoveW + 4;
            adminRestoreW = rightW - 10 - adminRemoveW - 4;

            boolean hasLogo = !logoHash.isEmpty();
            boolean hasPrev = snap.getBoolean("HasPrevLogo");
            Hoi4Assets.drawButton(gg, adminRemoveX, adminRemoveY, adminRemoveW, adminRemoveH,
                    hasLogo && inRect(mouseX, mouseY, adminRemoveX, adminRemoveY, adminRemoveW, adminRemoveH), !hasLogo);
            gg.drawCenteredString(this.font, this.font.plainSubstrByWidth(
                    Component.translatable("hn.party.admin.btn_remove").getString(), adminRemoveW - 4),
                    adminRemoveX + adminRemoveW / 2, adminRemoveY + 4, hasLogo ? 0xFFF4C2B8 : 0xFF777777);

            Hoi4Assets.drawButton(gg, adminRestoreX, adminRestoreY, adminRestoreW, adminRestoreH,
                    hasPrev && inRect(mouseX, mouseY, adminRestoreX, adminRestoreY, adminRestoreW, adminRestoreH), !hasPrev);
            gg.drawCenteredString(this.font, this.font.plainSubstrByWidth(
                    Component.translatable("hn.party.admin.btn_restore").getString(), adminRestoreW - 4),
                    adminRestoreX + adminRestoreW / 2, adminRestoreY + 4, hasPrev ? 0xFFC5E8B7 : 0xFF777777);
        }

        // Bottom Action Buttons
        boolean canEdit = snap.getBoolean("CanEdit");
        Hoi4Assets.drawButton(gg, customizeBtnX, customizeBtnY, customizeBtnW, customizeBtnH,
                canEdit && inRect(mouseX, mouseY, customizeBtnX, customizeBtnY, customizeBtnW, customizeBtnH), !canEdit);
        gg.drawCenteredString(this.font, this.font.plainSubstrByWidth(
                Component.translatable("hn.party.btn.customize").getString(), customizeBtnW - 6),
                customizeBtnX + customizeBtnW / 2, customizeBtnY + 5, canEdit ? 0xFFFFE599 : 0xFF777777);

        boolean isMember = snap.getBoolean("IsMember");
        boolean isLeader = snap.getBoolean("IsLeader");
        boolean canJoinOrLeave = snap.getBoolean("IsCitizenOfNation")
                && ((isMember && !isLeader) || (!isMember && !snap.getBoolean("ViewerHasParty")));
        String jlLabel = isMember
                ? Component.translatable("hn.party.btn.leave").getString()
                : Component.translatable("hn.party.btn.join").getString();
        Hoi4Assets.drawButton(gg, joinLeaveBtnX, joinLeaveBtnY, joinLeaveBtnW, joinLeaveBtnH,
                canJoinOrLeave && inRect(mouseX, mouseY, joinLeaveBtnX, joinLeaveBtnY, joinLeaveBtnW, joinLeaveBtnH), !canJoinOrLeave);
        gg.drawCenteredString(this.font, this.font.plainSubstrByWidth(jlLabel, joinLeaveBtnW - 6),
                joinLeaveBtnX + joinLeaveBtnW / 2, joinLeaveBtnY + 5, canJoinOrLeave ? 0xFFEFE6D0 : 0xFF777777);

        boolean hasParl = snap.getBoolean("HasParliament");
        Hoi4Assets.drawButton(gg, parlBtnX, parlBtnY, parlBtnW, parlBtnH,
                hasParl && inRect(mouseX, mouseY, parlBtnX, parlBtnY, parlBtnW, parlBtnH), !hasParl);
        gg.drawCenteredString(this.font, this.font.plainSubstrByWidth(
                Component.translatable("hn.party.btn.parliament").getString(), parlBtnW - 6),
                parlBtnX + parlBtnW / 2, parlBtnY + 5, hasParl ? 0xFFEFE6D0 : 0xFF777777);

        if (!statusFeedback.getString().isEmpty()) {
            gg.drawCenteredString(this.font, statusFeedback, panelX + panelW / 2, panelY + panelH + 3,
                    feedbackError ? 0xFFFF7B72 : 0xFF8CE09A);
        }

        super.render(gg, mouseX, mouseY, partialTick);

        if (ideologyBoxW > 0 && inRect(mouseX, mouseY, ideologyBoxX, ideologyBoxY, ideologyBoxW, ideologyBoxH)) {
            List<Component> tip = new ArrayList<>();
            tip.add(Component.translatable(idVis.titleKey()));
            tip.add(Component.translatable(idVis.descKey()));
            gg.renderComponentTooltip(this.font, tip, mouseX, mouseY);
        }
    }

    private void drawKeyValue(GuiGraphics gg, int x, int y, int maxW, String key, String val) {
        String prefix = key + ": ";
        int kw = this.font.width(prefix);
        gg.drawString(this.font, prefix, x, y, 0xFFA7B0B5, false);
        gg.drawString(this.font, this.font.plainSubstrByWidth(val == null ? "-" : val, Math.max(20, maxW - kw)),
                x + kw, y, 0xFFEFE6D0, false);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0) {
            if (inRect(mouseX, mouseY, closeX, closeY, closeSize, closeSize)) {
                this.onClose();
                return true;
            }
            if (snap.getBoolean("CanEdit") && inRect(mouseX, mouseY, customizeBtnX, customizeBtnY, customizeBtnW, customizeBtnH)) {
                Minecraft.getInstance().setScreen(new PartyCustomizationScreen(this, snap, false));
                return true;
            }
            boolean isMember = snap.getBoolean("IsMember");
            boolean isLeader = snap.getBoolean("IsLeader");
            boolean canJoinOrLeave = snap.getBoolean("IsCitizenOfNation")
                    && ((isMember && !isLeader) || (!isMember && !snap.getBoolean("ViewerHasParty")));
            if (canJoinOrLeave && inRect(mouseX, mouseY, joinLeaveBtnX, joinLeaveBtnY, joinLeaveBtnW, joinLeaveBtnH)) {
                if (this.minecraft != null && this.minecraft.player != null) {
                    String cmd = isMember ? "party leave" : ("party join " + snap.getString("PartyId"));
                    this.minecraft.player.connection.sendCommand(cmd);
                    this.onClose();
                }
                return true;
            }
            if (snap.getBoolean("HasParliament") && inRect(mouseX, mouseY, parlBtnX, parlBtnY, parlBtnW, parlBtnH)) {
                UUID natId = snap.hasUUID("NationId") ? snap.getUUID("NationId") : null;
                ParliamentNetwork.CHANNEL.sendToServer(new ParliamentNetwork.RequestOpenPacket(natId, 0, null));
                return true;
            }
            if (snap.getBoolean("IsAdmin") && snap.hasUUID("NationId")) {
                UUID natId = snap.getUUID("NationId");
                String pid = snap.getString("PartyId");
                String logoHash = ClientPartyLogoCache.INSTANCE.resolveCurrentLogoHash(pid, snap.getString("LogoHash"));
                if (!logoHash.isEmpty() && inRect(mouseX, mouseY, adminRemoveX, adminRemoveY, adminRemoveW, adminRemoveH)) {
                    PartyBrandingNetwork.CHANNEL.sendToServer(
                            new PartyBrandingNetwork.AdminPartyLogoActionPacket(natId, pid, "REMOVE", "Removed via Party Profile Admin panel"));
                    return true;
                }
                if (snap.getBoolean("HasPrevLogo") && inRect(mouseX, mouseY, adminRestoreX, adminRestoreY, adminRestoreW, adminRestoreH)) {
                    PartyBrandingNetwork.CHANNEL.sendToServer(
                            new PartyBrandingNetwork.AdminPartyLogoActionPacket(natId, pid, "RESTORE", ""));
                    return true;
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if (inRect(mouseX, mouseY, membersBoxX, membersBoxY, membersBoxW, membersBoxH)) {
            memberScroll = Math.max(0, memberScroll - (int) Math.signum(delta));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, delta);
    }

    @Override
    public void onClose() {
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
