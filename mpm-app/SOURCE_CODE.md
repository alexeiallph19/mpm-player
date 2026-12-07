# Corresponding source and build information

MPM Player's source code and Android build scripts are published in this repository. The standalone native-engine workflow is:

- Workflow: [../.github/workflows/build-standalone.yml](../.github/workflows/build-standalone.yml)
- Native builder: mpv-android commit `2353421a51399e751780e90ef594dd72f781ef26`
- Upstream source: https://github.com/mpv-android/mpv-android/tree/2353421a51399e751780e90ef594dd72f781ef26
- Native dependency retrieval and build scripts: `buildscripts/` in that pinned source tree
- MPM native packaging script: [../scripts/package-native-libs.py](../scripts/package-native-libs.py)

The workflow builds the native libraries from source; it does not download a prebuilt MPM APK or copy an upstream mpv-android APK into this app. The exact dependency revisions are selected by the pinned upstream build scripts and must be kept with the source revision used for each distributed binary.

For any binary release that includes copyleft-licensed native components, the release must be accompanied by the complete corresponding source for those exact components, their applicable notices and licenses, and the scripts used to control compilation and installation, as required by each component's license. This file records the upstream pin and build entry points; it is not a claim that a source archive has already been attached to every release.
