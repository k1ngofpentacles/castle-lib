package dev.movingcastle.castlelib.client;

import com.leclowndu93150.thaumaturge.api.research.ResearchConstruct;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.logging.LogUtils;
import com.mojang.math.Axis;
import dev.movingcastle.castlelib.construct.EntityCellSpec;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.Optional;
import java.util.Set;

/**
 * Draws the creature cells of a research construct and answers the host's item questions for them (client only).
 *
 * <p>Nothing here runs unless a construct page is drawn: the placed-cell lists are computed once per construct instance, the
 * creatures are created once per spec string from the current level and kept (still, no AI, never added to the level, never
 * ticked), and both caches are dropped when the client level changes or on logout.
 */
public final class ConstructEntities {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int FULL_BRIGHT = 15728880;
    private static final int PLACED_CACHE_LIMIT = 32;

    /** One creature cell of a construct, in block-map coordinates (the host's {@code (x, ySize-y-1, z)}). */
    private record Placed(int x, int y, int z, EntityCellSpec spec, String key) {
    }

    private static final Map<ResearchConstruct, List<Placed>> PLACED = new IdentityHashMap<>();
    private static final Map<String, Entity> ENTITIES = new HashMap<>();
    private static final Set<String> FAILED = new HashSet<>();
    @Nullable
    private static Level entityLevel;

    private ConstructEntities() {
    }

    /** Called from the draw hook at the end of the host's block batch: the pose is already placed like the blocks. */
    public static void draw(GuiGraphics graphics) {
        ResearchConstruct construct = ConstructDrawContext.construct;
        if (construct == null) return;
        List<Placed> placed = PLACED.get(construct);
        if (placed == null) {
            if (PLACED.size() >= PLACED_CACHE_LIMIT) PLACED.clear();
            placed = place(construct);
            PLACED.put(construct, placed);
        }
        if (placed.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        int layer = ConstructDrawContext.layer;
        PoseStack pose = graphics.pose();
        MultiBufferSource buffers = graphics.bufferSource();
        EntityRenderDispatcher dispatcher = mc.getEntityRenderDispatcher();
        dispatcher.setRenderShadow(false);
        try {
            for (Placed p : placed) {
                if (layer >= 0 && p.y > layer) continue;
                Entity entity = entity(mc.level, p);
                if (entity == null) continue;
                pose.pushPose();
                pose.translate(p.x + 0.5F, p.y, p.z + 0.5F);
                pose.scale(p.spec.scale(), p.spec.scale(), p.spec.scale());
                pose.mulPose(Axis.YP.rotationDegrees(p.spec.yaw()));
                try {
                    dispatcher.render(entity, 0.0, 0.0, 0.0, 0.0F, 0.0F, pose, buffers, FULL_BRIGHT);
                } catch (Throwable t) {
                    FAILED.add(p.key);
                    ENTITIES.remove(p.key);
                    LOGGER.warn("[castlelib] drawing construct cell '{}' failed, it will not be drawn again", p.key, t);
                } finally {
                    pose.popPose();
                }
            }
        } finally {
            dispatcher.setRenderShadow(true);
        }
    }

    /** The host's index walk (y up, z down, x down), keeping the entity cells. */
    private static List<Placed> place(ResearchConstruct c) {
        List<Placed> out = new ArrayList<>();
        int index = 0;
        for (int y = 0; y < c.ySize(); y++) {
            for (int z = c.zSize() - 1; z >= 0; z--) {
                for (int x = c.xSize() - 1; x >= 0; x--) {
                    String cell = c.cells().get(index++);
                    if (!EntityCellSpec.isEntityCell(cell)) continue;
                    Optional<EntityCellSpec> spec = EntityCellSpec.parse(cell);
                    if (spec.isPresent()) out.add(new Placed(x, c.ySize() - y - 1, z, spec.get(), cell));
                }
            }
        }
        return out;
    }

    @Nullable
    private static Entity entity(Level level, Placed p) {
        if (entityLevel != level) {
            ENTITIES.clear();
            FAILED.clear();
            PLACED.clear();
            entityLevel = level;
        }
        if (FAILED.contains(p.key)) return null;
        Entity e = ENTITIES.get(p.key);
        if (e != null) return e;
        EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.getOptional(p.spec.id()).orElse(null);
        if (type == null) return fail(p, "no entity type " + p.spec.id());
        try {
            e = type.create(level);
            if (e == null) return fail(p, "entity type " + p.spec.id() + " could not be created");
            if (p.spec.nbt() != null) e.load(p.spec.nbt().copy());
            e.setPos(0.0, 0.0, 0.0);
            e.tickCount = 0;
            e.setNoGravity(true);
            e.setSilent(true);
            if (e instanceof Mob mob) mob.setNoAi(true);
        } catch (Throwable t) {
            return fail(p, t.toString());
        }
        ENTITIES.put(p.key, e);
        return e;
    }

    @Nullable
    private static Entity fail(Placed p, String why) {
        FAILED.add(p.key);
        LOGGER.warn("[castlelib] construct cell '{}' draws nothing: {}", p.key, why);
        return null;
    }

    /** JEI materials list: the creature's spawn egg when one exists, else nothing. */
    public static List<ItemStack> materials(String cell) {
        Optional<EntityCellSpec> spec = EntityCellSpec.parse(cell);
        if (spec.isEmpty()) return List.of();
        EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.getOptional(spec.get().id()).orElse(null);
        if (type == null) return List.of();
        SpawnEggItem egg = SpawnEggItem.byId(type);
        return egg == null ? List.of() : List.of(new ItemStack(egg));
    }

    /** Drops every cache: level change, logout. */
    public static void clearCaches() {
        ENTITIES.clear();
        FAILED.clear();
        PLACED.clear();
        entityLevel = null;
    }
}
