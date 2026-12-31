package io.github.hyeokyoo.tabqp;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.EnumMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import io.github.hyeokyoo.tabqp.Prefs.Key;

/**
 * Native One UI tablet-optimized settings screen for Tab Quick Panel.
 *
 * Uses a two-pane split layout on wide screens (>= 820dp: sticky hero + live miniature
 * preview on the left, grouped One UI preference cards on the right) and adapts cleanly
 * to a centered single column in portrait. Persists settings via LSPosed/Vector's
 * xposedsharedprefs (MODE_WORLD_READABLE with xposedsharedprefs=true).
 */
public final class SettingsActivity extends Activity {
    private static final int WIDE_THRESHOLD_DP = 820;
    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;
    private static final String STATE_PENDING_RESTART = "pending_restart";

    private SharedPreferences prefs;
    private boolean moduleActive;
    private boolean pendingRestart;

    // Rebuilt by buildContent() on every configuration change.
    private DualShadePreviewView preview;
    private TextView restartBanner;
    private TextView restartBtn;
    private LinearLayout masterCard;
    private TextView masterLabel;
    private Switch masterSwitch;
    private final Map<Key, SwitchRow> rows = new EnumMap<>(Key.class);

    private boolean isNight;
    private int cBg, cCard, cCardStroke, cDivider, cTextPrimary, cTextSecondary, cAccent;
    private int cBadgeOkBg, cBadgeOkFg, cBadgeWarnFg;
    private int cTrackOff, cThumbOn, cThumbOff;

    private static final class SwitchRow {
        final View container;
        final Switch toggle;

        SwitchRow(View container, Switch toggle) {
            this.container = container;
            this.toggle = toggle;
        }
    }

    // --- lifecycle -----------------------------------------------------------

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (savedInstanceState != null) {
            pendingRestart = savedInstanceState.getBoolean(STATE_PENDING_RESTART, false);
        }
        initPrefs();
        rebuild();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean(STATE_PENDING_RESTART, pendingRestart);
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        rebuild();
    }

    private void rebuild() {
        initColors();
        buildContent();
        applySystemBars();
    }

    // --- preferences file --------------------------------------------------------

    @SuppressWarnings("deprecation")
    private void initPrefs() {
        try {
            prefs = getSharedPreferences(Prefs.NAME, Context.MODE_WORLD_READABLE);
            moduleActive = true;
        } catch (Throwable e) {
            // Vector can stop bypassing ContextImpl.checkMode in the module process after the
            // scope or module is toggled, while still redirecting the prefs dir to its shared
            // location. A redirected dir means the module is loaded; keep the file readable
            // for SystemUI ourselves. Otherwise the module is genuinely inactive.
            prefs = getSharedPreferences(Prefs.NAME, Context.MODE_PRIVATE);
            moduleActive = isPrefsDirRedirected();
            if (moduleActive) {
                makePrefsReadable();
                prefs.registerOnSharedPreferenceChangeListener(readableKeeper);
            }
        }
    }

    // Held as a field: SharedPreferences keeps listeners only weakly.
    private final SharedPreferences.OnSharedPreferenceChangeListener readableKeeper =
            (p, k) -> makePrefsReadable();

    private File prefsFile() throws ReflectiveOperationException {
        // Context#getSharedPreferencesPath is hidden but unrestricted (public hidden API).
        return (File) Context.class.getMethod("getSharedPreferencesPath", String.class)
                .invoke(this, Prefs.NAME);
    }

    private boolean isPrefsDirRedirected() {
        try {
            return !prefsFile().getCanonicalPath().startsWith(getDataDir().getCanonicalPath());
        } catch (Throwable t) {
            return false;
        }
    }

    private void makePrefsReadable() {
        try {
            File f = prefsFile();
            File dir = f.getParentFile();
            if (dir != null) {
                dir.setReadable(true, false);
                dir.setExecutable(true, false);
            }
            if (f.exists()) f.setReadable(true, false);
        } catch (Throwable ignored) {
        }
    }

    private boolean isOn(Key k) {
        return prefs.getBoolean(k.key, k.def);
    }

    /** True when every switch this one depends on is on. */
    private boolean isAvailable(Key k) {
        for (Key p = k.parent; p != null; p = p.parent) {
            if (!isOn(p)) return false;
        }
        return true;
    }

    private void toggle(Key k, Switch sw) {
        boolean next = !sw.isChecked();
        sw.setChecked(next);
        prefs.edit().putBoolean(k.key, next).commit();
        if (k.restart) pendingRestart = true;
        syncUiState();
    }

    // --- theme ---------------------------------------------------------------

    private void initColors() {
        isNight = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        cBg = isNight ? 0xFF010101 : 0xFFF6F6F8;
        cCard = isNight ? 0xFF17171A : 0xFFFFFFFF;
        cCardStroke = isNight ? 0xFF242429 : 0xFFEAEAEF;
        cDivider = isNight ? 0xFF28282E : 0xFFECECF0;
        cTextPrimary = isNight ? 0xFFFAFAFC : 0xFF0A0A0D;
        cTextSecondary = isNight ? 0xFF9898A0 : 0xFF63636B;
        cAccent = isNight ? 0xFF4C8DFF : 0xFF387AFF;
        cBadgeOkBg = isNight ? 0x264C8DFF : 0x1A387AFF;
        cBadgeOkFg = isNight ? 0xFF7FB0FF : 0xFF2264E5;
        cBadgeWarnFg = isNight ? 0xFFFBBF24 : 0xFFB45309;
        cTrackOff = isNight ? 0xFF3A3A42 : 0xFFD2D2DA;
        cThumbOn = 0xFFFFFFFF;
        cThumbOff = isNight ? 0xFFDCDCE2 : 0xFFFFFFFF;
    }

    /** Must run after setContentView() so PhoneWindow's DecorView is already installed. */
    private void applySystemBars() {
        try {
            Window w = getWindow();
            w.setDecorFitsSystemWindows(false);
            w.setStatusBarColor(Color.TRANSPARENT);
            w.setNavigationBarColor(Color.TRANSPARENT);
            WindowInsetsController ctrl = w.getInsetsController();
            if (ctrl != null) {
                int lightFlags = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                        | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                ctrl.setSystemBarsAppearance(isNight ? 0 : lightFlags, lightFlags);
            }
        } catch (Throwable ignored) {
        }
    }

    // --- layout --------------------------------------------------------------

    private void buildContent() {
        rows.clear();
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(cBg);
        boolean wide = getResources().getConfiguration().screenWidthDp >= WIDE_THRESHOLD_DP;
        root.addView(wide ? buildTwoPane() : buildSinglePane(), new FrameLayout.LayoutParams(MATCH, MATCH));
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            android.graphics.Insets sys = insets.getInsets(
                    WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            v.setPadding(sys.left, sys.top, sys.right, sys.bottom);
            return insets;
        });
        setContentView(root);
        syncUiState();
    }

    private View buildTwoPane() {
        // Left sticky pane: hero + live preview + status.
        LinearLayout leftCol = vbox();
        leftCol.addView(buildHeroHeader());
        leftCol.addView(spacer(16));
        leftCol.addView(buildPreviewCard());
        leftCol.addView(spacer(14));
        leftCol.addView(buildStatusCard());
        LinearLayout.LayoutParams leftLp = new LinearLayout.LayoutParams(dp(400), MATCH);
        leftLp.rightMargin = dp(24);

        // Right scrollable pane: grouped One UI settings cards.
        LinearLayout rightCol = vbox();
        rightCol.setPadding(0, dp(4), 0, dp(24));
        addPreferenceSections(rightCol);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(dp(28), dp(20), dp(28), dp(20));
        row.addView(scroll(leftCol), leftLp);
        row.addView(scroll(rightCol), new LinearLayout.LayoutParams(0, MATCH, 1f));

        FrameLayout outer = new FrameLayout(this);
        outer.addView(row, new FrameLayout.LayoutParams(cappedWidth(1240), MATCH, Gravity.CENTER_HORIZONTAL));
        return outer;
    }

    private View buildSinglePane() {
        LinearLayout col = vbox();
        col.setPadding(dp(20), dp(16), dp(20), dp(28));
        col.addView(buildHeroHeader());
        col.addView(spacer(14));
        col.addView(buildPreviewCard());
        col.addView(spacer(14));
        col.addView(buildStatusCard());
        col.addView(spacer(18));
        addPreferenceSections(col);

        FrameLayout center = new FrameLayout(this);
        center.addView(col, new FrameLayout.LayoutParams(cappedWidth(640), WRAP, Gravity.CENTER_HORIZONTAL));
        return scroll(center);
    }

    private int cappedWidth(int maxDp) {
        return Math.min(getResources().getDisplayMetrics().widthPixels, dp(maxDp));
    }

    private ScrollView scroll(View content) {
        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipToPadding(false);
        scroll.addView(content, new FrameLayout.LayoutParams(MATCH, WRAP));
        return scroll;
    }

    private View buildHeroHeader() {
        TextView ver = text(0, cBadgeOkFg, 11.5f, 600);
        ver.setText("v" + versionName());
        ver.setPadding(dp(8), dp(3), dp(8), dp(3));
        ver.setBackground(pillDrawable(cBadgeOkBg, 100));
        LinearLayout.LayoutParams verLp = new LinearLayout.LayoutParams(WRAP, WRAP);
        verLp.leftMargin = dp(8);
        LinearLayout titleLine = hbox();
        titleLine.addView(text(R.string.app_name, cTextPrimary, 23f, 700));
        titleLine.addView(ver, verLp);

        TextView sub = text(R.string.settings_subtitle, cTextSecondary, 13f, 400);
        sub.setPadding(0, dp(2), 0, 0);
        LinearLayout titles = vbox();
        titles.addView(titleLine);
        titles.addView(sub);

        LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(dp(48), dp(48));
        badgeLp.rightMargin = dp(14);
        LinearLayout box = hbox();
        box.setPadding(dp(4), dp(4), dp(4), dp(2));
        box.addView(buildAppBadge(), badgeLp);
        box.addView(titles, new LinearLayout.LayoutParams(0, WRAP, 1f));
        return box;
    }

    /** Miniature dual-card icon badge. */
    private View buildAppBadge() {
        View left = new View(this);
        left.setBackground(pillDrawable(0xCCFFFFFF, 4));
        LinearLayout.LayoutParams leftLp = new LinearLayout.LayoutParams(0, dp(16), 1f);
        leftLp.rightMargin = dp(4);
        leftLp.gravity = Gravity.TOP;
        View right = new View(this);
        right.setBackground(pillDrawable(0xFFFFFFFF, 4));
        LinearLayout.LayoutParams rightLp = new LinearLayout.LayoutParams(0, dp(24), 1f);
        rightLp.gravity = Gravity.TOP;

        LinearLayout cards = new LinearLayout(this);
        cards.setOrientation(LinearLayout.HORIZONTAL);
        cards.setGravity(Gravity.CENTER);
        cards.setPadding(dp(8), dp(11), dp(8), dp(11));
        cards.addView(left, leftLp);
        cards.addView(right, rightLp);

        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{0xFF387AFF, 0xFF6B5CE7});
        bg.setCornerRadius(dp(15));
        FrameLayout badge = new FrameLayout(this);
        badge.setBackground(bg);
        badge.addView(cards, new FrameLayout.LayoutParams(MATCH, MATCH));
        return badge;
    }

    private View buildPreviewCard() {
        LinearLayout capRow = hbox();
        capRow.setPadding(dp(4), 0, dp(4), dp(10));
        capRow.addView(text(R.string.preview_title, cTextPrimary, 14f, 600), new LinearLayout.LayoutParams(0, WRAP, 1f));
        capRow.addView(text(R.string.preview_ratio, cTextSecondary, 11.5f, 400));

        preview = new DualShadePreviewView(this);
        LinearLayout card = makeCard();
        card.setPadding(dp(14), dp(14), dp(14), dp(14));
        card.addView(capRow);
        card.addView(preview, new LinearLayout.LayoutParams(MATCH, WRAP));
        return card;
    }

    private View buildStatusCard() {
        int statusColor = moduleActive ? cBadgeOkFg : cBadgeWarnFg;
        View dot = new View(this);
        dot.setBackground(pillDrawable(statusColor, 100));
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(dp(9), dp(9));
        dotLp.rightMargin = dp(10);
        LinearLayout top = hbox();
        top.addView(dot, dotLp);
        top.addView(text(moduleActive ? R.string.status_active_title : R.string.status_inactive_title,
                statusColor, 14.5f, 600));

        TextView desc = text(moduleActive ? R.string.status_active_desc : R.string.status_inactive_desc,
                cTextSecondary, 12.5f, 400);
        desc.setLineSpacing(dp(2), 1f);
        desc.setPadding(0, dp(6), 0, 0);

        restartBanner = text(R.string.restart_needed_banner, cBadgeOkFg, 12.5f, 500);
        restartBanner.setPadding(dp(12), dp(9), dp(12), dp(9));
        restartBanner.setBackground(pillDrawable(cBadgeOkBg, 12));

        restartBtn = text(R.string.action_restart_systemui, cTextPrimary, 14f, 600);
        restartBtn.setGravity(Gravity.CENTER);
        restartBtn.setPadding(dp(16), dp(12), dp(16), dp(12));
        restartBtn.setClickable(true);
        restartBtn.setFocusable(true);
        restartBtn.setOnClickListener(v -> confirmRestartSystemUi());

        LinearLayout card = makeCard();
        card.setPadding(dp(18), dp(16), dp(18), dp(16));
        card.addView(top);
        card.addView(desc);
        card.addView(restartBanner, fillWithTopMargin(12));
        card.addView(restartBtn, fillWithTopMargin(12));
        return card;
    }

    private LinearLayout.LayoutParams fillWithTopMargin(float topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH, WRAP);
        lp.topMargin = dp(topDp);
        return lp;
    }

    /** One UI master switch banner. */
    private View buildMasterSwitchCard() {
        masterLabel = text(0, cTextPrimary, 17f, 600);
        masterSwitch = createOneUiSwitch(Key.ENABLED);
        masterCard = hbox();
        masterCard.setPadding(dp(22), dp(18), dp(20), dp(18));
        masterCard.setMinimumHeight(dp(64));
        masterCard.setClickable(true);
        masterCard.setFocusable(true);
        masterCard.addView(masterLabel, new LinearLayout.LayoutParams(0, WRAP, 1f));
        masterCard.addView(masterSwitch, new LinearLayout.LayoutParams(WRAP, WRAP));
        masterCard.setOnClickListener(v -> toggle(Key.ENABLED, masterSwitch));
        return masterCard;
    }

    private void addPreferenceSections(LinearLayout parent) {
        parent.addView(buildMasterSwitchCard());
        parent.addView(spacer(18));

        LinearLayout layout = addSection(parent, R.string.sec_layout);
        addSwitchRow(layout, Key.DUAL_SHADE, R.string.pref_dual_shade_title, R.string.pref_dual_shade_desc);
        layout.addView(divider());
        addSwitchRow(layout, Key.FULL_BLUR, R.string.pref_full_blur_title, R.string.pref_full_blur_desc);
        parent.addView(spacer(18));

        LinearLayout notifications = addSection(parent, R.string.sec_notifications);
        addSwitchRow(notifications, Key.TWO_COL_NOTI, R.string.pref_two_col_title, R.string.pref_two_col_desc);
        notifications.addView(divider());
        addSwitchRow(notifications, Key.TWO_COL_HEADERS,
                R.string.pref_two_col_headers_title, R.string.pref_two_col_headers_desc);
        parent.addView(spacer(18));

        LinearLayout quickPanel = addSection(parent, R.string.sec_quick_panel);
        addSwitchRow(quickPanel, Key.LANDSCAPE_8COL, R.string.pref_land_8col_title, R.string.pref_land_8col_desc);
        quickPanel.addView(divider());
        addSwitchRow(quickPanel, Key.TILE_BOX_8COL, R.string.pref_tilebox_8col_title, R.string.pref_tilebox_8col_desc);
        quickPanel.addView(divider());
        addSwitchRow(quickPanel, Key.ENLARGE_UI, R.string.pref_enlarge_ui_title, R.string.pref_enlarge_ui_desc);
        quickPanel.addView(divider());
        addSwitchRow(quickPanel, Key.KEEP_MEDIA_SIZE,
                R.string.pref_keep_media_title, R.string.pref_keep_media_desc);
        parent.addView(spacer(18));

        LinearLayout safety = addSection(parent, R.string.sec_safety);
        addSwitchRow(safety, Key.SAFE_MODE_GUARD, R.string.pref_safe_mode_title, R.string.pref_safe_mode_desc);
        safety.addView(divider());
        addTextRow(safety, R.string.pref_reset_title, R.string.pref_reset_desc, this::confirmReset);
        safety.addView(divider());
        addTextRow(safety, R.string.pref_compat_title, R.string.pref_compat_desc, null);
    }

    /** Adds a section header and its card to {@code parent}; returns the card. */
    private LinearLayout addSection(LinearLayout parent, int titleRes) {
        TextView header = text(titleRes, cTextSecondary, 13f, 600);
        header.setPadding(dp(18), dp(2), dp(18), dp(8));
        LinearLayout card = makeCard();
        parent.addView(header);
        parent.addView(card);
        return card;
    }

    private LinearLayout makeCard() {
        LinearLayout card = vbox();
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(cCard);
        bg.setCornerRadius(dp(24));
        bg.setStroke(dp(0.7f), cCardStroke);
        card.setBackground(bg);
        card.setClipToOutline(true);
        return card;
    }

    private View divider() {
        View d = new View(this);
        d.setBackgroundColor(cDivider);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH, Math.max(1, dp(0.75f)));
        lp.leftMargin = dp(20);
        lp.rightMargin = dp(20);
        d.setLayoutParams(lp);
        return d;
    }

    private void addSwitchRow(LinearLayout card, Key key, int titleRes, int summaryRes) {
        // "Restart" / "Live" badge next to the title.
        TextView tag = text(key.restart ? R.string.badge_restart : R.string.badge_live,
                key.restart ? cTextSecondary : cBadgeOkFg, 10.5f, 600);
        tag.setPadding(dp(6), dp(2), dp(6), dp(2));
        tag.setBackground(pillDrawable(key.restart ? (isNight ? 0x22FFFFFF : 0x12000000) : cBadgeOkBg, 100));
        LinearLayout.LayoutParams tagLp = new LinearLayout.LayoutParams(WRAP, WRAP);
        tagLp.leftMargin = dp(8);
        LinearLayout titleRow = hbox();
        titleRow.addView(text(titleRes, cTextPrimary, 15.5f, 500));
        titleRow.addView(tag, tagLp);

        TextView summary = text(summaryRes, cTextSecondary, 12.5f, 400);
        summary.setLineSpacing(dp(2), 1f);
        summary.setPadding(0, dp(3), dp(14), 0);
        LinearLayout textCol = vbox();
        textCol.addView(titleRow);
        textCol.addView(summary);

        Switch sw = createOneUiSwitch(key);
        LinearLayout row = hbox();
        row.setPadding(dp(20), dp(15), dp(18), dp(15));
        row.setMinimumHeight(dp(64));
        applyRipple(row);
        row.addView(textCol, new LinearLayout.LayoutParams(0, WRAP, 1f));
        row.addView(sw, new LinearLayout.LayoutParams(WRAP, WRAP));
        row.setOnClickListener(v -> {
            if (row.isEnabled()) toggle(key, sw);
        });
        card.addView(row, new LinearLayout.LayoutParams(MATCH, WRAP));
        rows.put(key, new SwitchRow(row, sw));
    }

    /** A title + summary row: an action when {@code onClick} is set, plain information otherwise. */
    private void addTextRow(LinearLayout card, int titleRes, int summaryRes, Runnable onClick) {
        boolean action = onClick != null;
        TextView summary = text(summaryRes, cTextSecondary, 12.5f, 400);
        summary.setPadding(0, dp(3), 0, 0);
        LinearLayout row = vbox();
        if (action) {
            row.setPadding(dp(20), dp(15), dp(20), dp(15));
            row.setMinimumHeight(dp(60));
            applyRipple(row);
            row.setOnClickListener(v -> onClick.run());
        } else {
            row.setPadding(dp(20), dp(14), dp(20), dp(16));
            summary.setLineSpacing(dp(2), 1f);
        }
        row.addView(text(titleRes, action ? cAccent : cTextPrimary, action ? 15.5f : 14.5f, 500));
        row.addView(summary);
        card.addView(row, new LinearLayout.LayoutParams(MATCH, WRAP));
    }

    // --- state -> views --------------------------------------------------------

    private void syncUiState() {
        boolean enabled = isOn(Key.ENABLED);
        if (masterSwitch.isChecked() != enabled) masterSwitch.setChecked(enabled);
        masterLabel.setText(enabled ? R.string.master_switch_on : R.string.master_switch_off);
        masterLabel.setTextColor(enabled ? cAccent : cTextSecondary);
        GradientDrawable masterBg = new GradientDrawable();
        masterBg.setCornerRadius(dp(24));
        masterBg.setColor(enabled ? (isNight ? 0xFF1A253A : 0xFFEAF1FF) : cCard);
        masterBg.setStroke(dp(0.8f), enabled ? (isNight ? 0x444C8DFF : 0x33387AFF) : cCardStroke);
        masterCard.setBackground(masterBg);

        restartBanner.setVisibility(pendingRestart ? View.VISIBLE : View.GONE);
        restartBtn.setTextColor(pendingRestart ? 0xFFFFFFFF : cTextPrimary);
        restartBtn.setBackground(pillDrawable(pendingRestart ? cAccent : (isNight ? 0xFF26262C : 0xFFEEEEF3), 14));

        for (Map.Entry<Key, SwitchRow> e : rows.entrySet()) {
            SwitchRow row = e.getValue();
            boolean on = isOn(e.getKey());
            if (row.toggle.isChecked() != on) row.toggle.setChecked(on);
            boolean available = isAvailable(e.getKey());
            row.container.setEnabled(available);
            row.container.setAlpha(available ? 1f : 0.42f);
        }
        preview.updateState(
                enabled && isOn(Key.DUAL_SHADE),
                enabled && isOn(Key.FULL_BLUR),
                enabled && isOn(Key.TWO_COL_NOTI),
                enabled && isOn(Key.TWO_COL_HEADERS),
                enabled && isOn(Key.LANDSCAPE_8COL),
                enabled && isOn(Key.TILE_BOX_8COL),
                enabled && isOn(Key.ENLARGE_UI));
    }

    // --- actions -------------------------------------------------------------

    private void confirmRestartSystemUi() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.restart_confirm_title)
                .setMessage(R.string.restart_confirm_msg)
                .setPositiveButton(R.string.action_restart_now, (d, w) -> restartSystemUi())
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void restartSystemUi() {
        Toast.makeText(this, R.string.toast_restarting_systemui, Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            boolean ok = false;
            try {
                Process p = new ProcessBuilder(
                        "su", "-c", "killall com.android.systemui || kill $(pidof com.android.systemui)")
                        .redirectErrorStream(true)
                        .start();
                ok = p.waitFor(5, TimeUnit.SECONDS) && p.exitValue() == 0;
            } catch (Throwable ignored) {
            }
            boolean success = ok;
            runOnUiThread(() -> {
                if (success) {
                    pendingRestart = false;
                    syncUiState();
                } else {
                    Toast.makeText(this, R.string.toast_restart_failed, Toast.LENGTH_LONG).show();
                }
            });
        }).start();
    }

    private void confirmReset() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.pref_reset_title)
                .setMessage(R.string.pref_reset_confirm)
                .setPositiveButton(R.string.action_reset, (d, w) -> {
                    SharedPreferences.Editor editor = prefs.edit();
                    for (Key k : Key.values()) editor.putBoolean(k.key, k.def);
                    editor.commit();
                    pendingRestart = true;
                    syncUiState();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    // --- widgets -------------------------------------------------------------

    /** A display-only One UI style switch showing {@code key}; its row handles the click. */
    private Switch createOneUiSwitch(Key key) {
        StateListDrawable track = new StateListDrawable();
        track.addState(new int[]{android.R.attr.state_checked}, trackDrawable(cAccent));
        track.addState(new int[]{}, trackDrawable(cTrackOff));
        StateListDrawable thumb = new StateListDrawable();
        thumb.addState(new int[]{android.R.attr.state_checked}, thumbDrawable(cThumbOn, cAccent));
        thumb.addState(new int[]{}, thumbDrawable(cThumbOff, cTrackOff));

        Switch sw = new Switch(this);
        sw.setShowText(false);
        sw.setMinWidth(0);
        sw.setTrackDrawable(track);
        sw.setThumbDrawable(thumb);
        sw.setSwitchMinWidth(dp(46));
        sw.setChecked(isOn(key));
        sw.setClickable(false);
        sw.setFocusable(false);
        return sw;
    }

    private GradientDrawable trackDrawable(int color) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setSize(dp(46), dp(26));
        d.setCornerRadius(dp(13));
        d.setColor(color);
        return d;
    }

    private GradientDrawable thumbDrawable(int color, int strokeColor) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setSize(dp(22), dp(22));
        d.setColor(color);
        d.setStroke(dp(2), strokeColor);
        return d;
    }

    private TextView text(int resId, int color, float sp, int weight) {
        TextView tv = new TextView(this);
        if (resId != 0) tv.setText(resId);
        tv.setTextColor(color);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        tv.setTypeface(Typeface.create(Typeface.create("sec", Typeface.NORMAL), weight, false));
        return tv;
    }

    private LinearLayout vbox() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    /** Horizontal row with vertically centered children. */
    private LinearLayout hbox() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    private void applyRipple(View v) {
        TypedValue out = new TypedValue();
        if (getTheme().resolveAttribute(android.R.attr.selectableItemBackground, out, true)) {
            v.setBackgroundResource(out.resourceId);
        }
        v.setClickable(true);
        v.setFocusable(true);
    }

    private GradientDrawable pillDrawable(int color, float radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radiusDp));
        return d;
    }

    private View spacer(float heightDp) {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(MATCH, dp(heightDp)));
        return v;
    }

    private String versionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Throwable t) {
            return "?";
        }
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
