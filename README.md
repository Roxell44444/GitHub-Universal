# GitHub Universal

Aplicación Android para descubrir, analizar y ejecutar herramientas de repositorios GitHub desde una interfaz sencilla.

## Principios
- Experiencia muy fácil de usar, incluso sin conocimientos técnicos.
- Interfaz moderna, elegante y accesible.
- Arquitectura híbrida: ejecución local en Android y remota cuando sea necesario.
- Herramientas gratuitas y de código abierto siempre que sea viable.
- Seguridad: inspeccionar proyectos y pedir confirmación antes de ejecutar código.

## Estado
Proyecto en fase inicial. La primera versión contempla exploración de repositorios públicos, favoritos y análisis preliminar de compatibilidad. La instalación y ejecución universal todavía están en desarrollo.

## Tecnología prevista
- Kotlin y Jetpack Compose
- Room y WorkManager
- GitHub REST API
- Entorno Linux local adaptado a Android
- Ejecución remota mediante proveedores con planes gratuitos y límites documentados

## Compilar
Se añadirá el proyecto Android completo y el flujo de GitHub Actions para generar el APK. No se debe considerar listo para producción hasta completar pruebas en dispositivos Android reales.

## Seguridad
No ejecutes código de repositorios desconocidos sin revisar su procedencia, permisos, scripts y dependencias. El análisis automático no garantiza detectar todo el código malicioso.
