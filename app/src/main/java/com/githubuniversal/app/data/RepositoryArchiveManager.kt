package com.githubuniversal.app.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream

data class PreparedProject(
    val directory: File,
    val extractedFiles: Int,
    val extractedBytes: Long
)

object SafeZipExtractor {
    data class Result(val files: Int, val bytes: Long)

    fun extract(
        archive: File,
        destination: File,
        maxEntries: Int = 10_000,
        maxTotalBytes: Long = 300L * 1024L * 1024L,
        maxEntryBytes: Long = 128L * 1024L * 1024L
    ): Result {
        if (!archive.isFile) throw IOException("No se encontró el archivo ZIP descargado.")
        if (!destination.exists() && !destination.mkdirs()) {
            throw IOException("No se pudo crear la carpeta privada del proyecto.")
        }

        val root = destination.canonicalFile
        val rootPrefix = root.path + File.separator
        var entries = 0
        var files = 0
        var totalBytes = 0L
        val buffer = ByteArray(16 * 1024)

        ZipInputStream(BufferedInputStream(FileInputStream(archive))).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                entries += 1
                if (entries > maxEntries) throw IOException("El ZIP contiene demasiados archivos.")
                val name = entry.name.replace('\\', '/')
                if (name.isBlank() || name.startsWith("/") ||
                    name.split('/').any { it == ".." } ||
                    name.substringBefore('/').contains(':')
                ) {
                    throw IOException("El ZIP contiene una ruta de archivo no permitida.")
                }

                val output = File(root, name).canonicalFile
                if (output.path != root.path && !output.path.startsWith(rootPrefix)) {
                    throw IOException("El ZIP intenta escribir fuera de la carpeta del proyecto.")
                }
                if (output.path == root.path) {
                    if (entry.isDirectory) {
                        zip.closeEntry()
                        continue
                    }
                    throw IOException("El ZIP contiene una ruta de archivo vacía.")
                }

                if (entry.isDirectory) {
                    if (!output.exists() && !output.mkdirs()) {
                        throw IOException("No se pudo crear una carpeta del proyecto.")
                    }
                } else {
                    val parent = output.parentFile
                        ?: throw IOException("No se pudo resolver la carpeta de un archivo.")
                    if (!parent.exists() && !parent.mkdirs()) {
                        throw IOException("No se pudo crear una carpeta del proyecto.")
                    }
                    var fileBytes = 0L
                    BufferedOutputStream(FileOutputStream(output)).use { sink ->
                        while (true) {
                            val count = zip.read(buffer)
                            if (count < 0) break
                            fileBytes += count
                            totalBytes += count
                            if (fileBytes > maxEntryBytes || totalBytes > maxTotalBytes) {
                                throw IOException("El ZIP supera el límite de tamaño permitido.")
                            }
                            sink.write(buffer, 0, count)
                        }
                    }
                    files += 1
                }
                zip.closeEntry()
            }
        }
        return Result(files, totalBytes)
    }
}

object RepositoryArchiveManager {
    private const val MAX_DOWNLOAD_BYTES = 120L * 1024L * 1024L

    suspend fun prepare(
        context: Context,
        repository: GitHubRepository,
        commitSha: String
    ): PreparedProject = withContext(Dispatchers.IO) {
        require(commitSha.matches(Regex("^[a-fA-F0-9]{40}$"))) {
            "El identificador de commit no es válido. Analiza el proyecto de nuevo."
        }

        val projectsRoot = File(context.filesDir, "prepared_projects")
        val repositoryFolder = repository.fullName
            .replace('/', '_')
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
        val targetParent = File(projectsRoot, repositoryFolder)
        if (!targetParent.exists() && !targetParent.mkdirs()) {
            throw IOException("No se pudo crear el espacio privado para este proyecto.")
        }

        val destination = File(targetParent, commitSha.take(12))
        val staging = File(targetParent, ".staging-" + commitSha.take(12))
        val archive = File(context.cacheDir, "github-universal-" + repositoryFolder + "-" + commitSha.take(12) + ".zip")
        val url = "https://api.github.com/repos/" + repository.fullName + "/zipball/" + commitSha
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 20_000
            readTimeout = 60_000
            instanceFollowRedirects = true
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            setRequestProperty("User-Agent", "GitHubUniversal-Android/0.6")
        }

        try {
            val status = connection.responseCode
            if (status !in 200..299) {
                connection.errorStream?.close()
                val reason = when (status) {
                    403, 429 -> "GitHub ha limitado temporalmente las descargas."
                    404 -> "No se encontró el commit del proyecto."
                    else -> "GitHub respondió con el error HTTP " + status + "."
                }
                throw IOException(reason)
            }
            val expectedLength = connection.contentLengthLong
            if (expectedLength > MAX_DOWNLOAD_BYTES) {
                throw IOException("El ZIP supera el límite de descarga de 120 MB.")
            }

            var received = 0L
            BufferedInputStream(connection.inputStream).use { input ->
                BufferedOutputStream(FileOutputStream(archive)).use { output ->
                    val buffer = ByteArray(32 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        received += count
                        if (received > MAX_DOWNLOAD_BYTES) {
                            throw IOException("La descarga supera el límite de 120 MB.")
                        }
                        output.write(buffer, 0, count)
                    }
                }
            }

            staging.deleteRecursively()
            if (!staging.mkdirs()) throw IOException("No se pudo preparar una carpeta temporal.")
            val result = SafeZipExtractor.extract(archive, staging)
            destination.deleteRecursively()
            if (!staging.renameTo(destination)) {
                throw IOException("No se pudo finalizar la preparación del proyecto.")
            }
            PreparedProject(destination, result.files, result.bytes)
        } catch (exception: Exception) {
            staging.deleteRecursively()
            throw exception
        } finally {
            connection.disconnect()
            archive.delete()
        }
    }
}
