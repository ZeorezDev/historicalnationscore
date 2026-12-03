package dev.zeorez.historicalnations.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.zeorez.historicalnations.HistoricalNations;
import dev.zeorez.historicalnations.map.MapModels;
import dev.zeorez.historicalnations.shop.ShopModels.ChunkVisualEntry;
import dev.zeorez.historicalnations.shop.ShopNetwork;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.event.level.ChunkEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.List;

/**
 * Client-only 3D floating product renderer above nearby Player Shop chests (Stage 9)
 * and network dispatcher for Shop Trade & Management screens.
 *
 * Performance & Security guarantees:
 * - Zero server ItemEntities, zero hitboxes, zero collision, impossible to pick up or duplicate.
 * - Spatially indexed by chunk; only iterates the handful of chunks inside floatingItemRenderDistance.
 * - Uses Minecraft's native ItemRenderer (supports vanilla 2D/3D items, armor, and modded 3D weapons/parts).
 */
@Mod.EventBusSubscriber(modid = HistoricalNations.ID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class ClientShopVisuals implements ShopNetwork.ClientHandler {
    public static final ClientShopVisuals INSTANCE = new ClientShopVisuals();

    private ResourceLocation activeDimension;
    private boolean showFloatingItems = true;
    private int renderDistance = 24;
    private final Long2ObjectOpenHashMap<List<ChunkVisualEntry>> chunkVisuals = new Long2ObjectOpenHashMap<>();

    private ClientShopVisuals() {}

    public void clearAll() {
        activeDimension = null;
        chunkVisuals.clear();
    }

    @Override
    public void onOpenTrade(ShopNetwork.OpenTradePacket pkt) {
        ShopTradeScreen.receive(pkt);
    }

    @Override
    public void onOpenManagement(ShopNetwork.OpenManagementPacket pkt) {
        ShopManagementScreen.receive(pkt);
    }

    @Override
    public void onCloseShopScreen(ShopNetwork.CloseShopScreenPacket pkt) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof ShopTradeScreen ts && ts.matchesShop(pkt.shopId())) {
            mc.setScreen(null);
        } else if (mc.screen instanceof ShopManagementScreen ms && ms.matchesShop(pkt.shopId())) {
            mc.setScreen(null);
        }
        if (mc.player != null && pkt.message() != null && !pkt.message().getString().isEmpty()) {
            mc.player.displayClientMessage(pkt.message(), false);
        }
    }

    @Override
    public void onChunkVisuals(ShopNetwork.ChunkShopVisualsPacket pkt) {
        this.showFloatingItems = pkt.showFloatingItems();
        this.renderDistance = Math.max(4, Math.min(96, pkt.renderDistance()));
        if (activeDimension == null || !activeDimension.equals(pkt.dimension())) {
            chunkVisuals.clear();
            activeDimension = pkt.dimension();
        }
        long key = MapModels.packChunk(pkt.chunkX(), pkt.chunkZ());
        if (pkt.entries().isEmpty()) {
            chunkVisuals.remove(key);
        } else {
            chunkVisuals.put(key, List.copyOf(pkt.entries()));
        }
    }

    @SubscribeEvent
    public static void onChunkUnload(ChunkEvent.Unload event) {
        if (!event.getLevel().isClientSide()) return;
        var pos = event.getChunk().getPos();
        INSTANCE.chunkVisuals.remove(MapModels.packChunk(pos.x, pos.z));
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        INSTANCE.clearAll();
    }

    @SubscribeEvent
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) return;
        if (!INSTANCE.showFloatingItems || INSTANCE.chunkVisuals.isEmpty()) return;

        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;
        ResourceLocation curDim = mc.level.dimension().location();
        if (INSTANCE.activeDimension == null || !INSTANCE.activeDimension.equals(curDim)) {
            INSTANCE.clearAll();
            return;
        }

        Vec3 cam = event.getCamera().getPosition();
        int maxDist = INSTANCE.renderDistance;
        double maxDistSqr = (double) maxDist * (double) maxDist;

        int centerCx = Mth.floor(cam.x) >> 4;
        int centerCz = Mth.floor(cam.z) >> 4;
        int chunkRadius = (maxDist >> 4) + 1;

        PoseStack poseStack = event.getPoseStack();
        MultiBufferSource.BufferSource bufferSource = mc.renderBuffers().bufferSource();
        float partialTick = event.getPartialTick();
        float time = (mc.level.getGameTime() + partialTick);
        var frustum = event.getFrustum();
        var itemRenderer = mc.getItemRenderer();

        boolean drewAny = false;
        for (int cx = centerCx - chunkRadius; cx <= centerCx + chunkRadius; cx++) {
            for (int cz = centerCz - chunkRadius; cz <= centerCz + chunkRadius; cz++) {
                List<ChunkVisualEntry> list = INSTANCE.chunkVisuals.get(MapModels.packChunk(cx, cz));
                if (list == null || list.isEmpty()) continue;

                for (ChunkVisualEntry entry : list) {
                    if (!entry.enabled() || entry.displayItem().isEmpty()) continue;
                    BlockPos p1 = entry.primaryPos();
                    BlockPos p2 = entry.secondaryPos();

                    double wx = p2 == null ? (p1.getX() + 0.5D) : ((p1.getX() + p2.getX()) * 0.5D + 0.5D);
                    double wy = p1.getY() + 1.12D;
                    double wz = p2 == null ? (p1.getZ() + 0.5D) : ((p1.getZ() + p2.getZ()) * 0.5D + 0.5D);

                    double dx = wx - cam.x;
                    double dy = wy - cam.y;
                    double dz = wz - cam.z;
                    if (dx * dx + dy * dy + dz * dz > maxDistSqr) continue;

                    if (frustum != null && !frustum.isVisible(new AABB(wx - 0.45D, wy - 0.35D, wz - 0.45D, wx + 0.45D, wy + 0.55D, wz + 0.45D))) {
                        continue;
                    }

                    // Ensure chest still exists on client and block above isn't opaque solid
                    if (!(mc.level.getBlockState(p1).getBlock() instanceof ChestBlock)) continue;
                    BlockPos lightPos = p1.above();
                    if (mc.level.getBlockState(lightPos).isSolidRender(mc.level, lightPos)) continue;

                    int packedLight = LevelRenderer.getLightColor(mc.level, lightPos);
                    float phase = ((p1.getX() * 31 + p1.getZ() * 17) & 0xFF) * 0.05F;
                    float bob = Mth.sin(time * 0.08F + phase) * 0.045F;
                    float spinDeg = (time * 2.1F + phase * 25.0F) % 360.0F;

                    poseStack.pushPose();
                    poseStack.translate(wx - cam.x, (wy + bob) - cam.y, wz - cam.z);
                    poseStack.mulPose(Axis.YP.rotationDegrees(spinDeg));
                    poseStack.scale(0.85F, 0.85F, 0.85F);

                    itemRenderer.renderStatic(
                            entry.displayItem(),
                            ItemDisplayContext.GROUND,
                            packedLight,
                            OverlayTexture.NO_OVERLAY,
                            poseStack,
                            bufferSource,
                            mc.level,
                            0
                    );
                    poseStack.popPose();
                    drewAny = true;
                }
            }
        }

        if (drewAny) {
            bufferSource.endBatch();
        }
    }
}
