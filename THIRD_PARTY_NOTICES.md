# Third-party notices

## MPC-QT

Repository: https://github.com/mpc-qt/mpc-qt  
License: GNU General Public License, version 2.0 (GPL-2.0).

MPC-QT is the product reference for MPM Player's interface and playback features. This initial Android engine-validation build does not copy MPC-QT's Qt/C++ source files. If MPC-QT source code is incorporated in a later build, the applicable GPL-2.0 notices and corresponding source obligations will be preserved.

## mpv-android

Repository: https://github.com/mpv-android/mpv-android  
Pinned revision: 2353421a51399e751780e90ef594dd72f781ef26  
License: MIT.

The initial Android integration uses the upstream MPVLib/JNI, Android surface handling, and native build system from this project. Its MIT copyright and license notice are retained in the build's in-app license assets.

## libmpv and native dependencies

The build uses libmpv and the native dependencies assembled by the pinned mpv-android build system. Their individual license and copyright notices are retained in the APK under `assets/licenses/native/` when present in the downloaded source trees. Each component remains under its own license; the MPM application license does not replace those terms.
