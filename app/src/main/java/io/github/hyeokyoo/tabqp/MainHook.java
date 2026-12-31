package io.github.hyeokyoo.tabqp;

import java.util.concurrent.atomic.AtomicBoolean;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * Entry point for the One UI tablet dual-shade & 8-column quick panel module. Only decides
 * which features to install; each feature lives in its own class and fails on its own.
 */
public class MainHook implements IXposedHookLoadPackage {
    private static final AtomicBoolean INSTALLED = new AtomicBoolean(false);

    private interface Feature {
        void install() throws Throwable;
    }

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (!Stock.SYSTEMUI.equals(lpparam.packageName) || !Stock.SYSTEMUI.equals(lpparam.processName)) return;
        ClassLoader cl = lpparam.classLoader;
        if (XposedHelpers.findClassIfExists(Stock.PICKER_LARGE, cl) == null) return; // secondary loader
        if (!INSTALLED.compareAndSet(false, true)) return; // avoid duplicate install across threads

        if (!Prefs.enabled()) {
            Util.log("disabled by master switch; keeping stock SystemUI");
            return;
        }
        if (Prefs.safeModeGuard() && SafeMode.isCrashLoop(lpparam.appInfo)) return;
        Util.log("loaded in " + lpparam.processName);
        Diag.fakeBlurTier(cl);

        boolean land8 = Prefs.landscape8Col();
        install("Picker", () -> Picker.install(cl));
        if (land8) {
            install("LandscapeGrid layout", () -> LandscapeGrid.installLayout(cl));
            install("LandscapeGrid edit", () -> LandscapeGrid.installEdit(cl));
        }
        install("DualShade", () -> DualShade.install(cl));
        install("PanelBlur", () -> PanelBlur.install(cl));
        install("NotiCard", () -> NotiCard.install(cl));
        if (Prefs.enlargeUi()) install("UiScale", () -> UiScale.install(cl));
        if (Prefs.keepMediaSize()) install("MediaSize", () -> MediaSize.install(cl));
        install("TwoColumn", () -> TwoColumn.install(cl));
        install("RowBackgroundFix", () -> RowBackgroundFix.install(cl));
        if (land8) {
            if (lpparam.appInfo != null) {
                DefaultLandscape.repairStockLandscape(lpparam.appInfo.sourceDir,
                        lpparam.appInfo.deviceProtectedDataDir);
            }
            install("DefaultLandscape", () -> DefaultLandscape.install(cl));
            install("LandscapeArranger", () -> LandscapeArranger.install(cl));
            install("GridHeightFix", () -> GridHeightFix.install(cl));
        }
    }

    private static void install(String name, Feature feature) {
        try {
            feature.install();
        } catch (Throwable t) {
            Util.log(name + " failed: " + t);
        }
    }
}
