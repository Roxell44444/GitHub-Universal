package com.githubuniversal.app.engines

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TermuxCommandPlannerTest {
    private val sha = "0123456789abcdef0123456789abcdef01234567"

    @Test fun repositoryPreparationIsPinnedToCommitAndDoesNotExecuteRepositoryScripts() {
        val command = TermuxCommandPlanner.prepareRepository("owner/tool", sha)
        assertEquals("/data/data/com.termux/files/usr/bin/bash", command.executablePath)
        assertTrue(command.arguments[1].contains("codeload.github.com/owner/tool/zip/$sha"))
        assertTrue(command.arguments[1].contains("Los scripts no se han ejecutado"))
        assertTrue(command.description.contains(sha))
    }

    @Test fun rejectsInvalidRepositoryAndCommit() {
        assertTrue(runCatching { TermuxCommandPlanner.prepareRepository("../escape/tool", sha) }.isFailure)
        assertTrue(runCatching { TermuxCommandPlanner.prepareRepository("owner/tool", "main") }.isFailure)
    }

    @Test fun automaticRunnerDownloadsPinnedCommitAndChoosesProjectRuntimeInternally() {
        val command = TermuxCommandPlanner.runRepositoryAutomatically(
            "owner/tool",
            sha,
            listOf("--config", "my config.json")
        )
        val script = command.arguments[1]
        assertEquals("/data/data/com.termux/files/usr/bin/bash", command.executablePath)
        assertTrue(script.contains("codeload.github.com/owner/tool/zip/$sha"))
        assertTrue(script.contains("npm install"))
        assertTrue(script.contains("python -m venv .venv"))
        assertTrue(script.contains("go mod download"))
        assertTrue(script.contains("cargo run --"))
        assertTrue(script.contains("cmake --build"))
        assertTrue(script.contains("case \"\$entry\" in"))
        assertTrue(script.contains("cd \"\$destination\""))
        assertTrue(script.contains("npm start -- \"\$@\""))
        assertTrue(script.contains("if [ -n \"\$executable\" ]"))
        assertTrue(command.arguments.takeLast(3) == listOf("ghu", "--config", "my config.json"))
        assertTrue(command.description.contains("no es un entorno aislado"))
    }

    @Test fun automaticRunnerRejectsInvalidRepositoryShaAndExcessiveArguments() {
        assertTrue(runCatching {
            TermuxCommandPlanner.runRepositoryAutomatically("../escape/tool", sha)
        }.isFailure)
        assertTrue(runCatching {
            TermuxCommandPlanner.runRepositoryAutomatically("owner/tool", "main")
        }.isFailure)
        assertTrue(runCatching {
            TermuxCommandPlanner.runRepositoryAutomatically(
                "owner/tool", sha, (1..21).map { "arg$it" }
            )
        }.isFailure)
    }

    @Test fun runtimePackagesAreSelectedFromKnownAllowlist() {
        assertEquals(
            listOf("install", "python"),
            TermuxCommandPlanner.installRuntime("Python").arguments
        )
        assertEquals(
            listOf("install", "nodejs-lts"),
            TermuxCommandPlanner.installRuntime("Node.js").arguments
        )
        assertTrue(runCatching { TermuxCommandPlanner.installRuntime("unknown") }.isFailure)
    }

    @Test fun entrypointUsesDirectArgumentNotShellInterpolation() {
        val command = TermuxCommandPlanner.runEntrypoint(
            "owner/tool", sha, "src/main.py", setOf("Python")
        )
        assertEquals(
            listOf("src/main.py"),
            command.arguments
        )
        assertEquals(
            TermuxCommandPlanner.projectDirectory("owner/tool", sha),
            command.workingDirectory
        )
        assertTrue(runCatching {
            TermuxCommandPlanner.runEntrypoint("owner/tool", sha, "../escape.py", setOf("Python"))
        }.isFailure)
    }

    @Test fun onlyKnownEntrypointRuntimePairsAreAutomated() {
        assertTrue(runCatching {
            TermuxCommandPlanner.runEntrypoint("owner/tool", sha, "main.ts", setOf("Node.js"))
        }.isFailure)
    }

    @Test fun supportsNodeEsmAndCommonJsEntrypoints() {
        val esm = TermuxCommandPlanner.runEntrypoint(
            "owner/tool", sha, "src/main.mjs", setOf("Node.js")
        )
        val commonJs = TermuxCommandPlanner.runEntrypoint(
            "owner/tool", sha, "src/main.cjs", setOf("Node.js")
        )
        assertEquals("/data/data/com.termux/files/usr/bin/node", esm.executablePath)
        assertEquals("/data/data/com.termux/files/usr/bin/node", commonJs.executablePath)
    }

    @Test fun supportsShellAndPhpEntrypoints() {
        val shell = TermuxCommandPlanner.runEntrypoint("owner/tool", sha, "run.sh", setOf("Shell"))
        val php = TermuxCommandPlanner.runEntrypoint("owner/tool", sha, "index.php", setOf("PHP"))
        assertEquals("/data/data/com.termux/files/usr/bin/bash", shell.executablePath)
        assertEquals("/data/data/com.termux/files/usr/bin/php", php.executablePath)
    }

    @Test fun compilesCAndCppUsingQuotedRelativePaths() {
        val cpp = TermuxCommandPlanner.runEntrypoint(
            "owner/tool", sha, "src/main file.cpp", setOf("C/C++")
        )
        assertEquals("/data/data/com.termux/files/usr/bin/bash", cpp.executablePath)
        assertTrue(cpp.arguments[1].contains("'src/main file.cpp'"))
        assertTrue(cpp.arguments[1].contains("clang++"))
    }

    @Test fun javaSourceFileUsesSingleFileLauncher() {
        val java = TermuxCommandPlanner.runEntrypoint(
            "owner/tool", sha, "src/Main.java", setOf("JVM")
        )
        assertEquals("/data/data/com.termux/files/usr/bin/java", java.executablePath)
        assertEquals(listOf("src/Main.java"), java.arguments)
    }

    @Test fun rustRequiresCargoManifestBeforeRunning() {
        assertTrue(runCatching {
            TermuxCommandPlanner.runEntrypoint("owner/tool", sha, "src/main.rs", setOf("Rust"))
        }.isFailure)
        val cargo = TermuxCommandPlanner.runEntrypoint(
            "owner/tool", sha, "src/main.rs", setOf("Rust"), setOf("Cargo.toml", "src/main.rs")
        )
        assertEquals("/data/data/com.termux/files/usr/bin/cargo", cargo.executablePath)
        assertEquals(listOf("run"), cargo.arguments)
    }
}
