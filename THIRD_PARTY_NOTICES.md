# Avisos de terceros

MPM Player incorpora componentes de interfaz derivados del proyecto VLC for Android de VideoLAN.

- Proyecto original: https://github.com/videolan/vlc-android
- Revisión consultada: 57fe6cf2fa308a9a20f8945a71b1a581cfff942d
- Licencia de los componentes VLC copiados/adaptados: GNU GPL versión 2 o, a elección, cualquier versión posterior.
- Licencia completa: `COPYING`.

## Componentes incorporados o adaptados

- `vlc_seekbar_track.xml`: basado en el drawable `po_seekbar_video.xml`.
- `vlc_seekbar_thumb.xml`, `vlc_seekbar_thumb_normal.xml` y `vlc_seekbar_thumb_pressed.xml`: basados en los drawables de thumb de VLC.
- `VlcAccessibleSeekBar.kt`: adaptación independiente de la lógica de accesibilidad de `AccessibleSeekBar.kt`.

Los archivos adaptados incluyen avisos de atribución. Los cambios específicos de MPM Player están identificados en el código.

MPM Player se distribuye bajo GNU GPL v2 o cualquier versión posterior en lo que respecta a la obra derivada que incorpora estos componentes. Las dependencias de terceros conservan sus respectivas licencias. LibVLC Android AAR 3.7.7 se conserva únicamente para descubrimiento y emisión a dispositivos; el motor LibVLC se distribuye bajo LGPL-2.1-or-later. El texto de la LGPL se incluye en `licenses/LibVLC-LGPL-2.1.txt`; los componentes VLC derivados de la app siguen bajo GPL-2.0-or-later.

La interfaz y la integración en MPM Player han sido adaptadas; MPM Player no es una versión oficial de VLC ni está afiliado a VideoLAN.
## Integración Android de libmpv

- Proyecto de referencia: https://github.com/mpv-android/mpv-android
- Revisión fijada para la integración: `1d3d90ab7c4f5f2e8939f90855b0ba56722851e3`
- Archivos de puente Kotlin incorporados desde ese proyecto: `MPVLib.kt` y `BaseMPVView.kt`.
- Licencia de esos archivos: MIT. Texto completo en `LICENSES/MPV-ANDROID-MIT.txt` y en los assets de la aplicación.
- La integración del motor nativo se compilará desde las fuentes fijadas; no se distribuyen binarios descargados de terceros sin trazabilidad.
## Bibliotecas nativas de reproducción

La compilación fija mpv-android en `1d3d90ab7c4f5f2e8939f90855b0ba56722851e3` y construye las bibliotecas desde sus fuentes. El script de MPM conserva la configuración upstream de FFmpeg `--enable-{gpl,version3}`. Mbed TLS 3 requiere `--enable-version3`; por eso el conjunto de bibliotecas nativas y el APK se distribuyen bajo GPL-3.0-or-later. El código fuente del proyecto sigue siendo GPL-2.0-or-later, cuya cláusula `or later` permite esa distribución.

Componentes nativos y licencias declaradas por sus proyectos upstream:

- libmpv: GPL-2.0-or-later.
- FFmpeg: GPL-3.0-or-later para esta configuración (`--enable-gpl` + `--enable-version3`).
- Mbed TLS 3: Apache-2.0.
- dav1d: BSD-2-Clause.
- libxml2: MIT.
- fontconfig: HPND.
- FreeType: FTL o GPL-2.0-or-later.
- FriBidi: LGPL-2.1-or-later.
- HarfBuzz: MIT.
- libunibreak: Zlib.
- libass: ISC.
- Lua: MIT.
- libplacebo: LGPL-2.1-or-later.
- curl: MIT.
- Kotlin standard library, AndroidX y Material Components: Apache-2.0.

Los textos de licencia de las fuentes nativas descargadas se copian automáticamente a `app/src/main/assets/licenses/native/` durante la compilación. El texto MIT de los puentes Kotlin de mpv-android se incluye por separado en `licenses/MPV-ANDROID-MIT.txt`. El código fuente MPM continúa identificado como GPL-2.0-or-later. El paquete binario que incluye FFmpeg/Mbed TLS 3 se distribuye bajo GPL-3.0-or-later; ambos textos se incluyen en la aplicación.

MPC-HC y MPC-QT son referencias funcionales y visuales; no se incorporan archivos de código fuente de esos proyectos en esta integración.
