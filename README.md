# GitHub Universal

Aplicación Android para descubrir, analizar, preparar y ejecutar herramientas de GitHub desde una interfaz sencilla, sin que el usuario tenga que escribir comandos.

## Experiencia que estamos construyendo
- Buscar una herramienta por nombre o pegar su enlace de GitHub.
- Leer su descripción, requisitos y archivos de instalación.
- Recibir un diagnóstico entendible y una ruta de preparación automática.
- Instalar y abrir herramientas desde botones, no desde una terminal.
- Elegir ejecución local Android/Linux o remota cuando sea necesario.
- Mantener los detalles técnicos en segundo plano y mostrar controles avanzados solo a quien los necesite.

## Principios
- Interfaz moderna, intuitiva y accesible para personas sin conocimientos técnicos.
- Prioridad a soluciones gratuitas y de código abierto.
- Confirmación clara antes de instalar o ejecutar código de terceros.
- No ejecutar comandos del README automáticamente.
- Proteger credenciales y limitar permisos, recursos y acceso a archivos.

## Estado actual
- Exploración de repositorios públicos de GitHub.
- Favoritos y biblioteca local.
- Análisis preliminar de compatibilidad de repositorios y subcarpetas.
- Planificador de instalación en lenguaje sencillo para Python/Node, Java, Android, Docker, GPU/CUDA y proyectos no identificados.
- El planificador todavía es orientativo: no instala ni ejecuta herramientas.
- Los motores reales de instalación/ejecución local y remota están en desarrollo.

## Alcance y compatibilidad
El objetivo es admitir el mayor número posible de herramientas públicas, pero no existe una forma de ejecutar literalmente cualquier repositorio en cualquier Android. Algunos proyectos requieren Windows, macOS, controladores especiales, GPU, hardware externo, licencias, servicios privados o infraestructura remota. La aplicación debe detectar estos casos, explicar la limitación y proponer la alternativa más sencilla disponible.

## Tecnología prevista
- Kotlin y Jetpack Compose
- GitHub REST API
- Base local para biblioteca y estado de instalación
- Motor Linux local adaptado a Android
- Adaptadores de ejecución remota con cuotas y límites transparentes
- GitHub Actions para pruebas y generación del APK

## Compilación y pruebas
El proyecto Android completo y el flujo de GitHub Actions deben estar presentes en el repositorio antes de considerar reproducible la compilación. No se debe considerar listo para producción hasta completar pruebas en GitHub Actions y dispositivos Android reales.

## Seguridad
El análisis automático no garantiza detectar todo el código malicioso. Las herramientas desconocidas deben inspeccionarse, instalarse con permisos mínimos y ejecutarse aisladas cuando sea posible. La app debe mostrar qué hará y pedir confirmación antes de cualquier acción con efectos.
