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

MPM Player se distribuye bajo GNU GPL v2 o cualquier versión posterior en lo que respecta a la obra derivada que incorpora estos componentes. Las dependencias de terceros conservan sus respectivas licencias. En particular, LibVLC mantiene la licencia indicada por VideoLAN para esa biblioteca.

La interfaz y la integración en MPM Player han sido adaptadas; MPM Player no es una versión oficial de VLC ni está afiliado a VideoLAN.
## Integración Android de libmpv

- Proyecto de referencia: https://github.com/mpv-android/mpv-android
- Revisión fijada para la integración: `1d3d90ab7c4f5f2e8939f90855b0ba56722851e3`
- Archivos de puente Kotlin incorporados desde ese proyecto: `MPVLib.kt` y `BaseMPVView.kt`.
- Licencia de esos archivos: MIT. Texto completo en `LICENSES/MPV-ANDROID-MIT.txt` y en los assets de la aplicación.
- La integración del motor nativo se compilará desde las fuentes fijadas; no se distribuyen binarios descargados de terceros sin trazabilidad.

El código de mpv y las bibliotecas nativas conservan sus licencias respectivas. El script de compilación de MPM elimina la opción FFmpeg `--enable-version3` del script upstream y mantiene `--enable-gpl`, para evitar activar componentes GPLv3 en esta combinación. Esta configuración debe volver a auditarse si cambian la revisión de mpv-android, FFmpeg o sus opciones de compilación.
