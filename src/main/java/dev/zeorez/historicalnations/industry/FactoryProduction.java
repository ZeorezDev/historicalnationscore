package dev.zeorez.historicalnations.industry;

import dev.zeorez.historicalnations.TerritoryConfig;
import dev.zeorez.historicalnations.api.Nation;
import dev.zeorez.historicalnations.compat.create.CreateProtectionLogic;
import dev.zeorez.historicalnations.core.WorldRegistry;
import dev.zeorez.historicalnations.property.PropertyBook;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.registries.ForgeRegistries;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Verified server-side production recording entry point called strictly at Create 6.0.8
 * recipe completion points. Never counts transport, package unwrapping, or unfinished
 * Sequenced Assembly transitional items.
 */
public final class FactoryProduction {
    private FactoryProduction() {}

    public static void record(BlockEntity machine, ResourceLocation recipe, List<ItemStack> outputs) {
        record(machine, recipe, outputs, null, null);
    }

    public static void record(
            BlockEntity machine,
            @Nullable ResourceLocation recipe,
            List<ItemStack> outputs,
            @Nullable ItemStack primaryInput,
            @Nullable String overrideProcessType
    ) {
        if (machine == null || !(machine.getLevel() instanceof ServerLevel level)) return;
        recordAt(level, machine.getBlockPos(),
                ForgeRegistries.BLOCKS.getKey(machine.getBlockState().getBlock()),
                recipe, outputs, primaryInput, overrideProcessType);
    }

    public static void recordAt(
            ServerLevel level,
            BlockPos machinePos,
            @Nullable ResourceLocation machineBlockId,
            @Nullable ResourceLocation recipe,
            List<ItemStack> outputs,
            @Nullable ItemStack primaryInput,
            @Nullable String overrideProcessType
    ) {
        if (level == null || !level.getServer().isSameThread()
                || !TerritoryConfig.CREATE_INTEGRATION_ENABLED.get()
                || !TerritoryConfig.INDUSTRY_FACTORIES_ENABLED.get()
                || !TerritoryConfig.INDUSTRY_ENABLE_PRODUCTION_TRACKING.get()) {
            return;
        }
        if (outputs == null || outputs.isEmpty()) return;

        // Filter out unfinished Sequenced Assembly transitional items & empty stacks
        Map<String, Long> items = new HashMap<>();
        boolean sawFinishedAssembly = false;
        String assemblyRecipeId = null;
        if (primaryInput != null && primaryInput.hasTag() && primaryInput.getTag().contains("SequencedAssembly")) {
            CompoundTag seqTag = primaryInput.getTag().getCompound("SequencedAssembly");
            if (seqTag.contains("id")) {
                assemblyRecipeId = seqTag.getString("id");
            }
        }

        for (ItemStack stack : outputs) {
            if (stack == null || stack.isEmpty()) continue;
            if (stack.hasTag() && stack.getTag().contains("SequencedAssembly")) {
                // Intermediate step of a Sequenced Assembly recipe — NEVER count as finished output
                continue;
            }
            if (assemblyRecipeId != null) {
                sawFinishedAssembly = true;
            }
            ResourceLocation itemKey = ForgeRegistries.ITEMS.getKey(stack.getItem());
            if (itemKey != null) {
                items.merge(itemKey.toString(), (long) stack.getCount(), Long::sum);
            }
        }
        if (items.isEmpty()) return;

        CreateProtectionLogic.telemetry().onMachineOperated(level, machinePos);

        var parcel = PropertyBook.effectiveParcel(level.getServer(), level.dimension().location(), machinePos).orElse(null);
        if (parcel == null) return;
        var registry = FactoryRegistry.get(level.getServer());
        var factory = registry.at(parcel);
        var data = WorldRegistry.get(level.getServer());
        if (factory == null || !factory.valid(data, parcel)) return;

        String recipeIdStr;
        if (sawFinishedAssembly && assemblyRecipeId != null && !assemblyRecipeId.isBlank()) {
            recipeIdStr = assemblyRecipeId;
        } else if (recipe != null) {
            recipeIdStr = recipe.toString();
        } else {
            recipeIdStr = overrideProcessType != null ? "create:" + overrideProcessType.toLowerCase(java.util.Locale.ROOT) : "create:unknown";
        }

        String machineIdStr = overrideProcessType != null
                ? overrideProcessType
                : (machineBlockId != null ? machineBlockId.toString() : "create:machine");

        registry.record(
                factory,
                recipeIdStr,
                items,
                data.getTownNation(factory.town).map(Nation::id).orElse(null),
                machineIdStr
        );
    }
}
