/**
 * Mixins that fix bugs in Thaumaturge 1.1.1 (config {@code castlelib.fixes.mixins.json}, common side, not required).
 * <p>
 * Rules, one per line:
 * <ul>
 *   <li>One mixin per fix, named for the fix; {@code remap = false}; {@code @Inject} only (no overwrite, no redirect).</li>
 *   <li>Each handler first checks {@code CastleLibFixes.on(Fix.X)} and returns at once when the player switched it off.</li>
 *   <li>The plugin applies a mixin from this package only when Thaumaturge is exactly {@code 1.1.1}; a newer
 *       Thaumaturge fixes things upstream, so no double fix.</li>
 *   <li>{@code require = 0}: a moved target never stops the game.</li>
 *   <li>Each fix lands with a GameTest that fails on 1.1.1 without it.</li>
 * </ul>
 */
package dev.movingcastle.castlelib.mixin.fixes;
