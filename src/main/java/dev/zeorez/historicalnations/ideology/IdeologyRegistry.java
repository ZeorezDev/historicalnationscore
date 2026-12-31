package dev.zeorez.historicalnations.ideology;

import com.google.gson.*;
import com.mojang.logging.LogUtils;
import dev.zeorez.historicalnations.core.Politics;
import dev.zeorez.historicalnations.core.PoliticsConfig;
import dev.zeorez.historicalnations.ideology.IdeologyModels.*;
import dev.zeorez.historicalnations.party.PartyColorUtil;
import net.minecraft.server.MinecraftServer;
import org.slf4j.Logger;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/**
 * Data-driven, validated registry for all Historical Nations Core ideologies (9 core + optional admin-defined JSON ideologies).
 *
 * Loading priority:
 * 1. Built-in JSON definitions from {@code /data/historical_nations/ideologies/<id>.json} (with embedded code defaults fallback).
 * 2. Server administrator JSON overrides & custom ideologies from {@code config/historical_nations/ideologies/*.json}
 *    and {@code <world>/serverconfig/historical_nations/ideologies/*.json}.
 * 3. Live admin runtime overrides persisted in {@link Politics} NBT (enable/disable, modifier adjustments, compatibility).
 *
 * All definitions are validated strictly before replacing active state. Malformed files report clear errors and
 * never corrupt existing valid ideologies.
 */
public final class IdeologyRegistry {
    private static final Logger LOG = LogUtils.getLogger();
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final List<String> CORE_IDS = List.of(
            "LIBERALISM", "CONSERVATISM", "SOCIAL_DEMOCRACY", "SOCIALISM",
            "COMMUNISM", "FASCISM", "MONARCHISM", "NATIONALISM", "AGRARIANISM", "NON_ALIGNED"
    );

    public record ReloadReport(boolean ok, int loadedCount, int customCount, List<String> errors) {}

    private static volatile Map<String, IdeologyDefinition> DEFINITIONS = buildBuiltInDefaults();
    private static volatile List<String> LAST_LOAD_ERRORS = List.of();
    private static volatile long REGISTRY_REVISION = 1L;

    private IdeologyRegistry() {}

    public static long revision() {
        return REGISTRY_REVISION;
    }

    public static List<String> lastLoadErrors() {
        return LAST_LOAD_ERRORS;
    }

    public static IdeologyDefinition get(String id) {
        if (id == null || id.isBlank()) return DEFINITIONS.get("NON_ALIGNED");
        IdeologyDefinition def = DEFINITIONS.get(id.trim().toUpperCase(Locale.ROOT));
        return def != null ? def : DEFINITIONS.get("NON_ALIGNED");
    }

    public static IdeologyDefinition getExact(String id) {
        if (id == null || id.isBlank()) return null;
        return DEFINITIONS.get(id.trim().toUpperCase(Locale.ROOT));
    }

    public static IdeologyDefinition get(Politics.Ideology ideology) {
        return get(ideology == null ? "NON_ALIGNED" : ideology.name());
    }

    public static boolean exists(String id) {
        return id != null && !id.isBlank() && DEFINITIONS.containsKey(id.trim().toUpperCase(Locale.ROOT));
    }

    public static List<IdeologyDefinition> all() {
        return DEFINITIONS.values().stream()
                .sorted(Comparator.comparingInt(IdeologyDefinition::sortOrder).thenComparing(IdeologyDefinition::id))
                .toList();
    }

    public static List<IdeologyDefinition> allEnabled() {
        return all().stream().filter(IdeologyDefinition::enabled).toList();
    }

    /** Reloads built-in + server JSON definitions safely and reports any validation errors without wiping valid entries. */
    public static synchronized ReloadReport reload(MinecraftServer server) {
        Map<String, IdeologyDefinition> next = buildBuiltInDefaults();
        List<String> errors = new ArrayList<>();
        int customCount = 0;

        // 1. Built-in classpath JSON files (data/historical_nations/ideologies/*.json)
        for (String id : CORE_IDS) {
            String path = "/data/historical_nations/ideologies/" + id.toLowerCase(Locale.ROOT) + ".json";
            try (InputStream in = IdeologyRegistry.class.getResourceAsStream(path)) {
                if (in != null) {
                    JsonObject obj = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
                    IdeologyDefinition parsed = parseAndValidate(obj, next.get(id), path);
                    next.put(parsed.id(), parsed);
                }
            } catch (Exception ex) {
                String msg = "Built-in ideology JSON error (" + path + "): " + ex.getMessage();
                errors.add(msg);
                LOG.warn(msg);
            }
        }

        // 2. External admin JSON directories on server disk
        List<Path> dirs = new ArrayList<>();
        if (server != null) {
            Path serverDir = server.getServerDirectory().toPath();
            dirs.add(serverDir.resolve("config").resolve("historical_nations").resolve("ideologies"));
            Path worldDir = server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT);
            dirs.add(worldDir.resolve("serverconfig").resolve("historical_nations").resolve("ideologies"));
        } else {
            dirs.add(Path.of("config", "historical_nations", "ideologies"));
        }

        for (Path dir : dirs) {
            if (!Files.isDirectory(dir)) continue;
            try (var stream = Files.list(dir)) {
                List<Path> files = stream.filter(p -> p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".json"))
                        .sorted().toList();
                for (Path file : files) {
                    try {
                        String raw = Files.readString(file, StandardCharsets.UTF_8);
                        JsonElement el = JsonParser.parseString(raw);
                        if (!el.isJsonObject()) throw new IllegalArgumentException("Root must be a JSON object.");
                        JsonObject obj = el.getAsJsonObject();
                        String rawId = obj.has("id") ? obj.get("id").getAsString().trim().toUpperCase(Locale.ROOT) : "";
                        IdeologyDefinition base = next.get(rawId);
                        IdeologyDefinition parsed = parseAndValidate(obj, base, file.getFileName().toString());
                        if (!next.containsKey(parsed.id())) customCount++;
                        next.put(parsed.id(), parsed);
                    } catch (Exception ex) {
                        String msg = "Invalid ideology config " + file.getFileName() + ": " + ex.getMessage();
                        errors.add(msg);
                        LOG.error(msg);
                    }
                }
            } catch (Exception ex) {
                errors.add("Could not scan ideology directory " + dir + ": " + ex.getMessage());
            }
        }

        DEFINITIONS = Collections.unmodifiableMap(next);
        LAST_LOAD_ERRORS = List.copyOf(errors);
        REGISTRY_REVISION++;
        NationalModifierEngine.invalidateAll();
        LOG.info("IdeologyRegistry loaded {} definitions ({} custom, {} errors).", next.size(), customCount, errors.size());
        return new ReloadReport(errors.isEmpty(), next.size(), customCount, List.copyOf(errors));
    }

    /** Writes default JSON templates into the server's editable config directory if requested by an administrator. */
    public static int exportDefaultTemplates(MinecraftServer server) throws Exception {
        Path dir = (server != null ? server.getServerDirectory().toPath() : Path.of("."))
                .resolve("config").resolve("historical_nations").resolve("ideologies");
        Files.createDirectories(dir);
        int written = 0;
        for (IdeologyDefinition def : all()) {
            Path target = dir.resolve(def.id().toLowerCase(Locale.ROOT) + ".json");
            if (!Files.exists(target)) {
                Files.writeString(target, GSON.toJson(toJson(def)), StandardCharsets.UTF_8);
                written++;
            }
        }
        return written;
    }

    /** Parses and strictly validates a single data-driven JSON ideology definition. */
    public static IdeologyDefinition parseAndValidate(JsonObject obj, IdeologyDefinition fallback, String sourceName) {
        String id = requireString(obj, "id", fallback != null ? fallback.id() : null);
        if (!id.matches("[A-Z0-9_]{2,32}")) {
            throw new IllegalArgumentException("Ideology id must match [A-Z0-9_]{2,32}: " + id);
        }
        boolean enabled = obj.has("enabled") ? obj.get("enabled").getAsBoolean() : (fallback == null || fallback.enabled());
        int sortOrder = obj.has("sortOrder") ? obj.get("sortOrder").getAsInt() : (fallback != null ? fallback.sortOrder() : 100);

        String rawColor = obj.has("colorHex") ? obj.get("colorHex").getAsString() : (fallback != null ? fallback.colorHex() : "#7D848A");
        String colorHex = PartyColorUtil.normalizeHex(rawColor);
        if (colorHex == null) throw new IllegalArgumentException("Invalid colorHex: " + rawColor);

        String rawAccent = obj.has("accentHex") ? obj.get("accentHex").getAsString() : (fallback != null ? fallback.accentHex() : "#C8A85A");
        String accentHex = PartyColorUtil.normalizeHex(rawAccent);
        if (accentHex == null) throw new IllegalArgumentException("Invalid accentHex: " + rawAccent);

        String lower = id.toLowerCase(Locale.ROOT);
        String iconId = obj.has("iconId") ? obj.get("iconId").getAsString().trim().toLowerCase(Locale.ROOT)
                : (fallback != null ? fallback.iconId() : lower);
        String neutralIconId = obj.has("neutralIconId") ? obj.get("neutralIconId").getAsString().trim().toLowerCase(Locale.ROOT)
                : (fallback != null ? fallback.neutralIconId() : lower);
        if (!iconId.matches("[a-z0-9_]{2,32}") || !neutralIconId.matches("[a-z0-9_]{2,32}")) {
            throw new IllegalArgumentException("Icon ids must match [a-z0-9_]{2,32}");
        }

        String titleKey = obj.has("titleKey") ? obj.get("titleKey").getAsString()
                : (fallback != null ? fallback.titleKey() : "hn.ideology." + lower + ".title");
        String descKey = obj.has("descKey") ? obj.get("descKey").getAsString()
                : (fallback != null ? fallback.descKey() : "hn.ideology." + lower + ".desc");

        List<String> chars = readStringList(obj, "characteristicsKeys", fallback != null ? fallback.characteristicsKeys() : List.of());
        List<String> advs = readStringList(obj, "advantagesKeys", fallback != null ? fallback.advantagesKeys() : List.of());
        List<String> disadvs = readStringList(obj, "disadvantagesKeys", fallback != null ? fallback.disadvantagesKeys() : List.of());

        Set<Politics.Government> compatGovs = EnumSet.noneOf(Politics.Government.class);
        if (obj.has("compatibleGovernments")) {
            JsonArray arr = obj.getAsJsonArray("compatibleGovernments");
            for (JsonElement el : arr) {
                compatGovs.add(Politics.Government.valueOf(el.getAsString().trim().toUpperCase(Locale.ROOT)));
            }
        } else if (fallback != null) {
            compatGovs.addAll(fallback.compatibleGovernments());
        }
        if (compatGovs.isEmpty()) {
            throw new IllegalArgumentException("Ideology " + id + " must specify at least one compatible government.");
        }

        Politics.Government defGov = obj.has("defaultGovernment")
                ? Politics.Government.valueOf(obj.get("defaultGovernment").getAsString().trim().toUpperCase(Locale.ROOT))
                : (fallback != null ? fallback.defaultGovernment() : compatGovs.iterator().next());
        if (!compatGovs.contains(defGov)) {
            throw new IllegalArgumentException("defaultGovernment " + defGov + " is not in compatibleGovernments for " + id);
        }

        EconomicModel econ = obj.has("defaultEconomicModel")
                ? EconomicModel.parse(obj.get("defaultEconomicModel").getAsString(), EconomicModel.MIXED_ECONOMY)
                : (fallback != null ? fallback.defaultEconomicModel() : EconomicModel.MIXED_ECONOMY);

        Map<Politics.Government, ElectionPolicyMode> elecPols = new EnumMap<>(Politics.Government.class);
        if (fallback != null) elecPols.putAll(fallback.defaultElectionPolicies());
        if (obj.has("defaultElectionPolicies")) {
            JsonObject ep = obj.getAsJsonObject("defaultElectionPolicies");
            for (var e : ep.entrySet()) {
                Politics.Government g = Politics.Government.valueOf(e.getKey().trim().toUpperCase(Locale.ROOT));
                ElectionPolicyMode m = ElectionPolicyMode.valueOf(e.getValue().getAsString().trim().toUpperCase(Locale.ROOT));
                elecPols.put(g, m);
            }
        }

        Map<PolicyDomain, String> defPolicies = new EnumMap<>(PolicyDomain.class);
        if (fallback != null) defPolicies.putAll(fallback.defaultPolicies());
        if (obj.has("defaultPolicies")) {
            JsonObject dp = obj.getAsJsonObject("defaultPolicies");
            for (var e : dp.entrySet()) {
                PolicyDomain dom = PolicyDomain.parse(e.getKey());
                if (dom == null) throw new IllegalArgumentException("Unknown policy domain: " + e.getKey());
                String optId = e.getValue().getAsString().trim().toUpperCase(Locale.ROOT);
                PolicyOption opt = NationalPolicyCatalog.byId(optId);
                if (opt == null || opt.domain() != dom) {
                    throw new IllegalArgumentException("Invalid default policy option " + optId + " for domain " + dom);
                }
                defPolicies.put(dom, opt.id());
            }
        }

        Map<ModifierType, Double> mods = new EnumMap<>(ModifierType.class);
        if (fallback != null) mods.putAll(fallback.modifiers());
        if (obj.has("modifiers")) {
            JsonObject mo = obj.getAsJsonObject("modifiers");
            for (var e : mo.entrySet()) {
                ModifierType mt = ModifierType.parse(e.getKey());
                if (mt == null) throw new IllegalArgumentException("Unknown modifier key in " + sourceName + ": " + e.getKey());
                double val = e.getValue().getAsDouble();
                if (!Double.isFinite(val)) throw new IllegalArgumentException("Non-finite modifier value for " + mt);
                if (val < mt.minBound || val > mt.maxBound) {
                    throw new IllegalArgumentException("Modifier " + mt.jsonKey + "=" + val + " out of safe bounds [" + mt.minBound + ", " + mt.maxBound + "]");
                }
                mods.put(mt, val);
            }
        }

        int reformDays = obj.has("baseReformDurationHistDays") ? obj.get("baseReformDurationHistDays").getAsInt()
                : (fallback != null ? fallback.baseReformDurationHistDays() : 14);
        int cooldownDays = obj.has("baseReformCooldownHistDays") ? obj.get("baseReformCooldownHistDays").getAsInt()
                : (fallback != null ? fallback.baseReformCooldownHistDays() : 30);
        int stabCost = obj.has("baseReformStabilityCost") ? obj.get("baseReformStabilityCost").getAsInt()
                : (fallback != null ? fallback.baseReformStabilityCost() : 10);
        if (reformDays < 0 || reformDays > 365 || cooldownDays < 0 || cooldownDays > 730 || stabCost < 0 || stabCost > 50) {
            throw new IllegalArgumentException("Reform duration/cooldown/stability cost out of range for " + id);
        }

        boolean reqParl = obj.has("requiresParliamentApproval") ? obj.get("requiresParliamentApproval").getAsBoolean()
                : (fallback != null && fallback.requiresParliamentApproval());
        boolean reqRef = obj.has("requiresReferendum") ? obj.get("requiresReferendum").getAsBoolean()
                : (fallback != null && fallback.requiresReferendum());
        boolean reqCong = obj.has("requiresPartyCongress") ? obj.get("requiresPartyCongress").getAsBoolean()
                : (fallback != null && fallback.requiresPartyCongress());
        boolean restrictOneParty = obj.has("restrictCompetitiveElectionsInOneParty")
                ? obj.get("restrictCompetitiveElectionsInOneParty").getAsBoolean()
                : (fallback != null && fallback.restrictCompetitiveElectionsInOneParty());
        int allianceDelta = obj.has("maxAllianceSlotDelta") ? obj.get("maxAllianceSlotDelta").getAsInt()
                : (fallback != null ? fallback.maxAllianceSlotDelta() : 0);
        allianceDelta = Math.max(-2, Math.min(3, allianceDelta));

        Set<String> hostile = new LinkedHashSet<>(readStringList(obj, "hostileIdeologyGroups",
                fallback != null ? List.copyOf(fallback.hostileIdeologyGroups()) : List.of()));
        String dipGroup = obj.has("diplomaticGroup") ? obj.get("diplomaticGroup").getAsString().trim().toUpperCase(Locale.ROOT)
                : (fallback != null ? fallback.diplomaticGroup() : "NEUTRAL");

        return new IdeologyDefinition(
                id, enabled, sortOrder, colorHex, accentHex, iconId, neutralIconId,
                titleKey, descKey, List.copyOf(chars), List.copyOf(advs), List.copyOf(disadvs),
                Collections.unmodifiableSet(compatGovs), defGov, econ,
                Collections.unmodifiableMap(elecPols), Collections.unmodifiableMap(defPolicies),
                Collections.unmodifiableMap(mods), reformDays, cooldownDays, stabCost,
                reqParl, reqRef, reqCong, restrictOneParty, allianceDelta,
                Collections.unmodifiableSet(hostile), dipGroup
        );
    }

    public static JsonObject toJson(IdeologyDefinition d) {
        JsonObject o = new JsonObject();
        o.addProperty("id", d.id());
        o.addProperty("enabled", d.enabled());
        o.addProperty("sortOrder", d.sortOrder());
        o.addProperty("colorHex", d.colorHex());
        o.addProperty("accentHex", d.accentHex());
        o.addProperty("iconId", d.iconId());
        o.addProperty("neutralIconId", d.neutralIconId());
        o.addProperty("titleKey", d.titleKey());
        o.addProperty("descKey", d.descKey());
        JsonArray govs = new JsonArray();
        d.compatibleGovernments().forEach(g -> govs.add(g.name()));
        o.add("compatibleGovernments", govs);
        o.addProperty("defaultGovernment", d.defaultGovernment().name());
        o.addProperty("defaultEconomicModel", d.defaultEconomicModel().name());
        JsonObject ep = new JsonObject();
        d.defaultElectionPolicies().forEach((g, m) -> ep.addProperty(g.name(), m.name()));
        o.add("defaultElectionPolicies", ep);
        JsonObject dp = new JsonObject();
        d.defaultPolicies().forEach((k, v) -> dp.addProperty(k.name(), v));
        o.add("defaultPolicies", dp);
        JsonObject mods = new JsonObject();
        d.modifiers().forEach((k, v) -> mods.addProperty(k.jsonKey, v));
        o.add("modifiers", mods);
        o.addProperty("baseReformDurationHistDays", d.baseReformDurationHistDays());
        o.addProperty("baseReformCooldownHistDays", d.baseReformCooldownHistDays());
        o.addProperty("baseReformStabilityCost", d.baseReformStabilityCost());
        o.addProperty("requiresParliamentApproval", d.requiresParliamentApproval());
        o.addProperty("requiresReferendum", d.requiresReferendum());
        o.addProperty("requiresPartyCongress", d.requiresPartyCongress());
        o.addProperty("restrictCompetitiveElectionsInOneParty", d.restrictCompetitiveElectionsInOneParty());
        o.addProperty("maxAllianceSlotDelta", d.maxAllianceSlotDelta());
        o.addProperty("diplomaticGroup", d.diplomaticGroup());
        JsonArray hg = new JsonArray();
        d.hostileIdeologyGroups().forEach(hg::add);
        o.add("hostileIdeologyGroups", hg);
        return o;
    }

    private static String requireString(JsonObject obj, String key, String fallback) {
        if (obj.has(key) && !obj.get(key).getAsString().isBlank()) return obj.get(key).getAsString().trim().toUpperCase(Locale.ROOT);
        if (fallback != null && !fallback.isBlank()) return fallback;
        throw new IllegalArgumentException("Missing required field: " + key);
    }

    private static List<String> readStringList(JsonObject obj, String key, List<String> fallback) {
        if (!obj.has(key)) return fallback;
        List<String> out = new ArrayList<>();
        for (JsonElement el : obj.getAsJsonArray(key)) out.add(el.getAsString().trim());
        return out;
    }

    /** Embedded balanced 1936–1950 default profiles matching the specification (moderate 5–15% trade-offs). */
    private static Map<String, IdeologyDefinition> buildBuiltInDefaults() {
        Map<String, IdeologyDefinition> map = new LinkedHashMap<>();

        // 1. LIBERALISM
        map.put("LIBERALISM", def(
                "LIBERALISM", 0, "#2E74B5", "#E5C579",
                EnumSet.of(Politics.Government.PRESIDENTIAL_REPUBLIC, Politics.Government.PARLIAMENTARY_REPUBLIC, Politics.Government.CONSTITUTIONAL_MONARCHY),
                Politics.Government.PRESIDENTIAL_REPUBLIC, EconomicModel.FREE_MARKET,
                Map.of(Politics.Government.PRESIDENTIAL_REPUBLIC, ElectionPolicyMode.MANDATORY,
                        Politics.Government.PARLIAMENTARY_REPUBLIC, ElectionPolicyMode.MANDATORY,
                        Politics.Government.CONSTITUTIONAL_MONARCHY, ElectionPolicyMode.MANDATORY),
                Map.of(PolicyDomain.ECONOMIC_OWNERSHIP, "FREE_MARKET", PolicyDomain.TRADE_POLICY, "FREE_TRADE",
                        PolicyDomain.INDUSTRIAL_POLICY, "PRIVATE_ENTERPRISE", PolicyDomain.POLITICAL_PARTY_RULES, "MULTIPARTY_FREE",
                        PolicyDomain.AGRICULTURAL_POLICY, "PRIVATE_AGRIBUSINESS_FOOD_TRADE"),
                mods(
                        ModifierType.TRADE_EFFICIENCY, 0.12,
                        ModifierType.PRIVATE_FACTORY_EFFICIENCY, 0.12,
                        ModifierType.IMMIGRATION_ATTRACTIVENESS, 0.08,
                        ModifierType.RESEARCH_TECHNOLOGY_DEVELOPMENT, 0.08,
                        ModifierType.POLITICAL_REFORM_DURATION, -0.10,
                        ModifierType.PUBLIC_FACTORY_EFFICIENCY, -0.08,
                        ModifierType.GOVERNMENT_EXPENDITURE, 0.06,
                        ModifierType.MILITARY_RECRUITMENT_CAPACITY, -0.05,
                        ModifierType.AGRICULTURAL_CROP_GROWTH, 0.05,
                        ModifierType.AGRICULTURAL_HARVEST_YIELD, 0.10,
                        ModifierType.LIVESTOCK_PRODUCTIVITY, 0.05,
                        ModifierType.NPC_FARMER_EFFICIENCY, 0.05
                ),
                12, 30, 8, true, false, false, false, 1, Set.of("FASCIST"), "DEMOCRATIC"
        ));

        // 2. CONSERVATISM
        map.put("CONSERVATISM", def(
                "CONSERVATISM", 1, "#1F4E79", "#D4B46A",
                EnumSet.of(Politics.Government.PRESIDENTIAL_REPUBLIC, Politics.Government.PARLIAMENTARY_REPUBLIC,
                        Politics.Government.CONSTITUTIONAL_MONARCHY, Politics.Government.ABSOLUTE_MONARCHY),
                Politics.Government.PARLIAMENTARY_REPUBLIC, EconomicModel.MIXED_ECONOMY,
                Map.of(Politics.Government.PRESIDENTIAL_REPUBLIC, ElectionPolicyMode.MANDATORY,
                        Politics.Government.PARLIAMENTARY_REPUBLIC, ElectionPolicyMode.MANDATORY,
                        Politics.Government.CONSTITUTIONAL_MONARCHY, ElectionPolicyMode.MANDATORY,
                        Politics.Government.ABSOLUTE_MONARCHY, ElectionPolicyMode.DISABLED),
                Map.of(PolicyDomain.ECONOMIC_OWNERSHIP, "MIXED_ECONOMY", PolicyDomain.TAXATION_POLICY, "BALANCED_TAXATION",
                        PolicyDomain.CONSTITUTIONAL_AMENDMENT, "SUPERMAJORITY_2_3", PolicyDomain.EMERGENCY_PROCEDURES, "CONSTITUTIONAL_SAFEGUARDS",
                        PolicyDomain.AGRICULTURAL_POLICY, "FAMILY_FARMS_SMALL_PRODUCERS"),
                mods(
                        ModifierType.NATIONAL_STABILITY, 10.0,
                        ModifierType.POLITICAL_LEGITIMACY, 8.0,
                        ModifierType.TAX_COLLECTION_EFFICIENCY, 0.10,
                        ModifierType.ADMINISTRATIVE_COSTS, -0.10,
                        ModifierType.POLITICAL_REFORM_DURATION, 0.25,
                        ModifierType.IMMIGRATION_ATTRACTIVENESS, -0.05,
                        ModifierType.RESEARCH_TECHNOLOGY_DEVELOPMENT, -0.05,
                        ModifierType.AGRICULTURAL_CROP_GROWTH, 0.10,
                        ModifierType.AGRICULTURAL_HARVEST_YIELD, 0.10,
                        ModifierType.LIVESTOCK_PRODUCTIVITY, 0.15,
                        ModifierType.NPC_FARMER_EFFICIENCY, 0.05
                ),
                18, 35, 10, true, false, false, false, 0, Set.of("COMMUNIST"), "DEMOCRATIC"
        ));

        // 3. SOCIAL DEMOCRACY
        map.put("SOCIAL_DEMOCRACY", def(
                "SOCIAL_DEMOCRACY", 2, "#C74350", "#F0D082",
                EnumSet.of(Politics.Government.PRESIDENTIAL_REPUBLIC, Politics.Government.PARLIAMENTARY_REPUBLIC, Politics.Government.CONSTITUTIONAL_MONARCHY),
                Politics.Government.PARLIAMENTARY_REPUBLIC, EconomicModel.MIXED_ECONOMY,
                Map.of(Politics.Government.PRESIDENTIAL_REPUBLIC, ElectionPolicyMode.MANDATORY,
                        Politics.Government.PARLIAMENTARY_REPUBLIC, ElectionPolicyMode.MANDATORY,
                        Politics.Government.CONSTITUTIONAL_MONARCHY, ElectionPolicyMode.MANDATORY),
                Map.of(PolicyDomain.ECONOMIC_OWNERSHIP, "MIXED_ECONOMY", PolicyDomain.PUBLIC_WELFARE, "COMPREHENSIVE_WELFARE",
                        PolicyDomain.TAXATION_POLICY, "PROGRESSIVE_TAXATION", PolicyDomain.POLITICAL_PARTY_RULES, "MULTIPARTY_FREE",
                        PolicyDomain.AGRICULTURAL_POLICY, "AGRICULTURAL_SUBSIDIES_RURAL_SERVICES"),
                mods(
                        ModifierType.CITIZEN_SATISFACTION, 0.12,
                        ModifierType.IMMIGRATION_ATTRACTIVENESS, 0.12,
                        ModifierType.AGRICULTURAL_PRODUCTIVITY, 0.06,
                        ModifierType.NATIONAL_STABILITY, 6.0,
                        ModifierType.GOVERNMENT_EXPENDITURE, 0.12,
                        ModifierType.ADMINISTRATIVE_COSTS, 0.08,
                        ModifierType.MILITARY_RECRUITMENT_CAPACITY, -0.05,
                        ModifierType.AGRICULTURAL_CROP_GROWTH, 0.10,
                        ModifierType.AGRICULTURAL_HARVEST_YIELD, 0.10,
                        ModifierType.LIVESTOCK_PRODUCTIVITY, 0.10,
                        ModifierType.NPC_FARMER_EFFICIENCY, 0.10
                ),
                14, 30, 8, true, false, false, false, 1, Set.of("FASCIST"), "DEMOCRATIC"
        ));

        // 4. SOCIALISM
        map.put("SOCIALISM", def(
                "SOCIALISM", 3, "#B83227", "#E6BE68",
                EnumSet.of(Politics.Government.PARLIAMENTARY_REPUBLIC, Politics.Government.PRESIDENTIAL_REPUBLIC,
                        Politics.Government.CONSTITUTIONAL_MONARCHY, Politics.Government.ONE_PARTY_STATE),
                Politics.Government.PARLIAMENTARY_REPUBLIC, EconomicModel.COOPERATIVE_PUBLIC,
                Map.of(Politics.Government.PARLIAMENTARY_REPUBLIC, ElectionPolicyMode.MANDATORY,
                        Politics.Government.PRESIDENTIAL_REPUBLIC, ElectionPolicyMode.MANDATORY,
                        Politics.Government.CONSTITUTIONAL_MONARCHY, ElectionPolicyMode.MANDATORY,
                        Politics.Government.ONE_PARTY_STATE, ElectionPolicyMode.OPTIONAL),
                Map.of(PolicyDomain.ECONOMIC_OWNERSHIP, "COOPERATIVE_PUBLIC", PolicyDomain.PUBLIC_WELFARE, "COMPREHENSIVE_WELFARE",
                        PolicyDomain.INDUSTRIAL_POLICY, "PUBLIC_WORKS_PRIORITY", PolicyDomain.TAXATION_POLICY, "PROGRESSIVE_TAXATION",
                        PolicyDomain.AGRICULTURAL_POLICY, "COOPERATIVE_PUBLIC_INVESTMENT"),
                mods(
                        ModifierType.PUBLIC_FACTORY_EFFICIENCY, 0.12,
                        ModifierType.CONSTRUCTION_EFFICIENCY, 0.08,
                        ModifierType.CITIZEN_SATISFACTION, 0.06,
                        ModifierType.INFRASTRUCTURE_MAINTENANCE, -0.06,
                        ModifierType.ADMINISTRATIVE_COSTS, 0.10,
                        ModifierType.PRIVATE_FACTORY_EFFICIENCY, -0.10,
                        ModifierType.TRADE_EFFICIENCY, -0.05,
                        ModifierType.AGRICULTURAL_CROP_GROWTH, 0.15,
                        ModifierType.AGRICULTURAL_HARVEST_YIELD, 0.15,
                        ModifierType.LIVESTOCK_PRODUCTIVITY, 0.15,
                        ModifierType.NPC_FARMER_EFFICIENCY, 0.15
                ),
                15, 30, 12, true, false, true, false, 0, Set.of("FASCIST"), "SOCIALIST"
        ));

        // 5. COMMUNISM
        map.put("COMMUNISM", def(
                "COMMUNISM", 4, "#991B1B", "#E8C76A",
                EnumSet.of(Politics.Government.ONE_PARTY_STATE, Politics.Government.PARLIAMENTARY_REPUBLIC),
                Politics.Government.ONE_PARTY_STATE, EconomicModel.STATE_PLANNED,
                Map.of(Politics.Government.ONE_PARTY_STATE, ElectionPolicyMode.OPTIONAL,
                        Politics.Government.PARLIAMENTARY_REPUBLIC, ElectionPolicyMode.MANDATORY),
                Map.of(PolicyDomain.ECONOMIC_OWNERSHIP, "STATE_PLANNED", PolicyDomain.INDUSTRIAL_POLICY, "FIVE_YEAR_PLAN",
                        PolicyDomain.ELECTORAL_SYSTEM, "PARTY_CONGRESS", PolicyDomain.POLITICAL_PARTY_RULES, "SINGLE_PARTY_ONLY",
                        PolicyDomain.AGRICULTURAL_POLICY, "COLLECTIVE_STATE_AGRICULTURE"),
                mods(
                        ModifierType.PUBLIC_FACTORY_EFFICIENCY, 0.15,
                        ModifierType.CONSTRUCTION_EFFICIENCY, 0.12,
                        ModifierType.INFRASTRUCTURE_MAINTENANCE, -0.10,
                        ModifierType.INDUSTRIAL_PRODUCTION_EFFICIENCY, 0.06,
                        ModifierType.ADMINISTRATIVE_COSTS, 0.14,
                        ModifierType.PRIVATE_FACTORY_EFFICIENCY, -0.15,
                        ModifierType.TRADE_EFFICIENCY, -0.10,
                        ModifierType.GOVERNMENT_EXPENDITURE, 0.08,
                        ModifierType.AGRICULTURAL_CROP_GROWTH, 0.25,
                        ModifierType.AGRICULTURAL_HARVEST_YIELD, 0.25,
                        ModifierType.LIVESTOCK_PRODUCTIVITY, 0.20,
                        ModifierType.NPC_FARMER_EFFICIENCY, 0.30
                ),
                20, 40, 16, false, false, true, false, 0, Set.of("FASCIST"), "COMMUNIST"
        ));

        // 6. FASCISM
        map.put("FASCISM", def(
                "FASCISM", 5, "#6E472B", "#C89F58",
                EnumSet.of(Politics.Government.ONE_PARTY_STATE, Politics.Government.MILITARY_GOVERNMENT),
                Politics.Government.ONE_PARTY_STATE, EconomicModel.NATIONAL_PROTECTIONIST,
                Map.of(Politics.Government.ONE_PARTY_STATE, ElectionPolicyMode.DISABLED,
                        Politics.Government.MILITARY_GOVERNMENT, ElectionPolicyMode.DISABLED),
                Map.of(PolicyDomain.ECONOMIC_OWNERSHIP, "NATIONAL_PROTECTIONIST", PolicyDomain.INDUSTRIAL_POLICY, "WAR_INDUSTRY_FOCUS",
                        PolicyDomain.EXECUTIVE_AUTHORITY, "CENTRALIZED_DECREE", PolicyDomain.POLITICAL_PARTY_RULES, "SINGLE_PARTY_ONLY",
                        PolicyDomain.AGRICULTURAL_POLICY, "CENTRALIZED_AGRICULTURAL_ADMIN"),
                mods(
                        ModifierType.MILITARY_RECRUITMENT_CAPACITY, 0.12,
                        ModifierType.INDUSTRIAL_PRODUCTION_EFFICIENCY, 0.08,
                        ModifierType.CONSTRUCTION_EFFICIENCY, 0.08,
                        ModifierType.MILITARY_MAINTENANCE_EXPENDITURE, 0.15,
                        ModifierType.DIPLOMATIC_FLEXIBILITY, -0.15,
                        ModifierType.NATIONAL_STABILITY, -8.0,
                        ModifierType.IMMIGRATION_ATTRACTIVENESS, -0.12,
                        ModifierType.TRADE_EFFICIENCY, -0.08,
                        ModifierType.AGRICULTURAL_CROP_GROWTH, 0.05,
                        ModifierType.AGRICULTURAL_HARVEST_YIELD, 0.05,
                        ModifierType.LIVESTOCK_PRODUCTIVITY, 0.05,
                        ModifierType.NPC_FARMER_EFFICIENCY, 0.10
                ),
                20, 45, 18, false, false, true, true, -1, Set.of("DEMOCRATIC", "COMMUNIST", "SOCIALIST"), "FASCIST"
        ));

        // 7. MONARCHISM
        map.put("MONARCHISM", def(
                "MONARCHISM", 6, "#8E6B23", "#F0D278",
                EnumSet.of(Politics.Government.CONSTITUTIONAL_MONARCHY, Politics.Government.ABSOLUTE_MONARCHY),
                Politics.Government.CONSTITUTIONAL_MONARCHY, EconomicModel.MIXED_ECONOMY,
                Map.of(Politics.Government.CONSTITUTIONAL_MONARCHY, ElectionPolicyMode.MANDATORY,
                        Politics.Government.ABSOLUTE_MONARCHY, ElectionPolicyMode.DISABLED),
                Map.of(PolicyDomain.EXECUTIVE_AUTHORITY, "ROYAL_PREROGATIVE", PolicyDomain.ROYAL_SUCCESSION, "HEREDITARY_DESIGNATED_HEIR",
                        PolicyDomain.ECONOMIC_OWNERSHIP, "MIXED_ECONOMY", PolicyDomain.AGRICULTURAL_POLICY, "AGRICULTURAL_ESTATES_RURAL_DEV"),
                mods(
                        ModifierType.POLITICAL_LEGITIMACY, 14.0,
                        ModifierType.NATIONAL_STABILITY, 8.0,
                        ModifierType.ADMINISTRATIVE_COSTS, -0.08,
                        ModifierType.DIPLOMATIC_FLEXIBILITY, 0.06,
                        ModifierType.POLITICAL_REFORM_DURATION, 0.20,
                        ModifierType.IMMIGRATION_ATTRACTIVENESS, -0.05,
                        ModifierType.AGRICULTURAL_CROP_GROWTH, 0.05,
                        ModifierType.AGRICULTURAL_HARVEST_YIELD, 0.10,
                        ModifierType.LIVESTOCK_PRODUCTIVITY, 0.10,
                        ModifierType.NPC_FARMER_EFFICIENCY, 0.05
                ),
                18, 35, 14, true, false, false, false, 1, Set.of("COMMUNIST"), "MONARCHIST"
        ));

        // 8. NATIONALISM
        map.put("NATIONALISM", def(
                "NATIONALISM", 7, "#3E6247", "#D9BC73",
                EnumSet.of(Politics.Government.PRESIDENTIAL_REPUBLIC, Politics.Government.PARLIAMENTARY_REPUBLIC,
                        Politics.Government.CONSTITUTIONAL_MONARCHY, Politics.Government.ONE_PARTY_STATE, Politics.Government.MILITARY_GOVERNMENT),
                Politics.Government.PRESIDENTIAL_REPUBLIC, EconomicModel.NATIONAL_PROTECTIONIST,
                Map.of(Politics.Government.PRESIDENTIAL_REPUBLIC, ElectionPolicyMode.MANDATORY,
                        Politics.Government.PARLIAMENTARY_REPUBLIC, ElectionPolicyMode.MANDATORY,
                        Politics.Government.CONSTITUTIONAL_MONARCHY, ElectionPolicyMode.MANDATORY,
                        Politics.Government.ONE_PARTY_STATE, ElectionPolicyMode.OPTIONAL,
                        Politics.Government.MILITARY_GOVERNMENT, ElectionPolicyMode.DISABLED),
                Map.of(PolicyDomain.ECONOMIC_OWNERSHIP, "NATIONAL_PROTECTIONIST", PolicyDomain.TRADE_POLICY, "PROTECTIONIST",
                        PolicyDomain.INDUSTRIAL_POLICY, "PUBLIC_WORKS_PRIORITY", PolicyDomain.AGRICULTURAL_POLICY, "DOMESTIC_FOOD_SELF_SUFFICIENCY"),
                mods(
                        ModifierType.INDUSTRIAL_PRODUCTION_EFFICIENCY, 0.08,
                        ModifierType.AGRICULTURAL_PRODUCTIVITY, 0.10,
                        ModifierType.MILITARY_RECRUITMENT_CAPACITY, 0.08,
                        ModifierType.CONSTRUCTION_EFFICIENCY, 0.06,
                        ModifierType.TRADE_EFFICIENCY, -0.12,
                        ModifierType.IMMIGRATION_ATTRACTIVENESS, -0.10,
                        ModifierType.DIPLOMATIC_FLEXIBILITY, -0.08,
                        ModifierType.AGRICULTURAL_CROP_GROWTH, 0.10,
                        ModifierType.AGRICULTURAL_HARVEST_YIELD, 0.10,
                        ModifierType.LIVESTOCK_PRODUCTIVITY, 0.05,
                        ModifierType.NPC_FARMER_EFFICIENCY, 0.05
                ),
                15, 30, 12, true, false, false, false, 0, Set.of(), "NATIONALIST"
        ));

        // 9. AGRARIANISM
        map.put("AGRARIANISM", def(
                "AGRARIANISM", 8, "#5D7A32", "#E0C572",
                EnumSet.of(Politics.Government.PRESIDENTIAL_REPUBLIC, Politics.Government.PARLIAMENTARY_REPUBLIC,
                        Politics.Government.CONSTITUTIONAL_MONARCHY, Politics.Government.ABSOLUTE_MONARCHY,
                        Politics.Government.ONE_PARTY_STATE),
                Politics.Government.PARLIAMENTARY_REPUBLIC, EconomicModel.AGRARIAN_RURAL,
                Map.of(Politics.Government.PRESIDENTIAL_REPUBLIC, ElectionPolicyMode.MANDATORY,
                        Politics.Government.PARLIAMENTARY_REPUBLIC, ElectionPolicyMode.MANDATORY,
                        Politics.Government.CONSTITUTIONAL_MONARCHY, ElectionPolicyMode.MANDATORY,
                        Politics.Government.ABSOLUTE_MONARCHY, ElectionPolicyMode.DISABLED,
                        Politics.Government.ONE_PARTY_STATE, ElectionPolicyMode.OPTIONAL),
                Map.of(PolicyDomain.ECONOMIC_OWNERSHIP, "AGRARIAN_RURAL",
                        PolicyDomain.TRADE_POLICY, "FREE_TRADE",
                        PolicyDomain.AGRICULTURAL_POLICY, "AGRARIAN_SPECIALIZATION_RURAL_DEV",
                        PolicyDomain.POLITICAL_PARTY_RULES, "MULTIPARTY_FREE"),
                mods(
                        ModifierType.AGRICULTURAL_CROP_GROWTH, 0.30,
                        ModifierType.AGRICULTURAL_HARVEST_YIELD, 0.25,
                        ModifierType.LIVESTOCK_PRODUCTIVITY, 0.30,
                        ModifierType.NPC_FARMER_EFFICIENCY, 0.25,
                        ModifierType.ANIMAL_BREEDING_COOLDOWN, -0.20,
                        ModifierType.AGRICULTURAL_FUEL_CONSUMPTION, -0.15,
                        ModifierType.AGRICULTURAL_INFRASTRUCTURE_COST, -0.20,
                        ModifierType.IRRIGATION_INFRASTRUCTURE_COST, -0.15,
                        ModifierType.AGRICULTURAL_EXPORT_ADMIN_COST, -0.15,
                        ModifierType.INDUSTRIAL_PRODUCTION_EFFICIENCY, -0.10,
                        ModifierType.MILITARY_INDUSTRIAL_EFFICIENCY, -0.10,
                        ModifierType.HEAVY_INDUSTRIAL_CONSTRUCTION_COST, 0.10
                ),
                14, 30, 10, true, false, false, false, 0, Set.of(), "AGRARIAN"
        ));

        // 10. NON-ALIGNED
        map.put("NON_ALIGNED", def(
                "NON_ALIGNED", 9, "#67727A", "#D4C6A3",
                EnumSet.allOf(Politics.Government.class),
                Politics.Government.PRESIDENTIAL_REPUBLIC, EconomicModel.MIXED_ECONOMY,
                Map.of(Politics.Government.PRESIDENTIAL_REPUBLIC, ElectionPolicyMode.MANDATORY,
                        Politics.Government.PARLIAMENTARY_REPUBLIC, ElectionPolicyMode.MANDATORY,
                        Politics.Government.CONSTITUTIONAL_MONARCHY, ElectionPolicyMode.MANDATORY,
                        Politics.Government.ABSOLUTE_MONARCHY, ElectionPolicyMode.DISABLED,
                        Politics.Government.ONE_PARTY_STATE, ElectionPolicyMode.OPTIONAL,
                        Politics.Government.MILITARY_GOVERNMENT, ElectionPolicyMode.DISABLED),
                Map.of(PolicyDomain.ECONOMIC_OWNERSHIP, "MIXED_ECONOMY", PolicyDomain.TRADE_POLICY, "BALANCED_TARIFFS",
                        PolicyDomain.TAXATION_POLICY, "BALANCED_TAXATION", PolicyDomain.INDUSTRIAL_POLICY, "MIXED_INDUSTRIAL",
                        PolicyDomain.AGRICULTURAL_POLICY, "FLEXIBLE_AGRICULTURAL_POLICIES"),
                mods(
                        ModifierType.DIPLOMATIC_FLEXIBILITY, 0.12,
                        ModifierType.TRADE_EFFICIENCY, 0.05,
                        ModifierType.NATIONAL_STABILITY, 4.0,
                        ModifierType.POLITICAL_REFORM_DURATION, -0.15
                ),
                10, 20, 6, true, false, false, false, 1, Set.of(), "NEUTRAL"
        ));

        return map;
    }

    private static IdeologyDefinition def(
            String id, int sortOrder, String colorHex, String accentHex,
            Set<Politics.Government> compat, Politics.Government defGov, EconomicModel econ,
            Map<Politics.Government, ElectionPolicyMode> elecPols,
            Map<PolicyDomain, String> defPols,
            Map<ModifierType, Double> mods,
            int reformDays, int cooldownDays, int stabCost,
            boolean reqParl, boolean reqRef, boolean reqCong, boolean restrictOneParty,
            int allianceDelta, Set<String> hostile, String dipGroup
    ) {
        String l = id.toLowerCase(Locale.ROOT);
        return new IdeologyDefinition(
                id, true, sortOrder, colorHex, accentHex, l, l,
                "hn.ideology." + l + ".title",
                "hn.ideology." + l + ".desc",
                List.of("hn.ideology." + l + ".char1", "hn.ideology." + l + ".char2", "hn.ideology." + l + ".char3"),
                List.of("hn.ideology." + l + ".adv1", "hn.ideology." + l + ".adv2"),
                List.of("hn.ideology." + l + ".dis1", "hn.ideology." + l + ".dis2"),
                Collections.unmodifiableSet(compat), defGov, econ,
                Collections.unmodifiableMap(new EnumMap<>(elecPols)),
                Collections.unmodifiableMap(new EnumMap<>(defPols)),
                Collections.unmodifiableMap(mods),
                reformDays, cooldownDays, stabCost,
                reqParl, reqRef, reqCong, restrictOneParty, allianceDelta,
                Set.copyOf(hostile), dipGroup
        );
    }

    private static Map<ModifierType, Double> mods(Object... pairs) {
        Map<ModifierType, Double> m = new EnumMap<>(ModifierType.class);
        for (int i = 0; i < pairs.length; i += 2) {
            ModifierType t = (ModifierType) pairs[i];
            double v = ((Number) pairs[i + 1]).doubleValue();
            m.put(t, t.clamp(v));
        }
        return m;
    }

    /** Returns effective enabled status combining JSON definition and server admin toggles. */
    public static boolean isEnabledForServer(String id) {
        IdeologyDefinition d = getExact(id);
        if (d == null || !d.enabled()) return false;
        return !PoliticsConfig.isIdeologyDisabled(d.id());
    }

    public static boolean isEnabledForServer(dev.zeorez.historicalnations.core.WorldRegistry world, String id) {
        if (!isEnabledForServer(id)) return false;
        return world == null || !world.politics.isAdminIdeologyDisabled(id);
    }
}
