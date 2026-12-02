package dev.movingcastle.castlelib.portal.compat;

import dev.movingcastle.castlelib.portal.PortalBootstrap;
import dev.movingcastle.castlelib.portal.PortalIds;
import dev.movingcastle.castlelib.portal.api.SubLevelTransferEvent;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;

import java.lang.reflect.Field;

public final class SimulatedDockingFixup {
    private static final String SIMULATED_MOD_ID = "simulated";
    private static final String DOCKING_BE_CLASS_NAME = "dev.simulated_team.simulated.content.blocks.docking_connector.DockingConnectorBlockEntity";
    private static final String OTHER_POS_FIELD = "otherConnectorPosition";

    private static volatile boolean attempted = false;
    private static volatile Class<?> dockingClass = null;
    private static volatile Field otherPosField = null;

    private SimulatedDockingFixup() {}

    @SubscribeEvent
    public static void onSubLevelTransfer(SubLevelTransferEvent event) {
        if (!ModList.get().isLoaded(SIMULATED_MOD_ID)) return;
        if (!resolveReflectionTargets()) return;

        ServerSubLevel sub = event.newSub();
        int updated = remapDockingPositions(sub, event);
        if (updated > 0) {
            PortalBootstrap.LOGGER.debug("[CastleLib/portals] remapped {} Simulated docking-connector position(s) on sub {}",
                    updated, event.subUuid());
        }
    }

    private static boolean resolveReflectionTargets() {
        if (attempted) return dockingClass != null && otherPosField != null;
        synchronized (SimulatedDockingFixup.class) {
            if (attempted) return dockingClass != null && otherPosField != null;
            attempted = true;
            try {
                Class<?> cls = Class.forName(DOCKING_BE_CLASS_NAME);
                Field field = cls.getField(OTHER_POS_FIELD);
                dockingClass = cls;
                otherPosField = field;
                return true;
            } catch (ClassNotFoundException e) {
                PortalBootstrap.LOGGER.debug("[CastleLib/portals] Simulated docking-connector class not present; skipping fixup");
                return false;
            } catch (NoSuchFieldException e) {
                PortalBootstrap.LOGGER.warn("[CastleLib/portals] Simulated docking-connector field '{}' not found on {} (Simulated API changed?)",
                        OTHER_POS_FIELD, DOCKING_BE_CLASS_NAME);
                return false;
            }
        }
    }

    private static int remapDockingPositions(ServerSubLevel sub, SubLevelTransferEvent event) {
        int updated = 0;
        for (var chunkHolder : sub.getPlot().getLoadedChunks()) {
            LevelChunk chunk = chunkHolder.getChunk();
            for (BlockEntity be : chunk.getBlockEntities().values()) {
                if (!dockingClass.isInstance(be)) continue;
                try {
                    BlockPos current = (BlockPos) otherPosField.get(be);
                    if (current == null) continue;
                    BlockPos remapped = event.remapPlotPos(current);
                    if (remapped.equals(current)) continue;
                    otherPosField.set(be, remapped);
                    be.setChanged();
                    PortalBootstrap.LOGGER.debug("[CastleLib/portals] DockingConnectorBlockEntity @ {} otherConnectorPosition: {} -> {}",
                            be.getBlockPos(), current, remapped);
                    updated++;
                } catch (IllegalAccessException ex) {
                    PortalBootstrap.LOGGER.error("[CastleLib/portals] failed to access {}: {}", OTHER_POS_FIELD, ex.getMessage());
                }
            }
        }
        return updated;
    }
}
