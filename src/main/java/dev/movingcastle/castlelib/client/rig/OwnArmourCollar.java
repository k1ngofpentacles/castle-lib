package dev.movingcastle.castlelib.client.rig;

import com.mojang.blaze3d.platform.NativeImage;
import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.rig.OwnArmourCollarMath;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Own-view chestplate collar (brief castle-lib-own-armour-collar, PROVISIONAL(own-armour-collar-fill)): a copy of an armour texture with the body front's
 * transparent top rows filled ({@link OwnArmourCollarMath}), made once per texture on first use and cached. Reached only from the armour layer's draw
 * while the own body is drawn; idle cost none, per frame one map lookup per chest layer. Cleared and released on a client resource reload.
 */
@EventBusSubscriber(modid = CastleLib.MODID, value = Dist.CLIENT)
public final class OwnArmourCollar {
    private static final Logger LOGGER = LoggerFactory.getLogger("castlelib");
    private static final Map<ResourceLocation, ResourceLocation> CACHE = new HashMap<>();
    private static final Set<ResourceLocation> DERIVED = new HashSet<>();

    private OwnArmourCollar() {}

    @SubscribeEvent
    public static void onRegister(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((net.minecraft.server.packs.resources.ResourceManagerReloadListener) manager -> clear());
    }

    /** Releases every derived texture and forgets the cache. */
    public static void clear() {
        net.minecraft.client.renderer.texture.TextureManager tm = Minecraft.getInstance().getTextureManager();
        for (ResourceLocation d : DERIVED) tm.release(d);
        DERIVED.clear();
        CACHE.clear();
    }

    public static ResourceLocation forOwnView(ResourceLocation tex) {
        ResourceLocation got = CACHE.get(tex);
        if (got != null) return got;
        ResourceLocation made = make(tex);
        CACHE.put(tex, made);
        return made;
    }

    private static ResourceLocation make(ResourceLocation tex) {
        Minecraft mc = Minecraft.getInstance();
        ResourceManager rm = mc.getResourceManager();
        try (InputStream in = rm.getResourceOrThrow(tex).open(); NativeImage img = NativeImage.read(NativeImage.Format.RGBA, in)) { // RGBA forced: getPixelsRGBA refuses a 3-channel image
            int w = img.getWidth(), h = img.getHeight();
            int[] px = img.getPixelsRGBA();
            if (OwnArmourCollarMath.fill(px, w, h) == 0) return tex;
            NativeImage copy = new NativeImage(w, h, false);
            for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) copy.setPixelRGBA(x, y, px[y * w + x]);
            ResourceLocation id = ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "own_collar/" + tex.getNamespace() + "/" + tex.getPath());
            mc.getTextureManager().register(id, new DynamicTexture(copy));
            DERIVED.add(id);
            return id;
        } catch (Exception e) {
            LOGGER.warn("[castlelib] own armour collar: {} unreadable, drawn as is ({})", tex, e.toString());
            return tex;
        }
    }
}
