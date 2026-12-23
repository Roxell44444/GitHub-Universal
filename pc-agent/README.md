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

El agente PC incluye una integración opcional con DeepSeek Harness. El runtime se ejecuta en el PC; Android actúa como panel de control.

### Requisitos y configuración

- Node.js compatible con el runtime DSH.
- Ejecuta `npm install` y luego `npm start` dentro de `pc-agent`. El script de npm añade los ejecutables locales al PATH.
- Define `GHU_DSH_ENABLED=true`.
- Define `GHU_DSH_HOME` como una carpeta absoluta dedicada, dentro del perfil del usuario, ya inicializada con el perfil `sdk` y el proveedor/modelo configurados.
- Opcional: `GHU_DSH_BIN` para indicar la ruta absoluta al ejecutable `dsh`.

Dependencias publicadas fijadas en `package.json`:
- `@deepseek-ai/dsh-sdk-client@0.2.3-alpha.3`
- `@deepseek-ai/dsh@0.2.3-alpha.3`

La inferencia puede requerir una API key y tener coste. El software abierto no garantiza uso gratuito del modelo.

### Endpoints autenticados

- `GET /v1/dsh/status`: preflight y disponibilidad.
- `POST /v1/dsh/tasks`: crea tarea con repositorio público, SHA completo y prompt.
- `GET /v1/dsh/tasks/{id}`: estado y respuesta.
- `POST /v1/dsh/tasks/{id}/approvals/{approvalId}`: decisión de aprobación si el SDK/runtime la expone.
- `DELETE /v1/dsh/tasks/{id}`: cancela el runtime.
- `GET /v1/dsh/tasks/{id}/diff`: diff versionado, estado y vistas previas limitadas de archivos nuevos.

Cada tarea trabaja sobre una copia temporal del commit fijado. No hace push, commit ni merge. Solo se permite una tarea activa. Las vistas previas están limitadas; los binarios se identifican sin transferir contenido y los symlinks se omiten.

### Compatibilidad de aprobaciones

La integración detecta en tiempo de ejecución si el SDK publicado ofrece el manejador `client.onRequest`. Si no lo ofrece, Android informa de esa limitación y las operaciones que requieran aprobación interactiva no se muestran como aprobables. No se debe asumir que la aprobación desde el teléfono funciona hasta verificar una versión publicada compatible y completar una prueba end-to-end.

### Publicación controlada en GitHub

Para habilitar la publicación, configura `GHU_GITHUB_TOKEN` en el entorno del agente PC con un token fine-grained limitado al repositorio público y permiso **Contents: Read and write**. Metadata: Read es automático. No introduzcas el token en Android ni en el prompt de DeepSeek; el runner DSH no hereda esa variable.

Cuando una tarea termina correctamente, Android permite confirmar una publicación que crea una rama nueva `dsh/task-XXXXXXXX` desde el SHA original. No modifica `main`, no crea un merge ni hace push de la carpeta `.git` local. La rama puede revisarse con el conector GitHub de ChatGPT.

El publicador solo acepta repositorios públicos, rechaza symlinks y rutas de secretos conocidas (`.env`, claves y certificados), y limita cada publicación a 500 archivos y 15 MiB. Aun así, revisa manualmente el contenido: no se puede garantizar que un secreto no esté escrito dentro de un archivo de código. La rama publicada es pública.

### Seguridad

El runner fija `DSH_PERMISSION_MODE=workspace-write` y limita variables del entorno. Esa política restringe escrituras al workspace, pero no confina de igual forma lecturas, red o procesos en todos los sistemas. Por tanto, la copia temporal y el home DSH dedicado no constituyen aislamiento fuerte.

Hasta ejecutar DSH bajo una cuenta del sistema separada o una VM/contenedor con montajes mínimos, usa solo un PC/cuenta de prueba sin datos personales, tokens GitHub, claves SSH ni otros secretos. No habilites DSH en tu cuenta habitual para repositorios no confiables. No expongas el puerto del agente a Internet.

La integración permanece experimental, en una PR borrador, y todavía requiere pruebas reales en PC y Android antes de distribuir un APK.
