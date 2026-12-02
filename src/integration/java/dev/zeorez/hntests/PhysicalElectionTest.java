package dev.zeorez.hntests;

import dev.zeorez.historicalnations.core.*;
import net.minecraft.core.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.*;
import java.util.*;
import static dev.zeorez.hntests.PrototypeServerTest.check;

/** Uses a disposable copy of the v11 war fixture. No test API is registered in the release. */
final class PhysicalElectionTest {
    private static final UUID UNUSED=new UUID(0,0);
    private static void cmd(ServerPlayer p,String command)throws Exception {
        check(p.server.getCommands().getDispatcher().execute(command,p.createCommandSourceStack())==1,command);
    }
    private static BlockPos position(WorldRegistry w) {
        var pos=w.territoryLocations(w.namedTown("Berlin").id()).stream()
                .sorted(Comparator.comparingInt(Territory.Location::x).thenComparingInt(Territory.Location::z)).findFirst().orElseThrow();
        return new BlockPos(pos.x()*16+5,96,pos.z()*16+5);
    }
    private static CompoundTag election(WorldRegistry w)throws Exception{
        var office=Politics.class.getDeclaredMethod("office",UUID.class);office.setAccessible(true);
        return (CompoundTag)office.invoke(w.politics,w.namedNation("Germany").id());
    }
    private static void interact(ServerPlayer p,BlockPos pos) {
        var level=p.serverLevel();
        level.getBlockState(pos).use(level,p,InteractionHand.MAIN_HAND,new BlockHitResult(Vec3.atCenterOf(pos),Direction.UP,pos,false));
    }
    private static void seal(ServerPlayer p,UUID election,UUID choice,boolean replace)throws Exception{
        var field=PhysicalBallots.class.getDeclaredField("sessions");field.setAccessible(true);
        var session=((Map<?,?>)field.get(null)).get(p);
        var getter=session.getClass().getDeclaredMethod("nonce");getter.setAccessible(true);
        PhysicalBallots.seal(p,(UUID)getter.invoke(session),election,choice,replace);
    }
    private static ItemStack paper(ServerPlayer p){
        for(int i=0;i<p.getInventory().getContainerSize();i++){
            var stack=p.getInventory().getItem(i); if(stack.is(PollingBlocks.PAPER.get()))return stack;
        }
        throw new AssertionError("Missing physical ballot");
    }
    static void run(PrototypeServerTest.Suite f,String phase)throws Exception{
        var w=WorldRegistry.get(f.server);var town=w.namedTown("Berlin");var nation=w.namedNation("Germany");
        BlockPos desk=position(w),box=desk.east(2);var mayor=f.a;var voter=f.player("PollVoter");
        var level=f.server.overworld();
        for(var p:List.of(mayor,voter))p.setPos(desk.getX()+.5,desk.getY()+1,desk.getZ()+.5);
        var s=election(w);
        if(phase.equals("physicalSetup")){
            if(w.getPlayerTown(voter.getUUID()).isEmpty()) {w.invitePlayer(mayor.getUUID(),voter.getUUID());w.answerTown(voter.getUUID(),town,true);}
            for(var pos:List.of(desk,box)){
                net.minecraft.world.level.block.Block block=pos.equals(desk)?PollingBlocks.BOOTH.get():PollingBlocks.BOX.get();
                level.setBlockAndUpdate(pos,block.defaultBlockState());block.setPlacedBy(level,pos,block.defaultBlockState(),mayor,ItemStack.EMPTY);
            }
            var protect=new net.minecraftforge.event.level.BlockEvent.BreakEvent(level,box,level.getBlockState(box),voter);
            PollingBlocks.protect(protect);check(protect.isCanceled(),"ordinary citizen cannot break the box");
            cmd(mayor,"politics setup PRESIDENTIAL_REPUBLIC NON_ALIGNED");
            f.server.getPlayerList().op(mayor.getGameProfile());
            cmd(mayor,"politics admin start "+nation.id()+" fixture");
            cmd(voter,"election run"); PoliticsConfig.RESIDENCE.set(0);
            s=election(w);s.getCompound("election").putLong("end",System.currentTimeMillis()-1);
            var advance=Politics.class.getDeclaredMethod("advance",MinecraftServer.class,UUID.class,boolean.class,CompoundTag.class,long.class);
            advance.setAccessible(true);advance.invoke(w.politics,f.server,nation.id(),false,s,System.currentTimeMillis());
            check(f.server.getCommands().getDispatcher().getRoot().getChild("election").getChild("cast")==null,"no command voting");
            f.server.saveEverything(false,true,false);
            interact(voter,desk);var e=s.getCompound("election");seal(voter,e.getUUID("id"),voter.getUUID(),false);
            var stack=paper(voter);check(stack.getTag().getAllKeys().equals(Set.of("BallotToken")),"opaque token");
            check(e.getCompound("voters").isEmpty() && e.getCompound("pending").size()==1,"stamping does not count");
            java.nio.file.Files.writeString(java.nio.file.Path.of("previous-token.txt"),stack.getTag().getUUID("BallotToken").toString());
        }else if(phase.equals("physicalDeposit")){
            var e=s.getCompound("election");
            check(e.getCompound("pending").size()==1 && e.getCompound("voters").isEmpty(),"recover pending stamp");
            interact(voter,desk);seal(voter,e.getUUID("id"),UNUSED,true);
            var stack=paper(voter).copy(); var old=stack.copy();
            old.getTag().putUUID("BallotToken",UUID.fromString(java.nio.file.Files.readString(java.nio.file.Path.of("previous-token.txt"))));
            voter.setItemInHand(InteractionHand.MAIN_HAND,old);interact(voter,box);
            check(e.getCompound("voters").isEmpty() && !old.isEmpty(),"invalidated token rejected");
            mayor.setItemInHand(InteractionHand.MAIN_HAND,stack.copy());interact(mayor,box);
            check(e.getCompound("voters").isEmpty(),"foreign owner rejected");
            voter.setItemInHand(InteractionHand.MAIN_HAND,stack.copy());interact(voter,box);
            check(e.getCompound("voters").size()==1 && voter.getMainHandItem().isEmpty() && e.getCompound("pending").isEmpty(),"atomic box submission");
            voter.setItemInHand(InteractionHand.MAIN_HAND,stack.copy());interact(voter,box);
            check(e.getCompound("choices").getCompound(voter.getUUID().toString()).getInt("votes")==1,"copied token cannot vote again");
        } else {
            var e=s.getCompound("election");check(e.getCompound("pending").isEmpty() && e.getCompound("voters").size()==1,"recover cast");
            var counts=e.getCompound("boxes");
            check(counts.size()==1 && counts.getInt(counts.getAllKeys().iterator().next())==1,"box count matches official count");
            check(e.getCompound("choices").getCompound(voter.getUUID().toString()).getInt("votes")==1,"single durable vote");
        }
        if(Boolean.getBoolean("hn.test.interruptPhysical") && !phase.equals("physicalVerify")){
            com.mojang.logging.LogUtils.getLogger().info("HN PHYSICAL PASS {} before crash",phase);
            Runtime.getRuntime().halt(0);
        }
    }
}
