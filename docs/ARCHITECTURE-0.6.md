# Arquitectura objetivo y estado — GitHub Universal

## Objetivo

Un lanzador Android para descubrir proyectos de GitHub, explicar sus requisitos, preparar un entorno y abrir herramientas mediante el motor compatible más cercano. La UI normal no requiere escribir comandos.

## Componentes implementados

1. Catálogo GitHub: búsqueda pública, favoritos y ficha de proyecto.
2. Inspección estática: árbol, README, manifiestos, lockfiles y señales de riesgo; el análisis queda fijado a un commit SHA.
3. Diagnóstico del dispositivo: versión Android, ABI, núcleos, RAM y almacenamiento.
4. Clasificador: lenguajes, binarios de escritorio, Docker, CUDA, kernel, GUI y ABI; el resultado explica la ruta propuesta.
5. Termux local: adaptador RUN_COMMAND, detección del paquete y permiso, preparación de repositorio, instalación permitida de runtimes y entradas CLI conocidas.
6. Agente PC: agente autoalojado HTTPS, certificado fijado por huella, token, tareas, estado, cancelación y manifiesto/descarga de archivos generados.
7. Runner del PC: imágenes de runtime permitidas, source pinning por SHA, espacio temporal, contenedor no privilegiado y límites.
8. CI: pruebas Node/Kotlin y build de APK de depuración.

## Motores remotos CLI actuales

Python, Node.js, Java, Go, Rust/Cargo, C/C++, PHP, Ruby, Perl, Lua, Bash, R, Julia, Dart, Swift y .NET. No equivale a compatibilidad con todos los proyectos de estos ecosistemas: pueden requerir paquetes que no estén presentes, conexión de red, herramientas del sistema o servicios externos.

## Rutas realistas

- Android/Termux: lenguajes y CLI compatibles con el repositorio de paquetes Termux y la arquitectura del teléfono.
- PC propio: runtimes CLI dentro de imágenes Docker aprobadas. El usuario controla el PC y no paga un servidor externo.
- PC GUI/SO específico: necesita un agente de escritorio capaz de iniciar apps y transmitir interfaz; no está integrado.
- GPU/CUDA: necesita un runner GPU real con drivers y límites especializados; no está integrado.
- WASM/WASI: runtime, ABI, capacidades y política de red aún por integrar.
- No compatible: indicar la razón concreta y no simular que se ha ejecutado.

## Seguridad por diseño

- Nunca ejecutar automáticamente install.sh, setup.py, hooks npm, Makefiles ni comandos descubiertos en README.
- Repositorios fijados a commit SHA antes de la ejecución.
- Runtimes y comandos del agente PC definidos en una allowlist; no construir Dockerfiles de proyectos ajenos.
- Red desactivada por defecto dentro del contenedor; el usuario debe aprobar su habilitación por tarea.
- Source montado en solo lectura; copia de trabajo temporal y output filtrado por rutas, tamaño y SHA-256.
- Límites iniciales por defecto: 5 min, 1 GiB RAM y 1 CPU; máximos limitados por el agente.
- Sin socket Docker, dispositivos, carpetas personales ni credenciales del host dentro del contenedor.
- Token de emparejamiento almacenado en Android Keystore; TLS con huella fijada.
- Retención de artefactos en PC: hasta 24 horas.

## Próximas ampliaciones

1. WASM/WASI: runtime con lista de syscalls, carpetas preabiertas, límites de memoria/tiempo y política de red.
2. Agente GUI para PC: lanzamiento de apps Windows/macOS/Linux con sesión aislada y streaming de escritorio.
3. GPU: runner con GPU/driver detectado, sin asumir compatibilidad CUDA por el simple hecho de detectar "cuda" en README.
4. Preparación de dependencias: resolver lockfiles, cache de paquetes, permisos y red siempre visibles y consentidos.
5. Plugins de herramientas: adaptadores versionados y revisados, no ejecución arbitraria de scripts de configuración.
6. Validación real: pruebas en teléfonos Android distintos y en PCs Windows/macOS/Linux con Docker.

## Límites

El clasificador es heurístico; no es antivirus ni prueba una app completa. Termux no es una sandbox. Docker reduce exposición, pero depende del kernel/daemon del PC y no garantiza aislamiento absoluto. El PC agent de esta versión es CLI; no ejecuta GUI, GPU o módulos de kernel.
