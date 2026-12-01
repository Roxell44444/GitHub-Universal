package com.githubuniversal.app.engines

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build

data class TermuxCommandSpec(
    val executablePath: String,
    val arguments: List<String>,
    val workingDirectory: String,
    val label: String,
    val description: String
)

data class TermuxStatus(
    val installed: Boolean,
    val runCommandPermissionGranted: Boolean
) {
    val readyForCommands: Boolean get() = installed && runCommandPermissionGranted
}

data class EngineCard(
    val id: String,
    val name: String,
    val status: String,
    val details: String
)

object ExecutionEngineRegistry {
    fun catalog(termux: TermuxStatus): List<EngineCard> = listOf(
        EngineCard(
            id = "termux",
            name = "Termux · Linux y CLI",
            status = when {
                !termux.installed -> "No instalado"
                !termux.runCommandPermissionGranted -> "Necesita autorización"
                else -> "Conectable"
            },
            details = "Amplía Android con lenguajes, compiladores, Git y herramientas de terminal."
        ),
        EngineCard(
            id = "wasm",
            name = "WebAssembly",
            status = "Motor por integrar",
            details = "Para módulos WASM portables; se añadirá un runtime con límites de memoria y tiempo."
        ),
        EngineCard(
            id = "remote-pc",
            name = "PC Windows · macOS · Linux",
            status = "Agente por configurar",
            details = "Para programas de escritorio, GUI, CUDA y compilaciones pesadas."
        ),
        EngineCard(
            id = "remote-sandbox",
            name = "Sandbox remoto",
            status = "Adaptador en desarrollo",
            details = "Para repositorios no confiables mediante contenedores aislados y límites de recursos."
        )
    )
}

/**
 * Planner for the official Termux RUN_COMMAND interface.
 * Only generated commands are sent; repository names, commit IDs and paths are validated.
 */
object TermuxCommandPlanner {
    private const val TERMUX_BASH = "/data/data/com.termux/files/usr/bin/bash"
    private const val TERMUX_PKG = "/data/data/com.termux/files/usr/bin/pkg"
    private const val HOME_ROOT = "~/GitHubUniversal"

    private val repoPart = Regex("^[A-Za-z0-9_.-]{1,100}$")
    private val shaPattern = Regex("^[a-fA-F0-9]{40}$")

    fun prepareRepository(fullName: String, commitSha: String): TermuxCommandSpec {
        val parts = fullName.split('/')
        require(parts.size == 2 && parts.all { repoPart.matches(it) && it != "." && it != ".." }) {
            "El nombre del repositorio no tiene un formato válido."
        }
        require(shaPattern.matches(commitSha)) { "El commit del repositorio no es válido." }

        val slug = parts[0] + "_" + parts[1] + "_" + commitSha.take(12)
        val archiveUrl = "https://codeload.github.com/" + parts[0] + "/" + parts[1] + "/zip/" + commitSha
        val destination = "$HOME_ROOT/$slug"
        val archive = "$HOME_ROOT/.downloads/$slug.zip"
        val staging = "$HOME_ROOT/.staging-$slug"

        val script = """
            set -eu
            command -v curl >/dev/null 2>&1 || pkg install -y curl
            command -v unzip >/dev/null 2>&1 || pkg install -y unzip
            mkdir -p "$HOME_ROOT/.downloads"
            if [ -d "$destination" ]; then
              echo "Este commit ya está preparado en: $destination"
              exit 0
            fi
            rm -rf "$staging"
            mkdir -p "$staging"
            curl --fail --location --retry 2 --connect-timeout 20 --max-time 180 "$archiveUrl" -o "$archive"
            unzip -q "$archive" -d "$staging"
            top_dir="$(find "$staging" -mindepth 1 -maxdepth 1 -type d -print -quit)"
            if [ -z "${'" ]; then
              echo "El archivo del repositorio no contiene una carpeta raíz válida."
              exit 20
            fi
            mv "\$top_dir" "$destination"
            rm -rf "$staging" "$archive"
            echo "Proyecto preparado en: $destination"
            echo "Los scripts no se han ejecutado. Revisa el código antes de continuar."
        """.trimIndent()

        return TermuxCommandSpec(
            executablePath = TERMUX_BASH,
            arguments = listOf("-lc", script),
            workingDirectory = "~/",
            label = "Preparar " + fullName,
            description = "Descarga el commit " + commitSha + " en Termux, extrae sus archivos y no ejecuta scripts."
        )
    }

    fun installRuntime(technology: String): TermuxCommandSpec {
        val packages = when (technology.lowercase()) {
            "python" -> listOf("python")
            "node.js", "javascript", "typescript" -> listOf("nodejs-lts")
            "java", "jvm", "kotlin" -> listOf("openjdk-21")
            "rust" -> listOf("rust")
            "go" -> listOf("golang")
            "c", "c++", "native" -> listOf("clang", "make", "cmake")
            "php" -> listOf("php")
            "ruby" -> listOf("ruby")
            "perl" -> listOf("perl")
            "lua" -> listOf("lua")
            "shell" -> listOf("bash")
            else -> throw IllegalArgumentException("No existe todavía un paquete automático para " + technology + ".")
        }
        return TermuxCommandSpec(
            executablePath = TERMUX_PKG,
            arguments = listOf("install") + packages,
            workingDirectory = "~/",
            label = "Instalar motor " + technology,
            description = "Instala paquetes desde los repositorios configurados en Termux."
        )
    }

    fun runEntrypoint(
        fullName: String,
        commitSha: String,
        entrypoint: String,
        technologies: Set<String>,
        projectFiles: Set<String> = emptySet()
    ): TermuxCommandSpec {
        val projectDirectory = projectDirectory(fullName, commitSha)
        val normalized = entrypoint.replace('\\', '/')
        require(
            normalized.isNotBlank() &&
                !normalized.startsWith("/") &&
                normalized.split('/').none { it == ".." || it == "." || it.isBlank() } &&
                normalized.none { it == '\u0000' }
        ) { "La ruta del archivo de inicio no es válida." }

        val execution = when {
            normalized.endsWith(".py", true) && technologies.any { it.equals("Python", true) } ->
                Triple("/data/data/com.termux/files/usr/bin/python", listOf(normalized), "Ejecutar Python")
            normalized.endsWith(".js", true) &&
                technologies.any { it.equals("Node.js", true) || it.equals("JavaScript", true) } ->
                Triple("/data/data/com.termux/files/usr/bin/node", listOf(normalized), "Ejecutar Node.js")
            normalized.endsWith(".go", true) && technologies.any { it.equals("Go", true) } ->
                Triple("/data/data/com.termux/files/usr/bin/go", listOf("run", normalized), "Ejecutar Go")
            normalized.endsWith(".php", true) && technologies.any { it.equals("PHP", true) } ->
                Triple("/data/data/com.termux/files/usr/bin/php", listOf(normalized), "Ejecutar PHP")
            normalized.endsWith(".rb", true) && technologies.any { it.equals("Ruby", true) } ->
                Triple("/data/data/com.termux/files/usr/bin/ruby", listOf(normalized), "Ejecutar Ruby")
            normalized.endsWith(".pl", true) && technologies.any { it.equals("Perl", true) } ->
                Triple("/data/data/com.termux/files/usr/bin/perl", listOf(normalized), "Ejecutar Perl")
            normalized.endsWith(".lua", true) && technologies.any { it.equals("Lua", true) } ->
                Triple("/data/data/com.termux/files/usr/bin/lua", listOf(normalized), "Ejecutar Lua")
            (normalized.endsWith(".sh", true) || normalized.endsWith(".bash", true)) &&
                technologies.any { it.equals("Shell", true) } ->
                Triple("/data/data/com.termux/files/usr/bin/bash", listOf(normalized), "Ejecutar Shell")
            normalized.endsWith(".rs", true) && technologies.any { it.equals("Rust", true) } &&
                projectFiles.any { it.substringAfterLast('/').equals("Cargo.toml", true) } ->
                Triple("/data/data/com.termux/files/usr/bin/cargo", listOf("run"), "Ejecutar Rust/Cargo")
            else -> throw IllegalArgumentException("No se reconoce una orden de inicio segura para " + normalized + ".")
        }

        return TermuxCommandSpec(
            executablePath = execution.first,
            arguments = execution.second,
            workingDirectory = projectDirectory,
            label = execution.third + " · " + fullName,
            description = "Ejecuta " + normalized + " en Termux. El código del repositorio puede acceder a los permisos disponibles para Termux."
        )
    }

    fun projectDirectory(fullName: String, commitSha: String): String {
        val parts = fullName.split('/')
        require(parts.size == 2 && parts.all { repoPart.matches(it) && it != "." && it != ".." }) {
            "El nombre del repositorio no tiene un formato válido."
        }
        require(shaPattern.matches(commitSha)) { "El commit del repositorio no es válido." }
        return "$HOME_ROOT/" + parts[0] + "_" + parts[1] + "_" + commitSha.take(12)
    }
}

object TermuxBridge {
    const val PACKAGE_NAME = "com.termux"
    const val RUN_COMMAND_PERMISSION = "com.termux.permission.RUN_COMMAND"

    private const val SERVICE_NAME = "com.termux.app.RunCommandService"
    private const val ACTION_RUN_COMMAND = "com.termux.RUN_COMMAND"
    private const val EXTRA_COMMAND_PATH = "com.termux.RUN_COMMAND_PATH"
    private const val EXTRA_ARGUMENTS = "com.termux.RUN_COMMAND_ARGUMENTS"
    private const val EXTRA_WORKDIR = "com.termux.RUN_COMMAND_WORKDIR"
    private const val EXTRA_BACKGROUND = "com.termux.RUN_COMMAND_BACKGROUND"
    private const val EXTRA_SESSION_ACTION = "com.termux.RUN_COMMAND_SESSION_ACTION"
    private const val EXTRA_COMMAND_LABEL = "com.termux.RUN_COMMAND_COMMAND_LABEL"
    private const val EXTRA_COMMAND_DESCRIPTION = "com.termux.RUN_COMMAND_COMMAND_DESCRIPTION"

    fun status(context: Context): TermuxStatus {
        val installed = isInstalled(context)
        val permission = installed &&
            context.checkSelfPermission(RUN_COMMAND_PERMISSION) == PackageManager.PERMISSION_GRANTED
        return TermuxStatus(installed, permission)
    }

    @Suppress("DEPRECATION")
    fun isInstalled(context: Context): Boolean = try {
        if (Build.VERSION.SDK_INT >= 33) {
            context.packageManager.getPackageInfo(
                PACKAGE_NAME,
                PackageManager.PackageInfoFlags.of(0)
            )
        } else {
            context.packageManager.getPackageInfo(PACKAGE_NAME, 0)
        }
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    fun launch(context: Context, command: TermuxCommandSpec) {
        val current = status(context)
        check(current.installed) {
            "Instala Termux desde su fuente oficial antes de activar este motor."
        }
        check(current.runCommandPermissionGranted) {
            "Autoriza «Ejecutar comandos en Termux» en los permisos de GitHub Universal y vuelve a intentarlo."
        }

        val intent = Intent().apply {
            component = ComponentName(PACKAGE_NAME, SERVICE_NAME)
            action = ACTION_RUN_COMMAND
            putExtra(EXTRA_COMMAND_PATH, command.executablePath)
            putExtra(EXTRA_ARGUMENTS, command.arguments.toTypedArray())
            putExtra(EXTRA_WORKDIR, command.workingDirectory)
            putExtra(EXTRA_BACKGROUND, false)
            putExtra(EXTRA_SESSION_ACTION, "0")
            putExtra(EXTRA_COMMAND_LABEL, command.label)
            putExtra(EXTRA_COMMAND_DESCRIPTION, command.description)
        }
        context.startService(intent)
    }
}
}top_dir" ]; then
              echo "El archivo del repositorio no contiene una carpeta raíz válida."
              exit 20
            fi
            mv "${'" "$destination"
            rm -rf "$staging" "$archive"
            echo "Proyecto preparado en: $destination"
            echo "Los scripts no se han ejecutado. Revisa el código antes de continuar."
        """.trimIndent()

        return TermuxCommandSpec(
            executablePath = TERMUX_BASH,
            arguments = listOf("-lc", script),
            workingDirectory = "~/",
            label = "Preparar " + fullName,
            description = "Descarga el commit " + commitSha + " en Termux, extrae sus archivos y no ejecuta scripts."
        )
    }

    fun installRuntime(technology: String): TermuxCommandSpec {
        val packages = when (technology.lowercase()) {
            "python" -> listOf("python")
            "node.js", "javascript", "typescript" -> listOf("nodejs-lts")
            "java", "jvm", "kotlin" -> listOf("openjdk-21")
            "rust" -> listOf("rust")
            "go" -> listOf("golang")
            "c", "c++", "native" -> listOf("clang", "make", "cmake")
            "php" -> listOf("php")
            "ruby" -> listOf("ruby")
            "perl" -> listOf("perl")
            "lua" -> listOf("lua")
            "shell" -> listOf("bash")
            else -> throw IllegalArgumentException("No existe todavía un paquete automático para " + technology + ".")
        }
        return TermuxCommandSpec(
            executablePath = TERMUX_PKG,
            arguments = listOf("install") + packages,
            workingDirectory = "~/",
            label = "Instalar motor " + technology,
            description = "Instala paquetes desde los repositorios configurados en Termux."
        )
    }

    fun runEntrypoint(
        fullName: String,
        commitSha: String,
        entrypoint: String,
        technologies: Set<String>,
        projectFiles: Set<String> = emptySet()
    ): TermuxCommandSpec {
        val projectDirectory = projectDirectory(fullName, commitSha)
        val normalized = entrypoint.replace('\\', '/')
        require(
            normalized.isNotBlank() &&
                !normalized.startsWith("/") &&
                normalized.split('/').none { it == ".." || it == "." || it.isBlank() } &&
                normalized.none { it == '\u0000' }
        ) { "La ruta del archivo de inicio no es válida." }

        val execution = when {
            normalized.endsWith(".py", true) && technologies.any { it.equals("Python", true) } ->
                Triple("/data/data/com.termux/files/usr/bin/python", listOf(normalized), "Ejecutar Python")
            normalized.endsWith(".js", true) &&
                technologies.any { it.equals("Node.js", true) || it.equals("JavaScript", true) } ->
                Triple("/data/data/com.termux/files/usr/bin/node", listOf(normalized), "Ejecutar Node.js")
            normalized.endsWith(".go", true) && technologies.any { it.equals("Go", true) } ->
                Triple("/data/data/com.termux/files/usr/bin/go", listOf("run", normalized), "Ejecutar Go")
            normalized.endsWith(".php", true) && technologies.any { it.equals("PHP", true) } ->
                Triple("/data/data/com.termux/files/usr/bin/php", listOf(normalized), "Ejecutar PHP")
            normalized.endsWith(".rb", true) && technologies.any { it.equals("Ruby", true) } ->
                Triple("/data/data/com.termux/files/usr/bin/ruby", listOf(normalized), "Ejecutar Ruby")
            normalized.endsWith(".pl", true) && technologies.any { it.equals("Perl", true) } ->
                Triple("/data/data/com.termux/files/usr/bin/perl", listOf(normalized), "Ejecutar Perl")
            normalized.endsWith(".lua", true) && technologies.any { it.equals("Lua", true) } ->
                Triple("/data/data/com.termux/files/usr/bin/lua", listOf(normalized), "Ejecutar Lua")
            (normalized.endsWith(".sh", true) || normalized.endsWith(".bash", true)) &&
                technologies.any { it.equals("Shell", true) } ->
                Triple("/data/data/com.termux/files/usr/bin/bash", listOf(normalized), "Ejecutar Shell")
            normalized.endsWith(".rs", true) && technologies.any { it.equals("Rust", true) } &&
                projectFiles.any { it.substringAfterLast('/').equals("Cargo.toml", true) } ->
                Triple("/data/data/com.termux/files/usr/bin/cargo", listOf("run"), "Ejecutar Rust/Cargo")
            else -> throw IllegalArgumentException("No se reconoce una orden de inicio segura para " + normalized + ".")
        }

        return TermuxCommandSpec(
            executablePath = execution.first,
            arguments = execution.second,
            workingDirectory = projectDirectory,
            label = execution.third + " · " + fullName,
            description = "Ejecuta " + normalized + " en Termux. El código del repositorio puede acceder a los permisos disponibles para Termux."
        )
    }

    fun projectDirectory(fullName: String, commitSha: String): String {
        val parts = fullName.split('/')
        require(parts.size == 2 && parts.all { repoPart.matches(it) && it != "." && it != ".." }) {
            "El nombre del repositorio no tiene un formato válido."
        }
        require(shaPattern.matches(commitSha)) { "El commit del repositorio no es válido." }
        return "$HOME_ROOT/" + parts[0] + "_" + parts[1] + "_" + commitSha.take(12)
    }
}

object TermuxBridge {
    const val PACKAGE_NAME = "com.termux"
    const val RUN_COMMAND_PERMISSION = "com.termux.permission.RUN_COMMAND"

    private const val SERVICE_NAME = "com.termux.app.RunCommandService"
    private const val ACTION_RUN_COMMAND = "com.termux.RUN_COMMAND"
    private const val EXTRA_COMMAND_PATH = "com.termux.RUN_COMMAND_PATH"
    private const val EXTRA_ARGUMENTS = "com.termux.RUN_COMMAND_ARGUMENTS"
    private const val EXTRA_WORKDIR = "com.termux.RUN_COMMAND_WORKDIR"
    private const val EXTRA_BACKGROUND = "com.termux.RUN_COMMAND_BACKGROUND"
    private const val EXTRA_SESSION_ACTION = "com.termux.RUN_COMMAND_SESSION_ACTION"
    private const val EXTRA_COMMAND_LABEL = "com.termux.RUN_COMMAND_COMMAND_LABEL"
    private const val EXTRA_COMMAND_DESCRIPTION = "com.termux.RUN_COMMAND_COMMAND_DESCRIPTION"

    fun status(context: Context): TermuxStatus {
        val installed = isInstalled(context)
        val permission = installed &&
            context.checkSelfPermission(RUN_COMMAND_PERMISSION) == PackageManager.PERMISSION_GRANTED
        return TermuxStatus(installed, permission)
    }

    @Suppress("DEPRECATION")
    fun isInstalled(context: Context): Boolean = try {
        if (Build.VERSION.SDK_INT >= 33) {
            context.packageManager.getPackageInfo(
                PACKAGE_NAME,
                PackageManager.PackageInfoFlags.of(0)
            )
        } else {
            context.packageManager.getPackageInfo(PACKAGE_NAME, 0)
        }
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    fun launch(context: Context, command: TermuxCommandSpec) {
        val current = status(context)
        check(current.installed) {
            "Instala Termux desde su fuente oficial antes de activar este motor."
        }
        check(current.runCommandPermissionGranted) {
            "Autoriza «Ejecutar comandos en Termux» en los permisos de GitHub Universal y vuelve a intentarlo."
        }

        val intent = Intent().apply {
            component = ComponentName(PACKAGE_NAME, SERVICE_NAME)
            action = ACTION_RUN_COMMAND
            putExtra(EXTRA_COMMAND_PATH, command.executablePath)
            putExtra(EXTRA_ARGUMENTS, command.arguments.toTypedArray())
            putExtra(EXTRA_WORKDIR, command.workingDirectory)
            putExtra(EXTRA_BACKGROUND, false)
            putExtra(EXTRA_SESSION_ACTION, "0")
            putExtra(EXTRA_COMMAND_LABEL, command.label)
            putExtra(EXTRA_COMMAND_DESCRIPTION, command.description)
        }
        context.startService(intent)
    }
}
}top_dir" "$destination"
            rm -rf "$staging" "$archive"
            echo "Proyecto preparado en: $destination"
            echo "Los scripts no se han ejecutado. Revisa el código antes de continuar."
        """.trimIndent()

        return TermuxCommandSpec(
            executablePath = TERMUX_BASH,
            arguments = listOf("-lc", script),
            workingDirectory = "~/",
            label = "Preparar " + fullName,
            description = "Descarga el commit " + commitSha + " en Termux, extrae sus archivos y no ejecuta scripts."
        )
    }

    fun installRuntime(technology: String): TermuxCommandSpec {
        val packages = when (technology.lowercase()) {
            "python" -> listOf("python")
            "node.js", "javascript", "typescript" -> listOf("nodejs-lts")
            "java", "jvm", "kotlin" -> listOf("openjdk-21")
            "rust" -> listOf("rust")
            "go" -> listOf("golang")
            "c", "c++", "native" -> listOf("clang", "make", "cmake")
            "php" -> listOf("php")
            "ruby" -> listOf("ruby")
            "perl" -> listOf("perl")
            "lua" -> listOf("lua")
            "shell" -> listOf("bash")
            else -> throw IllegalArgumentException("No existe todavía un paquete automático para " + technology + ".")
        }
        return TermuxCommandSpec(
            executablePath = TERMUX_PKG,
            arguments = listOf("install") + packages,
            workingDirectory = "~/",
            label = "Instalar motor " + technology,
            description = "Instala paquetes desde los repositorios configurados en Termux."
        )
    }

    fun runEntrypoint(
        fullName: String,
        commitSha: String,
        entrypoint: String,
        technologies: Set<String>,
        projectFiles: Set<String> = emptySet()
    ): TermuxCommandSpec {
        val projectDirectory = projectDirectory(fullName, commitSha)
        val normalized = entrypoint.replace('\\', '/')
        require(
            normalized.isNotBlank() &&
                !normalized.startsWith("/") &&
                normalized.split('/').none { it == ".." || it == "." || it.isBlank() } &&
                normalized.none { it == '\u0000' }
        ) { "La ruta del archivo de inicio no es válida." }

        val execution = when {
            normalized.endsWith(".py", true) && technologies.any { it.equals("Python", true) } ->
                Triple("/data/data/com.termux/files/usr/bin/python", listOf(normalized), "Ejecutar Python")
            normalized.endsWith(".js", true) &&
                technologies.any { it.equals("Node.js", true) || it.equals("JavaScript", true) } ->
                Triple("/data/data/com.termux/files/usr/bin/node", listOf(normalized), "Ejecutar Node.js")
            normalized.endsWith(".go", true) && technologies.any { it.equals("Go", true) } ->
                Triple("/data/data/com.termux/files/usr/bin/go", listOf("run", normalized), "Ejecutar Go")
            normalized.endsWith(".php", true) && technologies.any { it.equals("PHP", true) } ->
                Triple("/data/data/com.termux/files/usr/bin/php", listOf(normalized), "Ejecutar PHP")
            normalized.endsWith(".rb", true) && technologies.any { it.equals("Ruby", true) } ->
                Triple("/data/data/com.termux/files/usr/bin/ruby", listOf(normalized), "Ejecutar Ruby")
            normalized.endsWith(".pl", true) && technologies.any { it.equals("Perl", true) } ->
                Triple("/data/data/com.termux/files/usr/bin/perl", listOf(normalized), "Ejecutar Perl")
            normalized.endsWith(".lua", true) && technologies.any { it.equals("Lua", true) } ->
                Triple("/data/data/com.termux/files/usr/bin/lua", listOf(normalized), "Ejecutar Lua")
            (normalized.endsWith(".sh", true) || normalized.endsWith(".bash", true)) &&
                technologies.any { it.equals("Shell", true) } ->
                Triple("/data/data/com.termux/files/usr/bin/bash", listOf(normalized), "Ejecutar Shell")
            normalized.endsWith(".rs", true) && technologies.any { it.equals("Rust", true) } &&
                projectFiles.any { it.substringAfterLast('/').equals("Cargo.toml", true) } ->
                Triple("/data/data/com.termux/files/usr/bin/cargo", listOf("run"), "Ejecutar Rust/Cargo")
            else -> throw IllegalArgumentException("No se reconoce una orden de inicio segura para " + normalized + ".")
        }

        return TermuxCommandSpec(
            executablePath = execution.first,
            arguments = execution.second,
            workingDirectory = projectDirectory,
            label = execution.third + " · " + fullName,
            description = "Ejecuta " + normalized + " en Termux. El código del repositorio puede acceder a los permisos disponibles para Termux."
        )
    }

    fun projectDirectory(fullName: String, commitSha: String): String {
        val parts = fullName.split('/')
        require(parts.size == 2 && parts.all { repoPart.matches(it) && it != "." && it != ".." }) {
            "El nombre del repositorio no tiene un formato válido."
        }
        require(shaPattern.matches(commitSha)) { "El commit del repositorio no es válido." }
        return "$HOME_ROOT/" + parts[0] + "_" + parts[1] + "_" + commitSha.take(12)
    }
}

object TermuxBridge {
    const val PACKAGE_NAME = "com.termux"
    const val RUN_COMMAND_PERMISSION = "com.termux.permission.RUN_COMMAND"

    private const val SERVICE_NAME = "com.termux.app.RunCommandService"
    private const val ACTION_RUN_COMMAND = "com.termux.RUN_COMMAND"
    private const val EXTRA_COMMAND_PATH = "com.termux.RUN_COMMAND_PATH"
    private const val EXTRA_ARGUMENTS = "com.termux.RUN_COMMAND_ARGUMENTS"
    private const val EXTRA_WORKDIR = "com.termux.RUN_COMMAND_WORKDIR"
    private const val EXTRA_BACKGROUND = "com.termux.RUN_COMMAND_BACKGROUND"
    private const val EXTRA_SESSION_ACTION = "com.termux.RUN_COMMAND_SESSION_ACTION"
    private const val EXTRA_COMMAND_LABEL = "com.termux.RUN_COMMAND_COMMAND_LABEL"
    private const val EXTRA_COMMAND_DESCRIPTION = "com.termux.RUN_COMMAND_COMMAND_DESCRIPTION"

    fun status(context: Context): TermuxStatus {
        val installed = isInstalled(context)
        val permission = installed &&
            context.checkSelfPermission(RUN_COMMAND_PERMISSION) == PackageManager.PERMISSION_GRANTED
        return TermuxStatus(installed, permission)
    }

    @Suppress("DEPRECATION")
    fun isInstalled(context: Context): Boolean = try {
        if (Build.VERSION.SDK_INT >= 33) {
            context.packageManager.getPackageInfo(
                PACKAGE_NAME,
                PackageManager.PackageInfoFlags.of(0)
            )
        } else {
            context.packageManager.getPackageInfo(PACKAGE_NAME, 0)
        }
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    fun launch(context: Context, command: TermuxCommandSpec) {
        val current = status(context)
        check(current.installed) {
            "Instala Termux desde su fuente oficial antes de activar este motor."
        }
        check(current.runCommandPermissionGranted) {
            "Autoriza «Ejecutar comandos en Termux» en los permisos de GitHub Universal y vuelve a intentarlo."
        }

        val intent = Intent().apply {
            component = ComponentName(PACKAGE_NAME, SERVICE_NAME)
            action = ACTION_RUN_COMMAND
            putExtra(EXTRA_COMMAND_PATH, command.executablePath)
            putExtra(EXTRA_ARGUMENTS, command.arguments.toTypedArray())
            putExtra(EXTRA_WORKDIR, command.workingDirectory)
            putExtra(EXTRA_BACKGROUND, false)
            putExtra(EXTRA_SESSION_ACTION, "0")
            putExtra(EXTRA_COMMAND_LABEL, command.label)
            putExtra(EXTRA_COMMAND_DESCRIPTION, command.description)
        }
        context.startService(intent)
    }
}
