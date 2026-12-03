package dev.zeorez.hntests;

import dev.zeorez.historicalnations.client.ClientMapState;
import dev.zeorez.historicalnations.client.ClientShopVisuals;
import dev.zeorez.historicalnations.client.PoliticalMapScreen;
import dev.zeorez.historicalnations.client.PoliticalScreen;
import dev.zeorez.historicalnations.client.ShopManagementScreen;
import dev.zeorez.historicalnations.client.ShopTradeScreen;
import dev.zeorez.historicalnations.gui.PanelNetwork;
import dev.zeorez.historicalnations.gui.PanelQuery;
import dev.zeorez.historicalnations.map.MapModels;
import dev.zeorez.historicalnations.shop.ShopModels.ShopMode;
import dev.zeorez.historicalnations.shop.ShopNetwork;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientChatReceivedEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.lang.reflect.Field;
import java.util.List;
import java.util.UUID;

/**
 * Drives TWO real connected Forge 1.20.1 clients (HnNetA & HnNetB) against a real dedicated server
 * to verify end-to-end multiplayer chest shop creation, chat price input, 3D floating item sync,
 * ShopManagementScreen packets, ShopTradeScreen packets, Town MARKET GUI, Map Trade Layer,
 * and simultaneous two-client last-item race conditions (Stage 25 Test #35).
 */
@Mod.EventBusSubscriber(modid = "hn_integration_tests", value = Dist.CLIENT)
public final class ShopClientTest {
    private static final String ACTOR = System.getProperty("hn.test.client", "");
    private static volatile int stage = 0;
    private static volatile int waitTicks = 0;
    private static volatile BlockPos targetChestPos;
    private static volatile UUID targetShopId;
    private static volatile long targetRevision;
    private static volatile UUID targetTownId;

    @SubscribeEvent
    public static void onSystemChat(ClientChatReceivedEvent.System event) {
        if (!Boolean.getBoolean("hn.test.shop") || ACTOR.isEmpty()) return;
        String msg = event.getMessage().getString();
        if (ACTOR.equals("HnNetA") && msg.startsWith("HN_SHOP_A_CREATE ")) {
            String[] p = msg.split(" ");
            targetChestPos = new BlockPos(Integer.parseInt(p[1]), Integer.parseInt(p[2]), Integer.parseInt(p[3]));
            stage = 1;
            waitTicks = 0;
        } else if (ACTOR.equals("HnNetA") && msg.startsWith("HN_SHOP_A_MANAGE ")) {
            String[] p = msg.split(" ");
            targetChestPos = new BlockPos(Integer.parseInt(p[1]), Integer.parseInt(p[2]), Integer.parseInt(p[3]));
            targetShopId = UUID.fromString(p[4]);
            stage = 10;
            waitTicks = 0;
        } else if (ACTOR.equals("HnNetB") && msg.startsWith("HN_SHOP_B_TRADE ")) {
            String[] p = msg.split(" ");
            targetChestPos = new BlockPos(Integer.parseInt(p[1]), Integer.parseInt(p[2]), Integer.parseInt(p[3]));
            targetShopId = UUID.fromString(p[4]);
            targetTownId = UUID.fromString(p[5]);
            stage = 20;
            waitTicks = 0;
        } else if (msg.startsWith("HN_SHOP_RACE ")) {
            String[] p = msg.split(" ");
            UUID raceShopId = UUID.fromString(p[1]);
            long rev = Long.parseLong(p[2]);
            long cost = Long.parseLong(p[3]);
            // Both real clients immediately fire ShopTradeRequestPacket over their TCP connections!
            ShopNetwork.CHANNEL.sendToServer(new ShopNetwork.ShopTradeRequestPacket(
                    UUID.randomUUID(), raceShopId, rev, ShopMode.SELL, 1, cost
            ));
            Minecraft.getInstance().getConnection().sendCommand("hnshopack race");
        }
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (!Boolean.getBoolean("hn.test.shop") || ACTOR.isEmpty() || event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.getConnection() == null || mc.level == null) return;

        waitTicks++;

        // --- CLIENT A: Left-click chest holding Bread -> send chat price "5" -> Shift+Right-Click Management GUI ---
        if (ACTOR.equals("HnNetA")) {
            if (stage == 1 && waitTicks >= 10) {
                // Send real START_DESTROY_BLOCK packet on targetChestPos while holding Bread!
                mc.getConnection().send(new ServerboundPlayerActionPacket(
                        ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK, targetChestPos, Direction.SOUTH, 0));
                stage = 2;
                waitTicks = 0;
            } else if (stage == 2 && waitTicks >= 12) {
                // Send chat price "5" over real chat packet!
                mc.getConnection().sendChat("5");
                stage = 3;
                waitTicks = 0;
            } else if (stage == 3 && waitTicks >= 15) {
                mc.getConnection().sendCommand("hnshopack created");
                stage = 4;
            } else if (stage == 10 && waitTicks >= 8) {
                // Sneak + Right-Click chest to open ShopManagementScreen!
                mc.player.setShiftKeyDown(true);
                BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(targetChestPos), Direction.SOUTH, targetChestPos, false);
                mc.getConnection().send(new ServerboundUseItemOnPacket(InteractionHand.MAIN_HAND, hit, 0));
                stage = 11;
                waitTicks = 0;
            } else if (stage == 11) {
                if (mc.screen instanceof ShopManagementScreen ms && ms.matchesShop(targetShopId)) {
                    mc.player.setShiftKeyDown(false);
                    // Update bulk size to 16 and price to 6 via real ShopManageRequestPacket from client GUI!
                    ShopNetwork.CHANNEL.sendToServer(new ShopNetwork.ShopManageRequestPacket(
                            targetShopId, 1L, ShopNetwork.ManageAction.SET_BULK_SIZE, 16L, "", null, 0, 0));
                    ShopNetwork.CHANNEL.sendToServer(new ShopNetwork.ShopManageRequestPacket(
                            targetShopId, 2L, ShopNetwork.ManageAction.SET_PRICE, 6L, "", null, 0, 0));
                    stage = 12;
                    waitTicks = 0;
                } else if (waitTicks > 80) {
                    throw new AssertionError("HnNetA timeout waiting for ShopManagementScreen");
                }
            } else if (stage == 12 && waitTicks >= 15) {
                mc.setScreen(null);
                mc.getConnection().sendCommand("hnshopack managed");
                stage = 13;
            }
        }

        // --- CLIENT B (Foreign Visitor): Verify 3D visual sync, Right-click Shop Chest -> ShopTradeScreen -> Buy + Map/Market ---
        if (ACTOR.equals("HnNetB")) {
            if (stage == 20 && waitTicks >= 10) {
                // Verify ClientShopVisuals received the 3D floating item entry for this chunk!
                if (!hasVisualAtChunk(targetChestPos.getX() >> 4, targetChestPos.getZ() >> 4) && waitTicks < 60) {
                    return;
                }
                if (!hasVisualAtChunk(targetChestPos.getX() >> 4, targetChestPos.getZ() >> 4)) {
                    throw new AssertionError("HnNetB did not receive 3D floating shop visual entry");
                }
                // Right-click shop chest as a foreign outsider -> MUST open ShopTradeScreen (NOT raw chest, NOT blocked by OPAC)!
                BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(targetChestPos), Direction.SOUTH, targetChestPos, false);
                mc.getConnection().send(new ServerboundUseItemOnPacket(InteractionHand.MAIN_HAND, hit, 0));
                stage = 21;
                waitTicks = 0;
            } else if (stage == 21) {
                if (mc.screen instanceof ShopTradeScreen ts && ts.matchesShop(targetShopId)) {
                    // Purchase 2 packages (32 Bread for 12 Gold) via real ShopTradeRequestPacket!
                    ShopNetwork.CHANNEL.sendToServer(new ShopNetwork.ShopTradeRequestPacket(
                            UUID.randomUUID(), targetShopId, 0L, ShopMode.SELL, 2, -1L
                    ));
                    // Wait: fetch exact current revision from ShopTradeScreen so revision check is exercised!
                    sendBuyFromOpenScreen(ts, 2);
                    stage = 22;
                    waitTicks = 0;
                } else if (waitTicks > 80) {
                    throw new AssertionError("HnNetB timeout waiting for ShopTradeScreen");
                }
            } else if (stage == 22 && waitTicks >= 15) {
                // Open Town Market Directory tab in PoliticalScreen & PoliticalMapScreen TRADE mode!
                PoliticalScreen.openDossier(PanelQuery.View.TOWN_MARKET, targetTownId, null);
                stage = 23;
                waitTicks = 0;
            } else if (stage == 23) {
                if (mc.screen instanceof PoliticalScreen) {
                    PoliticalMapScreen.openInMode(dev.zeorez.historicalnations.TerritoryConfig.MapMode.TRADE, null);
                    stage = 24;
                    waitTicks = 0;
                } else if (waitTicks > 80) {
                    throw new AssertionError("HnNetB timeout waiting for Town Market PoliticalScreen");
                }
            } else if (stage == 24 && waitTicks >= 20) {
                var tm = ClientMapState.INSTANCE.townMarket(targetTownId);
                if (tm == null && waitTicks < 80) return;
                if (tm == null || tm.activeShops() < 1) {
                    throw new AssertionError("HnNetB ClientMapState missing TownMarketOverlay");
                }
                mc.setScreen(null);
                mc.getConnection().sendCommand("hnshopack traded");
                stage = 25;
            }
        }
    }

    private static boolean hasVisualAtChunk(int cx, int cz) {
        try {
            Field f = ClientShopVisuals.class.getDeclaredField("chunkVisuals");
            f.setAccessible(true);
            @SuppressWarnings("unchecked")
            Long2ObjectOpenHashMap<List<?>> map = (Long2ObjectOpenHashMap<List<?>>) f.get(ClientShopVisuals.INSTANCE);
            List<?> entries = map.get(MapModels.packChunk(cx, cz));
            return entries != null && !entries.isEmpty();
        } catch (Exception ex) {
            return false;
        }
    }

    private static void sendBuyFromOpenScreen(ShopTradeScreen screen, int pkgs) {
        try {
            Field f = ShopTradeScreen.class.getDeclaredField("view");
            f.setAccessible(true);
            var dto = (dev.zeorez.historicalnations.shop.ShopModels.TradeViewDto) f.get(screen);
            long total = dto.packagePrice() * pkgs;
            ShopNetwork.CHANNEL.sendToServer(new ShopNetwork.ShopTradeRequestPacket(
                    UUID.randomUUID(), dto.shopId(), dto.configRevision(), dto.mode(), pkgs, total
            ));
        } catch (Exception ex) {
            throw new RuntimeException(ex);
        }
    }
}
