package dev.movingcastle.castlelib.world.brain.client;

import dev.movingcastle.castlelib.CastleLib;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

/** lq-333 p2d: adds {@link EyeShineLayer} to the wolf and fox renderers (mod bus, client only). */
@EventBusSubscriber(modid = CastleLib.MODID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
public final class EyeShineLayers {
    public static final ResourceLocation WOLF_TEXTURE =
            ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "textures/entity/world_brain/wolf_eyeshine.png");
    public static final ResourceLocation FOX_TEXTURE =
            ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "textures/entity/world_brain/fox_eyeshine.png");

    private EyeShineLayers() {
    }

    @SubscribeEvent
    public static void onAddLayers(EntityRenderersEvent.AddLayers event) {
        add(event, EntityType.WOLF, WOLF_TEXTURE);
        add(event, EntityType.FOX, FOX_TEXTURE);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void add(EntityRenderersEvent.AddLayers event, EntityType<?> type, ResourceLocation texture) {
        EntityRenderer<?> renderer = event.getRenderer((EntityType) type);
        if (renderer instanceof LivingEntityRenderer living) {
            living.addLayer(new EyeShineLayer<LivingEntity, EntityModel<LivingEntity>>(living, texture));
        }
    }
}
