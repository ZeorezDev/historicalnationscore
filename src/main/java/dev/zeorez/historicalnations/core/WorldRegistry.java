package dev.zeorez.historicalnations.core;

import dev.zeorez.historicalnations.api.HistoricalNationsApi;
import dev.zeorez.historicalnations.api.Town;
import dev.zeorez.historicalnations.api.Nation;
import dev.zeorez.historicalnations.map.NationPalette;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

import java.text.Normalizer;
import java.util.*;
import java.util.regex.Pattern;

/** One registry per save, accessed exclusively on its logical server thread. */
public final class WorldRegistry extends SavedData implements HistoricalNationsApi {
    public final dev.zeorez.historicalnations.property.PropertyBook properties =
            new dev.zeorez.historicalnations.property.PropertyBook(this);
    public final dev.zeorez.historicalnations.property.PropertyMarketBook propertyMarket =
            new dev.zeorez.historicalnations.property.PropertyMarketBook(this);
    public final dev.zeorez.historicalnations.property.JusticeBook justice =
            new dev.zeorez.historicalnations.property.JusticeBook(this);
    public final dev.zeorez.historicalnations.war.WarBook wars =
            new dev.zeorez.historicalnations.war.WarBook(this);
    public final dev.zeorez.historicalnations.shop.ShopBook shops =
            new dev.zeorez.historicalnations.shop.ShopBook(this);
    public final Politics politics = new Politics(this);
    public UUID leader(Nation nation) { return politics.executive(nation); }
    public final Map<UUID,String> townFlags = new HashMap<>(), nationFlags = new HashMap<>();
    public boolean canEditFlag(UUID actor, UUID owner, boolean national) {
        return national ? getNationById(owner).map(n -> actor.equals(leader(n))).orElse(false)
                : getTownById(owner).map(t -> actor.equals(t.mayor())).orElse(false);
    }
    PoliticalPanel.Counts directoryCounts;
    Map<UUID, Integer> ownedTerritoryCounts;
    final Map<UUID, List<CityEvaluation>> evaluations = new HashMap<>();

    public CityEvaluation evaluation(UUID town) {
        var history = evaluations.get(town);
        return history == null || history.isEmpty() ? null : history.get(history.size() - 1);
    }

    public int townLevel(UUID town) {
        CityEvaluation review = evaluation(town);
        return review == null ? 1 : Math.max(1, Math.min(5, review.draft().level()));
    }

    public int townClaimLimit(UUID town) {
        return dev.zeorez.historicalnations.TerritoryConfig.claimLimitForLevel(townLevel(town));
    }

    public int ownedTerritoryCount(UUID owner) {
        if (owner == null) return 0;
        if (ownedTerritoryCounts == null) {
            Map<UUID, Integer> counts = new HashMap<>();
            for (Territory t : territories.values()) {
                counts.merge(t.owner(), 1, Integer::sum);
            }
            ownedTerritoryCounts = counts;
        }
        return ownedTerritoryCounts.getOrDefault(owner, 0);
    }

    public int opacTownClaimBonus(UUID playerId) {
        if (playerId == null) return 0;
        if (dev.zeorez.historicalnations.TerritoryConfig.SPEC.isLoaded()
                && !dev.zeorez.historicalnations.TerritoryConfig.GRANT_TOWN_CLAIM_CAPACITY_IN_OPAC.get()) {
            return 0;
        }
        int ownedTownClaims = ownedTerritoryCount(playerId);
        Town town = getPlayerTown(playerId).orElse(null);
        if (town != null && playerId.equals(town.mayor())) {
            return Math.max(townClaimLimit(town.id()), ownedTownClaims);
        }
        if (dev.zeorez.historicalnations.integration.TerritoryHooks.isInFoundingClaim(playerId)) {
            return Math.max(dev.zeorez.historicalnations.TerritoryConfig.claimLimitForLevel(1), ownedTownClaims);
        }
        return ownedTownClaims;
    }

    public void evaluate(net.minecraft.server.level.ServerPlayer player, UUID town, int revision, CityEvaluation.Draft draft) {
        if (!player.hasPermissions(4)) throw new RuleViolation("city_permission");
        if (!towns.containsKey(town)) throw new RuleViolation("unknown_town");
        draft.validate();
        var history = evaluations.computeIfAbsent(town, key -> new ArrayList<>());
        if (revision != history.size()) throw new RuleViolation("city_conflict");
        history.add(new CityEvaluation(player.getUUID(), System.currentTimeMillis(), draft));
        super.setDirty();
        Town evalTown = towns.get(town);
        if (evalTown != null) {
            var eval = history.get(history.size() - 1);
            dev.zeorez.historicalnations.chronicle.ChronicleService.onCityEvaluated(
                    this, evalTown, "Level " + eval.draft().level(), eval.draft().total(), player.getUUID());
        }
        dev.zeorez.historicalnations.map.PoliticalMapServer.get(player.server).evaluationChanged(town, draft);
        dev.zeorez.historicalnations.gui.PanelNetwork.refreshTown(player.server, town);
    }
    private boolean mapDirty = true;
    UUID mapId = UUID.randomUUID();
    @Override
    public void setDirty() {
        directoryCounts = null;
        ownedTerritoryCounts = null;
        mapDirty = true;
        dev.zeorez.historicalnations.industry.IndustryBridge.invalidatePermissions();
        dev.zeorez.historicalnations.property.TerritoryNotifier.invalidateCache();
        super.setDirty();
    }
    public final dev.zeorez.historicalnations.industry.FactoryRegistry industry = new dev.zeorez.historicalnations.industry.FactoryRegistry(this);
    public final dev.zeorez.historicalnations.agriculture.AgricultureBook agriculture = new dev.zeorez.historicalnations.agriculture.AgricultureBook(this);
    public void industryChanged() { super.setDirty(); }
    public final dev.zeorez.historicalnations.parliament.ParliamentBook parliaments = new dev.zeorez.historicalnations.parliament.ParliamentBook(this);
    public final dev.zeorez.historicalnations.chronicle.ChronicleBook chronicle = new dev.zeorez.historicalnations.chronicle.ChronicleBook(this);
    public void politicalDataChanged() { super.setDirty(); }
    public int getNationTariffBps(UUID nationId) { return trade.tariff(nationId); }
    public void setNationTariffByLaw(UUID nationId, int bps) { trade.setTariffByLaw(nationId, bps); }
    public void setNationEmbargoByLaw(UUID nationId, UUID targetId, boolean add) { trade.setEmbargoByLaw(nationId, targetId, add); }
    public boolean isNationEmbargoed(UUID nationId, UUID targetId) { return trade.bans(nationId).contains(targetId); }
    public String officialNationCurrency(UUID nationId) { return ledger.market.official(nationId); }
    public long nationTreasuryBalance(UUID nationId, String currency) {
        String code = (currency == null || currency.isBlank()) ? ledger.market.official(nationId) : ledger.currency(currency);
        return ledger.balance(Ledger.Account.nation(nationId).in(code));
    }

    public int nationInflationBps(UUID nationId) {
        if (nationId == null || ledger.locked() || !nations.containsKey(nationId)) return 0;
        var bank = ledger.market.banks.get(nationId);
        return bank == null ? 0 : (int) Math.max(-100_000L, Math.min(100_000L, bank.inflation));
    }
    /** Strictly transfers funds from an existing Nation Treasury balance without minting currency. */
    public void transferNationBudget(UUID nationId, UUID recipientId, boolean recipientIsTown, long amount, String currency, String actor, String reason) {
        require(amount > 0, "bad_amount");
        String code = (currency == null || currency.isBlank()) ? ledger.market.official(nationId) : ledger.currency(currency);
        Ledger.Account from = Ledger.Account.nation(nationId).in(code);
        Ledger.Account to = (recipientIsTown ? Ledger.Account.town(recipientId) : Ledger.Account.player(recipientId)).in(code);
        ledger.post(from, to, amount, actor, reason);
    }

    public enum AccountKind { PLAYER, TOWN, NATION, ESCROW, COLLECTIVE }

    public long accountBalance(AccountKind kind, UUID id, String currency) {
        require(kind != null && id != null, "bad_amount");
        String code = (currency == null || currency.isBlank())
                ? (kind == AccountKind.NATION ? ledger.market.official(id)
                : (kind == AccountKind.TOWN ? officialTownCurrency(id) : dev.zeorez.historicalnations.api.EconomyApi.REFERENCE))
                : ledger.currency(currency);
        Ledger.Account acc = toLedgerAccount(kind, id, code);
        return ledger.balance(acc);
    }

    private Ledger.Account toLedgerAccount(AccountKind kind, UUID id, String code) {
        return switch (kind) {
            case PLAYER -> Ledger.Account.player(id).in(code);
            case TOWN -> Ledger.Account.town(id).in(code);
            case NATION -> Ledger.Account.nation(id).in(code);
            case ESCROW -> Ledger.Account.escrow(id).in(code);
            case COLLECTIVE -> Ledger.Account.collective(id).in(code);
        };
    }

    /**
     * Strictly transfers existing currency balances between Player, Town, Nation, Escrow, or Collective accounts
     * with full ledger validation and audit history. Never permits minting or burning (null endpoints rejected).
     */
    public void transferFunds(AccountKind fromKind, UUID fromId, AccountKind toKind, UUID toId,
                              long amount, String currency, String actor, String reason) {
        require(fromKind != null && toKind != null && fromId != null && toId != null, "bad_amount");
        require(amount > 0, "bad_amount");
        if (fromKind == AccountKind.TOWN) require(towns.containsKey(fromId), "unknown_town");
        if (toKind == AccountKind.TOWN) require(towns.containsKey(toId), "unknown_town");
        if (fromKind == AccountKind.NATION) require(nations.containsKey(fromId), "unknown_nation");
        if (toKind == AccountKind.NATION) require(nations.containsKey(toId), "unknown_nation");
        String code;
        if (currency == null || currency.isBlank()) {
            code = switch (fromKind) {
                case NATION -> ledger.market.official(fromId);
                case TOWN -> officialTownCurrency(fromId);
                default -> dev.zeorez.historicalnations.api.EconomyApi.REFERENCE;
            };
        } else {
            code = ledger.currency(currency);
        }
        Ledger.Account from = toLedgerAccount(fromKind, fromId, code);
        Ledger.Account to = toLedgerAccount(toKind, toId, code);
        ledger.post(from, to, amount, actor == null ? "system" : actor, reason == null ? "transfer" : reason);
    }

    /** Strictly deducts real currency to the treasury sink (never mints currency). */
    public void chargeTreasurySink(AccountKind fromKind, UUID fromId, long amount, String currency, String actor, String reason) {
        require(fromKind != null && fromId != null && amount > 0, "bad_amount");
        String code = (currency == null || currency.isBlank())
                ? (fromKind == AccountKind.NATION ? ledger.market.official(fromId)
                : (fromKind == AccountKind.TOWN ? officialTownCurrency(fromId) : dev.zeorez.historicalnations.api.EconomyApi.REFERENCE))
                : ledger.currency(currency);
        Ledger.Account from = toLedgerAccount(fromKind, fromId, code);
        ledger.post(from, null, amount, actor == null ? "system" : actor, reason == null ? "upkeep" : reason);
    }

    public List<String> registeredCurrencies() {
        List<String> out = new ArrayList<>();
        out.add(dev.zeorez.historicalnations.api.EconomyApi.REFERENCE);
        if (!ledger.locked()) {
            for (String code : ledger.market.currencies.keySet()) {
                if (code != null && !code.isBlank() && !out.contains(code)) {
                    out.add(code);
                }
            }
        }
        return out;
    }
    public UUID mapId() { return mapId; }
    public void demographicsChanged() { mapDirty = true; }
    public boolean consumeMapDirty() {
        if (!mapDirty) return false;
        mapDirty = false;
        return true;
    }
    final Ledger ledger = new Ledger(this);
    final TradeBook trade = new TradeBook(this);
    static final String FILE = "historical_nations";
    private static final Pattern NAME = Pattern.compile("[\\p{L}\\p{N}][\\p{L}\\p{M}\\p{N} _-]{0,31}");
    final Map<UUID, Town> towns = new LinkedHashMap<>();
    final Map<UUID, Nation> nations = new LinkedHashMap<>();
    final Map<UUID, Integer> nationColors = new HashMap<>();
    final Map<Travel.Target, Travel.Policy> travelPolicies = new HashMap<>();
    final Map<UUID, SpawnPoint> townSpawns = new HashMap<>();
    final Map<UUID, SpawnPoint> nationSpawns = new HashMap<>();
    final Map<UUID, NotificationPrefs> notificationPrefs = new HashMap<>();

    public record NotificationPrefs(boolean borderTitles, boolean ignorePlots, boolean ignoreQuarters) {
        public static final NotificationPrefs DEFAULT = new NotificationPrefs(true, false, false);
    }

    public NotificationPrefs notificationPrefs(UUID playerId) {
        return playerId == null ? NotificationPrefs.DEFAULT : notificationPrefs.getOrDefault(playerId, NotificationPrefs.DEFAULT);
    }

    public void setNotificationPrefs(UUID playerId, NotificationPrefs prefs) {
        if (playerId == null) return;
        if (prefs == null || prefs.equals(NotificationPrefs.DEFAULT)) notificationPrefs.remove(playerId);
        else notificationPrefs.put(playerId, prefs);
        super.setDirty();
    }

    /** Returns the town's genuine homeblock chunk (town spawn chunk, or earliest founding territory chunk). */
    public Territory.Location townHomeblock(UUID townId) {
        if (townId == null) return null;
        SpawnPoint sp = townSpawns.get(townId);
        if (sp != null) {
            Territory.Location spLoc = sp.chunkLocation();
            Territory t = territories.get(spLoc);
            if (t != null && townId.equals(t.town())) return spLoc;
        }
        for (var entry : territories.entrySet()) {
            if (townId.equals(entry.getValue().town())) return entry.getKey();
        }
        return null;
    }
    final Map<UUID, UUID> deputies = new HashMap<>();
    final Map<UUID, String> descriptions = new HashMap<>();
    final Map<UUID, UUID> playerTowns = new HashMap<>();
    final Map<UUID, UUID> townNations = new HashMap<>();
    final Set<Invitation> townInvites = new LinkedHashSet<>();
    final Set<Invitation> nationInvites = new LinkedHashSet<>();
    final Map<Territory.Location, Territory> territories = new LinkedHashMap<>();

    public Territory territory(Territory.Location location) {
        return territories.get(location);
    }

    public List<Territory.Location> territoryLocations(UUID town) {
        return territories.entrySet().stream().filter(e -> e.getValue().town().equals(town))
                .map(Map.Entry::getKey).toList();
    }

    public Set<Territory.Location> territoryLocations() {
        return Set.copyOf(territories.keySet());
    }

    public void link(Territory.Location location, Territory territory) {
        require(territories.putIfAbsent(location, territory) == null, "land_occupied");
        properties.add(location);
        dev.zeorez.historicalnations.chronicle.ChronicleService.onTerritoryLinked(this, location, territory, false);
        setDirty();
    }

    public void unlink(Territory.Location location) {
        Territory removed = territories.remove(location);
        if (removed != null) {
            properties.remove(location);
            dev.zeorez.historicalnations.chronicle.ChronicleService.onTerritoryUnlinked(this, location, removed);
            for (var shop : shops.inChunk(location)) {
                if (shop.status == dev.zeorez.historicalnations.shop.ShopModels.ShopStatus.ACTIVE) {
                    shop.status = dev.zeorez.historicalnations.shop.ShopModels.ShopStatus.EVACUATING;
                    shop.bumpRevision();
                }
            }
            setDirty();
        }
    }

    /** Atomically replaces HNC territory ownership during verified wartime annexation while keeping plots/quarters intact. */
    public void replaceTerritoryForAnnexation(Territory.Location location, Territory newTerritory) {
        Territory old = territories.put(location, newTerritory);
        if (old != null && !old.town().equals(newTerritory.town())) {
            SpawnPoint tsp = townSpawns.get(old.town());
            if (tsp != null && tsp.chunkLocation().equals(location)) {
                townSpawns.remove(old.town());
            }
            getTownNation(old.town()).ifPresent(oldNat -> {
                SpawnPoint nsp = nationSpawns.get(oldNat.id());
                if (nsp != null && nsp.chunkLocation().equals(location)) {
                    nationSpawns.remove(oldNat.id());
                }
            });
            for (var shop : List.copyOf(shops.inChunk(location))) {
                shop.townId = newTerritory.town();
                shops.reindex(shop);
                if (!getPlayerTown(shop.ownerId).map(t -> t.id().equals(newTerritory.town())).orElse(false)
                        && shop.status == dev.zeorez.historicalnations.shop.ShopModels.ShopStatus.ACTIVE) {
                    shop.status = dev.zeorez.historicalnations.shop.ShopModels.ShopStatus.EVACUATING;
                    shop.bumpRevision();
                }
            }
            dev.zeorez.historicalnations.industry.IndustryBridge.onChunkPropertyChanged(null, this, location);
            dev.zeorez.historicalnations.agriculture.AgricultureBridge.onChunkPropertyChanged(null, this, location);
            dev.zeorez.historicalnations.property.PropertyBridge.onTerritoryAnnexed(this, location, old.town(), newTerritory.town());
        }
        dev.zeorez.historicalnations.chronicle.ChronicleService.onTerritoryLinked(this, location, newTerritory, true);
        setDirty();
    }

    record Invitation(UUID issuer, UUID recipient) {}

    public static WorldRegistry get(MinecraftServer server) {
        if (!server.isSameThread()) throw new IllegalStateException("Access requires the server thread");
        return server.overworld().getDataStorage().computeIfAbsent(RegistryStorage::load, WorldRegistry::new, FILE);
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        return RegistryStorage.save(this, tag);
    }

    static String cleanName(String name) {
        String clean = Normalizer.normalize(name.strip(), Normalizer.Form.NFC);
        require(NAME.matcher(clean).matches(), "invalid_name");
        return clean;
    }

    public Optional<Town> getTownById(UUID id) { return Optional.ofNullable(towns.get(id)); }
    public Optional<Nation> getNationById(UUID id) { return Optional.ofNullable(nations.get(id)); }
    public Optional<Town> getPlayerTown(UUID player) { return getTownById(playerTowns.get(player)); }
    public Optional<Nation> getTownNation(UUID town) { return getNationById(townNations.get(town)); }
    public Optional<Nation> getPlayerNation(UUID player) { return getTownNation(playerTowns.get(player)); }
    public boolean isTownMayor(UUID player) {
        return getPlayerTown(player).map(t -> t.mayor().equals(player)).orElse(false);
    }
    public boolean isNationLeader(UUID player) {
        return getPlayerNation(player).map(n -> player.equals(leader(n))).orElse(false);
    }
    public boolean isPlayerCitizenOfNation(UUID player, UUID nation) {
        return getPlayerNation(player).map(n -> n.id().equals(nation)).orElse(false);
    }
    public List<Town> getNationTowns(UUID nation) {
        return towns.values().stream().filter(t -> nation != null && nation.equals(townNations.get(t.id()))).toList();
    }
    public List<UUID> members(UUID town) {
        return playerTowns.entrySet().stream().filter(e -> e.getValue().equals(town)).map(Map.Entry::getKey).sorted().toList();
    }
    public List<Town> towns() { return List.copyOf(towns.values()); }
    public List<Nation> nations() { return List.copyOf(nations.values()); }
    public Optional<Town> findTown(String name) {
        return towns.values().stream().filter(t -> t.name().equalsIgnoreCase(name)).findFirst();
    }
    Optional<Nation> findNation(String name) {
        return nations.values().stream().filter(n -> n.name().equalsIgnoreCase(name)).findFirst();
    }
    public Town namedTown(String name) {
        return findTown(townName(name)).orElseThrow(() -> new RuleViolation("unknown_town"));
    }
    public Nation namedNation(String name) {
        return findNation(cleanName(name)).orElseThrow(() -> new RuleViolation("unknown_nation"));
    }
    public Town home(UUID player) {
        return getPlayerTown(player).orElseThrow(() -> new RuleViolation("no_town"));
    }
    public Nation country(UUID player) {
        return getPlayerNation(player).orElseThrow(() -> new RuleViolation("no_nation"));
    }
    private Town mayorTown(UUID player) {
        Town town = home(player);
        require(town.mayor().equals(player), "mayor_only");
        return town;
    }
    Nation ledNation(UUID player) {
        Nation nation = country(player);
        require(isNationLeader(player), "leader_only");
        return nation;
    }

    public String officialTownCurrency(UUID town) { return ledger.market.official(townNations.get(town)); }

    final Map<Integer,UUID> settlementTowns = new HashMap<>();
    public UUID linkedTown(int settlement) { return settlementTowns.get(settlement); }

    public int settlementOf(UUID town){
        return settlementTowns.entrySet().stream().filter(e->e.getValue().equals(town)).mapToInt(Map.Entry::getKey).findFirst().orElse(0);
    }

    public void linkSettlement(net.minecraft.server.level.ServerPlayer admin,UUID town,int settlement) {
        require(admin.hasPermissions(4),"city_permission");
        require(settlement>0 && towns.containsKey(town) && !settlementTowns.containsValue(town)
                && settlementTowns.putIfAbsent(settlement,town)==null,"geo_duplicate");
        setDirty();
    }

    public void correctSettlement(net.minecraft.server.level.ServerPlayer admin,UUID town,int settlement) {
        require(admin.hasPermissions(4),"city_permission");
        require(towns.containsKey(town) && settlement>0,"unknown_town");
        var owner=settlementTowns.get(settlement);
        require(owner==null || owner.equals(town),"geo_duplicate");
        settlementTowns.values().removeIf(town::equals);
        settlementTowns.put(settlement,town);
        setDirty();
    }

    public void applySettlementName(net.minecraft.server.level.ServerPlayer admin,int settlement) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        require(admin.hasPermissions(4),"city_permission");
        var city=dev.zeorez.historicalnations.geography.Geography.get(admin.server).atlas().byId(settlement);
        var town=towns.get(linkedTown(settlement));
        require(city!=null && town!=null,"unknown_town");
        String name=townName(dev.zeorez.historicalnations.geography.Geography.display(city));
        if(findTown(name).filter(t->!t.id().equals(town.id())).isPresent()) name+=" ("+city.country()+" "+settlement+")";
        require(findTown(name).filter(t->!t.id().equals(town.id())).isEmpty(),"name_taken");
        towns.put(town.id(),new Town(town.id(),name,town.mayor()));
        setDirty();
    }

    static String townName(String name) {
        String clean = Normalizer.normalize(name.strip(), Normalizer.Form.NFC);
        require(!clean.isEmpty() && clean.length()<=240 && clean.chars().noneMatch(Character::isISOControl),"invalid_name");
        return clean;
    }

    public String checkCreateTown(UUID actor, String name) {
        require(!playerTowns.containsKey(actor), "already_citizen");
        String clean = townName(name);
        require(findTown(clean).isEmpty(), "name_taken");
        return clean;
    }

    public Town createTown(UUID actor, String name) {
        throw new RuleViolation("geo_names_locked");
    }

    public Town createTownWithTerritory(UUID townId, UUID actor, dev.zeorez.historicalnations.geography.Geography.Founding founding, Territory.Location location, Territory territory) {
        String name = founding.name();
        require(!settlementTowns.containsKey(founding.id()),"geo_duplicate");
        String clean = checkCreateTown(actor, name);
        require(!towns.containsKey(townId), "name_taken");
        require(!territories.containsKey(location), "land_occupied");
        Town town = new Town(townId, clean, actor);
        towns.put(town.id(), town);
        travelPolicies.put(new Travel.Target(false,town.id()),Travel.initial(false));
        joinTown(actor, town);
        territories.put(location, territory);
        properties.add(location);
        settlementTowns.put(founding.id(),townId);
        dev.zeorez.historicalnations.chronicle.ChronicleService.onTownFounded(this, town, actor, location);
        setDirty();
        return town;
    }
    private void joinTown(UUID player, Town town) {
        playerTowns.put(player, town.id());
        politics.joined(player);
        Politics.child(politics.root,"townJoined").putLong(player.toString(),System.currentTimeMillis());
        townInvites.removeIf(i -> i.recipient().equals(player));
        setDirty();
    }
    public UUID deputy(UUID town) { return deputies.get(town); }
    public String description(UUID town) { return descriptions.getOrDefault(town, ""); }
    public SpawnPoint townSpawn(UUID town) { return town == null ? null : townSpawns.get(town); }
    public SpawnPoint nationSpawn(UUID nation) { return nation == null ? null : nationSpawns.get(nation); }

    public void putTownSpawn(UUID townId, SpawnPoint spawn) {
        require(towns.containsKey(townId), "unknown_town");
        if (spawn == null) townSpawns.remove(townId);
        else townSpawns.put(townId, spawn);
        setDirty();
    }

    public void putNationSpawn(UUID nationId, SpawnPoint spawn) {
        require(nations.containsKey(nationId), "unknown_nation");
        if (spawn == null) nationSpawns.remove(nationId);
        else nationSpawns.put(nationId, spawn);
        setDirty();
    }

    /** The actor's town, if they are its mayor or deputy. */
    public Town administration(UUID actor) {
        Town town = home(actor);
        require(town.mayor().equals(actor) || actor.equals(deputy(town.id())), "mayor_only");
        return town;
    }

    public void appoint(UUID actor, UUID target) {
        Town town = mayorTown(actor);
        if (target == null) deputies.remove(town.id());
        else {
            require(!target.equals(actor) && town.id().equals(playerTowns.get(target)), "invalid_successor");
            deputies.put(town.id(), target);
        }
        setDirty();
    }

    public void describe(UUID actor, String text) {
        Town town = administration(actor);
        require(text.length() <= 256 && text.chars().noneMatch(Character::isISOControl), "invalid_text");
        if (text.isBlank()) descriptions.remove(town.id());
        else descriptions.put(town.id(), text.strip());
        setDirty();
    }

    public void kick(UUID actor, UUID target) {
        Town town = administration(actor);
        require(!actor.equals(target) && town.id().equals(playerTowns.get(target))
                && !target.equals(town.mayor()), "invalid_successor");
        leaveTown(target);
    }

    public Town invitePlayer(UUID actor, UUID target) {
        Town town = administration(actor);
        require(!playerTowns.containsKey(target), "already_citizen");
        require(!justice.isOutlaw(town.id(), target), "outlaw_invite");
        UUID nid = townNations.get(town.id());
        if (nid != null) {
            var parl = parliaments.getByNation(nid);
            if (parl != null && parl.citizenshipPolicy == dev.zeorez.historicalnations.parliament.ParliamentModels.CitizenshipPolicy.CLOSED) {
                throw new RuleViolation("citizenship_closed");
            }
        }
        require(townInvites.add(new Invitation(town.id(), target)), "already_invited");
        setDirty();
        return town;
    }
    public void withdrawInvitation(UUID town, UUID player) {
        if (townInvites.remove(new Invitation(town, player))) setDirty();
    }
    public void answerTown(UUID actor, Town town, boolean accept) {
        require(!playerTowns.containsKey(actor), "already_citizen");
        require(townInvites.remove(new Invitation(town.id(), actor)), "no_invitation");
        if (accept) joinTown(actor, town);
        setDirty();
    }
    public void transferMayor(UUID actor, UUID successor) {
        Town town = mayorTown(actor);
        require(!actor.equals(successor) && town.id().equals(playerTowns.get(successor)), "invalid_successor");
        require(territoryLocations(town.id()).isEmpty(), "land_transfer");
        deputies.remove(town.id(), successor);
        Town updated = new Town(town.id(), town.name(), successor);
        towns.put(town.id(), updated);
        dev.zeorez.historicalnations.chronicle.ChronicleService.onMayorChanged(this, updated, actor, successor);
        setDirty();
    }
    public void leaveTown(UUID actor) {
        Town town = home(actor);
        require(!town.mayor().equals(actor), "transfer_first");
        require(!wars.isTownInOngoingWar(town.id()), "in_active_war");
        deputies.remove(town.id(), actor);
        properties.depart(actor);
        for (var shop : shops.byOwner(actor)) {
            if (shop.townId.equals(town.id()) && shop.status == dev.zeorez.historicalnations.shop.ShopModels.ShopStatus.ACTIVE) {
                shop.status = dev.zeorez.historicalnations.shop.ShopModels.ShopStatus.EVACUATING;
                shop.bumpRevision();
            }
        }
        politics.leftTown(actor,town.id());
        politics.departed(actor,townNations.get(town.id()));
        playerTowns.remove(actor);
        setDirty();
    }
    public Town checkDisband(UUID actor) {
        Town town = mayorTown(actor);
        require(!wars.isTownInOngoingWar(town.id()), "in_active_war");
        requireNonCapital(town);
        ledger.checkClose(Ledger.Account.town(town.id()), actor);
        return town;
    }
    public void disbandTown(UUID actor) {
        Town town = checkDisband(actor);
        require(territoryLocations(town.id()).isEmpty(), "land_remaining");
        Nation formerNation = getTownNation(town.id()).orElse(null);
        ledger.close(Ledger.Account.town(town.id()), actor);
        deputies.remove(town.id());
        descriptions.remove(town.id());
        townSpawns.remove(town.id());
        properties.disband(town.id());
        justice.disband(town.id());
        shops.onTownDisbanded(town.id());
        wars.onTownDisbanded(town.id());
        agriculture.removeTownRecords(town.id());
        members(town.id()).forEach(p -> politics.departed(p,townNations.get(town.id())));
        politics.root.getCompound("municipal").remove(town.id().toString());
        politics.root.getCompound("stations").remove(town.id().toString());
        towns.remove(town.id());
        townFlags.remove(town.id());
        settlementTowns.values().removeIf(town.id()::equals);
        travelPolicies.remove(new Travel.Target(false,town.id()));
        evaluations.remove(town.id());
        members(town.id()).forEach(properties::depart);
        playerTowns.values().removeIf(town.id()::equals);
        townNations.remove(town.id());
        townInvites.removeIf(i -> i.issuer().equals(town.id()));
        nationInvites.removeIf(i -> i.recipient().equals(town.id()));
        dev.zeorez.historicalnations.chronicle.ChronicleService.onTownDisbanded(
                this, town, actor, formerNation != null ? formerNation.id() : null, formerNation != null ? formerNation.name() : "");
        setDirty();
    }

    public String checkCreateNation(UUID actor, String name) {
        Town town = mayorTown(actor);
        require(!townNations.containsKey(town.id()), "already_in_nation");
        require(!wars.isTownInOngoingWar(town.id()), "in_active_war");
        String clean = cleanName(name);
        require(findNation(clean).isEmpty(), "name_taken");
        ledger.available();
        return clean;
    }

    public Nation createNation(UUID actor, String name) {
        String clean = checkCreateNation(actor, name);
        Town town = mayorTown(actor);
        UUID id = UUID.randomUUID();
        Nation nation = new Nation(id, clean, town.id());
        nations.put(nation.id(), nation);
        travelPolicies.put(new Travel.Target(true,nation.id()),Travel.initial(true));
        nationColors.put(nation.id(), NationPalette.pickDistinct(nationColors.values(), nation.id()));
        ledger.market.bank(nation.id());
        joinNation(town, nation);
        dev.zeorez.historicalnations.chronicle.ChronicleService.onNationFounded(this, nation, town, actor);
        return nation;
    }

    public int nationColor(UUID nationId) {
        if (nationId == null) return NationPalette.INDEPENDENT_COLOR;
        return nationColors.getOrDefault(nationId, NationPalette.INDEPENDENT_COLOR);
    }

    public void setNationColor(UUID actor, int rgb) {
        Nation nation = ledNation(actor);
        nationColors.put(nation.id(), rgb & 0xFFFFFF);
        dev.zeorez.historicalnations.chronicle.ChronicleService.onNationColorChanged(this, nation, rgb & 0xFFFFFF);
        setDirty();
    }

    public Town renameTown(UUID actor, String newName) {
        throw new RuleViolation("geo_names_locked");
    }

    public Nation renameNation(UUID actor, String newName) {
        Nation nation = ledNation(actor);
        String clean = cleanName(newName);
        require(findNation(clean).map(n -> n.id().equals(nation.id())).orElse(true), "name_taken");
        Nation updated = new Nation(nation.id(), clean, nation.capitalTown());
        nations.put(nation.id(), updated);
        dev.zeorez.historicalnations.chronicle.ChronicleService.onNationRenamed(this, updated, nation.name(), clean, actor);
        setDirty();
        return updated;
    }

    public Nation setCapital(UUID actor, String townName) {
        Nation nation = ledNation(actor);
        Town target = namedTown(townName);
        require(nation.id().equals(townNations.get(target.id())), "not_member_town");
        Town oldCap = towns.get(nation.capitalTown());
        Nation updated = new Nation(nation.id(), nation.name(), target.id());
        nations.put(nation.id(), updated);
        wars.ongoingWarsOfNation(nation.id()).forEach(w -> w.peaceDraft.resetApprovals());
        dev.zeorez.historicalnations.chronicle.ChronicleService.onCapitalChanged(this, updated, oldCap, target, actor);
        setDirty();
        return updated;
    }
    private void joinNation(Town town, Nation nation) {
        UUID prev = townNations.put(town.id(), nation.id());
        members(town.id()).forEach(politics::joined);
        nationInvites.removeIf(i -> i.recipient().equals(town.id()));
        dev.zeorez.historicalnations.industry.IndustryBridge.onTownNationChanged(null, this, town.id(), prev, nation.id());
        dev.zeorez.historicalnations.agriculture.AgricultureBridge.onTownNationChanged(null, this, town.id(), prev, nation.id());
        setDirty();
    }
    public Nation inviteTown(UUID actor, Town target) {
        Nation nation = country(actor);
        require(dev.zeorez.historicalnations.parliament.GovernmentAuthority.canManageInterior(this, nation, actor), "leader_only");
        require(!wars.isNationInOngoingWar(nation.id()), "in_active_war");
        require(!townNations.containsKey(target.id()), "already_in_nation");
        require(nationInvites.add(new Invitation(nation.id(), target.id())), "already_invited");
        setDirty();
        return nation;
    }
    public void answerNation(UUID actor, Nation nation, boolean accept) {
        Town town = mayorTown(actor);
        require(!townNations.containsKey(town.id()), "already_in_nation");
        if (accept) {
            require(!wars.isNationInOngoingWar(nation.id()), "in_active_war");
            require(!wars.isTownInOngoingWar(town.id()), "in_active_war");
        }
        require(nationInvites.remove(new Invitation(nation.id(), town.id())), "no_invitation");
        if (accept) {
            joinNation(town, nation);
            dev.zeorez.historicalnations.chronicle.ChronicleService.onTownJoinedNation(this, town, nation);
        }
        setDirty();
    }
    private void requireNonCapital(Town town) {
        require(getTownNation(town.id()).map(n -> !n.capitalTown().equals(town.id())).orElse(true), "capital");
    }
    public void leaveNation(UUID actor) {
        Town town = mayorTown(actor);
        Nation nation = country(actor);
        require(!wars.isNationInOngoingWar(nation.id()), "in_active_war");
        requireNonCapital(town);
        members(town.id()).forEach(p -> politics.departed(p,nation.id()));
        townNations.remove(town.id());
        dev.zeorez.historicalnations.industry.IndustryBridge.onTownNationChanged(null, this, town.id(), nation.id(), null);
        dev.zeorez.historicalnations.agriculture.AgricultureBridge.onTownNationChanged(null, this, town.id(), nation.id(), null);
        dev.zeorez.historicalnations.chronicle.ChronicleService.onTownLeftNation(this, town, nation);
        setDirty();
    }
    public void disbandNation(UUID actor) {
        Nation nation = ledNation(actor);
        require(!wars.isNationInOngoingWar(nation.id()), "in_active_war");
        trade.available();
        ledger.close(Ledger.Account.nation(nation.id()), actor);
        trade.disband(nation.id());
        wars.onNationDisbanded(nation.id());
        politics.removeNationState(nation.id());
        parliaments.removeNation(nation.id());
        nations.remove(nation.id());
        nationFlags.remove(nation.id());
        travelPolicies.remove(new Travel.Target(true,nation.id()));
        nationColors.remove(nation.id());
        nationSpawns.remove(nation.id());
        List<UUID> affectedTowns = townNations.entrySet().stream()
                .filter(e -> nation.id().equals(e.getValue()))
                .map(Map.Entry::getKey)
                .toList();
        townNations.values().removeIf(nation.id()::equals);
        for (UUID tid : affectedTowns) {
            dev.zeorez.historicalnations.industry.IndustryBridge.onTownNationChanged(null, this, tid, nation.id(), null);
            dev.zeorez.historicalnations.agriculture.AgricultureBridge.onTownNationChanged(null, this, tid, nation.id(), null);
        }
        agriculture.removeNationRecords(nation.id());
        nationInvites.removeIf(i -> i.issuer().equals(nation.id()));
        dev.zeorez.historicalnations.chronicle.ChronicleService.onNationDisbanded(this, nation, actor);
        setDirty();
    }

    /** Proposes or accepts a mutual diplomatic alliance between actor's nation and target nation. */
    public boolean allyNation(UUID actor, Nation target) {
        Nation own = country(actor);
        require(dev.zeorez.historicalnations.parliament.GovernmentAuthority.canManageDiplomacy(this, own, actor), "leader_only");
        require(!own.id().equals(target.id()), "same_nation");
        require(wars.findOngoingWarBetween(own.id(), target.id(), false).isEmpty(), "at_war");
        if (!wars.areAllied(own.id(), target.id())) {
            int baseCap = PoliticsConfig.baseMaxAlliancesPerNation();
            if (baseCap > 0) {
                var ownDef = dev.zeorez.historicalnations.ideology.IdeologyRegistry.getExact(politics.stateIdeology(own.id()));
                double flex = dev.zeorez.historicalnations.ideology.NationalModifierEngine.get(this, own.id())
                        .value(dev.zeorez.historicalnations.ideology.ModifierType.DIPLOMATIC_FLEXIBILITY);
                int slotDelta = ownDef != null ? ownDef.maxAllianceSlotDelta() : 0;
                int maxAllies = Math.max(1, (int) Math.round((baseCap + slotDelta) * (1.0 + flex)));
                require(wars.alliesOf(own.id()).size() < maxAllies, "alliance_limit_reached");
            }
            if (PoliticsConfig.enforceIdeologicalAllianceRestrictions()) {
                var ownDef = dev.zeorez.historicalnations.ideology.IdeologyRegistry.getExact(politics.stateIdeology(own.id()));
                var targetDef = dev.zeorez.historicalnations.ideology.IdeologyRegistry.getExact(politics.stateIdeology(target.id()));
                if (ownDef != null && targetDef != null && !ownDef.id().equals(targetDef.id())) {
                    if (ownDef.hostileIdeologyGroups().contains(targetDef.diplomaticGroup())
                            || targetDef.hostileIdeologyGroups().contains(ownDef.diplomaticGroup())) {
                        throw new RuleViolation("ideology_diplomacy_restricted");
                    }
                }
            }
        }
        boolean formed = wars.proposeOrAcceptAlliance(own.id(), target.id());
        if (formed) {
            dev.zeorez.historicalnations.chronicle.ChronicleService.onAllianceChanged(this, own, target, true, actor);
        }
        return formed;
    }

    /** Dissolves an alliance or pending alliance offer between actor's nation and target nation. */
    public void unallyNation(UUID actor, Nation target) {
        Nation own = country(actor);
        require(dev.zeorez.historicalnations.parliament.GovernmentAuthority.canManageDiplomacy(this, own, actor), "leader_only");
        require(!own.id().equals(target.id()), "same_nation");
        boolean wasAllied = wars.areAllied(own.id(), target.id());
        require(wars.removeAlliance(own.id(), target.id()), "not_allied");
        if (wasAllied) {
            dev.zeorez.historicalnations.chronicle.ChronicleService.onAllianceChanged(this, own, target, false, actor);
        }
    }

    // --- Shop Economy, Currency, Embargo & Tariff Bridges ---

    public boolean isLedgerLocked() {
        return ledger.locked();
    }

    public String resolveCurrencyCode(String code) {
        return ledger.currency(code);
    }

    public boolean isRegisteredCurrency(String code) {
        if (code == null || ledger.locked()) return false;
        return ledger.market.currencies.containsKey(code.toUpperCase(Locale.ROOT));
    }

    public List<String> registeredCurrencyCodes() {
        if (ledger.locked()) return List.of(dev.zeorez.historicalnations.api.EconomyApi.REFERENCE);
        return List.copyOf(ledger.market.currencies.keySet());
    }

    public long playerWalletBalance(UUID playerId, String currency) {
        return ledger.balance(Ledger.Account.player(playerId).in(ledger.currency(currency)));
    }

    public boolean isTradeEmbargoed(UUID nationA, UUID nationB) {
        if (nationA == null || nationB == null || nationA.equals(nationB)) return false;
        trade.available();
        return trade.bans(nationA).contains(nationB) || trade.bans(nationB).contains(nationA);
    }

    public int importTariffBps(UUID originNation, UUID destinationNation) {
        if (originNation == null || destinationNation == null || originNation.equals(destinationNation)) return 0;
        trade.available();
        return trade.effectiveDutyRate(originNation, destinationNation);
    }

    public void checkShopCurrencyTrade(
            boolean sellShop,
            UUID customerId,
            UUID ownerId,
            UUID shopTownId,
            UUID importingNationId,
            String currency,
            long grossPrice,
            long townTax,
            long customsDuty,
            long netOwnerRevenue,
            long netCustomerPayout
    ) {
        String code = ledger.currency(currency);
        var customerAcc = Ledger.Account.player(customerId).in(code);
        var ownerAcc = Ledger.Account.player(ownerId).in(code);
        var townAcc = Ledger.Account.town(shopTownId).in(code);
        var nationAcc = importingNationId == null ? null : Ledger.Account.nation(importingNationId).in(code);

        if (sellShop) {
            long totalBuyerCost = Math.addExact(grossPrice, customsDuty);
            require(ledger.balance(customerAcc) >= totalBuyerCost, "insufficient_funds");
            if (netOwnerRevenue > 0) ledger.checkTransfer(customerAcc, ownerAcc, netOwnerRevenue);
            if (townTax > 0) {
                require(towns.containsKey(shopTownId), "unknown_town");
                ledger.checkTransfer(customerAcc, townAcc, townTax);
            }
            if (customsDuty > 0) {
                require(nationAcc != null && nations.containsKey(importingNationId), "unknown_nation");
                ledger.checkTransfer(customerAcc, nationAcc, customsDuty);
            }
        } else {
            require(ledger.balance(ownerAcc) >= grossPrice, "shop_no_funds");
            if (netCustomerPayout > 0) ledger.checkTransfer(ownerAcc, customerAcc, netCustomerPayout);
            if (townTax > 0) {
                require(towns.containsKey(shopTownId), "unknown_town");
                ledger.checkTransfer(ownerAcc, townAcc, townTax);
            }
            if (customsDuty > 0) {
                require(nationAcc != null && nations.containsKey(importingNationId), "unknown_nation");
                ledger.checkTransfer(ownerAcc, nationAcc, customsDuty);
            }
        }
    }

    public void settleShopCurrencyTrade(
            UUID txId,
            UUID shopId,
            boolean sellShop,
            UUID customerId,
            UUID ownerId,
            UUID shopTownId,
            UUID sellerNationId,
            UUID buyerNationId,
            UUID importingNationId,
            net.minecraft.world.item.ItemStack product,
            int totalItems,
            String currency,
            long grossPrice,
            long townTax,
            long customsDuty,
            long netOwnerRevenue,
            long netCustomerPayout
    ) {
        checkShopCurrencyTrade(sellShop, customerId, ownerId, shopTownId, importingNationId,
                currency, grossPrice, townTax, customsDuty, netOwnerRevenue, netCustomerPayout);
        executeShopLedgerPostings(txId, shopId, sellShop, customerId, ownerId, shopTownId,
                sellerNationId, buyerNationId, importingNationId, product, totalItems,
                currency, grossPrice, townTax, customsDuty, netOwnerRevenue, netCustomerPayout);
    }

    public void replayShopLedgerEntry(
            UUID shopId,
            boolean sellShop,
            UUID customerId,
            UUID ownerId,
            UUID shopTownId,
            UUID sellerNationId,
            UUID buyerNationId,
            UUID importingNationId,
            net.minecraft.world.item.ItemStack product,
            int totalItems,
            String currency,
            long grossPrice,
            long townTax,
            long customsDuty,
            long netOwnerRevenue,
            long netCustomerPayout
    ) {
        executeShopLedgerPostings(UUID.randomUUID(), shopId, sellShop, customerId, ownerId, shopTownId,
                sellerNationId, buyerNationId, importingNationId, product, totalItems,
                currency, grossPrice, townTax, customsDuty, netOwnerRevenue, netCustomerPayout);
    }

    private void executeShopLedgerPostings(
            UUID txId,
            UUID shopId,
            boolean sellShop,
            UUID customerId,
            UUID ownerId,
            UUID shopTownId,
            UUID sellerNationId,
            UUID buyerNationId,
            UUID importingNationId,
            net.minecraft.world.item.ItemStack product,
            int totalItems,
            String currency,
            long grossPrice,
            long townTax,
            long customsDuty,
            long netOwnerRevenue,
            long netCustomerPayout
    ) {
        String code = ledger.currency(currency);
        var customerAcc = Ledger.Account.player(customerId).in(code);
        var ownerAcc = Ledger.Account.player(ownerId).in(code);
        var townAcc = Ledger.Account.town(shopTownId).in(code);
        var nationAcc = importingNationId == null ? null : Ledger.Account.nation(importingNationId).in(code);
        String actor = customerId.toString();

        if (sellShop) {
            if (netOwnerRevenue > 0) ledger.post(customerAcc, ownerAcc, netOwnerRevenue, actor, "shop sale " + shopId);
            if (townTax > 0 && towns.containsKey(shopTownId)) {
                ledger.post(customerAcc, townAcc, townTax, actor, "shop sales tax " + shopId);
            }
            if (customsDuty > 0 && nationAcc != null && nations.containsKey(importingNationId)) {
                ledger.post(customerAcc, nationAcc, customsDuty, actor, "shop import duty " + shopId);
            }
            ledger.market.trade(customerAcc, grossPrice);
            trade.stats.completedShopTrade(txId, sellerNationId, buyerNationId, ownerId, customerId,
                    product, totalItems, grossPrice, customsDuty, code);
        } else {
            if (netCustomerPayout > 0) ledger.post(ownerAcc, customerAcc, netCustomerPayout, actor, "shop purchase " + shopId);
            if (townTax > 0 && towns.containsKey(shopTownId)) {
                ledger.post(ownerAcc, townAcc, townTax, actor, "shop purchase tax " + shopId);
            }
            if (customsDuty > 0 && nationAcc != null && nations.containsKey(importingNationId)) {
                ledger.post(ownerAcc, nationAcc, customsDuty, actor, "shop import duty " + shopId);
            }
            ledger.market.trade(ownerAcc, grossPrice);
            trade.stats.completedShopTrade(txId, buyerNationId, sellerNationId, customerId, ownerId,
                    product, totalItems, grossPrice, customsDuty, code);
        }
    }

    public static void require(boolean condition, String key) {
        if (!condition) throw new RuleViolation(key);
    }
}
