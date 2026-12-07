# Third-party notices and license boundaries

## mpv-android native build infrastructure

MPM Player builds its internal libmpv engine using the Android build scripts and native integration from **mpv-android**, pinned in the workflow to commit `2353421a51399e751780e90ef594dd72f781ef26`.

- Project: https://github.com/mpv-android/mpv-android
- Pinned source: https://github.com/mpv-android/mpv-android/tree/2353421a51399e751780e90ef594dd72f781ef26
- License: MIT
- The corresponding MIT notice is included at [LICENSES/mpv-android-MIT.txt](LICENSES/mpv-android-MIT.txt).

MPM's Android screens, library entry point, settings and player controls are independently implemented. The upstream project is used to build and package the hidden native playback engine; its player screens and settings are not shipped as MPM screens.

## MPC-QT

MPC-QT (https://github.com/mpc-qt/mpc-qt) is licensed under **GNU GPL version 2**. It is used as a technical and visual reference for the classic Media Player Classic interaction model.

No MPC-QT source files, Qt components, logos, icons, or other artwork are copied into this Android app. MPM's Android interface and pictograms are independently implemented. Therefore this project does not claim that its own files are a derivative work of MPC-QT, and this notice does not relicense MPC-QT.

If MPC-QT code or artwork is incorporated in a future change, that change must first be reviewed file-by-file, the original notices and GPL-2.0 license must be preserved, modified files must be marked with their changes and dates, and the complete corresponding source and build/install scripts must be made available under the applicable GPL terms. GPL-2.0-only code must not be combined into a single derivative work with GPL-3.0-only components.

## Native multimedia components

The native build also fetches libmpv and its dependency sources through the pinned mpv-android build scripts. Their licenses are component-specific (including GPL, LGPL, and permissive licenses depending on the exact component and build configuration). The source revision, dependency lock data and build scripts used for a release must be retained with that release. Do not treat this notice as a substitute for the individual copyright and license notices shipped by those dependencies.

## No endorsement

MPM Player is an independent Android project and is not affiliated with, endorsed by, or an official port of MPC-HC, MPC-QT, mpv, or mpv-android.
