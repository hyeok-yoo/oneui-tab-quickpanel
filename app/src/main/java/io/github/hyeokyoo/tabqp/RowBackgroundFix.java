package io.github.hyeokyoo.tabqp;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedHelpers;

/**
 * Stock bug (#5): a group summary paints no background of its own (mShowNoBackground), because
 * its children do. When the last child goes away the row becomes a normal notification again,
 * but stock does not recompute that flag, so the row has no background until something else
 * (heads-up, lock screen, new content) happens to refresh it.
 */
final class RowBackgroundFix {
    private static final FieldRef IS_SUMMARY = new FieldRef("mIsSummaryWithChildren");
    private static final FieldRef NO_BACKGROUND = new FieldRef("mShowNoBackground");

    static void install(ClassLoader cl) {
        XposedHelpers.findAndHookMethod(Stock.ROW, cl, "onAttachedChildrenCountChanged", new XC_MethodHook() {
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

    private RowBackgroundFix() {}
}
