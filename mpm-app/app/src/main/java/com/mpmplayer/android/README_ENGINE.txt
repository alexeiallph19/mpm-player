Internal playback bridge notes:
- The app owns all Android activities, screens, preferences and controls.
- MPVLib.kt is a narrow JNI bridge required by the pinned native libmpv build.
- No upstream player Activity, preference fragments, file browser, layouts or resources are packaged.
- The JNI bridge's historical class path is required by the native bridge symbols; it is not exposed in the UI.
