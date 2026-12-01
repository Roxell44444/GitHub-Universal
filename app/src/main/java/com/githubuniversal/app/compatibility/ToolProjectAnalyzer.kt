package com.githubuniversal.app.compatibility

/**
 * Static repository inspection. It never executes scripts or installs dependencies.
 * Findings are hints for a later user-confirmed execution plan.
 */
enum class ProjectRisk {
    INSTALL_HOOKS, SHELL_PIPE_DOWNLOAD, PRIVILEGE_ESCALATION,
    SECRET_MATERIAL, NATIVE_BUILD, NETWORK_BOOTSTRAP
}

data class ProjectAnalysis(
    val manifests: Set<String>,
    val lockfiles: Set<String>,
    val entrypointCandidates: List<String>,
    val technologies: Set<String>,
    val risks: Set<ProjectRisk>,
    val needsManualReview: Boolean,
    val summary: List<String>
)

object ToolProjectAnalyzer {
    private val manifestNames = setOf(
        "requirements.txt", "pyproject.toml", "setup.py", "pipfile",
        "package.json", "package-lock.json", "pnpm-lock.yaml", "yarn.lock",
        "pom.xml", "build.gradle", "build.gradle.kts", "cargo.toml",
        "go.mod", "composer.json", "gemfile", "cpanfile", "makefile",
        "dockerfile", "docker-compose.yml", "pubspec.yaml",
        "package.swift", "project.toml", "global.json", "nuget.config"
    )
    private val lockNames = setOf(
        "poetry.lock", "uv.lock", "pipfile.lock", "package-lock.json",
        "pnpm-lock.yaml", "yarn.lock", "cargo.lock", "composer.lock",
        "gemfile.lock", "cpanfile.snapshot"
    )
    private val entryNames = setOf(
        "main.py", "app.py", "__main__.py",
        "main.js", "index.js", "server.js", "main.mjs", "index.mjs", "main.cjs",
        "main.ts", "index.ts",
        "main.go", "main.rs",
        "main.sh", "run.sh", "start.sh",
        "index.php", "main.php",
        "main.rb", "main.pl", "main.lua",
        "main.r", "index.r", "main.java", "app.java",
        "main.jl", "main.dart", "main.swift",
        "main.c", "main.cc", "main.cpp", "main.cxx"
    )

    fun analyze(paths: Set<String>, fileContents: Map<String, String> = emptyMap()): ProjectAnalysis {
        val originalPaths = paths.map { it.replace('\\', '/').trimStart('/') }
        val normalized = originalPaths.map { it.lowercase() }
        val baseNames = normalized.map { it.substringAfterLast('/') }.toSet()
        val manifests = baseNames.intersect(manifestNames)
        val locks = baseNames.intersect(lockNames)
        val entries = originalPaths.filter { path ->
            val baseName = path.substringAfterLast('/').lowercase()
            entryNames.contains(baseName) || baseName.endsWith(".csproj")
        }.sorted()
        val text = fileContents.entries.joinToString("\n") { (path, body) ->
            path.lowercase() + "\n" + body.lowercase()
        }
        val pathText = normalized.joinToString(" ")
        val technologies = linkedSetOf<String>()

        if (manifests.any { it in setOf("requirements.txt", "pyproject.toml", "setup.py", "pipfile") } ||
            entries.any { it.endsWith(".py", true) }
        ) technologies += "Python"
        if ("package.json" in manifests || entries.any {
            it.endsWith(".js", true) || it.endsWith(".mjs", true) ||
                it.endsWith(".cjs", true) || it.endsWith(".ts", true)
        }) {
            technologies += "Node.js"
        }
        if (manifests.any { it in setOf("pom.xml", "build.gradle", "build.gradle.kts") } ||
            entries.any { it.endsWith(".java", true) || it.endsWith(".kt", true) }
        ) technologies += "JVM"
        if ("cargo.toml" in manifests || entries.any { it.endsWith(".rs", true) }) technologies += "Rust"
        if ("go.mod" in manifests || entries.any { it.endsWith(".go", true) }) technologies += "Go"
        if ("composer.json" in manifests || entries.any { it.endsWith(".php", true) }) technologies += "PHP"
        if ("gemfile" in manifests || entries.any { it.endsWith(".rb", true) }) technologies += "Ruby"
        if ("cpanfile" in manifests || entries.any { it.endsWith(".pl", true) }) technologies += "Perl"
        if (entries.any { it.endsWith(".lua", true) }) technologies += "Lua"
        if (entries.any { it.endsWith(".r", true) } || pathText.contains(".r ")) technologies += "R"
        if (entries.any { it.endsWith(".sh", true) || it.endsWith(".bash", true) }) technologies += "Shell"
        val hasNativeSources = normalized.any { path ->
            listOf(".c", ".cc", ".cpp", ".cxx", ".h", ".hpp").any(path::endsWith)
        }
        if (hasNativeSources) technologies += "C/C++"
        if (entries.any { it.endsWith(".jl", true) } || "project.toml" in manifests) technologies += "Julia"
        if (entries.any { it.endsWith(".dart", true) } || "pubspec.yaml" in manifests) technologies += "Dart"
        if (entries.any { it.endsWith(".swift", true) } || "package.swift" in manifests) technologies += "Swift"
        if (entries.any { it.endsWith(".csproj", true) || it.endsWith(".cs", true) } ||
            normalized.any { it.endsWith(".sln") || it.endsWith(".cs") }
        ) technologies += ".NET"
        if ("dockerfile" in manifests || "docker-compose.yml" in manifests) technologies += "Docker/OCI"

        val risks = linkedSetOf<ProjectRisk>()
        if (Regex("""(?i)(preinstall|postinstall|prepare)\s*["']?\s*:""").containsMatchIn(text)) risks += ProjectRisk.INSTALL_HOOKS
        if (Regex("""(?i)(curl|wget)\b[^\n|]*\|\s*(sh|bash)""").containsMatchIn(text)) risks += ProjectRisk.SHELL_PIPE_DOWNLOAD
        if (Regex("""(?i)\b(sudo|doas|su -c|privileged:\s*true)\b""").containsMatchIn(text)) risks += ProjectRisk.PRIVILEGE_ESCALATION
        if (Regex("""(?i)(ghp_[a-z0-9]{20,}|github_pat_[a-z0-9_]{20,}|-----begin (rsa |ec )?private key-----|api[_-]?key\s*[:=]\s*["'][^"']{12,})""").containsMatchIn(text)) risks += ProjectRisk.SECRET_MATERIAL
        if (hasNativeSources || normalized.any { it.endsWith(".rs") || it.endsWith(".go") }) {
            risks += ProjectRisk.NATIVE_BUILD
        }
        if (Regex("""(?i)(install\.sh|bootstrap\.sh|setup\.sh)""").containsMatchIn(pathText)) risks += ProjectRisk.NETWORK_BOOTSTRAP

        val summary = mutableListOf<String>()
        if (manifests.isNotEmpty()) summary += "Se detectaron manifiestos: " + manifests.sorted().joinToString(", ")
        if (locks.isNotEmpty()) summary += "Hay archivos de bloqueo de dependencias."
        if (entries.isNotEmpty()) summary += "Posibles puntos de entrada: " + entries.joinToString(", ")
        if (risks.isNotEmpty()) summary += "Hay señales que requieren revisión antes de ejecutar código."
        if (manifests.isEmpty()) summary += "No se detectó un manifiesto de dependencias conocido."
        return ProjectAnalysis(
            manifests, locks, entries, technologies, risks,
            risks.isNotEmpty() || manifests.isEmpty(), summary
        )
    }
}
