# Changelog

## 0.1.2 - Gesture routing repair
- Compose Liquid Glass controls receive gestures before native fallback dispatch.
- Native YouTube click/touch handling remains available when the glass surface does not consume the event.


## 0.1.1 - Runtime stability repair
- Added a dedicated LifecycleOwner for injected Compose surfaces.
- Removed high-frequency global View state hooks.
- Limited control discovery, overlay count and bitmap capture cost.
- Fixed snapshot replacement and cleanup timing.
- Added Activity teardown and controller disposal.
- Isolated hook registration and unsupported control failures.

## 0.1.0
- Initial LSPosed module and master settings app.
- Integrated original Liquid Glass 2.0.1 controls and Backdrop engine.
