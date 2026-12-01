package com.githubuniversal.app.compatibility

/**
 * Conservative, explainable capability classification for GitHub projects.
 * This is a preflight estimate, never a security audit or a guarantee of execution.
 */
enum class ExecutionRoute { LOCAL_ANDROID, REMOTE_COMPUTE, DESKTOP_ONLY, MANUAL_REVIEW }

enum class Blocker {
    WINDOWS_BINARY, MACOS_BINARY, LINUX_DESKTOP_BINARY,
    DOCKER_DAEMON, KERNEL_PRIVILEGE, CUDA_OR_NVIDIA_GPU,
    DESKTOP_GUI, UNSUPPORTED_NATIVE_ABI, UNKNOWN_BUILD_SYSTEM
}

data class ToolEvidence(
    val paths: Set<String>,
    val readme: String = "",
    val declaredLanguage: String? = null,
    val deviceAbis: Set<String> = emptySet(),
    val hasPythonRuntime: Boolean = false,
    val hasNodeRuntime: Boolean = false,
    val hasJavaRuntime: Boolean = false,
    val hasLinuxUserland: Boolean = false,
    val hasRemoteBackend: Boolean = false
)

data class ToolAssessment(
    val route: ExecutionRoute,
    val blockers: Set<Blocker>,
    val detectedTechnologies: Set<String>,
    val reasons: List<String>,
    val requiresConfirmation: Boolean = true
)

object ToolCompatibilityClassifier {
    private val windows = setOf(".exe", ".msi", ".bat", ".cmd", ".ps1")
    private val mac = setOf(".dmg", ".app", ".pkg")
    private val linuxDesktop = setOf(".deb", ".rpm", ".appimage")
    private val desktopGui = listOf("tkinter", "pyqt", "pyside", "wxpython", "electron", "wpf", "winforms")
    private val cuda = listOf("cuda", "nvidia", "cudnn", "pytorch cuda", "tensorflow-gpu")
    private val kernel = listOf("kernel module", " /dev/", "insmod", "modprobe", "mount namespace")
    private val docker = listOf("docker run", "docker compose", "docker-compose", "dockerfile")

    fun assess(evidence: ToolEvidence): ToolAssessment {
        val paths = evidence.paths.map { it.lowercase() }
        val text = (evidence.readme + " " + paths.joinToString(" ")).lowercase()
        val blockers = linkedSetOf<Blocker>()
        val technologies = linkedSetOf<String>()
        val reasons = mutableListOf<String>()

        fun hasSuffix(suffixes: Set<String>) = paths.any { p -> suffixes.any { suffix -> p.endsWith(suffix) } }
        if (hasSuffix(windows)) { blockers += Blocker.WINDOWS_BINARY; reasons += "Incluye ejecutables o scripts específicos de Windows." }
        if (hasSuffix(mac)) { blockers += Blocker.MACOS_BINARY; reasons += "Incluye paquetes de macOS que Android no puede instalar." }
        if (hasSuffix(linuxDesktop)) { blockers += Blocker.LINUX_DESKTOP_BINARY; reasons += "Incluye paquetes de escritorio Linux; no son APK ni ejecutables Android." }
        if (docker.any(text::contains)) { blockers += Blocker.DOCKER_DAEMON; technologies += "Docker/OCI"; reasons += "Solicita Docker/Compose; Android no proporciona un daemon Docker compatible por defecto." }
        if (kernel.any(text::contains)) { blockers += Blocker.KERNEL_PRIVILEGE; reasons += "Parece requerir acceso al kernel, montaje o privilegios que una app Android normal no tiene." }
        if (cuda.any(text::contains)) { blockers += Blocker.CUDA_OR_NVIDIA_GPU; technologies += "CUDA"; reasons += "Solicita CUDA/NVIDIA; el hardware móvil y los controladores no equivalen a un servidor CUDA." }
        if (desktopGui.any(text::contains)) { blockers += Blocker.DESKTOP_GUI; reasons += "Detecta dependencias de interfaz gráfica de escritorio; necesitará adaptación o ejecución remota." }

        val python = evidence.declaredLanguage.equals("Python", true) || paths.any { it.endsWith(".py") }
        val node = evidence.declaredLanguage.equals("JavaScript", true) ||
            evidence.declaredLanguage.equals("TypeScript", true) ||
            paths.any { it.endsWith("package.json") || it.endsWith(".js") || it.endsWith(".ts") }
        val java = evidence.declaredLanguage.equals("Java", true) || paths.any { it.endsWith(".java") || it.endsWith(".gradle") }
        if (python) technologies += "Python"
        if (node) technologies += "Node.js"
        if (java) technologies += "Java/JVM"

        val runtimeMissing = (python && !evidence.hasPythonRuntime) ||
            (node && !evidence.hasNodeRuntime) || (java && !evidence.hasJavaRuntime)
        if (runtimeMissing) {
            reasons += "Se detectó un lenguaje cuyo motor no está disponible en esta instalación."
        }

        val localCandidate = blockers.isEmpty() && !runtimeMissing && (python || node || java)
        val route = when {
            localCandidate -> ExecutionRoute.LOCAL_ANDROID
            blockers.isNotEmpty() && evidence.hasRemoteBackend -> ExecutionRoute.REMOTE_COMPUTE
            blockers.isNotEmpty() -> ExecutionRoute.DESKTOP_ONLY
            evidence.hasLinuxUserland -> ExecutionRoute.LOCAL_ANDROID
            else -> ExecutionRoute.MANUAL_REVIEW
        }
        if (route == ExecutionRoute.REMOTE_COMPUTE) reasons += "La ruta recomendada es un entorno remoto compatible; no se ejecutará en el teléfono."
        if (route == ExecutionRoute.MANUAL_REVIEW) reasons += "No hay evidencia suficiente para recomendar una ejecución segura y compatible."
        return ToolAssessment(route, blockers, technologies, reasons.distinct())
    }
}
