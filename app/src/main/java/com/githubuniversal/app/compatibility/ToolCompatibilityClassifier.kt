package com.githubuniversal.app.compatibility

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
    val hasRustRuntime: Boolean = false,
    val hasGoRuntime: Boolean = false,
    val hasWasmRuntime: Boolean = false,
    val hasPhpRuntime: Boolean = false,
    val hasRubyRuntime: Boolean = false,
    val hasPerlRuntime: Boolean = false,
    val hasLuaRuntime: Boolean = false,
    val hasShellRuntime: Boolean = false,
    val hasRRuntime: Boolean = false,
    val hasJuliaRuntime: Boolean = false,
    val hasDartRuntime: Boolean = false,
    val hasSwiftRuntime: Boolean = false,
    val hasDotnetRuntime: Boolean = false,
    val hasCCompiler: Boolean = false,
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
    private val nativeLibrarySuffixes = setOf(".so", ".dll", ".dylib", ".a")

    fun assess(evidence: ToolEvidence): ToolAssessment {
        val paths = evidence.paths.map { it.lowercase() }
        val text = (evidence.readme + " " + paths.joinToString(" ")).lowercase()
        val blockers = linkedSetOf<Blocker>()
        val technologies = linkedSetOf<String>()
        val reasons = mutableListOf<String>()

        fun hasSuffix(suffixes: Set<String>) =
            paths.any { path -> suffixes.any { suffix -> path.endsWith(suffix) } }

        if (hasSuffix(windows)) {
            blockers += Blocker.WINDOWS_BINARY
            reasons += "Incluye ejecutables o scripts específicos de Windows."
        }
        if (hasSuffix(mac)) {
            blockers += Blocker.MACOS_BINARY
            reasons += "Incluye paquetes de macOS que Android no puede instalar."
        }
        if (hasSuffix(linuxDesktop)) {
            blockers += Blocker.LINUX_DESKTOP_BINARY
            reasons += "Incluye paquetes de escritorio Linux; no son APK ni ejecutables Android."
        }
        if (docker.any(text::contains)) {
            blockers += Blocker.DOCKER_DAEMON
            technologies += "Docker/OCI"
            reasons += "Solicita Docker/Compose; Android no proporciona un daemon Docker compatible por defecto."
        }
        if (kernel.any(text::contains)) {
            blockers += Blocker.KERNEL_PRIVILEGE
            reasons += "Parece requerir acceso al kernel, montaje o privilegios que una app Android normal no tiene."
        }
        if (cuda.any(text::contains)) {
            blockers += Blocker.CUDA_OR_NVIDIA_GPU
            technologies += "CUDA"
            reasons += "Solicita CUDA/NVIDIA; el hardware móvil y los controladores no equivalen a un servidor CUDA."
        }
        if (desktopGui.any(text::contains)) {
            blockers += Blocker.DESKTOP_GUI
            reasons += "Detecta dependencias de interfaz gráfica de escritorio; necesitará adaptación o ejecución remota."
        }

        val python = evidence.declaredLanguage.equals("Python", true) ||
            paths.any { it.endsWith(".py") } || "requirements.txt" in paths
        val node = evidence.declaredLanguage.equals("JavaScript", true) ||
            evidence.declaredLanguage.equals("TypeScript", true) ||
            paths.any { it.endsWith("package.json") || it.endsWith(".js") || it.endsWith(".mjs") || it.endsWith(".cjs") || it.endsWith(".ts") }
        val java = evidence.declaredLanguage.equals("Java", true) ||
            evidence.declaredLanguage.equals("Kotlin", true) ||
            paths.any { it.endsWith(".java") || it.endsWith(".kt") || it.endsWith(".gradle") || it.endsWith(".gradle.kts") || it.endsWith("pom.xml") }
        val rust = evidence.declaredLanguage.equals("Rust", true) ||
            paths.any { it.endsWith(".rs") || it.endsWith("cargo.toml") }
        val go = evidence.declaredLanguage.equals("Go", true) ||
            paths.any { it.endsWith(".go") || it.endsWith("go.mod") }
        val php = evidence.declaredLanguage.equals("PHP", true) ||
            paths.any { it.endsWith(".php") || it.endsWith("composer.json") }
        val ruby = evidence.declaredLanguage.equals("Ruby", true) ||
            paths.any { it.endsWith(".rb") || it.endsWith("gemfile") }
        val perl = evidence.declaredLanguage.equals("Perl", true) ||
            paths.any { it.endsWith(".pl") || it.endsWith("cpanfile") }
        val lua = evidence.declaredLanguage.equals("Lua", true) || paths.any { it.endsWith(".lua") }
        val shell = evidence.declaredLanguage.equals("Shell", true) ||
            paths.any { it.endsWith(".sh") || it.endsWith(".bash") }
        val r = evidence.declaredLanguage.equals("R", true) || paths.any { it.endsWith(".r") }
        val julia = evidence.declaredLanguage.equals("Julia", true) || paths.any { it.endsWith(".jl") }
        val dart = evidence.declaredLanguage.equals("Dart", true) ||
            paths.any { it.endsWith(".dart") || it.endsWith("pubspec.yaml") }
        val swift = evidence.declaredLanguage.equals("Swift", true) ||
            paths.any { it.endsWith(".swift") || it.endsWith("package.swift") }
        val dotnet = evidence.declaredLanguage.equals("C#", true) ||
            paths.any { it.endsWith(".cs") || it.endsWith(".csproj") || it.endsWith(".sln") }
        val cCpp = evidence.declaredLanguage in setOf("C", "C++") ||
            paths.any { it.endsWith(".c") || it.endsWith(".cc") || it.endsWith(".cpp") || it.endsWith(".h") || it.endsWith(".hpp") }
        val wasm = paths.any { it.endsWith(".wasm") || it.endsWith(".wat") } ||
            text.contains("webassembly") || Regex("""\bwasm\b""").containsMatchIn(text)
        val nativeLibrary = paths.any { path -> nativeLibrarySuffixes.any(path::endsWith) }

        if (python) technologies += "Python"
        if (node) technologies += "Node.js"
        if (java) technologies += "Java/Kotlin"
        if (rust) technologies += "Rust"
        if (go) technologies += "Go"
        if (php) technologies += "PHP"
        if (ruby) technologies += "Ruby"
        if (perl) technologies += "Perl"
        if (lua) technologies += "Lua"
        if (shell) technologies += "Shell"
        if (r) technologies += "R"
        if (julia) technologies += "Julia"
        if (dart) technologies += "Dart"
        if (swift) technologies += "Swift"
        if (dotnet) technologies += ".NET"
        if (cCpp) technologies += "C/C++"
        if (wasm) technologies += "WebAssembly"

        val runtimeMissing =
            (python && !evidence.hasPythonRuntime) ||
            (node && !evidence.hasNodeRuntime) ||
            (java && !evidence.hasJavaRuntime) ||
            (rust && !evidence.hasRustRuntime) ||
            (go && !evidence.hasGoRuntime) ||
            (php && !evidence.hasPhpRuntime) ||
            (ruby && !evidence.hasRubyRuntime) ||
            (perl && !evidence.hasPerlRuntime) ||
            (lua && !evidence.hasLuaRuntime) ||
            (shell && !evidence.hasShellRuntime) ||
            (r && !evidence.hasRRuntime) ||
            (julia && !evidence.hasJuliaRuntime) ||
            (dart && !evidence.hasDartRuntime) ||
            (swift && !evidence.hasSwiftRuntime) ||
            (dotnet && !evidence.hasDotnetRuntime) ||
            (cCpp && !evidence.hasCCompiler) ||
            (wasm && !evidence.hasWasmRuntime)

        if (runtimeMissing) {
            reasons += "Se detectó una tecnología cuyo motor o herramienta de compilación no está disponible o no se ha verificado."
        }
        if (nativeLibrary && cCpp && !evidence.hasCCompiler) {
            blockers += Blocker.UNKNOWN_BUILD_SYSTEM
            reasons += "Se incluyen bibliotecas nativas; hace falta comprobar ABI, NDK y toolchain."
        }

        val supportedAbiGroups = evidence.deviceAbis.mapNotNull(::abiGroup).toSet()
        val nativePaths = paths.filter { path -> nativeLibrarySuffixes.any(path::endsWith) }
        val nativeTargets = nativePaths.flatMap { path ->
            listOf("arm64-v8a", "aarch64", "arm64", "armeabi-v7a", "armv7", "armhf",
                "x86_64", "amd64", "i686", "x86").filter { path.contains(it) }
        }.mapNotNull(::abiGroup).toSet()
        if (nativeTargets.isNotEmpty() && supportedAbiGroups.isNotEmpty() &&
            nativeTargets.intersect(supportedAbiGroups).isEmpty()
        ) {
            blockers += Blocker.UNSUPPORTED_NATIVE_ABI
            reasons += "Los binarios nativos detectados no parecen incluir una ABI compatible con este teléfono."
        }

        if (technologies.isEmpty() && blockers.isEmpty()) {
            blockers += Blocker.UNKNOWN_BUILD_SYSTEM
            reasons += "No se pudo identificar un lenguaje o sistema de preparación compatible."
        }

        val hardBlockers = blockers - Blocker.UNKNOWN_BUILD_SYSTEM
        val hasRunnableRuntime =
            (python && evidence.hasPythonRuntime) ||
            (node && evidence.hasNodeRuntime) ||
            (java && evidence.hasJavaRuntime) ||
            (rust && evidence.hasRustRuntime) ||
            (go && evidence.hasGoRuntime) ||
            (php && evidence.hasPhpRuntime) ||
            (ruby && evidence.hasRubyRuntime) ||
            (perl && evidence.hasPerlRuntime) ||
            (lua && evidence.hasLuaRuntime) ||
            (shell && evidence.hasShellRuntime) ||
            (r && evidence.hasRRuntime) ||
            (julia && evidence.hasJuliaRuntime) ||
            (dart && evidence.hasDartRuntime) ||
            (swift && evidence.hasSwiftRuntime) ||
            (dotnet && evidence.hasDotnetRuntime) ||
            (cCpp && evidence.hasCCompiler) ||
            (wasm && evidence.hasWasmRuntime)

        val localCandidate = hardBlockers.isEmpty() && !runtimeMissing && hasRunnableRuntime
        val route = when {
            hardBlockers.isNotEmpty() && evidence.hasRemoteBackend -> ExecutionRoute.REMOTE_COMPUTE
            hardBlockers.isNotEmpty() -> ExecutionRoute.DESKTOP_ONLY
            Blocker.UNKNOWN_BUILD_SYSTEM in blockers -> ExecutionRoute.MANUAL_REVIEW
            runtimeMissing -> ExecutionRoute.MANUAL_REVIEW
            localCandidate -> ExecutionRoute.LOCAL_ANDROID
            evidence.hasLinuxUserland -> ExecutionRoute.LOCAL_ANDROID
            else -> ExecutionRoute.MANUAL_REVIEW
        }

        if (route == ExecutionRoute.REMOTE_COMPUTE) {
            reasons += "La ruta recomendada es un entorno remoto compatible; no se ejecutará en el teléfono."
        }
        if (route == ExecutionRoute.MANUAL_REVIEW) {
            reasons += "No hay evidencia suficiente para recomendar una ejecución segura y compatible."
        }
        return ToolAssessment(route, blockers, technologies, reasons.distinct())
    }

    private fun abiGroup(abi: String): String? {
        val value = abi.lowercase()
        return when {
            value in setOf("arm64-v8a", "aarch64", "arm64") -> "arm64"
            value in setOf("armeabi-v7a", "armv7", "armhf") -> "armv7"
            value in setOf("x86_64", "amd64") -> "x86_64"
            value in setOf("x86", "i686") -> "x86"
            else -> null
        }
    }
}
