package dev.movingcastle.castlelib.keys.client;

import dev.movingcastle.castlelib.keys.GateLogic;
import dev.movingcastle.castlelib.keys.KeyRule;
import dev.movingcastle.castlelib.keys.KeysConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.client.settings.IKeyConflictContext;

/**
 * Wraps a mapping's own conflict context so the key is inert and out of conflicts while its rule fails. The rule is read
 * only when something asks (a press lookup, the Controls screen), never per tick. With no local player (title screen) only
 * {@link KeyRule#always()} passes.
 */
public final class GatedContext implements IKeyConflictContext {
    private final KeyRule rule;
    private final IKeyConflictContext inner;
    private final boolean legacy;

    GatedContext(KeyRule rule, IKeyConflictContext inner, boolean legacy) {
        this.rule = rule;
        this.inner = inner;
        this.legacy = legacy;
    }

    /** Whether the key would do something now. */
    public boolean open() {
        Player player = Minecraft.getInstance().player;
        boolean passes = player == null ? rule == KeyRule.ALWAYS : rule.test(player);
        return GateLogic.open(passes, legacy, KeysConfig.showLegacyMenuKeys());
    }

    boolean legacy() {
        return legacy;
    }

    @Override
    public boolean isActive() {
        return GateLogic.active(open(), inner.isActive());
    }

    @Override
    public boolean conflicts(IKeyConflictContext other) {
        boolean otherOpen = true;
        if (other instanceof GatedContext g) {
            otherOpen = g.open();
            other = g.inner;
        }
        return GateLogic.conflicts(open(), otherOpen, inner.conflicts(other));
    }
}
