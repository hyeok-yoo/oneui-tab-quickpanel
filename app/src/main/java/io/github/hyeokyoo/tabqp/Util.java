package io.github.hyeokyoo.tabqp;

import android.content.Context;
import android.content.res.Configuration;

import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/** Small helpers shared by every hook class. */
final class Util {
    private static final String TAG = "TabQP";

    static void log(String msg) {
        XposedBridge.log(TAG + ": " + msg);
    }

    static int dp(Context ctx, float dp) {
        return Math.round(dp * ctx.getResources().getDisplayMetrics().density);
    }

    static boolean isLandscape(Context ctx) {
        return ctx.getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
    }

    static boolean isNight(Context ctx) {
        return (ctx.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
    }

    /** Resource id in the context's own package, or 0. */
    static int resId(Context ctx, String name, String type) {
        return ctx.getResources().getIdentifier(name, type, ctx.getPackageName());
    }

    /** System property value, or "" when unset or unreadable. */
    static String sysProp(String key) {
        try {
            Object v = XposedHelpers.callStaticMethod(Class.forName("android.os.SystemProperties"), "get", key, "");
            return v == null ? "" : (String) v;
        } catch (Throwable t) {
            return "";
        }
    }

    private Util() {}
}
