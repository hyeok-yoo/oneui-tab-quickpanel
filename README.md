<div align="center">

<img src="docs/images/app-icon.png" alt="Tab Quick Panel Icon" width="88" />

# Tab Quick Panel

**Large-screen Dual Shade & 8-Column Quick Panel for One UI 9+ Tablets**

**English** · [한국어](README.ko.md)

<p>
  <a href="https://github.com/hyeok-yoo/oneui-tab-quickpanel"><img src="https://img.shields.io/badge/One%20UI-9.0%2B%20(Android%2017)-1428A0?style=for-the-badge&logo=samsung&logoColor=white" alt="One UI 9.0+" /></a>
  <a href="https://github.com/hyeok-yoo/oneui-tab-quickpanel"><img src="https://img.shields.io/badge/Xposed-LSPosed%20%2F%20Vector-387AFF?style=for-the-badge&logo=android&logoColor=white" alt="LSPosed / Vector" /></a>
  <a href="https://github.com/hyeok-yoo/oneui-tab-quickpanel/releases"><img src="https://img.shields.io/badge/Release-v0.2.4-0EA5E9?style=for-the-badge" alt="Release v0.2.4" /></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-GPL--3.0-22C55E?style=for-the-badge" alt="License GPL-3.0" /></a>
</p>

<p>
  <a href="https://github.com/hyeok-yoo/oneui-tab-quickpanel/stargazers"><img src="https://img.shields.io/github/stars/hyeok-yoo/oneui-tab-quickpanel?style=flat-square&logo=github&color=F59E0B" alt="GitHub Stars" /></a>
  <a href="https://github.com/hyeok-yoo/oneui-tab-quickpanel/issues"><img src="https://img.shields.io/github/issues/hyeok-yoo/oneui-tab-quickpanel?style=flat-square&color=6366F1" alt="GitHub Issues" /></a>
  <img src="https://img.shields.io/badge/Languages-English%20%7C%20%ED%95%9C%EA%B5%AD%EC%96%B4-64748B?style=flat-square" alt="Languages" />
  <a href="https://github.com/sponsors/hyeok-yoo"><img src="https://img.shields.io/badge/Sponsor-GitHub%20Sponsors-EA4AAA?style=flat-square&logo=githubsponsors&logoColor=white" alt="Sponsor on GitHub" /></a>
</p>

<p>
  <a href="#before-vs-after">Before vs. After</a> ·
  <a href="#landscape-vs-portrait">Landscape vs. Portrait</a> ·
  <a href="#features">Features</a> ·
  <a href="#compatibility">Compatibility</a> ·
  <a href="#installation">Installation</a> ·
  <a href="#contributing">Contributing</a> ·
  <a href="#privacy--security">Privacy</a> ·
  <a href="#license">License</a>
</p>

</div>

---

**Tab Quick Panel** redesigns Samsung's **One UI 9.0+ (Android 17)** tablet Quick Panel and Notification Shade to actually use a large tablet screen — showing **two-column notifications on the left** and an **8-column Quick Panel on the right** simultaneously from a single pull-down, while preserving native One UI frosted blur, dual-layer shadows, Good Lock / QuickStar compatibility, and tall vertical brightness & volume sliders.

---

## Before vs. After

### ❌ Before — Stock One UI 9.0 on a 14.6" Tablet

Even on Samsung's flagship Galaxy Tab Ultra display, stock One UI 9.0 forces a cramped **phone-width 4-column popover**:

- **Over 70% of the screen goes unused** — Quick Settings is squeezed into a single narrow strip on one edge.
- **No simultaneous view** — Notifications and Quick Settings are locked into separate pull-downs; checking both requires constant left/right switching.
- **No separate landscape layout** — Landscape mode is forced to reuse the narrow 4-column portrait layout.
- **Distracting unblurred background** — Only the tiny popover card is blurred while cluttered home widgets remain exposed behind it.

![Stock One UI 9.0 Before](docs/images/en/before-stock.png)

---

### ⚡ What Changes at a Glance

| Aspect | Stock One UI 9.0 | Tab Quick Panel |
| :--- | :--- | :--- |
| **Screen Utilization** | ~25% (narrow single popover) | **Full dual-card layout with symmetric margins** |
| **Notifications + Quick Settings** | Separate pull-downs only | **Both open together from any pull-down side** |
| **Notification Layout (Landscape)** | Single narrow column | **2-column native classification** (auto 1-col fallback) |
| **Quick Panel Grid (Landscape)** | Cramped 4 columns | **Spacious 8 columns + 8-col tile box** |
| **Landscape / Portrait Layouts** | Forced shared 4-col layout | **Independent layouts & separate landscape editor** |
| **Background Blur** | Popover card only | **Edge-to-edge full-screen blur** (toggleable) |
| **Vertical Sliders** | Can clip at bottom in Compose grid | **Intact full height + `SpannableGrid` clipping fix** |

---

### ✅ After — Tab Quick Panel (Light Mode)

One pull from either edge opens **2-column notifications** (live activities, alerts & conversations on the left; ongoing & silent on the right) alongside a full **8-column Quick Panel** with tall vertical sliders, expanded media controls, matching frosted blur & shadows, and edge-to-edge background blur.

![Dual Shade Light Mode](docs/images/en/after-dual-light.png)

### ✅ After — Tab Quick Panel (Dark Mode)

Native Dark Mode, Theme Park, and Reduce Transparency settings mirror seamlessly across both cards.

![Dual Shade Dark Mode](docs/images/en/after-dual-dark.png)

---

## Landscape vs. Portrait

**Landscape and Portrait Quick Panel layouts are completely independent.**

Unlocking Samsung's native separate landscape editor lets the tablet store your **8-column landscape layout (`gridTiles_LANDSCAPE`)** separately from your **4-column portrait layout (`gridTiles_PORTRAIT`)**. Editing your 8-column landscape panel never breaks your portrait layout — and disabling the module cleanly restores your stock portrait panel untouched.

| Behavior | Landscape | Portrait |
| :--- | :--- | :--- |
| **Dual Shade (Left + Right)** | Enabled (equal 50 / 50 card widths) | Enabled (Notification card fills left, QS keeps stock 4-col width on right) |
| **Quick Panel Grid** | **8 columns** (separately editable) | **Stock 4 columns** (separately editable) |
| **Notification Columns** | **2 columns** (auto 1-col when one side is empty) | **1 column** across full notification card width |
| **Tile Box & Round Tile Scale** | 8 tiles/row + `1.2x` enlarged round tiles | Stock 4-column sizing |
| **Full-Screen Blur & Master Switch** | Shared across both orientations | Shared across both orientations |

### Portrait Mode — Dual Shade

In portrait orientation, the Quick Panel stays at its comfortable 4-column width on the right while notifications fill the remaining width on the left with symmetric outer margins and center gap.

<p align="center">
  <img src="docs/images/en/after-portrait-light.png" alt="Dual Shade Portrait Mode" width="640" />
</p>

---

## Native One UI Tablet Settings

Two-pane tablet interface with a real-time interactive preview canvas, **Master ON/OFF switch** (instant return to stock System UI), **Instant** vs. **Restart** badges, and one-tap **Restart System UI** button.

![Settings UI Light Mode](docs/images/en/settings-light.png)

![Settings UI Dark Mode](docs/images/en/settings-dark.png)

---

## Features

- **Dual Shade (One-Pull Simultaneous View)**
  - Pull down from either side to open Notifications (left) and Quick Settings (right) together.
  - Mirrors Samsung's native frosted card blur, dual-layer drop shadows, Light/Dark mode, Theme Park, and Reduce Transparency settings.
  - Moves the mirrored clock, date, **Notification settings**, and **Clear** pills cleanly into the notification card header.
  - Over the lock screen, notifications and Quick Settings still open one side at a time as in stock (centered, stock notification width), with the full-screen blur behind them.
- **Full-Screen Background Blur**
  - Blurs the full display edge-to-edge behind both cards (with zero corner clipping) or toggles back to card-only blur instantly.
- **Two-Column Notifications**
  - Uses Android & One UI's native notification classification:
    - **Left column:** Live activities, highlights, conversations, and alerting notifications.
    - **Right column:** Ongoing and silent notifications.
  - Automatically falls back to a single column on narrow widths or when only one column has items.
  - Optional subtle category titles above each column (off by default).
- **8-Column Landscape Quick Panel & WYSIWYG Editor**
  - Expands the cramped stock popover into a spacious **8-column** tablet grid while keeping the tall vertical brightness & volume sliders intact.
  - Unlocks Samsung's separate landscape Quick Panel editor so Landscape and Portrait layouts stay completely independent.
  - Changes the tile box from 10 to 8 tiles per row and scales header buttons (`1.3x`) and landscape round tiles (`1.2x`) for comfortable large-screen ergonomics.
  - Fixes a stock Compose `SpannableGrid` height calculation bug that caused vertical sliders to clip at the bottom.
  - Optionally keeps the media player at the size you set while nothing is playing (off by default; stock shrinks players 4+ columns wide to one row).
- **Crash-Loop Safe Mode**
  - Automatically bypasses all hooks if `com.android.systemui` restarts 4+ times within 30 seconds (e.g., after an OS update).
  - Disabling the module or losing temporary root cleanly restores your original stock Quick Panel layout.

---

## Compatibility

| Item | Requirement |
| :--- | :--- |
| **Device** | Developed and tested on the **Galaxy Tab S9 Ultra** (`SM-X910`). Other One UI 9 tablets are supported on a best-effort basis: layout bugs get fixed, but smoothness is only checked on the S9 Ultra |
| **OS** | **One UI 9.0+ (Android 17)** with Compose Quick Settings |
| **Unsupported OS** | One UI 8.0 / 8.5 and earlier (View-based Quick Settings) |
| **Xposed Framework** | LSPosed / Vector (Xposed API 93+ with `xposedsharedprefs`) |
| **Target Scope** | `com.android.systemui` only |
| **Not Supported** | Use together with other mods that change the quick panel or force live blur |
| **Stock Prerequisite** | Enable **Separate** notifications & quick settings in stock Quick Panel settings |

---

## Installation

1. Install the signed APK from [Releases](https://github.com/hyeok-yoo/oneui-tab-quickpanel/releases) (or build from source below).
2. Open **LSPosed** or **Vector**, enable **Tab Quick Panel**, and ensure **System UI** (`com.android.systemui`) is checked.
3. Launch **Tab Quick Panel** and confirm the status card shows **Xposed preferences ready**.
4. Tap **Restart System UI** inside the app (or reboot / restart `com.android.systemui`).

### Safe Mode & Recovery
- If an OS update causes System UI crashes, **Crash-Loop Safe Mode** automatically activates after 4 restarts in 30 seconds and skips all hooks.
- You can also flip the **Master Switch** off in the app (or disable the module in LSPosed/Vector) and restart System UI to restore stock behavior immediately.

---

## Building from Source

Requires **JDK 17+** and **Android SDK (compileSdk 36)**.

```bash
# Debug APK
./gradlew assembleDebug

# Release APK (signed when keystore config is provided)
./gradlew assembleRelease
```

### Release Signing (Optional)

Create a gitignored `keystore.properties` file in the project root:

```properties
storeFile=/path/to/release.jks
storePassword=***
keyAlias=***
keyPassword=***
```

Or pass environment variables: `TABQP_KEYSTORE_PATH`, `TABQP_KEYSTORE_PASSWORD`, `TABQP_KEY_ALIAS`, `TABQP_KEY_PASSWORD`.

---

## Architecture

| Class | Responsibility |
| :--- | :--- |
| `MainHook` | Entry point: decides which features to install; each one fails on its own |
| `SafeMode` | Crash-loop guard that skips all hooks after repeated SystemUI restarts |
| `Picker` | Card widths: the single source for QS panel / notification list width hooks |
| `DualShade` | Simultaneous left/right shade: state spoofing, visibility, pinning, lockscreen & rotation |
| `PanelBlur` | Backdrop layers: full-screen blur and alpha tracking of the stock QS card (blur / no-blur tiers) |
| `NotiCard` | Native-matched notification card (blur, dual-layer shadows, mirrored header, action pills) |
| `TwoColumn` | Native-classified two-column notification layout with independent scrolling & auto fallback |
| `RowBackgroundFix` | Makes sure every notification shown in the panel paints a background, whatever left it transparent |
| `LandscapeGrid` | Stack-scoped portrait/landscape answers: 8-column grid with the native header, landscape edit unlock |
| `LandscapeLayout` | The 4-column portrait to 8-column landscape layout rule (model-neutral) |
| `LandscapeArranger` | Applies the layout rule to the live panel and sizes the tile box to 8 columns |
| `DefaultLandscape` / `GridStore` | Seeds the initial landscape grid from the user's portrait layout; DataStore protobuf reader |
| `GridHeightFix` | Fixes Compose `SpannableGrid` negative-delta bottom clipping for vertical sliders |
| `UiScale` | Scales header action buttons (`1.3x`) and landscape round tiles (`1.2x`) |
| `MediaSize` | Keeps the media player at its full size while nothing is playing (optional) |
| `Deopt` / `Diag` | ART deoptimization for speed-compiled firmware; one-line diagnostics in the Xposed log |
| `FieldRef` / `ResRef` / `Stock` / `Util` | Cached reflection and resource handles, shared stock class names, small helpers |
| `Prefs` / `SettingsActivity` / `DualShadePreviewView` | `xposedsharedprefs` bridge and native One UI tablet settings UI with live preview |

---

## Contributing

**Bug reports, feature requests, translations, and Pull Requests are welcome.**

- **Bug Reports:** Please [open an issue](https://github.com/hyeok-yoo/oneui-tab-quickpanel/issues/new/choose) and fill in the form, one bug per issue. Before reporting, turn off other mods that touch System UI and check whether the bug is still there (please redact any personal info from screenshots/logs).
- **Feature Requests:** Use the [feature request form](https://github.com/hyeok-yoo/oneui-tab-quickpanel/issues/new/choose), one feature per issue. This is a personal project built around the tablet I use myself, so I can't add everything.
- **Translations:** Adding or refining `app/src/main/res/values-<lang>/strings.xml` is always appreciated.
- **Pull Requests:** Feel free to open an issue first for larger layout/hook changes so we can align on design. Keep PRs focused and avoid introducing extra Gradle dependencies unless necessary.

---

## Privacy & Security

- **100% Offline & Zero Permissions:** Tab Quick Panel declares **no Android permissions** (not even `INTERNET`), contains no analytics or tracking SDKs, and never reads, logs, or transmits notification content.
- **Minimal Root Scope:** Root (`su`) is requested only when you explicitly tap **Restart System UI** and confirm the prompt.
- Read the full policy in [PRIVACY.md](PRIVACY.md).

---

## Support

If **Tab Quick Panel** improves your Galaxy Tab experience, consider starring the repository or supporting ongoing One UI updates via GitHub Sponsors:

<a href="https://github.com/sponsors/hyeok-yoo">
  <img src="https://img.shields.io/badge/Sponsor%20on%20GitHub-EA4AAA?style=for-the-badge&logo=githubsponsors&logoColor=white" alt="Sponsor on GitHub" />
</a>

---

## License

Copyright © 2026 **Hyeok Yoo**.

Licensed under the **[GNU General Public License v3.0 (GPL-3.0)](LICENSE)**. You are free to use, study, modify, and share this project, provided that any redistributed or derivative work remains open-source under **GPL-3.0** with proper attribution. Incorporating this code into closed-source or proprietary software without complying with GPL-3.0 is prohibited.

---

## Disclaimer

This is an independent, unofficial open-source project and is **not affiliated with, endorsed by, or sponsored by Samsung Electronics**. *Samsung*, *Galaxy Tab*, *One UI*, *Good Lock*, and *QuickStar* are trademarks of Samsung Electronics Co., Ltd. Modifying System UI via Xposed is performed at your own risk; this software is provided *"as is"*, without warranty of any kind under GPL-3.0.
