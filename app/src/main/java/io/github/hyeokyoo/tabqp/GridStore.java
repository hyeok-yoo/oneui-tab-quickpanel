package io.github.hyeokyoo.tabqp;

import android.app.ActivityManager;
import android.app.AndroidAppHelper;
import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import de.robv.android.xposed.XposedHelpers;

/**
 * Samsung's stored quick panel layouts: an androidx DataStore preferences protobuf per user,
 * {@code files/datastore/grid/USER<n>_compose_qs_grid_tile.preferences_pb}, whose string
 * values are JSON arrays keyed gridTiles_PORTRAIT / gridTiles_LANDSCAPE. Read (and, for the
 * one-time repair, rewritten) directly, without touching Samsung's own DataStore instance.
 */
final class GridStore {
    static final String KEY_PORTRAIT = "gridTiles_PORTRAIT";
    static final String KEY_LANDSCAPE = "gridTiles_LANDSCAPE";
    static final String KEY_LANDSCAPE_FIRST = "gridTiles_firstLayout_LANDSCAPE";
    static final String DIR = "files/datastore/grid";
    static final String FILE_SUFFIX = "_compose_qs_grid_tile.preferences_pb";
    static final int MAX_BYTES = 2 * 1024 * 1024;

    /** One top-level PreferenceMap entry: raw byte range plus its key and string value. */
    static final class Entry {
        final int start, end;
        final String key, value;

        Entry(int start, int end, String key, String value) {
            this.start = start;
            this.end = end;
            this.key = key;
            this.value = value;
        }
    }

    /** The current user's stored layout JSON for {@code key}, or null. */
    static String readLayout(String key) throws Exception {
        Context ctx = AndroidAppHelper.currentApplication();
        if (ctx == null) return null;
        byte[] b = readAll(new File(ctx.getFilesDir(), "datastore/grid/USER" + currentUser() + FILE_SUFFIX));
        if (b == null) return null;
        for (Entry e : entries(b)) if (key.equals(e.key)) return e.value;
        return null;
    }

    private static int currentUser() {
        try {
            return (Integer) XposedHelpers.callStaticMethod(ActivityManager.class, "getCurrentUser");
        } catch (Throwable t) {
            return 0;
        }
    }

    static byte[] readAll(File f) throws Exception {
        if (!f.isFile() || f.length() <= 0 || f.length() > MAX_BYTES) return null;
        try (InputStream in = new FileInputStream(f)) {
            return readStream(in);
        }
    }

    static byte[] readStream(InputStream in) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
            if (out.size() > MAX_BYTES) throw new IllegalStateException("too large");
        }
        return out.toByteArray();
    }

    static void writeAtomic(File f, byte[] data) throws Exception {
        File tmp = new File(f.getParentFile(), f.getName() + ".tabqp.tmp");
        try (FileOutputStream out = new FileOutputStream(tmp, false)) {
            out.write(data);
            out.getFD().sync();
        }
        if (!tmp.renameTo(f)) {
            tmp.delete();
            throw new IllegalStateException("rename failed");
        }
    }

    // --- protobuf: PreferenceMap { map<string, Value> preferences = 1; }  Value.string = 5 ---

    private static final int WIRE_VARINT = 0, WIRE_FIXED64 = 1, WIRE_BYTES = 2, WIRE_FIXED32 = 5;

    static List<Entry> entries(byte[] b) {
        List<Entry> out = new ArrayList<>();
        int[] pos = {0};
        while (pos[0] < b.length) {
            int start = pos[0];
            int tag = (int) varint(b, pos, b.length);
            if (tag >>> 3 != 1 || (tag & 7) != WIRE_BYTES) {
                skip(b, pos, tag & 7, b.length);
                out.add(new Entry(start, pos[0], null, null));
                continue;
            }
            int entryLen = length(b, pos, b.length);
            int end = pos[0] + entryLen;
            String key = null, value = null;
            while (pos[0] < end) {
                int t = (int) varint(b, pos, end);
                if ((t & 7) != WIRE_BYTES) {
                    skip(b, pos, t & 7, end);
                    continue;
                }
                int len = length(b, pos, end);
                int fieldEnd = pos[0] + len;
                if (t >>> 3 == 1) {
                    key = new String(b, pos[0], len, StandardCharsets.UTF_8);
                } else if (t >>> 3 == 2) {
                    value = stringValue(b, pos, fieldEnd, value);
                }
                pos[0] = fieldEnd;
            }
            pos[0] = end;
            out.add(new Entry(start, end, key, value));
        }
        return out;
    }

    /** The string member (field 5) of a Value message, or {@code current} when it has none. */
    private static String stringValue(byte[] b, int[] pos, int end, String current) {
        String value = current;
        while (pos[0] < end) {
            int t = (int) varint(b, pos, end);
            if (t >>> 3 == 5 && (t & 7) == WIRE_BYTES) {
                int len = length(b, pos, end);
                value = new String(b, pos[0], len, StandardCharsets.UTF_8);
                pos[0] += len;
            } else {
                skip(b, pos, t & 7, end);
            }
        }
        return value;
    }

    private static int length(byte[] b, int[] pos, int limit) {
        long raw = varint(b, pos, limit);
        if (raw < 0 || raw > limit - pos[0]) {
            throw new IllegalStateException("protobuf length out of bounds: " + raw);
        }
        return (int) raw;
    }

    private static long varint(byte[] b, int[] pos, int limit) {
        long r = 0;
        for (int shift = 0; shift < 64; shift += 7) {
            if (pos[0] >= limit) throw new IllegalStateException("truncated varint");
            byte x = b[pos[0]++];
            r |= (long) (x & 0x7f) << shift;
            if ((x & 0x80) == 0) return r;
        }
        throw new IllegalStateException("malformed varint");
    }

    private static void skip(byte[] b, int[] pos, int wire, int limit) {
        switch (wire) {
            case WIRE_VARINT:
                varint(b, pos, limit);
                break;
            case WIRE_FIXED64:
                if (limit - pos[0] < 8) throw new IllegalStateException("truncated fixed64");
                pos[0] += 8;
                break;
            case WIRE_BYTES:
                pos[0] += length(b, pos, limit);
                break;
            case WIRE_FIXED32:
                if (limit - pos[0] < 4) throw new IllegalStateException("truncated fixed32");
                pos[0] += 4;
                break;
            default:
                throw new IllegalStateException("wire " + wire);
        }
    }

    private GridStore() {}
}
