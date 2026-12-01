# GitHub Universal PC Agent

Agente opcional y autoalojado para ejecutar una selección de herramientas de GitHub en un PC propio con Docker. No utiliza un servidor de pago ni ejecuta el código del proyecto directamente en el sistema anfitrión.

## Requisitos

- Node.js 20 o posterior.
- Git.
- Docker Engine o Docker Desktop instalado y funcionando.
- OpenSSL para crear el certificado HTTPS local.
- Un PC Windows/macOS/Linux; para controlar desde el móvil, ambos equipos deben poder comunicarse por una LAN privada o VPN.

## Inicio

Desde esta carpeta:

~~~bash
npm start
~~~

La primera ejecución crea el directorio privado de configuración del agente en el perfil del usuario, un certificado TLS autofirmado y un token aleatorio de emparejamiento. Guarda el token y la huella SHA-256 del certificado que aparecen en pantalla; introdúcelos en la app Android. El token queda guardado en el PC con permisos restrictivos.

El agente escucha en el puerto 47831. Puedes cambiarlo con las variables GHU_AGENT_PORT y GHU_AGENT_HOST.

**No expongas este puerto a internet ni lo reenvíes en el router.** Utiliza solo una LAN de confianza o una VPN privada. Android valida el certificado mediante su huella, y cada petición privada requiere el token.

## Qué puede ejecutar

Se admiten runtimes predefinidos: Python, Node.js, Java de fuente única/JAR, Go, Rust/Cargo, PHP, Ruby, Perl, Lua, Bash y C/C++ sencillo. Se usan imágenes de runtime oficiales fijadas a etiquetas de versión; Docker puede actualizar la imagen cuando se descargue por primera vez. Para auditoría, la siguiente iteración debe registrar también el digest efectivo de cada imagen.

No se construyen ni ejecutan Dockerfiles del repositorio. La instalación de dependencias del proyecto no se hace automáticamente. Los paquetes ausentes o que requieran red necesitan una fase de preparación separada y consentimiento explícito.

## Aislamiento

Cada trabajo:
- Descarga un commit SHA completo, no una rama móvil.
- No inicializa submódulos ni ejecuta hooks Git.
- Monta el commit original en solo lectura y copia el código a un espacio temporal escribible dentro del contenedor.
- Publica una carpeta de salida exclusiva del trabajo; solo se conservan los archivos nuevos o modificados, tras validación de rutas, enlaces y SHA-256.
- Limita la salida a 250 archivos y 100 MiB. Los archivos se pueden consultar y descargar durante 24 horas.
- Ejecuta una imagen de runtime permitida, no una imagen elegida por el repositorio.
- Desactiva la red por defecto.
- Activa un filesystem raíz de solo lectura, elimina capacidades Linux, establece no-new-privileges, limita procesos, memoria, CPU, archivos abiertos y tiempo.
- No monta el socket Docker, directorios personales, dispositivos ni credenciales del host.
- Limita la salida de consola; expone como resultados solo archivos nuevos o modificados, limitados a 250 archivos y 100 MiB, verificados por SHA-256.
- Los artefactos se conservan hasta 24 horas y se eliminan automáticamente; no se descarga el repositorio original completo como si fuera un resultado.
- Elimina el contenedor, el espacio de trabajo temporal y los archivos no publicados al terminar.

La opción allowNetwork=true cambia el contenedor a una red bridge y debe reservarse para un trabajo que realmente necesite conectividad y haya sido aprobado desde la app. La ejecución sigue dependiendo de la seguridad del kernel y de Docker; no es una garantía contra todos los escapes de contenedor. No uses el agente como root y mantén Docker actualizado.

## API

- GET /v1/health: estado básico sin autenticación.
- GET /v1/engines: runtimes (Bearer token).
- POST /v1/jobs: crear trabajo (Bearer token).
- GET /v1/jobs/{id}: estado y salida limitada.
- DELETE /v1/jobs/{id}: cancelar el trabajo.

Ejemplo de cuerpo de trabajo:

~~~json
{
  "repo": "owner/repository",
  "sha": "0123456789abcdef0123456789abcdef01234567",
  "runtime": "python",
  "entrypoint": "src/main.py",
  "args": [],
  "timeoutSeconds": 300,
  "memoryMiB": 1024,
  "cpus": 1,
  "allowNetwork": false
}
~~~

El token se manda en Authorization: Bearer .... La API valida campos, ruta relativa y runtime; el comando se crea mediante argumentos separados, no interpolando entrada del usuario en una shell.

## Pruebas

~~~bash
npm test
~~~

Estas pruebas verifican validación y construcción de políticas de contenedor. No sustituyen una auditoría de seguridad ni pruebas en un PC real con Docker.
