# MPM Player

MPM Player is an independent Android media player built around libmpv as its internal playback engine.

## Architecture
- Native Android application and UI written specifically for MPM Player.
- Original Kotlin/JNI integration maintained in this repository.
- libmpv is built from its upstream source with Android NDK toolchains and separately pinned multimedia dependencies.
- No source code, JNI bridge, player components, build scripts, or resources are taken from mpv-android.

## Platform goals
- Android 11 and newer.
- ARMv7a and ARM64.
- Own library, settings, player controls, icons, and MPM branding.
- MPC-HC/MPC-QT-inspired interaction patterns, implemented as an original Android interface.

## Licensing
The project is distributed under GPL-2.0 as indicated by the repository LICENSE. Third-party components retain their own licenses and notices. MPC-QT is a design/behavior reference only unless a future change explicitly incorporates code from it. See THIRD_PARTY_NOTICES.md.

## Build status
The previous build workflow based on mpv-android has been removed. The independent native build pipeline and MPM's own JNI/rendering integration must be completed and verified before a new APK is produced. No artifact built by the removed workflow should be treated as a current MPM release.
