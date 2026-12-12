# YouTubeGlass

Root + LSPosed module that brings the original Liquid Glass 2.0.1 components into YouTube.

## Included

- Original Kyant LiquidButton, LiquidToggle, LiquidSlider and LiquidBottomTabs components.
- Backdrop 2.0.1 rendering engine and original animation/highlight implementation.
- Master app with live preview, per-category switches, intensity and Apply & Restart.
- LSPosed scope limited to YouTube (com.google.android.youtube).

## Runtime stability updates (0.1.1-0.1.2)

- Compose receives gestures first; unhandled input falls back to the original YouTube view.

## Runtime safety update (0.1.1)

- Each injected ComposeView receives its own LifecycleOwner because the host YouTube Activity is not guaranteed to provide AndroidX lifecycle owners.
- Removed global hooks on View.setSelected() and View.setActivated(); these were unnecessarily invoked across normal YouTube view-state changes.
- Restricted interception to recognized native controls and capped active overlays.
- Snapshot capture is throttled and size-limited; replaced bitmaps are released after Compose has time to switch frames.
- Overlay controllers and their compositions are disposed when the hosting Activity is destroyed.
- Failed individual hooks and unsupported controls are skipped and logged.

## Build

GitHub Actions builds the debug APK on every push to main. Open the latest successful run and download the YouTubeGlass-debug artifact.

## Install

1. Install the APK.
2. Enable YouTubeGlass in LSPosed.
3. Select only YouTube (com.google.android.youtube) in module scope.
4. Open YouTubeGlass and grant its root request.
5. Enable the desired hook categories, then reopen YouTube.

Root is used to force-stop YouTube after settings changes and to expose the module preferences to XSharedPreferences. LSPosed supplies the runtime hooks.

## Compatibility notes

YouTube uses native, custom and obfuscated controls. This version intentionally hooks only recognizable Android SeekBar, CompoundButton, selected button containers and bottom-navigation groups. Unsupported controls remain untouched to prioritize stability. YouTube updates may change its internal view hierarchy.

The module does not replace the Android system navigation bar. It draws app-level overlays and forwards touch input to the original YouTube views.

## Source and license

Transplanted UI components and Backdrop remain under their original upstream package paths. See THIRD_PARTY_NOTICES.md and third_party/AndroidLiquidGlass-LICENSE.
