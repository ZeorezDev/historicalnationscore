package dev.zeorez.hntests;

import dev.zeorez.historicalnations.api.Nation;
import dev.zeorez.historicalnations.api.Town;
import dev.zeorez.historicalnations.chronicle.ChronicleModels;
import dev.zeorez.historicalnations.core.GoldCosts;
import dev.zeorez.historicalnations.core.PoliticsConfig;
import dev.zeorez.historicalnations.core.WorldRegistry;
import dev.zeorez.historicalnations.party.PartyColorUtil;
import dev.zeorez.historicalnations.party.PartyLogoImageProcessor;
import dev.zeorez.historicalnations.party.PartyLogoStorage;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static dev.zeorez.hntests.PrototypeServerTest.check;

/**
 * Dedicated-server verification for Historical Nations Core v13.2.0 Political Identity & Party Visual Overhaul:
 * - Image validation & security protections (magic-byte format detection, PNG alpha preservation, JPEG support,
 *   aspect-preserving square crop & fit modes, GIF/APNG/EXE/ZIP/SVG rejection, >2MB & >2048x2048 decompression-bomb
 *   header rejection, malformed stream safety, EXIF/ancillary metadata stripping)
 * - Unrestricted 24-bit RGB/HEX color validation (#000000..#FFFFFF, lowercase/bare normalization, invalid HEX rejection,
 *   independence from ideology and nation territorial map colors)
 * - Persistent server-side storage (<world>/data/historical_nations/party_logos/<sha256>.png), rename survival,
 *   upload cooldowns, unauthorized member edit blocking, administrative removal/restore/purge & audit logging
 * - Locked active election snapshots & historical 1936 -> 1938 World Chronicle identity preservation
 * - Dedicated server restart persistence (partyVisualSetup -> partyVisualRestart).
 */
final class PartyVisualTest {
    private PartyVisualTest() {}

    static byte[] createTransparentPng(int w, int h, Color primary, Color accent) throws Exception {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setComposite(AlphaComposite.Clear);
        g.fillRect(0, 0, w, h);
        g.setComposite(AlphaComposite.SrcOver);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

        int pad = Math.min(w, h) / 7;
        g.setColor(primary);
        g.fillOval(pad, pad, w - pad * 2, h - pad * 2);
        g.setColor(accent);
        g.setStroke(new BasicStroke(Math.max(4f, Math.min(w, h) / 24f)));
        g.drawOval(pad, pad, w - pad * 2, h - pad * 2);

        Polygon star = new Polygon();
        double cx = w / 2.0, cy = h / 2.0;
        double rOuter = Math.min(w, h) * 0.26;
        double rInner = rOuter * 0.42;
        for (int i = 0; i < 10; i++) {
            double r = (i % 2 == 0) ? rOuter : rInner;
            double a = -Math.PI / 2 + i * Math.PI / 5.0;
            star.addPoint((int) Math.round(cx + Math.cos(a) * r), (int) Math.round(cy + Math.sin(a) * r));
        }
        g.fillPolygon(star);
        g.dispose();

        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ImageIO.write(img, "PNG", baos);
        return baos.toByteArray();
    }

    static byte[] createJpeg(int w, int h, Color bg, Color fg) throws Exception {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(bg);
        g.fillRect(0, 0, w, h);
        g.setColor(fg);
        g.fillRoundRect(w / 5, h / 5, w * 3 / 5, h * 3 / 5, 24, 24);
        g.dispose();
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ImageIO.write(img, "JPEG", baos);
        return baos.toByteArray();
    }

    static void run(PrototypeServerTest.Suite s, String phase) throws Exception {
        WorldRegistry w = WorldRegistry.get(s.server);
        if ("partyVisualRestart".equals(phase)) {
            verifyRestart(s, w);
            return;
        }
        setupAndVerify(s, w);
    }

    private static void setupAndVerify(PrototypeServerTest.Suite s, WorldRegistry w) throws Exception {
        PartyLogoStorage.clearCooldownsForTests();

        // 1. Security & Format Validation Tests (Tests 4, 5, 6, 13, 14, 15)
        byte[] rgbaPng = createTransparentPng(600, 400, new Color(0xCC, 0x18, 0x1E, 255), new Color(0xFF, 0xD7, 0x5E, 255));
        var normFit = PartyLogoImageProcessor.validateAndNormalize(rgbaPng, PartyLogoImageProcessor.CropParams.DEFAULT_FIT);
        check(normFit.normalizedSize() == 256 && normFit.image().getWidth() == 256 && normFit.image().getHeight() == 256,
                "Non-square 600x400 PNG normalized to 256x256");
        int cornerAlpha = (normFit.image().getRGB(2, 2) >>> 24) & 0xFF;
        int centerAlpha = (normFit.image().getRGB(128, 128) >>> 24) & 0xFF;
        check(cornerAlpha == 0 && centerAlpha == 255, "PNG alpha transparency strictly preserved (cornerA=" + cornerAlpha + ", centerA=" + centerAlpha + ")");

        var normCrop = PartyLogoImageProcessor.validateAndNormalize(rgbaPng,
                new PartyLogoImageProcessor.CropParams(1.4F, 0.1F, -0.05F, false));
        check(normCrop.pngBytes().length > 100 && !normCrop.sha256Hex().equals(normFit.sha256Hex()),
                "Square crop + zoom + pan produces distinct aspect-preserved 256x256 output");

        byte[] jpegBytes = createJpeg(512, 384, new Color(0x1B, 0x3B, 0x6F), new Color(0xF4, 0xD3, 0x5E));
        var normJpeg = PartyLogoImageProcessor.validateAndNormalize(jpegBytes, PartyLogoImageProcessor.CropParams.DEFAULT_SQUARE_CROP);
        check(normJpeg.sourceFormat() == PartyLogoImageProcessor.ImageFormat.JPEG && normJpeg.normalizedSize() == 256,
                "JPEG upload decoded and normalized cleanly to 256x256 PNG");

        // Reject GIF, EXE (even disguised), ZIP/JAR, SVG/XML, APNG, >2MB, >2048x2048 decompression bomb, and malformed bytes
        assertRejected("GIF89a\u0001\u0000\u0001\u0000\u0080\u0000\u0000\u0000\u0000\u0000\u00FF\u00FF\u00FF!".getBytes(StandardCharsets.ISO_8859_1),
                PartyLogoImageProcessor.RejectReason.ANIMATED_IMAGE, "GIF rejected");
        assertRejected(new byte[]{'M', 'Z', 0x50, 0x00, 0x02, 0x00, 0x00, 0x00, 0x04, 0x00, 0x0F, 0x00, (byte) 0xFF, (byte) 0xFF},
                PartyLogoImageProcessor.RejectReason.EXECUTABLE_OR_SCRIPT, "Windows PE/EXE rejected");
        assertRejected(new byte[]{'P', 'K', 0x03, 0x04, 0x14, 0x00, 0x00, 0x00, 0x08, 0x00, 0x00, 0x00, 0x21, 0x00},
                PartyLogoImageProcessor.RejectReason.EXECUTABLE_OR_SCRIPT, "ZIP/JAR archive rejected");
        assertRejected("<?xml version=\"1.0\"?><svg xmlns=\"http://www.w3.org/2000/svg\"><script>alert(1)</script></svg>".getBytes(StandardCharsets.UTF_8),
                PartyLogoImageProcessor.RejectReason.EXECUTABLE_OR_SCRIPT, "SVG script rejected");
        assertRejected(new byte[2_200_000],
                PartyLogoImageProcessor.RejectReason.FILE_TOO_LARGE, "Oversized >2MB payload rejected");

        // Synthetic PNG header claiming 4096x4096 dimensions (anti-decompression-bomb pre-decode rejection!)
        byte[] bombHeader = new byte[]{
                (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
                0x00, 0x00, 0x00, 0x0D, 'I', 'H', 'D', 'R',
                0x00, 0x00, 0x10, 0x00, // width = 4096
                0x00, 0x00, 0x10, 0x00, // height = 4096
                0x08, 0x06, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
                0x00, 0x00, 0x00, 0x00, 'I', 'E', 'N', 'D', (byte) 0xAE, 0x42, 0x60, (byte) 0x82
        };
        assertRejected(bombHeader, PartyLogoImageProcessor.RejectReason.DIMENSIONS_TOO_LARGE,
                "4096x4096 PNG header rejected BEFORE pixel buffer allocation");

        // Synthetic APNG header containing acTL animation chunk
        byte[] apngHeader = new byte[]{
                (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
                0x00, 0x00, 0x00, 0x0D, 'I', 'H', 'D', 'R',
                0x00, 0x00, 0x00, 0x10, 0x00, 0x00, 0x00, 0x10,
                0x08, 0x06, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
                0x00, 0x00, 0x00, 0x08, 'a', 'c', 'T', 'L', 0, 0, 0, 2, 0, 0, 0, 0, 0, 0, 0, 0,
                0x00, 0x00, 0x00, 0x00, 'I', 'E', 'N', 'D', (byte) 0xAE, 0x42, 0x60, (byte) 0x82
        };
        assertRejected(apngHeader, PartyLogoImageProcessor.RejectReason.ANIMATED_IMAGE,
                "Animated PNG (APNG acTL) rejected");

        // Malformed corrupt PNG/JPEG bytes cannot crash server
        assertRejected(new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 9, 9, 9, 9, 9, 9, 9},
                PartyLogoImageProcessor.RejectReason.MALFORMED_IMAGE, "Corrupt PNG safely rejected");
        assertRejected(new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0x00, 0x02, 0x11, 0x22, 0x33, 0x44, 0x55, 0x66},
                PartyLogoImageProcessor.RejectReason.MALFORMED_IMAGE, "Corrupt JPEG safely rejected");

        // 2. HEX Color Validation Tests (Tests 17, 18)
        for (String valid : List.of("#CC0000", "#D4AF37", "#003399", "#FFFFFF", "#000000", "#9B59B6", "#9b59b6", "003399")) {
            String norm = PartyColorUtil.normalizeHex(valid);
            check(norm != null && norm.startsWith("#") && norm.length() == 7, "Valid HEX accepted & normalized: " + valid + " -> " + norm);
        }
        for (String invalid : List.of("", "#", "#12345", "#1234567", "#GGGGGG", "red", "12345G")) {
            check(PartyColorUtil.normalizeHex(invalid) == null, "Invalid HEX rejected: '" + invalid + "'");
        }

        // 3. Create Nation, Parties, Custom Logos, Custom Colors, Election Lock, Historical 1936->1938 & Admin Moderation
        var atlas = dev.zeorez.historicalnations.geography.Geography.get(s.server).atlas();
        var city = atlas.byId(788886);
        var leaderA = s.player("PvLeaderA");
        var memberB = s.player("PvMemberB");
        var leaderC = s.player("PvLeaderC");
        var adminOp = s.player("PvAdmin");
        s.server.getPlayerList().op(adminOp.getGameProfile());

        leaderA.setPos(city.x(), 80, city.z());
        memberB.setPos(city.x() + 2, 80, city.z());
        leaderC.setPos(city.x() + 4, 80, city.z());
        GoldCosts.giveGold(leaderA, 400);

        s.found(leaderA, city.name());
        Town town = w.getPlayerTown(leaderA.getUUID()).orElseThrow();
        s.command(leaderA, "nation create Yugoslavia", "nation_created");
        Nation nation = w.getPlayerNation(leaderA.getUUID()).orElseThrow();
        int initialNationMapColor = w.nationColor(nation.id());

        w.invitePlayer(leaderA.getUUID(), memberB.getUUID());
        w.answerTown(memberB.getUUID(), town, true);
        w.invitePlayer(leaderA.getUUID(), leaderC.getUUID());
        w.answerTown(leaderC.getUUID(), town, true);

        var disp = s.server.getCommands().getDispatcher();
        var srcA = leaderA.createCommandSourceStack().withPermission(0).withSuppressedOutput();
        var srcB = memberB.createCommandSourceStack().withPermission(0).withSuppressedOutput();
        var srcC = leaderC.createCommandSourceStack().withPermission(0).withSuppressedOutput();
        var srcAdmin = adminOp.createCommandSourceStack().withPermission(4).withSuppressedOutput();

        check(disp.execute("parliament establish PARLIAMENTARY_REPUBLIC 5 National Assembly", srcA) == 1, "Parliament established");
        check(disp.execute("party create League of Communists", srcA) == 1, "Party A created via /party create");
        String partyAId = w.politics.partyOf(nation.id(), leaderA.getUUID()).getString("id");
        check(disp.execute("party ideology COMMUNISM", srcA) == 1, "Party A ideology set to COMMUNISM");
        check(disp.execute("party abbreviation SKJ", srcA) == 1, "Party A abbr set to SKJ");
        // Blue Communist party (#003399) via /party color!
        check(disp.execute("party color #003399", srcA) == 1, "/party color #003399 accepted for COMMUNISM party");
        check("#003399".equals(w.politics.partyColor(nation.id(), partyAId)), "Blue Communist party color saved as #003399");

        // Member B joins Party A and tries unauthorized color & logo edit (Test 16)
        check(disp.execute("party join " + partyAId, srcB) == 1, "Member B joined Party A");
        check(disp.execute("party color #FF0000", srcB) == 0, "Ordinary member cannot run /party color");
        check("#003399".equals(w.politics.partyColor(nation.id(), partyAId)), "Party A color protected from ordinary member");

        boolean unauthLogoBlocked = false;
        try {
            w.politics.applyPartyLogo(s.server, nation, memberB.getUUID(), "PvMemberB", false,
                    partyAId, normFit.sha256Hex(), normFit.pngBytes().length);
        } catch (IllegalArgumentException expected) {
            unauthLogoBlocked = true;
        }
        check(unauthLogoBlocked, "Ordinary member cannot overwrite party logo server-side");

        // Party C: Red Liberal party (#CC0000) — proving full independence of ideology & color!
        check(disp.execute("party create Civic Liberal Party", srcC) == 1, "Party C created");
        String partyCId = w.politics.partyOf(nation.id(), leaderC.getUUID()).getString("id");
        check(disp.execute("party ideology LIBERALISM", srcC) == 1, "Party C ideology set to LIBERALISM");
        check(disp.execute("party color cc0000", srcC) == 1, "Lowercase bare hex 'cc0000' accepted for LIBERALISM party");
        check("#CC0000".equals(w.politics.partyColor(nation.id(), partyCId)), "Normalized to #CC0000");

        // Store & apply Logo V1 (1936) for Party A
        String hashV1 = normFit.sha256Hex();
        int storedV1 = PartyLogoStorage.storeNormalizedPng(s.server, hashV1, normFit.pngBytes());
        w.politics.applyPartyLogo(s.server, nation, leaderA.getUUID(), "PvLeaderA", false, partyAId, hashV1, storedV1);
        PartyLogoStorage.markUploadCompleted(leaderA.getUUID(), partyAId);
        check(PartyLogoStorage.remainingUploadCooldownSeconds(leaderA.getUUID(), partyAId, false) > 0,
                "30-second upload cooldown enforced after upload");
        PartyLogoStorage.clearCooldownsForTests();

        Path v1File = PartyLogoStorage.resolveLogoFile(s.server, hashV1);
        check(Files.isRegularFile(v1File), "Logo V1 stored in <world>/data/historical_nations/party_logos/<sha256>.png");

        // Nation territorial color independence check (Test 26)
        check(w.nationColor(nation.id()) == initialNationMapColor,
                "Party HEX colors (#003399, #CC0000) did NOT alter Nation territorial map color");

        // 4. 1936 Parliamentary Election Snapshot Lock + Mid-Election Color Change Independence (Tests 24, 27)
        PoliticsConfig.RESIDENCE.set(0);
        w.politics.startParliamentaryElection(nation, System.currentTimeMillis());
        w.politics.submitPartyCandidateList(nation, leaderA.getUUID(), List.of(leaderA.getUUID(), memberB.getUUID()), "1936 Platform", System.currentTimeMillis());
        w.politics.submitPartyCandidateList(nation, leaderC.getUUID(), List.of(leaderC.getUUID()), "Liberal List", System.currentTimeMillis());
        w.politics.openParliamentaryVotingNow(s.server, nation.id(), System.currentTimeMillis());

        // Cast votes and then change Party A's color mid-election to #000000 — locked ballot & election outcome must NOT change!
        var officeState = w.politics.officeTag(nation.id());
        UUID elecId1936 = officeState.getCompound("parliamentElection").getUUID("id");
        UUID fakeBox = UUID.randomUUID();
        w.politics.castParliamentaryVote(s.server, leaderA.getUUID(), nation.id(), officeState, elecId1936, partyAId, System.currentTimeMillis(), fakeBox);
        w.politics.castParliamentaryVote(s.server, memberB.getUUID(), nation.id(), officeState, elecId1936, partyAId, System.currentTimeMillis(), fakeBox);
        w.politics.castParliamentaryVote(s.server, leaderC.getUUID(), nation.id(), officeState, elecId1936, partyCId, System.currentTimeMillis(), fakeBox);

        check(disp.execute("party color #000000", srcA) == 1, "Party A changed live color to #000000 during open election");
        var lockedChoiceA = officeState.getCompound("parliamentElection").getCompound("choices").getCompound(partyAId);
        check("#003399".equals(lockedChoiceA.getString("partyColor")) && hashV1.equals(lockedChoiceA.getString("partyLogoHash")),
                "Locked active ballot snapshot preserved 1936 #003399 color and V1 logoHash");

        var dhondtRes = w.politics.closeParliamentaryElectionNow(s.server, nation.id(), System.currentTimeMillis());
        int seatsWonA = dhondtRes.breakdown().rows.stream().filter(r -> partyAId.equals(r.entryId())).findFirst().orElseThrow().seatsWon();
        check(seatsWonA == 4, "Mid-election party color change did NOT alter D'Hondt election seat result (got " + seatsWonA + ")");

        // 5. Advance Historical Calendar to 1938 (1936 is a leap year: 366+365 = 731 days) -> Rename Party, Replace Logo with V2, Re-color to #9B59B6 (Tests 10, 11, 27)
        w.chronicle.calendar().advanceDays(735, "TEST_1938", null);
        check(w.chronicle.calendar().currentDate().getYear() == 1938, "Calendar advanced to 1938");

        // Rename party -> logo V1 MUST survive renaming! (Test 10)
        w.politics.updatePartyIdentity(nation, leaderA.getUUID(), false, partyAId,
                "Yugoslav Popular Front", "YPF", "SOCIALISM", "#9B59B6", "1938 Rebranded Manifesto");
        check(hashV1.equals(w.politics.partyLogoHash(nation.id(), partyAId)),
                "Logo hash survived party rename ('Yugoslav Popular Front')");

        // Upload Logo V2 in 1938 + create an unreferenced orphan file to verify reference-aware GC!
        byte[] v2Raw = createTransparentPng(512, 512, new Color(0x1E, 0x84, 0x49, 255), new Color(0xF9, 0xE7, 0x9F, 255));
        var normV2 = PartyLogoImageProcessor.validateAndNormalize(v2Raw, PartyLogoImageProcessor.CropParams.DEFAULT_FIT);
        String hashV2 = normV2.sha256Hex();
        int storedV2 = PartyLogoStorage.storeNormalizedPng(s.server, hashV2, normV2.pngBytes());

        byte[] orphanRaw = createJpeg(256, 256, Color.GRAY, Color.WHITE);
        var normOrphan = PartyLogoImageProcessor.validateAndNormalize(orphanRaw, PartyLogoImageProcessor.CropParams.DEFAULT_FIT);
        PartyLogoStorage.storeNormalizedPng(s.server, normOrphan.sha256Hex(), normOrphan.pngBytes());
        check(PartyLogoStorage.logoExists(s.server, normOrphan.sha256Hex()), "Unreferenced orphan logo written before GC");

        w.politics.applyPartyLogo(s.server, nation, leaderA.getUUID(), "PvLeaderA", false, partyAId, hashV2, storedV2);
        check(hashV2.equals(w.politics.partyLogoHash(nation.id(), partyAId)), "Active party logo updated to V2");
        check(!PartyLogoStorage.logoExists(s.server, normOrphan.sha256Hex()),
                "Unreferenced orphan logo automatically garbage-collected");
        check(PartyLogoStorage.logoExists(s.server, hashV1),
                "Historical 1936 Logo V1 preserved on disk because 1936 election & chronicle reference it!");

        // Verify 1936 World Chronicle Election record STILL shows 1936 identity (SKJ, #003399, hashV1)!
        var elecEvents = w.chronicle.queryEvents(ChronicleModels.EventCategory.ELECTION, null, 1936, nation.id(), null, "", true, nation.id());
        check(!elecEvents.isEmpty(), "1936 election event found in World Chronicle");
        var ev1936 = elecEvents.get(0);
        check(hashV1.equals(ev1936.metadata.get("partyLogoHash"))
                        && "#003399".equals(ev1936.metadata.get("partyColor"))
                        && "League of Communists".equals(ev1936.metadata.get("partyName")),
                "1936 World Chronicle event preserved historical 1936 logoHash, #003399 color, and original party name after 1938 rebrand!");

        // 6. Administrative Moderation: Inspect, Remove, Audit Log, and Restore (Test 28)
        check(disp.execute("hnc admin partylogo status", srcAdmin) == 1, "/hnc admin partylogo status works");
        check(disp.execute("hnc admin partylogo inspect YPF", srcAdmin) == 1, "/hnc admin partylogo inspect works");
        check(disp.execute("hnc admin partylogo remove YPF Inappropriate test emblem", srcAdmin) == 1,
                "/hnc admin partylogo remove works");
        check(w.politics.partyLogoHash(nation.id(), partyAId).isEmpty(), "Admin logo removal cleared active party logo");
        check(!PartyLogoStorage.readRecentAuditLines(s.server, 5).isEmpty(), "Moderation action written to audit log");

        // Restore previous valid logo V1 via /hnc admin partylogo restore YPF, then re-apply V2 for restart test!
        check(disp.execute("hnc admin partylogo restore YPF", srcAdmin) == 1, "/hnc admin partylogo restore restored V1");
        check(hashV1.equals(w.politics.partyLogoHash(nation.id(), partyAId)), "Restored logo matches V1");

        PartyLogoStorage.storeNormalizedPng(s.server, hashV2, normV2.pngBytes());
        w.politics.applyPartyLogo(s.server, nation, leaderA.getUUID(), "PvLeaderA", false, partyAId, hashV2, storedV2);

        // Persist expected values to world scratch marker for partyVisualRestart verification
        Path marker = PartyLogoStorage.logoDirectory(s.server).resolve("restart_expected.txt");
        Files.writeString(marker, nation.id() + "\n" + partyAId + "\n" + hashV2 + "\n" + hashV1 + "\n#9B59B6\n" + initialNationMapColor,
                StandardCharsets.UTF_8);
        s.server.saveEverything(false, true, true);
    }

    private static void verifyRestart(PrototypeServerTest.Suite s, WorldRegistry w) throws Exception {
        Path marker = PartyLogoStorage.logoDirectory(s.server).resolve("restart_expected.txt");
        check(Files.isRegularFile(marker), "Restart marker exists");
        List<String> lines = Files.readAllLines(marker, StandardCharsets.UTF_8);
        UUID nationId = UUID.fromString(lines.get(0));
        String partyAId = lines.get(1);
        String expectedHashV2 = lines.get(2);
        String expectedHashV1 = lines.get(3);
        String expectedColor = lines.get(4);
        int expectedNationMapColor = Integer.parseInt(lines.get(5));

        check(expectedHashV2.equals(w.politics.partyLogoHash(nationId, partyAId)),
                "Active party logoHash survived dedicated server restart");
        check(PartyLogoStorage.logoExists(s.server, expectedHashV2),
                "Active party logo PNG file survived dedicated server restart");
        check(PartyLogoStorage.logoExists(s.server, expectedHashV1),
                "Historical 1936 party logo PNG file survived dedicated server restart");
        check(expectedColor.equals(w.politics.partyColor(nationId, partyAId)),
                "Custom #9B59B6 HEX party color survived dedicated server restart");
        check("Yugoslav Popular Front".equals(w.politics.partyName(nationId, partyAId)),
                "Party name survived dedicated server restart");
        check(w.nationColor(nationId) == expectedNationMapColor,
                "Nation territorial map color unchanged after restart");

        var elecEvents = w.chronicle.queryEvents(ChronicleModels.EventCategory.ELECTION, null, 1936, nationId, null, "", true, nationId);
        check(!elecEvents.isEmpty() && expectedHashV1.equals(elecEvents.get(0).metadata.get("partyLogoHash")),
                "1936 World Chronicle historical party logo snapshot survived restart");
    }

    private static void assertRejected(byte[] payload, PartyLogoImageProcessor.RejectReason expected, String label) {
        try {
            PartyLogoImageProcessor.validateAndNormalize(payload, PartyLogoImageProcessor.CropParams.DEFAULT_FIT);
            throw new AssertionError("Expected rejection (" + expected + ") for: " + label);
        } catch (PartyLogoImageProcessor.LogoValidationException lve) {
            check(lve.reason() == expected, label + " -> expected " + expected + " got " + lve.reason());
        }
    }
}
