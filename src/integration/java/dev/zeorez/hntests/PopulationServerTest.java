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
import dev.zeorez.historicalnations.population.WorkerOrders;
import dev.zeorez.historicalnations.population.WorkerOrders.Order;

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
            if(net.minecraftforge.fml.ModList.get().isLoaded("workers")) hire(s,v,(Container)level.getBlockEntity(store));
        }
        lookDown(s.a,base);
        PrototypeServerTest.check(dispatcher.execute("town workforce",s.a.createCommandSourceStack())==1,"workforce overview");
        PrototypeServerTest.check(dispatcher.execute("town workforce",s.b.createCommandSourceStack())==0,"non-member workforce denied");
        if(net.minecraftforge.fml.ModList.get().isLoaded("workers")) {
            var q=new dev.zeorez.historicalnations.gui.PanelQuery(
                    dev.zeorez.historicalnations.gui.PanelQuery.View.TOWN_WORKFORCE,town.id(),
                    dev.zeorez.historicalnations.gui.PanelQuery.Sort.NAME,false,"farmer",0,12,1);
            var page=dev.zeorez.historicalnations.core.PoliticalPanel.page(s.a,q);
            var details=page.getList("rows",10).toString();
            PrototypeServerTest.check(details.contains("workerOrder") && details.contains("DELIVER")
                    && details.contains("wf_started") && details.contains("wf_parcel"),"employer panel "+details);
            var stranger=dev.zeorez.historicalnations.core.PoliticalPanel.page(s.b,q).toString();
            PrototypeServerTest.check(!stranger.contains("workerOrder") && !stranger.contains("wf_parcel"),"private controls");
            var stock=(Container)level.getBlockEntity(base.south(2));
            PrototypeServerTest.check(stock.countItem(Items.CARROT)>=9,"warehouse persistence");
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
    private static void hire(PrototypeServerTest.Suite s,net.minecraft.world.entity.npc.Villager v,Container store) throws Exception {
        var level=s.server.overworld();
        var player=s.a;
        var id=v.getPersistentData().getUUID("HncCitizen");
        var holder=(net.minecraftforge.registries.RegistryObject<?>)Class.forName("com.talhanation.recruits.init.ModEntityTypes")
                .getField("VILLAGER_NOBLE").get(null);
        var noble=((EntityType<?>)holder.get()).create(level);
        noble.moveTo(v.position());
        PrototypeServerTest.check(level.addFreshEntity(noble),"native trader inserted");
        var groupClass=Class.forName("com.talhanation.recruits.world.RecruitsGroup");
        var group=groupClass.getConstructor(String.class,net.minecraft.world.entity.player.Player.class,int.class)
                .newInstance("Workers",player,0);
        var tradeClass=Class.forName("com.talhanation.recruits.world.RecruitsHireTrade");
        var farmer=(net.minecraftforge.registries.RegistryObject<?>)Class.forName("com.talhanation.workers.init.ModEntityTypes")
                .getField("FARMER").get(null);
        var trade=tradeClass.getConstructor(net.minecraft.resources.ResourceLocation.class,int.class).newInstance(farmer.getId(),5);
        tradeClass.getField("uses").setInt(trade,3);
        noble.getClass().getMethod("setTrades",java.util.List.class).invoke(noble,new java.util.ArrayList<>(java.util.List.of(trade)));
        var packet=Class.forName("com.talhanation.recruits.network.MessageHireFromNobleVillager");
        var msg=packet.getConstructor(UUID.class,UUID.class,tradeClass,groupClass,boolean.class,boolean.class)
                .newInstance(noble.getUUID(),v.getUUID(),trade,group,true,false);
        var method=java.util.Arrays.stream(packet.getMethods()).filter(m->m.getName().equals("createRecruit")).findFirst().orElseThrow();
        v.getInventory().setItem(0,new ItemStack(Items.CARROT,9));
        player.getInventory().clearContent();
        method.invoke(msg,level,v,noble,player,group);
        PrototypeServerTest.check(v.isAlive() && v.getInventory().countItem(Items.CARROT)==9,"failed payment preserves source");
        player.getInventory().add(new ItemStack(Items.EMERALD,64));
        method.invoke(msg,level,v,noble,player,group);
        PrototypeServerTest.check(v.isRemoved(),"native hire removed villager");
        var matches=level.getEntitiesOfClass(net.minecraft.world.entity.Mob.class,v.getBoundingBox().inflate(4),
                e->e.getPersistentData().hasUUID("HncCitizen") && e.getPersistentData().getUUID("HncCitizen").equals(id));
        PrototypeServerTest.check(matches.size()==1 && matches.get(0).getType()==farmer.get(),"unique native farmer");
        var worker=matches.get(0);
        var items=(Container)worker.getClass().getMethod("getInventory").invoke(worker);
        PrototypeServerTest.check(items.countItem(Items.CARROT)>=9 && player.getInventory().countItem(Items.EMERALD)<64,"inventory and payment");
        PrototypeServerTest.check(WorkerOrders.execute(s.b,id,Order.DELIVER)==0,"foreign donation rejected");
        PrototypeServerTest.check(WorkerOrders.execute(player,id,Order.PAUSE)==1 && worker.isNoAi(),"pause native AI");
        PrototypeServerTest.check(WorkerOrders.execute(player,id,Order.RESUME)==1 && !worker.isNoAi(),"resume native AI");
        PrototypeServerTest.check(WorkerOrders.execute(player,id,Order.REASSIGN)==1,"reassign held parcel");
        PrototypeServerTest.check(!WorkerOrders.allowed(worker,worker.blockPosition().east(32),false),"foreign work denied");
        PrototypeServerTest.check(WorkerOrders.allowed(worker,worker.blockPosition(),false)==false,"arrival marker protected");
        var crop=worker.blockPosition().west();
        level.setBlockAndUpdate(crop.below(),Blocks.FARMLAND.defaultBlockState());
        level.setBlockAndUpdate(crop,Blocks.CARROTS.defaultBlockState().setValue(net.minecraft.world.level.block.CropBlock.AGE,7));
        PrototypeServerTest.check(WorkerOrders.allowed(worker,crop,false),"owned crop allowed");
        var goalClass=Class.forName("com.talhanation.workers.entities.ai.FarmerWorkGoal");
        var goal=goalClass.getConstructor(worker.getClass()).newInstance(worker);
        var forbidden=worker.blockPosition().east(32);
        level.getChunkAt(forbidden);
        level.setBlockAndUpdate(forbidden,Blocks.CARROTS.defaultBlockState().setValue(net.minecraft.world.level.block.CropBlock.AGE,7));
        var targets=new java.util.Stack<BlockPos>();
        targets.push(forbidden);
        goalClass.getMethod("breakBlocks",java.util.Stack.class).invoke(goal,targets);
        PrototypeServerTest.check(targets.empty() && level.getBlockState(forbidden).is(Blocks.CARROTS),"native farming rejects foreign targets");
        var baseWorker=Class.forName("com.talhanation.workers.entities.AbstractWorkerEntity");
        var finish=baseWorker.getDeclaredMethod("finalizeBlockBreak",BlockPos.class);
        finish.setAccessible(true);
        finish.invoke(worker,forbidden);
        PrototypeServerTest.check(level.getBlockState(forbidden).is(Blocks.CARROTS),"native break guard");
        finish.invoke(worker,crop);
        PrototypeServerTest.check(level.getBlockState(crop).isAir(),"native harvest allowed");
        var drops=level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,new net.minecraft.world.phys.AABB(crop).inflate(1));
        int harvested=0;
        var pickupClass=Class.forName("com.talhanation.recruits.entities.AbstractInventoryEntity");
        var pickup=java.util.Arrays.stream(pickupClass.getDeclaredMethods())
                .filter(m->(m.getName().equals("m_7581_") || m.getName().equals("pickUpItem"))
                        && m.getParameterCount()==1).findFirst().orElseThrow();
        pickup.setAccessible(true);
        var foreignDrop=new net.minecraft.world.entity.item.ItemEntity(level,forbidden.getX()+0.5,
                forbidden.getY()+0.5,forbidden.getZ()+0.5,new ItemStack(Items.CARROT,3));
        PrototypeServerTest.check(level.addFreshEntity(foreignDrop),"foreign drop inserted");
        pickup.invoke(worker,foreignDrop);
        PrototypeServerTest.check(foreignDrop.isAlive() && foreignDrop.getItem().getCount()==3,"foreign pickup denied");
        foreignDrop.discard();
        for(var drop:drops) if(drop.getItem().is(Items.CARROT)) {
            var stack=drop.getItem();
            harvested+=stack.getCount();
            pickup.invoke(worker,drop);
            PrototypeServerTest.check(drop.isRemoved(),"native pickup collects authorized crop");
        }
        PrototypeServerTest.check(harvested>0,"real native harvest drops");
        var chestGoal=Class.forName("com.talhanation.workers.entities.ai.DepositItemsToStorage")
                .getConstructor(baseWorker).newInstance(worker);
        PrototypeServerTest.check(chestGoal.getClass().getMethod("getContainer",BlockPos.class)
                .invoke(chestGoal,forbidden)==null,"native storage denies foreign access");
        chestGoal.getClass().getField("chestPos").set(chestGoal,forbidden);
        chestGoal.getClass().getField("container").set(chestGoal,store);
        var cachedDeposit=chestGoal.getClass().getDeclaredMethod("depositItems");
        cachedDeposit.setAccessible(true);
        PrototypeServerTest.check(!(boolean)cachedDeposit.invoke(chestGoal),"cached storage revalidates position");
        int total=items.countItem(Items.CARROT)+store.countItem(Items.CARROT);
        int moved=WorkerOrders.execute(player,id,Order.DELIVER);
        PrototypeServerTest.check(moved>0 && store.countItem(Items.CARROT)==moved
                && items.countItem(Items.CARROT)+store.countItem(Items.CARROT)==total,"physical carrot delivery");
        PrototypeServerTest.check(WorkerOrders.execute(player,id,Order.DISMISS)==1,"native dismissal");
        PrototypeServerTest.check(WorkerOrders.execute(player,id,Order.DELIVER)==0,"dismissed worker cannot donate");
        PrototypeServerTest.check(!WorkerOrders.allowed(worker,crop,false),"dismissed worker cannot work");
        var command=Class.forName("com.talhanation.recruits.CommandEvents").getMethod("handleRecruiting",
                net.minecraft.world.entity.player.Player.class,groupClass,
                Class.forName("com.talhanation.recruits.entities.AbstractRecruitEntity"),boolean.class);
        PrototypeServerTest.check(!(boolean)command.invoke(null,s.b,group,worker,false),"foreign rehire denied");
        player.getInventory().add(new ItemStack(Items.EMERALD,64));
        PrototypeServerTest.check((boolean)command.invoke(null,player,group,worker,false),"native rehire");
        PrototypeServerTest.check(WorkerOrders.allowed(worker,crop,false),"rehired employment restored");
    }
    private static void lookDown(net.minecraft.server.level.ServerPlayer player,BlockPos pos) {
        player.setPos(pos.getX()+0.5,pos.getY()+1,pos.getZ()+0.5);
        player.setXRot(90); player.xRotO=90;
    }
}
