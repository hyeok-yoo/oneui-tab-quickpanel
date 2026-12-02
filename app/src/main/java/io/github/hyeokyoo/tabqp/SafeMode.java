package io.github.hyeokyoo.tabqp;

import android.content.pm.ApplicationInfo;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * Crash-loop guard: if SystemUI starts repeatedly in a short window (e.g. after a One UI
 * update breaks a hook), skip all hooks so the tablet stays usable.
 * `adb shell setprop debug.tabqp.safemode 0` turns the guard off.
 */
final class SafeMode {
    private static final long WINDOW_MS = 30_000L;
    private static final int THRESHOLD = 4;
    private static final int MAX_MARKER_BYTES = 4096;

    /** Records this start and returns true when it is the THRESHOLD-th within WINDOW_MS. */
    static boolean isCrashLoop(ApplicationInfo app) {
        if ("0".equals(Util.sysProp("debug.tabqp.safemode"))) return false;
        try {
            if (app == null || app.dataDir == null) return false;
            File marker = new File(app.dataDir, "code_cache/tabqp_boot.log");
            long now = System.currentTimeMillis();
            StringBuilder recent = new StringBuilder();
            int count = 0;
            if (marker.isFile() && marker.length() < MAX_MARKER_BYTES) {
                String text = new String(Files.readAllBytes(marker.toPath()), StandardCharsets.UTF_8);
                for (String line : text.split("\n")) {
                    try {
                        long ts = Long.parseLong(line.trim());
                        if (now >= ts && now - ts <= WINDOW_MS) {
                            recent.append(ts).append('\n');
                            count++;
                        }
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
            recent.append(now).append('\n');
            count++;
            File parent = marker.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            Files.write(marker.toPath(), recent.toString().getBytes(StandardCharsets.UTF_8));
            if (count < THRESHOLD) return false;
            Util.log("SAFE MODE: " + THRESHOLD + "+ SystemUI starts within "
                    + (WINDOW_MS / 1000) + "s; skipping all hooks");
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private SafeMode() {}
}
