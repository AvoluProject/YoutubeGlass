# YouTubeGlass

Root + LSPosed module that brings the original Liquid Glass 2.0.1 components into YouTube.

## Included

- Kyant's original LiquidButton, LiquidToggle, LiquidSlider, LiquidBottomTabs, and their animation/highlight helpers.
- The upstream Backdrop rendering engine, including lens, vibrancy, blur, highlight, and drag animation.
- Master app with live preview, per-category hook switches, glass intensity, and Apply & Restart.
- LSPosed entry limited to com.google.android.youtube.
- Every hook-setting change is saved and followed by a root command that force-stops YouTube. Reopen YouTube to apply the updated settings.

## Build

GitHub Actions builds the debug APK on every push to main.

1. Open Actions, then Build YouTubeGlass APK.
2. Open the latest successful run.
3. Download the YouTubeGlass-debug artifact and extract the APK.

## Install

1. Install the APK.
2. Enable YouTubeGlass in LSPosed.
3. Select only YouTube (com.google.android.youtube) in the module scope.
4. Open YouTubeGlass and grant its root request.
5. Enable the desired hook categories, then open YouTube again.

Root is used for the force-stop operation and for making the preferences file readable by XSharedPreferences. The actual hook runtime is supplied by LSPosed.

## Compatibility notes

The first-pass selectors target Android SeekBar, CompoundButton, Button, ImageButton, and recognizable bottom-navigation containers. YouTube also uses obfuscated and custom UI classes; custom Compose/proprietary controls may not match these generic selectors and can require version-specific selectors.

The overlay forwards touch events to the original native view so its YouTube action remains in charge. Hook registration failures are logged and isolated. The module does not intentionally crash YouTube. A user-requested force-stop after applying settings is separate from an app crash.

## Source and license

The transplanted UI components are kept in their upstream package paths. See THIRD_PARTY_NOTICES.md and third_party/AndroidLiquidGlass-LICENSE.
