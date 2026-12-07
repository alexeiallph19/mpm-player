# MPM Player

MPM Player is being rebuilt on Android around **one playback engine: libmpv**.

## First playback build

The clean branch `rebuild/mpv-clean` builds a test version using the Android integration from [mpv-android](https://github.com/mpv-android/mpv-android), pinned to commit `2353421a51399e751780e90ef594dd72f781ef26`. It is used because it already contains the JNI bridge, native build scripts, Android video surface lifecycle, and proven libmpv integration.

This first APK is an **engine validation build**, not the finished MPC-QT-style interface. Its purpose is to verify real video output, audio, MKV/content-URI playback, and repeated open/close behavior on the target phone before we customize the Android UI.

## Design and licensing

[MPC-QT](https://github.com/mpc-qt/mpc-qt) is the functional and visual reference. Its desktop implementation uses Qt 6 and C++ and is licensed under GPL-2.0. Qt desktop widgets are not an Android UI toolkit, so we will port compatible behavior and design patterns to native Android UI rather than attempting to embed the desktop application.

The MPM project is distributed under GPL-2.0. Third-party components retain their own licenses; see `THIRD_PARTY_NOTICES.md` and the in-app license assets.

## Build

GitHub Actions builds ARMv7a and ARM64 native libraries and packages a universal APK. The workflow expects the existing repository signing secrets:
- `MPM_KEYSTORE_BASE64`
- `MPM_KEYSTORE_PASSWORD`
- `MPM_KEY_ALIAS`
- `MPM_KEY_PASSWORD`

The APK is signed with the MPM release keystore so it can be installed as an update when the existing app has the same signing certificate.

## Scope of this first test

- Single playback engine: libmpv.
- Android minimum version inherited from the Android integration (Android 6+).
- ARMv7a and ARM64 in the universal APK.
- No LibVLC and no DLNA in this first playback validation build.
