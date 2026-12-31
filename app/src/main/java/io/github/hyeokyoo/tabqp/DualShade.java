package io.github.hyeokyoo.tabqp;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Rect;
import android.graphics.Region;
import android.view.View;
import android.view.ViewGroup;

import java.lang.ref.WeakReference;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * One pull shows notifications (left) and quick settings (right) together.
 *
 * Stock tablet "split quick panel" (SecPanelSplitHelper) shows one side at a time:
 * currentState 0 = QS, 1 = notifications (SHADE), 2 = sliding. There is no stock
 * side-by-side path (AOSP split shade is compiled out), so:
 *
 *  - State: the real state is kept at SHADE, so the notification stack runs its native path
 *    (alpha, touch, empty-space tap, collapse), while every PanelTransitionStateChangeEvent
 *    tells QS-side listeners it is QS state, so the compose QS is drawn fully.
 *  - Visibility: toggles that hide either side are undone.
 *  - Position: the stack is pinned to the left edge and QS (plus its blur card, detail and
 *    customizer, which follow qsTransitionX) to the right edge.
 *  - Pop-over: the blur card is sized for QS only (notifications sit on NotiCard's copy) and
 *    the window touchable region includes the notification list.
 *  - Keyguard: lock screen and non-dual modes get the real state and stock widths back; the
 *    full-screen blur stays (see PanelBlur).
 *
 * Dual mode = split enabled, status bar state SHADE (not lock screen), both orientations.
 * In portrait QS keeps its stock width and the notification list takes the rest.
 */
final class DualShade {
    private static final String SHADE = Stock.SYSTEMUI + ".shade.";
    private static final String SPLIT = SHADE + "SecPanelSplitHelper";
    private static final String POSITION = SHADE + "SecTabletHorizontalPanelPositionHelper";
    private static final String EVENT = SHADE + "PanelTransitionStateChangeEvent";
    private static final String LISTENER = SHADE + "PanelTransitionStateListener";
    private static final String CONTAINER = SHADE + "NotificationsQSContainerController";
    private static final String ANIMATOR = Stock.SYSTEMUI + ".qs.animator.PanelTransitionAnimator";
    private static final String BAR_STATE_CONTROLLER = Stock.SYSTEMUI + ".statusbar.StatusBarStateControllerImpl";

    private static final int STATE_QS = 0, STATE_SHADE = 1, STATE_SLIDING = 2;
    /**
     * On compact tablets (e.g. 8.7" Tab A9) side-by-side in portrait would squeeze the
     * notification card below usable width; below this portrait width stock is kept.
     */
    private static final int MIN_PORTRAIT_WIDTH_DP = 640;

    private static final FieldRef PANEL_EXPANDED = new FieldRef("panelExpanded");
    private static final FieldRef LEAVE_OPEN = new FieldRef("mLeaveOpenOnKeyguardHide");
    private static final FieldRef BAR_STATE_LAZY = new FieldRef("statusBarStateController$delegate");
    private static final FieldRef COMPOSE_ROOT = new FieldRef("composeRoot");
    private static final FieldRef SHADE_ROOT = new FieldRef("shadeRootView");
    private static final FieldRef QS_FRAME = new FieldRef("qsFrame");
    private static final FieldRef QS_ANIMATORS = new FieldRef("qsAnimatorManager");
    private static final FieldRef PREVIOUS_TRANSLATION_X = new FieldRef("mPreviousTranslationX");
    private static final FieldRef QS_TRANSITION_X = new FieldRef("qsTransitionX");
    private static final ResRef QS_FRAME_ID = new ResRef("qs_frame", "id");
    /** Clock + date row of the stock header above the notification list. */
    static final ResRef NOTI_HEADER_ID = new ResRef("quick_qs_date_buttons", "id");

    private static Field fSplitEnabled;
    private static volatile WeakReference<Object> splitRef = new WeakReference<>(null);
    private static volatile WeakReference<Object> containerRef = new WeakReference<>(null);
    private static volatile WeakReference<Object> positionRef = new WeakReference<>(null);
    private static volatile Object barStateController;
    private static volatile int lastBarState = -1;
    private static Method updateConstraints;

    // --- state queries -------------------------------------------------------

    static boolean isDual() {
        return statusBarState() == 0 && isDualAllowed();
    }

    /** Dual shade is on and fits this screen, whatever the status bar state (lock screen included). */
    static boolean isDualAllowed() {
        try {
            if (!Prefs.dualShade()) return false;
            if (fSplitEnabled == null || !fSplitEnabled.getBoolean(null)) return false;
            Object split = splitRef.get();
            if (split == null) return false;
            Object shade = SHADE_ROOT.get(split);
            if (shade instanceof View) {
                Configuration cfg = ((View) shade).getResources().getConfiguration();
                if (cfg.orientation == Configuration.ORIENTATION_PORTRAIT
                        && cfg.screenWidthDp > 0 && cfg.screenWidthDp < MIN_PORTRAIT_WIDTH_DP) {
                    return false;
                }
            }
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** StatusBarState (0 shade, 1 keyguard, 2 shade locked), or -1 if not known yet. */
    static int statusBarState() {
        try {
            Object split = splitRef.get();
            return split == null ? -1 : barState(split);
        } catch (Throwable t) {
            return -1;
        }
    }

    /**
     * Never instantiates anything (this runs during SystemUI start-up): the split helper's
     * own lazy is used only once it has been initialized.
     */
    private static int barState(Object split) {
        Object controller = barStateController;
        if (controller == null) {
            Object lazy = BAR_STATE_LAZY.get(split);
            if (lazy == null || !(Boolean) XposedHelpers.callMethod(lazy, "isInitialized")) return -1;
            controller = XposedHelpers.callMethod(lazy, "getValue");
            if (controller == null) return -1;
            barStateController = controller;
        }
        return (Integer) XposedHelpers.callMethod(controller, "getState");
    }

    static boolean panelOpen() {
        return PANEL_EXPANDED.getBool(splitRef.get(), false);
    }

    static View qsFrame() {
        Object v = QS_FRAME.get(splitRef.get());
        return v instanceof View ? (View) v : null;
    }

    private static View shadeRoot() {
        Object v = SHADE_ROOT.get(splitRef.get());
        return v instanceof View ? (View) v : null;
    }

    private static void remember(Object split) {
        if (splitRef.get() != split) {
            splitRef = new WeakReference<>(split);
            barStateController = null;
        }
    }

    // --- install -------------------------------------------------------------

    static void install(ClassLoader cl) {
        Class<?> split = XposedHelpers.findClass(SPLIT, cl);
        fSplitEnabled = XposedHelpers.findFieldIfExists(split, "isEnabled");
        hookState(cl, split);
        hookPanelOpen(split);
        hookVisibility(split);
        hookRotation(split);
        hookPosition(cl);
        hookPopOver(cl);
        try {
            hookContainer(cl);
        } catch (Throwable t) {
            Util.log("lock screen width hook failed: " + t);
        }
        Util.log("dual shade hooks installed");
    }

    // --- state: real SHADE, QS-side listeners see QS ----------------------------

    /** The listener instance currently being replayed inside SecPanelSplitHelper.addListener(). */
    private static final ThreadLocal<Object> REGISTERING = new ThreadLocal<>();
    private static final Set<Class<?>> SCANNED_LISTENER_CLASSES = ConcurrentHashMap.newKeySet();
    private static final Set<Method> HOOKED_LISTENER_METHODS = ConcurrentHashMap.newKeySet();
    static final AtomicInteger listenerSpoofCount = new AtomicInteger();
    private static Class<?> eventClass;
    private static Constructor<?> eventCtor;
    private static Field fEventEnabled, fEventFraction, fEventState;

    private static final XC_MethodHook LISTENER_SPOOF = new XC_MethodHook() {
        @Override
        protected void beforeHookedMethod(MethodHookParam param) {
            if (param.thisObject == REGISTERING.get() || param.args.length == 0 || param.args[0] == null) return;
            if (!panelOpen() || !isDual()) return;
            try {
                Object ev = param.args[0];
                if (fEventState == null || eventCtor == null || fEventState.getInt(ev) != STATE_SHADE) return;
                param.args[0] = eventCtor.newInstance(fEventEnabled.getBoolean(ev), fEventFraction.getFloat(ev),
                        STATE_QS);
                listenerSpoofCount.incrementAndGet();
            } catch (Throwable t) {
                Util.log("listener spoof error: " + t);
            }
        }
    };

    private static void hookState(ClassLoader cl, Class<?> split) {
        eventClass = XposedHelpers.findClass(EVENT, cl);
        try {
            eventCtor = eventClass.getDeclaredConstructor(boolean.class, float.class, int.class);
            eventCtor.setAccessible(true);
            fEventEnabled = XposedHelpers.findField(eventClass, "enabled");
            fEventFraction = XposedHelpers.findField(eventClass, "fraction");
            fEventState = XposedHelpers.findField(eventClass, "state");
        } catch (Throwable t) {
            Util.log("event reflection error: " + t);
        }

        XposedBridge.hookAllConstructors(split, new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                remember(param.thisObject);
                try {
                    Object listeners = XposedHelpers.getObjectField(param.thisObject, "expansionListeners");
                    if (listeners instanceof Iterable<?>) {
                        for (Object l : (Iterable<?>) listeners) {
                            if (l != null) hookTransitionListener(l.getClass());
                        }
                    }
                } catch (Throwable ignored) {
                }
            }
        });
        XposedHelpers.findAndHookMethod(split, "updateState", int.class, new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                remember(param.thisObject);
                int s = (Integer) param.args[0];
                if ((s == STATE_QS || s == STATE_SLIDING) && isDual()) param.args[0] = STATE_SHADE;
            }
        });

        // QS-side listeners see QS state, but only while the panel is open. During start-up
        // addListener() replays the state to NotificationPanelViewController while it is still
        // being constructed; a QS state there makes it look itself up again and SystemUI
        // crashes. So never spoof during registration or while closed.
        // Both the event constructor AND every registered listener's onPanelTransitionStateChanged
        // are hooked: interface dispatch cannot be inlined by ART speed AOT, unlike the 20B
        // constructor, which is inlined into SecPanelSplitHelper on prebuilt-speed devices
        // like Tab S10 FE.
        XposedHelpers.findAndHookConstructor(eventClass, boolean.class, float.class, int.class, new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                if ((Integer) param.args[2] != STATE_SHADE || REGISTERING.get() != null) return;
                if (panelOpen() && isDual()) param.args[2] = STATE_QS;
            }
        });
        Class<?> animator = XposedHelpers.findClassIfExists(ANIMATOR, cl);
        hookTransitionListener(animator);
        XposedHelpers.findAndHookMethod(split, "addListener", XposedHelpers.findClass(LISTENER, cl),
                new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        Object l = param.args[0];
                        if (l != null) hookTransitionListener(l.getClass());
                        REGISTERING.set(l);
                    }

                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        REGISTERING.set(null);
                    }
                });
        // The QS animator starts each pull from the last state it was told. If that was an
        // unspoofed SHADE (sent while the panel was closed), the pull animates QS away.
        if (animator == null) return;
        XposedBridge.hookAllMethods(animator, "slide", new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                if (XposedHelpers.getIntField(param.thisObject, "panelTransitionState") == STATE_SHADE && isDual()) {
                    XposedHelpers.setIntField(param.thisObject, "panelTransitionState", STATE_QS);
                }
            }
        });
    }

    private static void hookTransitionListener(Class<?> cls) {
        if (cls == null || eventClass == null || !SCANNED_LISTENER_CLASSES.add(cls)) return;
        for (Class<?> c = cls; c != null && c != Object.class; c = c.getSuperclass()) {
            try {
                Method m = c.getDeclaredMethod("onPanelTransitionStateChanged", eventClass);
                if (HOOKED_LISTENER_METHODS.add(m)) XposedBridge.hookMethod(m, LISTENER_SPOOF);
                return;
            } catch (NoSuchMethodException ignored) {
            } catch (Throwable t) {
                Util.log("hookTransitionListener error on " + c.getName() + ": " + t);
                return;
            }
        }
    }

    /** Sends the current (unspoofed or spoofed, as isDual() says now) state to every listener. */
    private static void redispatch(Object split) {
        XposedHelpers.callMethod(split, "setDraggedFraction", XposedHelpers.getFloatField(split, "draggedFraction"));
        XposedHelpers.callMethod(split, "updatePanelVisibility");
    }

    /**
     * The lock screen slides the compose QS out, and stock slides it back only on touch down. A
     * panel opened without a finger (launcher gesture, keyboard, shell) would stay empty.
     */
    private static void slideQsIn(Object split) {
        Object animators = QS_ANIMATORS.get(split);
        if (animators != null) XposedHelpers.callMethod(animators, "slide", 1f, 0f, null, STATE_QS);
    }

    // --- panel open: live prefs, first frame ------------------------------------

    private static void hookPanelOpen(Class<?> split) {
        XposedBridge.hookAllMethods(split, "onPanelExpansionChanged", new XC_MethodHook() {
            boolean wasOpen;
            boolean lastDual = Prefs.Key.DUAL_SHADE.def;
            boolean lastTwoCol = Prefs.Key.TWO_COL_NOTI.def;
            boolean lastHeaders = Prefs.Key.TWO_COL_HEADERS.def;

            // When the panel starts opening, synchronously reload live prefs before the first
            // visible frame so instant toggles apply with zero lag or visual glitch.
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                if (wasOpen) return;
                Prefs.forceReload();
                boolean dual = Prefs.dualShade(), twoCol = Prefs.twoColNoti(), headers = Prefs.twoColHeaders();
                if (dual == lastDual && twoCol == lastTwoCol && headers == lastHeaders) return;
                boolean dualSwitchedOff = lastDual && !dual;
                lastDual = dual;
                lastTwoCol = twoCol;
                lastHeaders = headers;
                applyLivePrefChange(dualSwitchedOff, dual);
            }

            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                Object self = param.thisObject;
                remember(self);
                boolean open = panelOpen();
                if (open && !wasOpen) {
                    Diag.onPanelOpened(self);
                    // Dual: start from the spoofed state and pinned positions. Lock screen or
                    // dual shade off: dispatch the real state so the compose QS does not stay
                    // visible over notifications.
                    try {
                        boolean dual = isDual();
                        if (dual) slideQsIn(self);
                        redispatch(self);
                        if (dual) pin(positionRef.get());
                    } catch (Throwable t) {
                        Util.log("reopen error: " + t);
                    }
                }
                wasOpen = open;
            }
        });
    }

    /** Applies live preference transitions cleanly right before the shade opens. */
    private static void applyLivePrefChange(boolean dualSwitchedOff, boolean dual) {
        try {
            if (dualSwitchedOff) resetForKeyguard();
            applyConstraints();
            View nssl = shadeRoot();
            if (nssl instanceof ViewGroup) {
                if (!Prefs.twoColNoti() || !dual) TwoColumn.resetForNonDual((ViewGroup) nssl);
                else nssl.requestLayout();
            }
        } catch (Throwable t) {
            Util.log("applyLivePrefChange error: " + t);
        }
    }

    // --- visibility: both sides stay shown ---------------------------------------

    private static void hookVisibility(Class<?> split) {
        XC_MethodHook bothVisible = new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                Object self = param.thisObject;
                remember(self);
                if (!isDual()) return;
                show(COMPOSE_ROOT.get(self));
                show(SHADE_ROOT.get(self));
                show(QS_FRAME.get(self));
            }
        };
        XposedHelpers.findAndHookMethod(split, "updatePanelVisibility", bothVisible);
        XposedHelpers.findAndHookMethod(split, "updateTransitionVisibility", int.class, bothVisible);
        XposedHelpers.findAndHookMethod(split, "onStatePostChange", bothVisible);
    }

    private static void show(Object v) {
        if (v instanceof View && ((View) v).getVisibility() != View.VISIBLE) {
            ((View) v).setVisibility(View.VISIBLE);
        }
    }

    // --- rotation ------------------------------------------------------------

    /**
     * Re-dispatches the state on rotation so non-dual modes do not keep the spoofed one, and
     * re-applies NSSL width constraints + pinning in dual mode (portrait <-> landscape).
     */
    private static void hookRotation(Class<?> split) {
        XposedHelpers.findAndHookMethod(split, "onConfigChanged", Configuration.class, new XC_MethodHook() {
            int lastOrientation = -1;

            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                int o = ((Configuration) param.args[0]).orientation;
                if (o == lastOrientation) return;
                lastOrientation = o;
                try {
                    if (isDual()) {
                        postToContainer(() -> {
                            try {
                                applyConstraints();
                                pin(positionRef.get());
                            } catch (Throwable t) {
                                Util.log("dual rotate repin error: " + t);
                            }
                        });
                    } else {
                        redispatch(param.thisObject);
                    }
                } catch (Throwable t) {
                    Util.log("dual config error: " + t);
                }
            }
        });
    }

    // --- position: notifications left, QS right ---------------------------------

    private static void hookPosition(ClassLoader cl) {
        Class<?> pos = XposedHelpers.findClass(POSITION, cl);
        XposedHelpers.findAndHookMethod(pos, "updateResources", new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                positionRef = new WeakReference<>(param.thisObject);
                try {
                    pin(param.thisObject);
                } catch (Throwable t) {
                    Util.log("updateResources pin error: " + t);
                }
            }
        });
        XposedHelpers.findAndHookMethod(pos, "setHorizontalPanelTranslation", float.class, boolean.class,
                new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        positionRef = new WeakReference<>(param.thisObject);
                        // A stale spoofed QS state would shift the lock screen to the right.
                        if (!isDual() && statusBarState() != 0) {
                            try {
                                unspoofPosition(param.thisObject);
                            } catch (Throwable ignored) {
                            }
                        }
                    }

                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        try {
                            pin(param.thisObject);
                        } catch (Throwable t) {
                            Util.log("pin error: " + t);
                        }
                    }
                });
    }

    private static void unspoofPosition(Object positionHelper) {
        if (XposedHelpers.getIntField(positionHelper, "isQsSTATE") == STATE_QS) {
            XposedHelpers.setIntField(positionHelper, "isQsSTATE", STATE_SHADE);
        }
    }

    @SuppressWarnings("unchecked")
    private static void pin(Object positionHelper) {
        if (positionHelper == null || !isDual()) return;
        Object nsslController = XposedHelpers.getObjectField(positionHelper, "notificationStackScrollLayoutController");
        View nssl = (View) XposedHelpers.getObjectField(nsslController, "mView");
        View qsFrame = ((Supplier<View>) XposedHelpers.getObjectField(positionHelper, "qsFrameLayoutSupplier")).get();
        applyPinnedPositions(nssl, qsFrame, null);
    }

    /**
     * Pins from live geometry on every frame (called by NotiCard's pre-draw sync), so portrait
     * mode (where stock's displayCenter >= nsslCenter * 1.3 gate collapses rightMost to
     * displayCenter) and post-rotation layout passes never drift or overlap.
     */
    static void ensurePinned(View nssl, Object popOver) {
        if (nssl == null || !isDual()) return;
        applyPinnedPositions(nssl, qsFrame(), popOver);
    }

    private static void applyPinnedPositions(View nssl, View qsFrame, Object popOver) {
        if (nssl == null) return;
        Context ctx = nssl.getContext();
        Object picker = Picker.target();
        int margin = Picker.call(picker, "getPopOverMargin", ctx);
        int displayW = ctx.getResources().getDisplayMetrics().widthPixels;
        if (nssl.getParent() instanceof View) {
            int pw = ((View) nssl.getParent()).getWidth();
            if (pw > 0) displayW = pw;
        }
        float qsX = (displayW - Picker.call(picker, "getPanelWidth", ctx)) / 2.0f - margin;
        float nsslX = NotiCard.nsslTranslationX(nssl, margin);

        if (differs(nssl.getTranslationX(), nsslX)) {
            PREVIOUS_TRANSLATION_X.setFloat(nssl, nsslX);
            nssl.setTranslationX(nsslX);
        }
        moveTo(qsFrame, qsX);
        if (differs(QS_TRANSITION_X.getFloat(picker, qsX), qsX)) QS_TRANSITION_X.setFloat(picker, qsX);
        if (popOver != null) {
            for (String field : new String[]{"blurView", "largeShadowView", "smallShadowView"}) {
                try {
                    moveTo(XposedHelpers.getObjectField(popOver, field), qsX);
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private static boolean differs(float a, float b) {
        return Math.abs(a - b) > 0.5f;
    }

    private static void moveTo(Object view, float x) {
        if (view instanceof View && differs(((View) view).getTranslationX(), x)) ((View) view).setTranslationX(x);
    }

    // --- pop-over: QS-only blur card, touchable notifications ---------------------

    private static void hookPopOver(ClassLoader cl) {
        Class<?> pop = XposedHelpers.findClass(Stock.POPOVER, cl);
        XposedHelpers.findAndHookMethod(pop, "getPopOverWidth", new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                if (!isDual()) return;
                param.setResult(Picker.panelWidth((Context) XposedHelpers.getObjectField(param.thisObject, "context")));
            }
        });
        XposedHelpers.findAndHookMethod(pop, "setBlurArea", int.class, int.class, new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                if (!isDual() || (Integer) param.args[0] <= 0) return;
                try {
                    Context ctx = (Context) XposedHelpers.getObjectField(param.thisObject, "context");
                    if (ctx == null) return;
                    int want = Picker.panelWidth(ctx);
                    if (want > 0) param.args[0] = want;
                } catch (Throwable ignored) {
                }
            }
        });
        XposedHelpers.findAndHookMethod(pop, "getPopOverHeight", new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                if (!isDual()) return;
                param.setResult(XposedHelpers.callMethod(param.thisObject, "getQSPopOverHeight"));
            }
        });
        XposedHelpers.findAndHookMethod(pop, "setTouchableArea", "android.view.ViewTreeObserver$InternalInsetsInfo",
                int.class, int.class, new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        try {
                            if (!isDual()) return;
                            Region r = (Region) XposedHelpers.getObjectField(param.args[0], "touchableRegion");
                            union(r, shadeRoot());
                            union(r, (View) XposedHelpers.getObjectField(param.thisObject, "blurView"));
                        } catch (Throwable t) {
                            Util.log("touchable error: " + t);
                        }
                    }
                });
    }

    private static void union(Region r, View v) {
        if (v == null || v.getVisibility() != View.VISIBLE || v.getWidth() == 0) return;
        int[] loc = new int[2];
        v.getLocationOnScreen(loc);
        r.union(new Rect(loc[0], loc[1], loc[0] + v.getWidth(), loc[1] + v.getHeight()));
    }

    // --- container constraints and keyguard -------------------------------------

    private static void hookContainer(ClassLoader cl) {
        Class<?> container = XposedHelpers.findClass(CONTAINER, cl);
        updateConstraints = resolveUpdateConstraints(container);
        if (updateConstraints != null) {
            // Stock updateConstraints$1 sizes BOTH qs_frame and NSSL via getNSSLWidth().
            // In landscape with dual shade off/lockscreen, NSSL is narrow (~495dp), crushing
            // 8-col QS; in portrait dual mode, NSSL is wider than the 380dp QS card, causing
            // qs_frame children to overhang the QS card. Keep qs_frame at getPanelWidth().
            XposedBridge.hookMethod(updateConstraints, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        View root = (View) XposedHelpers.getObjectField(param.thisObject, "mView");
                        if (root == null) return;
                        syncNotiHeader(root);
                        Context ctx = root.getContext();
                        if (Util.isLandscape(ctx) ? !Picker.widensLandscape() : !isDual()) return;
                        View qsFrame = QS_FRAME_ID.findIn(root);
                        if (qsFrame == null) return;
                        int width = Picker.panelWidth(ctx);
                        ViewGroup.LayoutParams lp = qsFrame.getLayoutParams();
                        if (lp != null && lp.width != width) {
                            lp.width = width;
                            qsFrame.setLayoutParams(lp);
                        }
                    } catch (Throwable t) {
                        Util.log("qs_frame width sync error: " + t);
                    }
                }
            });
        }
        XposedBridge.hookAllConstructors(container, new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                containerRef = new WeakReference<>(param.thisObject);
            }
        });
        // Lock screen keeps the stock notification width: re-apply container constraints
        // (which read getNSSLWidth) whenever the status bar state changes.
        XposedHelpers.findAndHookMethod(BAR_STATE_CONTROLLER, cl, "setState", int.class, boolean.class,
                new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        int s = (Integer) param.args[0];
                        if (s == lastBarState) return;
                        boolean staysOpen = s == 0 && LEAVE_OPEN.getBool(param.thisObject, false);
                        lastBarState = s;
                        try {
                            postToContainer(() -> {
                                if (s == 1 || s == 2) resetForKeyguard();
                                try {
                                    applyConstraints();
                                    // Unlocked from a notification, so stock keeps the panel open: there
                                    // is no pull that would bring the quick settings back from the lock
                                    // screen's single panel.
                                    if (staysOpen && isDual()) {
                                        slideQsIn(splitRef.get());
                                        redispatch(splitRef.get());
                                        pin(positionRef.get());
                                    }
                                } catch (Throwable t) {
                                    Util.log("updateConstraints error: " + t);
                                }
                                if (s == 2) Diag.onLockScreenPanel(splitRef.get());
                            });
                        } catch (Throwable t) {
                            Util.log("state constraints error: " + t);
                        }
                    }
                });
    }

    /**
     * Stock sets this padding only on inflation, configuration and inset changes, but ours also
     * depends on the status bar state and live prefs (Picker's getQSClockSidePadding hook).
     */
    private static void syncNotiHeader(View root) {
        try {
            View header = NOTI_HEADER_ID.findIn(root);
            if (header == null) return;
            int pad = (Integer) XposedHelpers.callMethod(Picker.target(), "getQSClockSidePadding",
                    header.getContext(), true);
            if (header.getPaddingStart() == pad && header.getPaddingEnd() == pad) return;
            header.setPaddingRelative(pad, header.getPaddingTop(), pad, header.getPaddingBottom());
        } catch (Throwable t) {
            Util.log("noti header padding error: " + t);
        }
    }

    private static Method resolveUpdateConstraints(Class<?> container) {
        Method fallback = null;
        for (Method m : container.getDeclaredMethods()) {
            if (m.getParameterCount() != 0) continue;
            String n = m.getName();
            if (n.equals("updateConstraints") || n.startsWith("updateConstraints$")) {
                m.setAccessible(true);
                return m;
            }
            if (n.equals("updateHeaderMarginsAndConstraints")) {
                m.setAccessible(true);
                fallback = m;
            }
        }
        return fallback;
    }

    private static void applyConstraints() throws ReflectiveOperationException {
        Object container = containerRef.get();
        if (container != null && updateConstraints != null) updateConstraints.invoke(container);
    }

    private static void postToContainer(Runnable r) {
        Object container = containerRef.get();
        if (container == null) return;
        View v = (View) XposedHelpers.getObjectField(container, "mView");
        if (v != null) v.post(r);
    }

    /**
     * Resets dual-shade horizontal offsets and re-dispatches the real unspoofed split state
     * when entering keyguard or disabling dual shade, so lockscreen notifications stay centered
     * and the compose QS is hidden instead of overlapping the notification popover.
     */
    private static void resetForKeyguard() {
        try {
            // Shade locked: the panel is open, so keep the full blur in step with the stock card
            // (stock may already have sent its last alpha). Otherwise nothing of ours may show.
            if (statusBarState() == 2) PanelBlur.refresh();
            else PanelBlur.hide();
            Object pos = positionRef.get();
            if (pos != null) {
                unspoofPosition(pos);
                XposedHelpers.callMethod(pos, "resetHorizontalPanelPosition", true);
            }
            Object split = splitRef.get();
            if (split == null) return;
            View nssl = shadeRoot();
            if (nssl instanceof ViewGroup) {
                if (nssl.getTranslationX() != 0f) {
                    XposedHelpers.setFloatField(nssl, "mPreviousTranslationX", 0f);
                    nssl.setTranslationX(0f);
                }
                TwoColumn.resetForNonDual((ViewGroup) nssl);
            }
            View qsFrame = qsFrame();
            if (qsFrame != null && qsFrame.getTranslationX() != 0f) qsFrame.setTranslationX(0f);
            try {
                QS_TRANSITION_X.setFloat(Picker.target(), 0f);
            } catch (Throwable ignored) {
            }
            // Re-dispatch unspoofed SHADE/QS state to all listeners (compose QS, animator,
            // NPVC) and apply stock panel visibility so composeRoot hides in SHADE state.
            redispatch(split);
            int state = XposedHelpers.getIntField(split, "currentState");
            if (state == STATE_QS || state == STATE_SHADE) {
                XposedHelpers.callMethod(split, "updateTransitionVisibility", state);
            }
        } catch (Throwable t) {
            Util.log("keyguard reset error: " + t);
        }
    }

    private DualShade() {}
}
