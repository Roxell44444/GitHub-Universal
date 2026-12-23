# GitHub Universal — Android 0.8.x

GitHub Universal es una plataforma Android orientada a **ejecutar herramientas y proyectos de GitHub**. El usuario selecciona un repositorio y la aplicación fija una versión exacta del código; después el agente del PC detecta el sistema de inicio y prepara el entorno de ejecución sin exigir que el usuario elija manualmente lenguaje, runtime o archivo principal. El catálogo y el diagnóstico son internos: la experiencia principal es ejecutar, ver la salida y recuperar los archivos generados.

## Funciones actuales

- Búsqueda de repositorios públicos GitHub, ficha básica y favoritos locales.
- Inspección estática de README, árbol y manifiestos; se fija el análisis a un commit SHA.
- Detección de Python, Node.js, JVM, Rust, Go, C/C++, PHP, Ruby, Perl, Lua, Shell, R, Julia, Dart, Swift, .NET, WebAssembly y Docker/OCI.
- Diagnóstico básico del teléfono (Android, ABI, núcleos, RAM y almacenamiento).
- Selección automática del sistema de inicio a partir de manifiestos y archivos del repositorio.
- Ejecución local de un solo paso en Termux: descarga commit fijado, prepara runtime/dependencias habituales y lanza el proyecto.
- Envío al agente PC con detección automática, argumentos opcionales y seguimiento del resultado.
- Agente PC autoalojado que prepara y ejecuta proyectos CLI en contenedores con límites de recursos.
- Integración experimental opcional con DeepSeek Harness desde el PC: tareas sobre commits fijados, aprobaciones individuales, cancelación y revisión de diffs desde Android.
- Preparación opcional de dependencias mediante adaptadores de paquetes, solo con autorización de red.
- Consulta y descarga de archivos generados, con validación de rutas, tamaño y SHA-256.
- Pruebas Kotlin/Node y compilación de APK mediante GitHub Actions.

## Motores y alcance real

### En el teléfono Android
Termux es opcional y debe instalarse por separado. El botón de ejecución automática descarga el commit fijado e intenta preparar y ejecutar proyectos Node/npm, Python, Go, Rust/Cargo, PHP/Composer, Ruby/Bundler, Make, CMake y scripts de inicio comunes. Si no reconoce un proyecto, no afirma haberlo ejecutado. La compatibilidad real depende de Android, arquitectura, paquetes y bibliotecas nativas.

Termux no es un sandbox: el código que se ejecute hereda el acceso a los archivos y permisos disponibles para Termux. Por eso el usuario debe confirmar cada operación y no ejecutar repositorios no confiables en este motor.

### En un PC propio
La carpeta pc-agent/ contiene un agente autoalojado para Windows/macOS/Linux con Node.js, Git, OpenSSL y Docker. No necesita contratar un servidor. El motor remoto incluye runtimes predefinidos para Python, Node.js/TypeScript, Java, Maven, Gradle, Go, Rust/Cargo, C/C++, PHP/Composer, Ruby/Bundler, Perl, Lua, Shell, R, Julia, Dart, Swift, .NET, WebAssembly/WASI y una imagen Linux general para Make/CMake/Meson.

Los trabajos se fijan a un commit SHA, se ejecutan sin red por defecto, dentro de una imagen permitida, con el código fuente en solo lectura y copia temporal escribible, límites de CPU/memoria/procesos/tiempo y directorio de salida separado. La red se permite únicamente con consentimiento explícito. Se recuperan hasta 250 archivos y 100 MiB de artefactos, retenidos hasta 24 horas en el PC.

El modo automático reconoce patrones de proyectos habituales (Node/npm, Python, Go, Rust/Cargo, .NET, Ruby, Dart, Swift, Julia y WebAssembly, además de entradas CLI sencillas). La preparación de dependencias está conectada a adaptadores específicos; no se ejecutan silenciosamente y requieren que el usuario autorice acceso a la red. La preparación remota de npm mantiene desactivados los scripts de ciclo de vida. En Termux, la ejecución local de un repositorio puede activar scripts de instalación o compilación dentro del entorno de Termux tras una confirmación explícita.

Cuando no reconoce cómo iniciar el código, el agente puede buscar el último GitHub Release y seleccionar un binario Linux que coincida con la arquitectura del contenedor. Comprueba el tamaño de descarga y el SHA-256 si GitHub publica ese digest. La ejecución de binarios de Releases solo es posible cuando el publicador ofrece un artefacto Linux compatible.

El agente PC es un ejecutor CLI, no una máquina virtual universal de escritorio: todavía no ejecuta aplicaciones GUI Windows/macOS, no proporciona GPU CUDA por defecto, ni convierte un contenedor Linux en Windows o macOS. Dockerfiles/Compose de terceros, controladores, módulos de kernel, hardware conectado y proyectos con procesos de instalación especiales necesitan motores propios. La meta es ampliar progresivamente los adaptadores de ejecución, no prometer que cualquier repositorio funcionará sin importar sus requisitos.

### Motores pendientes de integrar
- PC agent con GUI y streaming de escritorio.
- Adaptador GPU/CUDA y dispositivos físicos.
- Ejecución aislada de Dockerfiles/Compose definidos por terceros.
- Aislamiento fuerte de procesos Linux dentro del propio Android.
- Adaptadores adicionales para gestores de paquetes, servicios, bases de datos y herramientas que requieran configuración especial.

El analizador es heurístico: no es antivirus, auditoría de seguridad ni garantía de compatibilidad.

## Compilar Android

Requisitos: JDK 17, Android SDK Platform 37.2, Build Tools 36.0.0 y Android Studio compatible con AGP 9.5.0.

Comandos:
- ./gradlew :app:testDebugUnitTest
- ./gradlew :app:assembleDebug

El APK de depuración aparece en app/build/outputs/apk/debug/app-debug.apk.

## Ejecutar las pruebas del agente PC

Requiere Node.js 20 o posterior:
- cd pc-agent
- npm test
- node --check src/agent.mjs

Consulta pc-agent/README.md para instalar y emparejar el agente con el teléfono.

## Seguridad y privacidad

- Solo se consultan repositorios públicos sin token personal.
- No se ejecutan hooks ni scripts durante la inspección o descarga.
- Los trabajos remotos requieren emparejamiento TLS/token y confirmación por trabajo.
- Los tokens del agente se guardan cifrados con Android Keystore.
- El agente PC debe permanecer en una LAN o VPN de confianza; no abras su puerto al internet público.
- Ningún contenedor ofrece aislamiento absoluto frente a fallos del kernel o Docker.

Documentación: docs/ARCHITECTURE-0.6.md · docs/COMPATIBILITY-MATRIX.md · docs/SECURITY-MODEL.md.
