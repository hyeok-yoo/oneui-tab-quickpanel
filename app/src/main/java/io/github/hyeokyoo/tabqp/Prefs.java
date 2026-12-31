package io.github.hyeokyoo.tabqp;

import android.os.SystemClock;

import de.robv.android.xposed.XSharedPreferences;

/**
 * The module's switches (keys, defaults, dependencies) and the SystemUI-side reader backed by
 * LSPosed/Vector's xposedsharedprefs (SELinux-safe, read-only from hooked targets).
 */
final class Prefs {
    static final String PKG = "io.github.hyeokyoo.tabqp";
    static final String NAME = "tabqp_prefs";

    /**
     * Every switch. {@code restart}: read once when SystemUI starts, otherwise re-read at every
     * panel pull. {@code parent}: the switch this one depends on in the settings screen.
     */
    enum Key {
        ENABLED("module_enabled", true, true, null),
        DUAL_SHADE("dual_shade", true, false, ENABLED),
        FULL_BLUR("full_blur", true, false, DUAL_SHADE),
        TWO_COL_NOTI("two_col_noti", true, false, DUAL_SHADE),
        TWO_COL_HEADERS("two_col_headers", false, false, TWO_COL_NOTI),
        LANDSCAPE_8COL("landscape_8col", true, true, ENABLED),
        TILE_BOX_8COL("tile_box_8col", true, true, LANDSCAPE_8COL),
        ENLARGE_UI("enlarge_ui", true, true, ENABLED),
        KEEP_MEDIA_SIZE("keep_media_size", false, true, ENABLED),
        SAFE_MODE_GUARD("safe_mode_guard", true, true, ENABLED);

        final String key;
        final boolean def, restart;
        final Key parent;

        Key(String key, boolean def, boolean restart, Key parent) {
            this.key = key;
            this.def = def;
            this.restart = restart;
            this.parent = parent;
        }
    }

    private static final long RELOAD_INTERVAL_MS = 150L;
    private static volatile XSharedPreferences xprefs;
    private static volatile long lastReloadAt;

    private static XSharedPreferences get() {
        XSharedPreferences p = xprefs;
        if (p == null) {
            synchronized (Prefs.class) {
                p = xprefs;
                if (p == null) {
                    p = new XSharedPreferences(PKG, NAME);
                    p.makeWorldReadable();
                    xprefs = p;
                    lastReloadAt = SystemClock.uptimeMillis();
                }
            }
            return p;
        }
        long now = SystemClock.uptimeMillis();
        if (now - lastReloadAt >= RELOAD_INTERVAL_MS) {
            lastReloadAt = now;
            if (p.hasFileChanged()) p.reload();
        }
        return p;
    }

    /** Immediately reloads preferences from disk (called at the start of every panel pull). */
    static void forceReload() {
        try {
            XSharedPreferences p = get();
            lastReloadAt = SystemClock.uptimeMillis();
            p.reload();
        } catch (Throwable ignored) {
        }
    }

    private static boolean read(Key k) {
        try {
            return get().getBoolean(k.key, k.def);
        } catch (Throwable t) {
            return k.def;
        }
    }

    /** A feature switch counts only while the master switch is on. */
    private static boolean on(Key k) {
        return read(Key.ENABLED) && read(k);
    }

    static boolean enabled() { return read(Key.ENABLED); }
    static boolean safeModeGuard() { return read(Key.SAFE_MODE_GUARD); }
    static boolean dualShade() { return on(Key.DUAL_SHADE); }
    static boolean fullBlur() { return on(Key.FULL_BLUR); }
    static boolean twoColNoti() { return on(Key.TWO_COL_NOTI); }
    static boolean twoColHeaders() { return on(Key.TWO_COL_HEADERS); }
    static boolean landscape8Col() { return on(Key.LANDSCAPE_8COL); }
    static boolean tileBox8Col() { return on(Key.TILE_BOX_8COL); }
    static boolean enlargeUi() { return on(Key.ENLARGE_UI); }
    static boolean keepMediaSize() { return on(Key.KEEP_MEDIA_SIZE); }

    private Prefs() {}
}
