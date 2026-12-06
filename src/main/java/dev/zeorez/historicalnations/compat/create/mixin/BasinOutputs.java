package dev.zeorez.historicalnations.compat.create.mixin;

import com.simibubi.create.content.processing.basin.BasinBlockEntity;
import com.simibubi.create.content.processing.basin.BasinOperatingBlockEntity;
import dev.zeorez.historicalnations.industry.FactoryProduction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.registries.ForgeRegistries;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.List;

@Mixin(targets = "com.simibubi.create.content.processing.basin.BasinRecipe", remap = false)
abstract class BasinOutputs {
    @Redirect(
            method = "apply(Lcom/simibubi/create/content/processing/basin/BasinBlockEntity;Lnet/minecraft/world/item/crafting/Recipe;Z)Z",
            at = @At(value = "INVOKE", target = "Lcom/simibubi/create/content/processing/basin/BasinBlockEntity;acceptOutputs(Ljava/util/List;Ljava/util/List;Z)Z")
    )
    private static boolean hnc$commit(
            BasinBlockEntity basin,
            List<ItemStack> items,
            List<FluidStack> fluids,
            boolean simulate,
            BasinBlockEntity source,
            Recipe<?> recipe,
            boolean test
    ) {
        boolean accepted = basin.acceptOutputs(items, fluids, simulate);
        if (accepted && !simulate && !test && basin.getLevel() != null) {
            BlockEntity operator = basin.getLevel().getBlockEntity(basin.getBlockPos().above(2));
            BlockEntity attribution = operator instanceof BasinOperatingBlockEntity ? operator : basin;
            ResourceLocation machineKey = ForgeRegistries.BLOCKS.getKey(attribution.getBlockState().getBlock());
            FactoryProduction.record(attribution, recipe.getId(), items, null,
                    machineKey != null ? machineKey.toString() : "create:basin");
        }
        return accepted;
    }
}
