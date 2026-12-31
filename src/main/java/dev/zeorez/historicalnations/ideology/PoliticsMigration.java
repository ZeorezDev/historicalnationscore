package dev.zeorez.historicalnations.ideology;

import com.mojang.logging.LogUtils;
import dev.zeorez.historicalnations.core.Politics;
import dev.zeorez.historicalnations.core.WorldRegistry;
import dev.zeorez.historicalnations.ideology.IdeologyModels.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import org.slf4j.Logger;

import java.util.UUID;

/**
 * Explicit, versioned, strictly non-destructive save migration for existing Historical Nations Core
 * political data (v12.x / v13.x / v14.2.x -> Ideology Overhaul Schema v2).
 *
 * Guarantees:
 * - NEVER deletes nations, parties, party logos/colors, election ballots, election history,
 *   parliament seats, laws, territories, or economy records.
 * - Idempotent across repeated restarts.
 */
public final class PoliticsMigration {
    private static final Logger LOG = LogUtils.getLogger();
    public static final int CURRENT_SCHEMA_VERSION = 2;

    private PoliticsMigration() {}

    /**
     * Upgrades {@code politicsRoot} in-place from legacy schema (0/1) to schema v2.
     * Returns true if any migration mutation was performed.
     */
    public static boolean migrateIfNeeded(WorldRegistry world, CompoundTag politicsRoot) {
        if (politicsRoot == null) return false;
        int version = politicsRoot.contains("PoliticsSchemaVersion", Tag.TAG_INT)
                ? politicsRoot.getInt("PoliticsSchemaVersion") : 0;
        if (version >= CURRENT_SCHEMA_VERSION) return false;

        int migratedNations = 0;
        CompoundTag offices = politicsRoot.getCompound("offices");
        CompoundTag states = politicsRoot.contains("ideologyStates", Tag.TAG_COMPOUND)
                ? politicsRoot.getCompound("ideologyStates") : new CompoundTag();

        for (String nationKey : offices.getAllKeys()) {
            UUID nationId;
            try { nationId = UUID.fromString(nationKey); } catch (Exception e) { continue; }
            CompoundTag office = offices.getCompound(nationKey);

            // Preserve existing government & ideology cleanly; default missing ideology to NON_ALIGNED
            String rawIdeo = office.getString("ideology");
            if (rawIdeo == null || rawIdeo.isBlank() || !IdeologyRegistry.exists(rawIdeo)) {
                rawIdeo = "NON_ALIGNED";
                if (office.contains("government")) {
                    office.putString("ideology", rawIdeo);
                }
            }
            Politics.Government gov = null;
            if (!office.getString("government").isBlank()) {
                try { gov = Politics.Government.valueOf(office.getString("government")); } catch (Exception ignored) {}
            }

            if (!states.contains(nationKey, Tag.TAG_COMPOUND)) {
                IdeologyDefinition def = IdeologyRegistry.get(rawIdeo);
                NationPoliticalState st = new NationPoliticalState();
                st.nationId = nationId;
                st.schemaVersion = CURRENT_SCHEMA_VERSION;
                st.economicModel = def != null ? def.defaultEconomicModel() : EconomicModel.MIXED_ECONOMY;
                PoliticalReformService.applyDefaultPoliciesFor(st, gov, def);
                // Preserve existing parliamentary citizenship policy if present
                if (world != null) {
                    var parl = world.parliaments.getByNation(nationId);
                    if (parl != null && parl.citizenshipPolicy != null) {
                        st.activePolicies.put(PolicyDomain.CITIZENSHIP_POLICY, parl.citizenshipPolicy.name());
                    }
                }
                states.put(nationKey, st.save());
                migratedNations++;
            }
        }

        politicsRoot.put("ideologyStates", states);
        politicsRoot.putInt("PoliticsSchemaVersion", CURRENT_SCHEMA_VERSION);
        LOG.info("Migrated Historical Nations Politics NBT from schema v{} to v{} ({} nation records initialized; all legacy records preserved).",
                version, CURRENT_SCHEMA_VERSION, migratedNations);
        return true;
    }
}
