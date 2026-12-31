package io.github.hyeokyoo.tabqp;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.LocaleList;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.lang.ref.WeakReference;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * Dual shade, notification side: the notification list sits on its own blur card
 * identical to the QS card, with the clock + date at its top-left and
 * "notification settings" / "clear all" at its top-right. The QS header keeps only its
 * buttons. The card is a copy of Samsung's own pop-over blur layout; the buttons call the
 * stock footer buttons, whose row is hidden while the dual shade is shown.
 *
 * Everything is re-synced from the stock views on every NSSL pre-draw ({@link #sync}).
 */
final class NotiCard {
    static final float CARD_PAD_DP = 24f;              // card edge -> notification rows / header
    private static final float HEADER_DP = 92f;        // card top -> first notification
    private static final float COL_HEADER_DP = 22f;    // extra height for 2-column category titles
    private static final float COL_HEADER_TOP_DP = 82f;
    private static final float PAD_TOP_DP = 20f;
    private static final float PAD_BOTTOM_DP = 22f;
    private static final float MIN_LIST_DP = 64f;      // card height with no notifications below header
    private static final float SCREEN_BOTTOM_GAP_DP = 24f;
    private static final float CLOCK_SP = 40f;
    private static final float DATE_SP = 18f;
    private static final float COL_LABEL_SP = 13f;
    private static final float PILL_SP = 15f;
    // Same two shadow layers as the stock QS card: {radius, dy}.
    private static final float[] LARGE_SHADOW = {60f, 15f};
    private static final float[] SMALL_SHADOW = {10f, 2f};
    private static final int SHADOW_COLOR_FALLBACK = 0x1A000000;

    private static final String POLICY = Stock.SYSTEMUI + ".statusbar.policy.";
    private static final String NPVC = Stock.SYSTEMUI + ".shade.NotificationPanelViewController";

    // PanelPopOverManager
    private static final FieldRef POP_BLUR_TOP_MARGIN = new FieldRef("blurViewTopMargin");
    private static final FieldRef POP_BLUR = new FieldRef("blur");
    private static final FieldRef POP_BACKGROUND = new FieldRef("background");
    private static final FieldRef POP_LARGE_SHADOW = new FieldRef("largeShadowView");
    private static final FieldRef POP_SMALL_SHADOW = new FieldRef("smallShadowView");
    private static final FieldRef POP_LARGE_DIST = new FieldRef("largeShadowViewDistanceFromBlur");
    private static final FieldRef POP_SMALL_DIST = new FieldRef("smallShadowViewDistanceFromBlur");
    // SecQSBlurShadowView
    private static final FieldRef SHADOW_INSET = new FieldRef("contentInset");
    private static final FieldRef SHADOW_EXPANDED = new FieldRef("panelExpanded");
    private static final FieldRef SHADOW_ENABLED = new FieldRef("enabled");
    private static final FieldRef SHADOW_DLS = new FieldRef("isDlsMode");
    private static final FieldRef SHADOW_DX = new FieldRef("dx");
    private static final FieldRef SHADOW_COLOR = new FieldRef("color");
    // SecQSNewBlurView
    private static final FieldRef BLUR_BLOCKED = new FieldRef("isBlurBlocked");
    private static final FieldRef BLUR_DLS = new FieldRef("isDlsMode");
    // SecPanelBackground
    private static final FieldRef BG_MAX_ALPHA = new FieldRef("mMaxAlpha");
    private static final FieldRef BG_CURRENT_ALPHA = new FieldRef("mCurrentAlpha");
    private static final FieldRef BG_DLS = new FieldRef("mIsDlsMode");
    // NotificationStackScrollLayout and friends
    private static final FieldRef NSSL_SHELF = new FieldRef("mShelf");
    private static final FieldRef NSSL_SIDE_PAD = new FieldRef("mSidePaddings");
    private static final FieldRef NSSL_AMBIENT = new FieldRef("mAmbientState");
    private static final FieldRef NSSL_EXPANDED_HEIGHT = new FieldRef("mExpandedHeight");
    private static final FieldRef AMBIENT_TOP_PAD = new FieldRef("mTopPadding");
    private static final FieldRef NPVC_NSSL_CONTROLLER = new FieldRef("mNotificationStackScrollLayoutController");
    private static final FieldRef CONTROLLER_VIEW = new FieldRef("mView");
    private static final FieldRef ROW_ACTUAL_HEIGHT = new FieldRef("mActualHeight");
    private static final FieldRef ROW_CLIP_BOTTOM = new FieldRef("mClipBottomAmount");

    private static final ResRef LARGE_SHADOW_COLOR = new ResRef("qs_large_shadow_color", "color");
    private static final ResRef SMALL_SHADOW_COLOR = new ResRef("qs_small_shadow_color", "color");
    private static final ResRef HEADER_TINT = new ResRef("sec_qs_header_tint_color", "color");
    private static final ResRef SHELF_TEXT_AREA = new ResRef("notification_shelf_text_area", "id");
    private static final ResRef NOTI_SETTING = new ResRef("noti_setting", "id");
    private static final ResRef CLEAR_ALL = new ResRef("clear_all", "id");
    private static final ResRef STACK_GUIDELINE = new ResRef("qs_edge_guideline", "id");
    private static final ResRef QS_FRAME = new ResRef("qs_frame", "id");

    /** The views of one attached card; replaced as a whole when the shade is re-inflated. */
    private static final class Card {
        ViewGroup nssl;
        View root, panel, blur, background, largeShadow, smallShadow;
        FrameLayout header;
        LinearLayout titleRow, colHeader;
        TextView clock, date, settings, clear, leftLabel, rightLabel;
        int clockColor, dateColor; // last applied, 0 = none yet
        Drawable stockBackground; // the one ours was copied from
        int densityDpi; // of the header, as is its language
        LocaleList locales;
    }

    private static volatile Card card;
    private static WeakReference<Object> popOverRef = new WeakReference<>(null);
    private static WeakReference<TextView> stockClockRef = new WeakReference<>(null);
    private static WeakReference<TextView> stockDateRef = new WeakReference<>(null);
    private static final ThreadLocal<Boolean> IN_TOP_PAD_SYNC = new ThreadLocal<>();
    private static final ViewTreeObserver.OnPreDrawListener PRE_DRAW = () -> {
        syncSafe();
        return true;
    };

    private static float headerAlpha;
    private static boolean footerHidden;
    private static long lastSyncErrLogAt;

    static View cardRoot() {
        Card c = card;
        return c == null ? null : c.root;
    }

    static View cardBlur() {
        Card c = card;
        return c == null ? null : c.blur;
    }

    static View cardBg() {
        Card c = card;
        return c == null ? null : c.background;
    }

    static TextView stockClock() {
        return stockClockRef.get();
    }

    // --- hooks ---------------------------------------------------------------

    static void install(ClassLoader cl) {
        hookTopPadding(cl);
        hookStockClock(cl);
        Util.log("noti card hooks installed");
    }

    /**
     * Notifications start below the card header.
     *
     * Hooks BOTH NSSL.getTopPadding() AND NotificationPanelViewController
     * .requestScrollerTopPaddingUpdate() (445 DEX insns, never inlined). On prebuilt
     * speed-compiled firmware (Tab S10 FE), NSSL.getTopPadding() (11 insns) is inlined into 12
     * NSSL/QS/DragDown callers that read mAmbientState.mTopPadding directly; writing the floor
     * into mAmbientState.mTopPadding covers every inlined reader at zero runtime cost.
     */
    private static void hookTopPadding(ClassLoader cl) {
        XposedHelpers.findAndHookMethod(Stock.NSSL, cl, "getTopPadding", new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                int top = desiredTopPadding((View) param.thisObject);
                if (top > 0 && (Integer) param.getResult() < top) param.setResult(top);
            }
        });
        Class<?> npvc = XposedHelpers.findClassIfExists(NPVC, cl);
        if (npvc == null) return;
        XposedBridge.hookAllMethods(npvc, "requestScrollerTopPaddingUpdate", new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                if (Boolean.TRUE.equals(IN_TOP_PAD_SYNC.get()) || !DualShade.isDual()) return;
                try {
                    Object v = CONTROLLER_VIEW.get(NPVC_NSSL_CONTROLLER.get(param.thisObject));
                    if (!(v instanceof View)) return;
                    View nssl = (View) v;
                    int top = desiredTopPadding(nssl);
                    Object ambient = NSSL_AMBIENT.get(nssl);
                    if (top <= 0 || ambient == null || AMBIENT_TOP_PAD.getInt(ambient, 0) >= top) return;
                    IN_TOP_PAD_SYNC.set(Boolean.TRUE);
                    try {
                        if (!AMBIENT_TOP_PAD.setInt(ambient, top)) return;
                        XposedHelpers.callMethod(nssl, "updateAlgorithmHeightAndPadding");
                        XposedHelpers.callMethod(nssl, "updateContentHeight");
                        XposedHelpers.callMethod(nssl, "updateStackPosition", false);
                        float expanded = NSSL_EXPANDED_HEIGHT.getFloat(nssl, -1f);
                        if (expanded >= 0f) XposedHelpers.callMethod(nssl, "setExpandedHeight", expanded);
                    } finally {
                        IN_TOP_PAD_SYNC.remove();
                    }
                } catch (Throwable ignored) {
                }
            }
        });
    }

    /** Tracks the stock QS header clock and date views (keeps the user's format, seconds etc.). */
    private static void hookStockClock(ClassLoader cl) {
        final String bell = POLICY + "QSClockBellSound";
        XposedHelpers.findAndHookMethod(POLICY + "QSClockPanelView", cl, "notifyTimeChanged", bell, new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                stockClockRef = new WeakReference<>((TextView) param.thisObject);
                syncSafe();
            }
        });
        // QSShortenDatePanelView overrides notifyTimeChanged without calling super, so hook it
        // as well as QSDate (where only the shortened date view counts).
        Class<?> shortenDate = XposedHelpers.findClassIfExists(POLICY + "QSShortenDatePanelView", cl);
        if (shortenDate != null) {
            XposedHelpers.findAndHookMethod(shortenDate, "notifyTimeChanged", bell, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    stockDateRef = new WeakReference<>((TextView) param.thisObject);
                    syncSafe();
                }
            });
        }
        XposedHelpers.findAndHookMethod(POLICY + "QSDate", cl, "notifyTimeChanged", bell, new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                if (!param.thisObject.getClass().getName().endsWith("QSShortenDatePanelView")) return;
                stockDateRef = new WeakReference<>((TextView) param.thisObject);
                syncSafe();
            }
        });
        // The header clock/date are TextViews inside the compose header; grab them here too.
        XposedBridge.hookAllMethods(XposedHelpers.findClass(Stock.QS + "ui.panel.SecQuickSettingHeaderKt", cl),
                "HeaderContainer$applyStyle", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (!(param.args[0] instanceof TextView)) return;
                        TextView tv = (TextView) param.args[0];
                        String n = tv.getClass().getName();
                        if (n.contains("Date")) stockDateRef = new WeakReference<>(tv);
                        else if (n.contains("Clock")) stockClockRef = new WeakReference<>(tv);
                        syncSafe();
                    }
                });
    }

    // --- top padding and position, as seen by the notification stack ----------------

    static int desiredTopPadding(View nssl) {
        Object pop = popOverRef.get();
        if (pop == null || nssl == null || !DualShade.isDual()) return 0;
        float headerDp = HEADER_DP + (Prefs.twoColHeaders() && TwoColumn.isMeasuredTwoCol() ? COL_HEADER_DP : 0f);
        return POP_BLUR_TOP_MARGIN.getInt(pop, 0) + Util.dp(nssl.getContext(), headerDp);
    }

    static int ambientTopPadding(View nssl) {
        return AMBIENT_TOP_PAD.getInt(NSSL_AMBIENT.get(nssl), -1);
    }

    private static int sidePadding(View nssl) {
        return NSSL_SIDE_PAD.getInt(nssl, 0);
    }

    /** NSSL x so that the card's left edge sits at the pop-over margin, like the QS card's right edge. */
    static float nsslTranslationX(View nssl, int margin) {
        return margin + Util.dp(nssl.getContext(), CARD_PAD_DP) - sidePadding(nssl) - nssl.getLeft();
    }

    // --- build ---------------------------------------------------------------

    /**
     * Attaches the notification card directly below the stock QS blur card (and above the
     * full-screen blur). Called from PanelBlur's PanelPopOverManager.initView hook.
     *
     * The keyguard moves the notification stack out of this container shortly after SystemUI
     * starts, and the first initView can come before or after that. So the container is taken
     * from the stock card, never from the stack: otherwise a late first initView would leave
     * the panel without a notification card until SystemUI restarts.
     */
    static void attach(Object popOver) {
        View panel = (View) XposedHelpers.getObjectField(popOver, "mView");
        Object nsslController = XposedHelpers.getObjectField(popOver, "notificationStackScrollLayoutController");
        if (panel == null || nsslController == null) return;
        ViewGroup nssl = (ViewGroup) XposedHelpers.getObjectField(nsslController, "mView");
        if (nssl == null) return;
        popOverRef = new WeakReference<>(popOver);
        Context ctx = panel.getContext();
        View stockRoot = panel.findViewById(Util.resId(ctx, "sec_qs_new_blur_view", "id"));
        // Transient before the blur view is attached.
        if (stockRoot == null || !(stockRoot.getParent() instanceof ViewGroup)) return;
        ViewGroup parent = (ViewGroup) stockRoot.getParent();
        Card old = card;
        if (old != null) {
            if (old.root.getParent() == parent && old.nssl == nssl) return;
            detach(old.root);
            detach(old.header);
        }

        // Card: a copy of the stock blur card, placed right under the stock QS card.
        Card c = new Card();
        c.nssl = nssl;
        c.root = LayoutInflater.from(ctx).inflate(Util.resId(ctx, "sec_qs_new_blur_view", "layout"), parent, false);
        c.panel = c.root.findViewById(Util.resId(ctx, "qs_new_blur_view", "id"));
        c.blur = c.root.findViewById(Util.resId(ctx, "qs_new_blur", "id"));
        c.background = c.root.findViewById(Util.resId(ctx, "qs_new_blur_background", "id"));
        if (c.panel == null || c.blur == null) return;
        c.blur.setVisibility(View.VISIBLE);
        c.blur.setAlpha(0f);
        try {
            c.largeShadow = initShadow(c.root.findViewById(Util.resId(ctx, "qs_large_shadow_view", "id")),
                    LARGE_SHADOW, LARGE_SHADOW_COLOR.color(ctx, SHADOW_COLOR_FALLBACK));
            c.smallShadow = initShadow(c.root.findViewById(Util.resId(ctx, "qs_small_shadow_view", "id")),
                    SMALL_SHADOW, SMALL_SHADOW_COLOR.color(ctx, SHADOW_COLOR_FALLBACK));
        } catch (Throwable t) {
            Util.log("noti card shadow error: " + t);
            c.largeShadow = c.smallShadow = null;
        }
        PanelBlur.hideFromStock(c.root);
        parent.addView(c.root, parent.indexOfChild(stockRoot));

        // Header: right above the slot of the notification stack in the stock layout.
        buildHeader(ctx, c);
        parent.addView(c.header, stackSlot(parent, nssl) + 1,
                new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        c.header.setVisibility(View.GONE);

        card = c;
        ViewTreeObserver observer = nssl.getViewTreeObserver();
        observer.removeOnPreDrawListener(PRE_DRAW);
        observer.addOnPreDrawListener(PRE_DRAW);
        Util.log("noti card added" + (nssl.getParent() == parent ? "" : " (stack already moved)"));
    }

    /** Index of the notification stack in the stock layout, or of the view just below it once it moved. */
    private static int stackSlot(ViewGroup parent, View nssl) {
        int at = parent.indexOfChild(nssl);
        if (at < 0) at = parent.indexOfChild(STACK_GUIDELINE.findIn(parent));
        if (at < 0) at = parent.indexOfChild(QS_FRAME.findIn(parent));
        return at < 0 ? parent.getChildCount() - 1 : at;
    }

    /**
     * SecPanelBackgroundBinder mutates the shared R.drawable.qs_blur_drawable ConstantState
     * in place without calling .mutate(), so shadow views inflated after boot receive an
     * opaque dark background. Clearing the background removes that black box, and
     * setWillNotDraw(false) re-enables SecQSBlurShadowView.onDraw() on FrameLayout.
     */
    private static View initShadow(View v, float[] layer, int color) {
        if (v == null) return null;
        v.setBackground(null);
        v.setWillNotDraw(false);
        XposedHelpers.callMethod(v, "setShadowLayer", layer[0], 0f, layer[1], color);
        v.setVisibility(View.VISIBLE);
        v.setAlpha(0f);
        return v;
    }

    /** Sizes and column labels are fixed when the header is built: follow display size and language. */
    private static void rebuildHeader(Card c) {
        View old = c.header;
        ViewGroup parent = (ViewGroup) old.getParent();
        int at = parent.indexOfChild(old);
        parent.removeViewAt(at);
        c.clockColor = c.dateColor = 0;
        buildHeader(c.nssl.getContext(), c);
        c.header.setAlpha(old.getAlpha());
        c.header.setVisibility(old.getVisibility());
        parent.addView(c.header, at, old.getLayoutParams());
    }

    private static void buildHeader(Context ctx, Card c) {
        Configuration cfg = ctx.getResources().getConfiguration();
        c.densityDpi = cfg.densityDpi;
        c.locales = cfg.getLocales();
        c.header = new FrameLayout(ctx);
        c.header.setClipChildren(false);

        c.clock = text(ctx, 600, CLOCK_SP);
        c.clock.setIncludeFontPadding(false);
        c.date = text(ctx, 400, DATE_SP);
        c.date.setPadding(Util.dp(ctx, 10), 0, 0, 0);
        LinearLayout time = new LinearLayout(ctx);
        time.setOrientation(LinearLayout.HORIZONTAL);
        time.setBaselineAligned(true);
        time.addView(c.clock);
        time.addView(c.date);

        c.settings = pill(ctx, label(ctx, "notification_settings", "Notification settings"));
        c.clear = pill(ctx, label(ctx, "clear_all_notifications_text", "Clear all"));
        c.settings.setOnClickListener(v -> clickFooter(NOTI_SETTING));
        c.clear.setOnClickListener(v -> clickFooter(CLEAR_ALL));
        LinearLayout.LayoutParams pillLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pillLp.leftMargin = Util.dp(ctx, 8);

        c.titleRow = new LinearLayout(ctx);
        c.titleRow.setOrientation(LinearLayout.HORIZONTAL);
        c.titleRow.setGravity(Gravity.CENTER_VERTICAL);
        c.titleRow.setBaselineAligned(true);
        c.titleRow.addView(time, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        c.titleRow.addView(c.settings, pillLp);
        c.titleRow.addView(c.clear, new LinearLayout.LayoutParams(pillLp));
        c.header.addView(c.titleRow, new FrameLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT));

        boolean ko = "ko".equals(c.locales.get(0).getLanguage());
        c.leftLabel = colLabel(ctx, ko ? "주요 · 일반" : "Priority & alerts");
        c.rightLabel = colLabel(ctx, ko ? "진행 중 · 기타" : "Ongoing & silent");
        c.colHeader = new LinearLayout(ctx);
        c.colHeader.setOrientation(LinearLayout.HORIZONTAL);
        c.colHeader.setClickable(false);
        c.colHeader.setFocusable(false);
        c.colHeader.addView(c.leftLabel, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT));
        c.colHeader.addView(c.rightLabel, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT));
        c.colHeader.setVisibility(View.GONE);
        c.header.addView(c.colHeader, new FrameLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT));

        syncColors(c, ctx, stockClockRef.get(), stockDateRef.get());
    }

    private static TextView text(Context ctx, int weight, float sizeDp) {
        TextView tv = new TextView(ctx);
        tv.setTypeface(Typeface.create(Typeface.create("sec", Typeface.NORMAL), weight, false));
        tv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, sizeDp);
        tv.setSingleLine(true);
        return tv;
    }

    private static TextView colLabel(Context ctx, String text) {
        TextView tv = text(ctx, 500, COL_LABEL_SP);
        tv.setText(text);
        tv.setIncludeFontPadding(false);
        tv.setPadding(Util.dp(ctx, 12), 0, 0, 0);
        tv.setClickable(false);
        tv.setFocusable(false);
        return tv;
    }

    private static TextView pill(Context ctx, String text) {
        TextView b = text(ctx, 500, PILL_SP);
        b.setText(text);
        b.setGravity(Gravity.CENTER);
        b.setPadding(Util.dp(ctx, 18), Util.dp(ctx, 9), Util.dp(ctx, 18), Util.dp(ctx, 9));
        b.setClickable(true);
        b.setFocusable(true);
        return b;
    }

    private static String label(Context ctx, String name, String fallback) {
        try {
            int id = Util.resId(ctx, name, "string");
            if (id != 0) return ctx.getString(id);
        } catch (Throwable ignored) {
        }
        return fallback;
    }

    private static void detach(View v) {
        if (v != null && v.getParent() instanceof ViewGroup) ((ViewGroup) v.getParent()).removeView(v);
    }

    // --- alpha ---------------------------------------------------------------

    /**
     * Called with the stock QS card's alpha (tracks the panel expansion): the live blur alpha
     * for our blur, and the larger of blur / fallback background for the header.
     */
    static void setAlpha(float blurAlpha, float headerA) {
        headerAlpha = headerA;
        boolean dual = DualShade.isDual();
        Card c = card;
        if (c != null) {
            c.blur.setAlpha(dual ? blurAlpha : 0f);
            c.header.setAlpha(dual ? headerA : 0f);
            setVisibility(c.header, dual && headerA > 0f ? View.VISIBLE : View.GONE);
        }
        syncSafe();
    }

    // --- per-frame sync ---------------------------------------------------------

    private static void syncSafe() {
        try {
            sync();
        } catch (Throwable t) {
            long now = SystemClock.uptimeMillis();
            if (now - lastSyncErrLogAt > 5000) {
                lastSyncErrLogAt = now;
                Util.log("noti card sync error: " + t);
            }
        }
    }

    /** Keeps card, shadows, header, footer and the QS header clock in step with the panel. */
    private static void sync() {
        boolean dual = DualShade.isDual();
        Card c = card;

        // The clock and date move from the QS header to ours.
        TextView stockClock = stockHeaderText(true), stockDate = stockHeaderText(false);
        float stockAlpha = dual ? 0f : 1f;
        if (stockClock != null && stockClock.getAlpha() != stockAlpha) stockClock.setAlpha(stockAlpha);
        if (stockDate != null && stockDate.getAlpha() != stockAlpha) stockDate.setAlpha(stockAlpha);
        Object pop = popOverRef.get();
        if (c == null) return;
        Configuration cfg = c.nssl.getResources().getConfiguration();
        if (cfg.densityDpi != c.densityDpi || !cfg.getLocales().equals(c.locales)) rebuildHeader(c);
        mirrorText(c.clock, stockClock);
        mirrorText(c.date, stockDate);
        if (pop == null) return;

        hideFooter(c, dual);
        if (!dual) {
            fadeOut(c.blur);
            fadeOut(c.largeShadow);
            fadeOut(c.smallShadow);
            fadeOut(c.background);
            if (c.header.getVisibility() != View.GONE) {
                c.header.setAlpha(0f);
                c.header.setVisibility(View.GONE);
            }
            return;
        }
        ViewGroup nssl = c.nssl;
        Context ctx = nssl.getContext();
        syncColors(c, ctx, stockClock, stockDate);
        ViewGroup parent = (ViewGroup) nssl.getParent();
        if (parent == null) return;
        DualShade.ensurePinned(nssl, pop);

        // Card frame: around the notification rows, from the stock card's top to the last row.
        int top = POP_BLUR_TOP_MARGIN.getInt(pop, 0);
        int side = sidePadding(nssl);
        int pad = Util.dp(ctx, CARD_PAD_DP);
        int width = nssl.getWidth() - 2 * side + 2 * pad;
        if (width <= 0) return;
        float left = nssl.getLeft() + nssl.getTranslationX() + side - pad;
        float tx = left + width / 2f - parent.getWidth() / 2f;
        int minBottom = top + Util.dp(ctx, HEADER_DP + MIN_LIST_DP);
        int maxBottom = parent.getHeight() - Util.dp(ctx, SCREEN_BOTTOM_GAP_DP);
        int bottom = Math.max(minBottom, Math.min(maxBottom, contentBottom(nssl) + Util.dp(ctx, PAD_BOTTOM_DP)));
        int height = Math.max(0, bottom - top);
        setFrame(c.panel, width, height, top);
        if (c.panel.getTranslationX() != tx) c.panel.setTranslationX(tx);

        // Blur block flags, reduce-transparency fallback background and drop shadows follow
        // the stock card; the large shadow gets a mirrored horizontal offset for the left side.
        mirrorBlurState(c.blur, POP_BLUR.get(pop));
        mirrorBackground(c, POP_BACKGROUND.get(pop));
        int span = parent.getWidth() - width;
        float largeDx = span == 0 ? 0f : (tx * -4.0f) / span;
        mirrorShadow(c.largeShadow, POP_LARGE_SHADOW.get(pop), POP_LARGE_DIST.getInt(pop, 0),
                width, height, top, tx, LARGE_SHADOW, largeDx, LARGE_SHADOW_COLOR.color(ctx, SHADOW_COLOR_FALLBACK));
        mirrorShadow(c.smallShadow, POP_SMALL_SHADOW.get(pop), POP_SMALL_DIST.getInt(pop, 0),
                width, height, top, tx, SMALL_SHADOW, 0f, SMALL_SHADOW_COLOR.color(ctx, SHADOW_COLOR_FALLBACK));

        int rowW = width - 2 * pad;
        if (rowW <= 0) return;
        int rowLeft = Math.round(left) + pad;
        setBox(c.titleRow, rowW, rowLeft, top + Util.dp(ctx, PAD_TOP_DP));
        syncColHeader(c, rowW, rowLeft, top + Util.dp(ctx, COL_HEADER_TOP_DP));
        View shelf = shelf(c);
        mirrorButton(c.settings, NOTI_SETTING.findIn(shelf));
        mirrorButton(c.clear, CLEAR_ALL.findIn(shelf));
        RowBackgroundFix.check(nssl);
    }

    private static TextView stockHeaderText(boolean clock) {
        TextView tv = (clock ? stockClockRef : stockDateRef).get();
        if (tv != null) return tv;
        View qsFrame = DualShade.qsFrame();
        View found = qsFrame == null ? null
                : qsFrame.findViewWithTag(clock ? "compose_header_clock" : "compose_header_date");
        if (!(found instanceof TextView)) return null;
        tv = (TextView) found;
        if (clock) stockClockRef = new WeakReference<>(tv);
        else stockDateRef = new WeakReference<>(tv);
        return tv;
    }

    private static void mirrorText(TextView mine, TextView stock) {
        if (stock != null && !mine.getText().toString().equals(stock.getText().toString())) {
            mine.setText(stock.getText());
        }
    }

    /**
     * Mirrors the stock QS header foreground colors so day, night, and Theme Park
     * themes stay consistent between the left notification header and right QS header.
     */
    private static void syncColors(Card c, Context ctx, TextView stockClock, TextView stockDate) {
        int fallback = HEADER_TINT.color(ctx, Color.WHITE);
        int fg = stockClock != null ? stockClock.getCurrentTextColor() : fallback;
        if (Color.alpha(fg) == 0) fg = fallback;
        int dateFg = stockDate != null ? stockDate.getCurrentTextColor() : withAlpha(fg, 0.8f);
        if (Color.alpha(dateFg) == 0) dateFg = withAlpha(fg, 0.8f);
        if (fg == c.clockColor && dateFg == c.dateColor) return;
        c.clockColor = fg;
        c.dateColor = dateFg;

        c.clock.setTextColor(fg);
        c.date.setTextColor(dateFg);
        c.leftLabel.setTextColor(withAlpha(fg, 0.72f));
        c.rightLabel.setTextColor(withAlpha(fg, 0.72f));
        int pillBg = Color.luminance(fg) > 0.5f ? 0x24FFFFFF : 0x14000000;
        for (TextView b : new TextView[]{c.settings, c.clear}) {
            b.setTextColor(fg);
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(Util.dp(ctx, 100));
            bg.setColor(pillBg);
            b.setBackground(bg);
        }
    }

    private static int withAlpha(int color, float factor) {
        int a = Math.max(0, Math.min(255, Math.round(Color.alpha(color) * factor)));
        return (color & 0x00FFFFFF) | (a << 24);
    }

    private static void syncColHeader(Card c, int rowW, int rowLeft, int top) {
        boolean show = Prefs.twoColHeaders() && TwoColumn.isTwoColActive() && TwoColumn.colW > 0 && headerAlpha > 0f;
        setVisibility(c.colHeader, show ? View.VISIBLE : View.GONE);
        if (!show) return;
        setBox(c.colHeader, rowW, rowLeft, top);
        setColWidth(c.leftLabel, TwoColumn.colW, TwoColumn.gap);
        setColWidth(c.rightLabel, TwoColumn.colW, 0);
    }

    private static void setColWidth(TextView label, int width, int rightMargin) {
        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) label.getLayoutParams();
        if (lp.width != width || lp.rightMargin != rightMargin) {
            lp.width = width;
            lp.rightMargin = rightMargin;
            label.setLayoutParams(lp);
        }
    }

    /** Bottom of the last visible notification row, in the NSSL parent's coordinates. */
    private static int contentBottom(ViewGroup nssl) {
        float two = TwoColumn.maxBottom;
        if (TwoColumn.placed && Float.isFinite(two)) {
            return Math.round(nssl.getTop() + nssl.getTranslationY() + two);
        }
        float max = 0, lowestTop = -1;
        for (int i = 0; i < nssl.getChildCount(); i++) {
            View child = nssl.getChildAt(i);
            if (child.getVisibility() != View.VISIBLE || child.getAlpha() == 0f) continue;
            String n = child.getClass().getName();
            if (n.endsWith("NotificationShelf") || n.endsWith("FooterView")) continue;
            int h = ROW_ACTUAL_HEIGHT.getInt(child, child.getHeight())
                    - Math.max(0, ROW_CLIP_BOTTOM.getInt(child, 0));
            if (h <= 0) continue;
            // Rows overlap the one above (a group's height runs under the next row), so the
            // visible end is the bottom of the lowest-placed row, not the largest bottom.
            float y = child.getTranslationY();
            if (y >= lowestTop) {
                lowestTop = y;
                max = y + h;
            }
        }
        return Math.round(nssl.getTop() + nssl.getTranslationY() + max);
    }

    // --- mirroring the stock card ------------------------------------------------

    private static void mirrorBlurState(View mine, Object stock) {
        if (stock == null) return;
        copyBool(BLUR_BLOCKED, stock, mine, false);
        copyBool(BLUR_DLS, stock, mine, false);
    }

    /**
     * SecPanelBackground.setAlpha(f) computes super.setAlpha(mIsDlsMode ? 0 : mMaxAlpha * f).
     * Mirrors mMaxAlpha and mIsDlsMode and feeds mCurrentAlpha (not stock.getAlpha()) so the
     * alpha is never multiplied by mMaxAlpha twice (e.g. 0.3 * 0.3 = 0.09 on no-blur tablets).
     */
    private static void mirrorBackground(Card c, Object stockObj) {
        View mine = c.background;
        if (mine == null || !(stockObj instanceof View)) return;
        View stock = (View) stockObj;
        boolean visible = stock.getVisibility() == View.VISIBLE;
        setVisibility(mine, stock.getVisibility());
        float viewAlpha = visible ? stock.getAlpha() : 0f;
        float fraction = visible ? BG_CURRENT_ALPHA.getFloat(stock, viewAlpha) : 0f;
        boolean dirty = false;
        float max = BG_MAX_ALPHA.getFloat(stock, 0.3f);
        if (BG_MAX_ALPHA.getFloat(mine, -1f) != max) dirty = BG_MAX_ALPHA.setFloat(mine, max);
        dirty |= copyBool(BG_DLS, stock, mine, false);
        if (dirty || mine.getAlpha() != viewAlpha || BG_CURRENT_ALPHA.getFloat(mine, -1f) != fraction) {
            mine.setAlpha(fraction);
        }
        // Stock sets a new drawable whenever the color changes: with the theme, or with the
        // wallpaper on tablets without live blur.
        Drawable bg = stock.getBackground();
        if (visible && viewAlpha > 0f && bg != c.stockBackground && bg != null && bg.getConstantState() != null) {
            c.stockBackground = bg;
            mine.setBackground(bg.getConstantState().newDrawable(mine.getResources()));
        }
    }

    /** Mirrors PanelPopOverManager.setShadowArea for our card; alpha follows the stock shadow. */
    private static void mirrorShadow(View mine, Object stock, int dist, int width, int height,
                                     int top, float tx, float[] layer, float dx, int color) {
        if (mine == null) return;
        setFrame(mine, width + 2 * dist, height + 2 * dist, top - dist);
        if (mine.getTranslationX() != tx) mine.setTranslationX(tx);
        if (mine.getBackground() != null) mine.setBackground(null);
        if (mine.willNotDraw()) mine.setWillNotDraw(false);

        boolean dirty = false;
        try {
            if (SHADOW_INSET.getFloat(mine, -1f) != dist) dirty = SHADOW_INSET.setFloat(mine, dist);
            if (SHADOW_DX.getFloat(mine, Float.NaN) != dx || SHADOW_COLOR.getInt(mine, 0) != color) {
                XposedHelpers.callMethod(mine, "setShadowLayer", layer[0], dx, layer[1], color);
                dirty = true;
            }
            if (stock != null) {
                dirty |= copyBool(SHADOW_EXPANDED, stock, mine, true);
                dirty |= copyBool(SHADOW_ENABLED, stock, mine, true);
                dirty |= copyBool(SHADOW_DLS, stock, mine, false);
            }
        } catch (Throwable ignored) {
        }
        float a = stock instanceof View && ((View) stock).getVisibility() == View.VISIBLE
                ? ((View) stock).getAlpha() : 0f;
        // SecQSBlurShadowView pushes (radius * alpha, dx, dy, color) to Paint inside setAlpha(),
        // so re-invoke setAlpha() whenever layer properties or flags changed as well.
        if (dirty || mine.getAlpha() != a) mine.setAlpha(a);
    }

    /** Copies a boolean field; true when the target changed. */
    private static boolean copyBool(FieldRef field, Object from, Object to, boolean def) {
        boolean v = field.getBool(from, def);
        return field.getBool(to, !v) != v && field.setBool(to, v);
    }

    // --- stock footer (shelf) buttons --------------------------------------------

    /** The shelf holds the stock "notification settings" / "clear all" row on One UI. */
    private static View shelf(Card c) {
        Object shelf = NSSL_SHELF.get(c.nssl);
        return shelf instanceof View ? (View) shelf : null;
    }

    private static void clickFooter(ResRef button) {
        try {
            Card c = card;
            View b = c == null ? null : button.findIn(shelf(c));
            if (b != null) b.performClick();
        } catch (Throwable t) {
            Util.log("footer click error: " + t);
        }
    }

    private static void hideFooter(Card c, boolean dual) {
        View area = SHELF_TEXT_AREA.findIn(shelf(c));
        if (area == null) return;
        if (dual) {
            if (area.getVisibility() == View.VISIBLE) area.setVisibility(View.INVISIBLE);
            footerHidden = true;
        } else if (footerHidden) {
            // GONE is stock's own choice: the lock screen shows icons in this place.
            if (area.getVisibility() == View.INVISIBLE) area.setVisibility(View.VISIBLE);
            footerHidden = false;
        }
    }

    private static void mirrorButton(TextView mine, View stock) {
        boolean shown = stock != null && stock.getVisibility() == View.VISIBLE
                && (!(stock.getParent() instanceof View) || ((View) stock.getParent()).getVisibility() == View.VISIBLE);
        if (stock instanceof TextView) {
            CharSequence t = ((TextView) stock).getText();
            if (t != null && t.length() > 0 && !t.toString().equals(mine.getText().toString())) mine.setText(t);
        }
        setVisibility(mine, shown ? View.VISIBLE : View.GONE);
    }

    // --- view helpers (write only on change: this runs every frame) -----------------

    private static void setVisibility(View v, int visibility) {
        if (v.getVisibility() != visibility) v.setVisibility(visibility);
    }

    private static void fadeOut(View v) {
        if (v != null && v.getAlpha() != 0f) v.setAlpha(0f);
    }

    private static void setFrame(View v, int width, int height, int top) {
        ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) v.getLayoutParams();
        if (lp.width != width || lp.height != height || lp.topMargin != top) {
            lp.width = width;
            lp.height = height;
            lp.topMargin = top;
            v.setLayoutParams(lp);
        }
    }

    private static void setBox(View v, int width, int left, int top) {
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) v.getLayoutParams();
        if (lp.width != width || lp.leftMargin != left || lp.topMargin != top) {
            lp.width = width;
            lp.leftMargin = left;
            lp.topMargin = top;
            v.setLayoutParams(lp);
        }
    }

    private NotiCard() {}
}
