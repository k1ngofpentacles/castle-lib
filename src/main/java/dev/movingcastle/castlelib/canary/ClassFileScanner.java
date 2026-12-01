package dev.movingcastle.castlelib.canary;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Reads a class file as bytes, without loading it: the constant pool references into one package prefix, and the
 * declared members, super class and interfaces. Pure Java (no Minecraft types), so it can be unit tested.
 */
public final class ClassFileScanner {
    private ClassFileScanner() {
    }

    /** A reference to a member: owner internal name, member name, descriptor. */
    public record MemberRef(String owner, String name, String desc) {
        @Override
        public String toString() {
            return owner + "." + name + desc;
        }
    }

    /** What a class file refers to inside the watched prefix. */
    public record Refs(Set<String> classes, Set<MemberRef> members) {
    }

    /** What a class file declares. {@code members} holds {@code name + descriptor}. */
    public record Declared(String name, String superName, List<String> interfaces, Set<String> members) {
    }

    private record Pool(int count, int[] tag, Object[] value, int[] index1, int[] index2, int end, DataInputStream in) {
    }

    private static Pool readPool(DataInputStream in) throws IOException {
        if (in.readInt() != 0xCAFEBABE) throw new IOException("not a class file");
        in.readUnsignedShort();
        in.readUnsignedShort();
        int n = in.readUnsignedShort();
        int[] tag = new int[n];
        Object[] value = new Object[n];
        int[] i1 = new int[n];
        int[] i2 = new int[n];
        for (int i = 1; i < n; i++) {
            int t = in.readUnsignedByte();
            tag[i] = t;
            switch (t) {
                case 1 -> value[i] = in.readUTF();
                case 3, 4 -> in.readInt();
                case 5, 6 -> {
                    in.readLong();
                    i++;
                }
                case 7, 8, 16, 19, 20 -> i1[i] = in.readUnsignedShort();
                case 9, 10, 11, 12, 17, 18 -> {
                    i1[i] = in.readUnsignedShort();
                    i2[i] = in.readUnsignedShort();
                }
                case 15 -> {
                    in.readUnsignedByte();
                    in.readUnsignedShort();
                }
                default -> throw new IOException("bad constant pool tag " + t);
            }
        }
        return new Pool(n, tag, value, i1, i2, n, in);
    }

    private static String utf(Pool p, int i) {
        return i > 0 && i < p.count && p.tag[i] == 1 ? (String) p.value[i] : null;
    }

    private static String className(Pool p, int i) {
        if (i <= 0 || i >= p.count || p.tag[i] != 7) return null;
        return utf(p, p.index1[i]);
    }

    /** Strips array wrapping: {@code [[Lfoo/Bar;} gives {@code foo/Bar}; a primitive array gives null. */
    static String element(String name) {
        if (name == null) return null;
        if (!name.startsWith("[")) return name;
        int i = 0;
        while (i < name.length() && name.charAt(i) == '[') i++;
        if (i + 1 < name.length() && name.charAt(i) == 'L' && name.endsWith(";")) {
            return name.substring(i + 1, name.length() - 1);
        }
        return null;
    }

    private static boolean dottedClassName(String s, String dottedPrefix) {
        if (!s.startsWith(dottedPrefix) || s.length() <= dottedPrefix.length()) return false;
        int lastDot = s.lastIndexOf('.');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (!(Character.isJavaIdentifierPart(c) || c == '.')) return false;
        }
        return lastDot + 1 < s.length() && Character.isUpperCase(s.charAt(lastDot + 1));
    }

    /** Collects class and member references whose owner starts with {@code internalPrefix} (e.g. {@code a/b/c/}). */
    public static Refs scanRefs(byte[] bytes, String internalPrefix) throws IOException {
        Pool p = readPool(new DataInputStream(new ByteArrayInputStream(bytes)));
        String dotted = internalPrefix.replace('/', '.');
        Set<String> classes = new LinkedHashSet<>();
        Set<MemberRef> members = new LinkedHashSet<>();
        for (int i = 1; i < p.count; i++) {
            switch (p.tag[i]) {
                case 1 -> {
                    String s = (String) p.value[i];
                    if (dottedClassName(s, dotted)) classes.add(s.replace('.', '/'));
                }
                case 7 -> {
                    String c = element(utf(p, p.index1[i]));
                    if (c != null && c.startsWith(internalPrefix)) classes.add(c);
                }
                case 9, 10, 11 -> {
                    String owner = className(p, p.index1[i]);
                    int nt = p.index2[i];
                    if (owner == null || owner.startsWith("[") || !owner.startsWith(internalPrefix)) break;
                    if (nt <= 0 || nt >= p.count || p.tag[nt] != 12) break;
                    String name = utf(p, p.index1[nt]);
                    String desc = utf(p, p.index2[nt]);
                    if (name != null && desc != null) members.add(new MemberRef(owner, name, desc));
                }
                default -> {
                }
            }
        }
        return new Refs(Collections.unmodifiableSet(classes), Collections.unmodifiableSet(members));
    }

    /** Reads the class's own name, super class, interfaces, fields and methods (name + descriptor). */
    public static Declared scanDeclared(byte[] bytes) throws IOException {
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(bytes));
        Pool p = readPool(in);
        in.readUnsignedShort();
        String self = className(p, in.readUnsignedShort());
        String sup = className(p, in.readUnsignedShort());
        int ni = in.readUnsignedShort();
        List<String> ifaces = new ArrayList<>(ni);
        for (int i = 0; i < ni; i++) ifaces.add(className(p, in.readUnsignedShort()));
        Set<String> members = new LinkedHashSet<>();
        for (int pass = 0; pass < 2; pass++) {
            int n = in.readUnsignedShort();
            for (int i = 0; i < n; i++) {
                in.readUnsignedShort();
                String name = utf(p, in.readUnsignedShort());
                String desc = utf(p, in.readUnsignedShort());
                if (name != null && desc != null) members.add(name + desc);
                int na = in.readUnsignedShort();
                for (int a = 0; a < na; a++) {
                    in.readUnsignedShort();
                    int len = in.readInt();
                    in.skipNBytes(len);
                }
            }
        }
        return new Declared(self, sup, Collections.unmodifiableList(ifaces), Collections.unmodifiableSet(members));
    }
}
