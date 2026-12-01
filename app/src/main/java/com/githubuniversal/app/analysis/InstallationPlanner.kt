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
        return when {
            route.contains("nube") || detected.any { it.contains("gpu") || it.contains("cuda") } -> InstallationPlan(
                destination = "Entorno remoto compatible",
                availability = "Depende de un servicio remoto y sus límites gratuitos",
                steps = listOf(
                    "Comprobar los requisitos de memoria, procesador y GPU.",
                    "Buscar un entorno remoto compatible.",
                    "Preparar el proyecto y sus dependencias de forma aislada.",
                    "Mostrarte qué se va a ejecutar y pedir tu confirmación."
                ),
                explanation = "Este teléfono probablemente no tiene el hardware o los controladores que necesita esta herramienta.",
                canPrepareLocally = false,
                requiresRemoteEngine = true
            )
            route.contains("docker") || detected.any { it.contains("docker") } -> InstallationPlan(
                destination = "Linux o entorno remoto",
                availability = "Requiere adaptar o alojar el contenedor",
                steps = listOf(
                    "Leer el Dockerfile y detectar servicios, puertos y volúmenes.",
                    "Comprobar si existe una alternativa compatible con Android.",
                    "Elegir ejecución local adaptada o remota.",
                    "Preparar el entorno y pedir confirmación antes de iniciarlo."
                ),
                explanation = "Android no ofrece Docker de escritorio de forma nativa. La aplicación elegirá una alternativa cuando sea viable.",
                canPrepareLocally = false,
                requiresRemoteEngine = true
            )
            route.contains("android") -> InstallationPlan(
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
            detected.any { it.contains("python") || it.contains("node") || it.contains("javascript") || it.contains("typescript") } -> InstallationPlan(
                destination = "Android / Linux local cuando sea compatible",
                availability = "Muchos proyectos pueden adaptarse; otros necesitan servicios externos",
                steps = listOf(
                    "Identificar el punto de inicio de la herramienta.",
                    "Preparar automáticamente el lenguaje y las dependencias compatibles.",
                    "Comprobar permisos, almacenamiento, red y arquitectura.",
                    "Mostrar un resumen sencillo y pedirte permiso para instalar.",
                    "Crear un acceso directo para abrirla sin escribir comandos."
                ),
                explanation = "Es una buena candidata para el motor local, pero algunas bibliotecas pueden necesitar Linux completo o conexión remota.",
                canPrepareLocally = true,
                requiresRemoteEngine = false
            )
            route.contains("jvm") || detected.any { it.contains("java") || it.contains("gradle") } -> InstallationPlan(
                destination = "Entorno Java / Linux",
                availability = "Depende de la versión de Java y de las bibliotecas",
                steps = listOf(
                    "Detectar la versión de Java necesaria.",
                    "Preparar las dependencias del proyecto.",
                    "Comprobar compatibilidad con Android ARM64.",
                    "Crear un botón para iniciar o abrir la herramienta."
                ),
                explanation = "Las herramientas Java pueden funcionar si sus dependencias son compatibles con el entorno disponible.",
                canPrepareLocally = true,
                requiresRemoteEngine = false
            )
            else -> InstallationPlan(
                destination = "Por determinar automáticamente",
                availability = "Necesita una inspección más profunda",
                steps = listOf(
                    "Leer los archivos de instalación y configuración.",
                    "Identificar el lenguaje, el sistema y las dependencias.",
                    "Buscar una forma compatible de prepararla.",
                    "Explicarte el resultado con opciones sencillas."
                ),
                explanation = "No hay información suficiente para prometer una instalación automática segura.",
                canPrepareLocally = false,
                requiresRemoteEngine = false
            )
        }
    }
}
