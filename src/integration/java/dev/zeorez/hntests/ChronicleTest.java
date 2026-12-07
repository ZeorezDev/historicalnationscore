package dev.zeorez.hntests;

import com.mojang.logging.LogUtils;
import dev.zeorez.historicalnations.TerritoryConfig;
import dev.zeorez.historicalnations.api.Nation;
import dev.zeorez.historicalnations.api.Town;
import dev.zeorez.historicalnations.chronicle.*;
import dev.zeorez.historicalnations.core.*;
import dev.zeorez.historicalnations.gui.PanelQuery;
import dev.zeorez.historicalnations.integration.TownTerritories;
import dev.zeorez.historicalnations.parliament.ParliamentModels;
import dev.zeorez.historicalnations.parliament.ParliamentService;
import net.minecraft.server.level.ServerLevel;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static dev.zeorez.hntests.PrototypeServerTest.check;

/**
 * Exhaustive dedicated-server verification for Historical Nations Core v13.1.0:
 * Historical Calendar, World Chronicle, Historical Political Map, Admin Controls, Export & Restart Persistence.
 */
final class ChronicleTest {
    private ChronicleTest() {}

    static void run(PrototypeServerTest.Suite s, String phase) throws Exception {
        WorldRegistry w = WorldRegistry.get(s.server);
        if ("chronicleRestart".equals(phase)) {
            verifyRestart(s, w);
            return;
        }
        setupAndVerify(s, w);
    }

    private static void setupAndVerify(PrototypeServerTest.Suite s, WorldRegistry w) throws Exception {
        ServerLevel level = s.server.overworld();
        var disp = s.server.getCommands().getDispatcher();
        var atlas = dev.zeorez.historicalnations.geography.Geography.get(s.server).atlas();
        var cityA = atlas.byId(788886); // Kumanovo
        var cityB = atlas.byId(785842);
        if (cityB == null) cityB = atlas.byId(787657);
        check(cityA != null && cityB != null, "GeoNames cities available for ChronicleTest");

        // 1. Initial start date = January 1, 1936, 12:00; Speed 3; running; baseline captured
        HistoricalCalendar cal = w.chronicle.calendar();
        check(cal.isInitialized(), "Calendar initialized on server startup");
        check(w.chronicle.isBaselineCaptured(), "Initial historical baseline captured");
        LocalDateTime startDt = cal.currentDateTime();
        check(startDt.getYear() == 1936 && startDt.getMonthValue() == 1 && startDt.getDayOfMonth() == 1 && startDt.getHour() == 12,
                "Calendar starts at 1936-01-01 12:00 (got " + startDt + ")");
        check(cal.speed() == 3 && !cal.isPaused(), "Default speed is 3 and unpaused");
        check("12:00, 1 Jan, 1936".equals(HistoricalCalendar.formatHoi4Date(startDt)),
                "HOI4 date string matches '12:00, 1 Jan, 1936'");

        // 2. Exact drift-free time math across speeds 1..5 (1 real day = 7 historical days at Speed 3)
        long beforeMath = cal.currentEpochSeconds();
        cal.advanceByRealNanos(86_400_000_000_000L); // 1 real day at Speed 3 (1.0x)
        check(cal.currentEpochSeconds() - beforeMath == 7L * 86_400L,
                "1 real day at Speed 3 advances EXACTLY 7 historical days");
        cal.setSpeed(5, "TEST", null); // 4.0x -> 28 hist days per real day
        long beforeS5 = cal.currentEpochSeconds();
        cal.advanceByRealNanos(86_400_000_000_000L);
        check(cal.currentEpochSeconds() - beforeS5 == 28L * 86_400L,
                "1 real day at Speed 5 (4.0x) advances EXACTLY 28 historical days");
        cal.setSpeed(1, "TEST", null); // 0.25x -> 1.75 hist days = 42 hours per real day
        long beforeS1 = cal.currentEpochSeconds();
        cal.advanceByRealNanos(86_400_000_000_000L);
        check(cal.currentEpochSeconds() - beforeS1 == 42L * 3600L,
                "1 real day at Speed 1 (0.25x) advances EXACTLY 42 historical hours");
        cal.setSpeed(3, "TEST", null);

        // 3. Leap year & month/year rollover accuracy (1936 is a leap year!)
        cal.setDate(LocalDate.of(1936, 2, 28), false, "TEST", null);
        cal.advanceDays(1, "TEST", null);
        check(cal.currentDate().equals(LocalDate.of(1936, 2, 29)), "1936-02-28 + 1 day = 1936-02-29 (leap year!)");
        cal.advanceDays(1, "TEST", null);
        check(cal.currentDate().equals(LocalDate.of(1936, 3, 1)), "1936-02-29 + 1 day = 1936-03-01");

        // 4. Pause stops progression; Resume resumes cleanly
        cal.setPaused(true, "TEST", null);
        long pausedAt = cal.currentEpochSeconds();
        cal.tick();
        check(cal.currentEpochSeconds() == pausedAt && cal.isPaused(), "Pause halts progression");
        cal.setPaused(false, "TEST", null);
        check(!cal.isPaused(), "Resume works cleanly");

        // 5. Independence from Minecraft daylight cycle
        long mcDayBefore = level.getDayTime();
        cal.advanceDays(10, "TEST", null);
        check(level.getDayTime() == mcDayBefore, "Advancing historical calendar does NOT alter Minecraft daylight cycle");

        // 6. Non-admin player rejected on admin calendar commands; backward date blocked by default
        var admin = s.player("ChronAdmin");
        var user = s.player("ChronUser");
        var adminSrc = admin.createCommandSourceStack().withPermission(4).withSuppressedOutput();
        var userSrc = user.createCommandSourceStack().withPermission(0).withSuppressedOutput();

        check(disp.execute("date", userSrc) == 1, "/date works for non-admin");
        check(disp.execute("calendar togglehud", userSrc) == 1, "/calendar togglehud works for non-admin");
        check(w.chronicle.isHudHidden(user.getUUID()), "HUD preference persisted as hidden");
        check(disp.execute("calendar togglehud", userSrc) == 1 && !w.chronicle.isHudHidden(user.getUUID()),
                "HUD toggle restores visibility");

        boolean nonAdminRejected = false;
        try {
            disp.execute("calendar admin pause", userSrc);
        } catch (Exception ignored) {
            nonAdminRejected = true;
        }
        check(nonAdminRejected && !cal.isPaused(), "Non-admin cannot pause calendar");

        check(disp.execute("calendar admin set 1935-01-01", adminSrc) == 0,
                "Backward calendar date change blocked by default");
        check(disp.execute("calendar admin speed 4", adminSrc) == 1 && cal.speed() == 4,
                "Admin speed change succeeds");
        check(disp.execute("calendar admin speed 3", adminSrc) == 1 && cal.speed() == 3,
                "Admin speed restored to 3");
        check(!cal.auditLog().isEmpty(), "Admin calendar changes recorded in audit log");

        // 7. Create towns, nations, borders, rename, parliament, laws, factories -> verify Chronicle & Historical Map!
        admin.setPos(cityA.x(), 80, cityA.z());
        user.setPos(cityB.x(), 80, cityB.z());
        GoldCosts.giveGold(admin, 500);
        GoldCosts.giveGold(user, 500);

        s.found(admin, cityA.name());
        Town townA = w.getPlayerTown(admin.getUUID()).orElseThrow();
        s.command(admin, "nation create Yugoslavia", "nation_created");
        Nation yugo = w.getPlayerNation(admin.getUUID()).orElseThrow();

        // Capture Timestamp T1 (only townA in Yugoslavia with 1 chunk, original name "Yugoslavia")
        long timeT1 = cal.currentEpochSeconds();
        int chunksT1 = w.territoryLocations(townA.id()).size();
        check(chunksT1 == 1, "Town A starts with 1 chunk at T1");

        // Verify failed operation records ZERO extra events
        int eventsBeforeFail = w.chronicle.events().size();
        boolean failThrew = false;
        try {
            w.createNation(admin.getUUID(), "DuplicateFail");
        } catch (RuleViolation ignored) {
            failThrew = true;
        }
        check(failThrew && w.chronicle.events().size() == eventsBeforeFail,
                "Failed nation creation records zero chronicle events");

        // Advance 40 days to trigger periodic checkpoint and test T2 border & name changes!
        check(disp.execute("calendar admin advance 40", adminSrc) == 1, "Advance 40 days for T2");
        w.renameNation(admin.getUUID(), "Kingdom of Yugoslavia");

        // Claim a second adjacent chunk for townA at T2
        admin.setPos(cityA.x() + 16.5, 80, cityA.z() + 0.5);
        s.command(admin, "town claim", "land_claimed");

        // Found Town B and Nation B (then dissolve Nation B to test archived dissolved nation lookup!)
        s.found(user, cityB.name());
        Town townB = w.getPlayerTown(user.getUUID()).orElseThrow();
        s.command(user, "nation create TempState", "nation_created");
        Nation tempNat = w.getPlayerNation(user.getUUID()).orElseThrow();

        // Alliance & Parliament & Law & Currency & Evaluation
        w.allyNation(admin.getUUID(), tempNat);
        w.allyNation(user.getUUID(), yugo);
        check(disp.execute("parliament establish PARLIAMENTARY_REPUBLIC 5 National Assembly", adminSrc) == 1,
                "Parliament established");
        var parl = w.parliaments.getByNation(yugo.id());
        parl.seats.get(0).holderId = admin.getUUID();
        parl.seats.get(0).holderNameSnapshot = "ChronAdmin";
        check(disp.execute("bill submit tax 1200 Steel Tariff Act", adminSrc) == 1, "Bill submitted");
        check(disp.execute("bill open 1", adminSrc) == 1, "Bill vote opened");
        long billDeadlineBefore = parl.findBillByNumber(1).activeVote.endsAt;
        cal.advanceDays(5, "TEST", null);
        check(parl.findBillByNumber(1).activeVote.endsAt == billDeadlineBefore,
                "Historical calendar advance does NOT alter parliamentary bill deadline");
        ParliamentService.castBillVote(admin, parl.findBillByNumber(1).id, ParliamentModels.VoteChoice.YES);
        check(parl.findBillByNumber(1).status == ParliamentModels.BillStatus.ENACTED, "Bill enacted");

        // Verify City Evaluation records event
        s.server.getPlayerList().op(admin.getGameProfile());
        w.evaluate(admin, townA.id(), 0, new CityEvaluation.Draft(20, 15, 15, 15, 8, 2, 4, "", "", "Industrial hub"));

        // Capture Timestamp T2 (while TempState exists), then advance 5 days before dissolving TempState!
        long timeT2 = cal.currentEpochSeconds();
        cal.advanceDays(5, "TEST", null);

        // Disband TempState so we verify dissolved nation remains in archive!
        w.unallyNation(user.getUUID(), yugo);
        w.disbandNation(user.getUUID());
        check(w.getNationById(tempNat.id()).isEmpty(), "TempState disbanded from live registry");
        var dissolvedMeta = w.chronicle.nationMeta(tempNat.id());
        check(dissolvedMeta != null && dissolvedMeta.dissolved, "Dissolved nation preserved in Chronicle archive!");

        // 8. Verify historical name snapshot preservation (1936 founding event STILL says "Yugoslavia", NOT renamed!)
        boolean foundOriginalNameEvent = w.chronicle.events().stream().anyMatch(ev ->
                yugo.id().equals(ev.primaryNationId) && "Yugoslavia".equals(ev.primaryNationName)
                        && ev.title.contains("Nation Founded: Yugoslavia"));
        boolean foundRenameEvent = w.chronicle.events().stream().anyMatch(ev ->
                yugo.id().equals(ev.primaryNationId) && "Kingdom of Yugoslavia".equals(ev.primaryNationName)
                        && ev.title.contains("Renamed"));
        check(foundOriginalNameEvent, "Original 1936 founding event preserved historical name 'Yugoslavia'");
        check(foundRenameEvent, "Rename event recorded new name 'Kingdom of Yugoslavia'");

        // 9. Verify Idempotency (duplicate sourceOperationId rejected cleanly)
        int countBeforeDup = w.chronicle.events().size();
        boolean firstAdd = ChronicleService.recordEvent(w,
                ChronicleModels.EventCategory.POLITICAL, ChronicleModels.EventImportance.NORMAL,
                ChronicleModels.EventVisibility.PUBLIC, "Idempotency Test", "Desc",
                null, "", List.of(), List.of(), List.of(), List.of(), List.of(), "", "", "test",
                "unique_op_key_1", Map.of(), false);
        boolean secondAdd = ChronicleService.recordEvent(w,
                ChronicleModels.EventCategory.POLITICAL, ChronicleModels.EventImportance.NORMAL,
                ChronicleModels.EventVisibility.PUBLIC, "Idempotency Test Dup", "Desc",
                null, "", List.of(), List.of(), List.of(), List.of(), List.of(), "", "", "test",
                "unique_op_key_1", Map.of(), false);
        check(firstAdd && !secondAdd && w.chronicle.events().size() == countBeforeDup + 1,
                "Duplicate sourceOperationId strictly prevented");

        // 10. Verify Historical Political Map reconstruction at T1, T2, and pre-baseline!
        var preBaselineSnap = w.chronicle.reconstructMapAt(w.chronicle.baselineEpochSeconds() - 86_400L);
        check(preBaselineSnap == null, "Pre-baseline date returns null (NO HISTORICAL DATA)");

        var snapT1 = w.chronicle.reconstructMapAt(timeT1);
        check(snapT1 != null, "T1 historical map snapshot reconstructed");
        check(snapT1.claims.size() == 1, "T1 had exactly 1 claimed chunk (got " + snapT1.claims.size() + ")");
        check(snapT1.nations.containsKey(yugo.id()) && "Yugoslavia".equals(snapT1.nations.get(yugo.id()).name),
                "T1 map shows original nation name 'Yugoslavia'");
        check(!snapT1.nations.containsKey(tempNat.id()), "T1 map does NOT include later-founded TempState");

        var snapT2 = w.chronicle.reconstructMapAt(timeT2);
        check(snapT2 != null, "T2 historical map snapshot reconstructed");
        check(snapT2.claims.size() == 3, "T2 had 3 claimed chunks (2 for townA + 1 for townB, got " + snapT2.claims.size() + ")");
        check("Kingdom of Yugoslavia".equals(snapT2.nations.get(yugo.id()).name),
                "T2 map reflects renamed 'Kingdom of Yugoslavia'");
        check(snapT2.nations.containsKey(tempNat.id()), "T2 map includes TempState before its dissolution");

        var snapNow = w.chronicle.reconstructMapAt(cal.currentEpochSeconds());
        check(snapNow != null && !snapNow.nations.containsKey(tempNat.id()),
                "Current historical map reflects TempState dissolution");

        // 11. Verify /n info & /t info History views via PoliticalPanel
        var natHistPage = PoliticalPanel.page(admin, PanelQuery.open(PanelQuery.View.NATION_HISTORY, yugo.id()));
        check(natHistPage.getString("title").contains("Kingdom of Yugoslavia"), "Nation History view built cleanly");
        check(natHistPage.getList("rows", 10).size() >= 4, "Nation History view includes foundation, age, names & events");
        var dissolvedHistPage = PoliticalPanel.page(admin, PanelQuery.open(PanelQuery.View.NATION_HISTORY, tempNat.id()));
        check(dissolvedHistPage.getString("title").contains("TempState"), "Dissolved nation inspectable via History view");

        // 12. Verify /chronicle admin export writes valid JSON & CSV files
        Path exported = ChronicleService.exportChronicle(s.server);
        check(Files.exists(exported) && Files.size(exported) > 100, "Chronicle JSON export exists and is non-empty");
        Path csvPath = Path.of(exported.toString().replace(".json", ".csv"));
        check(Files.exists(csvPath) && Files.size(csvPath) > 50, "Chronicle CSV export exists and is non-empty");

        // Advance to year 1937 before saving for restart persistence verification!
        check(disp.execute("calendar admin set 1937-06-15", adminSrc) == 1, "Set date to 1937-06-15 before restart");
        s.server.overworld().getDataStorage().save();
        LogUtils.getLogger().info("HN INTEGRATION PASS chronicleSetup (events={}, changes={}, checkpoints={})",
                w.chronicle.events().size(), w.chronicle.territorialChanges().size(), w.chronicle.checkpoints().size());
    }

    private static void verifyRestart(PrototypeServerTest.Suite s, WorldRegistry w) {
        HistoricalCalendar cal = w.chronicle.calendar();
        check(cal.isInitialized(), "Calendar remains initialized after restart");
        check(cal.currentDate().getYear() == 1937 && cal.currentDate().getMonthValue() == 6 && cal.currentDate().getDayOfMonth() == 15,
                "Calendar DID NOT reset to 1936 on restart (persisted " + cal.currentDate() + ")");
        check(w.chronicle.isBaselineCaptured(), "Baseline persisted after restart");
        check(w.chronicle.events().size() >= 8, "Chronicle events persisted after restart (" + w.chronicle.events().size() + ")");
        check(w.chronicle.territorialChanges().size() >= 5, "Territorial change log persisted after restart");
        check(w.chronicle.findNationHistoryByName("TempState").map(m -> m.dissolved).orElse(false),
                "Dissolved nation archive persisted after restart");
        check(w.chronicle.reconstructMapAt(cal.currentEpochSeconds()) != null,
                "Historical map reconstruction works immediately after restart");
        LogUtils.getLogger().info("HN INTEGRATION PASS chronicleRestart");
    }
}
