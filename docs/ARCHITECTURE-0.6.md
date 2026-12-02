# Arquitectura objetivo y estado — GitHub Universal 0.8

## Objetivo

Una plataforma Android centrada en ejecutar herramientas de GitHub. El usuario elige un repositorio; la app fija un commit y el agente detecta el sistema de inicio, prepara el entorno permitido, ejecuta la herramienta y devuelve salida y artefactos. La inspección es interna y la UI normal no requiere escribir comandos.

## Componentes implementados

1. Catálogo GitHub: búsqueda pública, favoritos y ficha de proyecto.
2. Inspección estática: árbol, README, manifiestos, lockfiles y señales de riesgo; el análisis queda fijado a un commit SHA.
3. Diagnóstico del dispositivo: versión Android, ABI, núcleos, RAM y almacenamiento.
4. Enrutador automático: la detección de manifiestos y entradas elige un motor sin mostrar al usuario un catálogo de compatibilidad.
5. Termux local: una única acción automática RUN_COMMAND que descarga el commit fijado, detecta proyectos comunes, prepara runtimes/dependencias e inicia CLI compatibles tras confirmación explícita.
6. Agente PC: agente autoalojado HTTPS, certificado fijado por huella, token, tareas, estado, cancelación y manifiesto/descarga de archivos generados.
7. Runner automático del PC: detecta manifiestos y comandos CLI habituales, prepara dependencias de gestores compatibles y ejecuta imágenes de runtime aprobadas; source pinning por SHA, espacio temporal, contenedor no privilegiado y límites.
8. CI: pruebas Node/Kotlin y build de APK de depuración.

## Motores remotos CLI actuales

Python, Node.js/TypeScript, Java, Maven, Gradle, Go, Rust/Cargo, C/C++, PHP/Composer, Ruby/Bundler, Perl, Lua, Bash, R, Julia, Dart, Swift, .NET, WebAssembly/WASI y una imagen Linux general para Make, CMake y Meson. Si no hay inicio reconocible, se intenta una última versión GitHub Release con binario Linux compatible. El modo `auto` inspecciona el árbol del repositorio y elige una ruta inicial; si no encuentra una entrada segura y reconocible, devuelve un error en vez de fingir que ejecutó.

## Rutas realistas

- Android/Termux: ejecución automática para proyectos CLI comunes compatibles con los paquetes y la arquitectura del teléfono; no hay aislamiento de seguridad equivalente a un contenedor.
- PC propio: runtimes CLI dentro de imágenes Docker aprobadas. El usuario controla el PC y no paga un servidor externo.
- PC GUI/SO específico: necesita un agente de escritorio capaz de iniciar apps y transmitir interfaz; no está integrado.
- GPU/CUDA: necesita un runner GPU real con drivers y límites especializados; no está integrado.
- No compatible: indicar la razón concreta y no simular que se ha ejecutado.

## Seguridad por diseño

- La instalación remota de npm usa `--ignore-scripts`; Termux puede ejecutar scripts de instalación/compilación dentro de la cuenta Termux solo tras confirmación explícita.
- La ejecución principal del proyecto siempre requiere confirmación del usuario.
- Repositorios fijados a commit SHA antes de la ejecución.
- Runtimes e imágenes del agente PC definidos en una allowlist; no construir Dockerfiles/Compose de proyectos ajenos.
- Red desactivada por defecto dentro del contenedor; el usuario debe aprobar su habilitación por tarea.
- Source montado en solo lectura; copia de trabajo temporal y output filtrado por rutas, tamaño y SHA-256.
- Límites iniciales por defecto: 5 min, 1 GiB RAM y 1 CPU; máximos limitados por el agente.
- Sin socket Docker, dispositivos, carpetas personales ni credenciales del host dentro del contenedor.
- Token de emparejamiento almacenado en Android Keystore; TLS con huella fijada.
- Retención de artefactos en PC: hasta 24 horas.

## Próximas ampliaciones

1. Agente GUI para PC: lanzamiento de apps Windows/macOS/Linux con sesión aislada y streaming de escritorio.
2. GPU: runner con GPU/driver detectado, sin asumir compatibilidad CUDA por el simple hecho de detectar "cuda" en README.
3. Adaptadores de gestores de paquetes y proyectos multi-módulo; soporte de servicios auxiliares, bases de datos y entornos de desarrollo.
4. Motor de contenedores definido por el proyecto bajo aislamiento reforzado y revisión del Dockerfile antes de permitirlo.
5. Plugins de herramientas: adaptadores versionados y revisados para comandos, servicios y configuraciones que no puedan inferirse solo de un manifiesto.
6. Validación real: pruebas en teléfonos Android distintos y en PCs Windows/macOS/Linux con Docker.

## Límites

El clasificador es heurístico; no es antivirus ni prueba una app completa. Termux no es una sandbox. Docker reduce exposición, pero depende del kernel/daemon del PC y no garantiza aislamiento absoluto. El PC agent de esta versión es CLI; no ejecuta GUI, GPU o módulos de kernel.
