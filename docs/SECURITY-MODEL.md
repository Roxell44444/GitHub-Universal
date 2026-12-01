# Modelo de seguridad para GitHub Universal

## Principio básico

Un repositorio público no es código confiable. Que un proyecto sea popular, tenga estrellas o compile correctamente no demuestra que sea seguro. La aplicación debe analizar primero, explicar los riesgos y solicitar consentimiento explícito antes de cualquier ejecución.

## Fases obligatorias

1. **Inspección sin ejecución**: leer README, árbol, manifiestos y metadatos. No ejecutar scripts de instalación.
2. **Resolución de versión**: registrar el commit SHA exacto analizado. Evitar descargar una rama mutable y ejecutar un contenido distinto al inspeccionado.
3. **Plan de preparación**: enumerar runtimes, dependencias, permisos, almacenamiento, red y ruta de ejecución.
4. **Revisión de riesgos**: señalar scripts preinstall/postinstall, descargas canalizadas a shell, privilegios, binarios nativos y posibles secretos.
5. **Consentimiento**: mostrar al usuario qué se va a ejecutar, dónde y con qué permisos. El consentimiento debe ser específico para ese plan.
6. **Ejecución limitada**: aplicar timeout, límite de salida, espacio de trabajo aislado cuando esté disponible y botón de cancelación.
7. **Limpieza**: permitir eliminar archivos temporales y entornos creados por la aplicación.

## Reglas no negociables

- Nunca ejecutar automáticamente scripts install.sh, setup.py, hooks de npm, Makefiles ni comandos encontrados en README.
- Nunca solicitar ni almacenar tokens dentro del repositorio descargado.
- No ejecutar como root ni pedir privilegios elevados por defecto.
- No presentar el análisis heurístico como antivirus, auditoría o garantía de seguridad.
- No ocultar al usuario el destino de ejecución: teléfono, PC vinculado o servicio remoto.
- No enviar archivos privados a un backend remoto sin consentimiento separado.
- No ejecutar binarios nativos desconocidos en el proceso principal de la aplicación.
- No interpretar la presencia de Dockerfile como disponibilidad de Docker en Android.
- En remoto, usar credenciales de vida corta, cuotas y eliminación del entorno al terminar.

## Tratamiento de secretos

El analizador puede detectar patrones que parecen claves o claves privadas. Debe mostrar únicamente el tipo de hallazgo y el archivo afectado, nunca copiar el valor detectado a logs, informes, telemetría o mensajes de error.

Los falsos positivos y falsos negativos son inevitables. El usuario debe poder revisar el archivo localmente y decidir qué hacer.

## Límites de la primera versión

El clasificador y el analizador actuales son una preevaluación estática. No inspeccionan todo el comportamiento del código, no resuelven dependencias de forma completa y no garantizan aislamiento. Hasta que existan sandbox y pruebas de integración, los proyectos marcados con riesgo deben permanecer en revisión manual.
