package io.github.hyeokyoo.tabqp;

import android.content.Context;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;

import java.util.ArrayList;
import java.util.List;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * Landscape dual shade: notifications in two columns, grouped by stock One UI / AOSP categories:
 *  - Left  (col 0): live activities -> highlights -> conversations -> alerting/normal
 *  - Right (col 1): regular ongoing -> insignificant / silent / bundles
 * When either column is empty, falls back to full-width one column. Portrait stays one column.
 *
 * The stock stack algorithm is inlined into NSSL's pre-draw listener, so:
 *  A/B  rows are measured at column width (side padding is enlarged only inside NSSL.onMeasure),
 *  C    positions are rewritten right before NotificationShelf.updateState (after the stock
 *       clipping loop, before alpha/apply),
 *  D    the content height (scroll range) is the taller column,
 *  E    hit-testing also checks x,
 *  F    group children always keep translationX = 0 relative to their summary row (fixes
 *       auto-grouped / heads-up rows keeping a stale column offset and overlapping the center),
 *  G    the column offset is taken off a row before stock can mistake it for a swipe (#7).
 * On by default; `adb shell setprop debug.tabqp.twocol 0` turns it off. Repeated errors trip
 * it off until SystemUI restarts.
 */
final class TwoColumn {
    private static final String NOTIFICATION = Stock.SYSTEMUI + ".statusbar.notification.";
    private static final String DECOR = NOTIFICATION + "row.StackScrollerDecorView";
    private static final String VIEW_STATE = NOTIFICATION + "stack.ViewState";
    private static final String SIZE_CALCULATOR = NOTIFICATION + "stack.NotificationStackSizeCalculator";
    private static final String SHELF_CLASS = Stock.SYSTEMUI + ".statusbar.NotificationShelf";

    private static final int LIVE = 0, HIGHLIGHT = 1, CONV = 2, ALERT = 3; // col 0 (left)
    private static final int ONGOING = 4, SILENT = 5;                       // col 1 (right)
    private static final int CAT_COUNT = 6;
    private static final int LEFT_CAT_LIMIT = 4;
    private static final float MIN_COL_WIDTH_DP = 220f;
    private static final int MAX_CONSECUTIVE_ERRORS = 5;

    // NotificationStackScrollLayout
    private static final FieldRef SUPPRESS_MEASURE = new FieldRef("mSuppressChildrenMeasureAndLayout");
    private static final FieldRef SIDE_PAD = new FieldRef("mSidePaddings");
    private static final FieldRef SHELF = new FieldRef("mShelf");
    private static final FieldRef DISMISS_WITH_ROW_X = new FieldRef("mDismissUsingRowTranslationX");
    private static final FieldRef IS_EXPANDED = new FieldRef("mIsExpanded");
    private static final FieldRef ALGORITHM = new FieldRef("mStackScrollAlgorithm");
    private static final FieldRef AMBIENT = new FieldRef("mAmbientState");
    private static final FieldRef MIN_INTERACTION_HEIGHT = new FieldRef("mMinInteractionHeight");
    private static final FieldRef TOP_HEADS_UP = new FieldRef("mTopHeadsUpRow");
    // StackScrollAlgorithm / its state / AmbientState
    private static final FieldRef PAD_BETWEEN = new FieldRef("mPaddingBetweenElements");
    private static final FieldRef VISIBLE_CHILDREN = new FieldRef("visibleChildren");
    private static final FieldRef STACK_Y = new FieldRef("mStackY");
    // ExpandableView / ExpandableNotificationRow / NotificationChildrenContainer
    private static final FieldRef ROW_STATE = new FieldRef("mViewState");
    private static final FieldRef ACTUAL_HEIGHT = new FieldRef("mActualHeight");
    private static final FieldRef CLIP_TOP = new FieldRef("mClipTopAmount");
    private static final FieldRef CLIP_BOTTOM = new FieldRef("mClipBottomAmount");
    private static final FieldRef ENTRY_ADAPTER = new FieldRef("mEntryAdapter");
    private static final FieldRef IS_SUMMARY = new FieldRef("mIsSummaryWithChildren");
    private static final FieldRef CHILDREN_CONTAINER = new FieldRef("mChildrenContainer");
    private static final FieldRef ATTACHED_CHILDREN = new FieldRef("mAttachedChildren");
    private static final FieldRef IS_HEADS_UP = new FieldRef("mIsHeadsUp");
    private static final FieldRef NOTIFICATION_PARENT = new FieldRef("mNotificationParent");
    private static final FieldRef HEADS_UP_DISAPPEARING = new FieldRef("mHeadsupDisappearRunning");
    // ViewState / ExpandableViewState
    private static final FieldRef STATE_X = new FieldRef("mXTranslation");
    private static final FieldRef STATE_Y = new FieldRef("mYTranslation");
    private static final FieldRef STATE_HIDDEN = new FieldRef("hidden");
    private static final FieldRef STATE_IN_SHELF = new FieldRef("inShelf");
    private static final FieldRef STATE_CLIP_TOP = new FieldRef("clipTopAmount");
    private static final FieldRef STATE_CLIP_BOTTOM = new FieldRef("clipBottomAmount");

    private static final ThreadLocal<int[]> MEASURING = new ThreadLocal<>(); // {size, called (-1: too narrow), realPad}
    private static volatile boolean tripped, measuredTwoCol, xDirty, relayoutPosted;
    /** The last measure found no room for two columns, so asking for another one is pointless. */
    private static volatile boolean tooNarrow;
    /** True while rows are placed in two columns; then colW / gap / maxBottom are valid. */
    static volatile boolean placed;
    static volatile int colW, gap;
    static volatile float maxBottom = Float.NaN; // NSSL coords, bottom of the taller column
    private static int consecutiveErrors, quickReopens;
    private static long propCheckedAt;
    private static boolean propOn;
    private static Class<?> rowClass, decorClass, viewStateClass;
    private static int tagAnimTransX;

    static void install(ClassLoader cl) {
        rowClass = XposedHelpers.findClass(Stock.ROW, cl);
        decorClass = XposedHelpers.findClass(DECOR, cl);
        viewStateClass = XposedHelpers.findClass(VIEW_STATE, cl);
        try {
            tagAnimTransX = XposedHelpers.getStaticIntField(viewStateClass, "TAG_ANIMATOR_TRANSLATION_X");
        } catch (Throwable ignored) {
            tagAnimTransX = 0;
        }
        Class<?> nssl = XposedHelpers.findClass(Stock.NSSL, cl);

        // A. Mark the measure pass; restore side padding; keep the shelf full width.
        XposedHelpers.findAndHookMethod(nssl, "onMeasure", int.class, int.class, new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                try {
                    if (want((View) param.thisObject)) {
                        MEASURING.set(new int[]{View.MeasureSpec.getSize((Integer) param.args[0]), 0, 0});
                    }
                } catch (Throwable t) {
                    recordError(t);
                }
            }

            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                int[] m = MEASURING.get();
                MEASURING.remove();
                relayoutPosted = false;
                try {
                    ViewGroup v = (ViewGroup) param.thisObject;
                    if (m == null || m[1] < 0) {
                        if (SUPPRESS_MEASURE.getBool(v, false)) return;
                        tooNarrow = m != null;
                        if (measuredTwoCol) xDirty = true;
                        measuredTwoCol = false;
                        return;
                    }
                    if (m[1] == 0) return; // early return in stock onMeasure: keep previous state
                    SIDE_PAD.setInt(v, m[2]);
                    measuredTwoCol = true;
                    tooNarrow = false;
                    Object shelf = SHELF.get(v);
                    if (shelf != null) {
                        int w = View.MeasureSpec.makeMeasureSpec(m[0] - 2 * m[2], View.MeasureSpec.EXACTLY);
                        int h = View.MeasureSpec.makeMeasureSpec(View.MeasureSpec.getSize((Integer) param.args[1]),
                                View.MeasureSpec.UNSPECIFIED);
                        XposedHelpers.callMethod(v, "measureChild", shelf, w, h);
                    }
                } catch (Throwable t) {
                    recordError(t);
                }
            }
        });

        // B. Inside NSSL.onMeasure only: side padding that leaves one column width.
        XposedHelpers.findAndHookMethod(Stock.PICKER_LARGE, cl, "getNotificationSidePadding", Context.class,
                new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        int[] m = MEASURING.get();
                        if (m == null) return;
                        int pad = (Integer) param.getResult();
                        int column = (m[0] - 3 * pad) / 2; // the gap between columns equals the side padding
                        if (column < Util.dp((Context) param.args[0], MIN_COL_WIDTH_DP)) {
                            m[1] = -1;
                            return;
                        }
                        m[1] = 1;
                        m[2] = pad;
                        gap = pad;
                        colW = column;
                        param.setResult((m[0] - column) / 2);
                    }
                });

        // C. Re-place rows after the stock clipping loop.
        XposedBridge.hookAllMethods(XposedHelpers.findClass(SHELF_CLASS, cl), "updateState", new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                if (param.args.length != 2) return;
                try {
                    place((View) param.thisObject, param.args[0]);
                } catch (Throwable t) {
                    recordError(t);
                }
            }
        });

        // D. Content height = taller column.
        XposedBridge.hookAllMethods(XposedHelpers.findClass(SIZE_CALCULATOR, cl), "computeHeight", new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                if (!measuredTwoCol || tripped || param.args.length < 2) return;
                if (!(param.args[1] instanceof Integer) || (Integer) param.args[1] != -1) return;
                try {
                    ViewGroup v = (ViewGroup) param.args[0];
                    float pad = PAD_BETWEEN.getFloat(ALGORITHM.get(v), 0f);
                    float sequential = 0;
                    float[] col = new float[2];
                    for (int i = 0; i < v.getChildCount(); i++) {
                        View c = v.getChildAt(i);
                        if (!rowClass.isInstance(c) || c.getVisibility() == View.GONE) continue;
                        float h = (Integer) XposedHelpers.callMethod(c, "getIntrinsicHeight") + pad;
                        sequential += h;
                        col[column(c)] += h;
                    }
                    float extra = sequential - Math.max(col[0], col[1]);
                    float r = (Float) param.getResult() - extra;
                    if (extra > 0 && Float.isFinite(r) && r >= 0) param.setResult(r);
                } catch (Throwable t) {
                    recordError(t);
                }
            }
        });

        // E. Hit-testing with x.
        XposedHelpers.findAndHookMethod(nssl, "getChildAtPosition", float.class, float.class, boolean.class, boolean.class,
                new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (!isTwoColActive()) return;
                        try {
                            param.setResult(childAt((ViewGroup) param.thisObject, (Float) param.args[0],
                                    (Float) param.args[1], (Boolean) param.args[2], (Boolean) param.args[3]));
                        } catch (Throwable t) {
                            recordError(t);
                        }
                    }
                });

        // F. Reset stale column translationX when a top-level row moves into a group container.
        //    ExpandableView.resetViewState copies getTranslationX() into mViewState.mXTranslation
        //    for attached children too, so a row auto-grouped from left/right column would keep
        //    +/-half relative to its summary row forever (overlapping the center or clipping off-side).
        XposedHelpers.findAndHookMethod(rowClass, "addChildNotification", rowClass, int.class, new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                if (param.args[0] instanceof View) clearRowX((View) param.args[0]);
            }
        });

        // G. Whenever the panel opens or closes, stock switches between moving the whole row and
        //    moving only its content, and carries a swipe in progress from one to the other. Our
        //    offset used to survive closing for a few frames; when the panel was pulled again
        //    within them, stock took it for a swipe and shifted the content by it, and place()
        //    moved the row by the same amount once more. place() sets the offset again by itself.
        //    Stock also calls this for every row it adds: one that was out of the stack while the
        //    columns were cleared comes back with its old offset. While the columns are shown the
        //    offset stays, or a row that only changes its order would slide in from the center.
        XposedHelpers.findAndHookMethod(rowClass, "setDismissUsingRowTranslationX", boolean.class, boolean.class,
                new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        boolean rowMode = (Boolean) param.args[0], added = (Boolean) param.args[1];
                        if (added ? isTwoColActive() : !xDirty) return;
                        clearRowX((View) param.thisObject);
                        if (!added && !rowMode && quickReopens++ == 0) {
                            Util.log("panel reopened before the columns were reset");
                        }
                    }
                });
        Util.log("two column hooks installed");
    }

    // --- state ---------------------------------------------------------------

    /** Rows still in columns when the panel was pulled again (the #7 case), for {@link Diag}. */
    static int quickReopens() {
        return quickReopens;
    }

    static boolean isMeasuredTwoCol() {
        return measuredTwoCol && !tripped;
    }

    static boolean isTwoColActive() {
        return measuredTwoCol && placed && !tripped;
    }

    private static boolean want(View nssl) {
        if (tripped || !Prefs.twoColNoti() || !prop()) return false;
        if (!Util.isLandscape(nssl.getContext())) return false;
        if (!DualShade.panelOpen() || !DualShade.isDual()) return false;
        return nssl instanceof ViewGroup && hasBothColumns((ViewGroup) nssl);
    }

    private static boolean hasBothColumns(ViewGroup nssl) {
        boolean left = false, right = false;
        for (int i = 0; i < nssl.getChildCount(); i++) {
            View c = nssl.getChildAt(i);
            if (!rowClass.isInstance(c) || c.getVisibility() == View.GONE) continue;
            if (column(c) == 0) left = true;
            else right = true;
            if (left && right) return true;
        }
        return false;
    }

    private static boolean prop() {
        long now = SystemClock.uptimeMillis();
        if (now - propCheckedAt > 1000) {
            propCheckedAt = now;
            propOn = !"0".equals(Util.sysProp("debug.tabqp.twocol"));
        }
        return propOn;
    }

    private static void recordError(Throwable t) {
        consecutiveErrors++;
        if (consecutiveErrors == 1 || consecutiveErrors >= MAX_CONSECUTIVE_ERRORS) {
            Util.log("two column error (" + consecutiveErrors + "/" + MAX_CONSECUTIVE_ERRORS + "): " + t);
        }
        if (consecutiveErrors >= MAX_CONSECUTIVE_ERRORS) tripped = true;
    }

    // --- placement -----------------------------------------------------------

    @SuppressWarnings("unchecked")
    private static void place(View shelf, Object algoState) {
        if (!(shelf.getParent() instanceof ViewGroup)) return;
        ViewGroup nssl = (ViewGroup) shelf.getParent();
        if (!relayoutPosted && (want(nssl) && !tooNarrow) != measuredTwoCol) {
            relayoutPosted = true;
            nssl.post(nssl::requestLayout);
        }
        if (!measuredTwoCol) {
            placed = false;
            maxBottom = Float.NaN;
            consecutiveErrors = 0;
            if (xDirty) {
                xDirty = false;
                clearAllX(nssl);
            }
            return;
        }
        List<Object> visible = (List<Object>) VISIBLE_CHILDREN.get(algoState);
        if (visible == null || DISMISS_WITH_ROW_X.getBool(nssl, false) || !IS_EXPANDED.getBool(nssl, false)) {
            placed = false;
            return;
        }

        List<View>[] cats = new List[CAT_COUNT];
        for (int i = 0; i < CAT_COUNT; i++) cats[i] = new ArrayList<>();
        float topNormal = Float.MAX_VALUE;
        float topAny = Float.MAX_VALUE;
        for (Object o : visible) {
            View v = (View) o;
            Object s = ROW_STATE.get(v);
            if (s == null) continue;
            if (!rowClass.isInstance(v)) {
                STATE_HIDDEN.setBool(s, true); // section headers / footer are hidden in two columns
                continue;
            }
            resetGroupChildrenX(v);
            float vy = STATE_Y.getFloat(s, Float.NaN);
            if (Float.isFinite(vy)) {
                topAny = Math.min(topAny, vy);
                if (!isPinned(v) && !HEADS_UP_DISAPPEARING.getBool(v, false)) topNormal = Math.min(topNormal, vy);
            }
            cats[category(v)].add(v);
        }
        float top = topNormal != Float.MAX_VALUE ? topNormal : topAny;
        if (top == Float.MAX_VALUE || !Float.isFinite(top)) {
            placed = false;
            return;
        }

        float padY = PAD_BETWEEN.getFloat(ALGORITHM.get(nssl), 0f);
        float clipLine = STACK_Y.getFloat(AMBIENT.get(nssl), Float.NaN);
        float half = (colW + gap) / 2f;
        float[] cur = {top, top};
        for (int cat = 0; cat < CAT_COUNT; cat++) {
            int c = cat < LEFT_CAT_LIMIT ? 0 : 1;
            float x = c == 0 ? -half : half;
            for (View v : cats[cat]) {
                Object s = ROW_STATE.get(v);
                if (s == null) continue;
                float y = cur[c];
                if (!Float.isFinite(y)) continue;
                XposedHelpers.callMethod(s, "setXTranslation", x);
                XposedHelpers.callMethod(s, "setYTranslation", "TabQP.twocol", y);
                int h = (Integer) XposedHelpers.callMethod(v, "getIntrinsicHeight");
                int clip = Float.isFinite(clipLine) && y < clipLine ? (int) Math.ceil(clipLine - y) : 0;
                STATE_HIDDEN.setBool(s, clip >= h);
                STATE_IN_SHELF.setBool(s, false);
                STATE_CLIP_TOP.setInt(s, Math.min(clip, h));
                STATE_CLIP_BOTTOM.setInt(s, 0);
                cur[c] += h + padY;
            }
        }
        maxBottom = Math.max(cur[0], cur[1]) - padY;
        xDirty = true;
        placed = true;
        consecutiveErrors = 0;
    }

    static void resetForNonDual(ViewGroup nssl) {
        if (nssl == null) return;
        placed = false;
        measuredTwoCol = false;
        maxBottom = Float.NaN;
        xDirty = false;
        clearAllX(nssl);
        nssl.requestLayout();
    }

    private static void clearAllX(ViewGroup nssl) {
        for (int i = 0; i < nssl.getChildCount(); i++) {
            View child = nssl.getChildAt(i);
            clearRowX(child);
            resetGroupChildrenX(child);
        }
    }

    private static void clearRowX(View v) {
        if (v == null) return;
        if (tagAnimTransX != 0 && viewStateClass != null) {
            try {
                XposedHelpers.callStaticMethod(viewStateClass, "abortAnimation", v, tagAnimTransX);
            } catch (Throwable ignored) {
            }
        }
        if (v.getTranslationX() != 0f) v.setTranslationX(0f);
        try {
            Object s = ROW_STATE.get(v);
            if (s != null && STATE_X.getFloat(s, 0f) != 0f) XposedHelpers.callMethod(s, "setXTranslation", 0f);
        } catch (Throwable ignored) {
        }
    }

    @SuppressWarnings("unchecked")
    private static void resetGroupChildrenX(View row) {
        if (!rowClass.isInstance(row) || !IS_SUMMARY.getBool(row, false)) return;
        try {
            List<View> children = (List<View>) ATTACHED_CHILDREN.get(CHILDREN_CONTAINER.get(row));
            if (children == null) return;
            for (int i = 0; i < children.size(); i++) {
                View child = children.get(i);
                if (child == null) continue;
                if (child.getTranslationX() != 0f || STATE_X.getFloat(ROW_STATE.get(child), 0f) != 0f) {
                    clearRowX(child);
                }
                resetGroupChildrenX(child);
            }
        } catch (Throwable ignored) {
        }
    }

    // --- categories ----------------------------------------------------------

    private static int column(View row) {
        return category(row) < LEFT_CAT_LIMIT ? 0 : 1;
    }

    /**
     * Stock One UI / AOSP definitions:
     *  - Left:  LIVE (ongoing activity / live updates / colorized FGS), HIGHLIGHT (One UI AI
     *           highlights), CONV (non-silent people), ALERT (default / priority / heads-up).
     *  - Right: ONGOING (regular ongoing / progress), SILENT (insignificant / ambient / bundles /
     *           importance < default, including silent conversations as in AOSP).
     * A group follows its summary, as stock does.
     */
    private static int category(View row) {
        Object a = ENTRY_ADAPTER.get(row);
        if (a == null) return ALERT;
        int bucket = intCall(a, "getSectionBucket", -1);
        // 1. Live activities (Now Bar / Ongoing Activity / Promoted Ongoing / RON / Colorized FGS) -> Left top
        if (bucket == 1003 || bucket == 3 || boolCall(a, "isOngoingActivity")
                || boolCall(a, "isPromotedOngoing") || boolCall(a, "isRON")) {
            return LIVE;
        }
        // 2. Notification Highlights (One UI AI importance filter) -> Left below live activities
        if (bucket == 1004 || boolCall(a, "isHighlightsStyle")) return HIGHLIGHT;
        // 3. Regular ongoing (non-live) -> Right top
        if (boolCall(a, "isProgressStyle") || sbnOngoing(a)) return ONGOING;
        // 4. Silent / insignificant / ambient / bundles (importance < default) -> Right below ongoing
        if (bucket == 6 || (bucket >= 10 && bucket <= 13)
                || boolCall(a, "isInsignificant") || boolCall(a, "isAmbient")) {
            return SILENT;
        }
        int importance = intCall(a, "getImportance", 3);
        if (importance >= 0 && importance < 3) return SILENT;
        // 5. Non-silent conversations -> Left
        if (bucket == 7 || bucket == 4 || intCall(a, "getPeopleNotificationType", 0) != 0) return CONV;
        // 6. Normal alerting notifications (HeadsUp 2, Favorite 1002, SemPriority 1009, Alerting 5, etc.) -> Left
        return ALERT;
    }

    private static boolean sbnOngoing(Object adapter) {
        try {
            Object sbn = XposedHelpers.callMethod(adapter, "getSbn");
            return sbn != null && (Boolean) XposedHelpers.callMethod(sbn, "isOngoing");
        } catch (Throwable t) {
            return false;
        }
    }

    private static boolean isPinned(View row) {
        return boolCall(row, "isPinned");
    }

    private static boolean boolCall(Object o, String method) {
        try {
            Object r = XposedHelpers.callMethod(o, method);
            return r instanceof Boolean && (Boolean) r;
        } catch (Throwable t) {
            return false;
        }
    }

    private static int intCall(Object o, String method, int def) {
        try {
            Object r = XposedHelpers.callMethod(o, method);
            return r instanceof Integer ? (Integer) r : def;
        } catch (Throwable t) {
            return def;
        }
    }

    // --- hit-testing ---------------------------------------------------------

    /** Stock getChildAtPosition with an x test against the child's own (translated) bounds. */
    private static Object childAt(ViewGroup nssl, float x, float y, boolean requireMinHeight, boolean ignoreDecors) {
        int min = MIN_INTERACTION_HEIGHT.getInt(nssl, 0);
        boolean expanded = IS_EXPANDED.getBool(nssl, false);
        Object topHun = TOP_HEADS_UP.get(nssl);
        for (int i = 0; i < nssl.getChildCount(); i++) {
            View c = nssl.getChildAt(i);
            if (c.getVisibility() != View.VISIBLE) continue;
            if (ignoreDecors && decorClass.isInstance(c)) continue;
            float ty = c.getTranslationY();
            float top = Math.max(CLIP_TOP.getInt(c, 0), 0) + ty;
            float bottom = ACTUAL_HEIGHT.getInt(c, c.getHeight()) + ty - Math.max(CLIP_BOTTOM.getInt(c, 0), 0);
            float left = c.getX(), right = left + c.getWidth();
            if ((bottom - top >= min || !requireMinHeight) && y >= top && y <= bottom && x >= left && x <= right) {
                if (!rowClass.isInstance(c)) return c;
                Object parent = NOTIFICATION_PARENT.get(c);
                if (expanded || !IS_HEADS_UP.getBool(c, false) || !isPinned(c) || topHun == c
                        || (parent != null && parent == topHun)) {
                    return XposedHelpers.callMethod(c, "getViewAtPosition", y - ty);
                }
            }
        }
        return null;
    }

    private TwoColumn() {}
}
