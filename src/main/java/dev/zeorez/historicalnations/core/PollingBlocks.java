package dev.zeorez.historicalnations.core;

import dev.zeorez.historicalnations.HistoricalNations;
import dev.zeorez.historicalnations.integration.TownTerritories;
import net.minecraft.core.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.*;
import net.minecraft.sounds.*;
import net.minecraft.world.*;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.level.block.state.properties.*;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.*;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.*;
import java.util.UUID;

public final class PollingBlocks {
    private static final DeferredRegister<Block> BLOCKS=DeferredRegister.create(ForgeRegistries.BLOCKS,HistoricalNations.ID);
    private static final DeferredRegister<Item> ITEMS=DeferredRegister.create(ForgeRegistries.ITEMS,HistoricalNations.ID);
    private static final DeferredRegister<BlockEntityType<?>> ENTITIES=DeferredRegister.create(ForgeRegistries.BLOCK_ENTITY_TYPES,HistoricalNations.ID);
    private static final DeferredRegister<SoundEvent> SOUNDS=DeferredRegister.create(ForgeRegistries.SOUND_EVENTS,HistoricalNations.ID);
    public static final RegistryObject<Station> BOOTH=BLOCKS.register("voting_booth",()->new Station(false));
    public static final RegistryObject<Station> BOX=BLOCKS.register("ballot_box",()->new Station(true));
    public static final RegistryObject<Item> BOOTH_ITEM=ITEMS.register("voting_booth",()->new StationItem(BOOTH.get()));
    public static final RegistryObject<Item> BOX_ITEM=ITEMS.register("ballot_box",()->new StationItem(BOX.get()));
    public static final RegistryObject<Item> PAPER=ITEMS.register("sealed_ballot",()->new Item(new Item.Properties().stacksTo(1)));
    public static final RegistryObject<BlockEntityType<Record>> ENTITY=ENTITIES.register("polling_station",()->BlockEntityType.Builder.of(Record::new,BOOTH.get(),BOX.get()).build(null));
    public static final RegistryObject<SoundEvent> STAMP=SOUNDS.register("ballot_stamp",()->SoundEvent.createVariableRangeEvent(new ResourceLocation(HistoricalNations.ID,"ballot_stamp")));
    public static void register(IEventBus bus) {
        BLOCKS.register(bus); ITEMS.register(bus); ENTITIES.register(bus); SOUNDS.register(bus);
    }
    static Territory claim(ServerLevel level,BlockPos pos) {
        return new TownTerritories(level.getServer()).verified(new Territory.Location(level.dimension().location(),pos.getX()>>4,pos.getZ()>>4));
    }
    static boolean manager(ServerPlayer p,UUID town) {
        return town!=null && (p.hasPermissions(3) || WorldRegistry.get(p.server).getTownById(town).map(t->t.mayor().equals(p.getUUID())).orElse(false));
    }
    static CompoundTag stations(WorldRegistry w,UUID town) {
        return Politics.child(Politics.child(w.politics.root,"stations"),town.toString());
    }
    private static String key(ServerLevel level,BlockPos pos) { return level.dimension().location()+"/"+pos.asLong(); }
    static UUID authorized(ServerPlayer p,BlockPos pos,boolean box) {
        var link=claim(p.serverLevel(),pos);
        Politics.check(link!=null && manager(p,link.town()),"Place election furniture inside your town's verified claim.");
        var records=stations(WorldRegistry.get(p.server),link.town());
        long count=records.getAllKeys().stream().filter(k->records.getCompound(k).getBoolean("box")==box).count();
        Politics.check(count<PoliticsConfig.STATIONS.get(),"Town polling station limit reached.");
        return link.town();
    }
    public static void interact(net.minecraftforge.event.entity.player.PlayerInteractEvent.RightClickBlock event) {
        if(!(event.getEntity() instanceof ServerPlayer p) || event.getHand()!=InteractionHand.MAIN_HAND ||
                !(event.getLevel().getBlockEntity(event.getPos()) instanceof Record record)) return;
        if(p.isShiftKeyDown() && p.getItemInHand(event.getHand()).getItem() instanceof BlockItem) return;
        try { PhysicalBallots.use(p,record,record.getBlockState().is(BOX.get()),event.getHand()); }
        catch(IllegalArgumentException ex) { p.displayClientMessage(Component.literal(ex.getMessage()),true); }
        event.setCancellationResult(InteractionResult.CONSUME); event.setCanceled(true);
    }
    public static void tossed(net.minecraftforge.event.entity.item.ItemTossEvent event) {
        if(event.getPlayer() instanceof ServerPlayer p && event.getEntity().getItem().is(PAPER.get()))
            event.getEntity().getPersistentData().putUUID("hnc_tossed_by",p.getUUID());
    }
    public static void protect(BlockEvent.BreakEvent event) {
        if(event.getPlayer() instanceof ServerPlayer p && event.getState().getBlock() instanceof Station) {
            var link=claim(p.serverLevel(),event.getPos());
            if(!p.hasPermissions(3) && (link==null || !manager(p,link.town()))) event.setCanceled(true);
        }
    }
    public static final class StationItem extends BlockItem {
        StationItem(Station block){super(block,new Item.Properties());}
        @Override public InteractionResult place(BlockPlaceContext ctx) {
            if(!ctx.getLevel().isClientSide) {
                if(!(ctx.getPlayer() instanceof ServerPlayer p)) return InteractionResult.FAIL;
                try { authorized(p,ctx.getClickedPos(),((Station)getBlock()).box); }
                catch(IllegalArgumentException ex){p.displayClientMessage(Component.literal(ex.getMessage()),true);return InteractionResult.FAIL;}
            }
            return super.place(ctx);
        }
    }
    public static final class Record extends BlockEntity {
        UUID town,creator,station;
        public Record(BlockPos pos,BlockState state){super(ENTITY.get(),pos,state);}
        @Override protected void saveAdditional(CompoundTag tag){
            super.saveAdditional(tag);
            if(town!=null){ tag.putUUID("town",town);tag.putUUID("creator",creator);tag.putUUID("station",station); }
        }
        @Override public void load(CompoundTag tag){
            super.load(tag); town=null;
            if(tag.hasUUID("town") && tag.hasUUID("creator") && tag.hasUUID("station")) {
                town=tag.getUUID("town");creator=tag.getUUID("creator");station=tag.getUUID("station");
            }
        }
        @Override public boolean onlyOpCanSetNbt(){return true;}
        boolean valid(ServerLevel level) {
            if(town==null) return false;
            var link=claim(level,getBlockPos());
            if(link==null || !link.town().equals(town)) return false;
            var row=stations(WorldRegistry.get(level.getServer()),town).getCompound(key(level,getBlockPos()));
            return row.hasUUID("id") && row.getUUID("id").equals(station);
        }
    }
    public static final class Station extends BaseEntityBlock {
        final boolean box;
        Station(boolean box) {
            super(BlockBehaviour.Properties.of().strength(3,3600000).sound(SoundType.WOOD).noOcclusion().pushReaction(PushReaction.BLOCK));
            this.box=box;registerDefaultState(stateDefinition.any().setValue(BlockStateProperties.HORIZONTAL_FACING,Direction.NORTH));
        }
        @Override public BlockState getStateForPlacement(BlockPlaceContext ctx){return defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING,ctx.getHorizontalDirection().getOpposite());}
        @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> b){b.add(BlockStateProperties.HORIZONTAL_FACING);}
        @Override public BlockState rotate(BlockState s,Rotation r){return s.setValue(BlockStateProperties.HORIZONTAL_FACING,r.rotate(s.getValue(BlockStateProperties.HORIZONTAL_FACING)));}
        @Override public RenderShape getRenderShape(BlockState s){return RenderShape.MODEL;}
        @Override public BlockEntity newBlockEntity(BlockPos pos,BlockState state){return new Record(pos,state);}
        @Override public VoxelShape getShape(BlockState s,BlockGetter level,BlockPos pos,CollisionContext c) {
            boolean across=s.getValue(BlockStateProperties.HORIZONTAL_FACING).getAxis()==Direction.Axis.X;
            if(box) return across?Block.box(1.3,0,0.8,14.7,11.55,15.2):Block.box(.8,0,1.3,15.2,11.55,14.7);
            return Shapes.or(Block.box(0,0,0,16,10.2,16),switch(s.getValue(BlockStateProperties.HORIZONTAL_FACING)){
                case NORTH->Block.box(.6,10.2,14,15.4,15.7,15.3);
                case SOUTH->Block.box(.6,10.2,.7,15.4,15.7,2);
                case EAST->Block.box(.7,10.2,.6,2,15.7,15.4);
                default->Block.box(14,10.2,.6,15.3,15.7,15.4);
            });
        }
        @Override public void setPlacedBy(Level level,BlockPos pos,BlockState state,LivingEntity placer,ItemStack stack){
            if(level instanceof ServerLevel sl && placer instanceof ServerPlayer p && sl.getBlockEntity(pos) instanceof Record r) {
                UUID town=authorized(p,pos,box);
                var w=WorldRegistry.get(p.server); r.town=town; r.creator=p.getUUID(); r.station=UUID.randomUUID();
                r.setChanged(); var row=new CompoundTag();row.putUUID("id",r.station);row.putBoolean("box",box);
                row.putString("dimension",sl.dimension().location().toString());row.putLong("position",pos.asLong());row.putUUID("creator",p.getUUID());
                stations(w,town).put(key(sl,pos),row); w.politicalDataChanged();
            }
        }
        @Override public void entityInside(BlockState state,Level level,BlockPos pos,net.minecraft.world.entity.Entity entity) {
            if(!box || !(level instanceof ServerLevel sl) || !(entity instanceof net.minecraft.world.entity.item.ItemEntity item)
                    || !item.getItem().is(PAPER.get()) || !item.getPersistentData().hasUUID("hnc_tossed_by")) return;
            double x=item.getX()-pos.getX()-.5,z=item.getZ()-pos.getZ()-.5;
            if(state.getValue(BlockStateProperties.HORIZONTAL_FACING).getAxis()==Direction.Axis.X) { double t=x;x=z;z=t; }
            if(Math.abs(x)>.32 || Math.abs(z)>.15 || item.getY()-pos.getY()<.65 || item.getY()-pos.getY()>1.01) return;
            var owner=sl.getServer().getPlayerList().getPlayer(item.getPersistentData().getUUID("hnc_tossed_by"));
            item.getPersistentData().remove("hnc_tossed_by");
            if(owner==null || !(sl.getBlockEntity(pos) instanceof Record r)) return;
            try { PhysicalBallots.deposit(owner,r,item.getItem()); if(item.getItem().isEmpty()) item.discard(); }
            catch(IllegalArgumentException ex) { owner.displayClientMessage(Component.literal(ex.getMessage()),true); }
        }
        @Override public void onRemove(BlockState s,Level level,BlockPos pos,BlockState next,boolean moving){
            if(!s.is(next.getBlock()) && level instanceof ServerLevel sl && level.getBlockEntity(pos) instanceof Record r && r.town!=null){
                var w=WorldRegistry.get(sl.getServer());stations(w,r.town).remove(key(sl,pos));w.politicalDataChanged();
            }
            super.onRemove(s,level,pos,next,moving);
        }
        @Override public InteractionResult use(BlockState s,Level level,BlockPos pos,Player player,InteractionHand hand,BlockHitResult hit) {
            if(level.isClientSide) return InteractionResult.SUCCESS;
            if(player instanceof ServerPlayer p && level.getBlockEntity(pos) instanceof Record r) {
                try { PhysicalBallots.use(p,r,box,hand); }
                catch(IllegalArgumentException ex){p.sendSystemMessage(Component.literal(ex.getMessage()));}
            }
            return InteractionResult.CONSUME;
        }
    }
}
