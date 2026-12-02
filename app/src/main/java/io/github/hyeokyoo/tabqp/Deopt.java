package io.github.hyeokyoo.tabqp;

import java.lang.reflect.Field;
import java.lang.reflect.Member;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * Best-effort ART method deoptimization for prebuilt speed-compiled firmware (e.g. Tab S10 FE
 * SystemUI.odex). Deoptimizing a caller forces ART to run that caller via the interpreter so
 * small inlined callees (such as final getters/constructors) hit our Xposed hooks again.
 *
 * Uses reflection against LSPosed/Vector's {@code XposedBridge.deoptimizeMethod(Member)} so
 * the module stays strictly on legacy Xposed API 82 and degrades silently on frameworks that
 * do not expose it.
 */
final class Deopt {
    private static final Method DEOPT_METHOD;
    private static final Set<Member> DONE = ConcurrentHashMap.newKeySet();
    private static final AtomicInteger COUNT = new AtomicInteger();

    static {
        Method m = null;
        try {
            m = XposedBridge.class.getDeclaredMethod("deoptimizeMethod", Member.class);
            m.setAccessible(true);
        } catch (Throwable ignored) {
        }
        DEOPT_METHOD = m;
    }

    static int count() {
        return COUNT.get();
    }

    /** Deoptimizes a single Method or Constructor at most once. */
    private static boolean method(Member m) {
        if (DEOPT_METHOD == null || m == null) return false;
        int mod = m.getModifiers();
        if (Modifier.isAbstract(mod) || Modifier.isNative(mod)) return false;
        if (!DONE.add(m)) return true;
        try {
            DEOPT_METHOD.invoke(null, m);
            COUNT.incrementAndGet();
            return true;
        } catch (Throwable t) {
            DONE.remove(m);
            return false;
        }
    }

    /** Deoptimizes every concrete declared method of {@code cls}. */
    static int allDeclared(Class<?> cls) {
        if (DEOPT_METHOD == null || cls == null) return 0;
        int n = 0;
        try {
            for (Method m : cls.getDeclaredMethods()) {
                if (m.isSynthetic() && m.isBridge()) continue;
                if (method(m)) n++;
            }
        } catch (Throwable ignored) {
        }
        return n;
    }

    /** Deoptimizes all declared methods of {@code className} named {@code methodName}. */
    static int byName(ClassLoader cl, String className, String methodName) {
        if (DEOPT_METHOD == null || cl == null) return 0;
        return named(XposedHelpers.findClassIfExists(className, cl), methodName);
    }

    /**
     * Dynamically locates compiler-generated Kotlin coroutine/lambda inner classes without
     * hardcoding R8 numbers (e.g. {@code Outer$Func$6$1} or {@code Outer$$ExternalSyntheticLambda0})
     * and deoptimizes their {@code methodName} when they reference {@code requiredFieldType}
     * (or unconditionally if {@code requiredFieldType == null}).
     */
    static int matchingInnerClasses(ClassLoader cl, String prefix, String suffix, int maxIndex,
                                    String methodName, Class<?> requiredFieldType) {
        if (DEOPT_METHOD == null || cl == null) return 0;
        int n = 0;
        for (int i = 0; i <= maxIndex; i++) {
            Class<?> cls = XposedHelpers.findClassIfExists(prefix + i + suffix, cl);
            if (cls == null) continue;
            if (requiredFieldType != null && !hasFieldOfType(cls, requiredFieldType)) continue;
            n += named(cls, methodName);
        }
        return n;
    }

    private static int named(Class<?> cls, String methodName) {
        if (cls == null) return 0;
        int n = 0;
        try {
            for (Method m : cls.getDeclaredMethods()) {
                if (methodName.equals(m.getName()) && method(m)) n++;
            }
        } catch (Throwable ignored) {
        }
        return n;
    }

    private static boolean hasFieldOfType(Class<?> cls, Class<?> target) {
        try {
            for (Field f : cls.getDeclaredFields()) {
                if (target.isAssignableFrom(f.getType())) return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private Deopt() {}
}
