package io.github.hyeokyoo.tabqp;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

/**
 * Miniature Galaxy Tab landscape preview that reflects the user's toggles live:
 * dual shade, full-screen background blur, 2-column notifications (+ optional headers),
 * 8-column landscape quick panel, 8-column tile box, and enlarged header/tile sizes.
 */
final class DualShadePreviewView extends View {
    private boolean dualShade = Prefs.Key.DUAL_SHADE.def;
    private boolean fullBlur = Prefs.Key.FULL_BLUR.def;
    private boolean twoColNoti = Prefs.Key.TWO_COL_NOTI.def;
    private boolean twoColHeaders = Prefs.Key.TWO_COL_HEADERS.def;
    private boolean landscape8Col = Prefs.Key.LANDSCAPE_8COL.def;
    private boolean tileBox8Col = Prefs.Key.TILE_BOX_8COL.def;
    private boolean enlargeUi = Prefs.Key.ENLARGE_UI.def;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF screenRect = new RectF();
    private final RectF tmp = new RectF();
    private final Path clipPath = new Path();
    private LinearGradient wallpaperShader;
    private int lastW, lastH;
    private boolean lastNight;

    DualShadePreviewView(Context context) {
        super(context);
        strokePaint.setStyle(Paint.Style.STROKE);
        setLayerType(LAYER_TYPE_SOFTWARE, null); // crisp miniature drop shadows on canvas
    }

    void updateState(boolean dualShade, boolean fullBlur, boolean twoColNoti,
                     boolean twoColHeaders, boolean landscape8Col,
                     boolean tileBox8Col, boolean enlargeUi) {
        this.dualShade = dualShade;
        this.fullBlur = fullBlur;
        this.twoColNoti = twoColNoti;
        this.twoColHeaders = twoColHeaders;
        this.landscape8Col = landscape8Col;
        this.tileBox8Col = tileBox8Col;
        this.enlargeUi = enlargeUi;
        invalidate();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int w = MeasureSpec.getSize(widthMeasureSpec);
        int h = Math.round(w * (1848f / 2960f)); // Galaxy Tab Ultra 16:10 aspect ratio
        setMeasuredDimension(w, Math.max(h, Math.round(dp(160))));
    }

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        boolean night = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        float r = dp(16);
        float inset = dp(1);
        screenRect.set(inset, inset, w - inset, h - inset);

        if (wallpaperShader == null || w != lastW || h != lastH || night != lastNight) {
            int[] colors = night
                    ? new int[]{0xFF1A3A4A, 0xFF2B2447, 0xFF472542}
                    : new int[]{0xFF79C5D9, 0xFFB8A3E3, 0xFFD995C8};
            wallpaperShader = new LinearGradient(0, 0, w, h, colors, new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP);
            lastW = w;
            lastH = h;
            lastNight = night;
        }

        clipPath.reset();
        clipPath.addRoundRect(screenRect, r, r, Path.Direction.CW);
        int save = c.save();
        c.clipPath(clipPath);

        // 1. Wallpaper background
        paint.setShader(wallpaperShader);
        c.drawRect(screenRect, paint);
        paint.setShader(null);

        // Subtle underlying app widgets (visible sharply when full-screen blur is OFF)
        drawUnderlyingContent(c, w, h, night);

        // 2. Full-screen blur wash
        if (dualShade && fullBlur) {
            paint.setColor(night ? 0x7212141C : 0x52EBF2FA);
            c.drawRect(screenRect, paint);
        }

        // 3. Status bar dots (top-right)
        paint.setColor(0xCCFFFFFF);
        float sbY = h * 0.036f;
        c.drawRoundRect(w - dp(24), sbY - dp(2), w - dp(8), sbY + dp(2), dp(2), dp(2), paint);

        // 4. Cards
        float margin = w * 0.022f;
        float top = h * 0.065f;
        float cardR = dp(10);

        if (dualShade) {
            float cardW = (w - 3 * margin) / 2f;
            float leftCardH = h * (twoColNoti ? 0.44f : 0.62f);
            float rightCardH = h * (landscape8Col ? 0.72f : 0.78f);

            // Left notification card
            drawGlassCard(c, margin, top, margin + cardW, top + leftCardH, cardR, night);
            drawNotiCardContent(c, margin, top, cardW, leftCardH, night);

            // Right quick panel card
            float rx = margin * 2 + cardW;
            drawGlassCard(c, rx, top, rx + cardW, top + rightCardH, cardR, night);
            drawQsCardContent(c, rx, top, cardW, rightCardH, night, landscape8Col);
        } else {
            // Stock single pop-over card on right
            float cardW = landscape8Col ? (w - 3 * margin) / 2f : w * 0.34f;
            float cardH = h * 0.74f;
            float rx = w - margin - cardW;
            drawGlassCard(c, rx, top, rx + cardW, top + cardH, cardR, night);
            drawQsCardContent(c, rx, top, cardW, cardH, night, landscape8Col);
        }

        c.restoreToCount(save);

        // Outer tablet frame hairline
        strokePaint.setStrokeWidth(dp(1));
        strokePaint.setColor(night ? 0x33FFFFFF : 0x22000000);
        c.drawRoundRect(screenRect, r, r, strokePaint);
    }

    private void drawUnderlyingContent(Canvas c, int w, int h, boolean night) {
        int appCard = fullBlur && dualShade
                ? (night ? 0x16FFFFFF : 0x22FFFFFF)
                : (night ? 0x45FFFFFF : 0x55FFFFFF);
        paint.setColor(appCard);
        float bw = w * 0.14f;
        float bh = h * 0.16f;
        float y = h * 0.76f;
        for (int i = 0; i < 4; i++) {
            float x = w * 0.06f + i * (bw + w * 0.03f);
            tmp.set(x, y, x + bw, y + bh);
            c.drawRoundRect(tmp, dp(6), dp(6), paint);
        }
    }

    private void drawGlassCard(Canvas c, float l, float t, float r, float b, float radius, boolean night) {
        tmp.set(l, t, r, b);
        shadowPaint.setColor(0x00000000);
        shadowPaint.setShadowLayer(dp(7), 0, dp(2.5f), night ? 0x55000000 : 0x33000000);
        c.drawRoundRect(tmp, radius, radius, shadowPaint);

        paint.setColor(night ? 0x7A242834 : 0x62FFFFFF);
        c.drawRoundRect(tmp, radius, radius, paint);

        strokePaint.setStrokeWidth(dp(0.8f));
        strokePaint.setColor(night ? 0x38FFFFFF : 0x66FFFFFF);
        c.drawRoundRect(tmp, radius, radius, strokePaint);
    }

    private void drawNotiCardContent(Canvas c, float x, float y, float w, float h, boolean night) {
        float pad = w * 0.06f;
        float headerY = y + h * 0.12f;

        // Clock + date block (top-left)
        paint.setColor(0xEEFFFFFF);
        c.drawRoundRect(x + pad, headerY, x + pad + w * 0.20f, headerY + dp(7), dp(3), dp(3), paint);
        paint.setColor(0xA6FFFFFF);
        c.drawRoundRect(x + pad + w * 0.22f, headerY + dp(2), x + pad + w * 0.36f, headerY + dp(6), dp(2), dp(2), paint);

        // Two pill buttons (top-right)
        paint.setColor(0x3DFFFFFF);
        float pillH = dp(6.5f);
        float pillW = w * 0.13f;
        c.drawRoundRect(x + w - pad - pillW, headerY, x + w - pad, headerY + pillH, pillH / 2f, pillH / 2f, paint);
        c.drawRoundRect(x + w - pad - pillW * 2.18f, headerY, x + w - pad - pillW * 1.18f, headerY + pillH, pillH / 2f, pillH / 2f, paint);

        float contentTop = headerY + dp(14);
        int rowFill = night ? 0xCC1E2430 : 0xDDFFFFFF;
        int rowAccent = night ? 0x66FFFFFF : 0x38000000;

        if (twoColNoti) {
            float gap = w * 0.035f;
            float colW = (w - 2 * pad - gap) / 2f;
            if (twoColHeaders) {
                paint.setColor(0xB3FFFFFF);
                c.drawRoundRect(x + pad + dp(2), contentTop - dp(3), x + pad + colW * 0.38f, contentTop, dp(1.5f), dp(1.5f), paint);
                c.drawRoundRect(x + pad + colW + gap + dp(2), contentTop - dp(3), x + pad + colW + gap + colW * 0.42f, contentTop, dp(1.5f), dp(1.5f), paint);
                contentTop += dp(4.5f);
            }
            float rowH = dp(12);
            float rowGap = dp(4);
            // Left column: 3 priority notifications
            for (int i = 0; i < 3; i++) {
                float ry = contentTop + i * (rowH + rowGap);
                if (ry + rowH > y + h - pad * 0.7f) break;
                drawMiniNotiRow(c, x + pad, ry, colW, rowH, rowFill, rowAccent);
            }
            // Right column: 2 ongoing/silent notifications
            for (int i = 0; i < 2; i++) {
                float ry = contentTop + i * (rowH + rowGap);
                if (ry + rowH > y + h - pad * 0.7f) break;
                drawMiniNotiRow(c, x + pad + colW + gap, ry, colW, rowH, rowFill, rowAccent);
            }
        } else {
            float rowW = w - 2 * pad;
            float rowH = dp(12);
            float rowGap = dp(4.5f);
            for (int i = 0; i < 4; i++) {
                float ry = contentTop + i * (rowH + rowGap);
                if (ry + rowH > y + h - pad * 0.7f) break;
                drawMiniNotiRow(c, x + pad, ry, rowW, rowH, rowFill, rowAccent);
            }
        }
    }

    private void drawMiniNotiRow(Canvas c, float x, float y, float w, float h, int bg, int fg) {
        paint.setColor(bg);
        c.drawRoundRect(x, y, x + w, y + h, dp(5), dp(5), paint);
        paint.setColor(0xFF387AFF);
        float iconR = h * 0.28f;
        c.drawCircle(x + dp(5) + iconR, y + h / 2f, iconR, paint);
        paint.setColor(fg);
        float tx = x + dp(8) + iconR * 2;
        c.drawRoundRect(tx, y + h * 0.28f, tx + (w - (tx - x)) * 0.65f, y + h * 0.48f, dp(1.5f), dp(1.5f), paint);
        paint.setColor((fg & 0x00FFFFFF) | 0x26000000);
        c.drawRoundRect(tx, y + h * 0.58f, tx + (w - (tx - x)) * 0.45f, y + h * 0.74f, dp(1.5f), dp(1.5f), paint);
    }

    private void drawQsCardContent(Canvas c, float x, float y, float w, float h, boolean night, boolean is8Col) {
        float pad = w * 0.065f;
        float topY = y + h * 0.065f;

        // Header action icons (top-right)
        float iconR = dp(enlargeUi ? 3.2f : 2.4f);
        paint.setColor(0xEEFFFFFF);
        for (int i = 0; i < 4; i++) {
            float cx = x + w - pad - iconR - i * (iconR * 2.9f);
            c.drawCircle(cx, topY + iconR, iconR, paint);
        }

        float gridX = x + pad;
        float gridW = w - 2 * pad;
        float curY = topY + dp(enlargeUi ? 13 : 11);
        float gap = dp(3.5f);

        int tileBg = night ? 0x4DFFFFFF : 0x55FFFFFF;
        int tileOn = 0xE6FFFFFF;

        if (is8Col) {
            // Row 0: 4 wide pills (2x1 each)
            float pillW = (gridW - 3 * gap) / 4f;
            float pillH = dp(11);
            for (int i = 0; i < 4; i++) {
                float px = gridX + i * (pillW + gap);
                paint.setColor(i < 2 ? tileOn : tileBg);
                c.drawRoundRect(px, curY, px + pillW, curY + pillH, pillH / 2f, pillH / 2f, paint);
            }
            curY += pillH + gap * 1.2f;

            // Middle: Tile box (8 or 10 cols x 3 rows)
            int cols = tileBox8Col ? 8 : 10;
            int rows = 3;
            float boxH = h * 0.40f;
            paint.setColor(night ? 0x2BFFFFFF : 0x33FFFFFF);
            c.drawRoundRect(gridX, curY, gridX + gridW, curY + boxH, dp(8), dp(8), paint);

            float cellW = (gridW - dp(8)) / cols;
            float cellH = (boxH - dp(8)) / rows;
            float dotR = Math.min(cellW, cellH) * (enlargeUi ? 0.36f : 0.30f);
            for (int r = 0; r < rows; r++) {
                for (int col = 0; col < cols; col++) {
                    float cx = gridX + dp(4) + (col + 0.5f) * cellW;
                    float cy = curY + dp(4) + (r + 0.5f) * cellH;
                    paint.setColor((r == 0 && col < 3) || (r == 1 && col == 1) ? tileOn : tileBg);
                    c.drawCircle(cx, cy, dotR, paint);
                }
            }
            curY += boxH + gap * 1.3f;

            // Bottom block: 2 vertical sliders | media player | 2x2 small tiles
            float bottomH = Math.max(dp(22), y + h - pad - curY);
            float colUnit = (gridW - 7 * gap) / 8f;

            // Brightness & Volume vertical sliders
            for (int s = 0; s < 2; s++) {
                float sx = gridX + s * (colUnit + gap);
                paint.setColor(tileBg);
                c.drawRoundRect(sx, curY, sx + colUnit, curY + bottomH, colUnit / 2f, colUnit / 2f, paint);
                float fillTop = curY + bottomH * (s == 0 ? 0.35f : 0.55f);
                paint.setColor(tileOn);
                c.drawRoundRect(sx, fillTop, sx + colUnit, curY + bottomH, colUnit / 2f, colUnit / 2f, paint);
            }

            // Media player (4 cols)
            float mx = gridX + 2 * (colUnit + gap);
            float mw = colUnit * 4 + gap * 3;
            paint.setColor(tileBg);
            c.drawRoundRect(mx, curY, mx + mw, curY + bottomH * 0.62f, dp(7), dp(7), paint);

            // Small round tiles (2 cols x 2 rows)
            float tx = mx + mw + gap;
            float smR = Math.min(colUnit, (bottomH - gap) / 2f) * 0.44f;
            for (int r = 0; r < 2; r++) {
                for (int col = 0; col < 2; col++) {
                    float cx = tx + col * (colUnit + gap) + colUnit / 2f;
                    float cy = curY + r * (bottomH / 2f) + bottomH / 4f;
                    paint.setColor(tileBg);
                    c.drawCircle(cx, cy, smR, paint);
                }
            }
        } else {
            // Stock 4-column layout preview
            float pillW = (gridW - gap) / 2f;
            float pillH = dp(11);
            for (int i = 0; i < 2; i++) {
                paint.setColor(tileOn);
                c.drawRoundRect(gridX + i * (pillW + gap), curY, gridX + i * (pillW + gap) + pillW, curY + pillH, pillH / 2f, pillH / 2f, paint);
            }
            curY += pillH + gap * 1.4f;

            float boxH = h * 0.34f;
            paint.setColor(night ? 0x2BFFFFFF : 0x33FFFFFF);
            c.drawRoundRect(gridX, curY, gridX + gridW, curY + boxH, dp(8), dp(8), paint);
            float cellW = (gridW - dp(8)) / 4f;
            float cellH = (boxH - dp(8)) / 3f;
            float dotR = Math.min(cellW, cellH) * 0.33f;
            for (int r = 0; r < 3; r++) {
                for (int col = 0; col < 4; col++) {
                    paint.setColor(r == 0 && col < 2 ? tileOn : tileBg);
                    c.drawCircle(gridX + dp(4) + (col + 0.5f) * cellW, curY + dp(4) + (r + 0.5f) * cellH, dotR, paint);
                }
            }
            curY += boxH + gap * 1.4f;

            // Horizontal sliders
            for (int s = 0; s < 2; s++) {
                paint.setColor(tileBg);
                c.drawRoundRect(gridX, curY, gridX + gridW, curY + dp(9), dp(4.5f), dp(4.5f), paint);
                paint.setColor(tileOn);
                c.drawRoundRect(gridX, curY, gridX + gridW * (s == 0 ? 0.65f : 0.45f), curY + dp(9), dp(4.5f), dp(4.5f), paint);
                curY += dp(9) + gap * 1.2f;
            }
        }
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }
}
