package io.github.hyeokyoo.tabqp;

import android.content.Context;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedHelpers;

/**
 * Card widths. SecQSPanelResourceLargePicker is the single source of the tablet panel
 * widths (getPanelWidth = QS card, getNSSLWidth = notification list), so the hooks here
 * size both cards; everything else asks the picker through the accessors below.
 *
 * Landscape: both cards get the same width, with equal outer margins and gap (the pop-over
 * margin). Portrait dual shade: QS keeps its stock width and notifications take the rest.
 */
final class Picker {
    private static final String RESOURCE_PICKER = Stock.SYSTEMUI + ".qs.SecQSPanelResourcePicker";
    private static final String DEPENDENCY = Stock.SYSTEMUI + ".Dependency";

    /** Set while getPanelWidth() must answer with the stock width on this thread. */
    private static final ThreadLocal<Boolean> STOCK_PANEL_WIDTH = new ThreadLocal<>();
    private static final ResRef CLOCK_PAD_RATIO = new ResRef("qs_clock_side_padding_portrait_ratio", "dimen");
    private static ClassLoader loader;
    private static volatile Object resourcePicker;

    // --- accessors -----------------------------------------------------------

    /** The picker stock code is currently using (SecQSPanelResourcePicker's target). */
    static Object target() {
        Object picker = resourcePicker;
        if (picker == null) {
            Object dep = XposedHelpers.getStaticObjectField(XposedHelpers.findClass(DEPENDENCY, loader), "sDependency");
            picker = XposedHelpers.callMethod(dep, "getDependencyInner",
                    XposedHelpers.findClass(RESOURCE_PICKER, loader));
            resourcePicker = picker;
        }
        return XposedHelpers.callMethod(XposedHelpers.getObjectField(picker, "resourcePickHelper"), "getTargetPicker");
    }

    static int call(Object picker, String method, Context ctx) {
        return (Integer) XposedHelpers.callMethod(picker, method, ctx);
    }

    static int panelWidth(Context ctx) {
        return call(target(), "getPanelWidth", ctx);
    }

    static int margin(Context ctx) {
        return call(target(), "getPopOverMargin", ctx);
    }

    /** True when the landscape QS card is wider than stock. */
    static boolean widensLandscape() {
        return Prefs.dualShade() || Prefs.landscape8Col();
    }

    /** True while the notification list keeps its stock width: dual shade off, or lock screen. */
    private static boolean keepsStockNotiWidth() {
        if (!Prefs.dualShade()) return true;
        int state = DualShade.statusBarState();
        return state == 1 || state == 2;
    }

    private static int stockPanelWidth(Object picker, Context ctx) {
        STOCK_PANEL_WIDTH.set(Boolean.TRUE);
        try {
            return call(picker, "getPanelWidth", ctx);
        } finally {
            STOCK_PANEL_WIDTH.remove();
        }
    }

    /** Landscape card width: (display - 3 margins) / 2. */
    private static int cardWidth(Object picker, Context ctx) {
        int display = ctx.getResources().getDisplayMetrics().widthPixels;
        return (display - 3 * call(picker, "getPopOverMargin", ctx)) / 2;
    }

    // --- hooks ---------------------------------------------------------------

    static void install(ClassLoader cl) {
        loader = cl;
        Class<?> large = XposedHelpers.findClass(Stock.PICKER_LARGE, cl);

        // Stock getNotificationSidePadding multiplies getPanelWidth() by a ratio. When dual
        // shade is off (or on lockscreen), keep stock panelWidth inside that call so stock
        // notification popover padding is never inflated by our wide QS card width.
        XposedHelpers.findAndHookMethod(large, "getNotificationSidePadding", Context.class, new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                if (!DualShade.isDual()) STOCK_PANEL_WIDTH.set(Boolean.TRUE);
            }

            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                STOCK_PANEL_WIDTH.remove();
            }
        });
        XposedHelpers.findAndHookMethod(large, "getPanelWidth", Context.class, new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                try {
                    if (Boolean.TRUE.equals(STOCK_PANEL_WIDTH.get())) return;
                    Context ctx = (Context) param.args[0];
                    if (!Util.isLandscape(ctx) || !widensLandscape()) return;
                    param.setResult(cardWidth(param.thisObject, ctx));
                } catch (Throwable t) {
                    Util.log("getPanelWidth hook error: " + t);
                }
            }
        });
        XposedHelpers.findAndHookMethod(large, "getNSSLWidth", Context.class, new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                try {
                    if (keepsStockNotiWidth()) return;
                    Context ctx = (Context) param.args[0];
                    Object self = param.thisObject;
                    // The notification card is the NSSL rows plus NotiCard padding.
                    int inset = 2 * call(self, "getNotificationSidePadding", ctx)
                            - 2 * Util.dp(ctx, NotiCard.CARD_PAD_DP);
                    if (Util.isLandscape(ctx)) {
                        param.setResult(cardWidth(self, ctx) + inset);
                        return;
                    }
                    int display = ctx.getResources().getDisplayMetrics().widthPixels;
                    int notiCardW = display - call(self, "getPanelWidth", ctx)
                            - 3 * call(self, "getPopOverMargin", ctx);
                    if (notiCardW + inset > 0) param.setResult(notiCardW + inset);
                } catch (Throwable t) {
                    Util.log("getNSSLWidth hook error: " + t);
                }
            }
        });

        // Prebuilt speed-compiled SystemUI.odex (e.g. Galaxy Tab S10 FE) inlines final
        // getPanelWidth() and getNSSLWidth() into same-class callers (getPopOverWidth,
        // getAlbumArtWidth, getQSClockSidePadding, getNotificationSidePadding,
        // getQQSPanelSidePadding). Deoptimize the whole picker class first so every current
        // and future same-class caller hits our hooks, and keep the direct hooks below for
        // frameworks without deoptimizeMethod.
        int deopt = Deopt.allDeclared(large);
        XposedHelpers.findAndHookMethod(large, "getPopOverWidth", Context.class, boolean.class, new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                try {
                    boolean isNoti = (Boolean) param.args[1];
                    param.setResult(call(param.thisObject, isNoti ? "getNSSLWidth" : "getPanelWidth",
                            (Context) param.args[0]));
                } catch (Throwable t) {
                    Util.log("getPopOverWidth hook error: " + t);
                }
            }
        });
        try {
            XposedHelpers.findAndHookMethod(large, "getAlbumArtWidth", Context.class, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    try {
                        Context ctx = (Context) param.args[0];
                        if (!Util.isLandscape(ctx) || !widensLandscape()) return;
                        Object self = param.thisObject;
                        param.setResult(call(self, "getPanelWidth", ctx) - 2 * call(self, "getPanelSidePadding", ctx));
                    } catch (Throwable t) {
                        Util.log("getAlbumArtWidth hook error: " + t);
                    }
                }
            });
            XposedHelpers.findAndHookMethod(large, "getQSClockSidePadding", Context.class, boolean.class,
                    new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            try {
                                Context ctx = (Context) param.args[0];
                                if (!Util.isLandscape(ctx) || !widensLandscape()) return;
                                int ratio = CLOCK_PAD_RATIO.id(ctx);
                                if (ratio == 0) return;
                                Object self = param.thisObject;
                                int panelW = call(self, "getPanelWidth", ctx);
                                float pad = ctx.getResources().getFloat(ratio);
                                // true = the clock above the notification list, false = the QS header.
                                // The former sits in qs_frame, which we keep at the QS width; when the
                                // notification card is narrower than that, inset it to the card (#4).
                                if ((Boolean) param.args[1] && keepsStockNotiWidth()) {
                                    int inset = (panelW - call(self, "getNSSLWidth", ctx)) / 2;
                                    param.setResult(Math.max(0, inset + (int) (pad * stockPanelWidth(self, ctx))));
                                    return;
                                }
                                param.setResult((int) (pad * panelW));
                            } catch (Throwable t) {
                                Util.log("getQSClockSidePadding hook error: " + t);
                            }
                        }
                    });
        } catch (Throwable t) {
            Util.log("picker secondary hooks skipped: " + t);
        }
        Util.log("picker hooks installed (deopt=" + deopt + ")");
    }

    private Picker() {}
}
