package dev.movingcastle.castlelib.portal.core;

import dev.movingcastle.castlelib.portal.PortalBootstrap;
import dev.movingcastle.castlelib.portal.PortalIds;
import dev.movingcastle.castlelib.portal.api.AeroPortalsApi;
import dev.movingcastle.castlelib.portal.api.PortalDestination;
import dev.movingcastle.castlelib.portal.api.PortalScanPlan;
import dev.movingcastle.castlelib.portal.config.AeroPortalsConfig;
import dev.movingcastle.castlelib.portal.util.AabbUtil;
import dev.movingcastle.castlelib.portal.util.PortalBlockSearch;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.AABB;

import java.util.List;
import java.util.UUID;

public final class PortalDetector {
    /** Forces the upstream block search (tests flip it by reflection; never set in play). */
    static volatile boolean FORCE_UPSTREAM = false;

    private PortalDetector() {}

    public static void scan(ServerLevel level) {
        ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) return;

        List<ServerSubLevel> subs = container.getAllSubLevels();
        if (subs.isEmpty()) {
            PortalIndex.forgetShips(level);
            return;
        }

        PortalScanPlan plan = AeroPortalsApi.scanPlan();
        if (plan.isEmpty()) return;

        long now = level.getServer().getTickCount();
        double maxVolume = AeroPortalsConfig.MAX_SUBLEVEL_AABB_VOLUME.get();

        PortalIndex.LevelIndex index = (PortalIndex.isActive() && !FORCE_UPSTREAM) ? PortalIndex.forLevel(level, plan) : null;
        if (index != null) PortalIndex.beginScan(index);
        try {
            scanShips(level, subs, plan, index, now, maxVolume);
        } finally {
            if (index != null) PortalIndex.endScan(index);
        }
    }

    private static void scanShips(ServerLevel level, List<ServerSubLevel> subs, PortalScanPlan plan,
                                  PortalIndex.LevelIndex index, long now, double maxVolume) {
        for (ServerSubLevel sub : subs) {
            if (sub.isRemoved()) continue;

            UUID id = sub.getUniqueId();
            if (PortalCooldown.isOnCooldown(id, now)) continue;

            AABB aabb = AabbUtil.worldAabb(sub).inflate(1.0);
            double volume = aabb.getXsize() * aabb.getYsize() * aabb.getZsize();
            if (volume > maxVolume) {
                PortalBootstrap.LOGGER.debug("[CastleLib/portals] skipping sub {} (volume {} > max {})", id, volume, maxVolume);
                continue;
            }

            PortalBlockSearch.Hit hit;
            if (index != null) {
                if (PortalIndex.canSkip(index, id, aabb)) {
                    PortalIndex.touch(index, id);
                    continue;
                }
                hit = PortalIndex.find(level, index, aabb, plan);
                PortalIndex.remember(index, id, aabb, hit != null);
            } else {
                hit = PortalBlockSearch.find(level, aabb, plan);
            }
            if (hit == null) {
                PortalCooldown.noteAwayFromPortal(id, aabb.getCenter());
                continue;
            }
            if (PortalCooldown.isSuppressedUntilLeftPortal(id)) continue;

            dispatch(level, sub, hit);
            PortalCooldown.mark(id, now);
        }
    }

    private static void dispatch(ServerLevel level, ServerSubLevel sub, PortalBlockSearch.Hit hit) {
        PortalBootstrap.LOGGER.debug("[CastleLib/portals] sub {} overlaps {} portal at {} in dim {}",
                sub.getUniqueId(), hit.type().id(), hit.pos(), level.dimension().location());

        PortalDestination destination;
        try {
            destination = hit.type().resolve(level, sub, hit.pos());
        } catch (RuntimeException e) {
            PortalBootstrap.LOGGER.error("[CastleLib/portals] portal type {} threw while resolving a destination at {}",
                    hit.type().id(), hit.pos(), e);
            return;
        }
        if (destination == null) {
            PortalBootstrap.LOGGER.debug("[CastleLib/portals] portal type {} at {} produced no destination; skipping",
                    hit.type().id(), hit.pos());
            return;
        }
        PortalTeleport.dispatch(level, sub, destination);
    }
}
