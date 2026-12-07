# MPM Player — aplicación Android independiente

Este módulo es la nueva aplicación Android de MPM Player. No depende de las actividades, fragmentos, preferencias, explorador ni controles de mpv-android.

- Identificador Android: `com.mpmplayer.android`
- Interfaz y ajustes: código propio en `app/src/main/java/com/mpmplayer/android`
- Reproductor: vista, controles, selección de pistas y menús propios.
- Motor: libmpv nativo, accesible únicamente mediante un puente JNI mínimo.
- ABI objetivo: ARMv7a y ARM64.

El puente JNI conserva temporalmente el nombre de clase que espera el código nativo de libmpv; no incorpora pantallas ni recursos de mpv-android. Los binarios nativos se copian al módulo desde la compilación fijada del motor. La app se compila por separado.

Esta primera base necesita validación real de compilación y reproducción antes de considerarse lista para instalar. Las funciones de biblioteca, miniaturas, reanudación persistente, listas de reproducción y servicio de reproducción en segundo plano se completarán en etapas posteriores.
