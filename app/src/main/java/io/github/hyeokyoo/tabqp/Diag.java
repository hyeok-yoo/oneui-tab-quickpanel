package io.github.hyeokyoo.tabqp;

import android.content.Context;
import android.view.View;
import android.widget.TextView;

import java.lang.ref.WeakReference;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * Diagnostics. One-line state dumps are written to the Xposed log when the panel opens, so
 * a user's log alone shows why a layout went wrong on their device (no adb needed); limited
 * to the first few opens per orientation in each SystemUI process. Also hosts the debug-only
 * blur tier emulation.
 */
final class Diag {
    private static final int PER_ORIENTATION = 2;
    private static final int[] dumped = new int[6]; // by orientation; +3 = over the lock screen

    static void onPanelOpened(Object split) {
        if (DualShade.statusBarState() == 0) schedule(split, 0); // else see onLockScreenPanel
    }

    /** The panel was pulled open over the lock screen (the keyguard itself counts as "open"). */
    static void onLockScreenPanel(Object split) {
        schedule(split, 3);
    }

    private static void schedule(Object split, int base) {
        try {
            View root = (View) getField(split, "shadeRootView");
            if (root == null) return;
            int o = root.getResources().getConfiguration().orientation;
            if (o < 0 || o > 2 || dumped[base + o] >= PER_ORIENTATION) return;
            dumped[base + o]++;
            final WeakReference<Object> ref = new WeakReference<>(split);
            root.postDelayed(() -> dump(ref.get()), 600);
        } catch (Throwable ignored) {
        }
    }

    private static void dump(Object split) {
        if (split == null) return;
        StringBuilder sb = new StringBuilder("diag:");
        try {
            View nssl = (View) getField(split, "shadeRootView");
            View qsFrame = (View) getField(split, "qsFrame");
            Context ctx = nssl != null ? nssl.getContext() : null;
            if (ctx != null) {
                sb.append(" land=").append(Util.isLandscape(ctx))
                        .append(" dpi=").append(ctx.getResources().getDisplayMetrics().densityDpi)
                        .append(" w=").append(ctx.getResources().getDisplayMetrics().widthPixels)
                        .append(" font=").append(ctx.getResources().getConfiguration().fontScale);
            }
            sb.append(" | prefDual=").append(Prefs.dualShade())
                    .append(" split=").append(safe(() -> XposedHelpers.getStaticBooleanField(split.getClass(), "isEnabled")))
                    .append(" bar=").append(DualShade.statusBarState())
                    .append(" dual=").append(DualShade.isDual())
                    .append(" state=").append(safe(() -> XposedHelpers.getIntField(split, "currentState")))
                    .append(" touch=").append(safe(() -> XposedHelpers.callMethod(split, "getSplitTouchingState")));
            if (ctx != null) {
                Object picker = Picker.target();
                sb.append(" | picker=").append(picker.getClass().getSimpleName())
                        .append(" panelW=").append(safe(() -> Picker.call(picker, "getPanelWidth", ctx)))
                        .append(" popW=").append(safe(() -> XposedHelpers.callMethod(picker, "getPopOverWidth", ctx, false)))
                        .append(" nsslW=").append(safe(() -> Picker.call(picker, "getNSSLWidth", ctx)))
                        .append(" margin=").append(safe(() -> Picker.call(picker, "getPopOverMargin", ctx)));
            }
            sb.append(" | nssl=").append(geom(nssl)).append(" qsFrame=").append(geom(qsFrame));
            View header = DualShade.NOTI_HEADER_ID.findIn(nssl == null ? null : nssl.getRootView());
            sb.append(" headerPad=").append(header == null ? "null" : String.valueOf(header.getPaddingStart()));
            Object pop = PanelBlur.popOver();
            if (pop != null) {
                sb.append(" blur=").append(geom((View) safe(() -> XposedHelpers.getObjectField(pop, "blurView"))))
                        .append(" popCtxLand=").append(safe(() ->
                                Util.isLandscape((Context) XposedHelpers.getObjectField(pop, "context"))));
            }
            TextView clock = NotiCard.stockClock();
            sb.append(" | stockClock=").append(clock == null ? "null" : clock.getAlpha() + "@" + clock.isAttachedToWindow())
                    .append(" notiCard=").append(geom(NotiCard.cardRoot()));
            sb.append(" | blurTier=").append(blurTier(split.getClass().getClassLoader()))
                    .append(" qsEvt=").append(DualShade.listenerSpoofCount.get())
                    .append(" deopt=").append(Deopt.count())
                    .append(" topPad=").append(NotiCard.ambientTopPadding(nssl))
                    .append(" rowFix=").append(RowBackgroundFix.count())
                    .append(" reopen=").append(TwoColumn.quickReopens())
                    .append(" | ").append(PanelBlur.layersDiag());
        } catch (Throwable t) {
            sb.append(" error=").append(t);
        }
        Util.log(sb.toString());
    }

    /**
     * Debug only: emulate a device without live blur (e.g. Tab S10 FE).
     * adb shell setprop debug.tabqp.fakeblur massive|none  (empty = stock).
     */
    static void fakeBlurTier(ClassLoader cl) {
        String tier = Util.sysProp("debug.tabqp.fakeblur");
        if (tier.isEmpty()) return;
        try {
            // Fake the device feature flags QpRune reads in its static init (no final-field writes).
            final boolean captured = "massive".equals(tier);
            XposedBridge.hookAllMethods(XposedHelpers.findClass(
                    "com.samsung.android.feature.SemFloatingFeature", cl), "getBoolean", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    Object k = param.args.length > 0 ? param.args[0] : null;
                    if ("SEC_FLOATING_FEATURE_GRAPHICS_SUPPORT_3D_SURFACE_TRANSITION_FLAG".equals(k)) {
                        param.setResult(false);
                    } else if ("SEC_FLOATING_FEATURE_GRAPHICS_SUPPORT_CAPTURED_BLUR".equals(k)) {
                        param.setResult(captured);
                    }
                }
            });
            Util.log("debug fakeblur=" + tier + " (3D surface=false, captured=" + captured + ")");
        } catch (Throwable t) {
            Util.log("fakeblur error: " + t);
        }
    }

    private static String blurTier(ClassLoader cl) {
        try {
            Class<?> rune = XposedHelpers.findClass(Stock.SYSTEMUI + ".QpRune", cl);
            boolean def = XposedHelpers.getStaticBooleanField(rune, "QUICK_PANEL_BLUR_DEFAULT");
            boolean massive = XposedHelpers.getStaticBooleanField(rune, "QUICK_PANEL_BLUR_MASSIVE");
            return def ? "default" : massive ? "massive" : "none";
        } catch (Throwable t) {
            return "?";
        }
    }

    private static String geom(View v) {
        if (v == null) return "null";
        return v.getWidth() + "x" + v.getHeight() + "@" + Math.round(v.getX()) + ","
                + Math.round(v.getY()) + (v.getVisibility() == View.VISIBLE ? "" : "/vis" + v.getVisibility())
                + "/a" + v.getAlpha();
    }

    private static Object getField(Object o, String name) {
        try {
            return XposedHelpers.getObjectField(o, name);
        } catch (Throwable t) {
            return null;
        }
    }

    private interface Supplier {
        Object get() throws Throwable;
    }

    private static Object safe(Supplier s) {
        try {
            return s.get();
        } catch (Throwable t) {
            return "!" + t.getClass().getSimpleName();
        }
    }

    private Diag() {}
}
