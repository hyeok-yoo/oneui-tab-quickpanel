package io.github.hyeokyoo.tabqp;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * Fixes a stock One UI SpannableGrid height-calculation bug exposed by vertical multi-row
 * sliders (BrightBar / VolumeBar, spanHeight >= 2) placed beside shorter items:
 *
 * SpannableGrid computes per-endRow height deltas (placeable.height - spanHeight * cellHeight)
 * in a map keyed by endRow = spanY + spanHeight. Compact tiles with expandedSpanHeight == -1
 * (1x1 tiles, compact MediaPlayer) produce negative deltas at intermediate endRows (e.g. row 4, 5).
 * Row start offsets iArr[y] only sum deltas for endRow <= y, so a vertical bar starting at row 3
 * still spans down to iArr[3] + 3 * cellHeight — yet SpannableGrid's total layout height sums ALL
 * map entries, subtracting those negative intermediate deltas and making the grid ~120px shorter
 * than the bars inside it. That causes BottomBanner to overlap the sliders and clips the bottom
 * of the sliders when BottomBanner is absent.
 *
 * Here we hook MeasureScope.layout$default (stable Jetpack Compose API, no synthetic class names)
 * and ensure SpannableGrid's reported height is at least max(rowY[row] + placeable.height) across
 * all placed grid items.
 */
final class GridHeightFix {
    private static final String MEASURE_SCOPE = "androidx.compose.ui.layout.MeasureScope";
    private static final String PLACEABLE = "androidx.compose.ui.layout.Placeable";
    private static final String CELL_DATA =
            "com.android.systemui.samsung.quicksetting.ui.base.spannablegrid.SpannableGridCellData";
    private static final String SPANNABLE_PREFIX =
            "com.android.systemui.samsung.quicksetting.ui.base.spannablegrid.SpannableGridKt$";
    private static final int COMPOSE_MAX_DIM = 16_777_215;

    private static Class<?> cellDataClass;
    private static Field fSpanOffset, fSpanSize, fPlaceableHeight;
    private static volatile Class<?> cachedBlockClass;
    private static volatile Field[] cachedListFields;
    private static volatile Field cachedRowYField;
    private static volatile boolean logged;

    static void install(ClassLoader cl) {
        Class<?> measureScope = XposedHelpers.findClass(MEASURE_SCOPE, cl);
        Class<?> placeable = XposedHelpers.findClass(PLACEABLE, cl);
        cellDataClass = XposedHelpers.findClass(CELL_DATA, cl);
        fSpanOffset = XposedHelpers.findField(cellDataClass, "spanOffset");
        fSpanSize = XposedHelpers.findField(cellDataClass, "spanSize");
        fPlaceableHeight = XposedHelpers.findField(placeable, "height");

        int hooked = 0;
        for (Method m : measureScope.getDeclaredMethods()) {
            if (!Modifier.isStatic(m.getModifiers()) || !"layout$default".equals(m.getName())) continue;
            Class<?>[] p = m.getParameterTypes();
            if (p.length < 7 || p[1] != int.class || p[2] != int.class) continue;
            final int blockIdx = p.length - 3;
            XposedBridge.hookMethod(m, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    Object block = param.args[blockIdx];
                    if (block == null) return;
                    if (!block.getClass().getName().startsWith(SPANNABLE_PREFIX)) return;
                    try {
                        int origH = (Integer) param.args[2];
                        int needed = computeMaxBottom(block, origH);
                        if (needed > origH && needed <= COMPOSE_MAX_DIM) {
                            param.args[2] = needed;
                            if (!logged) {
                                logged = true;
                                Util.log("grid height fix active: " + origH + " -> " + needed);
                            }
                        }
                    } catch (Throwable t) {
                        Util.log("grid height fix error: " + t);
                    }
                }
            });
            hooked++;
        }
        Util.log("grid height fix installed on " + hooked + " MeasureScope.layout$default methods");
    }

    private static int computeMaxBottom(Object block, int currentH) throws IllegalAccessException {
        Class<?> cls = block.getClass();
        if (cls != cachedBlockClass) {
            List<Field> lists = new ArrayList<>();
            Field rowY = null;
            for (Field f : cls.getDeclaredFields()) {
                f.setAccessible(true);
                Class<?> ft = f.getType();
                if (List.class.isAssignableFrom(ft)) {
                    lists.add(f);
                } else if (ft == int[].class && rowY == null) {
                    rowY = f;
                }
            }
            cachedListFields = lists.toArray(new Field[0]);
            cachedRowYField = rowY;
            cachedBlockClass = cls;
        }
        Field rowYField = cachedRowYField;
        Field[] listFields = cachedListFields;
        if (rowYField == null || listFields == null || listFields.length == 0) return currentH;
        int[] rowY = (int[]) rowYField.get(block);
        if (rowY == null || rowY.length == 0) return currentH;

        int maxBottom = currentH;
        for (Field lf : listFields) {
            List<?> list = (List<?>) lf.get(block);
            if (list == null || list.isEmpty()) continue;
            boolean matchedAny = false;
            for (int i = 0; i < list.size(); i++) {
                Object item = list.get(i);
                if (item == null) continue;
                Object pd = XposedHelpers.callMethod(item, "getParentData");
                if (!cellDataClass.isInstance(pd)) {
                    if (!matchedAny) break; // not the tile placeables list (e.g. a11y cells)
                    continue;
                }
                matchedAny = true;
                long off = fSpanOffset.getLong(pd);
                long size = fSpanSize.getLong(pd);
                int col = (int) (off >> 32);
                int row = (int) (off & 0xFFFFFFFFL);
                int spanH = (int) (size & 0xFFFFFFFFL);
                if (col < 0 || row < 0 || row >= rowY.length || row + spanH > rowY.length) continue;
                int h = fPlaceableHeight.getInt(item);
                int bottom = rowY[row] + h;
                if (bottom > maxBottom) maxBottom = bottom;
            }
            if (matchedAny) break;
        }
        return maxBottom;
    }

    private GridHeightFix() {}
}
