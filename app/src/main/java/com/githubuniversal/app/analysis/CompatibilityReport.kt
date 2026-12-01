package com.githubuniversal.app.analysis

import com.githubuniversal.app.compatibility.Blocker
import com.githubuniversal.app.compatibility.ExecutionRoute
import com.githubuniversal.app.compatibility.ProjectAnalysis
import com.githubuniversal.app.compatibility.ToolAssessment

data class CompatibilityReport(
    val title: String,
    val route: String,
    val summary: String,
    val detected: List<String>,
    val nextStep: String,
    val confidence: String
)

object CompatibilityReportFactory {
    fun create(
        title: String,
        assessment: ToolAssessment,
        project: ProjectAnalysis,
        analysisTruncated: Boolean = false
    ): CompatibilityReport {
        val route = when (assessment.route) {
            ExecutionRoute.LOCAL_ANDROID -> "Android local"
            ExecutionRoute.REMOTE_COMPUTE -> "Equipo/servidor remoto"
            ExecutionRoute.DESKTOP_ONLY -> "Solo ordenador"
            ExecutionRoute.MANUAL_REVIEW -> "Revisión manual"
        }
        val detected = (assessment.detectedTechnologies + project.technologies +
            assessment.blockers.map(::blockerLabel)).distinct().sorted()
        val reasons = (assessment.reasons + project.summary +
            if (analysisTruncated) listOf("GitHub indicó que el árbol del repositorio está truncado; el análisis puede estar incompleto.") else emptyList()
        ).distinct()
        val next = when (assessment.route) {
            ExecutionRoute.LOCAL_ANDROID -> "Revisar dependencias y preparar el entorno local compatible."
            ExecutionRoute.REMOTE_COMPUTE -> "Comprobar un equipo o servicio remoto compatible antes de preparar."
            ExecutionRoute.DESKTOP_ONLY -> "Abrir el proyecto en un ordenador compatible o buscar una alternativa."
            ExecutionRoute.MANUAL_REVIEW -> "Revisar los archivos detectados; todavía no se recomienda instalar."
        }
        return CompatibilityReport(
            title = title,
            route = route,
            summary = reasons.joinToString(" ").ifBlank { "No se encontraron bloqueos conocidos en esta inspección." },
            detected = detected,
            nextStep = next,
            confidence = if (analysisTruncated || project.needsManualReview || assessment.route == ExecutionRoute.MANUAL_REVIEW) {
                "Orientativo · requiere revisión"
            } else {
                "Orientativo · prediagnóstico"
            }
        )
    }

    private fun blockerLabel(blocker: Blocker): String = when (blocker) {
        Blocker.WINDOWS_BINARY -> "Binario de Windows"
        Blocker.MACOS_BINARY -> "Paquete de macOS"
        Blocker.LINUX_DESKTOP_BINARY -> "Paquete Linux de escritorio"
        Blocker.DOCKER_DAEMON -> "Docker/OCI"
        Blocker.KERNEL_PRIVILEGE -> "Acceso al kernel"
        Blocker.CUDA_OR_NVIDIA_GPU -> "CUDA/GPU NVIDIA"
        Blocker.DESKTOP_GUI -> "Interfaz gráfica de escritorio"
        Blocker.UNSUPPORTED_NATIVE_ABI -> "ABI nativa no compatible"
        Blocker.UNKNOWN_BUILD_SYSTEM -> "Sistema de compilación desconocido"
    }
}
