# Motor multimedia propio de MPM

## Objetivo
MPM usará la API pública de libmpv directamente. No se importará ni portará el wrapper MPVLib de mpv-android.

## Componentes que MPM implementará
1. MpmEngine.kt: API Kotlin propia para crear, configurar y controlar la instancia libmpv.
2. mpm_jni.cpp: puente JNI escrito para MPM, con acceso a la API pública mpv/client.h.
3. Renderizador: integración EGL/OpenGL ES propia sobre SurfaceView, usando mpv/render.h y mpv/render_gl.h.
4. Gestión de archivos Android: apertura mediante Storage Access Framework y descriptores de archivo.
5. Compilación: scripts propios para Android NDK, libmpv y las dependencias habilitadas, con revisiones fijadas y licencias registradas.

## Reglas
- No incluir paquetes is.xyz.mpv.
- No cargar libplayer.so ni ninguna biblioteca auxiliar proveniente de mpv-android.
- No ejecutar scripts de mpv-android.
- No copiar código, recursos, pantallas o actividades de mpv-android.
- No publicar un APK hasta que el motor propio, el renderizado, audio, subtítulos, ambos ABI y la firma estén verificados.

## Estado actual
La integración anterior basada en mpv-android se ha retirado de la rama. El nuevo puente JNI y el renderizador propio son trabajo pendiente; por tanto, la compilación de APK queda pausada mientras se implementan y validan.
