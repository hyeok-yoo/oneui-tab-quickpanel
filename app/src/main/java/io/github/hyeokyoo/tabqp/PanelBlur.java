package io.github.hyeokyoo.tabqp;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import java.lang.ref.WeakReference;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedHelpers;

/**
 * Dual shade backdrop layers inside PanelPopOverManager's view, bottom to top:
 * full-screen blur (ours) < notification card (NotiCard) < stock QS blur card.
 *
 * The stock QS card's alpha tracks the panel expansion, either through its live blur view
 * (SecQSNewBlurView) or, on devices without live blur / with Reduce Transparency, through the
 * fallback SecPanelBackground. Both are followed here and mirrored to our two layers.
 *
 * On the lock screen the panel is stock (one side at a time), so only the full-screen blur is
 * shown there. Stock keeps the card's alpha at 0 until the panel is pulled over the keyguard.
 */
final class PanelBlur {
    private static final String BLUR_VIEW = Stock.SYSTEMUI + ".blur.SecQSNewBlurView";
    private static final String BACKGROUND = Stock.SYSTEMUI + ".statusbar.phone.SecPanelBackground";
    private static final String BACKGROUND_BINDER = Stock.SYSTEMUI + ".blur.ui.viewbinder.SecPanelBackgroundBinder";

    private static final FieldRef BG_DLS = new FieldRef("mIsDlsMode");
    private static final FieldRef BG_CURRENT_ALPHA = new FieldRef("mCurrentAlpha");

    private static volatile WeakReference<Object> popOverRef = new WeakReference<>(null);
    private static volatile WeakReference<View> stockBlurRef = new WeakReference<>(null);
    private static volatile WeakReference<View> stockBgRef = new WeakReference<>(null);
    private static volatile WeakReference<View> fullBlurRef = new WeakReference<>(null);
    private static volatile WeakReference<View> fullBlurRootRef = new WeakReference<>(null);

    static Object popOver() {
        return popOverRef.get();
    }

    static void install(ClassLoader cl) {
        // One initView hook builds both of our layers, which guarantees their Z-order.
        XposedHelpers.findAndHookMethod(Stock.POPOVER, cl, "initView", new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                Object popOver = param.thisObject;
                popOverRef = new WeakReference<>(popOver);
                stockBgRef = new WeakReference<>(viewField(popOver, "background"));
                try {
                    addFullBlur(popOver);
                } catch (Throwable t) {
                    Util.log("full blur error: " + t);
                }
                try {
                    NotiCard.attach(popOver);
                } catch (Throwable t) {
                    Util.log("noti card error: " + t);
                }
            }
        });

        Class<?> blurCls = XposedHelpers.findClass(BLUR_VIEW, cl);
        // The full-screen blur has no rounded corners.
        XposedHelpers.findAndHookMethod(blurCls, "getSemBlurInfoBuilder", new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                if (param.thisObject != fullBlurRef.get() || param.getResult() == null) return;
                try {
                    XposedHelpers.callMethod(param.getResult(), "setBackgroundCornerRadius", 0.0f);
                } catch (Throwable ignored) {
                }
            }
        });
        XposedHelpers.findAndHookMethod(blurCls, "setAlpha", float.class, new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                if (param.thisObject == stockBlurRef.get()) followStockAlpha(true);
            }
        });

        // No-blur path. On prebuilt speed-compiled firmware (Tab S10 FE), SecPanelBackground.setAlpha
        // (15 insns) is inlined into SecPanelBackgroundBinder.setAlpha (1544B), so the non-inlined
        // binder method is the primary trigger and SecPanelBackground.setAlpha the fallback.
        Class<?> bgCls = XposedHelpers.findClassIfExists(BACKGROUND, cl);
        if (bgCls != null) {
            XposedHelpers.findAndHookMethod(bgCls, "setAlpha", float.class, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (param.thisObject == stockBgRef.get()) followStockAlpha(false);
                }
            });
        }
        Class<?> binderCls = XposedHelpers.findClassIfExists(BACKGROUND_BINDER, cl);
        if (binderCls != null) {
            try {
                XposedHelpers.findAndHookMethod(binderCls, "setAlpha", float.class, new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        followStockAlpha(false);
                    }
                });
            } catch (Throwable t) {
                Util.log("bgBinder setAlpha hook skipped: " + t);
            }
        }
        Util.log("panel blur hooks installed");
    }

    /**
     * Applies the stock QS card's current alpha to the notification card and, when the live
     * blur itself changed, to the full-screen blur.
     */
    private static void followStockAlpha(boolean blurChanged) {
        View stockBlur = stockBlurRef.get();
        float blurA = stockBlur != null ? stockBlur.getAlpha() : 0f;
        if (blurChanged) {
            View full = fullBlurRef.get();
            if (full != null) full.setAlpha(Prefs.fullBlur() && DualShade.isDualAllowed() ? blurA : 0f);
        }
        NotiCard.setAlpha(blurA, Math.max(blurA, backgroundFraction(stockBgRef.get())));
    }

    /** Re-reads the stock card's current alpha (status bar state changed with the panel open). */
    static void refresh() {
        followStockAlpha(true);
    }

    /** Hides our layers at once (keyguard, dual shade switched off). */
    static void hide() {
        View full = fullBlurRef.get();
        if (full != null) full.setAlpha(0f);
        NotiCard.setAlpha(0f, 0f);
    }

    /**
     * SecPanelBackground keeps the expansion fraction in mCurrentAlpha (view alpha = fraction * max).
     * 0 when the fallback background is hidden (live blur active) or in DLS mode.
     */
    private static float backgroundFraction(View bg) {
        if (bg == null || bg.getVisibility() != View.VISIBLE || BG_DLS.getBool(bg, false)) return 0f;
        return BG_CURRENT_ALPHA.getFloat(bg, bg.getAlpha());
    }

    /** A copy of the stock blur card stretched over the whole panel, below everything else. */
    private static void addFullBlur(Object popOver) {
        View panel = viewField(popOver, "mView");
        View stockBlur = viewField(popOver, "blur");
        if (panel == null || stockBlur == null) return;
        stockBlurRef = new WeakReference<>(stockBlur);
        Context ctx = panel.getContext();
        View stockRoot = panel.findViewById(Util.resId(ctx, "sec_qs_new_blur_view", "id"));
        if (stockRoot == null || !(stockRoot.getParent() instanceof ViewGroup)) return;
        ViewGroup parent = (ViewGroup) stockRoot.getParent();
        View old = fullBlurRootRef.get();
        if (old != null) {
            if (old.getParent() == parent) return;
            if (old.getParent() instanceof ViewGroup) ((ViewGroup) old.getParent()).removeView(old);
        }
        View root = LayoutInflater.from(ctx)
                .inflate(Util.resId(ctx, "sec_qs_new_blur_view", "layout"), parent, false);
        View card = root.findViewById(Util.resId(ctx, "qs_new_blur_view", "id"));
        View blur = root.findViewById(Util.resId(ctx, "qs_new_blur", "id"));
        View grad = root.findViewById(Util.resId(ctx, "qs_blur_gradient", "id"));
        if (card == null || blur == null) return;
        if (grad != null) {
            grad.setVisibility(View.GONE);
            try {
                XposedHelpers.setObjectField(blur, "imageView", null);
            } catch (Throwable ignored) {
            }
        }
        ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) card.getLayoutParams();
        lp.width = ViewGroup.LayoutParams.MATCH_PARENT;
        lp.height = ViewGroup.LayoutParams.MATCH_PARENT;
        lp.topMargin = 0;
        card.setLayoutParams(lp);
        blur.setVisibility(View.VISIBLE);
        blur.setAlpha(0f);
        hideFromStock(root);
        int at = parent.indexOfChild(stockRoot);
        View notiCard = NotiCard.cardRoot();
        if (notiCard != null && notiCard.getParent() == parent) at = Math.min(at, parent.indexOfChild(notiCard));
        parent.addView(root, at);
        fullBlurRootRef = new WeakReference<>(root);
        fullBlurRef = new WeakReference<>(blur);
        // Re-apply SemBlurInfo now that fullBlurRef is set so cornerRadius becomes 0 (edge-to-edge).
        try {
            Object builder = XposedHelpers.callMethod(blur, "getSemBlurInfoBuilder");
            if (builder != null) {
                XposedHelpers.callMethod(blur, "semSetBlurInfo", XposedHelpers.callMethod(builder, "build"));
            }
        } catch (Throwable ignored) {
        }
        Util.log("full blur added");
    }

    /**
     * Stock code finds its views by id from the panel root and accessibility walks the tree;
     * a copied layout must be invisible to both.
     */
    static void hideFromStock(View root) {
        clearIds(root);
        root.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
    }

    private static void clearIds(View v) {
        v.setId(View.NO_ID);
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) clearIds(g.getChildAt(i));
        }
    }

    private static View viewField(Object o, String name) {
        try {
            Object v = XposedHelpers.getObjectField(o, name);
            return v instanceof View ? (View) v : null;
        } catch (Throwable t) {
            return null;
        }
    }

    /** Alpha/visibility of every layer that paints the cards, for Diag. */
    static String layersDiag() {
        return "stockBlur=" + av(stockBlurRef.get()) + " stockBg=" + av(stockBgRef.get())
                + " fullBlur=" + av(fullBlurRef.get()) + " notiBlur=" + av(NotiCard.cardBlur())
                + " notiBg=" + av(NotiCard.cardBg());
    }

    private static String av(View v) {
        if (v == null) return "null";
        return v.getAlpha() + (v.getVisibility() == View.VISIBLE ? "" : "/vis" + v.getVisibility());
    }

    private PanelBlur() {}
}
