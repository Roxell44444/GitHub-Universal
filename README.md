# GitHub Universal — Android 0.6.0 (reconstrucción del proyecto)

Aplicación Android para descubrir proyectos públicos de GitHub, comprender sus requisitos y preparar una ruta de instalación con una interfaz sencilla.

## Incluido en esta reconstrucción

- Kotlin + Jetpack Compose con navegación sencilla.
- Búsqueda en GitHub por nombre, función o tecnología mediante la API pública.
- Favoritos guardados en el almacenamiento privado de la aplicación.
- Lectura del árbol Git de los repositorios y de manifiestos comunes.
- Análisis estático de tecnologías, posibles puntos de entrada y señales de riesgo.
- Clasificador explicable para sugerir Android, remoto, escritorio o revisión manual.
- Plan de instalación en lenguaje sencillo.
- Diagnóstico básico del dispositivo Android.
- Pruebas unitarias para el clasificador, analizador y planificador.
- CI para ejecutar pruebas y generar un APK de depuración como artefacto.

## Abrir y compilar

Requisitos:
- JDK 17.
- Android SDK Platform 37 y Build Tools 37.0.0.
- Gradle 9.8.2 / AGP 9.5.0.
- Android Studio reciente compatible con AGP 9.5.0.

Comandos desde la raíz:

```bash
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleDebug
```

El APK se genera en `app/build/outputs/apk/debug/app-debug.apk`.

GitHub Actions ejecuta las pruebas y compila el APK en cada push a `main`. El artefacto queda disponible durante 14 días cuando el workflow finaliza correctamente.

## Estado funcional y límites

La búsqueda, favoritos, inspección estática y generación de planes están conectados. Esta versión todavía no instala ni ejecuta código arbitrario de repositorios. Los motores Python/Node/JVM, Linux userland y la conexión remota deben integrarse y probarse por separado antes de habilitar ejecución.

El análisis es heurístico. No es antivirus, auditoría de seguridad ni garantía de compatibilidad. Los scripts de instalación y hooks de dependencias nunca se ejecutan durante el análisis.

## Seguridad y privacidad

- Solo se consultan repositorios públicos sin token personal.
- Los favoritos se guardan localmente.
- No se descargan ni ejecutan binarios ni scripts para realizar el análisis.
- La red se usa para consultar GitHub; no se envían archivos locales del usuario.
- La ejecución de terceros seguirá deshabilitada hasta disponer de aislamiento, límites y consentimiento específico.

Consulta:
- [Arquitectura 0.6](docs/ARCHITECTURE-0.6.md)
- [Matriz de compatibilidad](docs/COMPATIBILITY-MATRIX.md)
- [Modelo de seguridad](docs/SECURITY-MODEL.md)
