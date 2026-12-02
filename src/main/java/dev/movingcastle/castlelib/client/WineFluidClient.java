package dev.movingcastle.castlelib.client;

import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.content.WineContent;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.extensions.common.IClientFluidTypeExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;

/**
 * The two wine fluids on vanilla water's still and flowing textures by reference, tinted (part 2c4). No sprite of our own.
 */
@EventBusSubscriber(modid = CastleLib.MODID, value = Dist.CLIENT)
public final class WineFluidClient {
    private static final ResourceLocation STILL = ResourceLocation.withDefaultNamespace("block/water_still");
    private static final ResourceLocation FLOW = ResourceLocation.withDefaultNamespace("block/water_flow");

    private WineFluidClient() {
    }

    private static IClientFluidTypeExtensions tinted(int argb) {
        return new IClientFluidTypeExtensions() {
            @Override
            public ResourceLocation getStillTexture() {
                return STILL;
            }

            @Override
            public ResourceLocation getFlowingTexture() {
                return FLOW;
            }

            @Override
            public int getTintColor() {
                return argb;
            }
        };
    }

    @SubscribeEvent
    public static void fluids(RegisterClientExtensionsEvent event) {
        event.registerFluidType(tinted(PhysicColors.WINE_TINT), WineContent.WINE_TYPE.get());
        event.registerFluidType(tinted(PhysicColors.FORTIFIED_TINT), WineContent.FORTIFIED_TYPE.get());
    }
}
