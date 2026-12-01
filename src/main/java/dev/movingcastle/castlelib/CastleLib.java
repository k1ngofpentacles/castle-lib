package dev.movingcastle.castlelib;

import dev.movingcastle.castlelib.fixes.CastleLibFixes;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;

/**
 * Castle Lib: shared hooks for Thaumaturge add-ons. Nothing is registered on the server; the creature-cell parser
 * ({@code construct.EntityCellSpec}) is common code, everything that draws lives under {@code client}.
 */
@Mod(CastleLib.MODID)
public final class CastleLib {
    public static final String MODID = "castlelib";

    public CastleLib(IEventBus modBus, ModContainer container) {
        CastleLibFixes.init(modBus, container);
        dev.movingcastle.castlelib.mobcast.CastRegistries.init(modBus);
    }
}
