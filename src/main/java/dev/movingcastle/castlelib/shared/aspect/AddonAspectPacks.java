// Adapted from the Gadomancy port's AddonAspectPacks (LGPL-3.0-or-later, original Gadomancy by Makeo and the Gadomancy team).
// Changes: takes the calling mod's id (the pack path is resolved against that mod's own jar) and adds an any-of-several-mods check
// (Thaumic Bases' infernum pack, which Thaumic Additions or Forbidden Magic enables).
package dev.movingcastle.castlelib.shared.aspect;

import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackSource;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.event.AddPackFindersEvent;

/**
 * Research entries whose note aspects come from an add-on aspect when that add-on is loaded (user, 2026-11-27: the add-on aspect fallback rule).
 * The entry in the main data carries the host fallback; a pack in the calling mod's own jar holds the same entry id with the add-on's aspect and
 * is added, always active and on top of the mod's own data, only when the add-on is loaded (so the file replaces the fallback). The pack data
 * stays in each port's jar; call from the port's {@code AddPackFindersEvent} listener (mod bus).
 */
public final class AddonAspectPacks {
    private AddonAspectPacks() {
    }

    /** Adds the pack at {@code path} in {@code ownerModId}'s jar when {@code addonModId} is loaded (Gadomancy's call shape, one mod). */
    public static void add(AddPackFindersEvent event, String ownerModId, String addonModId, String path, String title) {
        addIfAny(event, ownerModId, List.of(addonModId), path, title);
    }

    /** As {@link #add}, enabled when any one of {@code addonModIds} is loaded (Thaumic Bases' OR-check). */
    public static void addIfAny(AddPackFindersEvent event, String ownerModId, List<String> addonModIds, String path, String title) {
        if (event.getPackType() != PackType.SERVER_DATA) {
            return;
        }
        if (anyLoaded(addonModIds)) {
            event.addPackFinders(ResourceLocation.fromNamespaceAndPath(ownerModId, path), PackType.SERVER_DATA, Component.literal(title),
                    PackSource.FEATURE, true, Pack.Position.TOP);
        }
    }

    /** True when at least one of the mod ids is loaded. */
    public static boolean anyLoaded(List<String> modIds) {
        ModList mods = ModList.get();
        for (String id : modIds) {
            if (mods.isLoaded(id)) {
                return true;
            }
        }
        return false;
    }
}
