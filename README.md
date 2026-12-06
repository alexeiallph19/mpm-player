# MPM Player

Reproductor multimedia para Android. La reproducción local se está migrando a **libmpv**; LibVLC queda aislado para el descubrimiento y la emisión a dispositivos compatibles.

## Motor y compatibilidad

- Motor local: libmpv, construido desde las fuentes de [mpv-android](https://github.com/mpv-android/mpv-android).
- Revisión fijada: `1d3d90ab7c4f5f2e8939f90855b0ba56722851e3`.
- Arquitecturas: `armeabi-v7a`, `arm64-v8a`, `x86` y `x86_64`.
- API mínima de Android: 23.
- La integración nativa se compila desde las fuentes; no depende de descargar un AAR opaco con el motor ya compilado.
- Las referencias funcionales son MPC-HC y las referencias visuales son MPC-QT. MPM Player es un proyecto independiente y no oficial.

## Compilación

El workflow de GitHub Actions compila libmpv para las cuatro ABI y después genera los APK firmados. El script reproducible es `scripts/build-mpv-native.sh`; necesita el checkout de mpv-android en `.mpv-android` en la revisión indicada.

La firma de release conserva el applicationId y la configuración de firma ya existente para permitir actualizar la instalación actual cuando se publique una versión válida.

## Licencias

- El código fuente de MPM Player se identifica como **GNU GPL-2.0-or-later**.
- El paquete binario que integra FFmpeg con `--enable-gpl` y `--enable-version3`, junto con Mbed TLS 3, se distribuye bajo **GNU GPL-3.0-or-later**.
- Los puentes Kotlin copiados de mpv-android conservan su licencia MIT.
- LibVLC conserva su licencia LGPL-2.1-or-later; los componentes de interfaz derivados de VLC for Android se mantienen bajo GPL-2.0-or-later.
- Los textos de licencia y avisos de las bibliotecas nativas se incluyen en la aplicación y se pueden consultar desde **Ayuda → Licencias de código abierto**.

Consulta [COPYING](COPYING), [LICENSES](LICENSES/) y [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) para los textos y atribuciones completos.
