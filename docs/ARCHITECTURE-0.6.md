# Arquitectura objetivo — GitHub Universal

## Objetivo de producto
Un lanzador Android visual para descubrir herramientas de GitHub, comprobar requisitos, preparar proyectos y ejecutarlos por la ruta compatible más cercana. La experiencia normal no debe pedir comandos ni código.

## Regla fundamental
No existe un runtime universal. Clasificar primero, ejecutar después. Nunca presentar una herramienta como compatible solo porque se pudo descargar.

## Capas
1. **Catálogo GitHub**: búsqueda, metadatos, README, licencia, releases, árbol y archivo fijado por commit SHA.
2. **Análisis estático**: lenguajes, manifiestos, scripts, binarios, dependencias, arquitectura, GUI, GPU/CUDA, Docker, permisos y sistema operativo.
3. **Planificador**: elige Android local, Linux userland, PC remoto, servidor remoto o revisión manual; muestra por qué y qué datos/costes se necesitan.
4. **Gestor de entornos**: runtimes versionados y paquetes con manifiesto reproducible; no instalar dependencias arbitrarias silenciosamente.
5. **Adaptadores**: Python Android; después Node.js, JVM, WebAssembly, Linux userland/PRoot y conectores remotos.
6. **Ejecución**: proceso separado, límites de CPU/tiempo/memoria/salida, cancelación, permisos mínimos y registro.
7. **UX**: asistente de tres pasos — elegir herramienta, revisar compatibilidad, ejecutar — con mensajes en lenguaje sencillo.

## Rutas realistas
- **Android local**: Python (Chaquopy), Java/Kotlin de Android, herramientas CLI portadas y WebAssembly compatible.
- **Linux userland**: evaluar Termux + PRoot como entorno opcional; no es una VM ni un contenedor de kernel. No promete systemd, namespaces, módulos kernel, iptables ni privilegios reales.
- **PC remoto**: agente instalado por el usuario en su propio PC, conexión autenticada, lista de capacidades, consentimiento por ejecución y túnel seguro.
- **Servidor remoto**: runner efímero en infraestructura controlada por el usuario. La opción gratuita debe ser opt-in y mostrar cuotas, tiempos de espera, límites y costes potenciales antes de ejecutar.
- **No compatible**: explicar si requiere Windows/macOS, GUI de escritorio, CUDA, root o drivers; ofrecer alternativa remota si existe.

## Seguridad por diseño
- Los repositorios son código no confiable. Mostrar autor, licencia, fecha, commit SHA y permisos solicitados.
- No autoejecutar post-install, scripts ni workflows descargados.
- Aislar cada ejecución por proyecto; usar UID/namespace/container real en el host remoto. Un proceso Android separado comparte el UID y no equivale a sandbox.
- Tokens en Android Keystore; nunca guardar tokens en README, logs ni repositorios.
- Descargas fijadas a commit SHA, verificación de tamaño/hash, protección traversal/ZIP Slip y lista de archivos permitidos.
- Bloqueo de secretos por defecto; red desactivada en sandbox remota salvo permiso explícito.
- Límites configurables de tiempo, memoria, CPU, almacenamiento, procesos y salida.
- Auditoría local visible y botón de detener/borrar entorno.

## Plan de entregas
- **0.6**: núcleo de clasificación explicable + pruebas unitarias; catálogo y análisis de manifiestos.
- **0.7**: Node.js y WebAssembly en Android para paquetes compatibles; matriz de pruebas ABI/API.
- **0.8**: Linux userland opcional con Termux/PRoot, advertencias de limitaciones y almacenamiento controlado.
- **0.9**: protocolo de agente PC y backend remoto efímero, autenticación, permisos y cuotas.
- **1.0**: UX pulida, instalación/actualización de motores, diagnósticos, recuperación de errores, pruebas en dispositivos reales y APK firmado.

## Criterios de aceptación
- Cada decisión de compatibilidad incluye evidencia y explicación.
- No se inicia código de terceros sin confirmación expresa.
- Las rutas remotas indican dónde se ejecuta, qué se envía, quién paga y cuándo se elimina.
- Un proyecto incompatible produce una explicación concreta, no un crash.
- Pruebas unitarias y smoke tests cubren detección de lenguajes, binarios, GPU, Docker, requisitos y fallbacks.
