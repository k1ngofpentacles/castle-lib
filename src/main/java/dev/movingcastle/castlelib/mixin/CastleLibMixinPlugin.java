package dev.movingcastle.castlelib.mixin;

import dev.movingcastle.castlelib.fixes.CastleLibFixes;
import net.neoforged.fml.loading.LoadingModList;
import net.neoforged.fml.loading.moddiscovery.ModFileInfo;
import net.neoforged.neoforgespi.language.IModInfo;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

/**
 * Two jobs, both at load time (no Minecraft classes touched):
 * <ul>
 *   <li>{@code ResearchConstructCategoryMixin} targets a Thaumaturge class that only loads with JEI; it is applied only when
 *       JEI is installed, so a JEI-less client never has the target looked up.</li>
 *   <li>The draw hook is {@code require = 0} (a miss must not stop the game); after the mixin has applied to
 *       {@code RecipeDisplayWidget} this plugin scans the transformed class for the call to our hook and records the result
 *       in a system property (visible across class loaders), which the client setup reads and logs.</li>
 * </ul>
 */
public final class CastleLibMixinPlugin implements IMixinConfigPlugin {
    public static final String RECIPE_DISPLAY_WIDGET = "com.leclowndu93150.thaumaturge.client.render.research.RecipeDisplayWidget";
    private static final String JEI_MIXIN = "dev.movingcastle.castlelib.mixin.client.ResearchConstructCategoryMixin";
    /** Name of the draw handler in {@code RecipeDisplayWidgetMixin}; keep in step. */
    private static final String HOOK_HANDLER = "castlelib$drawCreatures";
    private static final String PROPERTY = "castlelib.drawHookApplied";
    public static final String THAUMONOMICON_BROWSER_SCREEN = "com.leclowndu93150.thaumaturge.client.screen.research.ThaumonomiconBrowserScreen";
    /** Handler names in {@code ResearchBackgroundMixin}; keep in step. */
    private static final String BG_STORE = "castlelib$store";
    private static final String BG_DRAW = "castlelib$one_copy";
    private static final String BG_PROPERTY = "castlelib.backgroundHookApplied";
    private static final Logger LOGGER = LoggerFactory.getLogger("castlelib");
    /** The only Thaumaturge version the fixes in {@code mixin.fixes} are written for. */
    public static final String FIXES_FOR = "1.1.1";
    private static final String FIXES_PACKAGE = "dev.movingcastle.castlelib.mixin.fixes.";
    private static final String PORTAL_PACKAGE = "dev.movingcastle.castlelib.mixin.portal.";
    /** Handler name in {@code LevelChunkPortalIndexMixin}; keep in step. */
    private static final String PORTAL_HANDLER = "castlelib$portalIndex";
    private static Boolean fixesActive;
    /** The only Sable version the chunk guard in {@code mixin.sable} is written for. */
    public static final String SABLE_GUARD_FOR = "2.0.6";
    private static final String SABLE_PACKAGE = "dev.movingcastle.castlelib.mixin.sable.";
    private static Boolean sableGuardActive;

    /** True once the draw hook's call is present in the transformed {@code RecipeDisplayWidget}. */
    public static boolean drawHookApplied() {
        return Boolean.getBoolean(PROPERTY);
    }

    /** True once both research background handlers' calls are present in the transformed {@code ThaumonomiconBrowserScreen}. */
    public static boolean backgroundHookApplied() {
        return Boolean.getBoolean(BG_PROPERTY);
    }

    @Override
    public void onLoad(String mixinPackage) {
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (mixinClassName.equals(JEI_MIXIN)) {
            return LoadingModList.get().getModFileById("jei") != null;
        }
        if (mixinClassName.startsWith(FIXES_PACKAGE)) {
            return fixesActive();
        }
        if (mixinClassName.startsWith(SABLE_PACKAGE)) {
            return sableGuardActive();
        }
        if (mixinClassName.startsWith(PORTAL_PACKAGE)) {
            // the portal index only exists with Sable; without it the hook would cost every chunk write for nothing
            return LoadingModList.get().getModFileById("sable") != null;
        }
        return true;
    }

    /** True only when Sable is exactly {@link #SABLE_GUARD_FOR} (the version the chunk guard was written against); read once, logged once. */
    private static synchronized boolean sableGuardActive() {
        if (sableGuardActive == null) {
            String found = null;
            try {
                ModFileInfo file = LoadingModList.get().getModFileById("sable");
                if (file != null) {
                    for (IModInfo mod : file.getMods()) {
                        if (mod.getModId().equals("sable")) {
                            found = mod.getVersion().toString();
                            break;
                        }
                    }
                }
            } catch (RuntimeException e) {
                found = null;
            }
            sableGuardActive = SABLE_GUARD_FOR.equals(found);
            if (sableGuardActive) LOGGER.info("[castlelib] Sable {} chunk guard: applied", SABLE_GUARD_FOR);
            else LOGGER.info("[castlelib] Sable chunk guard off: found {}, written for {}", found, SABLE_GUARD_FOR);
        }
        return sableGuardActive;
    }

    /** True only when Thaumaturge is exactly {@link #FIXES_FOR}; read once, logged once. */
    private static synchronized boolean fixesActive() {
        if (fixesActive == null) {
            String found = null;
            try {
                ModFileInfo file = LoadingModList.get().getModFileById("thaumaturge");
                if (file != null) {
                    for (IModInfo mod : file.getMods()) {
                        if (mod.getModId().equals("thaumaturge")) {
                            found = mod.getVersion().toString();
                            break;
                        }
                    }
                }
            } catch (RuntimeException e) {
                found = null;
            }
            fixesActive = FIXES_FOR.equals(found);
            if (fixesActive) LOGGER.info("[castlelib] Thaumaturge {} fixes: active", FIXES_FOR);
            else LOGGER.info("[castlelib] Thaumaturge fixes off: found {}, written for {}", found, FIXES_FOR);
        }
        return fixesActive;
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
    }

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
        if (mixinClassName.startsWith(PORTAL_PACKAGE)) {
            boolean found = false;
            for (MethodNode method : targetClass.methods) {
                for (AbstractInsnNode insn : method.instructions) {
                    if (insn instanceof MethodInsnNode call && call.name.contains(PORTAL_HANDLER)) found = true;
                }
            }
            if (found) System.setProperty("castlelib.portalIndexHookApplied", "true");
            return;
        }
        if (mixinClassName.startsWith(FIXES_PACKAGE)) {
            CastleLibFixes.markApplied(mixinClassName.substring(mixinClassName.lastIndexOf('.') + 1));
            return;
        }
        if (targetClassName.equals(THAUMONOMICON_BROWSER_SCREEN)) {
            boolean store = false;
            boolean draw = false;
            for (MethodNode method : targetClass.methods) {
                for (AbstractInsnNode insn : method.instructions) {
                    if (insn instanceof MethodInsnNode call) {
                        if (call.name.contains(BG_STORE)) store = true;
                        if (call.name.contains(BG_DRAW)) draw = true;
                    }
                }
            }
            if (store && draw) System.setProperty(BG_PROPERTY, "true");
            return;
        }
        if (!targetClassName.equals(RECIPE_DISPLAY_WIDGET)) return;
        boolean found = false;
        for (MethodNode method : targetClass.methods) {
            for (AbstractInsnNode insn : method.instructions) {
                // The injector merges the handler into the target and calls it there (name keeps our marker, Mixin may prefix it).
                if (insn instanceof MethodInsnNode call && call.name.contains(HOOK_HANDLER)) {
                    found = true;
                }
            }
        }
        if (found) System.setProperty(PROPERTY, "true");
        LOGGER.info("[castlelib] RecipeDisplayWidget transformed, creature draw hook {}", found ? "present" : "MISSING");
    }
}
