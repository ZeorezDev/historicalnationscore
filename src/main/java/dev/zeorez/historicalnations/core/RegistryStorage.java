package dev.zeorez.historicalnations.core;

import com.mojang.logging.LogUtils;
import dev.zeorez.historicalnations.api.Nation;
import dev.zeorez.historicalnations.api.Town;
import dev.zeorez.historicalnations.map.NationPalette;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import org.slf4j.Logger;

import java.util.*;
import java.util.function.BiConsumer;

final class RegistryStorage {
    private static final Logger LOG = LogUtils.getLogger();

    static CompoundTag save(WorldRegistry registry, CompoundTag root) {
        ListTag towns = new ListTag();
        for (Town town : registry.towns.values()) {
            CompoundTag row = identity(town.id(), town.name());
            if (registry.townFlags.containsKey(town.id())) row.putString("FlagHash", registry.townFlags.get(town.id()));
            row.putUUID("Mayor", town.mayor());
            if (registry.deputy(town.id()) != null) row.putUUID("Deputy", registry.deputy(town.id()));
            row.putString("Description", registry.description(town.id()));
            Travel.policy(registry,new Travel.Target(false,town.id())).save(row);
            if (registry.townSpawn(town.id()) != null) row.put("Spawn", registry.townSpawn(town.id()).save());
            var history = registry.evaluations.get(town.id());
            if (history != null) {
                var reviews = new ListTag();
                history.forEach(review -> reviews.add(review.fields(true)));
                row.put("CityEvaluations", reviews);
            }
            towns.add(row);
        }
        ListTag nations = new ListTag();
        for (Nation nation : registry.nations.values()) {
            CompoundTag row = identity(nation.id(), nation.name());
            if (registry.nationFlags.containsKey(nation.id())) row.putString("FlagHash", registry.nationFlags.get(nation.id()));
            row.putUUID("Capital", nation.capitalTown());
            row.putInt("Color", registry.nationColor(nation.id()));
            Travel.policy(registry,new Travel.Target(true,nation.id())).save(row);
            if (registry.nationSpawn(nation.id()) != null) row.put("Spawn", registry.nationSpawn(nation.id()).save());
            nations.add(row);
        }
        root.putUUID("MapId", registry.mapId);
        root.put("Towns", towns);
        CompoundTag geography = new CompoundTag();
        registry.settlementTowns.forEach((id,town)->geography.putUUID(id.toString(),town));
        root.put("GeographicalSettlements", geography);
        root.put("Nations", nations);
        root.put("Citizens", links(registry.playerTowns));
        root.put("Affiliations", links(registry.townNations));
        root.put("TownInvites", invites(registry.townInvites));
        root.put("NationInvites", invites(registry.nationInvites));
        ListTag territories = new ListTag();
        registry.territories.forEach((location, territory) -> {
            CompoundTag row = link(territory.town(), territory.owner());
            row.putString("Dimension", location.dimension().toString());
            row.putInt("X", location.x());
            row.putInt("Z", location.z());
            row.putInt("SubIndex", territory.subIndex());
            if (territory.paidGold() > 0) row.putInt("PaidGold", territory.paidGold());
            territories.add(row);
        });
        root.put("Territories", territories);
        registry.properties.save(root);
        registry.propertyMarket.save(root);
        registry.justice.save(root);
        root.put("Industry",registry.industry.save(new CompoundTag()));
        registry.agriculture.save(root);
        registry.ledger.save(root);
        registry.trade.save(root);
        registry.wars.save(root);
        registry.shops.save(root);
        root.put("Politics",registry.politics.saveToTag());
        registry.parliaments.save(root);
        registry.chronicle.save(root);
        CompoundTag notifPrefs = new CompoundTag();
        registry.notificationPrefs.forEach((uid, pref) -> {
            CompoundTag row = new CompoundTag();
            row.putBoolean("BorderTitles", pref.borderTitles());
            row.putBoolean("IgnorePlots", pref.ignorePlots());
            row.putBoolean("IgnoreQuarters", pref.ignoreQuarters());
            notifPrefs.put(uid.toString(), row);
        });
        root.put("NotificationPrefs", notifPrefs);
        return root;
    }

    private static CompoundTag identity(UUID id, String name) {
        CompoundTag row = new CompoundTag();
        row.putUUID("Id", id);
        row.putString("Name", name);
        return row;
    }
    private static CompoundTag link(UUID from, UUID to) {
        CompoundTag row = new CompoundTag();
        row.putUUID("From", from);
        row.putUUID("To", to);
        return row;
    }
    private static ListTag links(Map<UUID, UUID> memberships) {
        ListTag list = new ListTag();
        memberships.forEach((from, to) -> list.add(link(from, to)));
        return list;
    }
    private static ListTag invites(Set<WorldRegistry.Invitation> invitations) {
        ListTag list = new ListTag();
        invitations.forEach(i -> list.add(link(i.issuer(), i.recipient())));
        return list;
    }

    static WorldRegistry load(CompoundTag root) {
        WorldRegistry registry = new WorldRegistry();
        boolean missingMapMetadata = false;
        if (root.hasUUID("MapId")) {
            registry.mapId = root.getUUID("MapId");
        } else {
            missingMapMetadata = true;
        }
        // Reserve mayors and capitals before accepting ordinary memberships.
        for (Tag entry : root.getList("Towns", Tag.TAG_COMPOUND)) {
            CompoundTag row = (CompoundTag) entry;
            String name = readName(row);
            if (name == null || !row.hasUUID("Id") || !row.hasUUID("Mayor")) {
                LOG.warn("Skipping incomplete Historical Nations town");
                continue;
            }
            Town town = new Town(row.getUUID("Id"), name, row.getUUID("Mayor"));
            if (registry.towns.containsKey(town.id()) || registry.findTown(name).isPresent()
                    || registry.playerTowns.containsKey(town.mayor())) {
                LOG.warn("Skipping conflicting town {}", town.id());
                continue;
            }
            registry.towns.put(town.id(), town);
            if (dev.zeorez.historicalnations.party.PartyLogoImageProcessor.isValidSha256Hex(row.getString("FlagHash")))
                registry.townFlags.put(town.id(), row.getString("FlagHash"));
            registry.travelPolicies.put(new Travel.Target(false,town.id()),Travel.Policy.load(row));
            for (Tag item : row.getList("CityEvaluations", Tag.TAG_COMPOUND)) {
                var review = CityEvaluation.load((CompoundTag) item);
                registry.evaluations.computeIfAbsent(town.id(), key -> new ArrayList<>()).add(review);
            }
            registry.playerTowns.put(town.mayor(), town.id());
            if (row.contains("Spawn", Tag.TAG_COMPOUND)) {
                SpawnPoint sp = SpawnPoint.load(row.getCompound("Spawn"));
                if (sp != null) registry.townSpawns.put(town.id(), sp);
            }
        }
        var geography = root.getCompound("GeographicalSettlements");
        for (String key : geography.getAllKeys()) {
            if(!geography.hasUUID(key)) continue;
            try {
                int settlement=Integer.parseInt(key);
                UUID town=geography.getUUID(key);
                if(settlement>0 && registry.towns.containsKey(town) && !registry.settlementTowns.containsValue(town))
                    registry.settlementTowns.put(settlement,town);
            } catch(NumberFormatException malformed) {
                LOG.warn("Ignoring invalid geographical settlement ID {}",key);
            }
        }
        for (Tag entry : root.getList("Nations", Tag.TAG_COMPOUND)) {
            CompoundTag row = (CompoundTag) entry;
            String name = readName(row);
            if (name == null || !row.hasUUID("Id") || !row.hasUUID("Capital")) {
                LOG.warn("Skipping incomplete Historical Nations nation");
                continue;
            }
            Nation nation = new Nation(row.getUUID("Id"), name, row.getUUID("Capital"));
            if (registry.nations.containsKey(nation.id()) || registry.findNation(name).isPresent()
                    || !registry.towns.containsKey(nation.capitalTown()) || registry.townNations.containsKey(nation.capitalTown())) {
                LOG.warn("Skipping conflicting or orphaned nation {}", nation.id());
                continue;
            }
            registry.nations.put(nation.id(), nation);
            if (dev.zeorez.historicalnations.party.PartyLogoImageProcessor.isValidSha256Hex(row.getString("FlagHash")))
                registry.nationFlags.put(nation.id(), row.getString("FlagHash"));
            registry.travelPolicies.put(new Travel.Target(true,nation.id()),Travel.Policy.load(row));
            registry.townNations.put(nation.capitalTown(), nation.id());
            if (row.contains("Color", Tag.TAG_INT)) {
                registry.nationColors.put(nation.id(), row.getInt("Color") & 0xFFFFFF);
            } else {
                registry.nationColors.put(nation.id(), NationPalette.pickDistinct(registry.nationColors.values(), nation.id()));
                missingMapMetadata = true;
            }
            if (row.contains("Spawn", Tag.TAG_COMPOUND)) {
                SpawnPoint sp = SpawnPoint.load(row.getCompound("Spawn"));
                if (sp != null) registry.nationSpawns.put(nation.id(), sp);
            }
        }
        readLinks(root, "Citizens", (player, town) -> {
            if (registry.towns.containsKey(town)) registry.playerTowns.putIfAbsent(player, town);
        });
        for (Tag entry : root.getList("Towns", Tag.TAG_COMPOUND)) {
            CompoundTag row = (CompoundTag) entry;
            if (!row.hasUUID("Id") || !registry.towns.containsKey(row.getUUID("Id"))) continue;
            UUID city = row.getUUID("Id");
            if (row.hasUUID("Deputy") && city.equals(registry.playerTowns.get(row.getUUID("Deputy")))
                    && !registry.towns.get(city).mayor().equals(row.getUUID("Deputy")))
                registry.deputies.put(city, row.getUUID("Deputy"));
            String text = row.getString("Description");
            if (!text.isBlank() && text.length() <= 256) registry.descriptions.put(city, text);
        }
        readLinks(root, "Affiliations", (town, nation) -> {
            if (registry.towns.containsKey(town) && registry.nations.containsKey(nation))
                registry.townNations.putIfAbsent(town, nation);
        });
        readLinks(root, "TownInvites", (town, player) -> {
            if (registry.towns.containsKey(town) && !registry.playerTowns.containsKey(player))
                registry.townInvites.add(new WorldRegistry.Invitation(town, player));
        });
        readLinks(root, "NationInvites", (nation, town) -> {
            if (registry.nations.containsKey(nation) && registry.towns.containsKey(town) && !registry.townNations.containsKey(town))
                registry.nationInvites.add(new WorldRegistry.Invitation(nation, town));
        });
        // An absent list is the v0.1.0 format. Conflicting duplicate rows grant no authority.
        Set<Territory.Location> seen = new HashSet<>();
        for (Tag entry : root.getList("Territories", Tag.TAG_COMPOUND)) {
            CompoundTag row = (CompoundTag) entry;
            var dimension = ResourceLocation.tryParse(row.getString("Dimension"));
            if (dimension == null || dimension.getPath().isEmpty() || !row.contains("X", Tag.TAG_INT)
                    || !row.contains("Z", Tag.TAG_INT)) continue;
            var location = new Territory.Location(dimension, row.getInt("X"), row.getInt("Z"));
            if (!seen.add(location)) {
                registry.territories.remove(location);
                LOG.warn("Ignoring duplicate Historical Nations territory {}", location);
                continue;
            }
            if (!row.hasUUID("From") || !row.hasUUID("To") || !row.contains("SubIndex", Tag.TAG_INT)
                    || row.getInt("SubIndex") < 0) continue;
            Town town = registry.towns.get(row.getUUID("From"));
            if (town != null && town.mayor().equals(row.getUUID("To"))) {
                int paidGold = Math.max(0, row.getInt("PaidGold"));
                registry.territories.put(location, new Territory(town.id(), town.mayor(), row.getInt("SubIndex"), paidGold));
            }
        }
        registry.properties.load(root);
        registry.justice.load(root);
        registry.industry.load(root.getCompound("Industry"));
        registry.ledger.load(root);
        registry.trade.load(root);
        registry.wars.load(root);
        registry.shops.load(root);
        registry.parliaments.load(root);
        registry.chronicle.load(root);
        if (registry.politics.loadFromRoot(root.getCompound("Politics"))) {
            missingMapMetadata = true;
        }
        if (registry.agriculture.load(root)) {
            missingMapMetadata = true;
        }
        if (registry.propertyMarket.load(root)) {
            missingMapMetadata = true;
        }
        CompoundTag notifPrefs = root.getCompound("NotificationPrefs");
        for (String key : notifPrefs.getAllKeys()) {
            try {
                UUID uid = UUID.fromString(key);
                CompoundTag row = notifPrefs.getCompound(key);
                boolean bt = !row.contains("BorderTitles") || row.getBoolean("BorderTitles");
                boolean ip = row.getBoolean("IgnorePlots");
                boolean iq = row.getBoolean("IgnoreQuarters");
                registry.notificationPrefs.put(uid, new WorldRegistry.NotificationPrefs(bt, ip, iq));
            } catch (IllegalArgumentException ignored) {}
        }
        if (missingMapMetadata || (!root.contains("Plots") && !registry.territories.isEmpty())) registry.setDirty();
        return registry;
    }

    private static String readName(CompoundTag row) {
        try {
            return row.hasUUID("Mayor") ? WorldRegistry.townName(row.getString("Name")) : WorldRegistry.cleanName(row.getString("Name"));
        } catch (RuleViolation invalidName) {
            return null;
        }
    }
    private static void readLinks(CompoundTag root, String key, BiConsumer<UUID, UUID> accept) {
        for (Tag entry : root.getList(key, Tag.TAG_COMPOUND)) {
            CompoundTag row = (CompoundTag) entry;
            if (row.hasUUID("From") && row.hasUUID("To")) accept.accept(row.getUUID("From"), row.getUUID("To"));
        }
    }
}
