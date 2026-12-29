package io.github.hyeokyoo.tabqp;

import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;

import java.util.ArrayList;
import java.util.List;
import java.util.WeakHashMap;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedHelpers;

/**
 * Every notification shown in the panel must paint a background (#5, #6).
 *
 * Stock decides that in many places (group state, lock screen dimming, window blur, theme
 * colors, the app's own layout color), and a row that falls between two of them stays
 * transparent until something else refreshes it. Instead of following each path, the result
 * is checked before every frame ({@link #check}): a row that would paint nothing is refreshed
 * the stock way, and filled with the panel's notification color if that is not enough.
 */
final class RowBackgroundFix {
    private static final String COLOR_PICKER = "noticolorpicker.NotificationColorPicker";
    private static final String DEPENDENCY = Stock.SYSTEMUI + ".Dependency";
    /** Below this alpha (of 255) a fill counts as missing; the faintest stock fill is 56. */
    private static final int MIN_ALPHA = 20;
    /** Stock notification_material_background_color, for themes that make it transparent. */
    private static final int FILL_LIGHT = 0x8cffffff, FILL_NIGHT = 0x4d000000;
    private static final int MAX_REPAIRS_PER_SECOND = 5;
    private static final int MAX_LOGS = 10;

    // ExpandableNotificationRow
    private static final FieldRef IS_SUMMARY = new FieldRef("mIsSummaryWithChildren");
    private static final FieldRef NO_BACKGROUND = new FieldRef("mShowNoBackground");
    private static final FieldRef BACKGROUND_VIEW = new FieldRef("mBackgroundNormal");
    private static final FieldRef CHILDREN_CONTAINER = new FieldRef("mChildrenContainer");
    private static final FieldRef ATTACHED_CHILDREN = new FieldRef("mAttachedChildren");
    private static final FieldRef DISMISSED = new FieldRef("mDismissed");
    private static final FieldRef LAUNCHING = new FieldRef("mExpandAnimationRunning");
    private static final FieldRef DIMMED = new FieldRef("mDimmed");
    private static final FieldRef[] CUSTOM = {
            new FieldRef("mIsCustomNotification"), new FieldRef("mIsCustomBigNotification"),
            new FieldRef("mIsCustomHeadsUpNotification"), new FieldRef("mIsCustomPublicNotification")};
    // NotificationBackgroundView
    private static final FieldRef FILL = new FieldRef("mBackground");
    private static final FieldRef TINT = new FieldRef("mTintColor");

    private static Class<?> rowClass, pickerClass, dependencyClass;
    private static final List<View> missing = new ArrayList<>(), missingParents = new ArrayList<>();
    private static boolean anyPainted;
    private static final WeakHashMap<View, long[]> recent = new WeakHashMap<>(); // {window start, repairs}
    private static int repairs;

    static void install(ClassLoader cl) {
        rowClass = XposedHelpers.findClass(Stock.ROW, cl);
        pickerClass = XposedHelpers.findClass(COLOR_PICKER, cl);
        dependencyClass = XposedHelpers.findClass(DEPENDENCY, cl);
        // A former group summary keeps "no background" after its last child goes away (#5). Also
        // needed where check() does not run: the lock screen and the stock panel.
        XposedHelpers.findAndHookMethod(rowClass, "onAttachedChildrenCountChanged", new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                Object row = param.thisObject;
                if (IS_SUMMARY.getBool(row, true) || !NO_BACKGROUND.getBool(row, false)) return;
                try {
                    XposedHelpers.callMethod(row, "updateBackgroundForGroupState");
                } catch (Throwable t) {
                    Util.log("row background error: " + t);
                }
            }
        });
        Util.log("row background fix installed");
    }

    /** Number of rows repaired since SystemUI started, for {@link Diag}. */
    static int count() {
        return repairs;
    }

    /** Called before every frame while the notification card is shown. */
    static void check(ViewGroup nssl) {
        if (rowClass == null) return;
        anyPainted = false;
        for (int i = 0; i < nssl.getChildCount(); i++) {
            View v = nssl.getChildAt(i);
            if (rowClass.isInstance(v)) collect(v, null);
        }
        if (missing.isEmpty()) return;
        try {
            // A theme may make all notifications transparent on purpose.
            if (!anyPainted && Color.alpha(panelColor()) < MIN_ALPHA) return;
            for (int i = 0; i < missing.size(); i++) repair(missing.get(i), missingParents.get(i));
        } catch (Throwable t) {
            Util.log("row background error: " + t);
        } finally {
            missing.clear();
            missingParents.clear();
        }
    }

    private static void collect(View row, View parent) {
        if (row.getVisibility() != View.VISIBLE || row.getHeight() == 0) return;
        View bg = (View) BACKGROUND_VIEW.get(row);
        if (bg == null) return;
        if (paints(bg)) {
            anyPainted = true;
        } else if (IS_SUMMARY.getBool(row, false)) {
            // The children paint instead of their summary.
            List<?> children = (List<?>) ATTACHED_CHILDREN.get(CHILDREN_CONTAINER.get(row));
            if (children == null) return;
            for (int i = 0; i < children.size(); i++) collect((View) children.get(i), row);
        } else if (!paintsOnItsOwn(row)) {
            missing.add(row);
            missingParents.add(parent);
        }
    }

    private static boolean paints(View bg) {
        if (bg.getVisibility() != View.VISIBLE) return false;
        return bg.getBackground() != null || fillAlpha(bg) >= MIN_ALPHA; // window blur or fill
    }

    /** Alpha the fill is drawn with: the tint replaces the color, the drawable alpha scales both. */
    private static int fillAlpha(View bg) {
        GradientDrawable fill = fill(bg);
        if (fill == null) return 255; // unknown on this firmware: leave it alone
        int tint = TINT.getInt(bg, 0);
        return Color.alpha(tint != 0 ? tint : fillColor(fill)) * fill.getAlpha() / 255;
    }

    private static GradientDrawable fill(View bg) {
        Object layers = FILL.get(bg);
        if (!(layers instanceof LayerDrawable) || ((LayerDrawable) layers).getNumberOfLayers() == 0) return null;
        Drawable d = ((LayerDrawable) layers).getDrawable(0);
        return d instanceof GradientDrawable ? (GradientDrawable) d : null;
    }

    private static int fillColor(GradientDrawable fill) {
        int[] colors = fill.getColors();
        if (colors != null && colors.length > 0) return colors[0];
        return fill.getColor() == null ? 0 : fill.getColor().getDefaultColor();
    }

    /** Rows that are transparent by design at the moment: going away, showing guts, or media. */
    private static boolean paintsOnItsOwn(View row) {
        if (DISMISSED.getBool(row, false) || LAUNCHING.getBool(row, false)) return true;
        try {
            return (Boolean) XposedHelpers.callMethod(row, "areGutsExposed")
                    || (Boolean) XposedHelpers.callStaticMethod(rowClass, "isMediaNotification", row);
        } catch (Throwable t) {
            return false;
        }
    }

    private static void repair(View row, View parent) {
        long now = SystemClock.uptimeMillis();
        long[] r = recent.computeIfAbsent(row, k -> new long[2]);
        if (now - r[0] > 1000) {
            r[0] = now;
            r[1] = 0;
        }
        if (r[1]++ >= MAX_REPAIRS_PER_SECOND) return; // something keeps undoing it: do not redraw forever

        View bg = (View) BACKGROUND_VIEW.get(row);
        String before = describe(row, bg, parent);
        String by = "group state";
        if (bg.getVisibility() != View.VISIBLE) {
            XposedHelpers.callMethod(parent != null ? parent : row, "updateBackgroundForGroupState");
        }
        if (!paints(bg) && TINT.getInt(bg, 0) != 0) {
            by = "tint";
            XposedHelpers.callMethod(bg, "setTint", 0);
        }
        if (!paints(bg)) {
            by = "refresh";
            XposedHelpers.callMethod(row, "updateBackgroundColors");
        }
        if (!paints(bg) && fill(bg) != null) {
            by = "fill";
            int color = panelColor();
            if (Color.alpha(color) < MIN_ALPHA) color = Util.isNight(row.getContext()) ? FILL_NIGHT : FILL_LIGHT;
            fill(bg).setColors(new int[]{color, color});
            XposedHelpers.callMethod(bg, "setTint", 0);
            XposedHelpers.callMethod(bg, "setDrawableAlpha", 255);
        }
        if (repairs++ < MAX_LOGS) {
            Util.log("row background " + (paints(bg) ? "repaired by " + by : "still missing") + ": " + before);
        }
    }

    /** The color stock paints standard notifications with, including the theme's. */
    private static int panelColor() {
        Object dependency = XposedHelpers.getStaticObjectField(dependencyClass, "sDependency");
        Object picker = XposedHelpers.callMethod(dependency, "getDependencyInner", pickerClass);
        int rgb = (Integer) XposedHelpers.callMethod(picker, "getNotificationBgColor");
        int alpha = XposedHelpers.getIntField(picker, "mCustomedAlpha"); // set by the call above
        return (alpha << 24) | (rgb & 0xffffff);
    }

    /** State flags only: never anything that identifies the app or the notification. */
    private static String describe(View row, View bg, View parent) {
        StringBuilder sb = new StringBuilder("custom=");
        for (FieldRef f : CUSTOM) sb.append(f.getBool(row, false) ? '1' : '0');
        GradientDrawable fill = fill(bg);
        sb.append(" child=").append(parent != null)
                .append(" dimmed=").append(DIMMED.getBool(row, false))
                .append(" noBg=").append(NO_BACKGROUND.getBool(row, false))
                .append(" visible=").append(bg.getVisibility() == View.VISIBLE)
                .append(" color=").append(fill == null ? "?" : Integer.toHexString(fillColor(fill)))
                .append(" alpha=").append(fill == null ? "?" : String.valueOf(fill.getAlpha()))
                .append(" tint=").append(Integer.toHexString(TINT.getInt(bg, 0)))
                .append(" panel=").append(Integer.toHexString(panelColor()));
        return sb.toString();
    }

    private RowBackgroundFix() {}
}
