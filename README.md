# GitHub Universal — Android · base 0.6 en desarrollo

Aplicación Android para descubrir, preparar y ejecutar la mayor cantidad práctica de herramientas de GitHub desde una interfaz sencilla. El objetivo es que el usuario seleccione una herramienta y use botones, sin escribir comandos.

## Ya desarrollado en el código fuente de la entrega 0.5.1

- App Android en Kotlin y Jetpack Compose: inicio, exploración, guardadas y ejecución.
- Búsqueda de repositorios públicos, ficha, README, árbol de archivos y favoritos.
- Plan de preparación y diagnóstico del dispositivo: Android, ABI, núcleos, RAM y almacenamiento.
- Clasificación preliminar de herramientas exclusivas de Windows/macOS/Linux de escritorio, dependencias CUDA/GPU, Docker, privilegios y runtimes ausentes.
- Descarga de ZIP GitHub a almacenamiento privado, con protección contra ZIP Slip y límites de tamaño/archivos.
- Primer motor local real: Python 3.11 integrado con Chaquopy 17.2.0, para ABI ARMv7, ARM64, x86 y x86_64.
- Selector de script Python, revisión de requirements.txt, aviso de manifiestos no interpretados, consentimiento antes de ejecutar, salida limitada, botón de detener y límite de 10 minutos.
- Biblioteca inicial: requests 2.34.2.

## Nueva base 0.6 en desarrollo\n\n- Arquitectura modular documentada en `docs/ARCHITECTURE-0.6.md`.\n- Matriz honesta de compatibilidad multiplataforma en `docs/COMPATIBILITY-MATRIX.md`.\n- Primer clasificador Kotlin explicable: detecta ejecutables Windows/macOS/Linux, Docker, requisitos de kernel, CUDA/GPU, GUI de escritorio y lenguajes.\n- Pruebas unitarias del clasificador para rutas locales, remotas y no compatibles.\n\nEste clasificador es un prediagnóstico basado en evidencias; no garantiza que un repositorio sea seguro ni que funcione.\n\n## Límites actuales

- La ejecución Python ocurre en un proceso Android separado, pero **no es una sandbox fuerte**: comparte UID, permisos e Internet con la aplicación.
- No se instala pip de forma dinámica. Los paquetes no incluidos o las dependencias no verificadas pueden impedir la ejecución.
- Node.js, Java/JVM, compiladores, Linux de usuario general y ejecución remota Windows/Linux/GPU aún no están integrados.
- Un .exe de Windows, un .dmg/macOS, un paquete Linux de escritorio o una herramienta que necesita CUDA/controladores del kernel no se puede ejecutar directamente en Android. La app debe informar el motivo y ofrecer una ruta remota compatible cuando exista.
- El análisis preliminar no certifica la seguridad del código de terceros.

## Compilación y estado de entrega

La iteración 0.5.1 está empaquetada como código fuente, pero aún no se ha validado una compilación Android completa ni se ha generado un APK. Se necesita ejecutar Gradle/Chaquopy en Android Studio o CI con Android SDK y confirmar las pruebas en un dispositivo.

**Importante:** el repositorio remoto todavía no contiene todos los archivos del proyecto Android de esta iteración. No considerar que GitHub Actions haya compilado la entrega 0.5.1 hasta sincronizar el proyecto completo y obtener un workflow verde.

## Principios

- Interfaz intuitiva, sin exigir escribir código ni comandos.
- Prioridad a motores gratuitos y de código abierto.
- No ejecutar scripts descargados automáticamente.
- Confirmación antes de ejecutar código de terceros.
- Explicar con claridad requisitos, incompatibilidades, cuotas y costes si se añade ejecución remota.
