# GitHub Universal PC Agent

Agente autoalojado para descargar y ejecutar herramientas CLI de GitHub en el PC propio. GitHub Universal le envía el repositorio y el commit fijado; el agente detecta el sistema del proyecto y prepara el comando de inicio. No utiliza un servidor de pago.

## Requisitos

- Node.js 20 o posterior.
- Git.
- Docker Engine o Docker Desktop en ejecución.
- OpenSSL.
- PC Windows/macOS/Linux. El agente es CLI y usa Docker Linux containers; no ejecuta aplicaciones GUI ni proporciona GPU CUDA.

## Inicio

Desde esta carpeta:
- npm test
- npm start

La primera ejecución crea una carpeta privada en el perfil del usuario, certificado TLS autofirmado y token aleatorio. Conserva el token y la huella SHA-256 que aparecen en pantalla e introdúcelos en GitHub Universal para emparejar el PC. El token se guarda con permisos restrictivos.

Puerto predeterminado: 47831. Puedes ajustar GHU_AGENT_PORT y GHU_AGENT_HOST.

No reenvíes este puerto a internet. Usa únicamente una LAN de confianza o una VPN privada. Cada petición privada requiere Bearer token y el cliente Android comprueba la huella del certificado TLS.

## Runtimes CLI predefinidos

Python, Node.js/TypeScript, Java, Maven, Gradle, Go, Rust/Cargo, C/C++, PHP/Composer, Ruby/Bundler, Perl, Lua, Bash, R, Julia, Dart, Swift, .NET y WebAssembly/WASI. Una imagen Linux general añade Make, CMake, Meson y herramientas comunes.

Se usan imágenes predefinidas, no imágenes Docker elegidas por el repositorio. No se construyen Dockerfiles del proyecto ni se ejecutan hooks. La instalación de dependencias requiere activar el control explícito en la app y autorizar red para ese trabajo. Los adaptadores de preparación cubren pip, npm (scripts de ciclo de vida desactivados), Go modules, Cargo, Bundler, Dart pub, SwiftPM, NuGet, Julia, Composer, Maven y Gradle. La preparación requiere activar el control explícito en la app y autorizar red para ese trabajo. El agente no ejecuta hooks npm ni scripts ocultos de instalación.

Si no se reconoce el sistema de inicio, el agente busca el último GitHub Release y selecciona un artefacto Linux para la arquitectura del contenedor. Solo se ejecutan binarios o paquetes tar.gz/tar.xz/tar/zip de hasta 128 MiB. Los archivos comprimidos se extraen dentro del contenedor; el agente busca un ejecutable usando el tipo de archivo antes de lanzarlo. Si GitHub publica digest SHA-256, se verifica contra la descarga.

Apps WPF/WinForms, GUI Windows/macOS, Xcode/iOS, CUDA/GPU, módulos de kernel y servicios que requieren un host dedicado no están cubiertos por este runner CLI.

## Aislamiento y salida

- Cada job descarga un commit SHA completo. No se clonan submódulos ni se ejecutan hooks Git.
- Usa una imagen de runtime aprobada y un contenedor no privilegiado.
- Root filesystem read-only, capacidades descartadas, no-new-privileges, límite de procesos, CPU, RAM y timeout.
- Fuente original montada read-only; el contenedor trabaja sobre una copia temporal.
- Red none por defecto. allowNetwork=true solo mediante consentimiento explícito.
- No monta el socket Docker, dispositivos ni carpetas privadas del anfitrión.
- El agente recoge hasta 250 archivos nuevos/modificados y 100 MiB, sin seguir symlinks; entrega manifiesto con SHA-256 y permite descarga por archivo.
- Los artefactos se conservan hasta 24 horas y se eliminan automáticamente.

Docker/container limita la exposición, pero no es aislamiento absoluto frente a vulnerabilidades del kernel/daemon. Mantén Docker actualizado y ejecuta el agente sin privilegios de administrador/root.

## API

- GET /v1/health: estado básico.
- GET /v1/engines: runtimes disponibles (Bearer token).
- POST /v1/jobs: enviar tarea.
- GET /v1/jobs/{id}: estado y salida limitada.
- DELETE /v1/jobs/{id}: cancelar.
- GET /v1/jobs/{id}/files: manifiesto de archivos generados.
- GET /v1/jobs/{id}/file?path=...: descargar archivo verificado.

Los jobs especifican repo, commit SHA, args, timeout, RAM, CPU y permiso de red. La app usa `runtime=auto` y `entrypoint=AUTO`; el agente detecta manifiestos, elige un motor y un comando de inicio. También admite trabajos con runtime y entrada explícitos para pruebas o integraciones.

## Pruebas

- npm test
- node --check src/agent.mjs

Las pruebas verifican el validador, comandos allowlisted, política Docker y filtrado/verificación de artefactos. No sustituyen una auditoría de seguridad ni pruebas en un PC real con Docker.


## DeepSeek Harness (integración experimental)

GitHub Universal incluye un preflight de solo lectura para detectar DeepSeek Harness. No se instala ni se inicia automáticamente.

Para habilitar la detección en el PC:
- Instala una versión compatible de Node.js: `^24.22.3` o `>=26.13.1` (requisito actual del CLI DSH).
- Instala/configura DeepSeek Harness siguiendo su documentación oficial.
- Define `GHU_DSH_ENABLED=true`.
- Opcional: `GHU_DSH_BIN` para indicar la ruta al ejecutable `dsh`.
- Opcional: `GHU_DSH_HOME` para definir un directorio DSH separado y dedicado.

Endpoint autenticado:
- `GET /v1/dsh/status`: indica si DSH está desactivado, si falta Node compatible, si no se encuentra el CLI o si está listo para configuración.

El preflight solo ejecuta `dsh --version`; no arranca agentes, no instala plugins ni ejecuta código de repositorios. Se añadió además un runner SDK experimental (`src/dsh-sdk-runner.mjs`) basado en `@deepseek-ai/dsh-sdk-client` 0.3.0-rc.4. Este runner requiere un workspace temporal absoluto y un `dshHome` aislado; las aprobaciones se rechazan por defecto y solo se permiten una vez mediante un callback explícito. Todavía no está expuesto como endpoint Android-PC ni crea por sí mismo el checkout temporal. El estado `ready-for-configuration` no significa que el modelo/proveedor esté configurado ni que las tareas estén habilitadas.

### Siguiente integración

La vía oficial recomendada es `@deepseek-ai/dsh-sdk-client`, que controla un runtime DSH por JSON-RPC sobre stdio. El siguiente módulo deberá fijar el workspace a un commit SHA, utilizar un `dshHome` aislado, gestionar aprobaciones explícitas, devolver diffs para revisión y nunca fusionar cambios automáticamente.

**Seguridad:** DeepSeek Harness se declara software experimental sin auditoría de seguridad. No le concedas acceso a credenciales personales ni a directorios privados. Prefiere un PC dedicado o entorno desechable, revisa plugins y mantén la aprobación humana de comandos y operaciones de red.


### Tareas DSH desde el agente PC (experimental)

La capa de tareas está disponible en esta rama, pero permanece desactivada hasta que el operador del PC configure explícitamente el entorno:

- Ejecuta el agente con Node.js compatible con DSH.
- Configura `GHU_DSH_ENABLED=true`.
- Configura `GHU_DSH_HOME` como una carpeta dedicada ya inicializada/configurada para DSH, dentro del perfil del usuario. No uses la carpeta personal completa.
- Configura en ese home el proveedor/modelo y sus credenciales según la documentación oficial de DSH. El SDK no crea una cuenta ni proporciona inferencia gratuita.

Endpoints autenticados con el token TLS del agente:
- `POST /v1/dsh/tasks`: body `{ "repo": "owner/repo", "sha": "<40-char SHA>", "prompt": "..." }`.
- `GET /v1/dsh/tasks/{id}`: estado, respuesta y aprobaciones pendientes.
- `POST /v1/dsh/tasks/{id}/approvals/{approvalId}`: body `{ "approved": true|false }`; cada autorización permite una sola operación y caduca a los 120 segundos.
- `DELETE /v1/dsh/tasks/{id}`: cancelar la tarea cerrando el runtime DSH.
- `GET /v1/dsh/tasks/{id}/diff`: diff de archivos versionados y estado de archivos no rastreados.

Cada tarea descarga un repositorio público en un workspace temporal y comprueba que el checkout coincide exactamente con el SHA solicitado. No se hace push, commit ni merge. Solo se permite una tarea DSH activa. El home de DSH y el workspace deben estar separados. El diff incluye cambios versionados y vistas previas limitadas de archivos nuevos de texto (hasta 32 KiB totales); los binarios se identifican sin transmitir su contenido y los symlinks se omiten.

La cancelación cierra el proceso SDK. Las tareas y workspaces temporales se conservan hasta 24 horas para permitir inspección y luego se limpian. La API sigue siendo experimental: no la expongas a Internet ni uses repositorios o plugins no confiables sin una revisión adicional.
