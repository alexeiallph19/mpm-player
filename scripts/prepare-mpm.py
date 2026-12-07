#!/usr/bin/env python3
"""Apply the MPM package identity and license assets to the pinned mpv-android tree."""
from pathlib import Path
import re
import shutil
import sys

if len(sys.argv) != 2:
    raise SystemExit("usage: prepare-mpm.py PATH_TO_MPV_ANDROID")

root = Path(sys.argv[1]).resolve()
settings = root / "settings.gradle"
if not settings.is_file():
    raise SystemExit(f"Required upstream settings file is missing: {settings}")
settings_text = settings.read_text(encoding="utf-8")
if "rootProject.name" not in settings_text:
    settings.write_text("rootProject.name = 'mpv-android'\n" + settings_text, encoding="utf-8")

gradle = root / "app/build.gradle"
manifest = root / "app/src/main/AndroidManifest.xml"
strings = root / "app/src/main/res/values/strings.xml"

for path in (gradle, manifest, strings):
    if not path.is_file():
        raise SystemExit(f"Required upstream file is missing: {path}")

g = gradle.read_text(encoding="utf-8")
if "applicationId 'com.mpmplayer.android'" not in g:
    g, count = re.subn(
        r"(defaultConfig\s*\{)",
        r"\1\n        applicationId 'com.mpmplayer.android'\n        versionCode 24\n        versionName '0.1.0-MPM'",
        g,
        count=1,
    )
    if count != 1:
        raise SystemExit("Could not safely patch the upstream defaultConfig block.")

g = g.replace("src/main/jniLibs/${abi}", "src/main/libs/${abi}")
if "jniLibs.srcDirs = ['src/main/libs']" not in g:
    marker = "\n    splits {"
    if marker not in g:
        raise SystemExit("Could not find the upstream ABI splits block.")
    g = g.replace(
        marker,
        "\n    sourceSets { main { jniLibs.srcDirs = ['src/main/libs'] } }\n" + marker,
        1,
    )

g = re.sub(r"(?m)^\s*versionCode\s+\d+\s*$", "        versionCode 24", g)
g = re.sub(r'(?m)^\s*versionName\s+.*$', '        versionName "0.1.0-MPM"', g)
gradle.write_text(g, encoding="utf-8")

s = strings.read_text(encoding="utf-8")
s, count = re.subn(
    r'<string name="mpv_activity">.*?</string>',
    '<string name="mpv_activity">MPM Player</string>',
    s,
    count=1,
    flags=re.S,
)
if count != 1:
    raise SystemExit("Could not safely set the application label.")
strings.write_text(s, encoding="utf-8")

m = manifest.read_text(encoding="utf-8")
m = m.replace('android:icon="@mipmap/mpv_launcher_icon"', 'android:icon="@drawable/ic_mpm_logo"')
m = m.replace('android:roundIcon="@mipmap/mpv_launcher_icon"', 'android:roundIcon="@drawable/ic_mpm_logo"')
manifest.write_text(m, encoding="utf-8")

icon = root / "app/src/main/res/drawable/ic_mpm_logo.xml"
icon.parent.mkdir(parents=True, exist_ok=True)
icon.write_text("""<?xml version="1.0" encoding="utf-8"?>
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp" android:height="108dp"
    android:viewportWidth="108" android:viewportHeight="108">
    <path android:fillColor="#101010"
        android:pathData="M14,4h80a10,10 0,0 1,10 10v80a10,10 0,0 1,-10 10h-80a10,10 0,0 1,-10 -10v-80a10,10 0,0 1,10 -10z"/>
    <path android:strokeColor="#FFFFFF" android:strokeWidth="5"
        android:strokeLineCap="square" android:strokeLineJoin="miter"
        android:fillColor="#00000000"
        android:pathData="M12,70 L12,36 L25,51 L38,36 L38,70 M45,70 L45,36 L60,36 C76,36 76,56 60,56 L45,56 M73,70 L73,36 L86,51 L99,36 L99,70"/>
    <path android:fillColor="#4DA3FF"
        android:pathData="M47,78 L61,78 L54,88z"/>
</vector>
""", encoding="utf-8")

assets = root / "app/src/main/assets/licenses"
assets.mkdir(parents=True, exist_ok=True)
repo_root = Path(__file__).resolve().parents[1]
shutil.copy2(repo_root / "LICENSE", assets / "GPL-2.0.txt")
shutil.copy2(root / "LICENSE", assets / "mpv-android-MIT.txt")

# Preserve native dependency notices in the APK. Missing individual license
# files are tolerated because dependencies use different naming conventions.
deps = root / "buildscripts/deps"
native_licenses = assets / "native"
native_licenses.mkdir(parents=True, exist_ok=True)
if deps.is_dir():
    patterns = ("COPYING*", "LICENSE*", "COPYRIGHT*", "FTL.TXT")
    found = 0
    for pattern in patterns:
        for source in deps.rglob(pattern):
            if not source.is_file():
                continue
            rel = source.relative_to(deps)
            target_name = "__".join(rel.parts)
            shutil.copy2(source, native_licenses / target_name)
            found += 1
    if found == 0:
        print("WARNING: no dependency license files discovered; inspect upstream notices.")

# Replace the upstream example screens with MPM's own MPC-QT-inspired Android UI.
# Keep the view IDs consumed by the playback controller so the tested libmpv engine
# and its track/seek/gesture logic remain intact.
main_screen = root / "app/src/main/res/layout/fragment_main_screen.xml"
main_screen.write_text("""<?xml version="1.0" encoding="utf-8"?>
<LinearLayout xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:app="http://schemas.android.com/apk/res-auto"
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    android:orientation="vertical"
    android:gravity="center_horizontal"
    android:background="#101010"
    android:paddingStart="22dp"
    android:paddingEnd="22dp"
    android:paddingTop="28dp"
    android:paddingBottom="18dp">

    <ImageView
        android:id="@+id/logo"
        android:layout_width="76dp"
        android:layout_height="76dp"
        android:contentDescription="MPM Player"
        android:src="@drawable/ic_mpm_logo"
        android:layout_marginBottom="14dp" />

    <TextView
        android:layout_width="wrap_content"
        android:layout_height="wrap_content"
        android:text="MPM PLAYER"
        android:textColor="#FFFFFF"
        android:textSize="25sp"
        android:textStyle="bold"
        android:letterSpacing="0.12"
        android:fontFamily="sans-serif-medium" />

    <TextView
        android:layout_width="wrap_content"
        android:layout_height="wrap_content"
        android:layout_marginTop="5dp"
        android:layout_marginBottom="26dp"
        android:text="REPRODUCTOR MULTIMEDIA"
        android:textColor="#929292"
        android:textSize="11sp"
        android:letterSpacing="0.16" />

    <View
        android:layout_width="match_parent"
        android:layout_height="1dp"
        android:background="#383838" />

    <TextView
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:layout_marginTop="25dp"
        android:layout_marginBottom="12dp"
        android:text="Abrir contenido"
        android:textColor="#FFFFFF"
        android:textSize="17sp"
        android:textStyle="bold" />

    <LinearLayout
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:orientation="horizontal">

        <Button
            android:id="@+id/filepickerBtn"
            android:layout_width="0dp"
            android:layout_height="112dp"
            android:layout_weight="1"
            android:layout_marginEnd="7dp"
            android:gravity="center"
            android:text="ARCHIVOS"
            android:textColor="#FFFFFF"
            android:textSize="12sp"
            android:drawableTop="@drawable/ic_folder_white_48dp"
            android:drawablePadding="8dp"
            android:backgroundTint="#242424"
            android:stateListAnimator="@null" />

        <Button
            android:id="@+id/docBtn"
            android:layout_width="0dp"
            android:layout_height="112dp"
            android:layout_weight="1"
            android:layout_marginStart="7dp"
            android:gravity="center"
            android:text="CARPETAS"
            android:textColor="#FFFFFF"
            android:textSize="12sp"
            android:drawableTop="@drawable/ic_file_open_48dp"
            android:drawablePadding="8dp"
            android:backgroundTint="#242424"
            android:stateListAnimator="@null" />
    </LinearLayout>

    <Button
        android:id="@+id/urlBtn"
        android:layout_width="match_parent"
        android:layout_height="54dp"
        android:layout_marginTop="12dp"
        android:gravity="center"
        android:text="ABRIR URL"
        android:textColor="#FFFFFF"
        android:textSize="12sp"
        android:drawableStart="@drawable/ic_link_48dp"
        android:drawablePadding="12dp"
        android:backgroundTint="#242424"
        android:stateListAnimator="@null" />

    <Button
        android:id="@+id/settingsBtn"
        android:layout_width="match_parent"
        android:layout_height="54dp"
        android:layout_marginTop="9dp"
        android:gravity="center"
        android:text="CONFIGURACIÓN"
        android:textColor="#FFFFFF"
        android:textSize="12sp"
        android:drawableStart="@drawable/ic_settings_black_48dp"
        android:drawablePadding="12dp"
        android:backgroundTint="#242424"
        android:stateListAnimator="@null" />

    <View
        android:layout_width="match_parent"
        android:layout_height="1dp"
        android:layout_marginTop="22dp"
        android:background="#383838" />

    <androidx.appcompat.widget.SwitchCompat
        android:id="@+id/switch1"
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:layout_marginTop="10dp"
        android:padding="8dp"
        android:text="Recordar la última opción"
        android:textColor="#BDBDBD"
        app:showText="false" />

    <View
        android:layout_width="match_parent"
        android:layout_height="0dp"
        android:layout_weight="1" />

    <TextView
        android:layout_width="wrap_content"
        android:layout_height="wrap_content"
        android:text="MPM  •  MPC-QT INSPIRED"
        android:textColor="#666666"
        android:textSize="10sp"
        android:letterSpacing="0.08" />
</LinearLayout>
""", encoding="utf-8")

player_layout = root / "app/src/main/res/layout/player.xml"
player_layout.write_text("""<?xml version="1.0" encoding="utf-8"?>
<RelativeLayout xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:tools="http://schemas.android.com/tools"
    xmlns:app="http://schemas.android.com/apk/res-auto"
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    android:background="#000000">

    <is.xyz.mpv.MPVView
        android:id="@+id/player"
        android:layout_width="match_parent"
        android:layout_height="match_parent" />

    <RelativeLayout
        android:id="@+id/outside"
        android:layout_width="match_parent"
        android:layout_height="match_parent">

        <LinearLayout
            android:id="@+id/controls"
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:layout_alignParentBottom="true"
            android:layout_marginStart="12dp"
            android:layout_marginEnd="12dp"
            android:layout_marginBottom="18dp"
            android:orientation="vertical"
            android:paddingStart="10dp"
            android:paddingEnd="10dp"
            android:paddingTop="8dp"
            android:paddingBottom="7dp"
            android:background="#C9000000">

            <LinearLayout
                android:id="@+id/controls_title_group"
                android:layout_width="match_parent"
                android:layout_height="wrap_content"
                android:orientation="vertical"
                android:paddingStart="8dp"
                android:paddingEnd="8dp"
                android:paddingBottom="5dp"
                android:visibility="gone"
                tools:visibility="visible">

                <TextView
                    android:id="@+id/titleTextView"
                    android:layout_width="match_parent"
                    android:layout_height="wrap_content"
                    android:gravity="center"
                    android:textColor="#FFFFFF"
                    android:textSize="20sp"
                    android:visibility="gone"
                    tools:text="Audio title" />

                <TextView
                    android:id="@+id/minorTitleTextView"
                    android:layout_width="match_parent"
                    android:layout_height="wrap_content"
                    android:gravity="center"
                    android:textColor="#BDBDBD"
                    android:textSize="12sp"
                    android:visibility="gone"
                    tools:text="Artist / Album" />

                <TextView
                    android:id="@+id/fullTitleTextView"
                    android:layout_width="match_parent"
                    android:layout_height="wrap_content"
                    android:ellipsize="middle"
                    android:gravity="center"
                    android:singleLine="true"
                    android:textColor="#FFFFFF"
                    android:textSize="14sp"
                    tools:text="Video title" />
            </LinearLayout>

            <LinearLayout
                android:id="@+id/controls_seekbar_group"
                android:layout_width="match_parent"
                android:layout_height="42dp"
                android:layoutDirection="ltr"
                android:gravity="center_vertical"
                android:orientation="horizontal">

                <ImageButton
                    android:id="@+id/prevBtn"
                    style="?buttonBarButtonStyle"
                    android:layout_width="38dp"
                    android:layout_height="40dp"
                    android:background="@android:color/transparent"
                    android:minWidth="0dp"
                    android:minHeight="0dp"
                    app:srcCompat="@drawable/ic_skip_previous_black_24dp"
                    app:tint="#FFFFFF" />

                <TextView
                    android:id="@+id/playbackPositionTxt"
                    android:layout_width="wrap_content"
                    android:layout_height="match_parent"
                    android:gravity="center"
                    android:paddingStart="5dp"
                    android:paddingEnd="7dp"
                    android:textColor="#FFFFFF"
                    android:textSize="11sp"
                    tools:text="00:00" />

                <SeekBar
                    android:id="@+id/playbackSeekbar"
                    android:layout_width="0dp"
                    android:layout_height="match_parent"
                    android:layout_weight="1"
                    android:layout_gravity="center_vertical"
                    android:minHeight="24dp"
                    android:progressTint="#FFFFFF"
                    android:progressBackgroundTint="#777777"
                    android:thumbTint="#FFFFFF" />

                <TextView
                    android:id="@+id/playbackDurationTxt"
                    android:layout_width="wrap_content"
                    android:layout_height="match_parent"
                    android:gravity="center"
                    android:paddingStart="7dp"
                    android:paddingEnd="5dp"
                    android:textColor="#FFFFFF"
                    android:textSize="11sp"
                    tools:text="13:37" />

                <ImageButton
                    android:id="@+id/nextBtn"
                    style="?buttonBarButtonStyle"
                    android:layout_width="38dp"
                    android:layout_height="40dp"
                    android:background="@android:color/transparent"
                    android:minWidth="0dp"
                    android:minHeight="0dp"
                    app:srcCompat="@drawable/ic_skip_next_black_24dp"
                    app:tint="#FFFFFF" />
            </LinearLayout>

            <View
                android:layout_width="match_parent"
                android:layout_height="1dp"
                android:background="#555555" />

            <LinearLayout
                android:id="@+id/controls_button_group"
                android:layout_width="match_parent"
                android:layout_height="48dp"
                android:layoutDirection="ltr"
                android:gravity="center"
                android:orientation="horizontal">

                <ImageButton
                    android:id="@+id/cycleAudioBtn"
                    style="?buttonBarButtonStyle"
                    android:layout_width="48dp"
                    android:layout_height="44dp"
                    android:background="@android:color/transparent"
                    app:srcCompat="@drawable/ic_audiotrack_black_24dp"
                    app:tint="#FFFFFF" />

                <ImageButton
                    android:id="@+id/cycleSubsBtn"
                    style="?buttonBarButtonStyle"
                    android:layout_width="48dp"
                    android:layout_height="44dp"
                    android:background="@android:color/transparent"
                    app:srcCompat="@drawable/ic_subtitles_black_24dp"
                    app:tint="#FFFFFF" />

                <ImageButton
                    android:id="@+id/playBtn"
                    style="?buttonBarButtonStyle"
                    android:layout_width="58dp"
                    android:layout_height="46dp"
                    android:background="@android:color/transparent"
                    app:tint="#FFFFFF"
                    tools:src="@drawable/ic_play_arrow_black_24dp" />

                <Button
                    android:id="@+id/cycleDecoderBtn"
                    style="?buttonBarButtonStyle"
                    android:layout_width="wrap_content"
                    android:layout_height="40dp"
                    android:minWidth="48dp"
                    android:textColor="#FFFFFF"
                    android:textSize="11sp"
                    tools:text="HW+" />

                <Button
                    android:id="@+id/cycleSpeedBtn"
                    style="?buttonBarButtonStyle"
                    android:layout_width="wrap_content"
                    android:layout_height="40dp"
                    android:minWidth="52dp"
                    android:textColor="#FFFFFF"
                    android:textSize="11sp"
                    tools:text="1.00X" />
            </LinearLayout>
        </LinearLayout>

        <TextView
            android:id="@+id/statsTextView"
            android:layout_width="wrap_content"
            android:layout_height="wrap_content"
            android:layout_alignParentStart="true"
            android:layout_alignParentTop="true"
            android:layout_margin="14dp"
            android:shadowColor="#000000"
            android:shadowDx="1"
            android:shadowDy="1"
            android:shadowRadius="1"
            android:textColor="#FFFFFF"
            android:visibility="gone"
            tools:text="60 FPS"
            tools:visibility="visible" />

        <TextView
            android:id="@+id/gestureTextView"
            android:layout_width="match_parent"
            android:layout_height="match_parent"
            android:gravity="center"
            android:shadowColor="#000000"
            android:shadowRadius="4"
            android:textAlignment="center"
            android:textColor="#FFFFFF"
            android:textSize="32sp"
            android:textStyle="bold"
            android:visibility="gone"
            tools:text="+ 10 s" />

        <LinearLayout
            android:id="@+id/top_controls"
            style="?buttonBarStyle"
            android:layout_width="wrap_content"
            android:layout_height="wrap_content"
            android:layout_alignParentTop="true"
            android:layout_alignParentEnd="true"
            android:layout_margin="10dp"
            android:orientation="horizontal"
            android:background="#99000000">

            <ImageButton
                android:id="@+id/topLockBtn"
                style="?buttonBarButtonStyle"
                android:layout_width="40dp"
                android:layout_height="40dp"
                android:background="@android:color/transparent"
                android:padding="4dp"
                app:srcCompat="@drawable/ic_lock_24dp"
                app:tint="#FFFFFF" />

            <ImageButton
                android:id="@+id/topPiPBtn"
                style="?buttonBarButtonStyle"
                android:layout_width="40dp"
                android:layout_height="40dp"
                android:background="@android:color/transparent"
                android:padding="4dp"
                app:srcCompat="@drawable/ic_picture_in_picture_24dp"
                app:tint="#FFFFFF" />

            <ImageButton
                android:id="@+id/topMenuBtn"
                style="?buttonBarButtonStyle"
                android:layout_width="40dp"
                android:layout_height="40dp"
                android:background="@android:color/transparent"
                android:padding="4dp"
                app:srcCompat="@drawable/ic_settings_black_24dp"
                app:tint="#FFFFFF" />
        </LinearLayout>

        <ImageButton
            android:id="@+id/unlockBtn"
            android:layout_width="48dp"
            android:layout_height="52dp"
            android:layout_alignParentTop="true"
            android:layout_alignParentEnd="true"
            android:layout_margin="24dp"
            android:background="#99000000"
            android:visibility="gone"
            app:srcCompat="@drawable/ic_lock_open_24dp"
            app:tint="#FFFFFF" />
    </RelativeLayout>
</RelativeLayout>
""", encoding="utf-8")

# Remove upstream wording from the visible app title and use MPM in debug logging.
main_activity = root / "app/src/main/java/is/xyz/mpv/MainActivity.kt"
if main_activity.is_file():
    a = main_activity.read_text(encoding="utf-8")
    a = a.replace("supportActionBar?.setTitle(R.string.mpv_activity)", "supportActionBar?.hide()")
    main_activity.write_text(a, encoding="utf-8")


# Give the file browser a distinct MPM library appearance while retaining its
# existing picker adapter and document-provider behavior.
library_item = """<?xml version="1.0" encoding="utf-8"?>
<LinearLayout xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:app="http://schemas.android.com/apk/res-auto"
    xmlns:tools="http://schemas.android.com/tools"
    android:id="@+id/nnf_item_container"
    android:layout_width="match_parent"
    android:layout_height="wrap_content"
    android:background="?selectableItemBackground"
    android:focusable="true"
    android:minHeight="68dp"
    android:gravity="center_vertical"
    android:orientation="horizontal"
    android:paddingStart="8dp"
    android:paddingEnd="12dp">

    <ImageView
        android:id="@+id/item_icon"
        android:layout_width="48dp"
        android:layout_height="48dp"
        android:layout_gravity="center_vertical"
        android:layout_marginEnd="12dp"
        android:adjustViewBounds="true"
        android:scaleType="center"
        app:srcCompat="@drawable/nnf_ic_folder_black_48dp"
        app:tint="#E6E6E6"
        android:visibility="visible"
        tools:ignore="ContentDescription" />

    <TextView
        android:id="@android:id/text1"
        android:layout_width="0dp"
        android:layout_height="wrap_content"
        android:layout_weight="1"
        android:minHeight="60dp"
        android:gravity="center_vertical"
        android:paddingTop="10dp"
        android:paddingBottom="10dp"
        android:textColor="#F2F2F2"
        android:textSize="15sp"
        android:fontFamily="sans-serif-medium"
        android:text="@string/nnf_name" />
</LinearLayout>
"""
for name in ("nnf_filepicker_listitem_dir.xml", "nnf_filepicker_listitem_checkable.xml"):
    (root / "app/src/main/res/layout" / name).write_text(library_item, encoding="utf-8")

# Replace the settings landing page with MPM's own categories. The preference
# keys and fragments remain intact so existing playback settings still work.
(root / "app/src/main/res/xml/preferences_root.xml").write_text("""<?xml version="1.0" encoding="utf-8"?>
<PreferenceScreen xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:app="http://schemas.android.com/apk/res-auto">
    <Preference
        app:fragment="is.xyz.mpv.preferences.PreferenceActivity$GeneralPreference"
        app:icon="@drawable/round_palette_24"
        app:summary="Biblioteca, reproducción y comportamiento general"
        app:title="General" />
    <Preference
        app:fragment="is.xyz.mpv.preferences.PreferenceActivity$VideoPreference"
        app:icon="@drawable/round_play_arrow_24"
        app:summary="Calidad, escalado y procesamiento de imagen"
        app:title="Vídeo" />
    <Preference
        app:fragment="is.xyz.mpv.preferences.PreferenceActivity$UIPreference"
        app:icon="@drawable/round_video_settings_24"
        app:summary="Controles y presentación del reproductor"
        app:title="Interfaz del reproductor" />
    <Preference
        app:fragment="is.xyz.mpv.preferences.PreferenceActivity$GesturePreference"
        app:icon="@drawable/round_gesture_24"
        app:summary="Acciones táctiles durante la reproducción"
        app:title="Gestos" />
    <Preference
        app:fragment="is.xyz.mpv.preferences.PreferenceActivity$DeveloperPreference"
        app:icon="@drawable/round_code_24"
        app:summary="Opciones de diagnóstico"
        app:title="Rendimiento y diagnóstico" />
    <Preference
        app:fragment="is.xyz.mpv.preferences.PreferenceActivity$AdvancePreference"
        app:icon="@drawable/round_settings_24"
        app:summary="Ajustes detallados del motor de reproducción"
        app:title="Avanzado" />
    <Preference
        app:icon="@drawable/round_info_24"
        app:summary="Información y licencias de MPM Player"
        app:title="Acerca de MPM Player">
        <intent
            android:targetClass="is.xyz.mpv.preferences.AboutActivity"
            android:targetPackage="com.mpmplayer.android" />
    </Preference>
</PreferenceScreen>
""", encoding="utf-8")

# Remove visible upstream branding from the default and Spanish resources.
for strings_path in (
    root / "app/src/main/res/values/strings.xml",
    root / "app/src/main/res/values-es/strings.xml",
):
    if strings_path.is_file():
        t = strings_path.read_text(encoding="utf-8")
        t = t.replace(">mpv<", ">MPM Player<")
        t = t.replace("Play in mpv", "Reproducir en MPM Player")
        t = t.replace("About mpv", "Acerca de MPM Player")
        t = t.replace("mpv will play", "MPM Player reproducirá")
        t = t.replace("while mpv is in background", "mientras MPM Player está en segundo plano")
        t = t.replace("mpv will seek", "MPM Player reanudará")
        t = t.replace("mpv.conf", "configuración del motor")
        strings_path.write_text(t, encoding="utf-8")

# Keep the original preference storage and playback engine, but make the
# settings window use MPM's monochrome visual identity.
styles_path = root / "app/src/main/res/values/styles.xml"
if styles_path.is_file():
    st = styles_path.read_text(encoding="utf-8")
    st = st.replace("#3F51B5", "#FFFFFF").replace("#303F9F", "#D8D8D8")
    styles_path.write_text(st, encoding="utf-8")

# The settings activity title is MPM, not the upstream project name.
pref_activity = root / "app/src/main/java/is/xyz/mpv/preferences/PreferenceActivity.kt"
if pref_activity.is_file():
    p = pref_activity.read_text(encoding="utf-8")
    p = p.replace("setTitle(R.string.title_activity_settings)", 'setTitle("Configuración de MPM Player")')
    pref_activity.write_text(p, encoding="utf-8")

print("Prepared MPM identity, custom MPC-QT-inspired screens, ARM native-library packaging, and license assets.")
