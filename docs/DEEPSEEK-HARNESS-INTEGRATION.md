# Integración de DeepSeek Harness en GitHub Universal

Estado: diseño técnico inicial; todavía no hay integración ejecutable ni APK con DSH.

## Objetivo

Añadir DeepSeek Harness (DSH) como motor de agentes de programación opcional para que GitHub Universal pueda delegarle tareas de análisis, modificación de código y pruebas, mientras conserva sus motores actuales de ejecución Android/PC.

La colaboración con ChatGPT ocurre mediante el repositorio compartido: ChatGPT puede inspeccionar, planificar y revisar cambios a través de la integración GitHub disponible en su entorno; DSH ejecuta tareas en el PC del usuario y produce cambios verificables en una rama. No se presupone que ambos modelos puedan llamarse entre sí directamente ni que sus modelos se fusionen.

## Hallazgos técnicos verificados

- DSH es un harness de agentes open-source basado en Cordis y arquitectura de plugins.
- La documentación del repositorio lo marca como developer preview y advierte de cambios incompatibles.
- La vía documentada de inicio es Node.js con `npx @deepseek-ai/dsh web`; el Web UI usa loopback por defecto.
- La guía de inicio consultada indica Node.js `^22.19.0` o `>=24.0.0`.
- El aviso oficial SAFETY.md dice que no ha pasado auditoría de seguridad y que puede ejecutar código/comandos, cargar plugins de terceros y acceder a archivos, procesos, credenciales y red disponibles.
- GitHub Universal ya tiene un agente PC autoalojado basado en Node.js 20+ y Docker, con TLS/token, confirmación por trabajo, límites de recursos, red desactivada por defecto y recogida limitada de artefactos.

## Arquitectura propuesta

1. **Android — panel de motores IA.** Añadir DSH como motor opcional, separado de los motores de ejecución de proyectos. Mostrar claramente si está desconectado, disponible o ejecutando una tarea.
2. **PC — servicio DSH local.** Instalar/arrancar DSH en el PC del usuario, no dentro del APK. Mantenerlo bajo una cuenta sin privilegios y en un directorio de trabajo dedicado.
3. **Puente local controlado.** Extender el PC Agent con un adaptador DSH. El adaptador solo debe invocar interfaces documentadas y estables (CLI/SDK/plugin oficial); no debe depender de endpoints privados del Web UI ni abrir el puerto de DSH a Internet.
4. **Canal Android-PC.** Reutilizar el emparejamiento TLS con huella y token ya existente. Añadir endpoints específicos para consultar estado, enviar una tarea, consultar progreso, cancelar y obtener un diff/artefactos.
5. **Repositorio y commits.** Cada tarea DSH debe operar sobre un checkout temporal fijado a un commit SHA, en una rama de trabajo. Entregar un diff para revisión; no escribir directamente en `main` ni fusionar automáticamente.
6. **Revisión cruzada.** GitHub Universal presenta el diff, pruebas y logs. ChatGPT puede revisar la rama/PR a través del conector GitHub disponible en su entorno. Los cambios solo se integran después de revisión y aprobación del usuario.

## Contrato mínimo del adaptador

- `GET /v1/dsh/status`: disponibilidad, versión, proveedor/modelo configurado (sin revelar secretos) y capacidades.
- `POST /v1/dsh/tasks`: objetivo, repositorio, commit SHA, rama temporal, límites y permisos explícitos.
- `GET /v1/dsh/tasks/{id}`: estado, resumen y progreso.
- `POST /v1/dsh/tasks/{id}/cancel`: cancelación.
- `GET /v1/dsh/tasks/{id}/diff`: diff limitado y validado.
- `GET /v1/dsh/tasks/{id}/artifacts`: manifiesto de artefactos con tamaño y SHA-256.

Este contrato es una propuesta de GitHub Universal, no una afirmación de que DSH ya exponga esos endpoints.

## Seguridad obligatoria

- DSH debe ser opt-in; nunca instalarlo ni ejecutarlo silenciosamente.
- No permitir que DSH acceda al directorio personal completo, claves SSH, tokens GitHub, credenciales del agente ni archivos Android privados.
- Usar una cuenta del sistema sin privilegios y un workspace temporal dedicado; preferir VM/contendor desechable cuando esté disponible.
- Revisar plugins DSH antes de instalarlos. No cargar plugins arbitrarios automáticamente.
- Mantener las aprobaciones activadas para comandos, red, instalación de dependencias y escritura fuera del workspace.
- No exponer el Web UI de DSH a la LAN ni a Internet. Loopback/SSH tunnel o puente autenticado con TLS.
- El puente no debe reenviar secretos del PC o del teléfono al modelo. Redactar logs.
- Límites de CPU, RAM, procesos, tiempo, tamaño de salida y cancelación.
- No tratar el sandbox de DSH ni Docker como aislamiento absoluto.
- Requerir confirmación del usuario antes de aceptar cambios, ejecutar pruebas con acceso a red o fusionar.

## Coste y compatibilidad

El código de DSH es open-source, pero eso no garantiza inferencia gratuita. El proveedor del modelo puede requerir una API key y cobrar por uso; un modelo local puede evitar ese coste de API, pero exige memoria, CPU/GPU y almacenamiento suficientes. La app debe mostrar el proveedor, el coste estimado si está disponible y la opción de no usar DSH.

Android no debe intentar ejecutar el runtime completo de DSH. El teléfono será el panel de control; el PC propio será el anfitrión opcional. Si no hay PC compatible, la app debe explicarlo y mantener sus otros motores disponibles.

## Fases de implementación

1. Inspeccionar API/CLI/SDK actuales de DSH y fijar una versión concreta compatible; revisar SAFETY.md y licencias.
2. Crear un prototipo del adaptador en el PC Agent, aislado y sin acceso a credenciales.
3. Añadir pruebas de contrato, cancelación, desconexión, timeouts, límites y validación de diffs.
4. Integrar el estado y flujo de tareas en Android con permisos explícitos y UX sencilla.
5. Ejecutar pruebas en Windows, macOS y Linux donde Docker/Node estén disponibles; documentar límites.
6. Hacer revisión de seguridad y compatibilidad antes de habilitarlo por defecto.

## Criterio de aceptación

La integración solo se considerará terminada cuando un usuario pueda emparejar un PC, comprobar DSH, enviar una tarea a una rama temporal, observar progreso, cancelar, revisar diff y pruebas, y aceptar o descartar los cambios sin exponer credenciales ni modificar `main` automáticamente.


## Hallazgo adicional: SDK oficial de DSH

La inspección de la documentación actual confirmó que existe una integración programática oficial, más adecuada que automatizar la Web UI:

- Paquete: `@deepseek-ai/dsh-sdk-client`.
- La clase `DeepSeekHarness` lanza y administra el runtime DSH por stdio JSON-RPC.
- Permite enviar prompts, recibir respuesta final y notificaciones de eventos/subagentes.
- El SDK permite activar `approvalRequests: true` y responder cada solicitud de aprobación con `allowed-once`, `rejected` o `cancelled`.
- Se configura un `dshHome` explícito y un directorio de trabajo `cwd`; el SDK también permite indicar `provider`, `model` y límites de inicialización/solicitud.
- La documentación actual publica el cliente y CLI en la versión `0.3.0-rc.4`; el proyecto requiere Node.js `^24.22.3 || >=26.13.1`.

Fuentes oficiales:
- https://github.com/deepseek-ai/deepseek-harness/tree/master/packages/sdk
- https://github.com/deepseek-ai/deepseek-harness/tree/master/packages/sdk/client
- https://github.com/deepseek-ai/deepseek-harness/blob/master/SAFETY.md

## Progreso de implementación

Se añadió un primer adaptador de preflight en `pc-agent/src/dsh-adapter.mjs` y pruebas en `pc-agent/test/dsh-adapter.test.mjs`. El agente PC expone `GET /v1/dsh/status` autenticado.

Este preflight es deliberadamente de solo lectura: por defecto DSH permanece desactivado; cuando se habilita, verifica la versión de Node y ejecuta únicamente `dsh --version`. No instala ni inicia DSH, no consulta claves y no ejecuta tareas. El estado `ready-for-configuration` solo significa que se encontró el CLI con Node compatible.

El primer puente de tareas se implementó en `pc-agent/src/dsh-task-manager.mjs` y en los endpoints autenticados del agente. La interfaz Android, la entrega del contenido de archivos no rastreados y las pruebas end-to-end siguen pendientes.


## Primer ejecutor SDK (opt-in)

Se añadió `pc-agent/src/dsh-sdk-runner.mjs`, un wrapper de una sola tarea sobre `DeepSeekHarness`. Usa el perfil oficial `sdk`, un `cwd` de workspace y un `dshHome` aislado explícitos, y limita el prompt a 20 000 caracteres y la espera a 30 minutos por defecto.

Las solicitudes `approval/request` se rechazan por defecto. Solo se concede una operación si el integrador proporciona un callback `onApproval` y este devuelve explícitamente `true`; cada concesión es `allowed-once`, no permanente. El entorno del subproceso se construye con una lista permitida de variables y no hereda indiscriminadamente todas las variables del agente. El runner cierra el runtime en un bloque `finally`.

**Límite de este módulo:** el runner está conectado al agente PC mediante el administrador de tareas. La pantalla Android para operar la API, la revisión del contenido de archivos nuevos y la prueba end-to-end siguen pendientes. No debe llamarse con un directorio personal ni con un checkout de trabajo del usuario.


## Puente PC Agent: tareas SDK y revisión de cambios

Se incorporó `pc-agent/src/dsh-task-manager.mjs` y se conectó al servidor HTTPS autenticado del agente PC. La API experimental ahora incluye:

- `POST /v1/dsh/tasks`: crea una tarea con repositorio, SHA completo y prompt limitado.
- `GET /v1/dsh/tasks/{id}`: consulta estado, respuesta final y aprobaciones pendientes.
- `POST /v1/dsh/tasks/{id}/approvals/{approvalId}`: concede o rechaza una operación; la concesión es de una sola vez y caduca a los 120 segundos.
- `DELETE /v1/dsh/tasks/{id}`: cancela y cierra el runtime SDK.
- `GET /v1/dsh/tasks/{id}/diff`: devuelve diff de archivos versionados y estado de archivos no rastreados.

El administrador permite una tarea activa a la vez, descarga un repositorio público en un workspace temporal, verifica el SHA exacto y elimina el remote antes de iniciar DSH. No hace push, commit ni merge. Exige `GHU_DSH_ENABLED=true`, Node compatible y `GHU_DSH_HOME` apuntando a una carpeta dedicada ya configurada dentro del perfil del usuario; rechaza usar la carpeta personal completa, enlaces simbólicos y homes solapados con el workspace. El home DSH no debe contener otros datos personales.

**Límites aún pendientes:** no se ha realizado una prueba end-to-end con una instalación real de DSH, un proveedor configurado y un PC Windows/macOS/Linux. El diff muestra archivos versionados y vistas previas limitadas de archivos nuevos de texto (32 KiB totales); los binarios se identifican pero no se transfieren. El SDK no hace push ni merge, y el usuario debe revisar los cambios en el workspace antes de incorporarlos al repositorio.


## Aislamiento real del runtime

El runner fija `DSH_PERMISSION_MODE=workspace-write` y activa el canal de aprobaciones SDK. La política `workspace-write` limita las escrituras del agente a su workspace, pero la documentación de DSH indica que las lecturas y el acceso a red no quedan confinados de forma equivalente y que la visibilidad de procesos depende del backend de sandbox del sistema. Por tanto, el workspace temporal y el home DSH separado **no equivalen a un aislamiento fuerte del proceso**.

Hasta que se ejecute DSH bajo una cuenta de sistema separada o dentro de un contenedor/VM con montajes mínimos y límites propios, esta integración debe usarse solo en un PC o cuenta de prueba sin datos personales, tokens GitHub, claves SSH ni otros secretos. No se debe presentar como segura para ejecutar repositorios no confiables en la cuenta habitual del usuario.


### Previsualización de archivos nuevos

El endpoint de revisión usa `git ls-files --others --exclude-standard -z` y solo lee archivos regulares dentro del workspace, comprobando cada componente de ruta y omitiendo enlaces simbólicos. La transferencia de vistas previas de texto está limitada a 32 KiB agregados y 40 archivos; los binarios se anuncian sin contenido. Esto permite revisar también archivos creados por DSH sin leerlos ilimitadamente ni seguir symlinks.
