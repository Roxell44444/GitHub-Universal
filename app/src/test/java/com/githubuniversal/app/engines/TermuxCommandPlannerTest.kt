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

    @Test fun supportsShellAndPhpEntrypoints() {
        val shell = TermuxCommandPlanner.runEntrypoint("owner/tool", sha, "run.sh", setOf("Shell"))
        val php = TermuxCommandPlanner.runEntrypoint("owner/tool", sha, "index.php", setOf("PHP"))
        assertEquals("/data/data/com.termux/files/usr/bin/bash", shell.executablePath)
        assertEquals("/data/data/com.termux/files/usr/bin/php", php.executablePath)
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
