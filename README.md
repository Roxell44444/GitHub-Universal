# GitHub Universal — Android 0.6.x

GitHub Universal es un centro Android para descubrir proyectos de GitHub, analizar qué necesitan, prepararlos y enviarlos al motor de ejecución apropiado. La aplicación evita pedir comandos al usuario en los flujos habituales y muestra cuándo un proyecto requiere otro sistema operativo o un PC.

## Funciones actuales

- Búsqueda de repositorios públicos GitHub, ficha básica y favoritos locales.
- Inspección estática de README, árbol y manifiestos; se fija el análisis a un commit SHA.
- Detección de Python, Node.js, JVM, Rust, Go, C/C++, PHP, Ruby, Perl, Lua, Shell, R, Julia, Dart, Swift, .NET, WebAssembly y Docker/OCI.
- Diagnóstico básico del teléfono (Android, ABI, núcleos, RAM y almacenamiento).
- Clasificación explicable entre Android/Termux, PC remoto, solo escritorio y revisión manual.
- Preparación de proyectos en Termux y lanzadores para entradas conocidas.
- Agente PC autoalojado, opcional, que usa Docker para ejecutar CLI en contenedores con límites de recursos.
- Consulta y descarga de archivos generados, con validación de rutas, tamaño y SHA-256.
- Pruebas Kotlin/Node y compilación de APK mediante GitHub Actions.

## Motores y alcance real

### En el teléfono Android
Termux es opcional y debe instalarse por separado. Su puente puede instalar runtimes de su catálogo y ejecutar entradas reconocidas de Python, Node.js, Go, PHP, Ruby, Perl, Lua, Shell, Rust/Cargo, Java de fuente única y C/C++ sencillos. La compatibilidad real depende de Android, arquitectura, paquetes y bibliotecas nativas.

Termux no es un sandbox: el código que se ejecute hereda el acceso a los archivos y permisos disponibles para Termux. Por eso el usuario debe confirmar cada operación y no ejecutar repositorios no confiables en este motor.

### En un PC propio
La carpeta pc-agent/ contiene un agente autoalojado para Windows/macOS/Linux con Node.js, Git, OpenSSL y Docker. No necesita contratar un servidor. El motor remoto incluye runtimes predefinidos para Python, Node.js, Java, Go, Rust/Cargo, C/C++, PHP, Ruby, Perl, Lua, Shell, R, Julia, Dart, Swift y .NET.

Los trabajos se fijan a un commit SHA, se ejecutan sin red por defecto, dentro de una imagen permitida, con el código fuente en solo lectura y copia temporal escribible, límites de CPU/memoria/procesos/tiempo y directorio de salida separado. La red se permite únicamente con consentimiento explícito. Se recuperan hasta 250 archivos y 100 MiB de artefactos, retenidos hasta 24 horas en el PC.

El agente PC es CLI, no una máquina virtual de escritorio: no ejecuta aplicaciones GUI Windows/macOS, no proporciona GPU CUDA por defecto, ni hace pasar un contenedor Linux por Windows o macOS. Los proyectos pueden necesitar dependencias que todavía no estén en la imagen; la instalación automática de paquetes del repositorio no se ejecuta silenciosamente.

### Todavía no integrado como motor completo
- Runtime WebAssembly/WASI.
- PC agent con GUI/streaming de escritorio.
- Adaptador GPU/CUDA y dispositivos físicos.
- Ejecución de Dockerfiles/Compose definidos por terceros.
- Aislamiento fuerte dentro del propio Android.
- Instalación automática universal de dependencias y servicios auxiliares.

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
