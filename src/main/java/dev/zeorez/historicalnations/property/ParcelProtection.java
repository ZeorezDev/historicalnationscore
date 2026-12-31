package dev.zeorez.historicalnations.property;

import dev.zeorez.historicalnations.TerritoryConfig;
import dev.zeorez.historicalnations.core.WorldRegistry;
import dev.zeorez.historicalnations.integration.TownTerritories;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.*;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.*;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.*;
import net.minecraft.world.phys.*;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.*;
import net.minecraftforge.event.level.*;
import net.minecraftforge.eventbus.api.*;
import java.util.*;
import static dev.zeorez.historicalnations.property.Parcel.*;

/** Vetoes position-specific actions after OPAC. No handler grants a Forge or OPAC permission. */
public final class ParcelProtection {
    private ParcelProtection() {}
    private record Site(Parcel parcel, UUID town, UUID mayor, WorldRegistry data, boolean locked) {}
    private static Site site(ServerLevel level, BlockPos pos) {
        if (level.getServer().overworld() == null || !level.getServer().isSameThread()) return null;
        var data = WorldRegistry.get(level.getServer());
        var loc = PropertyBook.location(level.dimension().location(),pos);
        var plot = data.properties.plots.get(loc);
        if (plot == null) return null;
        var link = new TownTerritories(level.getServer()).verified(loc);
        if (link == null) return null;
        var parcel = plot.quarter(pos);
        if (parcel == null) parcel = plot.land;
        return new Site(parcel, link.town(), link.owner(), data, plot.unreadable != null);
    }

    private static final UUID CREATE_FALLBACK_FAKE_PLAYER = UUID.fromString("9e2faded-cafe-4ec2-c314-dad129ae971d");

    private static boolean managed(Parcel p, WorldRegistry data) {
        if (!p.boxes.isEmpty() || p.owner != null || !p.permissions.isEmpty() || !p.group.isEmpty()
                || p.kind != Kind.RESIDENTIAL) return true;
        var g = data.propertyMarket.peek(p.id);
        return g != null && (g.ownershipModel != PropertyOwnership.OwnershipModel.MUNICIPAL
                || g.hasLiveRental()
                || g.hasActiveAllocation(System.currentTimeMillis())
                || (g.retrievalRental != null && g.retrievalRental.inRetrievalWindow(System.currentTimeMillis())));
    }
    private static UUID boundaryId(ServerLevel world, BlockPos pos) {
        var s = site(world, pos);
        return s != null && (s.locked || managed(s.parcel, s.data)) ? s.parcel.id : null;
    }
    public static UUID effectiveParcelId(ServerLevel world, BlockPos pos) {
        var s = site(world, pos);
        return s != null && !s.locked ? s.parcel.id : null;
    }
    public static boolean crosses(BlockGetter level, BlockPos from, BlockPos to) {
        return level instanceof ServerLevel world && !Objects.equals(boundaryId(world,from), boundaryId(world,to));
    }

    public static boolean permitsActor(ServerLevel level, BlockPos pos, UUID actorId, String actionName, BlockState state) {
        Action action = Action.valueOf(actionName);
        Site s = site(level, pos);
        if (s == null) return true;
        if (s.locked) return false;
        if (actorId == null || CREATE_FALLBACK_FAKE_PLAYER.equals(actorId)) return false;
        return permitsResolved(level, pos, actorId, action, state, s, true);
    }

    private static boolean permits(ServerLevel level, BlockPos pos, Entity actor, Action action, BlockState state) {
        Site s = site(level,pos);
        if (s == null) return true;
        if (s.locked) return false;
        if (!(actor instanceof ServerPlayer player)) return false;
        UUID id = player.getUUID();
        if (CREATE_FALLBACK_FAKE_PLAYER.equals(id)) return false;
        boolean enforceCitizenOnUnmanaged = player instanceof net.minecraftforge.common.util.FakePlayer
                || !s.data.getPlayerTown(id).map(t -> t.id().equals(s.town)).orElse(false);
        return permitsResolved(level, pos, id, action, state, s, enforceCitizenOnUnmanaged);
    }

    private static boolean permitsResolved(
            ServerLevel level,
            BlockPos pos,
            UUID id,
            Action action,
            BlockState state,
            Site s,
            boolean enforceCitizenOnUnmanaged
    ) {
        var p = s.parcel;
        var home = s.data.getPlayerTown(id);
        boolean citizen = home.map(t -> t.id().equals(s.town)).orElse(false);
        if (!managed(p, s.data)) {
            return !enforceCitizenOnUnmanaged || citizen || id.equals(s.mayor);
        }
        boolean eligible = citizen || p.kind == Kind.EMBASSY && home.isPresent();
        boolean isOwnerOrMayor = (eligible && id.equals(p.owner)) || (p.owner == null && id.equals(s.mayor));
        boolean isTrusted = eligible && p.trusted.contains(id);
        boolean construction = action == Action.BUILD || action == Action.DESTROY;
        if (construction && p.kind == Kind.FARM && !isOwnerOrMayor && !isTrusted && !(state.getBlock() instanceof CropBlock
                || state.is(Blocks.FARMLAND) || state.is(Blocks.PUMPKIN) || state.is(Blocks.MELON)
                || state.is(Blocks.SUGAR_CANE) || state.is(Blocks.NETHER_WART) || state.is(Blocks.COCOA)
                || dev.zeorez.historicalnations.compat.create.CreateCompat.isAllowedOnFarmParcel(state))) return false;

        Boolean factoryAccess = dev.zeorez.historicalnations.industry.IndustryBridge.delegate()
                .evaluateFactoryParcelAccess(level, s.data, s.town, p.id, pos, id, action.name(), state);
        if (Boolean.FALSE.equals(factoryAccess)) return false;
        if (Boolean.TRUE.equals(factoryAccess)) return true;

        if (p.kind == Kind.FARM) {
            Boolean farmAccess = dev.zeorez.historicalnations.agriculture.AgricultureBridge
                    .evaluateFarmParcelAccess(level, s.data, s.town, p.id, pos, id, action.name(), state);
            if (Boolean.FALSE.equals(farmAccess)) return false;
            if (Boolean.TRUE.equals(farmAccess)) return true;
        }

        Boolean propAccess = PropertyBridge.evaluatePropertyAccess(level, s.data, s.town, p, pos, id, action, state);
        if (Boolean.FALSE.equals(propAccess)) return false;
        if (Boolean.TRUE.equals(propAccess)) return true;

        if (construction && p.kind == Kind.WILDS && !(state.is(BlockTags.LOGS) || state.is(BlockTags.LEAVES)
                || state.is(BlockTags.SAPLINGS) || state.is(BlockTags.FLOWERS))) return false;

        if (isOwnerOrMayor) return true;
        var group = isTrusted ? Group.TRUSTED : citizen ? Group.CITIZEN : Group.OUTSIDER;
        String rule = action + "." + group;
        Boolean explicit = s.data.properties.shared(s.town,p).get(rule);
        if (explicit == null) explicit = p.permissions.get(rule);
        if (explicit != null) return explicit;
        if (group == Group.TRUSTED) return true;
        return switch (p.kind) {
            case INN -> action == Action.INTERACT && state.is(BlockTags.BEDS);
            case SHOP -> action == Action.INTERACT && (state.getBlock() instanceof ButtonBlock || state.getBlock() instanceof DoorBlock);
            case PUBLIC -> action == Action.INTERACT;
            case INDUSTRIAL -> {
                if (p.owner != null || dev.zeorez.historicalnations.industry.IndustryBridge.delegate()
                        .isParcelRegisteredToFactory(s.data, p.id)) {
                    yield action == Action.INTERACT && (state.getBlock() instanceof ButtonBlock || state.getBlock() instanceof DoorBlock);
                }
                yield citizen && !construction;
            }
            case STATION -> citizen && (action == Action.INTERACT || action == Action.ITEM_USE && state.is(BlockTags.RAILS));
            case BANK -> citizen && action == Action.INTERACT && state.is(Blocks.ENDER_CHEST);
            case JAIL, EMBASSY, APARTMENT -> false;
            default -> citizen && p.owner == null;
        };
    }

    private static BlockPos partner(BlockPos pos, BlockState s) {
        if (s.getBlock() instanceof ChestBlock && s.getValue(ChestBlock.TYPE) != ChestType.SINGLE)
            return pos.relative(ChestBlock.getConnectedDirection(s));
        if (s.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF))
            return s.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.UPPER ? pos.below() : pos.above();
        if (s.getBlock() instanceof BedBlock)
            return pos.relative(s.getValue(BedBlock.PART) == BedPart.FOOT ? s.getValue(BedBlock.FACING) : s.getValue(BedBlock.FACING).getOpposite());
        return pos;
    }
    private static boolean allowed(ServerLevel level, BlockPos pos, Entity actor, Action action, BlockState state) {
        if (!permits(level,pos,actor,action,state)) return false;
        BlockPos other = partner(pos,state);
        return other.equals(pos) || !crosses(level,pos,other) && permits(level,other,actor,action,level.getBlockState(other));
    }
    @SubscribeEvent public static void destroy(BlockEvent.BreakEvent e) {
        if (e.getLevel() instanceof ServerLevel l && !allowed(l,e.getPos(),e.getPlayer(),Action.DESTROY,e.getState())) e.setCanceled(true);
    }
    @SubscribeEvent public static void place(BlockEvent.EntityPlaceEvent e) {
        if (!(e.getLevel() instanceof ServerLevel l)) return;
        if (e instanceof BlockEvent.EntityMultiPlaceEvent multi) {
            for (var snap : multi.getReplacedBlockSnapshots())
                if (!allowed(l,snap.getPos(),e.getEntity(),Action.BUILD,snap.getCurrentBlock())) { e.setCanceled(true); return; }
        } else if (!allowed(l,e.getPos(),e.getEntity(),Action.BUILD,e.getPlacedBlock())) e.setCanceled(true);
    }
    @SubscribeEvent public static void interact(PlayerInteractEvent.RightClickBlock e) {
        if (!(e.getLevel() instanceof ServerLevel l)) return;
        var pos = e.getPos();
        var actor = e.getEntity();
        var state = l.getBlockState(pos);
        if (!allowed(l,pos,actor,Action.INTERACT,state)) e.setUseBlock(Event.Result.DENY);
        var stack = e.getItemStack();
        if (stack.isEmpty()) return;
        if (stack.getItem() instanceof BlockItem block) {
            var target = new BlockPlaceContext(actor,e.getHand(),stack,e.getHitVec()).getClickedPos();
            if (!permits(l,target,actor,Action.BUILD,block.getBlock().defaultBlockState())) e.setUseItem(Event.Result.DENY);
        } else if (!allowed(l,pos,actor,Action.ITEM_USE,state) || !permits(l,pos.relative(e.getHitVec().getDirection()),
                actor,Action.ITEM_USE,l.getBlockState(pos.relative(e.getHitVec().getDirection())))) e.setUseItem(Event.Result.DENY);
    }
    @SubscribeEvent public static void use(PlayerInteractEvent.RightClickItem e) {
        if (!(e.getLevel() instanceof ServerLevel l)) return;
        var player = e.getEntity();
        var hit = player.pick(player.getBlockReach(), 1, true);
        if (!permits(l,player.blockPosition(),player,Action.ITEM_USE,l.getBlockState(player.blockPosition())))
            e.setCanceled(true);
        else if (hit instanceof BlockHitResult block && hit.getType() == HitResult.Type.BLOCK) {
            var pos = block.getBlockPos();
            var next = pos.relative(block.getDirection());
            if (!allowed(l,pos,player,Action.ITEM_USE,l.getBlockState(pos)) || !permits(l,next,player,Action.ITEM_USE,l.getBlockState(next)))
                e.setCanceled(true);
        }
    }
    @SubscribeEvent public static void bucket(FillBucketEvent e) {
        if (!(e.getLevel() instanceof ServerLevel level) || !(e.getTarget() instanceof BlockHitResult hit)
                || hit.getType() != HitResult.Type.BLOCK) return;
        var pos = hit.getBlockPos();
        var adjacent = pos.relative(hit.getDirection());
        if (!permits(level, pos, e.getEntity(), Action.ITEM_USE, level.getBlockState(pos))
                || !permits(level, adjacent, e.getEntity(), Action.ITEM_USE, level.getBlockState(adjacent)))
            e.setCanceled(true);
    }
    @SubscribeEvent public static void entity(PlayerInteractEvent.EntityInteract e) {
        if (e.getLevel() instanceof ServerLevel l && !permits(l,e.getTarget().blockPosition(),e.getEntity(),Action.INTERACT,
                l.getBlockState(e.getTarget().blockPosition()))) e.setCanceled(true);
    }
    @SubscribeEvent public static void specific(PlayerInteractEvent.EntityInteractSpecific e) {
        if (e.getLevel() instanceof ServerLevel l && !permits(l,e.getTarget().blockPosition(),e.getEntity(),Action.INTERACT,
                l.getBlockState(e.getTarget().blockPosition()))) e.setCanceled(true);
    }
    @SubscribeEvent public static void combat(net.minecraftforge.event.entity.living.LivingAttackEvent e) {
        if (!(e.getEntity() instanceof ServerPlayer target) || !(e.getSource().getEntity() instanceof ServerPlayer attacker)) return;
        Site a = site(attacker.serverLevel(),attacker.blockPosition());
        Site b = site(target.serverLevel(),target.blockPosition());
        boolean inArena = a != null && a.parcel.kind == Kind.ARENA;
        boolean targetInArena = b != null && b.parcel.kind == Kind.ARENA;
        if (inArena || targetInArena) {
            if (!(inArena && targetInArena && a.parcel.id.equals(b.parcel.id))
                    || !PropertyBridge.allowsArenaCombat(a.data, a.parcel, attacker.getUUID(), target.getUUID())) {
                e.setCanceled(true);
            }
        }
    }
    @SubscribeEvent public static void explosions(ExplosionEvent.Detonate e) {
        if (e.getLevel() instanceof ServerLevel l) e.getAffectedBlocks().removeIf(p -> boundaryId(l,p) != null);
    }
    @SubscribeEvent public static void piston(PistonEvent.Pre e) {
        if (!(e.getLevel() instanceof ServerLevel l)) return;
        var base = e.getPos();
        var head = base.relative(e.getDirection());
        if (crosses(l,base,head)) { e.setCanceled(true); return; }
        var resolver = e.getStructureHelper();
        if (resolver == null || !resolver.resolve()) return;
        for (var pos : resolver.getToPush()) {
            if (crosses(l,base,pos) || crosses(l,pos,pos.relative(resolver.getPushDirection()))) { e.setCanceled(true); return; }
        }
        for (var pos : resolver.getToDestroy()) if (crosses(l,base,pos)) { e.setCanceled(true); return; }
    }

    // Quarter, plot, and town border notifications are unified in TerritoryNotifier (v13.0.1)
    // to prevent duplicate competing movement listeners while honoring TerritoryConfig.ENTRY.
}
