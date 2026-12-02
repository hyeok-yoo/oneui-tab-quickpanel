package io.github.hyeokyoo.tabqp;

import java.lang.reflect.Field;

import de.robv.android.xposed.XposedHelpers;

/**
 * A stock field looked up by name on first use and cached, for hot paths (pre-draw, touch).
 * Needs no class loader, so it can be a static final constant. Readers return a default and
 * writers return false when the object is null or the field is missing on this firmware;
 * nothing here throws.
 */
final class FieldRef {
    private final String name;
    private volatile Field field;
    private volatile Class<?> missingOn;

    FieldRef(String name) {
        this.name = name;
    }

    private Field on(Object o) {
        if (o == null) return null;
        Field f = field;
        if (f != null && f.getDeclaringClass().isInstance(o)) return f;
        Class<?> c = o.getClass();
        if (c == missingOn) return null;
        f = XposedHelpers.findFieldIfExists(c, name);
        if (f == null) missingOn = c;
        else field = f;
        return f;
    }

    Object get(Object o) {
        try {
            Field f = on(o);
            return f == null ? null : f.get(o);
        } catch (Throwable t) {
            return null;
        }
    }

    int getInt(Object o, int def) {
        try {
            Field f = on(o);
            return f == null ? def : f.getInt(o);
        } catch (Throwable t) {
            return def;
        }
    }

    float getFloat(Object o, float def) {
        try {
            Field f = on(o);
            return f == null ? def : f.getFloat(o);
        } catch (Throwable t) {
            return def;
        }
    }

    boolean getBool(Object o, boolean def) {
        try {
            Field f = on(o);
            return f == null ? def : f.getBoolean(o);
        } catch (Throwable t) {
            return def;
        }
    }

    boolean setInt(Object o, int v) {
        try {
            Field f = on(o);
            if (f == null) return false;
            f.setInt(o, v);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    boolean setFloat(Object o, float v) {
        try {
            Field f = on(o);
            if (f == null) return false;
            f.setFloat(o, v);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    boolean setBool(Object o, boolean v) {
        try {
            Field f = on(o);
            if (f == null) return false;
            f.setBoolean(o, v);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }
}
