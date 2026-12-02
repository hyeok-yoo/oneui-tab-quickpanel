package io.github.hyeokyoo.tabqp;

import android.content.Context;
import android.view.View;

/** A SystemUI resource looked up by name on first use and cached (also when missing). */
final class ResRef {
    private final String name, type;
    private int id; // 0 = not looked up yet, -1 = missing

    ResRef(String name, String type) {
        this.name = name;
        this.type = type;
    }

    /** Resource id, or 0 when this firmware does not have it. */
    int id(Context ctx) {
        if (id == 0) {
            int found = Util.resId(ctx, name, type);
            id = found != 0 ? found : -1;
        }
        return Math.max(id, 0);
    }

    int color(Context ctx, int fallback) {
        int rid = id(ctx);
        if (rid == 0) return fallback;
        try {
            return ctx.getColor(rid);
        } catch (Throwable t) {
            return fallback;
        }
    }

    View findIn(View root) {
        if (root == null) return null;
        int rid = id(root.getContext());
        return rid == 0 ? null : root.findViewById(rid);
    }
}
