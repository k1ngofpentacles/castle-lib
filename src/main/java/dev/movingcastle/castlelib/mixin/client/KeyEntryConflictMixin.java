package dev.movingcastle.castlelib.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.movingcastle.castlelib.keys.client.CastleKeys;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.screens.options.controls.KeyBindsList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Dynamic keybinds (lq-171): an unavailable key takes no part in conflicts. {@code KeyMapping.same} ends with a plain
 * key-equality fallback after its context checks (KeyMapping.java:166 in NeoForge 21.1.265), so a gated context alone
 * cannot keep a hidden key from marking a visible key red in the Controls list. Only the red mark is affected; key presses
 * already skip unavailable keys through their conflict context.
 */
@Mixin(KeyBindsList.KeyEntry.class)
public abstract class KeyEntryConflictMixin {
    @WrapOperation(method = "refreshEntry",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/KeyMapping;same(Lnet/minecraft/client/KeyMapping;)Z"))
    private boolean castlelib$ignoreUnavailable(KeyMapping self, KeyMapping other, Operation<Boolean> original) {
        if (!CastleKeys.isAvailable(self) || !CastleKeys.isAvailable(other)) {
            return false;
        }
        return original.call(self, other);
    }

    /** Same rule for the modifier check: a UNIVERSAL context's {@code conflicts} is true for any other context. */
    @WrapOperation(method = "refreshEntry",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/KeyMapping;hasKeyModifierConflict(Lnet/minecraft/client/KeyMapping;)Z"))
    private boolean castlelib$ignoreUnavailableModifier(KeyMapping self, KeyMapping other, Operation<Boolean> original) {
        if (!CastleKeys.isAvailable(self) || !CastleKeys.isAvailable(other)) {
            return false;
        }
        return original.call(self, other);
    }
}
