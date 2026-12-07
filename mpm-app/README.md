# MPM Player — aplicación Android independiente

MPM Player se reconstruye como una aplicación Android propia, con interfaz, biblioteca, ajustes, iconos, reproductor y puente JNI desarrollados para este proyecto.

## Identidad y plataforma
- Identificador: com.mpmplayer.android
- Nombre: MPM Player
- Android mínimo: Android 11 (API 30)
- Arquitecturas previstas: ARMv7a y ARM64
- Interfaz: Kotlin y vistas Android propias
- Motor interno previsto: libmpv, compilado directamente desde su código fuente oficial

## Independencia
Este proyecto no utiliza código, clases, JNI, renderizador, recursos, scripts de compilación ni APK/AAR de mpv-android. El puente nativo de MPM y la integración de vídeo se implementarán desde cero contra la API pública de libmpv.

## Diseño
La dirección visual es una interpretación móvil original del estilo clásico MPC-HC/MPC-QT: monocromo, controles compactos, pictogramas propios, barra de progreso y menús sencillos. No se copian recursos ni código de MPC-QT.

## Estado
La interfaz propia está en desarrollo. La integración anterior que dependía de mpv-android se retiró. La nueva compilación nativa de libmpv, el puente JNI de MPM y el renderizado Android independiente aún deben completarse y probarse antes de generar un APK instalable.
