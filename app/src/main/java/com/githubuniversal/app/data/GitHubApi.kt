package com.githubuniversal.app.data

import com.githubuniversal.app.analysis.CompatibilityReportFactory
import com.githubuniversal.app.compatibility.ToolCompatibilityClassifier
import com.githubuniversal.app.compatibility.ToolEvidence
import com.githubuniversal.app.compatibility.ToolProjectAnalyzer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

object GitHubApi {
    private const val MAX_TREE_ENTRIES = 6000
    private const val MAX_FILE_BYTES = 96 * 1024
    private val interestingFiles = setOf(
        "readme.md", "readme.rst", "readme.txt",
        "requirements.txt", "pyproject.toml", "setup.py", "pipfile",
        "package.json", "pom.xml", "build.gradle", "build.gradle.kts",
        "cargo.toml", "go.mod", "dockerfile", "makefile"
    )

    suspend fun searchRepositories(query: String): List<GitHubRepository> = withContext(Dispatchers.IO) {
        val clean = query.trim()
        require(clean.isNotEmpty()) { "Escribe qué herramienta o proyecto quieres buscar." }
        val url = "https://api.github.com/search/repositories?q=" + encode(clean) + "&sort=stars&order=desc&per_page=25"
        val root = JSONObject(requestText(url, 15_000))
        val items = root.optJSONArray("items") ?: return@withContext emptyList()
        buildList {
            for (index in 0 until items.length()) {
                val item = items.optJSONObject(index) ?: continue
                val fullName = item.optString("full_name")
                if (fullName.isBlank()) continue
                add(
                    GitHubRepository(
                        id = item.optLong("id"),
                        fullName = fullName,
                        description = item.optString("description").takeUnless { it == "null" }.orEmpty(),
                        language = item.optString("language").takeUnless { it == "null" || it.isBlank() },
                        stars = item.optInt("stargazers_count"),
                        defaultBranch = item.optString("default_branch").ifBlank { "main" },
                        htmlUrl = item.optString("html_url")
                    )
                )
            }
        }
    }

    suspend fun inspectRepository(
        repository: GitHubRepository,
        deviceAbis: Set<String>
    ): RepositoryInspection = withContext(Dispatchers.IO) {
        // Pin analysis to one immutable commit so files cannot silently change mid-inspection.
        val commitUrl = "https://api.github.com/repos/" + repository.fullName +
            "/commits/" + encode(repository.defaultBranch)
        val commitInfo = JSONObject(requestText(commitUrl, 15_000))
        val commitSha = commitInfo.optString("sha")
            .takeIf { it.matches(Regex("^[a-fA-F0-9]{40}$")) }
            ?: throw IOException("GitHub no devolvió un identificador de commit válido.")
        val treeSha = commitInfo.optJSONObject("commit")
            ?.optJSONObject("tree")
            ?.optString("sha")
            ?.takeIf { it.matches(Regex("^[a-fA-F0-9]{40}$")) }
            ?: throw IOException("No se pudo resolver el árbol del commit.")
        val treeUrl = "https://api.github.com/repos/" + repository.fullName +
            "/git/trees/" + treeSha + "?recursive=1"
        val treeRoot = JSONObject(requestText(treeUrl, 20_000))
        val analysisTruncated = treeRoot.optBoolean("truncated")
        val tree = treeRoot.optJSONArray("tree")
            ?: throw IOException("GitHub no devolvió el árbol de archivos del repositorio.")
        val paths = linkedSetOf<String>()
        val candidates = mutableListOf<String>()
        for (index in 0 until minOf(tree.length(), MAX_TREE_ENTRIES)) {
            val item = tree.optJSONObject(index) ?: continue
            if (item.optString("type") != "blob") continue
            val path = item.optString("path")
            if (path.isBlank()) continue
            paths += path
            if (path.substringAfterLast('/').lowercase() in interestingFiles) candidates += path
        }

        val fileContents = linkedMapOf<String, String>()
        for (path in candidates.distinct().take(10)) {
            val rawUrl = "https://raw.githubusercontent.com/" + repository.fullName + "/" +
                commitSha + "/" + path.split('/').joinToString("/") { encode(it) }
            try {
                fileContents[path] = requestText(rawUrl, 12_000, MAX_FILE_BYTES)
            } catch (_: Exception) {
                // Missing or oversized manifests do not cancel the entire preflight.
            }
        }

        val readme = fileContents.entries.firstOrNull {
            it.key.substringAfterLast('/').lowercase().startsWith("readme.")
        }?.value.orEmpty()
        val project = ToolProjectAnalyzer.analyze(paths, fileContents)
        val assessment = ToolCompatibilityClassifier.assess(
            ToolEvidence(
                paths = paths,
                readme = readme,
                declaredLanguage = repository.language,
                deviceAbis = deviceAbis,
                hasPythonRuntime = false,
                hasNodeRuntime = false,
                hasJavaRuntime = false,
                hasRustRuntime = false,
                hasGoRuntime = false,
                hasWasmRuntime = false,
                hasLinuxUserland = false,
                hasRemoteBackend = false
            )
        )
        val report = CompatibilityReportFactory.create(
            repository.fullName, assessment, project, analysisTruncated
        )
        RepositoryInspection(commitSha, analysisTruncated, paths, project, assessment, report)
    }

    private fun encode(value: String): String =
        URLEncoder.encode(value, StandardCharsets.UTF_8.name()).replace("+", "%20")

    private fun requestText(url: String, timeoutMs: Int, maxBytes: Int = 512 * 1024): String {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            setRequestProperty("User-Agent", "GitHubUniversal-Android/0.6")
            instanceFollowRedirects = true
        }
        try {
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val output = ByteArrayOutputStream()
            stream?.use { input ->
                val buffer = ByteArray(8192)
                var total = 0
                while (total < maxBytes) {
                    val count = input.read(buffer, 0, minOf(buffer.size, maxBytes - total))
                    if (count <= 0) break
                    output.write(buffer, 0, count)
                    total += count
                }
            }
            val text = output.toString(StandardCharsets.UTF_8.name())
            if (status !in 200..299) {
                val detail = runCatching { JSONObject(text).optString("message") }.getOrNull().orEmpty()
                val message = when (status) {
                    403, 429 -> "GitHub ha limitado temporalmente las búsquedas. Espera un poco y vuelve a intentarlo."
                    404 -> "No se encontró el repositorio o su rama principal."
                    else -> "GitHub respondió con un error HTTP $status."
                }
                throw IOException(if (detail.isBlank()) message else "$message $detail")
            }
            return text
        } finally {
            connection.disconnect()
        }
    }
}
