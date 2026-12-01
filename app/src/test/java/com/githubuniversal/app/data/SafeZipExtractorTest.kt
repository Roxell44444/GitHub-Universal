package com.githubuniversal.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class SafeZipExtractorTest {
    @Test fun extractsNormalProjectFilesWithinDestination() {
        val root = Files.createTempDirectory("github-universal-zip-test").toFile()
        val zip = File(root, "project.zip")
        val destination = File(root, "extracted")
        writeZip(zip, mapOf("repo/README.md" to "hello", "repo/src/main.py" to "print('ok')"))

        val result = SafeZipExtractor.extract(zip, destination)

        assertEquals(2, result.files)
        assertTrue(File(destination, "repo/README.md").readText() == "hello")
        assertTrue(File(destination, "repo/src/main.py").exists())
        root.deleteRecursively()
    }

    @Test fun rejectsParentTraversalWithoutWritingOutsideDestination() {
        val root = Files.createTempDirectory("github-universal-zip-slip").toFile()
        val zip = File(root, "malicious.zip")
        val destination = File(root, "extracted")
        writeZip(zip, mapOf("../escape.txt" to "not allowed"))

        val failure = runCatching { SafeZipExtractor.extract(zip, destination) }

        assertTrue(failure.isFailure)
        assertFalse(File(root, "escape.txt").exists())
        root.deleteRecursively()
    }

    @Test fun rejectsWindowsDrivePaths() {
        val root = Files.createTempDirectory("github-universal-zip-drive").toFile()
        val zip = File(root, "malicious.zip")
        writeZip(zip, mapOf("C:/Windows/evil.txt" to "not allowed"))

        assertTrue(runCatching { SafeZipExtractor.extract(zip, File(root, "out")) }.isFailure)
        root.deleteRecursively()
    }

    private fun writeZip(file: File, entries: Map<String, String>) {
        ZipOutputStream(FileOutputStream(file)).use { output ->
            entries.forEach { (name, value) ->
                output.putNextEntry(ZipEntry(name))
                output.write(value.toByteArray(Charsets.UTF_8))
                output.closeEntry()
            }
        }
    }
}
