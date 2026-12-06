package dev.zeorez.historicalnations.compat.create;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * Duck-typed interface implemented by Contraption via ContraptionSecurityMixin
 * to carry verified HNC contraption owner metadata across assembly, movement, and disassembly.
 */
public interface ContraptionOwnerAccess {
    @Nullable
    UUID hnc$getOwnerId();

    void hnc$setOwnerId(@Nullable UUID ownerId);
}
