package dev.movingcastle.castlelib.combat.dodge;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.movingcastle.castlelib.CastleLib;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.AddReloadListenerEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * PROVISIONAL(dodge-roll-v1) (combat executive order 2026-12-11, part 5b): the dodge's numbers as data,
 * {@code data/castlelib/castlelib/dodge.json}: {@code cooldown} (ticks, base), {@code iframes} (ticks, base) and {@code push_scale} (a multiplier of
 * the roll's travel table, 1.0). They were constants of {@link Dodge} (GUESS, card C-1). The server reads the file on every data reload and sends the
 * three values to every player at login and on {@code /reload} ({@link DodgeSync}); the client keeps its own copy, so the two sides' cooldown and the
 * client's push come from the same file. A bad file keeps the defaults (one WARN). The two copies are separate fields: an integrated server shares the
 * JVM with its client.
 */
@EventBusSubscriber(modid = CastleLib.MODID)
public final class DodgeData {
    private static final Logger LOG = LoggerFactory.getLogger("castlelib/dodge");
    /** Where the numbers live: {@code data/castlelib/castlelib/dodge.json}. */
    public static final ResourceLocation FILE = ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "castlelib/dodge.json");

    /**
     * The four numbers. {@code pushScale} multiplies the travel table (1.0 = the table as recorded). {@code iframesDelay} (PROVISIONAL(dodge-iframes-late)):
     * ticks from the server's accept to the first i-frame tick; the window is open on accept + delay .. accept + delay + iframes - 1.
     */
    public record Values(int cooldown, int iframes, int iframesDelay, double pushScale, int backIframes, int backIframesDelay) {
        public Values {
            if (cooldown < 1 || iframes < 1 || iframesDelay < 0 || iframesDelay > MAX_DELAY || !(pushScale >= 0.0) || !Double.isFinite(pushScale)
                    || backIframes < 1 || backIframesDelay < 0 || backIframesDelay > MAX_DELAY) {
                throw new IllegalArgumentException("dodge data out of range: " + cooldown + ", " + iframes + ", " + iframesDelay + ", " + pushScale + ", back " + backIframes + "/" + backIframesDelay);
            }
        }

        /** The four global numbers; the backward dodge (the backstep) takes the same window as every other direction. */
        public Values(int cooldown, int iframes, int iframesDelay, double pushScale) {
            this(cooldown, iframes, iframesDelay, pushScale, iframes, iframesDelay);
        }

        /**
         * PROVISIONAL(backstep-v2-window): the i-frame length of the dodge of direction code {@code dirCode} ({@code AnimSignalMath}: 0 front, 1 back, 2 left, 3 right): the file's
         * {@code back.iframes} for the backward dodge (the backstep), {@code iframes} for the others.
         */
        public int iframesFor(int dirCode) {
            return (dirCode & 3) == 1 ? backIframes : iframes;
        }

        /** The i-frame delay of the dodge of direction code {@code dirCode}: {@code back.iframes_delay} for the backward dodge, {@code iframes_delay} for the others. */
        public int delayFor(int dirCode) {
            return (dirCode & 3) == 1 ? backIframesDelay : iframesDelay;
        }
    }

    /** The largest {@code iframes_delay} the file may name (ticks): a window never starts after the roll's get-up. */
    public static final int MAX_DELAY = 40;

    /** What the file says when it is missing or bad: the numbers the constants held (cooldown 20, i-frames 7 after a delay of 5, push 1.0). */
    public static final Values DEFAULT = new Values(Dodge.DODGE_COOLDOWN, Dodge.IFRAME_TICKS, Dodge.IFRAME_DELAY_TICKS, 1.0, Dodge.BACKSTEP_IFRAME_TICKS, Dodge.BACKSTEP_IFRAME_DELAY_TICKS);

    private static volatile Values server = DEFAULT;
    private static volatile Values client = DEFAULT;
    /** Client: the scaled cooldown the server accepted the last dodge with, and a counter that changes with every accept ({@link DodgeSync}). */
    private static volatile int acceptedCooldown;
    private static volatile int acceptSeq;

    private DodgeData() {
    }

    /** The values the server runs on (server thread). */
    public static Values server() {
        return server;
    }

    /** The values the server last sent this client (client thread). */
    public static Values client() {
        return client;
    }

    /** The values for {@code entity}'s side. */
    public static Values forSide(boolean clientSide) {
        return clientSide ? client : server;
    }

    public static void setClient(Values v) {
        client = v;
    }

    /** The server accepted a dodge of this client's player with this (physiology scaled) cooldown, in ticks. */
    public static void accepted(int cooldownTicks) {
        acceptedCooldown = cooldownTicks;
        acceptSeq++;
    }

    /** Client: the game tick until which the server says the roll holds the player (accept tick + recovery), from the last accept ({@link DodgeSync}). */
    private static volatile long acceptedRollUntil = Long.MIN_VALUE;

    /** Client: the server's "rolling until" of the last accept. */
    public static long acceptedRollUntil() {
        return acceptedRollUntil;
    }

    /** The server accepted a dodge: its scaled cooldown and the game tick the roll ends (see {@link RollGate}). */
    public static void accepted(int cooldownTicks, long rollUntil) {
        acceptedRollUntil = rollUntil;
        accepted(cooldownTicks);
    }

    /** Client: a number that changes whenever an accept arrives. */
    public static int acceptSeq() {
        return acceptSeq;
    }

    /** Client: the cooldown of the last accept. */
    public static int acceptedCooldown() {
        return acceptedCooldown;
    }

    /** Parses the file's JSON; a missing key keeps the default's value. Throws on a bad value. */
    public static Values parse(JsonElement json) {
        JsonObject o = json.getAsJsonObject();
        int cooldown = o.has("cooldown") ? o.get("cooldown").getAsInt() : DEFAULT.cooldown();
        int iframes = o.has("iframes") ? o.get("iframes").getAsInt() : DEFAULT.iframes();
        int delay = o.has("iframes_delay") ? o.get("iframes_delay").getAsInt() : DEFAULT.iframesDelay();
        double push = o.has("push_scale") ? o.get("push_scale").getAsDouble() : DEFAULT.pushScale();
        // PROVISIONAL(backstep-v2-window): "back": {"iframes": 4, "iframes_delay": 2}, the backward dodge's own window. A missing "back" block, or a missing key in it, takes DEFAULT's
        // backward window (4 / 2), NOT this file's global iframes / iframes_delay, as every other key here keeps the default's value. (Ask the executive if the global value is wanted instead.)
        int backIframes = DEFAULT.backIframes(), backDelay = DEFAULT.backIframesDelay();
        if (o.has("back")) {
            JsonObject b = o.getAsJsonObject("back");
            backIframes = b.has("iframes") ? b.get("iframes").getAsInt() : backIframes;
            backDelay = b.has("iframes_delay") ? b.get("iframes_delay").getAsInt() : backDelay;
        }
        return new Values(cooldown, iframes, delay, push, backIframes, backDelay);
    }

    /** Tests: sets the server copy. */
    public static void setServerForTest(Values v) {
        server = v;
    }

    /** Tests: sets the client copy. */
    public static void setClientForTest(Values v) {
        client = v;
    }

    @SubscribeEvent
    public static void onAddListeners(AddReloadListenerEvent event) {
        event.addListener((ResourceManagerReloadListener) DodgeData::reload);
    }

    private static void reload(ResourceManager rm) {
        Values v = DEFAULT;
        try {
            var res = rm.getResource(FILE);
            if (res.isPresent()) {
                try (var reader = res.get().openAsReader()) {
                    v = parse(JsonParser.parseReader(reader));
                }
            }
        } catch (java.io.IOException | RuntimeException e) {
            LOG.warn("Castle Lib: dodge.json ignored, the defaults stand: {}", e.getMessage());
            v = DEFAULT;
        }
        server = v;
    }
}
