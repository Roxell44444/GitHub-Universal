package com.githubuniversal.app.analysis

/** A plain-language preparation plan. It never executes commands. */
data class InstallationPlan(
    val destination: String,
    val availability: String,
    val steps: List<String>,
    val explanation: String,
    val canPrepareLocally: Boolean,
    val requiresRemoteEngine: Boolean,
    val requiresReview: Boolean = true
)

object InstallationPlanner {
    fun create(report: CompatibilityReport): InstallationPlan {
        val detected = report.detected.map { it.lowercase() }
        val route = report.route.lowercase()
        val needsManualReview = route.contains("revisión manual") ||
            route.contains("manual") ||
            report.confidence.lowercase().contains("requiere revisión")

        return when {
            detected.any { it.contains("gpu") || it.contains("cuda") } -> InstallationPlan(
                destination = "Equipo remoto con GPU compatible",
                availability = "La conexión remota todavía no está habilitada en esta versión",
                steps = listOf(
                    "Comprobar los requisitos de memoria, procesador y GPU.",
                    "Buscar un equipo o servicio remoto compatible.",
                    "Vincularlo de forma segura cuando esté disponible.",
                    "Preparar el proyecto y pedir tu confirmación antes de ejecutarlo."
                ),
                explanation = "Este teléfono no sustituye a una GPU NVIDIA/CUDA. No se iniciará ningún trabajo remoto sin una conexión configurada.",
                canPrepareLocally = false,
                requiresRemoteEngine = true
            )
            route.contains("docker") || detected.any { it.contains("docker") } -> InstallationPlan(
                destination = "Linux o equipo remoto",
                availability = "Necesita adaptar o alojar el contenedor; no hay motor Docker Android conectado",
                steps = listOf(
                    "Leer el Dockerfile y detectar servicios, puertos y volúmenes.",
                    "Comprobar si existe una alternativa compatible con Android.",
                    "Elegir un equipo compatible o una adaptación local.",
                    "Preparar el entorno y pedir confirmación antes de iniciarlo."
                ),
                explanation = "Android no ofrece Docker de escritorio de forma nativa. La aplicación no simula que el contenedor está instalado.",
                canPrepareLocally = false,
                requiresRemoteEngine = true
            )
            route.contains("compilación android") || detected.any { it.contains("proyecto android") } -> InstallationPlan(
                destination = "Compilador Android",
                availability = "Preparación de APK; no es una herramienta Linux",
                steps = listOf(
                    "Comprobar Gradle, complementos y versión de Java.",
                    "Detectar el SDK y las plataformas Android necesarias.",
                    "Compilar en un entorno compatible.",
                    "Revisar el resultado antes de instalarlo."
                ),
                explanation = "Este repositorio parece ser una aplicación Android. Se debe compilar y luego instalar como APK.",
                canPrepareLocally = false,
                requiresRemoteEngine = true
            )
            route.contains("solo ordenador") -> InstallationPlan(
                destination = "Ordenador compatible",
                availability = "Necesita conectar un PC o encontrar una alternativa para Android",
                steps = listOf(
                    "Identificar el sistema operativo y los requisitos del ordenador.",
                    "Comprobar si el dispositivo Android puede controlar ese equipo.",
                    "Vincular el equipo cuando exista un agente seguro.",
                    "Preparar el proyecto con autorización explícita."
                ),
                explanation = "El análisis encontró componentes específicos de escritorio. No se pueden ejecutar directamente como aplicaciones Android.",
                canPrepareLocally = false,
                requiresRemoteEngine = true
            )
            needsManualReview -> InstallationPlan(
                destination = "Revisión antes de instalar",
                availability = "El motor o los requisitos necesarios todavía no están disponibles o no se han verificado",
                steps = listOf(
                    "Revisar los archivos de configuración y las dependencias.",
                    "Comprobar si existe un motor compatible con el teléfono.",
                    "Identificar permisos, descargas y procesos secundarios.",
                    "Volver a analizar cuando haya información suficiente."
                ),
                explanation = "Aunque se detectó tecnología, todavía no está demostrado que pueda prepararse en este dispositivo. No se promete una instalación automática.",
                canPrepareLocally = false,
                requiresRemoteEngine = false,
                requiresReview = true
            )
            route.contains("equipo") || route.contains("servidor remoto") || route.contains("nube") -> InstallationPlan(
                destination = "Equipo o servidor remoto",
                availability = "Se necesita configurar y verificar una conexión remota",
                steps = listOf(
                    "Comprobar el sistema y los recursos del equipo remoto.",
                    "Vincularlo usando credenciales de corta duración.",
                    "Preparar el proyecto en un entorno aislado.",
                    "Mostrar el plan y pedir autorización antes de ejecutarlo."
                ),
                explanation = "La herramienta necesita recursos que no están disponibles localmente. La conexión remota aún no está configurada.",
                canPrepareLocally = false,
                requiresRemoteEngine = true
            )
            route.contains("android local") || route.contains("motor local") || route.contains("local") -> {
                val language = when {
                    detected.any { it.contains("python") } -> "Python"
                    detected.any { it.contains("node") || it.contains("javascript") || it.contains("typescript") } -> "Node.js"
                    detected.any { it.contains("jvm") || it.contains("java") || it.contains("kotlin") } -> "Java/Kotlin"
                    detected.any { it.contains("rust") } -> "Rust"
                    detected.any { it.contains("go") } -> "Go"
                    detected.any { it.contains("webassembly") } -> "WebAssembly"
                    else -> "motor local"
                }
                InstallationPlan(
                    destination = "Android · " + language,
                    availability = "El análisis recomienda una ruta local, sujeta a revisar dependencias y permisos",
                    steps = listOf(
                        "Identificar el punto de inicio y las dependencias.",
                        "Preparar el motor compatible con la arquitectura del teléfono.",
                        "Comprobar permisos, almacenamiento y acceso a red.",
                        "Mostrarte el resumen y solicitar autorización antes de ejecutar."
                    ),
                    explanation = "La ruta local solo se recomienda cuando el motor correspondiente está disponible. La preparación no ejecuta comandos por su cuenta.",
                    canPrepareLocally = true,
                    requiresRemoteEngine = false
                )
            }
            else -> InstallationPlan(
                destination = "Por determinar",
                availability = "Necesita una inspección más profunda",
                steps = listOf(
                    "Leer los archivos de instalación y configuración.",
                    "Identificar el lenguaje, el sistema y las dependencias.",
                    "Buscar una forma compatible de prepararla.",
                    "Explicarte el resultado con opciones sencillas."
                ),
                explanation = "No hay información suficiente para prometer una instalación automática segura.",
                canPrepareLocally = false,
                requiresRemoteEngine = false,
                requiresReview = true
            )
        }
    }
}
