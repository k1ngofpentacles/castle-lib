package dev.movingcastle.castlelib.structure;

import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.data.CastleTable;
import dev.movingcastle.castlelib.data.CastleTables;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nullable;
import com.mojang.serialization.Codec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Structure palette swap (lq-195 part 3; the idea is from another modder's library, the design and code are Castle Lib's own).
 * A structure is saved in placeholder blocks (the role families of the {@code castlelib/palette_roles} table) and re-skinned
 * as it is placed into a faction palette ({@code castlelib/palettes} table), or a deterministic mix of palettes.
 *
 * <p>A family id such as {@code minecraft:dark_oak} expands through {@link #SUFFIXES}; a plain block id maps to the role's
 * full block ({@code _planks}) and also expands if suffixed siblings exist. Cost: lookup maps are built once per table
 * generation; per block one identity-map lookup, nothing for other blocks.
 *
 * <p>Registered only when {@code Feature.STRUCTURE_PALETTES} is required: see {@link #registerTables} and {@link #register}.
 */
public final class PaletteSwap {
    private static final Logger LOG = LoggerFactory.getLogger("castlelib_palettes");

    /** The fixed suffix table. {@code _planks} is also the key of a role's full block. */
    public static final List<String> SUFFIXES = List.of("_planks", "_stairs", "_slab", "_fence", "_fence_gate", "_door",
            "_trapdoor", "_log", "_wood", "_button", "_pressure_plate", "_wall");
    private static final String FULL = "_planks";

    private static volatile CastleTable<PaletteData> palettes;
    private static volatile CastleTable<Map<String, ResourceLocation>> roles;
    private static volatile Index index = new Index(-1, -1);

    private PaletteSwap() {
    }

    /** Registers the two tables; from the feature freeze, only when the feature is on. */
    public static void registerTables() {
        palettes = CastleTables.register(ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "palettes"),
                "castlelib/palettes", PaletteData.CODEC);
        roles = CastleTables.register(ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "palette_roles"),
                "castlelib/palette_roles", Codec.unboundedMap(Codec.STRING, ResourceLocation.CODEC));
    }

    /** Registers the processor type {@code castlelib:palette}; from the registry event, only when the feature is on. */
    public static void register(RegisterEvent event) {
        event.register(Registries.STRUCTURE_PROCESSOR, helper ->
                helper.register(ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "palette"), PaletteProcessor.TYPE));
    }

    @Nullable
    public static CastleTable<PaletteData> palettesTable() {
        return palettes;
    }

    // ---- the swap -------------------------------------------------------------------------------------------------

    /**
     * Returns the state to place instead of {@code state}: the same instance when it is not a placeholder (or its palette has
     * no target), otherwise the target block with every property the two share copied by name and value.
     */
    public static BlockState swap(BlockState state, List<WeightedPalette> mix, int cell, long seed, BlockPos pos) {
        CastleTable<PaletteData> pt = palettes;
        if (pt == null || mix.isEmpty()) {
            return state;
        }
        Index idx = current(pt);
        Block block = state.getBlock();
        Slot slot = idx.placeholders.get(block);
        if (slot == null && !idx.overrideKeys.containsKey(block)) {
            return state;
        }
        ResourceLocation chosen = pick(mix, cell, seed, pos);
        Compiled compiled = idx.palettes.get(chosen);
        if (compiled == null) {
            if (idx.unknownWarned.add(chosen)) {
                LOG.warn("structure names palette {}, which no castlelib/palettes file defines; placeholders left as they are", chosen);
            }
            return state;
        }
        BlockState target = compiled.overrides.get(block);
        if (target == null && slot != null) {
            target = compiled.bySlot.get(slot);
            if (target == null && compiled.warned.add(slot)) {
                LOG.warn("palette {} has no block for role {} suffix {}; placeholder left as it is", chosen, slot.role, slot.suffix);
            }
        }
        return target == null ? state : copyProperties(state, target);
    }

    /** The palette this position takes from a mix: a hash of (seed, floor(pos / cell)), weighted. */
    public static ResourceLocation pick(List<WeightedPalette> mix, int cell, long seed, BlockPos pos) {
        if (mix.size() == 1) {
            return mix.get(0).palette();
        }
        int total = 0;
        for (int i = 0; i < mix.size(); i++) {
            total += mix.get(i).weight();
        }
        long h = hash(seed, Math.floorDiv(pos.getX(), cell), Math.floorDiv(pos.getY(), cell), Math.floorDiv(pos.getZ(), cell));
        int r = (int) Long.remainderUnsigned(h, total);
        for (int i = 0; i < mix.size(); i++) {
            r -= mix.get(i).weight();
            if (r < 0) {
                return mix.get(i).palette();
            }
        }
        return mix.get(mix.size() - 1).palette();
    }

    private static long hash(long seed, int x, int y, int z) {
        long h = seed + 0x9E3779B97F4A7C15L;
        h = mix64(h ^ x * 0xBF58476D1CE4E5B9L);
        h = mix64(h ^ y * 0x94D049BB133111EBL);
        h = mix64(h ^ z * 0x9E3779B97F4A7C15L);
        return h;
    }

    private static long mix64(long z) {
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    private static BlockState copyProperties(BlockState from, BlockState to) {
        for (Property<?> p : from.getProperties()) {
            Property<?> tp = to.getBlock().getStateDefinition().getProperty(p.getName());
            if (tp != null) {
                to = withValue(to, tp, nameOf(p, from));
            }
        }
        return to;
    }

    private static <T extends Comparable<T>> String nameOf(Property<T> p, BlockState s) {
        return p.getName(s.getValue(p));
    }

    private static <T extends Comparable<T>> BlockState withValue(BlockState s, Property<T> p, String name) {
        Optional<T> v = p.getValue(name);
        return v.isPresent() ? s.setValue(p, v.get()) : s;
    }

    // ---- the index ------------------------------------------------------------------------------------------------

    private record Slot(String role, String suffix) {
    }

    private static final class Compiled {
        final IdentityHashMap<Slot, BlockState> bySlot = new IdentityHashMap<>();
        final IdentityHashMap<Block, BlockState> overrides = new IdentityHashMap<>();
        final Set<Slot> warned = ConcurrentHashMap.newKeySet();
    }

    private static final class Index {
        final int paletteGen;
        final int roleGen;
        final Map<Slot, Slot> slots = new HashMap<>();
        final IdentityHashMap<Block, Slot> placeholders = new IdentityHashMap<>();
        final IdentityHashMap<Block, Boolean> overrideKeys = new IdentityHashMap<>();
        final Map<ResourceLocation, Compiled> palettes = new HashMap<>();
        /** Palette ids a structure named that the table lacks: one WARN each per table generation. */
        final Set<ResourceLocation> unknownWarned = ConcurrentHashMap.newKeySet();

        Index(int paletteGen, int roleGen) {
            this.paletteGen = paletteGen;
            this.roleGen = roleGen;
        }

        Slot slot(String role, String suffix) {
            Slot s = new Slot(role, suffix);
            return slots.computeIfAbsent(s, k -> k);
        }
    }

    private static Index current(CastleTable<PaletteData> pt) {
        Index idx = index;
        CastleTable<Map<String, ResourceLocation>> rt = roles;
        int pg = pt.generation();
        int rg = rt == null ? 0 : rt.generation();
        if (idx.paletteGen == pg && idx.roleGen == rg) {
            return idx;
        }
        synchronized (PaletteSwap.class) {
            idx = index;
            if (idx.paletteGen != pg || idx.roleGen != rg) {
                idx = build(pt, rt, pg, rg);
                index = idx;
            }
            return idx;
        }
    }

    private static Index build(CastleTable<PaletteData> pt, @Nullable CastleTable<Map<String, ResourceLocation>> rt, int pg, int rg) {
        Index idx = new Index(pg, rg);
        if (rt != null) {
            for (Map<String, ResourceLocation> file : rt.all().values()) {
                for (Map.Entry<String, ResourceLocation> role : file.entrySet()) {
                    for (Map.Entry<String, Block> e : expand(role.getValue()).entrySet()) {
                        Slot was = idx.placeholders.put(e.getValue(), idx.slot(role.getKey(), e.getKey()));
                        if (was != null && !was.role.equals(role.getKey())) {
                            LOG.warn("palette roles: block {} is a placeholder for both {} and {}; {} wins", e.getValue(), was.role, role.getKey(), role.getKey());
                        }
                    }
                }
            }
        }
        for (Map.Entry<ResourceLocation, PaletteData> entry : pt.all().entrySet()) {
            Compiled c = new Compiled();
            for (Map.Entry<String, ResourceLocation> role : entry.getValue().roles().entrySet()) {
                for (Map.Entry<String, Block> e : expand(role.getValue()).entrySet()) {
                    c.bySlot.put(idx.slot(role.getKey(), e.getKey()), e.getValue().defaultBlockState());
                }
            }
            for (Map.Entry<ResourceLocation, ResourceLocation> o : entry.getValue().blocks().entrySet()) {
                Optional<Block> from = BuiltInRegistries.BLOCK.getOptional(o.getKey());
                Optional<Block> to = BuiltInRegistries.BLOCK.getOptional(o.getValue());
                if (from.isPresent() && to.isPresent()) {
                    c.overrides.put(from.get(), to.get().defaultBlockState());
                    idx.overrideKeys.put(from.get(), Boolean.TRUE);
                } else {
                    LOG.warn("palette {}: block override {} -> {} names an unknown block, skipped", entry.getKey(), o.getKey(), o.getValue());
                }
            }
            idx.palettes.put(entry.getKey(), c);
        }
        return idx;
    }

    /** suffix to block for a family or plain id; a plain block also takes the full-block key unless the family has one. */
    private static Map<String, Block> expand(ResourceLocation base) {
        Map<String, Block> out = new LinkedHashMap<>();
        for (String suffix : SUFFIXES) {
            BuiltInRegistries.BLOCK.getOptional(base.withPath(base.getPath() + suffix)).ifPresent(b -> out.put(suffix, b));
        }
        BuiltInRegistries.BLOCK.getOptional(base).ifPresent(b -> out.putIfAbsent(FULL, b));
        return out;
    }
}
