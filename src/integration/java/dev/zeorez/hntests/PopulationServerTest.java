package dev.zeorez.hntests;

import dev.zeorez.historicalnations.core.WorldRegistry;
import dev.zeorez.historicalnations.population.PopulationData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.*;
import net.minecraft.world.Container;
import java.util.UUID;

final class PopulationServerTest {
    static void verify(PrototypeServerTest.Suite s,String phase) throws Exception {
        var level=s.server.overworld(); var data=PopulationData.get(s.server);
        var registry=WorldRegistry.get(s.server);
        var town=registry.getPlayerTown(s.a.getUUID()).orElseThrow();
        var home=registry.townHomeblock(town.id());
        var base=new BlockPos(home.x()*16+6,81,home.z()*16+6);
        level.getChunkAt(base);
        var dispatcher=s.server.getCommands().getDispatcher();
        if(phase.equals("populationSetup")) {
            for(int x=-2;x<=4;x++) for(int z=-2;z<=4;z++) {
                var pos=base.offset(x,0,z);
                level.setBlockAndUpdate(pos.below(),Blocks.STONE.defaultBlockState());
                for(int y=0;y<4;y++) level.setBlockAndUpdate(pos.above(y),Blocks.AIR.defaultBlockState());
            }
            var bed=Blocks.WHITE_BED.defaultBlockState().setValue(BedBlock.FACING,Direction.EAST);
            level.setBlock(base,bed.setValue(BedBlock.PART,BedPart.FOOT),2);
            level.setBlock(base.east(),bed.setValue(BedBlock.PART,BedPart.HEAD),2);
            lookDown(s.b,base);
            PrototypeServerTest.check(dispatcher.execute("plot housing register",s.b.createCommandSourceStack())==0,"foreign bed denied");
            lookDown(s.a,base);
            var source=s.a.createCommandSourceStack();
            PrototypeServerTest.check(dispatcher.execute("plot housing register",source)==1,"owner designates bed");
            PrototypeServerTest.check(dispatcher.execute("plot housing register",source)==0,"unique bed");
            var store=base.south(2);
            level.setBlockAndUpdate(store,Blocks.BARREL.defaultBlockState());
            ((Container)level.getBlockEntity(store)).setItem(0,new ItemStack(Items.BREAD,16));
            lookDown(s.a,store);
            PrototypeServerTest.check(dispatcher.execute("town food register",s.a.createCommandSourceStack())==1,"physical food store");
            var spawn=base.east(3);
            s.a.setPos(spawn.getX()+0.5,spawn.getY(),spawn.getZ()+0.5);
            PrototypeServerTest.check(dispatcher.execute("town immigration setspawn",s.a.createCommandSourceStack())==1,"immigration point");
            var v=EntityType.VILLAGER.create(level);
            v.moveTo(spawn.getX()+0.5,spawn.getY(),spawn.getZ()+0.5,0,0);
            PrototypeServerTest.check(level.addFreshEntity(v),"spawn fixture civilian");
            var admin=s.a.createCommandSourceStack().withPermission(3).withEntity(v);
            for(String action:new String[]{"preview","register"})
                PrototypeServerTest.check(dispatcher.execute("hnpopulation migrate "+action+" @s",admin)==1,action);
            PrototypeServerTest.check(v.getPersistentData().hasUUID("HncCitizen"),"independent citizen ID");
        }
        var counts=data.mapCounts().get(town.id());
        PrototypeServerTest.check(counts!=null && counts.citizens()==1 && counts.beds()==1 && registry.members(town.id()).size()==1,"saved NPC and human counts");
        if(phase.equals("populationRestart")) {
            lookDown(s.a,base);
            PrototypeServerTest.check(dispatcher.execute("plot housing revoke",s.a.createCommandSourceStack())==1,"release bed");
            var updated=data.mapCounts().get(town.id());
            PrototypeServerTest.check(updated.beds()==0 && updated.citizens()==1,"resident survives revocation");
        }
    }
    private static void lookDown(net.minecraft.server.level.ServerPlayer player,BlockPos pos) {
        player.setPos(pos.getX()+0.5,pos.getY()+1,pos.getZ()+0.5);
        player.setXRot(90); player.xRotO=90;
    }
}
