package dev.zeorez.historicalnations.population;

import dev.zeorez.historicalnations.property.PropertyBook;
import dev.zeorez.historicalnations.api.ParcelView;
import dev.zeorez.historicalnations.core.WorldRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.properties.BedPart;
import java.util.UUID;
import static dev.zeorez.historicalnations.population.PopulationData.*;

final class PopulationSites {
    static Site site(ServerLevel level, BlockPos pos) {
        return new Site(level.dimension().location().toString(),pos.asLong());
    }
    static boolean authorized(ServerLevel level, BlockPos pos, Designation d) {
        var land=PropertyBook.effectiveParcel(level.getServer(),level.dimension().location(),pos).orElse(null);
        if(land==null || !land.id().equals(d.parcel()) || !land.town().equals(d.town())) return false;
        var world=WorldRegistry.get(level.getServer());
        if (d.use() == Use.BED) {
            return dev.zeorez.historicalnations.property.PropertyBridge.canDesignateBed(
                    world, land.town(), land.id(), land.owner(), land.type(), d.author());
        }
        var town=world.getTownById(land.town()).orElse(null);
        return town!=null && d.author().equals(land.owner()==null ? town.mayor() : land.owner());
    }
    static boolean safe(ServerLevel level, BlockPos pos) {
        var floor=level.getBlockState(pos.below());
        return level.getWorldBorder().isWithinBounds(pos) && level.isEmptyBlock(pos) && level.isEmptyBlock(pos.above())
            && floor.isFaceSturdy(level,pos.below(),Direction.UP) && !floor.is(Blocks.MAGMA_BLOCK)
            && !floor.is(Blocks.CAMPFIRE) && !floor.is(Blocks.SOUL_CAMPFIRE) && !floor.is(Blocks.CACTUS);
    }
    static boolean valid(ServerLevel level, Site site, Designation d) {
        BlockPos pos=site.pos();
        if(!level.hasChunkAt(pos) || !authorized(level,pos,d)) return false;
        var state=level.getBlockState(pos);
        return switch(d.use()) {
            case FOOD -> state.is(Blocks.BARREL) && level.getBlockEntity(pos) instanceof Container
                    || state.is(Blocks.CHEST) && level.getBlockEntity(pos) instanceof Container;
            case ARRIVAL, MEETING -> safe(level,pos);
            case BED -> {
                if(!(state.getBlock() instanceof BedBlock) || state.getValue(BedBlock.PART)!=BedPart.HEAD) yield false;
                var facing=state.getValue(BedBlock.FACING);
                var foot=pos.relative(facing.getOpposite());
                if(!level.hasChunkAt(foot) || !authorized(level,foot,d)) yield false;
                var other=level.getBlockState(foot);
                yield other.is(state.getBlock()) && other.getValue(BedBlock.PART)==BedPart.FOOT
                        && other.getValue(BedBlock.FACING)==facing && level.isEmptyBlock(pos.above())
                        && level.isEmptyBlock(foot.above());
            }
        };
    }
    static boolean designate(ServerLevel level, BlockPos pos, UUID actor, Use use, boolean remove, boolean quarter) {
        var state=level.getBlockState(pos);
        if(use==Use.BED && state.getBlock() instanceof BedBlock && state.getValue(BedBlock.PART)==BedPart.FOOT)
            pos=pos.relative(state.getValue(BedBlock.FACING));
        if(!level.hasChunkAt(pos)) return false;
        ParcelView land=PropertyBook.effectiveParcel(level.getServer(),level.dimension().location(),pos).orElse(null);
        if(land==null || use==Use.BED && quarter!=!land.boxes().isEmpty()) return false;
        var d=new Designation(land.town(),land.id(),actor,use);
        var site=site(level,pos);
        if(!authorized(level,pos,d)) return false;
        var data=PopulationData.get(level.getServer());
        var old=data.sites.get(site);
        if(remove) {
            if(old==null || old.use()!=use) return false;
            var resident=data.citizens.get(data.residents.get(site));
            if(resident!=null && level.getEntity(resident.entity) instanceof net.minecraft.world.entity.npc.Villager v)
                v.getBrain().eraseMemory(net.minecraft.world.entity.ai.memory.MemoryModuleType.HOME);
            data.removeSite(site); WorldRegistry.get(level.getServer()).demographicsChanged();
            return true;
        }
        if(old!=null || !valid(level,site,d)) return false;
        if(use==Use.BED && (!land.type().equals("RESIDENTIAL") && !land.type().equals("APARTMENT") && !land.type().equals("INN")
                || level.getBlockState(pos).getValue(BedBlock.OCCUPIED))) return false;
        if(use!=Use.BED && !WorldRegistry.get(level.getServer()).getTownById(land.town()).orElseThrow().mayor().equals(actor)) return false;
        if(use==Use.MEETING && !land.type().equals("PUBLIC")) return false;
        if(use==Use.FOOD) {
            long currentDepots = data.sites.values().stream()
                    .filter(existing -> existing.town().equals(land.town()) && existing.use()==Use.FOOD).count();
            int maxDepots = PopulationService.maxFoodDepotsForTown(WorldRegistry.get(level.getServer()), land.town());
            if(currentDepots >= maxDepots) return false;
        }
        if(use==Use.ARRIVAL || use==Use.MEETING)
            data.sites.entrySet().removeIf(e->e.getValue().town().equals(land.town()) && e.getValue().use()==use);
        data.sites.put(site,d); WorldRegistry.get(level.getServer()).demographicsChanged();
        data.setDirty();
        return true;
    }
}
