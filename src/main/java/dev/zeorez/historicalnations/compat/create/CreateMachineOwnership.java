package dev.zeorez.historicalnations.compat.create;

import dev.zeorez.historicalnations.api.ParcelView;
import dev.zeorez.historicalnations.property.PropertyBook;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;

import javax.annotation.Nullable;
import java.util.Optional;
import java.util.UUID;

/**
 * Stores and resolves HNC ownership metadata on Create BlockEntities without altering
 * Create's own serialization format (stored inside Forge's standard BlockEntity persistentData
 * compound under "HncIndustry").
 *
 * Historical placement ownership NEVER overrides current parcel/quarter/factory/war permissions:
 * callers always validate the resolved owner UUID against live HNC permissions.
 */
public final class CreateMachineOwnership {
    public static final String TAG_ROOT = "HncIndustry";
    public static final String TAG_OWNER = "Owner";
    public static final String TAG_TOWN = "Town";
    public static final String TAG_PARCEL = "Parcel";
    public static final String TAG_FACTORY = "Factory";
    public static final String TAG_PLACED_AT = "PlacedAt";

    public static final UUID CREATE_FALLBACK_FAKE_PLAYER = UUID.fromString("9e2faded-cafe-4ec2-c314-dad129ae971d");

    private CreateMachineOwnership() {}

    public static boolean isRealActor(@Nullable UUID actorId) {
        return actorId != null && !CREATE_FALLBACK_FAKE_PLAYER.equals(actorId);
    }

    public static void stampPlacement(
            ServerLevel level,
            BlockPos pos,
            BlockEntity be,
            UUID ownerId,
            @Nullable UUID factoryId
    ) {
        if (be == null || !isRealActor(ownerId)) return;
        CompoundTag root = be.getPersistentData().getCompound(TAG_ROOT);
        root.putUUID(TAG_OWNER, ownerId);
        root.putLong(TAG_PLACED_AT, System.currentTimeMillis());
        Optional<ParcelView> parcel = PropertyBook.effectiveParcel(level.getServer(), level.dimension().location(), pos);
        if (parcel.isPresent()) {
            root.putUUID(TAG_TOWN, parcel.get().town());
            root.putUUID(TAG_PARCEL, parcel.get().id());
        } else {
            root.remove(TAG_TOWN);
            root.remove(TAG_PARCEL);
        }
        if (factoryId != null) {
            root.putUUID(TAG_FACTORY, factoryId);
        }
        be.getPersistentData().put(TAG_ROOT, root);
        be.setChanged();
    }

    public static void updateFactoryLink(BlockEntity be, @Nullable UUID factoryId) {
        if (be == null) return;
        CompoundTag root = be.getPersistentData().getCompound(TAG_ROOT);
        if (factoryId != null) {
            root.putUUID(TAG_FACTORY, factoryId);
        } else {
            root.remove(TAG_FACTORY);
        }
        be.getPersistentData().put(TAG_ROOT, root);
        be.setChanged();
    }

    @Nullable
    public static UUID readStampedOwner(@Nullable BlockEntity be) {
        if (be == null) return null;
        CompoundTag persistent = be.getPersistentData();
        if (persistent.contains(TAG_ROOT, Tag.TAG_COMPOUND)) {
            CompoundTag root = persistent.getCompound(TAG_ROOT);
            if (root.hasUUID(TAG_OWNER)) {
                UUID id = root.getUUID(TAG_OWNER);
                if (isRealActor(id)) return id;
            }
        }
        return null;
    }

    /**
     * Resolves the real player/operator UUID associated with a Create BlockEntity:
     * 1. HNC's "HncIndustry.Owner" tag on BlockEntity.getPersistentData()
     * 2. Create's own "Owner" UUID saved by DeployerBlockEntity / AdvancementBehaviour
     * 3. Note: Legacy unowned blocks inside owned parcels do NOT automatically inherit the parcel
     *    owner unless explicitly revalidated by the parcel owner or an admin (Stage 6 rule:
     *    "Sahibi güvenilir biçimde belirlenemeyen eski makineler için genel yetki muafiyeti oluşturma").
     */
    @Nullable
    public static UUID resolveOwner(ServerLevel level, BlockPos pos, @Nullable BlockEntity be) {
        BlockEntity targetBe = be != null ? be : (level.isLoaded(pos) ? level.getBlockEntity(pos) : null);
        if (targetBe == null) return null;

        UUID stamped = readStampedOwner(targetBe);
        if (stamped != null) {
            return stamped;
        }

        CompoundTag persistent = targetBe.getPersistentData();
        CompoundTag hncRoot = persistent.getCompound(TAG_ROOT);
        if (hncRoot.getBoolean("LegacyChecked")) {
            return null;
        }
        hncRoot.putBoolean("LegacyChecked", true);
        persistent.put(TAG_ROOT, hncRoot);

        // One-time check of Create's own saved NBT ("Owner" from DeployerBlockEntity or AdvancementBehaviour)
        CompoundTag saved = targetBe.saveWithoutMetadata();
        if (saved.hasUUID("Owner")) {
            UUID createOwner = saved.getUUID("Owner");
            if (isRealActor(createOwner)) {
                stampPlacement(level, pos, targetBe, createOwner, null);
                return createOwner;
            }
        }
        return null;
    }
}
