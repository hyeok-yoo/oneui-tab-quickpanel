package io.github.hyeokyoo.tabqp;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * Seeds the landscape layout.
 *
 * Samsung keeps two stored layouts, gridTiles_PORTRAIT and gridTiles_LANDSCAPE. Stock
 * tablets only ever read the portrait one. When the landscape layout is first created
 * (landscape edit turned on, or a reset), Samsung asks
 * DefaultModelSpecificQsTileProvider.getDefaultTiles(LANDSCAPE) for a preset (a phone
 * layout from qp_default_layout.json) and pours the user's tiles into it.
 *
 * Here that preset is replaced by the user's own portrait layout, rearranged for the
 * 8-column grid by {@link LandscapeLayout#layout}. A user who never edited the panel
 * has no stored portrait layout yet (Samsung writes both layouts in the same first-load
 * pass), so the stock portrait default is used instead. Nothing is hard-coded per button,
 * and the portrait layout is never written, so stock SystemUI (module not loaded) keeps
 * showing exactly the user's portrait layout.
 */
final class DefaultLandscape {
    private static final String DATA = Stock.QS + "data.";
    private static final String PROVIDER = DATA + "datasource.DefaultModelSpecificQsTileProvider";
    private static final String GRID_TILE_DATA = Stock.QS + "domain.model.GridTileData";
    private static final String PRESET_ASSET = "assets/qp_default_layout.json";
    private static final String BACKUP_PREFIX = "tabqp_backup_";

    static void install(ClassLoader cl) {
        Class<?> provider = XposedHelpers.findClass(PROVIDER, cl);
        final Class<?> data = XposedHelpers.findClass(GRID_TILE_DATA, cl);
        Class<?> screenType = XposedHelpers.findClass(Stock.SCREEN_TYPE, cl);
        final Object portrait = XposedHelpers.getStaticObjectField(screenType, "PORTRAIT");
        // On prebuilt speed-compiled firmware (e.g. Tab S10 FE), ART inlines the small
        // getDefaultTiles(ScreenType) wrapper into PreferenceDataSourceImpl and
        // GridTileRepositoryImpl, bypassing hooks on getDefaultTiles(). Its inner
        // readLayoutFromAssets(ScreenType) (~900B) is never inlined and runs on every
        // device/AOT tier; prefer hooking it and fall back to getDefaultTiles() + deopt.
        String method = "readLayoutFromAssets";
        if (XposedHelpers.findMethodExactIfExists(provider, method, screenType) == null) {
            method = "getDefaultTiles";
            Deopt.byName(cl, DATA + "datasource.PreferenceDataSourceImpl$getGridTileDataList$2", "invokeSuspend");
            Deopt.byName(cl, DATA + "repository.GridTileRepositoryImpl$applyDefaultGridTilesForScreen$2",
                    "invokeSuspend");
        }
        XposedHelpers.findAndHookMethod(provider, method, screenType, new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                if (!"LANDSCAPE".equals(String.valueOf(param.args[0]))) return;
                try {
                    String source = "stored portrait";
                    List<LandscapeLayout.Item> items = itemsFromJson(GridStore.readLayout(GridStore.KEY_PORTRAIT));
                    if (items == null || items.isEmpty()) {
                        // Never-edited panel: the portrait layout is not stored yet.
                        source = "stock portrait default";
                        items = itemsFromTiles((List<?>) XposedBridge.invokeOriginalMethod(
                                param.method, param.thisObject, new Object[]{portrait}));
                    }
                    List<Object> seeded = arrange(data, items);
                    if (seeded != null) {
                        param.setResult(seeded);
                        Util.log("default landscape seeded from " + source + ": " + seeded.size() + " items");
                    } else {
                        Util.log("default landscape: nothing to seed, stock preset kept");
                    }
                } catch (Throwable t) {
                    Util.log("default landscape seed failed, stock preset kept: " + t);
                }
            }
        });
        Util.log("default landscape hook installed on " + method);
    }

    private static List<LandscapeLayout.Item> itemsFromJson(String json) throws Exception {
        if (json == null) return null;
        JSONArray arr = new JSONArray(json);
        List<LandscapeLayout.Item> items = new ArrayList<>();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.getJSONObject(i);
            items.add(item(o.getString("type"), o.optString("spec", ""), o.getInt("spanX"), o.getInt("spanY"),
                    o.getInt("spanWidth"), o.getInt("spanHeight")));
        }
        return items;
    }

    private static List<LandscapeLayout.Item> itemsFromTiles(List<?> tiles) {
        if (tiles == null) return null;
        List<LandscapeLayout.Item> items = new ArrayList<>();
        for (Object t : tiles) {
            Object type = XposedHelpers.getObjectField(t, "type");
            Object spec = XposedHelpers.getObjectField(t, "spec");
            if (type == null) throw new IllegalStateException("default tile without type");
            items.add(item(type.toString(), spec == null ? "" : spec.toString(),
                    XposedHelpers.getIntField(t, "spanX"), XposedHelpers.getIntField(t, "spanY"),
                    XposedHelpers.getIntField(t, "spanWidth"), XposedHelpers.getIntField(t, "spanHeight")));
        }
        return items;
    }

    /** {@code ref} is {type, spec}; a tile box's spec is its comma-separated tile list. */
    private static LandscapeLayout.Item item(String type, String spec, int x, int y, int w, int h) {
        int tiles = 0;
        if (LandscapeLayout.isBox(type)) {
            for (String s : spec.split(",")) if (!s.trim().isEmpty()) tiles++;
        }
        return new LandscapeLayout.Item(new String[]{type, spec}, type, x, y, w, h, tiles);
    }

    private static List<Object> arrange(Class<?> dataClass, List<LandscapeLayout.Item> items) {
        if (items == null || items.isEmpty()) return null;
        List<LandscapeLayout.Placed> placed = LandscapeLayout.layout(items);
        if (placed == null) return null;
        List<Object> out = new ArrayList<>();
        for (LandscapeLayout.Placed p : placed) {
            String[] ref = (String[]) p.item.ref;
            out.add(XposedHelpers.newInstance(dataClass, ref[0], ref[1], p.x, p.y, p.w, p.h));
        }
        return out;
    }

    // --- One-time repair of a stored stock landscape preset -------------------

    /**
     * v0.1.0 could not seed a never-edited panel, so Samsung stored its phone-style landscape
     * preset as the user's landscape layout. Runs before SystemUI opens its DataStore: if a
     * stored landscape layout still has exactly the stock preset's geometry (the user never
     * edited it), drop it so the next load recreates it through the seed above. Anything the
     * user arranged is left alone. The original file is kept next to it as a backup.
     */
    static void repairStockLandscape(String apkPath, String deDataDir) {
        try {
            if (apkPath == null || deDataDir == null) return;
            Set<String> preset = presetGeometry(apkPath);
            if (preset == null || preset.isEmpty()) return;
            File[] files = new File(deDataDir, GridStore.DIR).listFiles();
            if (files == null) return;
            for (File f : files) {
                String n = f.getName();
                if (!n.startsWith("USER") || !n.endsWith(GridStore.FILE_SUFFIX)) continue;
                try {
                    repairFile(f, preset);
                } catch (Throwable t) {
                    Util.log("landscape repair skipped for " + n + ": " + t);
                }
            }
        } catch (Throwable t) {
            Util.log("landscape repair error: " + t);
        }
    }

    private static void repairFile(File f, Set<String> preset) throws Exception {
        // One-time migration per user file: once backed up, never touch the user's layout again.
        File backup = new File(f.getParentFile(), BACKUP_PREFIX + f.getName());
        if (backup.exists()) return;
        byte[] b = GridStore.readAll(f);
        if (b == null) return;
        List<GridStore.Entry> entries = GridStore.entries(b);
        String land = null;
        for (GridStore.Entry e : entries) if (GridStore.KEY_LANDSCAPE.equals(e.key)) land = e.value;
        if (land == null) return;
        Set<String> stored = geometry(new JSONArray(land));
        // Samsung may drop an item whose tile is unavailable, never add one.
        if (stored.isEmpty() || !preset.containsAll(stored) || stored.size() < preset.size() - 2) return;
        ByteArrayOutputStream out = new ByteArrayOutputStream(b.length);
        for (GridStore.Entry e : entries) {
            if (GridStore.KEY_LANDSCAPE.equals(e.key) || GridStore.KEY_LANDSCAPE_FIRST.equals(e.key)) continue;
            out.write(b, e.start, e.end - e.start);
        }
        if (out.size() == 0) return;
        GridStore.writeAtomic(backup, b);
        GridStore.writeAtomic(f, out.toByteArray());
        Util.log("stock landscape preset removed from " + f.getName() + " (will be re-seeded)");
    }

    private static Set<String> presetGeometry(String apkPath) throws Exception {
        try (ZipFile zip = new ZipFile(apkPath)) {
            ZipEntry e = zip.getEntry(PRESET_ASSET);
            if (e == null || e.getSize() > GridStore.MAX_BYTES) return null;
            String json;
            try (InputStream in = zip.getInputStream(e)) {
                json = new String(GridStore.readStream(in), StandardCharsets.UTF_8);
            }
            JSONArray arr = new JSONObject(json).optJSONArray("LANDSCAPE");
            return arr == null ? null : geometry(arr);
        }
    }

    private static Set<String> geometry(JSONArray arr) throws Exception {
        Set<String> s = new HashSet<>();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.getJSONObject(i);
            String type = o.getString("type");
            String key = type + "|" + o.getInt("spanX") + "|" + o.getInt("spanY")
                    + "|" + o.getInt("spanWidth") + "|" + o.getInt("spanHeight");
            // Include tile spec for QuickTile items so swapping a tile in place is treated as user-edited.
            if ("QuickTile".equals(type)) key += "|" + o.optString("spec", "");
            s.add(key);
        }
        return s;
    }

    private DefaultLandscape() {}
}
