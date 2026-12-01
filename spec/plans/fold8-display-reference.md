**Date:** 2026-11-30 18:13 PST

# Galaxy Z Fold 8 — display reference

Measured values for tuning the Android app to the Z Fold 8 (SM-F971U1, product `h8quew`, device `h8q`), the maintainer's daily driver (replaces a Z Flip 7). Use these as the source of truth for emulator profiles, previews, `@Preview(widthDp = …)` sizes and Robolectric `@Config(qualifiers = …)` in fold-related work.

Measured over adb (`dumpsys display`, `dumpsys window`, `cmd device_state`) on 2026-11-30, with the launcher focused (system values) and then with the debug build running. 1 dp = 2.625 px on both panels (density 420).

## Displays

| | Cover | Inner |
|---|---|---|
| Pixels | 1248 × 1972 | 2448 × 1848 |
| dp (natural orientation) | ~475 × 751 (portrait) | ~933 × 704 (landscape) |
| dp (other orientation) | — | ~704 × 933 (portrait) |
| Physical density | ~428 dpi | ~404 dpi |
| Aspect ratio | ~1 : 1.58 | ~1.32 : 1 (near square) |
| Refresh | 120 Hz (ARR down to 20 Hz) | 120 Hz (ARR down to 20 Hz) |
| Corner radius | 26 px | 18 px |
| Cutout | Punch-hole, 104 px tall (~40 dp), bounds x 589–659, inside the status bar | None |
| Window size class | Width Compact, height Expanded | Landscape: width Expanded, height Medium. Portrait: width Medium, height Expanded |
| Config qualifiers seen | `sw475dp w475dp h751dp port` | `sw704dp w933dp h704dp land` |

## System insets (gesture navigation)

| Inset | Cover | Inner |
|---|---|---|
| Status bar (top) | 110 px (~42 dp) | 105 px (~40 dp) |
| Bottom bar | 39 px (~15 dp), classic navigation bar | 39 px (~15 dp), Samsung taskbar (the classic nav bar reports invisible) |
| Left / right | 0 (system-gesture zones 78 px wide overlap content) | 0 |
| IME (keyboard) | 872 px (~332 dp) | not measured |
| Approx. usable area | 1248 × 1823 px (~475 × 694 dp) | 2448 × 1704 px (~933 × 649 dp) in landscape |

The inner portrait usable area (~704 × 878 dp) is derived, not measured.

## Device state and displays

- Fold state via `adb shell cmd device_state state`: `CLOSED` (id 0) on the cover, `OPENED` (id 3) on the inner screen. Other states (half-folded / flex) were not exercised.
- Cover is `displayId 0` when folded, inner is `displayId 0` when unfolded; the other panel is `displayId 1` and off. Physical display IDs for `adb exec-out screencap -d <id> -p` (required, two displays exist):
  - Cover: `4630947123231501204` (port 148)
  - Inner: `4630947004648141459` (port 147)
- adb is at `~/Library/Android/sdk/platform-tools/adb` (not on PATH); the phone's serial is `R5GLB1Y4THE`.

## What the app does today (debug build, login screen only)

- `eu.monniot.feed.debug` runs full screen and edge-to-edge on both panels (`enableEdgeToEdge()` in `MainActivity.kt`, `layoutInDisplayCutoutMode=always`).
- Cover: the phone layout fits (22 dp side margins, ~431 dp content width, heading wraps to two lines).
- Inner: the layout is stretched, with a ~889 dp wide form and no maximum content width.
- `app/src/main` has no `WindowSizeClass`, adaptive navigation or list-detail code.
- The main screens (article list, reader, subscriptions) have not been looked at on either panel; they need a signed-in session. The default server URL `http://10.0.2.2:3000/` is the emulator's host address and won't reach a server from the physical phone.

## Caveats

- Values are for the OS build on the device on 2026-11-30; a firmware update could change insets or the taskbar behaviour.
- Insets were read with the launcher focused. The app's own window insets (in Compose) were not logged.
- Multi-window / split-screen and the edge-panel handle on the right edge were not measured.
