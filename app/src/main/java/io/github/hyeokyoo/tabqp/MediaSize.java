package io.github.hyeokyoo.tabqp;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * Keeps the media player at the size the user gave it while nothing is playing.
 *
 * Stock shrinks a player 4 or more columns wide to a single row when no media is active.
 * Narrower players, and any player in edit mode, stay full size and show a large empty player.
 * Both stock decisions are steered into those cases:
 *  - the effect that expands or shrinks the tile is told that it runs in edit mode;
 *  - the empty player is told that it is 3 columns wide. Only the choice between its small and
 *    large look depends on that; its size comes from the real cell size.
 */
final class MediaSize {
    private static final String TILES = Stock.QS + "ui.tiles.";
    private static final String SCOPE = Stock.QS + "ui.base.spannablegrid.SpannableGridTileScopeImpl";
    private static final String EDIT_MODE = "$editMode$delegate";
    private static final int STOCK_SHRINK_WIDTH = 4;
    /** Constructor parameters of the tile scope, in order. */
    private static final String[] SCOPE_FIELDS = {
            "cellSize", "isShadow", "isDragging", "isResizing", "isDropOnItem", "isPresenting",
            "inAvailableGrid", "sizeFactor", "parentGridScope", "spanSize", "expanded", "expand"};

    private static Constructor<?> newScope;

    /** Finds everything before hooking anything: only one half of this would break the player. */
    static void install(ClassLoader cl) {
        Class<?> effect = expandEffect(cl);
        Class<?> state = XposedHelpers.findClass("androidx.compose.runtime.State", cl);
        for (Constructor<?> c : XposedHelpers.findClass(SCOPE, cl).getDeclaredConstructors()) {
            if (c.getParameterCount() == SCOPE_FIELDS.length) newScope = c;
        }
        newScope.setAccessible(true);
        int empty = hookEmptyPlayer(cl, "EmptyMediaPlayer") + hookEmptyPlayer(cl, "OneUI90EmptyMediaPlayer");
        if (empty == 0) throw new IllegalStateException("empty media player not found");
        Object editing = Proxy.newProxyInstance(cl, new Class<?>[]{state}, (proxy, method, args) -> true);
        XposedHelpers.findAndHookMethod(effect, "invokeSuspend", Object.class, new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                XposedHelpers.setObjectField(param.thisObject, EDIT_MODE, editing);
            }
        });
        Util.log("media size hooks installed (empty players=" + empty + ")");
    }

    /** The coroutine is found by its captured state, as its number changes with the stock source. */
    private static Class<?> expandEffect(ClassLoader cl) {
        for (int i = 1; i <= 20; i++) {
            Class<?> c = XposedHelpers.findClassIfExists(TILES + "MediaPlayerKt$MediaPlayer$" + i + "$1", cl);
            if (c != null && XposedHelpers.findFieldIfExists(c, EDIT_MODE) != null
                    && XposedHelpers.findFieldIfExists(c, "$isMediaVisible$delegate") != null) {
                return c;
            }
        }
        throw new IllegalStateException("media expand effect not found");
    }

    private static int hookEmptyPlayer(ClassLoader cl, String name) {
        Class<?> file = XposedHelpers.findClassIfExists(TILES + name + "Kt", cl);
        if (file == null) return 0;
        int hooked = 0;
        for (Method m : file.getDeclaredMethods()) {
            // Kotlin adds "-hash" to functions that take a value class.
            if (!m.getName().equals(name) && !m.getName().startsWith(name + "-")) continue;
            XposedBridge.hookMethod(m, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
                    param.args[0] = narrowed(param.args[0]);
                }
            });
            hooked++;
        }
        return hooked;
    }

    private static Object narrowed(Object scope) throws ReflectiveOperationException {
        long span = XposedHelpers.getLongField(scope, "spanSize"); // width << 32 | height
        if ((span >> 32) < STOCK_SHRINK_WIDTH || (int) span < 2) return scope;
        Object[] args = new Object[SCOPE_FIELDS.length];
        for (int i = 0; i < args.length; i++) {
            args[i] = "spanSize".equals(SCOPE_FIELDS[i])
                    ? (Object) ((long) (STOCK_SHRINK_WIDTH - 1) << 32 | (int) span)
                    : XposedHelpers.getObjectField(scope, SCOPE_FIELDS[i]);
        }
        return newScope.newInstance(args);
    }

    private MediaSize() {}
}
