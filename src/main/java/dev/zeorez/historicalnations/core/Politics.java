package dev.zeorez.historicalnations.core;

import dev.zeorez.historicalnations.api.Nation;
import dev.zeorez.historicalnations.chronicle.ChronicleService;
import dev.zeorez.historicalnations.ideology.ElectionPolicyResolver;
import dev.zeorez.historicalnations.ideology.IdeologyModels.*;
import dev.zeorez.historicalnations.ideology.IdeologyRegistry;
import dev.zeorez.historicalnations.ideology.ModifierType;
import dev.zeorez.historicalnations.ideology.NationalModifierEngine;
import dev.zeorez.historicalnations.ideology.PoliticalReformService;
import dev.zeorez.historicalnations.ideology.PoliticsMigration;
import dev.zeorez.historicalnations.parliament.DHondtAllocator;
import dev.zeorez.historicalnations.parliament.ParliamentModels;
import dev.zeorez.historicalnations.parliament.ParliamentService;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraftforge.event.TickEvent;
import java.util.*;

public final class Politics {
    public enum Government {
        PRESIDENTIAL_REPUBLIC, PARLIAMENTARY_REPUBLIC, CONSTITUTIONAL_MONARCHY,
        ABSOLUTE_MONARCHY, ONE_PARTY_STATE, MILITARY_GOVERNMENT;
        boolean ballots() { return this != ABSOLUTE_MONARCHY && this != MILITARY_GOVERNMENT; }
        boolean lists() { return this == PARLIAMENTARY_REPUBLIC || this == CONSTITUTIONAL_MONARCHY; }
    }
    public enum Emblem { STAR, WHEAT, BOOK, HAMMER, GEAR, TREE, SUN, SHIELD }
    public enum Ideology { LIBERALISM, CONSERVATISM, SOCIAL_DEMOCRACY, SOCIALISM, COMMUNISM, FASCISM, MONARCHISM, NATIONALISM, AGRARIANISM, NON_ALIGNED }
    static final long HOUR = 3600000L;
    private final WorldRegistry world;
    CompoundTag root = new CompoundTag();
    private final Map<UUID, NationPoliticalState> politicalStates = new LinkedHashMap<>();
    Politics(WorldRegistry world) { this.world = world; }

    public boolean loadFromRoot(CompoundTag loaded) {
        this.root = loaded == null ? new CompoundTag() : loaded.copy();
        this.politicalStates.clear();
        boolean migrated = PoliticsMigration.migrateIfNeeded(world, this.root);
        CompoundTag states = this.root.getCompound("ideologyStates");
        for (String key : states.getAllKeys()) {
            try {
                UUID nid = UUID.fromString(key);
                NationPoliticalState st = NationPoliticalState.load(nid, states.getCompound(key));
                st.nationId = nid;
                politicalStates.put(nid, st);
            } catch (Exception ignored) {}
        }
        NationalModifierEngine.invalidateAll();
        return migrated;
    }

    public CompoundTag saveToTag() {
        CompoundTag states = new CompoundTag();
        for (var e : politicalStates.entrySet()) {
            states.put(e.getKey().toString(), e.getValue().save());
        }
        root.put("ideologyStates", states);
        root.putInt("PoliticsSchemaVersion", PoliticsMigration.CURRENT_SCHEMA_VERSION);
        return root.copy();
    }

    public NationPoliticalState politicalState(UUID nationId) {
        if (nationId == null) return new NationPoliticalState();
        return politicalStates.computeIfAbsent(nationId, id -> {
            CompoundTag states = root.getCompound("ideologyStates");
            if (states.contains(id.toString(), Tag.TAG_COMPOUND)) {
                NationPoliticalState loaded = NationPoliticalState.load(id, states.getCompound(id.toString()));
                loaded.nationId = id;
                return loaded;
            }
            NationPoliticalState fresh = new NationPoliticalState();
            fresh.nationId = id;
            fresh.schemaVersion = PoliticsMigration.CURRENT_SCHEMA_VERSION;
            String ideo = office(id).getString("ideology");
            IdeologyDefinition def = IdeologyRegistry.get(ideo);
            fresh.economicModel = def != null ? def.defaultEconomicModel() : EconomicModel.MIXED_ECONOMY;
            PoliticalReformService.applyDefaultPoliciesFor(fresh, government(id), def);
            return fresh;
        });
    }

    public void removeNationState(UUID nationId) {
        if (nationId == null) return;
        root.getCompound("offices").remove(nationId.toString());
        root.getCompound("ideologyStates").remove(nationId.toString());
        politicalStates.remove(nationId);
        NationalModifierEngine.invalidate(nationId);
    }

    // ==================== ADMIN IDEOLOGY OVERRIDES & AUDIT LOG ====================

    private CompoundTag adminOverridesTag() {
        return child(root, "adminIdeologyOverrides");
    }

    public ElectionPolicyMode adminElectionPolicyOverride(String ideologyId, Government gov) {
        if (ideologyId == null || gov == null) return null;
        String key = ideologyId.trim().toUpperCase(Locale.ROOT) + ":" + gov.name();
        CompoundTag map = root.getCompound("adminIdeologyOverrides").getCompound("electionPolicies");
        if (!map.contains(key, Tag.TAG_STRING)) return null;
        try { return ElectionPolicyMode.valueOf(map.getString(key)); } catch (Exception e) { return null; }
    }

    public void setAdminElectionPolicyOverride(String ideologyId, Government gov, ElectionPolicyMode mode, UUID adminId, String reason) {
        String key = ideologyId.trim().toUpperCase(Locale.ROOT) + ":" + gov.name();
        CompoundTag map = child(adminOverridesTag(), "electionPolicies");
        if (mode == null) map.remove(key);
        else map.putString(key, mode.name());
        recordAdminPoliticalAudit(adminId, "ELECTION_POLICY_OVERRIDE", key + " -> " + (mode == null ? "DEFAULT" : mode.name()) + " (" + reason + ")");
        NationalModifierEngine.invalidateAll();
        world.politicalDataChanged();
    }

    public Boolean adminGovCompatibilityOverride(String ideologyId, Government gov) {
        if (ideologyId == null || gov == null) return null;
        String key = ideologyId.trim().toUpperCase(Locale.ROOT) + ":" + gov.name();
        CompoundTag map = root.getCompound("adminIdeologyOverrides").getCompound("govCompatibility");
        if (!map.contains(key)) return null;
        return map.getBoolean(key);
    }

    public void setAdminGovCompatibilityOverride(String ideologyId, Government gov, Boolean allow, UUID adminId, String reason) {
        String key = ideologyId.trim().toUpperCase(Locale.ROOT) + ":" + gov.name();
        CompoundTag map = child(adminOverridesTag(), "govCompatibility");
        if (allow == null) map.remove(key);
        else map.putBoolean(key, allow);
        recordAdminPoliticalAudit(adminId, "GOV_COMPAT_OVERRIDE", key + " -> " + (allow == null ? "DEFAULT" : allow) + " (" + reason + ")");
        world.politicalDataChanged();
    }

    public Map<ModifierType, Double> adminIdeologyModifierOverrides(String ideologyId) {
        if (ideologyId == null || ideologyId.isBlank()) return Map.of();
        CompoundTag all = root.getCompound("adminIdeologyOverrides").getCompound("modifiers");
        CompoundTag sub = all.getCompound(ideologyId.trim().toUpperCase(Locale.ROOT));
        if (sub.isEmpty()) return Map.of();
        Map<ModifierType, Double> out = new EnumMap<>(ModifierType.class);
        for (String k : sub.getAllKeys()) {
            ModifierType mt = ModifierType.parse(k);
            if (mt != null) out.put(mt, mt.clamp(sub.getDouble(k)));
        }
        return out;
    }

    public void setAdminModifierOverride(String ideologyId, ModifierType type, Double value, UUID adminId, String reason) {
        String id = ideologyId.trim().toUpperCase(Locale.ROOT);
        CompoundTag sub = child(child(adminOverridesTag(), "modifiers"), id);
        if (value == null) sub.remove(type.name());
        else sub.putDouble(type.name(), type.clamp(value));
        recordAdminPoliticalAudit(adminId, "MODIFIER_OVERRIDE", id + "." + type.name() + " -> " + (value == null ? "DEFAULT" : value) + " (" + reason + ")");
        NationalModifierEngine.invalidateAll();
        world.politicalDataChanged();
    }

    public boolean isAdminIdeologyDisabled(String ideologyId) {
        if (ideologyId == null || ideologyId.isBlank()) return false;
        return root.getCompound("adminIdeologyOverrides").getCompound("disabledIdeologies")
                .getBoolean(ideologyId.trim().toUpperCase(Locale.ROOT));
    }

    public void setAdminIdeologyEnabled(String ideologyId, boolean enabled, UUID adminId, String reason) {
        String id = ideologyId.trim().toUpperCase(Locale.ROOT);
        CompoundTag dis = child(adminOverridesTag(), "disabledIdeologies");
        if (enabled) dis.remove(id);
        else dis.putBoolean(id, true);
        recordAdminPoliticalAudit(adminId, enabled ? "IDEOLOGY_ENABLED" : "IDEOLOGY_DISABLED", id + " (" + reason + ")");
        NationalModifierEngine.invalidateAll();
        world.politicalDataChanged();
    }

    public Boolean adminNeutralIconsOverride() {
        CompoundTag ov = root.getCompound("adminIdeologyOverrides");
        return ov.contains("useNeutralIcons") ? ov.getBoolean("useNeutralIcons") : null;
    }

    public boolean effectiveUseNeutralIcons() {
        Boolean ov = adminNeutralIconsOverride();
        return ov != null ? ov : PoliticsConfig.useNeutralIdeologyIcons();
    }

    public void setAdminNeutralIconsOverride(Boolean useNeutral, UUID adminId, String reason) {
        CompoundTag ov = adminOverridesTag();
        if (useNeutral == null) ov.remove("useNeutralIcons");
        else ov.putBoolean("useNeutralIcons", useNeutral);
        recordAdminPoliticalAudit(adminId, "NEUTRAL_ICONS", (useNeutral == null ? "CONFIG_DEFAULT" : useNeutral) + " (" + reason + ")");
        world.politicalDataChanged();
    }

    public void recordAdminPoliticalAudit(UUID adminId, String action, String detail) {
        if (!PoliticsConfig.ENABLE_ADMIN_AUDIT_LOG.get()) return;
        ListTag log = root.getList("adminPoliticalAudit", Tag.TAG_COMPOUND);
        CompoundTag row = new CompoundTag();
        row.putLong("Time", System.currentTimeMillis());
        row.putLong("HistSec", world.chronicle.calendar().currentEpochSeconds());
        if (adminId != null) row.putUUID("Admin", adminId);
        row.putString("Action", action == null ? "" : action);
        row.putString("Detail", detail == null ? "" : detail);
        log.add(row);
        while (log.size() > 100) log.remove(0);
        root.put("adminPoliticalAudit", log);
        com.mojang.logging.LogUtils.getLogger().info("[HNC-Politics-Audit] admin={} action={} detail={}", adminId, action, detail);
    }

    public List<CompoundTag> adminPoliticalAuditLog() {
        ListTag log = root.getList("adminPoliticalAudit", Tag.TAG_COMPOUND);
        List<CompoundTag> out = new ArrayList<>(log.size());
        for (Tag t : log) out.add(((CompoundTag) t).copy());
        return out;
    }

    public void configureInitial(Nation n, UUID actor, Government g, String ideologyId) {
        var s = child(child(root, "offices"), n.id().toString());
        check(!s.contains("government"), "Government already configured.");
        check(!s.contains("election") && !s.contains("parliamentElection"), "An election is active.");
        UUID leader = executive(n);
        String normIdeo = (ideologyId == null || ideologyId.isBlank()) ? "NON_ALIGNED" : ideologyId.trim().toUpperCase(Locale.ROOT);
        s.putString("government", g.name());
        s.putString("ideology", normIdeo);
        s.putUUID("executive", leader);
        s.putLong("installed", System.currentTimeMillis());
        if (g == Government.CONSTITUTIONAL_MONARCHY || g == Government.ABSOLUTE_MONARCHY) {
            if (!s.hasUUID("monarch")) s.putUUID("monarch", leader);
        } else {
            s.remove("monarch");
            s.remove("heir");
        }
        s.remove("proposal");
        ElectionKind primary = ElectionPolicyResolver.primaryKindFor(world, n.id(), g);
        boolean ballots = ElectionPolicyResolver.resolve(world, normIdeo, g, primary).mode() != ElectionPolicyMode.DISABLED;
        s.putLong("next", ballots ? System.currentTimeMillis() + PoliticsConfig.TERM.get() * 24L * HOUR : 0);
        NationalModifierEngine.invalidate(n.id());
        world.setDirty();
    }
    static void check(boolean condition, String reason) {
        if (!condition) throw new IllegalArgumentException(reason);
    }
    static CompoundTag child(CompoundTag parent, String key) {
        if (!parent.contains(key, Tag.TAG_COMPOUND)) parent.put(key,new CompoundTag());
        return parent.getCompound(key);
    }
    CompoundTag office(UUID id) { return root.getCompound("offices").getCompound(id.toString()); }
    public CompoundTag officeTag(UUID id) { return office(id); }
    CompoundTag requireOffice(UUID id) {
        CompoundTag state = office(id);
        check(state.contains("government"), "Configure the government first.");
        return state;
    }
    public String stateIdeology(UUID nation) { return office(nation).getString("ideology"); }
    public boolean electionActive(UUID nation) {
        var s = office(nation);
        return s.contains("election") || s.contains("parliamentElection");
    }
    public boolean parliamentElectionActive(UUID nation) {
        return office(nation).contains("parliamentElection");
    }
    public Government government(UUID nation) {
        String g = office(nation).getString("government");
        if (g.isBlank()) return null;
        try { return Government.valueOf(g); } catch (Exception e) { return null; }
    }
    public UUID monarch(UUID nation) {
        var s = office(nation);
        return s.hasUUID("monarch") ? s.getUUID("monarch") : null;
    }
    public String rulingParty(UUID nation) {
        return office(nation).getString("ruling");
    }
    public void setExecutive(UUID nation, UUID exec) {
        var s = child(child(root, "offices"), nation.toString());
        if (exec != null) s.putUUID("executive", exec);
        world.setDirty();
    }
    public void setRulingParty(UUID nation, String partyId) {
        var s = child(child(root, "offices"), nation.toString());
        String old = s.getString("ruling");
        String next = partyId == null ? "" : partyId;
        s.putString("ruling", next);
        if (!Objects.equals(old, next) && !next.isBlank()) {
            world.getNationById(nation).ifPresent(nat ->
                    ChronicleService.onRulingPartyChanged(world, nat, partyName(nation, old), partyName(nation, next), next, null));
        }
        NationalModifierEngine.invalidate(nation);
        world.setDirty();
    }
    public void setGovernmentByAmendment(Nation nation, Government newGov) {
        var s = child(child(root, "offices"), nation.id().toString());
        UUID leader = executive(nation);
        s.putString("government", newGov.name());
        if (!s.contains("ideology")) s.putString("ideology", Ideology.NON_ALIGNED.name());
        s.putUUID("executive", leader);
        if (newGov == Government.CONSTITUTIONAL_MONARCHY || newGov == Government.ABSOLUTE_MONARCHY) {
            if (!s.hasUUID("monarch")) s.putUUID("monarch", leader);
        } else {
            s.remove("monarch");
            s.remove("heir");
        }
        NationPoliticalState st = politicalState(nation.id());
        PoliticalReformService.applyElectionSchedule(world, nation.id(), s, newGov, st);
        NationalModifierEngine.invalidate(nation.id());
        world.setDirty();
    }
    public CompoundTag rawRootCopy() { return root.copy(); }
    public CompoundTag partyTag(UUID nation, String partyId) {
        if (nation == null || partyId == null || partyId.isBlank()) return new CompoundTag();
        return office(nation).getCompound("parties").getCompound(partyId);
    }
    public CompoundTag partyOf(UUID nation, UUID player) {
        if (nation == null || player == null) return null;
        return membership(office(nation), player);
    }
    public String partyName(UUID nation, String partyId) {
        var t = partyTag(nation, partyId);
        return t.isEmpty() ? "Independent" : t.getString("name");
    }
    public String partyColor(UUID nation, String partyId) {
        var t = partyTag(nation, partyId);
        return t.isEmpty() ? "#9AA0A6" : dev.zeorez.historicalnations.party.PartyColorUtil.normalizeOrDefault(t.getString("color"), "#9AA0A6");
    }
    public String partyLogoHash(UUID nation, String partyId) {
        var t = partyTag(nation, partyId);
        return t.isEmpty() ? "" : t.getString("logoHash");
    }
    public int partyLogoRevision(UUID nation, String partyId) {
        var t = partyTag(nation, partyId);
        return t.isEmpty() ? 0 : t.getInt("logoRevision");
    }
    public UUID partyLeader(UUID nation, String partyId) {
        var t = partyTag(nation, partyId);
        return t.hasUUID("leader") ? t.getUUID("leader") : null;
    }
    public Map<String, String> partyIdentitySnapshotMap(UUID nation, String partyId) {
        var t = partyTag(nation, partyId);
        if (t.isEmpty()) return Map.of();
        Map<String, String> m = new LinkedHashMap<>();
        m.put("partyId", t.getString("id"));
        m.put("partyName", t.getString("name"));
        m.put("partyAbbr", t.getString("abbreviation"));
        m.put("partyColor", dev.zeorez.historicalnations.party.PartyColorUtil.normalizeOrDefault(t.getString("color"), "#D6B870"));
        String lh = t.getString("logoHash");
        if (!lh.isEmpty()) m.put("partyLogoHash", lh);
        return m;
    }
    private static void snapshotPartyIntoChoice(CompoundTag state, CompoundTag choice, String partyId, boolean lockNow) {
        if (choice == null) return;
        if (partyId == null || partyId.isBlank()) {
            choice.putString("partyName", "Independent");
            choice.putString("partyAbbr", "IND");
            choice.putString("partyColor", "#8D887B");
            choice.putString("partyLogoHash", "");
            if (lockNow) choice.putBoolean("brandingLocked", true);
            return;
        }
        CompoundTag p = state.getCompound("parties").getCompound(partyId);
        if (!p.isEmpty()) {
            choice.putString("partyName", p.getString("name"));
            choice.putString("partyAbbr", p.getString("abbreviation"));
            choice.putString("partyColor", dev.zeorez.historicalnations.party.PartyColorUtil.normalizeOrDefault(p.getString("color"), "#D6B870"));
            choice.putString("partyLogoHash", p.getString("logoHash"));
            choice.putInt("partyLogoRev", p.getInt("logoRevision"));
        }
        if (lockNow) choice.putBoolean("brandingLocked", true);
    }
    private static Map<String, String> snapshotMapFromChoice(CompoundTag choice) {
        if (choice == null || choice.isEmpty() || choice.getString("party").isBlank()) return Map.of();
        Map<String, String> m = new LinkedHashMap<>();
        m.put("partyId", choice.getString("party"));
        if (!choice.getString("partyName").isEmpty()) m.put("partyName", choice.getString("partyName"));
        if (!choice.getString("partyAbbr").isEmpty()) m.put("partyAbbr", choice.getString("partyAbbr"));
        if (!choice.getString("partyColor").isEmpty()) m.put("partyColor", choice.getString("partyColor"));
        if (!choice.getString("partyLogoHash").isEmpty()) m.put("partyLogoHash", choice.getString("partyLogoHash"));
        return m;
    }

    UUID executive(Nation n) {
        CompoundTag s = office(n.id());
        if (s.hasUUID("executive") && world.isPlayerCitizenOfNation(s.getUUID("executive"),n.id()))
            return s.getUUID("executive");
        return world.getTownById(n.capitalTown()).orElseThrow().mayor();
    }
    void joined(UUID player) {
        child(root,"joined").putLong(player.toString(),System.currentTimeMillis());
    }
    void leftTown(UUID player,UUID townId) {
        var state=root.getCompound("municipal").getCompound(townId.toString());
        var e=state.getCompound("election");
        if(e.getCompound("roll").contains(player.toString())) child(e,"disqualified").putBoolean(player.toString(),true);
        var choice=e.getCompound("choices").getCompound(player.toString());
        if(!choice.isEmpty()) choice.putBoolean("withdrawn",true);
        if(state.hasUUID("pendingMayor") && state.getUUID("pendingMayor").equals(player)) state.remove("pendingMayor");
        root.getCompound("townJoined").remove(player.toString());
    }
    void departed(UUID player, UUID nation) {
        if (nation == null) return;
        CompoundTag state = office(nation);
        CompoundTag party = membership(state,player);
        if (party != null) {
            var members = party.getCompound("members");
            members.remove(player.toString());
            if (party.getUUID("leader").equals(player)) {
                var next = members.getAllKeys().stream().sorted().findFirst();
                if (next.isPresent()) party.putUUID("leader",UUID.fromString(next.get()));
                else {
                    String id=party.getString("id");
                    state.getCompound("parties").remove(id);
                    if (id.equals(state.getString("ruling"))) state.remove("ruling");
                }
            }
        }
        if(state.hasUUID("monarch") && state.getUUID("monarch").equals(player)) {
            var n=world.nations.get(nation);
            UUID successor=state.hasUUID("heir")?state.getUUID("heir"):world.towns.get(n.capitalTown()).mayor();
            state.putUUID("monarch",successor); state.remove("heir");
            if("ABSOLUTE_MONARCHY".equals(state.getString("government"))) state.putUUID("executive",successor);
            if (n != null) ChronicleService.onRoyalSuccession(world, n, player, successor, "Succession upon monarch departure");
            NationalModifierEngine.invalidate(nation);
        }
        for (String key : List.of("executive","monarch","heir"))
            if (state.hasUUID(key) && player.equals(state.getUUID(key))) state.remove(key);
        child(root,"joined").remove(player.toString());
        for (String eKey : List.of("election", "parliamentElection")) {
            var election=state.getCompound(eKey);
            if (election.isEmpty()) continue;
            if(election.getCompound("roll").contains(player.toString())) child(election,"disqualified").putBoolean(player.toString(),true);
            for (String key : List.copyOf(election.getCompound("choices").getAllKeys())) {
                var choice=election.getCompound("choices").getCompound(key);
                if (choice.hasUUID("player") && choice.getUUID("player").equals(player) && choice.getBoolean("independent")) {
                    choice.putBoolean("withdrawn",true);
                } else if (choice.hasUUID("player") && choice.getUUID("player").equals(player) && eKey.equals("election")) {
                    choice.putBoolean("withdrawn",true);
                }
            }
        }
        ParliamentService.onCitizenDeparted(world, nation, player);
    }
    void configure(Nation n, UUID actor, Government g, Ideology ideology, boolean reform) {
        var s=child(child(root,"offices"),n.id().toString());
        check(reform == s.contains("government"), "Government already configured or first setup required.");
        check(!s.contains("election") && !s.contains("parliamentElection"), "An election is active.");
        String prevIdeo = s.getString("ideology");
        String prevGov = s.getString("government");
        UUID leader=executive(n);
        s.putString("government",g.name());
        s.putString("ideology",ideology.name());
        s.putUUID("executive",leader);
        s.putLong("installed",System.currentTimeMillis());
        if (g==Government.CONSTITUTIONAL_MONARCHY || g==Government.ABSOLUTE_MONARCHY) {
            if (!s.hasUUID("monarch")) s.putUUID("monarch",leader);
        } else { s.remove("monarch"); s.remove("heir"); }
        s.remove("proposal");
        NationPoliticalState st = politicalState(n.id());
        IdeologyDefinition def = IdeologyRegistry.get(ideology.name());
        if (def != null) {
            st.economicModel = def.defaultEconomicModel();
            PoliticalReformService.applyDefaultPoliciesFor(st, g, def);
        }
        ElectionKind primary = ElectionPolicyResolver.primaryKindFor(world, n.id(), g);
        boolean ballots = ElectionPolicyResolver.resolve(world, ideology.name(), g, primary).isEnabledForNation(st.optionalElectionChoice);
        s.putLong("next", ballots ? System.currentTimeMillis() + PoliticsConfig.TERM.get() * 24L * HOUR : 0);
        NationalModifierEngine.invalidate(n.id());
        if (reform && (!ideology.name().equals(prevIdeo) || !g.name().equals(prevGov))) {
            ChronicleService.onIdeologyChanged(world, n, prevIdeo, ideology.name(), prevGov, g.name(), actor);
        } else if (!reform) {
            ChronicleService.onIdeologyConfigured(world, n, ideology.name(), g.name(), actor);
        }
        world.setDirty();
    }
    static CompoundTag membership(CompoundTag s, UUID player) {
        var parties=s.getCompound("parties");
        for (String id:parties.getAllKeys()) {
            var p=parties.getCompound(id);
            if (p.getCompound("members").contains(player.toString())) return p;
        }
        return null;
    }
    void party(Nation nation, UUID actor, String action, String value) {
        check(PoliticsConfig.PARTIES.get(),"Political parties are disabled.");
        var s=requireOffice(nation.id());
        var parties=child(s,"parties");
        var mine=membership(s,actor);
        if (action.equals("create")) {
            check(mine==null && parties.size()<PoliticsConfig.LIMIT.get(),"Already a member or party limit reached.");
            String name=partyName(value,parties,"");
            var p=new CompoundTag();
            String id=UUID.randomUUID().toString();
            p.putString("id",id); p.putString("name",name); p.putString("ideology","NON_ALIGNED");
            String abbr = name.replaceAll("[^\\p{L}0-9]", "");
            if (abbr.isEmpty()) abbr = "PRT";
            abbr = abbr.substring(0, Math.min(abbr.length(), 4)).toUpperCase(Locale.ROOT);
            p.putString("abbreviation", abbr);
            p.putString("symbol","STAR"); p.putString("color","#D6B870"); p.putUUID("leader",actor); p.putLong("founded",System.currentTimeMillis());
            p.putLong("foundedHistSec", world.chronicle.calendar().currentEpochSeconds());
            p.putString("logoHash", ""); p.putInt("logoRevision", 0);
            child(p,"members").putBoolean(actor.toString(),true);
            parties.put(id,p);
            dev.zeorez.historicalnations.chronicle.ChronicleService.onPartyFounded(world, nation, id, name, abbr, "NON_ALIGNED", "#D6B870", "", actor);
        } else if (action.equals("join")) {
            check(mine==null,"Leave your current party first.");
            var p=parties.getCompound(value);
            check(p.contains("id"),"Unknown party.");
            child(p,"members").putBoolean(actor.toString(),true);
        } else {
            check(mine!=null,"You have no party.");
            boolean leader=actor.equals(mine.getUUID("leader"));
            if (action.equals("leave")) {
                check(!leader,"Transfer leadership or dissolve the party first.");
                if(singleParty(s) && s.contains("election")) child(s.getCompound("election"),"disqualified").putBoolean(actor.toString(),true);
                mine.getCompound("members").remove(actor.toString());
            } else if (action.equals("color")) {
                check(leader, "Only a party leader may customize the party color.");
                check(PoliticsConfig.customColorsEnabled(), "Custom party colors are disabled.");
                String norm = dev.zeorez.historicalnations.party.PartyColorUtil.normalizeHex(value);
                check(norm != null, "Invalid HEX color. Use #RRGGBB (for example #CC0000).");
                mine.putString("color", norm);
            } else if (action.equals("description")) {
                check(leader, "Only a party leader may edit the party description.");
                check(value.length()<=160,"Description exceeds 160 characters.");
                mine.putString(action, value);
            } else {
                check(leader && !s.contains("election") && !s.contains("parliamentElection"),"Party leadership and a closed election are required.");
                switch(action) {
                    case "leader" -> {
                        UUID successor=UUID.fromString(value);
                        check(mine.getCompound("members").contains(successor.toString()),"Select a party member.");
                        mine.putUUID("leader",successor);
                    }
                    case "name" -> mine.putString("name",partyName(value,parties,mine.getString("id")));
                    case "ideology" -> mine.putString("ideology",Ideology.valueOf(value.toUpperCase(Locale.ROOT)).name());
                    case "symbol" -> mine.putString("symbol",Emblem.valueOf(value.toUpperCase(Locale.ROOT)).name());
                    case "abbreviation" -> { check(value.matches("[\\p{L}0-9]{1,8}"),"Use 1–8 letters or digits."); mine.putString(action,value); }
                    case "dissolve" -> {
                        parties.remove(mine.getString("id"));
                        if (mine.getString("id").equals(s.getString("ruling"))) s.remove("ruling");
                    }
                    default -> throw new IllegalArgumentException("Unknown party action.");
                }
            }
        }
        world.politicalDataChanged();
    }

    public CompoundTag requireEditableParty(Nation nation, UUID actor, boolean isAdmin, String partyId) {
        check(PoliticsConfig.PARTIES.get(), "Political parties are disabled.");
        var s = requireOffice(nation.id());
        var parties = child(s, "parties");
        CompoundTag p = (partyId == null || partyId.isBlank()) ? membership(s, actor) : parties.getCompound(partyId);
        check(p != null && !p.isEmpty() && p.contains("id"), "Political party not found.");
        boolean isLeader = p.hasUUID("leader") && actor.equals(p.getUUID("leader"));
        check(isLeader || isAdmin, "Only the party leader or an authorized administrator may customize this party.");
        return p;
    }

    public CompoundTag updatePartyIdentity(
            Nation nation,
            UUID actor,
            boolean isAdmin,
            String partyId,
            String newName,
            String newAbbr,
            String newIdeology,
            String newColorHex,
            String newDescription
    ) {
        var s = requireOffice(nation.id());
        var parties = child(s, "parties");
        CompoundTag p = requireEditableParty(nation, actor, isAdmin, partyId);
        String pid = p.getString("id");
        boolean elecActive = s.contains("election") || s.contains("parliamentElection");

        String targetName = newName == null ? p.getString("name") : newName.strip();
        String targetAbbr = newAbbr == null ? p.getString("abbreviation") : newAbbr.strip();
        String targetIdeology = newIdeology == null || newIdeology.isBlank()
                ? p.getString("ideology")
                : Ideology.valueOf(newIdeology.trim().toUpperCase(Locale.ROOT)).name();
        String targetDesc = newDescription == null ? p.getString("description") : newDescription.strip();
        check(targetDesc.length() <= 160, "Description exceeds 160 characters.");
        check(targetAbbr.matches("[\\p{L}0-9]{1,8}"), "Abbreviation must be 1–8 letters or digits.");
        String validatedName = partyName(targetName, parties, pid);

        if (elecActive && !isAdmin) {
            boolean structuralChange = !validatedName.equals(p.getString("name"))
                    || !targetAbbr.equals(p.getString("abbreviation"))
                    || !targetIdeology.equals(p.getString("ideology"));
            check(!structuralChange, "Party name, abbreviation, and ideology cannot be changed while an election is active.");
        }

        String normColor = dev.zeorez.historicalnations.party.PartyColorUtil.normalizeHex(newColorHex);
        check(normColor != null, "Invalid HEX color. Use #RRGGBB (for example #CC0000).");
        if (!normColor.equals(dev.zeorez.historicalnations.party.PartyColorUtil.normalizeOrDefault(p.getString("color"), "#D6B870"))) {
            check(PoliticsConfig.customColorsEnabled() || isAdmin, "Custom party colors are disabled.");
        }

        // Preserve logoHash, logoRevision, leader, founded, members untouched across renames & recolors!
        p.putString("name", validatedName);
        p.putString("abbreviation", targetAbbr);
        p.putString("ideology", targetIdeology);
        p.putString("color", normColor);
        p.putString("description", targetDesc);
        world.politicalDataChanged();
        return p;
    }

    public CompoundTag applyPartyLogo(
            MinecraftServer server,
            Nation nation,
            UUID actor,
            String actorName,
            boolean isAdmin,
            String partyId,
            String normalizedSha256,
            int byteSize
    ) {
        check(PoliticsConfig.customLogosEnabled() || isAdmin, "Custom party logos are disabled.");
        check(dev.zeorez.historicalnations.party.PartyLogoImageProcessor.isValidSha256Hex(normalizedSha256), "Invalid logo content hash.");
        CompoundTag p = requireEditableParty(nation, actor, isAdmin, partyId);
        String pid = p.getString("id");
        String oldHash = p.getString("logoHash");
        if (!oldHash.isEmpty() && !oldHash.equals(normalizedSha256)) {
            p.putString("prevLogoHash", oldHash);
        }
        int nextRev = p.getInt("logoRevision") + 1;
        p.putString("logoHash", normalizedSha256);
        p.putInt("logoRevision", nextRev);
        p.putString("logoId", pid + ":r" + nextRev);
        p.putLong("logoUpdatedAt", System.currentTimeMillis());
        p.putUUID("logoUploadedBy", actor);
        p.putInt("logoBytes", Math.max(0, byteSize));
        world.politicalDataChanged();
        dev.zeorez.historicalnations.party.PartyLogoStorage.recordAudit(
                server, oldHash.isEmpty() ? "UPLOAD" : "REPLACE",
                actor, actorName, nation.id(), pid, p.getString("name"),
                oldHash, normalizedSha256, byteSize, "");
        dev.zeorez.historicalnations.party.PartyLogoStorage.garbageCollectUnreferenced(server, world);
        return p;
    }

    public CompoundTag removePartyLogo(
            MinecraftServer server,
            Nation nation,
            UUID actor,
            String actorName,
            boolean isAdmin,
            boolean administrativeModeration,
            String partyId,
            String reason
    ) {
        CompoundTag p = requireEditableParty(nation, actor, isAdmin, partyId);
        String pid = p.getString("id");
        String oldHash = p.getString("logoHash");
        if (oldHash.isEmpty()) return p;

        // Keep prior valid logo for admin restore; do not overwrite prevLogoHash with a moderated-away bad logo if prevLogoHash already exists
        if (!administrativeModeration) {
            p.putString("prevLogoHash", oldHash);
        } else if (oldHash.equals(p.getString("prevLogoHash"))) {
            p.putString("prevLogoHash", "");
        }

        int nextRev = p.getInt("logoRevision") + 1;
        p.putString("logoHash", "");
        p.putInt("logoRevision", nextRev);
        p.putString("logoId", pid + ":r" + nextRev);
        p.putLong("logoUpdatedAt", System.currentTimeMillis());
        p.putInt("logoBytes", 0);
        world.politicalDataChanged();
        dev.zeorez.historicalnations.party.PartyLogoStorage.recordAudit(
                server, administrativeModeration ? "ADMIN_REMOVE" : "REMOVE",
                actor, actorName, nation.id(), pid, p.getString("name"),
                oldHash, "", 0, reason);
        dev.zeorez.historicalnations.party.PartyLogoStorage.garbageCollectUnreferenced(server, world);
        return p;
    }

    public CompoundTag adminRestorePartyLogo(
            MinecraftServer server,
            Nation nation,
            UUID adminId,
            String adminName,
            String partyId
    ) {
        CompoundTag p = requireEditableParty(nation, adminId, true, partyId);
        String pid = p.getString("id");
        String prev = p.getString("prevLogoHash");
        check(!prev.isEmpty() && dev.zeorez.historicalnations.party.PartyLogoStorage.logoExists(server, prev),
                "No previous valid logo version is stored on disk for this party.");
        byte[] bytes = dev.zeorez.historicalnations.party.PartyLogoStorage.readLogoBytes(server, prev);
        int sz = bytes == null ? 0 : bytes.length;
        String oldHash = p.getString("logoHash");
        int nextRev = p.getInt("logoRevision") + 1;
        p.putString("logoHash", prev);
        p.putString("prevLogoHash", "");
        p.putInt("logoRevision", nextRev);
        p.putString("logoId", pid + ":r" + nextRev);
        p.putLong("logoUpdatedAt", System.currentTimeMillis());
        p.putUUID("logoUploadedBy", adminId);
        p.putInt("logoBytes", sz);
        world.politicalDataChanged();
        dev.zeorez.historicalnations.party.PartyLogoStorage.recordAudit(
                server, "ADMIN_RESTORE",
                adminId, adminName, nation.id(), pid, p.getString("name"),
                oldHash, prev, sz, "Restored previous valid logo");
        return p;
    }

    public List<Map.Entry<UUID, CompoundTag>> findPartiesMatching(String query) {
        String q = query == null ? "" : query.trim();
        List<Map.Entry<UUID, CompoundTag>> matches = new ArrayList<>();
        CompoundTag offices = root.getCompound("offices");
        for (String natKey : offices.getAllKeys()) {
            UUID natId;
            try { natId = UUID.fromString(natKey); } catch (Exception e) { continue; }
            CompoundTag parties = offices.getCompound(natKey).getCompound("parties");
            for (String pid : parties.getAllKeys()) {
                CompoundTag p = parties.getCompound(pid);
                if (q.isEmpty()
                        || pid.equalsIgnoreCase(q)
                        || p.getString("name").equalsIgnoreCase(q)
                        || p.getString("abbreviation").equalsIgnoreCase(q)) {
                    matches.add(Map.entry(natId, p));
                }
            }
        }
        return matches;
    }
    private static String partyName(String input, CompoundTag parties,String except) {
        String name=input.strip();
        check(name.matches("[\\p{L}\\p{N}][\\p{L}\\p{M}\\p{N} _-]{0,63}"),"Use a party name of 1–64 characters.");
        check(parties.getAllKeys().stream().noneMatch(k->!k.equals(except) && parties.getCompound(k).getString("name").equalsIgnoreCase(name)),"Party name already taken.");
        return name;
    }
    static void start(CompoundTag state, long now) {
        check(!state.contains("election"),"An election is already active.");
        var e=new CompoundTag();
        e.putUUID("id",UUID.randomUUID()); e.putLong("started",now); e.putString("phase","NOMINATIONS_OPEN");
        e.putLong("end",now+HOUR*PoliticsConfig.NOMINATE.get());
        state.put("election",e);
    }

    // ==================== PARLIAMENTARY SEAT ELECTION (v13.0.0) ====================

    public UUID startParliamentaryElection(Nation nation, long now) {
        var parl = world.parliaments.getByNation(nation.id());
        check(parl != null && parl.constitution != null, "Establish a National Parliament and Constitution first.");
        check(parl.constitution.rules.electoralSystem != ParliamentModels.ElectoralSystem.APPOINTED_COUNCIL,
                "Appointed councils do not hold public parliamentary elections.");
        Government g = government(nation.id());
        if (g != null) {
            check(ElectionPolicyResolver.isElectionAllowed(world, nation.id(), ElectionKind.PARLIAMENTARY),
                    "Parliamentary elections are disabled under this nation's election policy.");
        }
        var s = child(child(root, "offices"), nation.id().toString());
        if (!s.contains("government")) {
            s.putString("government", parl.constitution.rules.governmentType.name());
            s.putString("ideology", Ideology.NON_ALIGNED.name());
            s.putUUID("executive", executive(nation));
        }
        check(!s.contains("parliamentElection"), "A parliamentary election is already active.");
        var e = new CompoundTag();
        UUID eid = UUID.randomUUID();
        e.putUUID("id", eid);
        e.putLong("started", now);
        e.putString("phase", "NOMINATIONS_OPEN");
        e.putLong("end", now + HOUR * PoliticsConfig.NOMINATE.get());
        // Lock seat count & threshold before nominations/voting!
        e.putInt("lockedSeats", parl.constitution.rules.parliamentSeats);
        e.putInt("lockedThreshold", parl.constitution.rules.electoralThresholdPercent);
        e.putString("electoralSystem", parl.constitution.rules.electoralSystem.name());
        s.put("parliamentElection", e);
        parl.recordHistory("ELECTION", "Parliamentary seat election opened (" + parl.constitution.rules.parliamentSeats + " seats, "
                + parl.constitution.rules.electoralThresholdPercent + "% threshold)", null);
        world.setDirty();
        return eid;
    }

    /** Registers a party's ordered candidate list for an active parliamentary seat election. Returns warning message or null. */
    public String submitPartyCandidateList(Nation nation, UUID actor, List<UUID> candidates, String statement, long now) {
        var s = office(nation.id());
        var e = s.getCompound("parliamentElection");
        check(!e.isEmpty() && "NOMINATIONS_OPEN".equals(e.getString("phase")) && now < e.getLong("end"),
                "Parliamentary nominations are closed.");
        check(statement == null || statement.length() <= 160, "Statement exceeds 160 characters.");
        var party = membership(s, actor);
        check(party != null && actor.equals(party.getUUID("leader")), "Only a party leader may submit a party candidate list.");
        if ("ONE_PARTY_STATE".equals(s.getString("government")) || "SINGLE_PARTY_LIST".equals(e.getString("electoralSystem"))) {
            String ruling = s.getString("ruling");
            check(ruling.isBlank() || party.getString("id").equals(ruling), "Only the official state party may submit a list in a one-party state.");
        }
        List<UUID> clean = new ArrayList<>();
        Set<UUID> seen = new HashSet<>();
        for (UUID cid : candidates) {
            check(cid != null && world.isPlayerCitizenOfNation(cid, nation.id()), "Every candidate must be a citizen of this nation.");
            var cp = membership(s, cid);
            check(cp != null && party.getString("id").equals(cp.getString("id")), "Every candidate on a party list must belong to that party.");
            if (seen.add(cid)) clean.add(cid);
        }
        check(!clean.isEmpty(), "Candidate list must include at least one eligible citizen.");

        var choices = child(e, "choices");
        String pid = party.getString("id");
        var c = new CompoundTag();
        c.putString("label", party.getString("name"));
        c.putUUID("player", clean.get(0));
        c.putString("party", pid);
        c.putString("ideology", party.getString("ideology"));
        c.putString("statement", statement == null ? "" : statement);
        c.putBoolean("independent", false);
        c.putLong("nominatedAt", now);
        snapshotPartyIntoChoice(s, c, pid, false);
        ListTag candList = new ListTag();
        for (UUID u : clean) candList.add(StringTag.valueOf(u.toString()));
        c.put("candidates", candList);
        choices.put(pid, c);
        world.setDirty();
        int lockedSeats = e.getInt("lockedSeats");
        if (clean.size() < lockedSeats) {
            return "Warning: Party list has " + clean.size() + " candidate(s) for " + lockedSeats
                    + " total seats. Any seats won above " + clean.size() + " will remain vacant.";
        }
        return null;
    }

    /** Registers an independent parliamentary candidate (capped at 1 seat max). */
    public void nominateIndependentParliament(Nation nation, UUID actor, String displayName, String statement, long now) {
        var s = office(nation.id());
        var e = s.getCompound("parliamentElection");
        check(!e.isEmpty() && "NOMINATIONS_OPEN".equals(e.getString("phase")) && now < e.getLong("end"),
                "Parliamentary nominations are closed.");
        check(!"ONE_PARTY_STATE".equals(s.getString("government")) && !"SINGLE_PARTY_LIST".equals(e.getString("electoralSystem")),
                "Independent candidacies are not permitted in a one-party state.");
        check(world.isPlayerCitizenOfNation(actor, nation.id()), "Only citizens may run for parliament.");
        check(membership(s, actor) == null, "Party members must run on their party list.");
        var choices = child(e, "choices");
        String id = actor.toString();
        check(!choices.contains(id) && choices.size() < 200, "Already nominated or ballot full.");
        var c = new CompoundTag();
        c.putString("label", displayName);
        c.putUUID("player", actor);
        c.putString("party", "");
        c.putString("ideology", Ideology.NON_ALIGNED.name());
        c.putString("statement", statement == null ? "" : statement);
        c.putBoolean("independent", true);
        c.putLong("nominatedAt", now);
        snapshotPartyIntoChoice(s, c, "", false);
        ListTag candList = new ListTag();
        candList.add(StringTag.valueOf(actor.toString()));
        c.put("candidates", candList);
        choices.put(id, c);
        world.setDirty();
    }

    public void openParliamentaryVotingNow(MinecraftServer server, UUID nationId, long now) {
        var s = office(nationId);
        var e = s.getCompound("parliamentElection");
        check(!e.isEmpty() && "NOMINATIONS_OPEN".equals(e.getString("phase")), "No parliamentary nominations open.");
        check(!e.getCompound("choices").isEmpty(), "At least one party list or independent candidate must be nominated.");
        e.putLong("end", now);
        openVoting(server, nationId, false, s, e, now);
        world.setDirty();
    }

    public void castParliamentaryVote(MinecraftServer server, UUID actor, UUID nationId, CompoundTag s, UUID election, String choice, long now, UUID box) {
        var e = s.getCompound("parliamentElection");
        check(e.hasUUID("id") && e.getUUID("id").equals(election) && "VOTING_OPEN".equals(e.getString("phase")) && now < e.getLong("end"),
                "This parliamentary ballot has closed.");
        check(eligible(actor, nationId, false) && !e.getCompound("disqualified").contains(actor.toString())
                && e.getCompound("roll").contains(actor.toString()), "You are not on this electoral roll.");
        var votes = child(e, "voters");
        check(!votes.contains(actor.toString()), "You have already voted in this parliamentary election.");
        var c = e.getCompound("choices").getCompound(choice);
        check(c.hasUUID("player") && !c.getBoolean("withdrawn"), "Invalid parliamentary choice.");
        var pending = e.getCompound("pending").copy();
        pending.remove(actor.toString());
        var boxes = e.getCompound("boxes").copy();
        String key = box.toString();
        boxes.putInt(key, boxes.getInt(key) + 1);
        BallotCheckpoint.recordParliament(server, world, nationId, e, actor, choice, pending, boxes);
        e.put("pending", pending);
        e.put("boxes", boxes);
        votes.putBoolean(actor.toString(), true);
        c.putInt("votes", c.getInt("votes") + 1);
        world.politicalDataChanged();
    }

    public DHondtAllocator.Result closeParliamentaryElectionNow(MinecraftServer server, UUID nationId, long now) {
        var s = office(nationId);
        var e = s.getCompound("parliamentElection");
        check(!e.isEmpty(), "No active parliamentary election.");
        return finishParliamentary(server, nationId, s, e, now);
    }

    private DHondtAllocator.Result finishParliamentary(MinecraftServer server, UUID nationId, CompoundTag s, CompoundTag e, long now) {
        var choices = e.getCompound("choices");
        int lockedSeats = Math.max(3, e.getInt("lockedSeats"));
        int lockedThreshold = Math.max(0, e.getInt("lockedThreshold"));
        List<DHondtAllocator.Entry> entries = new ArrayList<>();
        Map<String, List<UUID>> lockedLists = new LinkedHashMap<>();

        for (String key : choices.getAllKeys().stream().sorted().toList()) {
            var c = choices.getCompound(key);
            if (c.getBoolean("withdrawn")) continue;
            boolean ind = c.getBoolean("independent");
            List<UUID> eligibleCands = new ArrayList<>();
            for (Tag tag : c.getList("candidates", Tag.TAG_STRING)) {
                try {
                    UUID u = UUID.fromString(tag.getAsString());
                    if (world.isPlayerCitizenOfNation(u, nationId)) eligibleCands.add(u);
                } catch (Exception ignored) {}
            }
            if (!ind && !eligibleCands.isEmpty()) {
                lockedLists.put(key, List.copyOf(eligibleCands));
            }
            entries.add(new DHondtAllocator.Entry(
                    key,
                    c.getString("label"),
                    ind,
                    c.getInt("votes"),
                    c.getLong("nominatedAt"),
                    eligibleCands
            ));
        }

        UUID electionId = e.getUUID("id");
        DHondtAllocator.Result res = DHondtAllocator.allocate(electionId, now, lockedSeats, lockedThreshold, entries);
        ParliamentService.applyParliamentElectionResult(server, world, nationId, electionId, now, res, lockedLists);
        String topPartyChoiceId = "";
        int topPartySeats = -1;
        for (var br : res.breakdown().rows) {
            if (!br.independent() && br.seatsWon() > topPartySeats) {
                topPartySeats = br.seatsWon();
                topPartyChoiceId = br.entryId();
            }
        }
        Map<String, String> leadPartyMeta = topPartyChoiceId.isEmpty()
                ? Map.of()
                : snapshotMapFromChoice(choices.getCompound(topPartyChoiceId));
        if (!topPartyChoiceId.isEmpty()) {
            e.putString("winnerPartyId", topPartyChoiceId);
            e.putString("winnerPartyLogoHash", choices.getCompound(topPartyChoiceId).getString("partyLogoHash"));
            e.putString("winnerPartyColor", choices.getCompound(topPartyChoiceId).getString("partyColor"));
        }
        world.getNationById(nationId).ifPresent(nat -> {
            int filled = (int) res.assignments().stream().filter(a -> a.holderId() != null).count();
            dev.zeorez.historicalnations.chronicle.ChronicleService.onElectionConcluded(
                    world, nat, null, "Parliamentary Election",
                    "Parliamentary election completed for " + nat.name() + " (" + filled + "/" + lockedSeats + " seats filled).",
                    "parl_elec:" + electionId, leadPartyMeta);
        });
        archive(s, e, "PARLIAMENT_COMPLETED", now);
        s.remove("parliamentElection");
        world.setDirty();
        if (server != null) {
            server.overworld().getDataStorage().save();
            for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                if (world.isPlayerCitizenOfNation(p.getUUID(), nationId)) {
                    p.sendSystemMessage(net.minecraft.network.chat.Component.translatable("hn.parliament.election_complete"));
                }
            }
        }
        return res;
    }

    // ==================== EXISTING EXECUTIVE / MUNICIPAL ELECTIONS ====================

    void nominate(UUID actor,String display,CompoundTag s,String statement,long now) {
        var e=s.getCompound("election");
        check(e.getString("phase").equals("NOMINATIONS_OPEN") && now<e.getLong("end"),"Nominations are closed.");
        check(statement.length()<=160,"Statement exceeds 160 characters.");
        var choices=child(e,"choices");
        var p=membership(s,actor);
        String id=actor.toString();
        String label=display;
        if (isLists(s)) {
            check(p!=null && p.getUUID("leader").equals(actor),"Only party leaders may submit a list.");
            id=p.getString("id"); label=p.getString("name");
        }
        if (singleParty(s)) check(p!=null && p.getString("id").equals(s.getString("ruling")),"Official party members only.");
        check(!choices.contains(id) && choices.size()<200,"Already nominated or ballot full.");
        var c=new CompoundTag(); c.putString("label",label); c.putUUID("player",actor);
        c.putString("ideology",p==null?"NON_ALIGNED":p.getString("ideology"));
        if(p!=null) c.putString("party",p.getString("id"));
        snapshotPartyIntoChoice(s, c, p == null ? "" : p.getString("id"), false);
        c.putString("statement",statement); choices.put(id,c); world.setDirty();
    }
    private static boolean singleParty(CompoundTag s) { return "ONE_PARTY_STATE".equals(s.getString("government")); }
    private static boolean isLists(CompoundTag s) {
        String g=s.getString("government");
        return g.equals("PARLIAMENTARY_REPUBLIC") || g.equals("CONSTITUTIONAL_MONARCHY");
    }
    private boolean eligible(UUID actor, UUID subject, boolean local) {
        return local ? subject.equals(world.playerTowns.get(actor)) : world.isPlayerCitizenOfNation(actor,subject);
    }
    void cast(MinecraftServer server,UUID actor, UUID subject, boolean local, CompoundTag s, UUID election,String choice,long now,UUID box) {
        var e=s.getCompound("election");
        check(e.hasUUID("id") && e.getUUID("id").equals(election) && e.getString("phase").equals("VOTING_OPEN") && now<e.getLong("end"),"This ballot has closed.");
        check(eligible(actor,subject,local) && !e.getCompound("disqualified").contains(actor.toString()) && e.getCompound("roll").contains(actor.toString()),"You are not on this electoral roll.");
        var votes=child(e,"voters");
        check(!votes.contains(actor.toString()),"You have already voted.");
        var c=e.getCompound("choices").getCompound(choice);
        check(c.hasUUID("player") && !c.getBoolean("withdrawn") && eligible(c.getUUID("player"),subject,local),"Invalid candidate.");
        if (!local) {
            var locks=child(root,"lastBallot");
            var lock=locks.getCompound(actor.toString());
            check(lock.getLong("until")<=e.getLong("started") || subject.toString().equals(lock.getString("nation")),"You have voted in an overlapping national election.");
            persistDeposit(server,subject,local,e,actor,choice,box);
            lock.putLong("until",e.getLong("end")); lock.putString("nation",subject.toString()); locks.put(actor.toString(),lock);
        }
        if(local) persistDeposit(server,subject,true,e,actor,choice,box);
        votes.putBoolean(actor.toString(),true);
        c.putInt("votes",c.getInt("votes")+1); world.politicalDataChanged();
    }
    private void persistDeposit(MinecraftServer server,UUID subject,boolean local,CompoundTag e,UUID actor,String choice,UUID box) {
        var pending=e.getCompound("pending").copy(); pending.remove(actor.toString());
        var boxes=e.getCompound("boxes").copy(); String key=box.toString(); boxes.putInt(key,boxes.getInt(key)+1);
        BallotCheckpoint.record(server,world,subject,local,e,actor,choice,pending,boxes);
        e.put("pending",pending); e.put("boxes",boxes);
    }
    private void openVoting(MinecraftServer server,UUID subject,boolean local,CompoundTag state,CompoundTag e,long now) {
        var roll=new CompoundTag();
        for (UUID voter:world.playerTowns.keySet()) {
            if (!eligible(voter,subject,local)) continue;
            if (singleParty(state)) {
                var p=membership(state,voter);
                if (p==null || !p.getString("id").equals(state.getString("ruling"))) continue;
            }
            if(e.getLong("end")-root.getCompound(local?"townJoined":"joined").getLong(voter.toString())<PoliticsConfig.RESIDENCE.get()*HOUR) continue;
            if(PoliticsConfig.PLAY.get()>0) {
                var online=server.getPlayerList().getPlayer(voter);
                int ticks=online==null?root.getCompound("playtime").getInt(voter.toString()):
                        online.getStats().getValue(Stats.CUSTOM.get(Stats.PLAY_TIME));
                if (ticks<PoliticsConfig.PLAY.get()*72000L) continue;
            }
            roll.putBoolean(voter.toString(),true);
        }
        // Freeze locked party identity & logo snapshots on all choices the moment voting opens!
        CompoundTag choicesToLock = e.getCompound("choices");
        for (String cid : choicesToLock.getAllKeys()) {
            CompoundTag ch = choicesToLock.getCompound(cid);
            snapshotPartyIntoChoice(state, ch, ch.getString("party"), true);
        }
        e.put("roll",roll); e.putString("phase","VOTING_OPEN");
        e.putLong("end",e.getLong("end")+PoliticsConfig.VOTE.get()*HOUR);
    }
    void advance(MinecraftServer server,UUID subject,boolean local,CompoundTag s,long now) {
        // Also advance parliamentary seat election if active
        if (!local && s.contains("parliamentElection")) {
            var pe = s.getCompound("parliamentElection");
            if (!"PAUSED".equals(pe.getString("phase")) && now >= pe.getLong("end")) {
                if ("NOMINATIONS_OPEN".equals(pe.getString("phase")) && !pe.getCompound("choices").isEmpty()) {
                    openVoting(server, subject, false, s, pe, now);
                    if (now >= pe.getLong("end")) finishParliamentary(server, subject, s, pe, now);
                } else {
                    finishParliamentary(server, subject, s, pe, now);
                }
                world.setDirty();
                server.overworld().getDataStorage().save();
            }
        }
        var e=s.getCompound("election");
        boolean defer=!local && !PoliticsConfig.WAR.get() && world.wars.isNationInOngoingWar(subject);
        if(defer && s.contains("election") && !e.getString("phase").equals("PAUSED")) {
            e.putString("warPhase",e.getString("phase")); e.putLong("remaining",Math.max(0,e.getLong("end")-now));
            e.putString("phase","PAUSED"); world.setDirty(); return;
        }
        if(!defer && e.contains("warPhase")) {
            e.putString("phase",e.getString("warPhase")); e.remove("warPhase"); e.putLong("end",now+e.getLong("remaining"));
            world.setDirty();
        }
        if (!s.contains("election")) {
            if(s.getLong("next")<=0 || now<s.getLong("next") || s.hasUUID("pendingMayor")) return;
            if (!local) {
                if (!PoliticsConfig.WAR.get() && world.wars.isNationInOngoingWar(subject)) return;
                if (singleParty(s) && s.getString("ruling").isEmpty()) return;
                ElectionKind kind = singleParty(s) ? ElectionKind.INTERNAL_PARTY : ElectionKind.EXECUTIVE;
                if (!ElectionPolicyResolver.isElectionAllowed(world, subject, kind)) return;
            }
            start(s,now);
        } else {
            if("PAUSED".equals(e.getString("phase")) || now<e.getLong("end")) return;
            if(e.getString("phase").equals("NOMINATIONS_OPEN") && !e.getCompound("choices").isEmpty()) {
                openVoting(server,subject,local,s,e,now);
                if(now>=e.getLong("end")) finish(server,subject,local,s,e,now);
            } else finish(server,subject,local,s,e,now);
        }
        world.setDirty();
        server.overworld().getDataStorage().save();
    }
    public static void recover(MinecraftServer server) { BallotCheckpoint.recover(server,WorldRegistry.get(server)); }
    private void finish(MinecraftServer server,UUID subject,boolean local,CompoundTag s,CompoundTag e,long now) {
        var choices=e.getCompound("choices");
        int best=0;
        List<String> winners=new ArrayList<>();
        for(String id:choices.getAllKeys().stream().sorted().toList()) {
            var c=choices.getCompound(id);
            if(c.getBoolean("withdrawn") || !eligible(c.getUUID("player"),subject,local)) continue;
            int votes=c.getInt("votes");
            if(votes<=0 || votes<best) continue;
            if(votes>best) winners.clear();
            best=votes; winners.add(id);
        }
        if(winners.size()>1 && PoliticsConfig.RUNOFF_ENABLED.get() && !e.getBoolean("runoff")) {
            archive(s,e,"TIED",now);
            var finalists=new CompoundTag();
            for(String id:winners) {
                var copy=choices.getCompound(id).copy(); copy.remove("votes"); finalists.put(id,copy);
            }
            e.put("choices",finalists); e.remove("voters"); e.remove("pending"); e.remove("boxes"); e.putBoolean("runoff",true);
            e.putUUID("id",UUID.randomUUID()); e.putLong("end",now+PoliticsConfig.RUNOFF.get()*HOUR);
            return;
        }
        String result=winners.size()==1?"COMPLETED":"REPEAT";
        Map<String, String> winnerPartyMeta = Map.of();
        if(winners.size()==1) {
            var c=choices.getCompound(winners.get(0));
            UUID winner=c.getUUID("player");
            e.putString("winner",c.getString("label"));
            winnerPartyMeta = snapshotMapFromChoice(c);
            if (!c.getString("party").isEmpty()) {
                e.putString("winnerPartyId", c.getString("party"));
                e.putString("winnerPartyLogoHash", c.getString("partyLogoHash"));
                e.putString("winnerPartyColor", c.getString("partyColor"));
            }
            if(local) {
                s.remove("pendingMayor");
                var town=world.getTownById(subject).orElseThrow();
                if(!winner.equals(town.mayor())) {
                    if(world.territoryLocations(subject).isEmpty()) world.transferMayor(town.mayor(),winner);
                    else { s.putUUID("pendingMayor",winner); result="TRANSFER_PENDING"; }
                }
            } else {
                String prevRuling = s.getString("ruling");
                String prevIdeo = s.getString("ideology");
                s.putUUID("executive",winner);
                s.putLong("installed",now);
                String party=c.getString("party");
                String nextRuling = s.getCompound("parties").contains(party)?party:"";
                s.putString("ruling",nextRuling);
                if(singleParty(s)) s.getCompound("parties").getCompound(party).putUUID("leader",winner);
                if(PoliticsConfig.PARTY_IDEOLOGY.get() && !c.getString("ideology").isBlank()) s.putString("ideology",c.getString("ideology"));
                NationalModifierEngine.invalidate(subject);
                if (!Objects.equals(prevRuling, nextRuling) && !nextRuling.isBlank()) {
                    world.getNationById(subject).ifPresent(nat ->
                            ChronicleService.onRulingPartyChanged(world, nat, partyName(subject, prevRuling), partyName(subject, nextRuling), nextRuling, winner));
                }
                if (PoliticsConfig.PARTY_IDEOLOGY.get() && !c.getString("ideology").isBlank() && !Objects.equals(prevIdeo, c.getString("ideology"))) {
                    world.getNationById(subject).ifPresent(nat ->
                            ChronicleService.onIdeologyChanged(world, nat, prevIdeo, c.getString("ideology"), s.getString("government"), s.getString("government"), winner));
                }
            }
        }
        archive(s,e,result,now); s.remove("election");
        if (winners.size() == 1) {
            String winLabel = e.getString("winner");
            UUID elecId = e.hasUUID("id") ? e.getUUID("id") : UUID.randomUUID();
            if (local) {
                final Map<String, String> metaRef = winnerPartyMeta;
                world.getTownById(subject).ifPresent(t -> dev.zeorez.historicalnations.chronicle.ChronicleService.onElectionConcluded(
                        world, world.getTownNation(t.id()).orElse(null), t, "Municipal Election",
                        winLabel + " won the municipal election of " + t.name() + ".", "mun_elec:" + elecId, metaRef));
            } else {
                final Map<String, String> metaRef = winnerPartyMeta;
                world.getNationById(subject).ifPresent(n -> dev.zeorez.historicalnations.chronicle.ChronicleService.onElectionConcluded(
                        world, n, null, "Executive Election",
                        winLabel + " won the national executive election of " + n.name() + ".", "nat_elec:" + elecId, metaRef));
            }
        }
        if (!local) {
            Government g = government(subject);
            ElectionKind kind = singleParty(s) ? ElectionKind.INTERNAL_PARTY : ElectionKind.EXECUTIVE;
            boolean keepSchedule = g != null && ElectionPolicyResolver.isElectionAllowed(world, subject, kind);
            int termDays = PoliticsConfig.TERM.get();
            NationPoliticalState st = politicalState(subject);
            String termOpt = st.activePolicies.get(PolicyDomain.TERM_DURATION);
            if (termOpt != null) termDays = PoliticalReformService.parseTermOptionDays(termOpt);
            s.putLong("next", keepSchedule ? now + (winners.size() == 1 ? 24L * termDays : PoliticsConfig.RUNOFF.get()) * HOUR : 0L);
        } else {
            s.putLong("next",now+(winners.size()==1?24L*PoliticsConfig.TERM.get():PoliticsConfig.RUNOFF.get())*HOUR);
        }
        if(server!=null) for(ServerPlayer player:server.getPlayerList().getPlayers())
            if(eligible(player.getUUID(),subject,local)) player.sendSystemMessage(net.minecraft.network.chat.Component.literal("Election: "+result+" "+e.getString("winner")));
    }
    static void archive(CompoundTag s,CompoundTag e,String result,long now) {
        var record=new CompoundTag();
        record.putString("status",result); record.putLong("date",now); record.putString("winner",e.getString("winner"));
        if (!e.getString("winnerPartyId").isEmpty()) {
            record.putString("winnerPartyId", e.getString("winnerPartyId"));
            record.putString("winnerPartyLogoHash", e.getString("winnerPartyLogoHash"));
            record.putString("winnerPartyColor", e.getString("winnerPartyColor"));
        }
        record.putInt("voted",e.getCompound("voters").size()); record.putInt("eligible",e.getCompound("roll").size());
        record.put("boxes",e.getCompound("boxes").copy());
        record.put("choices",e.getCompound("choices").copy());
        var history=child(s,"history"); history.put(e.getUUID("id").toString(),record);
        s.putString("latest",e.getUUID("id").toString());
    }
    public static void tick(TickEvent.ServerTickEvent event) {
        if(event.phase!=TickEvent.Phase.END || event.getServer().getTickCount()%100!=0 || !PoliticsConfig.ENABLED.get() || !PoliticsConfig.ELECTIONS.get()) return;
        var book=WorldRegistry.get(event.getServer()).politics;
        long now=System.currentTimeMillis();
        for(String group:List.of("offices","municipal")) {
            boolean local=group.equals("municipal");
            if(local && !PoliticsConfig.LOCAL.get()) continue;
            var states=book.root.getCompound(group);
            for(String id:states.getAllKeys()) book.advance(event.getServer(),UUID.fromString(id),local,states.getCompound(id),now);
        }
    }
}
