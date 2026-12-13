package dev.movingcastle.castlelib.combat.dodge.client;

import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.combat.dodge.RollGate;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.InputEvent;

/**
 * PROVISIONAL(roll-hands-busy): the client's side of the roll's gate ({@link RollGate}). Every click that goes through the pick is refused while the local
 * player rolls: attack (the strike click, mining start and CONTINUE: vanilla posts the same event from {@code Minecraft.continueAttack} every tick the key
 * is held), use (eat, drink, bow, cast, shield, placing, using blocks and entities) and pick block. The event is cancelled and the swing switched off, so the
 * arm does not swing and no packet is sent; nothing is buffered, nothing spent. Vanilla ({@code Minecraft.handleKeybinds}) has consumed the click already:
 * from the end of the roll a new click works as normal. The crosshair is not touched. One boolean-and-long read per click; idle costs nothing.
 */
@EventBusSubscriber(modid = CastleLib.MODID, value = Dist.CLIENT)
public final class RollHandsClient {
    private RollHandsClient() {
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onInput(InputEvent.InteractionKeyMappingTriggered event) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player != null && RollGate.isRolling(player)) {
            event.setCanceled(true);
            event.setSwingHand(false);
        } else if (player != null && event.isAttack()) {
            RollDrive.yieldToBlow(player); // PROVISIONAL(backstep-v2-window): the gate is open (the feet are down): a blow ends a backstep's drive and stops its clip (a roll never yields)
        }
    }
}
