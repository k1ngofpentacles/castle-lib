package dev.movingcastle.castlelib.client.anim;

import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.anim.AnimSignalDef;
import dev.movingcastle.castlelib.anim.AnimSignalRegistry;
import dev.movingcastle.castlelib.client.rig.RigDebug;
import dev.movingcastle.castlelib.client.rig.RigJointsReloader;
import dev.movingcastle.castlelib.client.rig.RigPose;
import dev.movingcastle.castlelib.client.rig.RigPoses;
import dev.movingcastle.castlelib.rig.anim.AnimBodyView;
import dev.movingcastle.castlelib.rig.RigJoints;
import dev.movingcastle.castlelib.rig.anim.AnimClipDef;
import dev.movingcastle.castlelib.rig.anim.AnimLint;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Animation batch 0 part D: the author's client commands, {@code /castlelib anim ...} (design castle-lib-animation-api section 13;
 * the shape is {@link AnimCommandTree}). Every reply is chat feedback to the local player only; nothing reaches the server (a
 * client command). A clip started here is started as a server signal would start it, so tell-layer clips can be tried too.
 * Brigadier merges the {@code castlelib} literal with the other client commands.
 */
@EventBusSubscriber(modid = CastleLib.MODID, value = Dist.CLIENT)
public final class AnimCommand {
    /** How far {@code look} reaches, in blocks. */
    public static final double LOOK_BLOCKS = 16;
    private static final String LOOK = AnimCommandTree.LOOK;

    private static final SuggestionProvider<CommandSourceStack> CLIPS =
            (c, b) -> SharedSuggestionProvider.suggestResource(AnimClips.ids(), b);
    private static final SuggestionProvider<CommandSourceStack> JOINTS =
            (c, b) -> SharedSuggestionProvider.suggest(RigJointsReloader.current().joints().keySet(), b);
    private static final SuggestionProvider<CommandSourceStack> AXES = (c, b) -> {
        RigJoints.Joint j = RigJointsReloader.current().joint(com.mojang.brigadier.arguments.StringArgumentType.getString(c, "joint"));
        List<String> ids = new ArrayList<>();
        if (j != null) for (RigJoints.Axis a : j.axes()) ids.add(a.id());
        return SharedSuggestionProvider.suggest(ids, b);
    };

    private AnimCommand() {
    }

    @SubscribeEvent
    public static void onRegister(RegisterClientCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("castlelib").then(AnimCommandTree.build(new Run(), CLIPS, JOINTS, AXES)));
        // canon M1: /castlelib anim inertia [on|off], a session switch of the handover inertialization
        event.getDispatcher().register(Commands.literal("castlelib").then(Commands.literal("anim").then(Commands.literal("inertia")
                .executes(c -> {
                    say(c, "anim inertia is " + (dev.movingcastle.castlelib.rig.anim.AnimSwitches.inertia() ? "on" : "off") + " (on | off)");
                    return 1;
                })
                .then(Commands.literal("on").executes(c -> {
                    dev.movingcastle.castlelib.rig.anim.AnimSwitches.setInertia(true);
                    say(c, "anim inertia is on for this session");
                    return 1;
                }))
                .then(Commands.literal("off").executes(c -> {
                    dev.movingcastle.castlelib.rig.anim.AnimSwitches.setInertia(false);
                    say(c, "anim inertia is off for this session");
                    return 1;
                })))));
        // lq-379: /castlelib anim bodyview [today|c80|squeeze], merged into the anim literal above; a session switch of own_body_view
        event.getDispatcher().register(Commands.literal("castlelib").then(Commands.literal("anim").then(Commands.literal("bodyview")
                .executes(c -> {
                    say(c, "own_body_view is " + AnimBodyView.ownView().name().toLowerCase(Locale.ROOT) + " (today | c80 | squeeze)");
                    return 1;
                })
                .then(Commands.argument("view", com.mojang.brigadier.arguments.StringArgumentType.word())
                        .suggests((c, b) -> SharedSuggestionProvider.suggest(List.of("today", "c80", "squeeze"), b))
                        .executes(c -> {
                            String v = com.mojang.brigadier.arguments.StringArgumentType.getString(c, "view");
                            AnimBodyView.OwnView view = AnimBodyView.OwnView.parse(v);
                            if (!view.name().equalsIgnoreCase(v.trim())) {
                                fail(c, "no own body view " + v + " (today | c80 | squeeze)");
                                return 0;
                            }
                            RigPose.setOwnBodyView(view);
                            say(c, "own_body_view is " + v.toLowerCase(Locale.ROOT) + " for this session (the file is not changed)");
                            return 1;
                        })))));
        // PROVISIONAL(combat-slice-ease-groups): /castlelib anim sliceease [as_answered|smooth], a harness switch for the session
        event.getDispatcher().register(Commands.literal("castlelib").then(Commands.literal("anim").then(Commands.literal("sliceease")
                .executes(c -> {
                    say(c, "slice ease is " + (SliceDraw.proposedEase() ? "smooth (body and legs)" : "as_answered") + " (as_answered | smooth)");
                    return 1;
                })
                .then(Commands.literal("as_answered").executes(c -> {
                    SliceDraw.setProposedEase(false);
                    say(c, "slice ease is as_answered for this session");
                    return 1;
                }))
                .then(Commands.literal("smooth").executes(c -> {
                    SliceDraw.setProposedEase(true);
                    say(c, "slice ease is smooth (body and legs) for this session");
                    return 1;
                })))));
    }

    /** {@code self} is the local player; {@code look} the living entity under the crosshair within {@link #LOOK_BLOCKS}; null when none. */
    static LivingEntity target(String which) {
        LivingEntity self = Minecraft.getInstance().player;
        if (self == null || !LOOK.equals(which)) return self;
        Vec3 dir = self.getViewVector(1F).scale(LOOK_BLOCKS);
        Vec3 eye = self.getEyePosition(1F);
        AABB box = self.getBoundingBox().expandTowards(dir).inflate(1.0);
        EntityHitResult hit = ProjectileUtil.getEntityHitResult(self.level(), self, eye, eye.add(dir), box,
                e -> e instanceof LivingEntity && !e.isSpectator() && e.isPickable(), 0.3F);
        Entity e = hit == null ? null : hit.getEntity();
        return e instanceof LivingEntity le ? le : null;
    }

    private static LivingEntity need(CommandContext<CommandSourceStack> c, String which) {
        LivingEntity t = target(which);
        if (t == null) c.getSource().sendFailure(Component.literal(LOOK.equals(which) ? "no living entity under the crosshair within " + (int) LOOK_BLOCKS + " blocks" : "no local player"));
        return t;
    }

    private static void say(CommandContext<CommandSourceStack> c, String text) {
        c.getSource().sendSuccess(() -> Component.literal(text), false);
    }

    private static void fail(CommandContext<CommandSourceStack> c, String text) {
        c.getSource().sendFailure(Component.literal(text));
    }

    private static String name(LivingEntity e) {
        return e == Minecraft.getInstance().player ? "you" : e.getName().getString() + " #" + e.getId();
    }

    private static final class Run implements AnimCommandTree.Actions {
        @Override
        public int play(CommandContext<CommandSourceStack> c, ResourceLocation id, String which) {
            LivingEntity t = need(c, which);
            if (t == null) return 0;
            AnimClipDef clip = AnimClips.get(id);
            if (clip == null) {
                fail(c, "no clip or pose " + id + " (try /castlelib anim list)");
                return 0;
            }
            String refusal = AnimCommandTree.tellRefusal(id.toString(), clip.layer());
            if (refusal != null) {
                fail(c, refusal);
                return 0;
            }
            if (!AnimPlayer.start(t, id, 0, false, false, false)) {
                fail(c, id + " did not start (a settings switch is off, or a newer signal clip holds its groups; see the log)");
                return 0;
            }
            say(c, "playing " + id + " on " + name(t));
            return 1;
        }

        @Override
        public int stop(CommandContext<CommandSourceStack> c, ResourceLocation clip, String which) {
            LivingEntity t = need(c, which);
            if (t == null) return 0;
            if (clip == null) {
                int n = AnimPlayer.stopAll(t);
                say(c, "stopping " + n + " clip" + (n == 1 ? "" : "s") + " on " + name(t));
                return n;
            }
            AnimPlayer.stop(t, clip);
            say(c, "stopping " + clip + " on " + name(t));
            return 1;
        }

        @Override
        public int scrub(CommandContext<CommandSourceStack> c, ResourceLocation id, double tick, String which) {
            LivingEntity t = need(c, which);
            if (t == null) return 0;
            AnimClipDef clip = AnimClips.get(id);
            if (clip == null) {
                fail(c, "no clip or pose " + id);
                return 0;
            }
            String refusal = AnimCommandTree.tellRefusal(id.toString(), clip.layer());
            if (refusal != null) {
                fail(c, refusal);
                return 0;
            }
            if (!AnimPlayer.isPlaying(t, id) && !AnimPlayer.start(t, id, 0, false, false, false)) {
                fail(c, id + " did not start (a settings switch is off?)");
                return 0;
            }
            AnimPlayer.scrub(t, id, tick);
            say(c, id + " held at tick " + tick + " on " + name(t) + " (scrub again to move it, stop to end it)");
            return 1;
        }

        @Override
        public int list(CommandContext<CommandSourceStack> c, String filter) {
            String f = filter.trim().toLowerCase(Locale.ROOT);
            Set<ResourceLocation> poses = RigPoses.ids();
            List<String> clips = new ArrayList<>(), pose = new ArrayList<>();
            for (ResourceLocation id : AnimClips.ids()) {
                if (!f.isEmpty() && !id.toString().contains(f)) continue;
                (poses.contains(id) ? pose : clips).add(id.toString());
            }
            say(c, "clips (" + clips.size() + "): " + String.join(", ", clips));
            say(c, "pose files (" + pose.size() + "): " + String.join(", ", pose));
            return clips.size() + pose.size();
        }

        @Override
        public int layers(CommandContext<CommandSourceStack> c, String which) {
            LivingEntity t = need(c, which);
            if (t == null) return 0;
            List<String> lines = AnimPlayer.describe(t, Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false));
            if (lines.isEmpty()) {
                say(c, "nothing plays on " + name(t));
                return 0;
            }
            say(c, "on " + name(t) + " (top layer first):");
            for (String l : lines) say(c, "  " + l);
            return lines.size();
        }

        @Override
        public int lint(CommandContext<CommandSourceStack> c, ResourceLocation only) {
            RigJoints joints = RigJointsReloader.current();
            int warnings = 0;
            List<ResourceLocation> ids = only == null ? AnimClips.ids() : List.of(only);
            for (ResourceLocation id : ids) {
                AnimClipDef def = AnimClips.get(id);
                if (def == null) {
                    fail(c, "no clip or pose " + id);
                    return 0;
                }
                List<String> out = new ArrayList<>(AnimLint.check(def, joints));
                if (def.droppedRows() > 0) out.add(0, def.droppedRows() + " row(s) dropped at parse (see the log)");
                if (out.isEmpty() && only != null) say(c, id + ": no warnings");
                for (String line : out) say(c, id + ": " + line);
                warnings += out.size();
            }
            if (only == null) say(c, "lint: " + warnings + " warning" + (warnings == 1 ? "" : "s") + " in " + ids.size() + " clips");
            List<AnimSignalDef> tells = new ArrayList<>();
            for (AnimSignalDef d : AnimSignalRegistry.table().defs()) if (d.tell()) tells.add(d);
            say(c, "registered tell signals (" + tells.size() + "), the claimants of the top layer:");
            for (AnimSignalDef d : tells) say(c, "  " + d.id() + (d.hold() ? " (hold)" : "") + " max " + d.maxTicks() + " ticks");
            List<String> bad = AnimBindings.tellFindings();
            say(c, "tell bindings below the tell layer: " + bad.size());
            for (String line : bad) say(c, "  " + line);
            List<String> stateBad = AnimBindings.stateFindings();
            say(c, "state rows with no source or a tell clip: " + stateBad.size());
            for (String line : stateBad) say(c, "  " + line);
            return warnings;
        }

        @Override
        public int signals(CommandContext<CommandSourceStack> c) {
            var defs = AnimSignalRegistry.table().defs();
            say(c, "signals (" + defs.size() + "): index, id, tell, hold");
            for (int i = 0; i < defs.size(); i++) {
                AnimSignalDef d = defs.get(i);
                say(c, "  " + i + "  " + d.id() + "  tell=" + d.tell() + "  hold=" + d.hold());
            }
            return defs.size();
        }

        @Override
        public int set(CommandContext<CommandSourceStack> c, String joint, String axis, String side, float deg) {
            try {
                RigDebug.set(joint, axis, side, deg);
            } catch (IllegalArgumentException ex) {
                fail(c, ex.getMessage());
                return 0;
            }
            say(c, "override set (your own pose only; /castlelib anim clear removes it)");
            return 1;
        }

        @Override
        public int clear(CommandContext<CommandSourceStack> c) {
            RigDebug.clear();
            say(c, "overrides cleared");
            return 1;
        }

        @Override
        public int crowd(CommandContext<CommandSourceStack> c, int n, String mode, int seconds) {
            if (!AnimBenchMath.MODES.contains(mode)) {
                fail(c, "mode must be one of " + AnimBenchMath.MODES);
                return 0;
            }
            int made = AnimCrowd.start(n, mode, seconds);
            if (made == 0) {
                fail(c, "no world to put a crowd in");
                return 0;
            }
            say(c, "crowd of " + made + " (" + mode + "): warm-up " + (int) AnimBenchMath.WARMUP_SECONDS + " s, then " + seconds
                    + " s timed; the line goes to logs/" + AnimCrowd.FILE + ". It stays until /castlelib anim crowd clear.");
            return made;
        }

        @Override
        public int crowdClear(CommandContext<CommandSourceStack> c) {
            int n = AnimCrowd.size();
            AnimCrowd.clear();
            say(c, "crowd cleared (" + n + ")");
            return n;
        }
    }
}
