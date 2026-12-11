package dev.zeorez.hntests;

import dev.zeorez.historicalnations.client.MilitaryScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import java.io.File;
import java.util.UUID;

/**
 * Visual capture of Military Command in English and Turkish at GUI scale 2 and 3, using page data shaped
 * exactly like MilitaryNetwork.page(). Run with -PhnTestClient=HnNetA -PhnMilitaryVisualTest.
 * The development client has no Recruits jar, so vanilla entity names stand in for military class names.
 */
@Mod.EventBusSubscriber(modid = "hn_integration_tests", value = Dist.CLIENT)
public final class MilitaryVisualClientTest {
    private static final File DIR = new File("D:/historicalnationscore/build/military-visual");
    private static final String[] LANGS = {"en_us", "tr_tr"};
    private static final String[] TABS = {"OVERVIEW", "RECRUITMENT", "ARMY", "LAWS"};
    private static final int[] SCALES = {2, 3};
    private static int step = -1, wait;

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (!Boolean.getBoolean("hn.test.militaryVisual") || event.phase != TickEvent.Phase.END) return;
        var mc = Minecraft.getInstance();
        if (step < 0) {
            if (!(mc.screen instanceof TitleScreen) || mc.getOverlay() != null) return;
            DIR.mkdirs();
            step = 0; wait = 20;
            return;
        }
        if (mc.getOverlay() != null) return;          // resource reload in progress
        if (wait-- > 0) return;
        int total = LANGS.length * SCALES.length * TABS.length;
        if (step >= total) { com.mojang.logging.LogUtils.getLogger().info("HN MILITARY VISUAL DONE {}", DIR); mc.stop(); return; }
        int lang = step / (SCALES.length * TABS.length), scale = (step / TABS.length) % SCALES.length, tab = step % TABS.length;
        if (!mc.getLanguageManager().getSelected().equals(LANGS[lang])) {
            mc.getLanguageManager().setSelected(LANGS[lang]);
            mc.options.languageCode = LANGS[lang];
            mc.reloadResourcePacks();
            wait = 20;
            return;
        }
        if (mc.options.guiScale().get() != SCALES[scale]) {
            mc.options.guiScale().set(SCALES[scale]);
            mc.resizeDisplay();
            wait = 5;
            return;
        }
        String name = LANGS[lang] + "_scale" + SCALES[scale] + "_" + TABS[tab].toLowerCase() + ".png";
        if (!(mc.screen instanceof MilitaryScreen) || !name.equals(lastShown)) {
            MilitaryScreen.receive(page(TABS[tab]), tab == 1 ? Component.translatable("hn.military.done.recruited", "Ayşe", Component.translatable("entity.minecraft.skeleton"))
                    : tab == 3 ? Component.translatable("hn.military.error.insufficient_manpower") : Component.empty(), tab != 3, true);
            lastShown = name;
            wait = 6;
            return;
        }
        Screenshot.grab(DIR, name, mc.getMainRenderTarget(), m -> {});
        com.mojang.logging.LogUtils.getLogger().info("HN MILITARY VISUAL {}", name);
        step++;
        wait = 2;
    }
    private static String lastShown = "";

    static CompoundTag page(String tab) {
        var out = new CompoundTag();
        out.putString("tab", tab);
        out.putBoolean("available", true);
        out.putBoolean("originalIcons", true);
        out.putUUID("nation", new UUID(1, 2));
        out.putString("nationName", "Türkiye Cumhuriyeti");
        out.putBoolean("command", true);
        out.putBoolean("high", true);
        out.putBoolean("parliament", true);
        var s = new CompoundTag();
        s.putString("law", "LIMITED_CONSCRIPTION"); s.putInt("percent", 10); s.putInt("humans", 3); s.putInt("npcs", 148);
        s.putInt("adults", 120); s.putInt("children", 28); s.putInt("civilians", 61); s.putInt("employed", 47); s.putInt("soldiers", 9);
        s.putInt("eligible", 61); s.putInt("quota", 12); s.putInt("reserved", 0); s.putInt("remaining", 3); s.putInt("manpower", 3); s.putInt("casualties", 2);
        out.put("stats", s);
        out.putString("pendingLaw", "EXTENSIVE_CONSCRIPTION"); out.putString("pendingStatus", "VOTING"); out.putInt("pendingBill", 14);
        switch (tab) {
            case "RECRUITMENT" -> {
                var classes = new ListTag();
                String[][] cls = {{"recruits:recruit", "entity.minecraft.pillager"}, {"recruits:bowman", "entity.minecraft.skeleton"}, {"recruits:recruit_shieldman", "entity.minecraft.vindicator"}};
                for (var c : cls) { var t = new CompoundTag(); t.putString("key", c[0]); t.putString("name", c[1]); t.putInt("cost", 6); t.putString("currency", "minecraft:emerald"); classes.add(t); }
                out.put("classes", classes); out.putBoolean("treasury", false); out.putInt("wallet", 42);
                var rows = new ListTag();
                String[][] people = {{"Ayşe Yılmaz", "Ankara", "civilian", ""}, {"Mehmet Öztürk", "Ankara", "civilian", ""}, {"Gülşen Çelik", "İzmir", "dismissed_worker", ""},
                        {"İbrahim Şahin", "İzmir", "workers:farmer", "employed"}, {"Zeynep Doğan", "Bursa", "child", "not_adult"}, {"Ömer Kılıç", "Bursa", "civilian", "not_loaded"}};
                UUID focus = null;
                for (int i = 0; i < people.length; i++) {
                    var t = new CompoundTag(); var id = new UUID(7, i);
                    if (i == 0) focus = id;
                    t.putUUID("id", id); t.putString("name", people[i][0]); t.putString("town", people[i][1]); t.putString("job", people[i][2]); t.putString("reason", people[i][3]);
                    rows.add(t);
                }
                out.put("rows", rows); out.putInt("page", 0); out.putInt("pages", 9); out.putInt("total", 58); out.putUUID("focus", focus);
            }
            case "ARMY" -> {
                var rows = new ListTag();
                String[][] sold = {{"Ahmet Aydın", "entity.minecraft.skeleton", "HnNetA", "active", "Ankara"}, {"Hasan Koç", "entity.minecraft.pillager", "HnNetA", "active", "Ankara"},
                        {"Fatma Arslan", "entity.minecraft.vindicator", "Komutan_Ece", "active", "İzmir"}, {"Selim Er", "entity.minecraft.horse", "", "no_commander", "Bursa"},
                        {"Cemal Güneş", "entity.minecraft.piglin", "HnNetA", "unloaded", "Konya"}};
                for (int i = 0; i < sold.length; i++) {
                    var t = new CompoundTag(); t.putUUID("id", new UUID(9, i)); t.putString("name", sold[i][0]); t.putString("class", sold[i][1]);
                    t.putString("commander", sold[i][2]); t.putBoolean("mine", "HnNetA".equals(sold[i][2])); t.putString("status", sold[i][3]); t.putString("home", sold[i][4]);
                    rows.add(t);
                }
                out.put("rows", rows); out.putInt("page", 0); out.putInt("pages", 2); out.putInt("total", 9);
                out.put("groups", new ListTag()); out.putBoolean("demobilization", true); out.put("commanders", new ListTag());
            }
            case "LAWS" -> {
                var laws = new ListTag();
                String[] ids = {"DISARMED_NATION", "VOLUNTEER_ONLY", "LIMITED_CONSCRIPTION", "EXTENSIVE_CONSCRIPTION", "SERVICE_BY_REQUIREMENT", "ALL_ADULTS_SERVE", "SCRAPING_THE_BARREL"};
                int[] pct = {0, 5, 10, 25, 40, 50, 100};
                String[] st = {"AVAILABLE", "AVAILABLE", "CURRENT", "VOTING", "AVAILABLE", "LOCKED", "LOCKED"};
                for (int i = 0; i < ids.length; i++) {
                    var t = new CompoundTag(); t.putString("id", ids[i]); t.putInt("percent", pct[i]); t.putInt("quota", 120 * pct[i] / 100);
                    t.putString("state", st[i]); t.putBoolean("needsWar", i >= 5); laws.add(t);
                }
                out.put("laws", laws);
            }
            default -> {}
        }
        return out;
    }
}
