package io.github.hyeokyoo.tabqp;

import android.content.res.Configuration;

import java.util.List;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedHelpers;

/**
 * Makes Samsung's own renderer and editor use the 8-column landscape grid on tablets.
 *
 * On tablets QuickSettingSceneViewModel.isPortraitPanel() is always true (pop-over), so the
 * panel keeps the 4-column portrait grid. The tile grid must see "landscape", but the panel
 * frame and header must keep seeing "portrait" so the stock tablet header (clock, date,
 * edit / power / settings / profile) stays on top instead of the phone-landscape side column.
 *
 * Instead of hooking dozens of R8-numbered $$ExternalSyntheticLambda classes (which break on
 * every One UI update), the answers depend on the immediate quick settings caller on the stack.
 */
final class LandscapeGrid {
    private static final String PANEL = Stock.QS + "ui.panel.";
    private static final String SCENE_VM = PANEL + "QuickSettingSceneViewModel";
    private static final String TILE_PANEL_KT = PANEL + "QuickSettingTilePanelKt";
    private static final String TILE_BOX = Stock.QS + "ui.tilebox.";
    /** Callers that keep the portrait (tablet) frame, header and tile-box editor in landscape. */
    private static final String[] PORTRAIT_CALLERS = {
            "SecQuickPanelSceneKt", "SecQuickSettingHeaderKt", "TooltipPositionProvider",
            "QuickTileBoxSceneMainKt", "QuickTileBoxItemKt"};

    // --- isPortraitPanel: landscape grid, portrait frame ------------------------

    static void installLayout(ClassLoader cl) {
        Class<?> vm = XposedHelpers.findClass(SCENE_VM, cl);
        XposedHelpers.findAndHookMethod(vm, "isPortraitPanel", Configuration.class, new XC_MethodHook() {
            private boolean logged;

            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                Configuration c = (Configuration) param.args[0];
                if (c == null || c.orientation != Configuration.ORIENTATION_LANDSCAPE) return;
                if (!logged) {
                    logged = true;
                    Util.log("isPortraitPanel stack-scoped override active");
                }
                param.setResult(portraitInLandscape());
            }
        });
        // On prebuilt speed-compiled firmware (e.g. Tab S10 FE), ART inlines final
        // isPortraitPanel() / isPopOverEnabled() into small Compose coroutines and lambdas
        // (such as QuickSettingTilePanelKt$QuickSettingTilePanel$6$1/$7$1 and TopBannerKt).
        // Deoptimize them dynamically by field type without hardcoding R8 lambda numbers.
        int d = Deopt.matchingInnerClasses(cl, TILE_PANEL_KT + "$QuickSettingTilePanel$", "$1", 20,
                "invokeSuspend", vm);
        d += Deopt.matchingInnerClasses(cl, Stock.QS + "ui.banner.TopBannerKt$$ExternalSyntheticLambda", "", 8,
                "invoke", null);
        // Tile-box editor: QuickTileBoxSceneMainKt$$ExternalSyntheticLambda6 (FE numbering)
        // picks the tablet popover Column vs. phone-landscape Row from isPortraitPanel().
        d += Deopt.matchingInnerClasses(cl, TILE_BOX + "QuickTileBoxSceneMainKt$$ExternalSyntheticLambda", "", 60,
                "invoke", vm);
        d += Deopt.byName(cl, TILE_BOX + "QuickTileBoxItemKt", "QuickTileBoxItem");
        Util.log("landscape layout hook installed (deopt=" + d + ")");
    }

    /** What isPortraitPanel() answers in landscape, from the immediate quick settings caller. */
    private static boolean portraitInLandscape() {
        for (StackTraceElement frame : new Throwable().getStackTrace()) {
            String cls = frame.getClassName();
            if (!cls.startsWith(Stock.QS)) continue;
            String simple = cls.substring(cls.lastIndexOf('.') + 1);
            if (isClassOrInner(simple, "QuickSettingSceneViewModel")) continue;
            for (String caller : PORTRAIT_CALLERS) {
                if (isClassOrInner(simple, caller)) return true;
            }
            return false;
        }
        return false;
    }

    private static boolean isClassOrInner(String simple, String name) {
        return simple.equals(name) || simple.startsWith(name + "$");
    }

    // --- separate landscape layout (WYSIWYG edit) ------------------------------

    /**
     * Turns on Samsung's "separate landscape layout" (QuickStar landscape edit) on tablets.
     * The landscape panel then shows, and the edit screen edits, the 8-column layout exactly
     * as it appears, instead of editing the 4-column portrait layout.
     *
     * Stock QuickSettingTilePanel's screenType LaunchedEffect checks isPopOverEnabled() and
     * forces _currentScreenType to PORTRAIT on tablets, causing saves to hit gridTiles_PORTRAIT.
     * Returning false from isPopOverEnabled() only for coroutines inside QuickSettingTilePanelKt
     * lets stock compute LANDSCAPE cleanly without hardcoding any lambda numbers ($6$1/$7$1)
     * or Kotlin delegate fields ($$delegate_2).
     */
    static void installEdit(ClassLoader cl) {
        XposedHelpers.findAndHookMethod(Stock.SYSTEMUI + ".util.SettingsHelper", cl,
                "getAllowedPanelLandscapeEdit", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        param.setResult(true);
                    }
                });
        XposedHelpers.findAndHookMethod(SCENE_VM, cl, "isPopOverEnabled", new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                if (Boolean.TRUE.equals(param.getResult()) && isTilePanelCoroutineCaller()) {
                    param.setResult(false);
                }
            }
        });

        // Belt-and-suspenders: whenever PanelItemStoreImpl updates active items or edit mode
        // starts, verify _currentScreenType matches the list backing _qsPanelItems. Needed on
        // devices where ART speed AOT inlines isPopOverEnabled() into QuickSettingTilePanelKt$7$1.
        Class<?> screenType = XposedHelpers.findClass(Stock.SCREEN_TYPE, cl);
        final Object portrait = XposedHelpers.getStaticObjectField(screenType, "PORTRAIT");
        final Object landscape = XposedHelpers.getStaticObjectField(screenType, "LANDSCAPE");
        final Object cover = XposedHelpers.getStaticObjectField(screenType, "COVER");
        XposedHelpers.findAndHookMethod(Stock.STORE, cl, "updateQsPanelItems", List.class, new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                syncScreenType(param.thisObject, portrait, landscape, cover);
            }
        });
        try {
            XposedHelpers.findAndHookMethod(PANEL + "EditModeViewModelImpl", cl, "setEditMode", boolean.class,
                    new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            syncScreenType(XposedHelpers.getObjectField(param.thisObject, "panelItemStore"),
                                    portrait, landscape, cover);
                        }
                    });
        } catch (Throwable t) {
            Util.log("editMode screenType sync hook skipped: " + t);
        }
        // Deoptimize callers that inline PanelItemStoreImpl.updateQsPanelItems on speed AOT.
        Deopt.byName(cl, Stock.STORE, "mapQsPanelItems");
        Deopt.byName(cl, Stock.STORE, "mapNotNullQsPanelItems");
        Deopt.byName(cl, PANEL + "QuickPanelViewModelImpl", "eliminateEmptyLines");
        Deopt.byName(cl, PANEL + "QuickTileBoxViewModel", "commitTilesInBox");
        Util.log("landscape edit forced on + resilient screenType sync installed");
    }

    private static void syncScreenType(Object store, Object portrait, Object landscape, Object cover) {
        if (store == null) return;
        try {
            Object active = XposedHelpers.callMethod(XposedHelpers.getObjectField(store, "_qsPanelItems"), "getValue");
            Object target = active == XposedHelpers.getObjectField(store, "_coverPanelItems") ? cover
                    : active == XposedHelpers.getObjectField(store, "_landscapePanelItems") ? landscape
                    : portrait;
            Object current = XposedHelpers.getObjectField(store, "_currentScreenType");
            if (XposedHelpers.callMethod(current, "getValue") != target) {
                XposedHelpers.callMethod(current, "setValue", target);
                Util.log("screenType synced -> " + target);
            }
        } catch (Throwable t) {
            Util.log("syncScreenType error: " + t);
        }
    }

    private static boolean isTilePanelCoroutineCaller() {
        for (StackTraceElement frame : new Throwable().getStackTrace()) {
            String cls = frame.getClassName();
            if (cls.startsWith(TILE_PANEL_KT + "$")) return "invokeSuspend".equals(frame.getMethodName());
            // A direct call from QuickSettingTilePanel (e.g. fading edge ratio) keeps true.
            if (cls.equals(TILE_PANEL_KT)) return false;
        }
        return false;
    }

    private LandscapeGrid() {}
}
