# YouTubeGlass

A root + LSPosed module that brings Kyant's original AndroidLiquidGlass 2.0.1 catalog components into selected YouTube controls.

- Target package: com.google.android.youtube
- Xposed entry: legacy Xposed API 82 (LSPosed compatible)
- Glass engine: Kyant0/AndroidLiquidGlass 2.0.1, Apache-2.0
- Master app: per-control hook settings, live Liquid Glass component preview, and YouTube force-stop after changes.

The module is defensive: hook failures are logged and isolated so one unsupported YouTube view does not crash the app. YouTube's UI is obfuscated and changes between releases, so custom non-Android controls may need additional selectors.
