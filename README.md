# GitHub Universal — Android · base 0.6 en desarrollo

Aplicación Android para descubrir, preparar y ejecutar la mayor cantidad práctica de herramientas de GitHub desde una interfaz sencilla. El objetivo es que el usuario seleccione una herramienta y use botones, sin escribir comandos.

## Base funcional de la entrega 0.5.1

- App Android Kotlin/Jetpack Compose: inicio, exploración, guardadas y ejecución.
- Búsqueda de repositorios públicos, ficha, README, árbol de archivos y favoritos.
- Diagnóstico del dispositivo: Android, ABI, núcleos, RAM y almacenamiento.
- Descarga ZIP a almacenamiento privado, con protección contra ZIP Slip y límites.
- Motor local Python 3.11 con Chaquopy 17.2.0; selector de script, revisión de requirements.txt, consentimiento, salida limitada, cancelación y timeout.
- Clasificación preliminar de requisitos de Windows/macOS/Linux, Docker, CUDA/GPU, kernel y runtimes.

## Nueva base 0.6 en desarrollo

- Arquitectura modular: [docs/ARCHITECTURE-0.6.md](docs/ARCHITECTURE-0.6.md).
- Matriz de compatibilidad: [docs/COMPATIBILITY-MATRIX.md](docs/COMPATIBILITY-MATRIX.md).
- Modelo de seguridad: [docs/SECURITY-MODEL.md](docs/SECURITY-MODEL.md).
- Clasificador Kotlin explicable para sugerir ruta local, remota, escritorio o revisión manual.
- Analizador estático de manifiestos, archivos de bloqueo, tecnologías, puntos de entrada y señales de riesgo.
- Pruebas unitarias para clasificador y analizador.

El clasificador y el analizador son preevaluaciones heurísticas; no certifican seguridad ni garantizan que un proyecto funcione.

## Límites actuales

- El motor Python no constituye una sandbox fuerte: comparte UID, permisos y conectividad de la aplicación.
- No se instala cualquier dependencia pip automáticamente. Los paquetes no disponibles para Android pueden fallar.
- Node.js, Java/JVM, WASM, Linux userland/PRoot, agente de PC y ejecución remota aún no están integrados.
- Un ejecutable Windows, paquete macOS/Linux de escritorio o herramienta que requiera CUDA/controladores del kernel no se ejecuta directamente en Android.
- No se deben ejecutar automáticamente scripts de instalación, hooks ni comandos encontrados en README.

## Estado de compilación y entrega

El código fuente Android completo de la iteración 0.5.1 no está actualmente sincronizado en este repositorio remoto. Por tanto, todavía no se puede afirmar que el repositorio compile ni que exista un APK generado desde esta rama. Se necesita restaurar el proyecto Android completo y validar Gradle/Chaquopy en Android SDK/CI y en un dispositivo real.

## Principios

- Interfaz intuitiva, sin exigir escribir código ni comandos.
- Prioridad a motores gratuitos y de código abierto.
- Consentimiento claro antes de ejecutar código de terceros.
- Explicar incompatibilidades y ofrecer rutas alternativas cuando existan.
- No prometer compatibilidad universal ni ocultar costes de servicios externos.
