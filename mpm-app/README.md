# MPM Player — aplicación Android independiente

MPM Player se está reconstruyendo como una aplicación Android propia. No incorpora las pantallas, el explorador, los ajustes ni los controles de mpv-android.

## Identidad y plataforma

- Identificador Android: `com.mpmplayer.android`
- Nombre visible: **MPM Player**
- Android mínimo: Android 11 (API 30)
- ABI: ARMv7a y ARM64
- Interfaz: Kotlin y vistas Android propias
- Motor interno: libmpv, oculto tras un puente JNI

## Interfaz y reproducción

La dirección visual es una interpretación móvil original del estilo clásico MPC-HC/MPC-QT: monocromo, controles compactos, pictogramas propios, barra de progreso y menús sencillos. No se copian pantallas, iconos, logotipos ni código de MPC-QT.

La base actual incluye:
- Inicio propio con acceso a archivos y ajustes.
- Reproductor propio con controles de reproducción, búsqueda, audio y subtítulos.
- Selección de pistas con información de idioma, códec, canales y pista predeterminada.
- Control de velocidad de reproducción.
- Preferencias de decodificación, reanudación, pantalla encendida y orientación.
- Guardado de permisos de lectura y posición de reproducción.

## Licencias y código fuente

Consulta [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) y [SOURCE_CODE.md](SOURCE_CODE.md) antes de redistribuir binarios. El código y los recursos de MPM son independientes; el motor nativo y sus dependencias conservan sus licencias y avisos originales. MPC-QT se usa como referencia, no como código o recursos incorporados.

## Estado

El workflow compila la variante `assembleRelease`, firma el APK con la clave de MPM y comprueba el identificador del paquete, Android mínimo y las bibliotecas nativas ARMv7a/ARM64 antes de publicar el artefacto de prueba.\n\nEsta es una reconstrucción en desarrollo. Las pruebas reales de reproducción en dispositivos ARM siguen siendo necesarias antes de considerar el reproductor terminado. No se debe instalar el APK hasta que la compilación, la firma, los ABI y la reproducción real hayan sido verificados.
