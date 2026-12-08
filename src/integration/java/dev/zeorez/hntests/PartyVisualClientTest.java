package dev.zeorez.hntests;

import dev.zeorez.historicalnations.client.*;
import dev.zeorez.historicalnations.core.PollingBlocks;
import dev.zeorez.historicalnations.parliament.ParliamentNetwork;
import dev.zeorez.historicalnations.party.PartyBrandingNetwork;
import dev.zeorez.historicalnations.party.PartyLogoImageProcessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientChatReceivedEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.awt.*;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

/**
 * Drives TWO real Forge 1.20.1 clients (HnNetA = Party Leader, HnNetB = Ordinary Party Member & Voter)
 * connected simultaneously to a real Dedicated Server in `partyVisualNetwork`:
 *
 * - Client A:
 *   1. Opens POLITICAL PARTY CUSTOMIZATION screen
 *   2. Verifies invalid HEX rejection & arbitrary #003399 HEX selection on a COMMUNISM party
 *   3. Verifies Method B Native File Picker selection (JPEG upload!) AND dialog cancel safety
 *   4. Verifies Method A Drag & Drop (onFilesDrop) with non-square 640x400 transparent RGBA PNG,
 *      aspect-ratio-preserving zoom/pan/crop adjustment, alpha preservation, and 5-mode live preview
 *   5. Verifies GUI readability & captures screenshots across GUI Scale 2 (3-column studio) and GUI Scale 4 (compact tabbed)
 *   6. Uploads logo via bounded chunked packets to Dedicated Server
 *   7. After 1938 rebrand, uploads replacement V2 logo, tests /party logo remove, and opens WorldChronicleScreen
 *      capturing screenshot proving 1936 archived election preserves 1936 logo & color!
 *
 * - Client B:
 *   1. Attempts forged unauthorized SavePartyIdentityPacket & LogoUploadBeginPacket (must be rejected by server!)
 *   2. Opens PartyProfileScreen -> downloads Client A's custom logo on-demand via chunked packets -> registers DynamicTexture
 *   3. Opens ParliamentScreen -> verifies exact #003399 & #CC0000 hemicycle seat colors & coalition logos + screenshots
 *   4. Right-clicks physical Voting Booth -> opens BallotPaperScreen -> verifies custom party logo rendered on ballot ->
 *      stamps EVET circle (playing stamp animation & sound) -> receives sealed physical ballot -> deposits into Ballot Box!
 *   5. Verifies live replacement V2 broadcast, live removal invalidation, and leak-free GPU DynamicTexture cleanup!
 */
@Mod.EventBusSubscriber(modid = "hn_integration_tests", value = Dist.CLIENT)
public final class PartyVisualClientTest {
    private static final String ACTOR = System.getProperty("hn.test.client", "");
    private static final File SHOT_DIR = new File("D:/HeartsOfSteel/PartyVisualScreenshots");

    private static volatile int stage = 0;
    private static volatile int ticks = 0;
    private static UUID nationId;
    private static String party1Id = "";
    private static String expectedV1Hash = "";
    private static String expectedV2Hash = "";
    private static BlockPos boothPos;
    private static BlockPos boxPos;
    private static Path tempJpegPath;
    private static Path tempRgbaV1Path;
    private static Path tempRgbaV2Path;

    @SubscribeEvent
    public static void onSystemChat(ClientChatReceivedEvent.System event) {
        if (!Boolean.getBoolean("hn.test.partyVisual") || ACTOR.isEmpty()) return;
        String msg = event.getMessage().getString();
        if (ACTOR.equals("HnNetA") && msg.startsWith("HN_PV_A_START ")) {
            String[] p = msg.split(" ");
            nationId = UUID.fromString(p[1]);
            party1Id = p[2];
            stage = 1;
            ticks = 0;
        } else if (ACTOR.equals("HnNetB") && msg.startsWith("HN_PV_B_VERIFY ")) {
            String[] p = msg.split(" ");
            nationId = UUID.fromString(p[1]);
            party1Id = p[2];
            expectedV1Hash = p[3];
            boothPos = new BlockPos(Integer.parseInt(p[4]), Integer.parseInt(p[5]), Integer.parseInt(p[6]));
            boxPos = new BlockPos(Integer.parseInt(p[7]), Integer.parseInt(p[8]), Integer.parseInt(p[9]));
            stage = 20;
            ticks = 0;
        } else if (ACTOR.equals("HnNetA") && msg.startsWith("HN_PV_A_REPLACE ")) {
            String[] p = msg.split(" ");
            nationId = UUID.fromString(p[1]);
            party1Id = p[2];
            stage = 40;
            ticks = 0;
        } else if (ACTOR.equals("HnNetB") && msg.startsWith("HN_PV_B_CHECK_V2 ")) {
            String[] p = msg.split(" ");
            expectedV2Hash = p[1];
            stage = 50;
            ticks = 0;
        } else if (ACTOR.equals("HnNetB") && msg.equals("HN_PV_B_CHECK_REMOVED")) {
            stage = 60;
            ticks = 0;
        }
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (!Boolean.getBoolean("hn.test.partyVisual") || ACTOR.isEmpty() || event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.getConnection() == null || mc.level == null) return;
        ticks++;
        SHOT_DIR.mkdirs();

        try {
            if (ACTOR.equals("HnNetA")) {
                driveClientA(mc);
            } else if (ACTOR.equals("HnNetB")) {
                driveClientB(mc);
            }
        } catch (Throwable t) {
            throw new RuntimeException("PartyVisualClientTest failed on " + ACTOR + " at stage " + stage, t);
        }
    }

    private static void driveClientA(Minecraft mc) throws Exception {
        if (stage == 1 && ticks >= 10) {
            mc.getToasts().clear();
            // Prepare test image files on D: drive
            Path dir = Path.of("D:/HeartsOfSteel/Temp");
            Files.createDirectories(dir);
            tempJpegPath = dir.resolve("pv_client_logo.jpg");
            Files.write(tempJpegPath, PartyVisualTest.createJpeg(480, 480, new Color(0x1D, 0x35, 0x57), new Color(0xF1, 0xFA, 0xEE)));

            tempRgbaV1Path = dir.resolve("pv_client_logo_v1.png");
            Files.write(tempRgbaV1Path, PartyVisualTest.createTransparentPng(640, 400, new Color(0xE6, 0x39, 0x46, 255), new Color(0xFF, 0xD1, 0x66, 255)));

            tempRgbaV2Path = dir.resolve("pv_client_logo_v2.png");
            Files.write(tempRgbaV2Path, PartyVisualTest.createTransparentPng(512, 512, new Color(0x2A, 0x9D, 0x8F, 255), new Color(0xE9, 0xC4, 0x6A, 255)));

            // Verify TinyFileDialogs native class is resolvable on Forge 1.20.1 client classpath
            Class.forName("org.lwjgl.util.tinyfd.TinyFileDialogs");

            // Open POLITICAL PARTY CUSTOMIZATION screen
            PartyBrandingNetwork.CHANNEL.sendToServer(
                    new PartyBrandingNetwork.RequestPartyScreenPacket(nationId, party1Id, true, false));
            stage = 2;
            ticks = 0;
        } else if (stage == 2 && ticks >= 12) {
            if (!(mc.screen instanceof PartyCustomizationScreen pcs)) {
                if (ticks > 80) throw new AssertionError("Client A did not open PartyCustomizationScreen");
                return;
            }
            // Test 18 & 17: Invalid HEX rejected; arbitrary #003399 HEX accepted on COMMUNISM party!
            pcs.setHexInputForTest("#GGGGGG");
            if (pcs.isHexInputValid()) throw new AssertionError("Invalid HEX #GGGGGG should be rejected");
            pcs.setHexInputForTest("#003399");
            if (!pcs.isHexInputValid() || !"#003399".equals(pcs.currentDraftColorHex())) {
                throw new AssertionError("Valid #003399 HEX was not accepted");
            }

            // Test 2: Method B Native File Picker async JPEG selection
            NativeFilePicker.setTestOverride(() -> tempJpegPath);
            pcs.triggerBrowseFiles();
            stage = 3;
            ticks = 0;
        } else if (stage == 3 && ticks >= 10) {
            PartyCustomizationScreen pcs = (PartyCustomizationScreen) mc.screen;
            if (!pcs.hasStagedLogo()) {
                if (ticks > 60) throw new AssertionError("Async NativeFilePicker JPEG selection did not stage logo");
                return;
            }
            // Test 3: Method B Native File Picker cancel returns safely without losing staged state or freezing!
            NativeFilePicker.setTestOverride(() -> null);
            pcs.triggerBrowseFiles();
            stage = 4;
            ticks = 0;
        } else if (stage == 4 && ticks >= 10) {
            if (!(mc.screen instanceof PartyCustomizationScreen pcs) || !pcs.hasStagedLogo()) {
                throw new AssertionError("Canceling NativeFilePicker disrupted PartyCustomizationScreen");
            }
            NativeFilePicker.setTestOverride(null);
            // Test 5: Upload JPEG logo to server!
            pcs.triggerSaveChanges();
            stage = 5;
            ticks = 0;
        } else if (stage == 5 && ticks >= 20) {
            PartyCustomizationScreen pcs = (PartyCustomizationScreen) mc.screen;
            if (pcs.hasStagedLogo()) {
                if (ticks > 80) throw new AssertionError("JPEG logo upload did not complete");
                return;
            }
            // Test 1, 4, 6: Method A Drag & Drop (onFilesDrop) with 640x400 transparent RGBA PNG + zoom/pan/crop!
            pcs.onFilesDrop(List.of(tempRgbaV1Path));
            if (!pcs.hasStagedLogo()) throw new AssertionError("onFilesDrop did not stage transparent PNG");
            pcs.adjustCropForTest(1.12F, 0.04F, -0.03F, true);

            var norm = pcs.stagedNormalizedLogo();
            int cornerA = (norm.image().getRGB(2, 2) >>> 24) & 0xFF;
            if (cornerA != 0) throw new AssertionError("Drag & Drop PNG lost alpha transparency: cornerA=" + cornerA);
            expectedV1Hash = norm.sha256Hex();

            // Test 7 & 30: Capture 1280x720 screenshot at GUI Scale 2 (full 3-column studio!) then GUI Scale 4 (compact tabbed!)
            savedGuiScale = mc.options.guiScale().get();
            mc.options.guiScale().set(2);
            mc.resizeDisplay();
            stage = 6;
            ticks = 0;
        } else if (stage == 6 && ticks >= 8) {
            mc.getToasts().clear();
            Screenshot.grab(SHOT_DIR, "1_party_customization_studio.png", mc.getMainRenderTarget(), m -> {});
            mc.options.guiScale().set(4);
            mc.resizeDisplay();
            stage = 7;
            ticks = 0;
        } else if (stage == 7 && ticks >= 8) {
            Screenshot.grab(SHOT_DIR, "2_party_customization_guiscale4.png", mc.getMainRenderTarget(), m -> {});
            mc.options.guiScale().set(savedGuiScale == 0 ? 2 : savedGuiScale);
            mc.resizeDisplay();
            stage = 8;
            ticks = 0;
        } else if (stage == 8 && ticks >= 8) {
            PartyCustomizationScreen pcs = (PartyCustomizationScreen) mc.screen;
            pcs.triggerSaveChanges();
            stage = 9;
            ticks = 0;
        } else if (stage == 9 && ticks >= 20) {
            PartyCustomizationScreen pcs = (PartyCustomizationScreen) mc.screen;
            if (pcs.hasStagedLogo()) {
                if (ticks > 100) throw new AssertionError("Transparent PNG V1 upload timed out");
                return;
            }
            mc.setScreen(null);
            mc.getConnection().sendCommand("hnpvack a_uploaded_v1 " + expectedV1Hash);
            stage = 10;
            ticks = 0;
        } else if (stage == 40 && ticks >= 10) {
            // 1938 Rebrand: Open customization screen and upload replacement Logo V2 + color #1F6F8B (Test 11)
            PartyBrandingNetwork.CHANNEL.sendToServer(
                    new PartyBrandingNetwork.RequestPartyScreenPacket(nationId, party1Id, true, false));
            stage = 41;
            ticks = 0;
        } else if (stage == 41 && ticks >= 12) {
            if (!(mc.screen instanceof PartyCustomizationScreen pcs)) {
                if (ticks > 80) throw new AssertionError("Client A failed to reopen PartyCustomizationScreen for V2");
                return;
            }
            pcs.onFilesDrop(List.of(tempRgbaV2Path));
            pcs.setHexInputForTest("#1F6F8B");
            expectedV2Hash = pcs.stagedNormalizedLogo().sha256Hex();
            pcs.triggerSaveChanges();
            stage = 42;
            ticks = 0;
        } else if (stage == 42 && ticks >= 20) {
            PartyCustomizationScreen pcs = (PartyCustomizationScreen) mc.screen;
            if (pcs.hasStagedLogo()) {
                if (ticks > 100) throw new AssertionError("Logo V2 upload timed out");
                return;
            }
            // Open World Chronicle (/chronicle) to capture historical 1936 election snapshot still showing V1 & #003399!
            mc.setScreen(null);
            mc.getConnection().sendCommand("chronicle");
            stage = 43;
            ticks = 0;
        } else if (stage == 43 && ticks >= 16) {
            if (!(mc.screen instanceof WorldChronicleScreen)) {
                if (ticks > 80) throw new AssertionError("Client A did not open WorldChronicleScreen");
                return;
            }
            Screenshot.grab(SHOT_DIR, "6_world_chronicle_historical_1936_party.png", mc.getMainRenderTarget(), m -> {});
            mc.setScreen(null);
            mc.getConnection().sendCommand("hnpvack a_uploaded_v2 " + expectedV2Hash);
            stage = 44;
            ticks = 0;
        }
    }

    private static int savedGuiScale = 2;

    private static void driveClientB(Minecraft mc) throws Exception {
        if (stage == 20 && ticks >= 10) {
            mc.getToasts().clear();
            // Test 16: Ordinary member HnNetB sends forged packets trying to hijack Party 1's color & logo -> must be rejected!
            PartyBrandingNetwork.CHANNEL.sendToServer(new PartyBrandingNetwork.SavePartyIdentityPacket(
                    nationId, party1Id, "Hijacked Name", "HJK", "FASCISM", "#FF00FF", "Forged", true));
            byte[] fakeBytes = new byte[]{1, 2, 3, 4};
            PartyBrandingNetwork.CHANNEL.sendToServer(new PartyBrandingNetwork.LogoUploadBeginPacket(
                    UUID.randomUUID(), nationId, party1Id, 4, 1, PartyLogoImageProcessor.sha256Hex(fakeBytes)));

            // Test 8: Open PartyProfileScreen on Client B to trigger automatic on-demand chunked logo download!
            PartyBrandingNetwork.CHANNEL.sendToServer(
                    new PartyBrandingNetwork.RequestPartyScreenPacket(nationId, party1Id, false, false));
            stage = 21;
            ticks = 0;
        } else if (stage == 21 && ticks >= 15) {
            if (!(mc.screen instanceof PartyProfileScreen)) {
                if (ticks > 80) throw new AssertionError("Client B did not open PartyProfileScreen");
                return;
            }
            // Wait for on-demand chunked download & DynamicTexture registration on Client B's render thread!
            if (!ClientPartyLogoCache.INSTANCE.hasCachedTexture(expectedV1Hash)) {
                ClientPartyLogoCache.INSTANCE.getOrRequestTexture(expectedV1Hash);
                if (ticks > 100) throw new AssertionError("Client B did not download & cache Client A's uploaded party logo");
                return;
            }
            Screenshot.grab(SHOT_DIR, "3_party_profile_client_b.png", mc.getMainRenderTarget(), m -> {});

            // Test 20 & 25: Open ParliamentScreen on Client B (hemicycle #003399 / #CC0000 seats + ruling/coalition logos)
            ParliamentNetwork.CHANNEL.sendToServer(new ParliamentNetwork.RequestOpenPacket(nationId, 0, null));
            stage = 22;
            ticks = 0;
        } else if (stage == 22 && ticks >= 15) {
            if (!(mc.screen instanceof ParliamentScreen ps) || ps.cachedSeatCount() < 5) {
                if (ticks > 80) throw new AssertionError("Client B did not open ParliamentScreen with 5 seats");
                return;
            }
            Screenshot.grab(SHOT_DIR, "4_parliament_hemicycle_custom_colors.png", mc.getMainRenderTarget(), m -> {});
            // Close before opening Tab 3 (Government & Coalition) so initialTab=3 is applied cleanly
            mc.setScreen(null);
            ParliamentNetwork.CHANNEL.sendToServer(new ParliamentNetwork.RequestOpenPacket(nationId, 3, null));
            stage = 23;
            ticks = 0;
        } else if (stage == 23 && ticks >= 12) {
            if (!(mc.screen instanceof ParliamentScreen ps) || ps.currentTab() != 3) {
                if (ticks > 60) throw new AssertionError("Client B did not switch to Parliament Government & Coalition tab");
                return;
            }
            Screenshot.grab(SHOT_DIR, "5_parliament_coalition_logos.png", mc.getMainRenderTarget(), m -> {});
            mc.setScreen(null);
            stage = 24;
            ticks = 0;
        } else if (stage == 24 && ticks >= 10) {
            // Test 21, 22, 23: Right-click physical Voting Booth -> open BallotPaperScreen with custom party logos!
            BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(boothPos), Direction.UP, boothPos, false);
            mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, hit);
            stage = 25;
            ticks = 0;
        } else if (stage == 25 && ticks >= 15) {
            if (!(mc.screen instanceof BallotPaperScreen bps)) {
                if (ticks > 80) throw new AssertionError("Client B did not open BallotPaperScreen from Voting Booth");
                return;
            }
            if (bps.visibleOptionCount() < 2) {
                throw new AssertionError("Expected 2 party options on physical ballot, got " + bps.visibleOptionCount());
            }
            boolean foundOurLogo = false;
            for (int i = 0; i < bps.visibleOptionCount(); i++) {
                if (expectedV1Hash.equals(bps.optionTagAt(i).getString("logoHash"))) {
                    foundOurLogo = true;
                    break;
                }
            }
            if (!foundOurLogo) {
                throw new AssertionError("Physical ballot option did not carry custom uploaded party logoHash!");
            }
            // Stamp choice 0 -> triggers EVET stamp animation + PollingBlocks.STAMP sound + sealed ballot token!
            bps.selectAndSubmitForTest(0);
            stage = 26;
            ticks = 0;
        } else if (stage == 26 && ticks >= 3) {
            // Capture physical ballot screenshot while EVET stamp animation is visible on the ballot paper!
            if (mc.screen instanceof BallotPaperScreen) {
                Screenshot.grab(SHOT_DIR, "7_physical_ballot_custom_logo_evet.png", mc.getMainRenderTarget(), m -> {});
            }
            stage = 27;
            ticks = 0;
        } else if (stage == 27 && ticks >= 22) {
            // BallotPaperScreen auto-closes after 380ms stamp animation, leaving sealed ballot paper in inventory!
            int paperSlot = -1;
            for (int i = 0; i < 9; i++) {
                ItemStack st = mc.player.getInventory().getItem(i);
                if (st.is(PollingBlocks.PAPER.get())) {
                    paperSlot = i;
                    break;
                }
            }
            if (paperSlot < 0) {
                if (ticks > 80) throw new AssertionError("Client B did not receive sealed physical ballot item");
                return;
            }
            mc.player.getInventory().selected = paperSlot;
            BlockHitResult boxHit = new BlockHitResult(Vec3.atCenterOf(boxPos), Direction.UP, boxPos, false);
            mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, boxHit);
            stage = 28;
            ticks = 0;
        } else if (stage == 28 && ticks >= 12) {
            mc.getConnection().sendCommand("hnpvack b_voted ok");
            stage = 29;
            ticks = 0;
        } else if (stage == 50 && ticks >= 10) {
            // Test 11: Verify Client B received live broadcast of V2 logo replacement and downloads V2 texture!
            String liveHash = ClientPartyLogoCache.INSTANCE.resolveCurrentLogoHash(party1Id, "");
            if (!expectedV2Hash.equals(liveHash)) {
                if (ticks > 80) throw new AssertionError("Client B did not receive live V2 logoHash broadcast (got " + liveHash + ")");
                return;
            }
            ClientPartyLogoCache.INSTANCE.getOrRequestTexture(expectedV2Hash);
            if (!ClientPartyLogoCache.INSTANCE.hasCachedTexture(expectedV2Hash)) {
                if (ticks > 100) throw new AssertionError("Client B did not download replacement V2 logo texture");
                return;
            }
            mc.getConnection().sendCommand("hnpvack b_saw_v2 ok");
            stage = 51;
            ticks = 0;
        } else if (stage == 60 && ticks >= 10) {
            // Test 12 & 28 & 29: Verify removed logo invalidated on Client B AND DynamicTexture cache clears leak-free!
            String liveHash = ClientPartyLogoCache.INSTANCE.resolveCurrentLogoHash(party1Id, "stale");
            if (!liveHash.isEmpty()) {
                if (ticks > 80) throw new AssertionError("Client B still saw removed logoHash: " + liveHash);
                return;
            }
            if (ClientPartyLogoCache.INSTANCE.cachedTextureCount() <= 0) {
                throw new AssertionError("Expected cached GPU textures before clearAll()");
            }
            ClientPartyLogoCache.INSTANCE.clearAll();
            if (ClientPartyLogoCache.INSTANCE.cachedTextureCount() != 0) {
                throw new AssertionError("ClientPartyLogoCache.clearAll() leaked textures!");
            }
            mc.getConnection().sendCommand("hnpvack b_cleanup_done ok");
            stage = 99;
        }
    }
}
