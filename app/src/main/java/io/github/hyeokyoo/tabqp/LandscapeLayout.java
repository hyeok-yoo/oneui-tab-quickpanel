package io.github.hyeokyoo.tabqp;

import android.app.AndroidAppHelper;
import android.content.Context;
import android.graphics.Rect;
import android.view.WindowManager;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * The rule that turns the user's 4-column portrait layout into the 8-column landscape one.
 * Model-neutral: {@link LandscapeArranger} feeds it UI items, {@link DefaultLandscape} stored ones.
 *
 *   row 0      : wide buttons (2x1 each, 4 per row)
 *   next rows  : tile box 8xN
 *   last rows  : bars 1xM (vertical, stock size) | media 4xM | small tiles 2 cols
 *
 * Height follows the user's portrait layout: the landscape panel gets the same physical
 * height as the portrait one (capped at the screen bottom). The tile box takes extra rows
 * only up to what its tiles need; the rest goes to the bottom block (taller sliders and
 * media). Anything else is placed first-fit.
 */
final class LandscapeLayout {
    static final int COLS = 8;
    static final int STOCK_BOX_COLS = 10; // stock landscape tile box columns
    static final int BOX_COLS = 8;        // 8 tiles per tile box row, larger tiles
    private static final int BOTTOM_MIN_ROWS = 3;
    private static final int MEDIA_W = 4;
    private static final int WIDE_PER_ROW = 4;

    // Row pitch matching QuickSettingTileGrid (portrait 0.917, landscape 1.05).
    private static final float ROW_PORTRAIT_DP = 76f;
    private static final float ROW_LANDSCAPE_DP = 86f;
    // Panel chrome above the first row (status bar gap + header) and below the last row.
    private static final float CHROME_TOP_DP = 110f;
    private static final float CHROME_BOTTOM_DP = 116f;

    /** One panel item: {@code ref} is the caller's own object, {@code tiles} a tile box's tile count. */
    static final class Item {
        final Object ref;
        final String type;
        final int x, y, w, h, tiles;

        Item(Object ref, String type, int x, int y, int w, int h, int tiles) {
            this.ref = ref; this.type = type; this.x = x; this.y = y; this.w = w; this.h = h; this.tiles = tiles;
        }
    }

    static final class Placed {
        final Item item;
        final int x, y, w, h;

        Placed(Item item, int x, int y, int w, int h) {
            this.item = item; this.x = x; this.y = y; this.w = w; this.h = h;
        }
    }

    static boolean isBox(String type) {
        return "QuickTileBox".equals(type);
    }

    private static boolean isBar(String type) {
        return "BrightBar".equals(type) || "VolumeBar".equals(type)
                || "BrightBarWithTile".equals(type) || "VolumeBarWithTile".equals(type);
    }

    private static boolean isMedia(String type) {
        return "MediaPlayer".equals(type);
    }

    /** Occupancy of the 8-column grid plus the placements made so far. */
    private static final class Grid {
        final List<boolean[]> rows = new ArrayList<>();
        final List<Placed> out = new ArrayList<>();

        boolean free(int px, int py, int pw, int ph) {
            if (px < 0 || px + pw > COLS) return false;
            for (int r = py; r < py + ph && r < rows.size(); r++) {
                for (int c = px; c < px + pw; c++) if (rows.get(r)[c]) return false;
            }
            return true;
        }

        void place(Item it, int px, int py, int pw, int ph) {
            while (rows.size() < py + ph) rows.add(new boolean[COLS]);
            for (int r = py; r < py + ph; r++) for (int c = px; c < px + pw; c++) rows.get(r)[c] = true;
            out.add(new Placed(it, px, py, pw, ph));
        }

        void placeFirstFit(Item it, int pw, int ph) {
            for (int r = 0; ; r++) {
                for (int c = 0; c + pw <= COLS; c++) {
                    if (free(c, r, pw, ph)) {
                        place(it, c, r, pw, ph);
                        return;
                    }
                }
            }
        }

        int height() { return rows.size(); }
    }

    /**
     * Lays the portrait items out on the 8-column landscape grid. Empty tile boxes are
     * dropped (like stock). Returns null if any item could not be placed.
     */
    static List<Placed> layout(List<Item> src) {
        List<Item> sorted = new ArrayList<>(src);
        sorted.sort(Comparator.<Item>comparingInt(i -> i.y).thenComparingInt(i -> i.x));

        List<Item> wide = new ArrayList<>(), boxes = new ArrayList<>(), bars = new ArrayList<>(),
                small = new ArrayList<>(), rest = new ArrayList<>();
        Item media = null;
        int dropped = 0;
        int portraitRows = 0;
        for (Item it : sorted) {
            portraitRows = Math.max(portraitRows, it.y + it.h);
            if (isBox(it.type)) {
                if (it.tiles == 0) dropped++; else boxes.add(it);
            } else if (isBar(it.type)) {
                bars.add(it);
            } else if (isMedia(it.type) && media == null) {
                media = it;
            } else if (it.h == 1 && it.w >= 2) {
                wide.add(it);
            } else if (it.h == 1 && it.w == 1) {
                small.add(it);
            } else {
                rest.add(it);
            }
        }

        // Row budget: wide rows + one row per tile box at least + the bottom block.
        int wideRows = (int) Math.ceil(wide.size() / (double) WIDE_PER_ROW);
        boolean hasBottom = !bars.isEmpty() || media != null || !small.isEmpty();
        int bottomMin = hasBottom ? BOTTOM_MIN_ROWS : 0;
        int total = targetRows(portraitRows, wideRows + boxes.size() + bottomMin);
        int boxBudget = total - wideRows - bottomMin;
        int[] boxRows = new int[boxes.size()];
        int used = 0;
        int boxCols = Prefs.tileBox8Col() ? BOX_COLS : STOCK_BOX_COLS;
        for (int i = 0; i < boxes.size(); i++) {
            int need = Math.max(1, (int) Math.ceil(boxes.get(i).tiles / (double) boxCols));
            int left = boxBudget - used - (boxes.size() - 1 - i);
            boxRows[i] = Math.max(1, hasBottom ? Math.min(need, left) : left);
            used += boxRows[i];
        }
        int bottomRows = hasBottom ? Math.max(BOTTOM_MIN_ROWS, total - wideRows - used) : 0;
        int tallRows = Math.max(bottomRows, BOTTOM_MIN_ROWS);

        Grid g = new Grid();
        for (Item it : wide) g.placeFirstFit(it, Math.min(it.w, COLS), 1);
        for (int i = 0; i < boxes.size(); i++) g.place(boxes.get(i), 0, g.height(), COLS, boxRows[i]);

        // Bottom block, left to right: bars, media, then small tiles filling what is left.
        int by = g.height();
        int cx = 0;
        for (Item it : bars) {
            if (cx >= COLS) {
                rest.add(it);
                continue;
            }
            g.place(it, cx++, by, 1, bottomRows);
        }
        if (media != null) {
            if (cx + MEDIA_W <= COLS) {
                g.place(media, cx, by, MEDIA_W, bottomRows);
                cx += MEDIA_W;
            } else {
                rest.add(media);
            }
        }
        List<Item> overflow = new ArrayList<>();
        for (Item it : small) {
            if (!placeInBlock(g, it, cx, by, bottomRows)) overflow.add(it);
        }
        rest.addAll(0, overflow);
        for (Item it : rest) {
            if (isBar(it.type)) g.placeFirstFit(it, 1, tallRows);
            else if (isMedia(it.type)) g.placeFirstFit(it, MEDIA_W, tallRows);
            else g.placeFirstFit(it, Math.min(it.w, COLS), it.h);
        }

        if (g.out.size() + dropped != src.size()) {
            Util.log("layout size mismatch " + g.out.size() + "+" + dropped + " vs " + src.size());
            return null;
        }
        Util.log("layout " + src.size() + " items, rows=" + g.height());
        return g.out;
    }

    private static boolean placeInBlock(Grid g, Item it, int fromCol, int fromRow, int rows) {
        for (int r = fromRow; r < fromRow + rows; r++) {
            for (int c = fromCol; c < COLS; c++) {
                if (g.free(c, r, 1, 1)) {
                    g.place(it, c, r, 1, 1);
                    return true;
                }
            }
        }
        return false;
    }

    /** Rows the landscape grid should span, from the portrait layout's height. */
    private static int targetRows(int portraitRows, int minRows) {
        Context ctx = AndroidAppHelper.currentApplication();
        if (ctx == null) return minRows;
        float d = ctx.getResources().getDisplayMetrics().density;
        Rect b = ctx.getSystemService(WindowManager.class).getMaximumWindowMetrics().getBounds();
        int screenH = Math.min(b.width(), b.height()); // landscape height
        float rowP = ROW_PORTRAIT_DP * d;
        float rowL = ROW_LANDSCAPE_DP * d;
        int maxRows = (int) Math.floor((screenH - (CHROME_TOP_DP + CHROME_BOTTOM_DP) * d) / rowL);
        int want = Math.round(portraitRows * rowP / rowL);
        int rows = Math.max(minRows, Math.min(want, maxRows));
        Util.log("rows: portrait=" + portraitRows + " rowP=" + rowP + " rowL=" + rowL
                + " max=" + maxRows + " want=" + want + " -> " + rows);
        return rows;
    }

    private LandscapeLayout() {}
}
