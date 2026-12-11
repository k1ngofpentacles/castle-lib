package dev.movingcastle.castlelib.anim;

import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.combat.strike.StrikeTable;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.VarInt;
import net.minecraft.network.VarLong;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.util.ArrayList;
import java.util.List;

/**
 * The three clientbound payloads of the animation signal (animation batch 0 part C): {@code castlelib:anim_signal_table}
 * (the sorted signal ids with their flags, at login and after {@code /reload}), {@code castlelib:anim_signal} (one entity,
 * every signal of one tick) and {@code castlelib:moveset_kinds} (item raw id to moveset kind). The handlers run on the
 * client main thread (NeoForge's default for a registered handler) and call a {@link ClientSink} the client installs, so no
 * common class names a client class.
 */
@EventBusSubscriber(modid = CastleLib.MODID, bus = EventBusSubscriber.Bus.MOD)
public final class AnimSignalPayloads {
    /** Most signals in one payload (a decode guard). */
    public static final int MAX_ENTRIES = 256;
    /** Most signal defs in the table payload (a decode guard). */
    public static final int MAX_TABLE = 1024;
    /** Most item entries in the kinds payload (a decode guard). */
    public static final int MAX_KIND_ITEMS = 65536;

    /** What the client does with the payloads; installed from client setup, null on a dedicated server. */
    public interface ClientSink {
        void table(TablePayload payload);

        void signals(SignalPayload payload);

        void kinds(KindsPayload payload);

        /** The strike table (lq-344 S2). */
        default void strike(StrikePayload payload) {
        }

        /** The server refused this player's strike click (lq-344 S3a). */
        default void strikeRefused(StrikeRefusedPayload payload) {
        }

        /** The server held off this player's item use (lq-344 S3c). */
        default void strikeUseHeld(StrikeUseHeldPayload payload) {
        }

        /** The server dropped this player's buffered blow (combat slice 1b). */
        default void strikeBufferCleared(StrikeBufferClearedPayload payload) {
        }

        /** The server's real length of this player's latest posture blow (combat slice 1c). */
        default void strikeLength(StrikeLengthPayload payload) {
        }
    }

    /**
     * {@code castlelib:strike_length} (combat slice 1c, decisions.md:1070): the server's real ticks-to-hit for the blow it just started
     * for this player, sent only when they differ from what the client predicted (the guard rose at the click, or the movement the client
     * claimed did not count). The client re-times that one blow.
     */
    public record StrikeLengthPayload(int ticks) implements CustomPacketPayload {
        public static final Type<StrikeLengthPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "strike_length"));
        public static final StreamCodec<ByteBuf, StrikeLengthPayload> CODEC = StreamCodec.of(
                (buf, p) -> buf.writeByte(p.ticks), buf -> new StrikeLengthPayload(buf.readUnsignedByte()));

        @Override
        public Type<StrikeLengthPayload> type() {
            return TYPE;
        }
    }

    /**
     * {@code castlelib:strike_buffer_cleared} (combat slice 1b): the server dropped this player's buffered blow (stunned, staggered,
     * knocked back, dodged, a cancelled first blow, a changed item, or a throw it could not make). Empty. The client forgets the chained
     * blow it was going to predict; a blow already playing is left alone.
     */
    public record StrikeBufferClearedPayload() implements CustomPacketPayload {
        public static final Type<StrikeBufferClearedPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "strike_buffer_cleared"));
        public static final StreamCodec<ByteBuf, StrikeBufferClearedPayload> CODEC = StreamCodec.unit(new StrikeBufferClearedPayload());

        @Override
        public Type<StrikeBufferClearedPayload> type() {
            return TYPE;
        }
    }

    private static volatile ClientSink clientSink;

    /**
     * {@code castlelib:strike_refused} (lq-344 S3a): the server refused this player's click (a {@code StrikeEvent.Start}
     * cancel, a stun or stagger state, a strike already pending). {@code side} is the side bit the server's next queued
     * strike will carry (its counter's low bit), so the client's own counter resyncs.
     */
    public record StrikeRefusedPayload(int side) implements CustomPacketPayload {
        public static final Type<StrikeRefusedPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "strike_refused"));
        public static final StreamCodec<ByteBuf, StrikeRefusedPayload> CODEC = StreamCodec.of(
                (buf, p) -> buf.writeByte(p.side & 1), buf -> new StrikeRefusedPayload(buf.readUnsignedByte() & 1));

        @Override
        public Type<StrikeRefusedPayload> type() {
            return TYPE;
        }
    }

    /**
     * {@code castlelib:strike_use_held} (lq-344 S3c): the server cancelled this player's item use start because a strike is in its
     * delivery. Empty. The client drops the use it predicted (the server never sets its flag, so nothing else would clear it).
     */
    public record StrikeUseHeldPayload() implements CustomPacketPayload {
        public static final Type<StrikeUseHeldPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "strike_use_held"));
        public static final StreamCodec<ByteBuf, StrikeUseHeldPayload> CODEC = StreamCodec.unit(new StrikeUseHeldPayload());

        @Override
        public Type<StrikeUseHeldPayload> type() {
            return TYPE;
        }
    }

    private AnimSignalPayloads() {
    }

    public static void setClientSink(ClientSink sink) {
        clientSink = sink;
    }

    /** One signal: table index, start game tick, duration in ticks (0 = release a hold), argument byte (0..255). */
    public record Entry(int index, long start, int duration, int arg) {
    }

    /** {@code castlelib:anim_signal}: entity id, then the entries. */
    public record SignalPayload(int entityId, List<Entry> entries) implements CustomPacketPayload {
        public static final Type<SignalPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "anim_signal"));
        public static final StreamCodec<ByteBuf, SignalPayload> CODEC = StreamCodec.of(SignalPayload::write, SignalPayload::read);

        static void write(ByteBuf buf, SignalPayload p) {
            VarInt.write(buf, p.entityId);
            VarInt.write(buf, p.entries.size());
            for (Entry e : p.entries) {
                VarInt.write(buf, e.index);
                VarLong.write(buf, e.start);
                VarInt.write(buf, e.duration);
                buf.writeByte(e.arg);
            }
        }

        static SignalPayload read(ByteBuf buf) {
            int id = VarInt.read(buf);
            int n = VarInt.read(buf);
            if (n < 0 || n > MAX_ENTRIES) throw new IllegalArgumentException("anim_signal: " + n + " entries");
            List<Entry> out = new ArrayList<>(n);
            for (int i = 0; i < n; i++) {
                int idx = VarInt.read(buf);
                long start = VarLong.read(buf);
                int dur = VarInt.read(buf);
                int arg = buf.readUnsignedByte();
                out.add(new Entry(idx, start, dur, arg));
            }
            return new SignalPayload(id, List.copyOf(out));
        }

        @Override
        public Type<SignalPayload> type() {
            return TYPE;
        }
    }

    /** {@code castlelib:anim_signal_table}: every def, in index order (the client needs the flags without the server's data). */
    public record TablePayload(List<AnimSignalDef> defs) implements CustomPacketPayload {
        public static final Type<TablePayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "anim_signal_table"));
        public static final StreamCodec<ByteBuf, TablePayload> CODEC = StreamCodec.of(TablePayload::write, TablePayload::read);

        static void write(ByteBuf buf, TablePayload p) {
            VarInt.write(buf, p.defs.size());
            for (AnimSignalDef d : p.defs) {
                ResourceLocation.STREAM_CODEC.encode(buf, d.id());
                buf.writeByte((d.tell() ? 1 : 0) | (d.hold() ? 2 : 0));
                buf.writeByte(d.cancelMask());
                VarInt.write(buf, d.maxTicks());
            }
        }

        static TablePayload read(ByteBuf buf) {
            int n = VarInt.read(buf);
            if (n < 0 || n > MAX_TABLE) throw new IllegalArgumentException("anim_signal_table: " + n + " defs");
            List<AnimSignalDef> out = new ArrayList<>(n);
            for (int i = 0; i < n; i++) {
                ResourceLocation id = ResourceLocation.STREAM_CODEC.decode(buf);
                int flags = buf.readUnsignedByte();
                int cancels = buf.readUnsignedByte();
                int max = VarInt.read(buf);
                out.add(new AnimSignalDef(id, (flags & 1) != 0, (flags & 2) != 0, AnimSignalDef.layersOf(cancels), max));
            }
            return new TablePayload(List.copyOf(out));
        }

        @Override
        public Type<TablePayload> type() {
            return TYPE;
        }
    }

    /** {@code castlelib:moveset_kinds}: the kind strings, then (item raw id, kind index) pairs in item id order. */
    public record KindsPayload(List<String> kinds, int[] items, int[] kindIndex) implements CustomPacketPayload {
        public static final Type<KindsPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "moveset_kinds"));
        public static final StreamCodec<ByteBuf, KindsPayload> CODEC = StreamCodec.of(KindsPayload::write, KindsPayload::read);

        static void write(ByteBuf buf, KindsPayload p) {
            VarInt.write(buf, p.kinds.size());
            for (String k : p.kinds) ByteBufCodecs.STRING_UTF8.encode(buf, k);
            VarInt.write(buf, p.items.length);
            for (int i = 0; i < p.items.length; i++) {
                VarInt.write(buf, p.items[i]);
                VarInt.write(buf, p.kindIndex[i]);
            }
        }

        static KindsPayload read(ByteBuf buf) {
            int k = VarInt.read(buf);
            if (k < 0 || k > 256) throw new IllegalArgumentException("moveset_kinds: " + k + " kinds");
            List<String> kinds = new ArrayList<>(k);
            for (int i = 0; i < k; i++) kinds.add(ByteBufCodecs.STRING_UTF8.decode(buf));
            int n = VarInt.read(buf);
            if (n < 0 || n > MAX_KIND_ITEMS) throw new IllegalArgumentException("moveset_kinds: " + n + " items");
            int[] items = new int[n];
            int[] idx = new int[n];
            for (int i = 0; i < n; i++) {
                items[i] = VarInt.read(buf);
                idx[i] = VarInt.read(buf);
                if (idx[i] < 0 || idx[i] >= k) throw new IllegalArgumentException("moveset_kinds: kind index " + idx[i]);
            }
            return new KindsPayload(List.copyOf(kinds), items, idx);
        }

        @Override
        public Type<KindsPayload> type() {
            return TYPE;
        }
    }

    /**
     * {@code castlelib:strike_table} (lq-344 S2): the rows of distinct (W, D, steer limit, smash wind-up), then (item raw id
     * delta, row index) pairs in item id order. The hold is not sent: only the server uses it.
     */
    public record StrikePayload(StrikeTable.Rows table, boolean on) implements CustomPacketPayload {
        public static final Type<StrikePayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "strike_table"));
        public static final StreamCodec<ByteBuf, StrikePayload> CODEC = StreamCodec.of(StrikePayload::write, StrikePayload::read);
        /** Most rows (a decode guard). */
        public static final int MAX_ROWS = 255;
        /** The posture block of a row (combat slice 1b), through its data codec as NBT. */
        private static final StreamCodec<ByteBuf, dev.movingcastle.castlelib.combat.moveset.Moveset.Postures> POSTURES =
                net.minecraft.network.codec.ByteBufCodecs.fromCodec(dev.movingcastle.castlelib.combat.moveset.Moveset.Postures.CODEC);

        /** lq-344 S3b: the table with {@code on} false. */
        public StrikePayload(StrikeTable.Rows table) {
            this(table, false);
        }

        static void write(ByteBuf buf, StrikePayload p) {
            buf.writeBoolean(p.on); // lq-344 S3b: combat.strikeWindup is not off (the attacker's client starts its own clip only when on)
            StrikeTable.Rows t = p.table;
            VarInt.write(buf, t.rows().size());
            for (StrikeTable.Rows.Row r : t.rows()) {
                buf.writeByte(r.windup());
                buf.writeByte(r.delivery());
                buf.writeFloat(r.trackDeg());
                VarInt.write(buf, r.smashWindup() + 1);
                buf.writeBoolean(r.smashTier()); // S3b review: the client reads a smash as the server does
                VarInt.write(buf, r.critWindup()); // lq-398: the client reads a crit click's wind-up as the server does (0..31)
                buf.writeBoolean(r.postures() != null); // combat slice 1b: the posture table, so the client predicts the server's ticks
                if (r.postures() != null) POSTURES.encode(buf, r.postures());
            }
            VarInt.write(buf, t.items().length);
            int prev = 0;
            for (int i = 0; i < t.items().length; i++) {
                VarInt.write(buf, t.items()[i] - prev);
                prev = t.items()[i];
                VarInt.write(buf, t.rowIndex()[i]);
            }
        }

        static StrikePayload read(ByteBuf buf) {
            boolean on = buf.readBoolean();
            int k = VarInt.read(buf);
            if (k < 0 || k > MAX_ROWS) throw new IllegalArgumentException("strike_table: " + k + " rows");
            List<StrikeTable.Rows.Row> rows = new ArrayList<>(k);
            for (int i = 0; i < k; i++) {
                int w = buf.readUnsignedByte();
                int d = buf.readUnsignedByte();
                float track = buf.readFloat();
                int smash = VarInt.read(buf) - 1;
                boolean smashTier = buf.readBoolean();
                int crit = VarInt.read(buf);
                if (crit < 0 || crit > 31) throw new IllegalArgumentException("strike_table: crit wind-up " + crit);
                dev.movingcastle.castlelib.combat.moveset.Moveset.Postures postures = buf.readBoolean() ? POSTURES.decode(buf) : null;
                rows.add(new StrikeTable.Rows.Row(w, d, track, smash, smashTier, crit, postures));
            }
            int n = VarInt.read(buf);
            if (n < 0 || n > MAX_KIND_ITEMS) throw new IllegalArgumentException("strike_table: " + n + " items");
            int[] items = new int[n];
            int[] idx = new int[n];
            int prev = 0;
            for (int i = 0; i < n; i++) {
                prev += VarInt.read(buf);
                items[i] = prev;
                idx[i] = VarInt.read(buf);
                if (idx[i] < 0 || idx[i] >= k) throw new IllegalArgumentException("strike_table: row index " + idx[i]);
            }
            return new StrikePayload(new StrikeTable.Rows(List.copyOf(rows), items, idx), on);
        }

        @Override
        public Type<StrikePayload> type() {
            return TYPE;
        }
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1");
        registrar.playToClient(TablePayload.TYPE, TablePayload.CODEC, (payload, context) -> {
            ClientSink s = clientSink;
            if (s != null) s.table(payload);
        });
        registrar.playToClient(SignalPayload.TYPE, SignalPayload.CODEC, (payload, context) -> {
            ClientSink s = clientSink;
            if (s != null) s.signals(payload);
        });
        registrar.playToClient(KindsPayload.TYPE, KindsPayload.CODEC, (payload, context) -> {
            ClientSink s = clientSink;
            if (s != null) s.kinds(payload);
        });
        registrar.playToClient(StrikePayload.TYPE, StrikePayload.CODEC, (payload, context) -> {
            ClientSink s = clientSink;
            if (s != null) s.strike(payload);
        });
        registrar.playToClient(StrikeRefusedPayload.TYPE, StrikeRefusedPayload.CODEC, (payload, context) -> {
            ClientSink s = clientSink;
            if (s != null) s.strikeRefused(payload);
        });
        registrar.playToClient(StrikeUseHeldPayload.TYPE, StrikeUseHeldPayload.CODEC, (payload, context) -> {
            ClientSink s = clientSink;
            if (s != null) s.strikeUseHeld(payload);
        });
        registrar.playToClient(StrikeBufferClearedPayload.TYPE, StrikeBufferClearedPayload.CODEC, (payload, context) -> {
            ClientSink s = clientSink;
            if (s != null) s.strikeBufferCleared(payload);
        });
        registrar.playToClient(StrikeLengthPayload.TYPE, StrikeLengthPayload.CODEC, (payload, context) -> {
            ClientSink s = clientSink;
            if (s != null) s.strikeLength(payload);
        });
    }
}
