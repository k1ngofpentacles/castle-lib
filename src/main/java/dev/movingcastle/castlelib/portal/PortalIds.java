package dev.movingcastle.castlelib.portal;

import dev.movingcastle.castlelib.CastleLib;
import net.minecraft.resources.ResourceLocation;

/**
 * Ids for the portal package: every portal type, carrier, travel method and event id is {@code castlelib:portal/<path>}.
 * Replaces the source mod's {@code id(path)} helper (adapted from AeroPortals, MIT, commit 11d05a3; see NOTICE).
 */
public final class PortalIds {
    /** Path prefix inside the {@code castlelib} namespace. */
    public static final String PATH_PREFIX = "portal/";
    /** Full string prefix, {@code castlelib:portal/}. */
    public static final String PREFIX = CastleLib.MODID + ":" + PATH_PREFIX;

    private PortalIds() {
    }

    public static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, PATH_PREFIX + path);
    }

    public static boolean isOurs(ResourceLocation id) {
        return CastleLib.MODID.equals(id.getNamespace()) && id.getPath().startsWith(PATH_PREFIX);
    }

    /** The short name used in config lists and command output: our ids lose {@code castlelib:portal/}, others stay whole. */
    public static String shortName(ResourceLocation id) {
        return isOurs(id) ? id.getPath().substring(PATH_PREFIX.length()) : id.toString();
    }
}
