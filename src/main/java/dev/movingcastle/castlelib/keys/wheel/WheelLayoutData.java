package dev.movingcastle.castlelib.keys.wheel;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * The menu wheel's dial numbers as data (round 3 {@code layout3.json}, copied to
 * {@code assets/castlelib/gui/menu_wheel_layout.json}). Pure: no client classes, so it is unit-tested. The client reads the file
 * once at resource reload ({@code keys.client.wheel.WheelLayout}) and never again.
 *
 * <p>All coordinates are texels relative to the pivot unless a field says GUI px (the dial is drawn at two texels per GUI px).
 */
public final class WheelLayoutData {
    /** Dial numbers for one menu count (1..8). */
    public static final class Count {
        public final int n;
        /** Radius of the lens circle in GUI px. */
        public final int radius;
        public final boolean smallLens;
        /** Rows move this many GUI px each side at full opening. */
        public final int push;
        /** Rule length when a menu is picked, GUI px. */
        public final int ruleLen;
        /** Frame texture path under the namespace (e.g. {@code textures/gui/menu_radial/astrolabe/fan_3.png}). */
        public final String frameFile;
        /** Frame size and pivot in texels. */
        public final int frameW;
        public final int frameH;
        public final int pivotInFrameX;
        public final int pivotInFrameY;
        /** Lens centres in texels, slot order left to right. */
        public final int[] slotX;
        public final int[] slotY;
        /** Pearl centres on the limb in texels (round 2 manifest 3.5), per slot. */
        public final int[] pearlX;
        public final int[] pearlY;

        Count(int n, int radius, boolean smallLens, int push, int ruleLen, String frameFile, int frameW, int frameH,
              int pivotInFrameX, int pivotInFrameY, int[] slotX, int[] slotY, int[] pearlX, int[] pearlY) {
            this.n = n;
            this.radius = radius;
            this.smallLens = smallLens;
            this.push = push;
            this.ruleLen = ruleLen;
            this.frameFile = frameFile;
            this.frameW = frameW;
            this.frameH = frameH;
            this.pivotInFrameX = pivotInFrameX;
            this.pivotInFrameY = pivotInFrameY;
            this.slotX = slotX;
            this.slotY = slotY;
            this.pearlX = pearlX;
            this.pearlY = pearlY;
        }
    }

    /** Pivot height above the screen's bottom in GUI px (hotbar placement). */
    public final int pivotUp;
    /** The gauge rises this many GUI px (Homeostatic hook). */
    public final int gaugeLift;
    /** Title plate top below the pivot, GUI px. */
    public final int plateDy;
    /** Stop stone distance above the pivot, GUI px. */
    public final int keyRadius;
    /** Standard / small lens half sizes in texels (resting, lit). */
    public final int lensHalf;
    public final int lensLitHalf;
    public final int smallLensHalf;
    public final int smallLensLitHalf;
    private final Count[] counts = new Count[WheelPick.MAX_MENUS + 1];

    private WheelLayoutData(int pivotUp, int gaugeLift, int plateDy, int keyRadius, int lensHalf, int lensLitHalf,
                            int smallLensHalf, int smallLensLitHalf) {
        this.pivotUp = pivotUp;
        this.gaugeLift = gaugeLift;
        this.plateDy = plateDy;
        this.keyRadius = keyRadius;
        this.lensHalf = lensHalf;
        this.lensLitHalf = lensLitHalf;
        this.smallLensHalf = smallLensHalf;
        this.smallLensLitHalf = smallLensLitHalf;
    }

    /** The numbers for {@code n} menus, or null when {@code n} is outside 1..8. */
    public Count count(int n) {
        return n >= 1 && n < counts.length ? counts[n] : null;
    }

    /** Parses the layout file; throws on a missing field (the loader logs it and the dial is not drawn). */
    public static WheelLayoutData parse(JsonObject root) {
        JsonObject lens = root.getAsJsonObject("lens");
        JsonObject std = lens.getAsJsonObject("std");
        JsonObject small = lens.getAsJsonObject("small");
        WheelLayoutData d = new WheelLayoutData(root.get("pivot_up").getAsInt(), root.get("gauge_lift").getAsInt(),
                root.get("plate_dy").getAsInt(), (int) Math.round(root.get("key_r").getAsDouble()),
                std.get("size").getAsInt(), std.get("lit_size").getAsInt(),
                small.get("size").getAsInt(), small.get("lit_size").getAsInt());
        JsonObject cs = root.getAsJsonObject("counts");
        for (int n = 1; n <= WheelPick.MAX_MENUS; n++) {
            JsonObject c = cs.getAsJsonObject(Integer.toString(n));
            JsonArray slots = c.getAsJsonArray("slots");
            int[] sx = new int[slots.size()];
            int[] sy = new int[slots.size()];
            for (int i = 0; i < slots.size(); i++) {
                JsonObject s = slots.get(i).getAsJsonObject();
                sx[i] = s.get("tx").getAsInt();
                sy[i] = s.get("ty").getAsInt();
            }
            if (sx.length != n) {
                throw new IllegalArgumentException("count " + n + " has " + sx.length + " slots");
            }
            double ro = c.get("Ro").getAsDouble();
            int[] px = new int[n];
            int[] py = new int[n];
            for (int i = 0; i < n; i++) {
                double a = Math.toRadians(-90.0 + (i + 0.5) * 180.0 / n);
                px[i] = (int) Math.round(2 * ro * Math.sin(a));
                py[i] = -(int) Math.round(2 * ro * Math.cos(a));
            }
            JsonObject f = c.getAsJsonObject("frame");
            JsonElement lensName = c.get("lens");
            d.counts[n] = new Count(n, c.get("R").getAsInt(), "small".equals(lensName.getAsString()), c.get("push").getAsInt(),
                    c.get("rule_len").getAsInt(), f.get("file").getAsString(), f.get("w").getAsInt(), f.get("h").getAsInt(),
                    f.get("px").getAsInt(), f.get("py").getAsInt(), sx, sy, px, py);
        }
        return d;
    }
}
