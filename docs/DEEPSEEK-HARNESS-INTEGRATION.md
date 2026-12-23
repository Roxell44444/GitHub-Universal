# DeepSeek Harness en GitHub Universal

## Estado actual

La integración está en la rama `feature/deepseek-harness-integration` y en la PR borrador #2. No está fusionada en `main` ni se ha distribuido un APK.

La arquitectura es Android como panel de control y el agente PC como anfitrión de DeepSeek Harness. El runtime no se ejecuta dentro del APK.

## Componentes implementados

- Preflight de DSH en `pc-agent/src/dsh-adapter.mjs`.
- Runner SDK en `pc-agent/src/dsh-sdk-runner.mjs`.
- Administrador de tareas en `pc-agent/src/dsh-task-manager.mjs`.
- Endpoints HTTPS autenticados con token del agente PC.
- Cliente Kotlin en `RemoteAgentClient.kt` y controles Compose en `MainActivity.kt`.
- Pruebas de validación y revisión acotada de archivos nuevos.

## Versiones y compatibilidad

Las versiones publicadas que se fijaron en `pc-agent/package.json` son:

- `@deepseek-ai/dsh-sdk-client@0.2.3-alpha.3`
- `@deepseek-ai/dsh@0.2.3-alpha.3`

Se usa el contrato de lanzamiento explícito del SDK: comando `dsh --profile sdk`, directorio de trabajo temporal y `dshHome` dedicado. El preflight comprueba Node compatible y que el ejecutable `dsh` responde a `--version`.

**Importante:** el código fuente más reciente del repositorio oficial documenta capacidades de aprobación interactiva que no están confirmadas en la versión npm publicada que usamos. El runner detecta `client.onRequest` en tiempo de ejecución. Si no está disponible, Android lo informa y las operaciones que requieran una aprobación interactiva no se presentan como aprobables. No se debe asumir que la aprobación desde el teléfono está disponible hasta probar una versión publicada del SDK que la soporte.

El SDK y el runtime son software prerelease. La inferencia del modelo puede requerir una cuenta/API key y tener coste; que el código sea open-source no hace gratuita la inferencia.

## Activación en el PC

1. Instala Node.js compatible y ejecuta `npm install` dentro de `pc-agent`.
2. Ejecuta el agente mediante `npm start`, para que el ejecutable local `dsh` esté en el PATH, o configura `GHU_DSH_BIN` con la ruta absoluta del ejecutable.
3. Prepara una carpeta DSH dedicada, inicializa el perfil `sdk` y configura proveedor/modelo y credenciales dentro de ella.
4. Define `GHU_DSH_ENABLED=true` y `GHU_DSH_HOME` con la ruta absoluta a esa carpeta.
5. Empareja el PC con GitHub Universal y consulta el estado DSH.

El preflight no inicia un agente ni ejecuta código del repositorio. El agente no instala ni configura el proveedor por su cuenta.

## API autenticada

- `GET /v1/dsh/status`: preflight y disponibilidad del ejecutor.
- `POST /v1/dsh/tasks`: crea tarea con `repo`, SHA completo y prompt.
- `GET /v1/dsh/tasks/{id}`: estado, respuesta y aprobaciones pendientes si el SDK las expone.
- `POST /v1/dsh/tasks/{id}/approvals/{approvalId}`: decisión de aprobación de una sola operación, solo si el runtime la solicita.
- `DELETE /v1/dsh/tasks/{id}`: cancela la tarea cerrando el runtime.
- `GET /v1/dsh/tasks/{id}/diff`: diff versionado, estado y previsualizaciones acotadas de archivos nuevos.\n- `POST /v1/dsh/tasks/{id}/publish`: publica los cambios completados en una rama nueva de GitHub; requiere `{"confirm":true}` y `GHU_GITHUB_TOKEN`.

Cada tarea descarga un repositorio público en un workspace temporal, verifica el SHA solicitado y elimina el remote antes de ejecutar DSH. Solo se permite una tarea DSH activa. La publicación es una operación separada que requiere confirmación desde Android: crea una rama `dsh/task-XXXXXXXX` a partir del SHA original y no modifica `main`, no crea un merge ni hace push de la carpeta `.git` local. ChatGPT puede revisar el código publicado en esa rama mediante el conector GitHub.

La revisión devuelve un máximo de 16 KiB de diff, 16 KiB agregados de vistas previas de archivos nuevos de texto y 16 KiB de estado. Los binarios se identifican sin transmitir su contenido; los symlinks se omiten. La limpieza de workspaces caducados se ejecuta periódicamente y al crear tareas nuevas.

## Publicación controlada en GitHub\n\nPara habilitar la publicación, configura `GHU_GITHUB_TOKEN` en el entorno del agente PC con un token fine-grained limitado al repositorio público correspondiente y permiso **Contents: Read and write** (Metadata: Read es automático). No introduzcas el token en Android ni en el prompt de DeepSeek. El runner de DSH recibe una lista de variables de entorno permitidas y no hereda `GHU_GITHUB_TOKEN`.\n\nLa publicación exige una tarea completada y una confirmación explícita en Android. Se crea una rama independiente `dsh/task-XXXXXXXX`; no se crea PR ni se fusiona nada automáticamente. El publicador compara contra el árbol del SHA original mediante GitHub API, limita la carga a 500 archivos y 15 MiB, rechaza symlinks y rutas con `.git`, `.env`, claves o certificados. Los repositorios privados no se admiten. Revisa siempre los cambios antes de incorporarlos: ningún filtro automático puede garantizar que el contenido del código esté libre de secretos. La rama será pública.\n\n## Seguridad: limitaciones importantes

El runner fija `DSH_PERMISSION_MODE=workspace-write`, limita el entorno del subproceso y establece `HOME`/`USERPROFILE` al workspace. La política `workspace-write` limita las escrituras, pero no confina de forma equivalente las lecturas, la red o la visibilidad de procesos en todos los sistemas. Por tanto, el workspace temporal y el home DSH separado **no equivalen a aislamiento fuerte**.

Hasta que DSH se ejecute bajo una cuenta de sistema separada o dentro de una VM/contenedor con montajes mínimos, úsalo solo en un PC/cuenta de prueba sin archivos personales, tokens GitHub, claves SSH ni otros secretos. No lo habilites en tu cuenta habitual para repositorios no confiables. No expongas el puerto del agente a Internet.

## Pendiente

- Prueba end-to-end con DSH instalado y un proveedor/modelo configurado.
- Confirmar compatibilidad real de aprobaciones interactivas en una versión npm publicada.
- Ejecutar DSH con aislamiento fuerte de sistema operativo/contenedor.
- Crear un flujo de publicación controlada a una rama GitHub para que ChatGPT pueda revisar directamente el trabajo de DSH mediante el conector GitHub.
- Validar Android CI y generar APK solo después de superar pruebas.

La PR permanece en borrador. No se fusiona automáticamente ni modifica `main`.
