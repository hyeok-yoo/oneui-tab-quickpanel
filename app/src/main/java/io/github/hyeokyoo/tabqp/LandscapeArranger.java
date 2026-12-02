package io.github.hyeokyoo.tabqp;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XC_MethodReplacement;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * Replaces PanelItemStoreImpl.arrangeLandscapeTiles(), which turns the user's portrait
 * layout into the 8-column landscape layout used when no custom landscape layout exists
 * (QuickStar "landscape edit" off). Stock flattens bars to 3x1 (horizontal) and the tile
 * box to 8x1; here {@link LandscapeLayout} decides instead. If the result loses items, the
 * stock implementation runs.
 *
 * Also shows 8 tiles per tile box row instead of the stock 10, so the tiles grow to fill
 * the width; the row count is left as the layout set it.
 */
final class LandscapeArranger {
    private static final String ITEM = Stock.QS + "domain.model.QSPanelItem";
    private static final String TILE_BOX_GRID = Stock.QS + "ui.tilebox.QuickTileBoxGridKt";

    // QSPanelItem.copy-...$default(item, ..., spanWidth, spanHeight, spanOffset, ..., mask, marker)
    private static Method copy;
    private static int copySpanIdx = -1;
    private static int copyMaskIdx = -1;

    static void install(ClassLoader cl) {
        if (Prefs.tileBox8Col()) {
            try {
                hookTileBoxColumns(cl);
            } catch (Throwable t) {
                Util.log("tile box columns hook failed: " + t);
            }
        }
        resolveCopy(XposedHelpers.findClass(ITEM, cl));
        if (copy == null) throw new IllegalStateException("QSPanelItem.copy$default not found");
        XposedHelpers.findAndHookMethod(Stock.STORE, cl, "arrangeLandscapeTiles", new XC_MethodReplacement() {
            @Override
            protected Object replaceHookedMethod(MethodHookParam param) throws Throwable {
                try {
                    if (arrange(param.thisObject)) return null;
                } catch (Throwable t) {
                    Util.log("arrange error, using stock: " + t);
                }
                return XposedBridge.invokeOriginalMethod(param.method, param.thisObject, param.args);
            }
        });
        Util.log("landscape arranger installed");
    }

    /** The tile box's spanSize packs (columns << 32 | rows); the first long parameter carries it. */
    private static void hookTileBoxColumns(ClassLoader cl) {
        for (Method m : XposedHelpers.findClass(TILE_BOX_GRID, cl).getDeclaredMethods()) {
            if (!m.getName().contains("QuickTileBoxGrid")) continue;
            final int spanIdx = spanSizeParam(m.getParameterTypes());
            if (spanIdx < 0) continue;
            XposedBridge.hookMethod(m, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    long span = (Long) param.args[spanIdx];
                    if ((int) (span >> 32) == LandscapeLayout.STOCK_BOX_COLS) {
                        param.args[spanIdx] = pack(LandscapeLayout.BOX_COLS, (int) span);
                    }
                }
            });
            Util.log("tile box columns hook on " + m.getName() + " arg[" + spanIdx + "]");
        }
    }

    private static int spanSizeParam(Class<?>[] p) {
        if (p.length >= 3 && p[2] == long.class) return 2;
        for (int i = 0; i < p.length; i++) {
            if (p[i] == long.class) return i;
        }
        return -1;
    }

    private static long pack(int hi, int lo) {
        return ((long) hi << 32) | (lo & 0xFFFFFFFFL);
    }

    /**
     * Resolves QSPanelItem.copy-...$default dynamically so updates that add/remove fields
     * or strip unused default parameters do not break reflection: the (int, int, long) run
     * is spanWidth, spanHeight, spanOffset and the last int before the marker is the mask.
     */
    private static void resolveCopy(Class<?> itemClass) {
        for (Method m : itemClass.getDeclaredMethods()) {
            if (!m.getName().startsWith("copy-") || !m.getName().endsWith("$default")) continue;
            Class<?>[] p = m.getParameterTypes();
            if (p.length < 5 || p[0] != itemClass) continue;
            int span = -1;
            for (int i = 1; i + 2 < p.length; i++) {
                if (p[i] == int.class && p[i + 1] == int.class && p[i + 2] == long.class) {
                    span = i;
                    break;
                }
            }
            int mask = -1;
            for (int i = p.length - 1; i > span + 2; i--) {
                if (p[i] == int.class) {
                    mask = i;
                    break;
                }
            }
            if (span >= 1 && mask > span + 2) {
                m.setAccessible(true);
                copy = m;
                copySpanIdx = span;
                copyMaskIdx = mask;
                return;
            }
        }
    }

    /** A copy of the item at a new grid position and size; every other field is kept. */
    private static Object moved(Object item, LandscapeLayout.Placed p) throws Exception {
        Class<?>[] types = copy.getParameterTypes();
        Object[] args = new Object[types.length];
        args[0] = item;
        for (int i = 1; i < types.length; i++) args[i] = zero(types[i]);
        args[copySpanIdx] = p.w;
        args[copySpanIdx + 1] = p.h;
        args[copySpanIdx + 2] = pack(p.x, p.y);
        // Set all default-copy bits except spanWidth (bit 1), spanHeight (bit 2), spanOffset (bit 3).
        // Using ~14 instead of a fixed field count (e.g. 0x3fff) keeps every extra field Samsung adds.
        args[copyMaskIdx] = ~(2 | 4 | 8);
        return copy.invoke(null, args);
    }

    private static Object zero(Class<?> t) {
        if (t == int.class) return 0;
        if (t == long.class) return 0L;
        if (t == float.class) return 0f;
        if (t == double.class) return 0d;
        if (t == boolean.class) return false;
        if (t == short.class) return (short) 0;
        if (t == byte.class) return (byte) 0;
        if (t == char.class) return (char) 0;
        return null;
    }

    private static LandscapeLayout.Item item(Object it) {
        Object gridTile = XposedHelpers.getObjectField(it, "gridTileItem");
        String type = (String) XposedHelpers.callMethod(gridTile, "getType");
        long offset = XposedHelpers.getLongField(it, "spanOffset");
        int tiles = 0;
        if (LandscapeLayout.isBox(type)) {
            Object list = XposedHelpers.getObjectField(gridTile, "tiles");
            tiles = list == null ? 0 : ((List<?>) list).size();
        }
        return new LandscapeLayout.Item(it, type, (int) (offset >> 32), (int) offset,
                XposedHelpers.getIntField(it, "spanWidth"), XposedHelpers.getIntField(it, "spanHeight"), tiles);
    }

    @SuppressWarnings("unchecked")
    private static boolean arrange(Object store) throws Exception {
        List<Object> src = (List<Object>) XposedHelpers.callMethod(
                XposedHelpers.getObjectField(store, "portraitPanelItems"), "getValue");
        if (src == null || src.isEmpty()) return false; // let stock handle the empty case

        List<LandscapeLayout.Item> items = new ArrayList<>();
        for (Object it : src) items.add(item(it));
        List<LandscapeLayout.Placed> placed = LandscapeLayout.layout(items);
        if (placed == null) return false;
        List<Object> out = new ArrayList<>();
        for (LandscapeLayout.Placed p : placed) out.add(moved(p.item.ref, p));

        XposedHelpers.setObjectField(store, "lastArrangeSourcePortrait", src);
        XposedHelpers.setObjectField(store, "lastArrangeResult", out);
        XposedHelpers.callMethod(XposedHelpers.getObjectField(store, "_arrangementForLandscapeFailed"),
                "setValue", out.size() != src.size());
        XposedHelpers.callMethod(XposedHelpers.getObjectField(store, "_portraitArrangementPanelItems"),
                "setValue", out);
        return true;
    }

    private LandscapeArranger() {}
}
