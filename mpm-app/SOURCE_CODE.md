# Código fuente correspondiente

El código de la aplicación MPM y sus herramientas de compilación se publican en este repositorio.

El motor se integrará directamente desde el proyecto oficial:
- Proyecto: https://github.com/mpv-player/mpv
- API pública: libmpv/client.h y libmpv/render.h
- Integración Android: puente JNI y renderizador EGL/Android propios de MPM.
- Toolchain: Android SDK y NDK oficiales.

Antes de distribuir un APK se documentarán aquí la revisión exacta de mpv, las revisiones de FFmpeg y demás dependencias nativas, los parches aplicados, las opciones de configuración y los scripts completos usados para compilar. También se publicará el código fuente correspondiente y los avisos exigidos por cada licencia copyleft.

No se reutilizarán los scripts ni la integración de mpv-android.
