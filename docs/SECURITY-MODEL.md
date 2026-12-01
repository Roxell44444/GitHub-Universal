# Modelo de seguridad — GitHub Universal

## Principio básico

Un repositorio de GitHub es código de terceros y debe tratarse como no confiable. Popularidad, estrellas, licencia o una inspección estática no prueban que sea seguro.

## Fases obligatorias

1. Inspección sin ejecución: leer README, árbol y manifiestos. No ejecutar scripts.
2. Fijar la versión: registrar un commit SHA completo; no descargar una rama mutable para ejecutar contenido que no coincide con el análisis.
3. Plan de ejecución: informar qué runtime se usará, dónde se ejecutará, qué datos se enviarán, límites y necesidades de red.
4. Revisión de riesgos: avisar sobre hooks, descargas canalizadas a shell, privilegios, binarios nativos y secretos.
5. Consentimiento explícito: confirmar la operación concreta. La opción de red remota empieza desactivada.
6. Ejecución limitada: timeout, CPU, RAM, procesos, salida, almacenamiento, cancelación y contenedor separado.
7. Resultados: publicar únicamente archivos nuevos/modificados con ruta relativa permitida, tamaño máximo y SHA-256 comprobado; retención de 24 horas.
8. Limpieza: borrar el contenedor y espacio temporal, y eliminar automáticamente los artefactos vencidos.

## Reglas no negociables

- No autoejecutar install.sh, setup.py, hooks npm, Makefiles, workflows ni comandos de README.
- No ejecutar Dockerfile ni Compose aportados por el repositorio.
- No montar el socket Docker, carpetas personales, dispositivos ni credenciales del host dentro del contenedor.
- No ejecutar código como root ni solicitar privilegios elevados por defecto.
- No interpretar el análisis heurístico como antivirus o garantía de compatibilidad.
- Termux no es un sandbox: el proceso comparte los permisos disponibles para Termux.
- El agente PC CLI no es un entorno de escritorio, GPU ni Windows/macOS; no atribuirle esas capacidades.
- No exponer el puerto del agente a internet público. Utilizar LAN de confianza o VPN privada.
- TLS de emparejamiento fijado por huella; token aleatorio guardado en Android Keystore cifrado.
- No incluir tokens en URLs, repositorios, informes ni logs.

## Aislamiento del PC

Los contenedores del agente usan una imagen de runtime permitida, root filesystem de solo lectura, usuario no privilegiado, cap-drop=ALL, no-new-privileges, límites de memoria/CPU/procesos/archivos, red desactivada salvo permiso y source original de solo lectura. El código trabaja en una copia temporal y solo los resultados filtrados se exponen.

Esto reduce el riesgo, pero no garantiza protección absoluta frente a escapes de contenedor o vulnerabilidades del kernel/Docker. Mantener Docker actualizado y ejecutar el agente con una cuenta de usuario no privilegiada.

## Secretos y datos

El analizador reporta el tipo y la ruta de un posible secreto, nunca su valor. La inspección no transmite archivos personales. La ejecución remota descarga código público al PC del usuario; los ficheros generados pueden guardarse en Android solo cuando el usuario selecciona el destino.
