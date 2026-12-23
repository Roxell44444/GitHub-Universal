package com.githubuniversal.app.engines

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSession
import javax.net.ssl.X509TrustManager
import java.security.cert.X509Certificate

data class RemoteAgentConfig(
    val endpoint: String,
    val certificateFingerprint: String,
    val token: String
)

data class RemoteAgentHealth(
    val ok: Boolean,
    val name: String,
    val version: String
)

data class RemoteDshStatus(
    val available: Boolean,
    val enabled: Boolean,
    val state: String,
    val message: String,
    val taskExecutionAvailable: Boolean,
    val publishingAvailable: Boolean
)

data class RemoteDshApproval(
    val id: String,
    val toolName: String,
    val reason: String,
    val createdAt: String
)

data class RemoteDshTask(
    val id: String,
    val repo: String,
    val sha: String,
    val status: String,
    val finalResponse: String,
    val finishReason: String?,
    val error: String?,
    val eventCount: Int,
    val lastEvent: String?,
    val supportsInteractiveApprovals: Boolean,
    val pendingApprovals: List<RemoteDshApproval>
)

data class RemoteDshNewFile(
    val path: String,
    val size: Long,
    val content: String?,
    val binary: Boolean,
    val truncated: Boolean
)

data class RemoteDshDiff(
    val diff: String,
    val status: String,
    val newFiles: List<RemoteDshNewFile>,
    val error: String?
)

data class RemoteAgentJob(
    val id: String,
    val status: String,
    val runtime: String,
    val entrypoint: String,
    val stdout: String,
    val stderr: String,
    val exitCode: Int?,
    val error: String?,
    val timedOut: Boolean,
    val allowNetwork: Boolean
)

data class RemoteAgentArtifact(
    val path: String,
    val size: Long,
    val sha256: String
)

data class RemoteAgentArtifactList(
    val artifacts: List<RemoteAgentArtifact>,
    val truncated: Boolean,
    val totalBytes: Long,
    val error: String?
)

object RemoteAgentConfigValidator {
    fun normalizeEndpoint(raw: String): String {
        val uri = runCatching { URI(raw.trim()) }
            .getOrElse { throw IllegalArgumentException("La dirección del PC no es válida.") }
        require(uri.scheme.equals("https", ignoreCase = true)) {
            "El agente debe usar HTTPS; no se permiten conexiones HTTP sin cifrar."
        }
        require(!uri.host.isNullOrBlank() && uri.userInfo == null && uri.query == null && uri.fragment == null) {
            "Introduce solo el host y puerto del agente, sin usuario, contraseña, ruta ni parámetros."
        }
        require(uri.path.isNullOrBlank() || uri.path == "/") {
            "La dirección del agente no debe contener una ruta adicional."
        }
        require(uri.port == -1 || uri.port in 1..65535) { "El puerto no es válido." }
        return "https://" + uri.rawAuthority
    }

    fun normalizeFingerprint(raw: String): String {
        val fingerprint = raw.replace(":", "").replace(" ", "").trim().lowercase()
        require(fingerprint.matches(Regex("^[a-f0-9]{64}$"))) {
            "La huella del certificado debe contener 64 caracteres hexadecimales SHA-256."
        }
        return fingerprint
    }

    fun validateToken(raw: String): String {
        val token = raw.trim()
        require(token.length >= 40 && token.length <= 256 && token.none { it.isWhitespace() }) {
            "El token del agente no tiene un formato válido."
        }
        return token
    }

    fun create(endpoint: String, fingerprint: String, token: String): RemoteAgentConfig =
        RemoteAgentConfig(
            normalizeEndpoint(endpoint),
            normalizeFingerprint(fingerprint),
            validateToken(token)
        )
}

object RemoteAgentStore {
    private const val PREFS = "github_universal_remote_agent"
    private const val KEY_ENDPOINT = "endpoint"
    private const val KEY_FINGERPRINT = "fingerprint"
    private const val KEY_TOKEN_CIPHER = "token_cipher"
    private const val KEY_TOKEN_IV = "token_iv"
    private const val KEY_ALIAS = "github_universal_remote_agent_key"

    fun save(context: Context, config: RemoteAgentConfig) {
        val safe = RemoteAgentConfigValidator.create(
            config.endpoint, config.certificateFingerprint, config.token
        )
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val encrypted = cipher.doFinal(safe.token.toByteArray(Charsets.UTF_8))
        preferences(context).edit()
            .putString(KEY_ENDPOINT, safe.endpoint)
            .putString(KEY_FINGERPRINT, safe.certificateFingerprint)
            .putString(KEY_TOKEN_CIPHER, Base64.encodeToString(encrypted, Base64.NO_WRAP))
            .putString(KEY_TOKEN_IV, Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .apply()
    }

    fun load(context: Context): RemoteAgentConfig? {
        val prefs = preferences(context)
        val endpoint = prefs.getString(KEY_ENDPOINT, null) ?: return null
        val fingerprint = prefs.getString(KEY_FINGERPRINT, null) ?: return null
        val cipherText = prefs.getString(KEY_TOKEN_CIPHER, null) ?: return null
        val ivText = prefs.getString(KEY_TOKEN_IV, null) ?: return null
        return runCatching {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                Cipher.DECRYPT_MODE,
                getOrCreateKey(),
                javax.crypto.spec.GCMParameterSpec(
                    128,
                    Base64.decode(ivText, Base64.NO_WRAP)
                )
            )
            val token = cipher.doFinal(Base64.decode(cipherText, Base64.NO_WRAP))
                .toString(Charsets.UTF_8)
            RemoteAgentConfigValidator.create(endpoint, fingerprint, token)
        }.getOrNull()
    }

    fun clear(context: Context) {
        preferences(context).edit().clear().apply()
        runCatching {
            val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            store.deleteEntry(KEY_ALIAS)
        }
    }

    private fun preferences(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            "AndroidKeyStore"
        )
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }
}

object RemoteAgentClient {
    private const val MAX_RESPONSE_BYTES = 512 * 1024

    suspend fun health(config: RemoteAgentConfig): RemoteAgentHealth =
        withContext(Dispatchers.IO) {
            val json = request(config, "GET", "/v1/health")
            RemoteAgentHealth(
                ok = json.optBoolean("ok"),
                name = json.optString("name"),
                version = json.optString("version")
            )
        }

    suspend fun engines(config: RemoteAgentConfig): List<String> =
        withContext(Dispatchers.IO) {
            val json = request(config, "GET", "/v1/engines", authenticated = true)
            val array = json.optJSONArray("engines") ?: JSONArray()
            buildList {
                for (index in 0 until array.length()) {
                    val engine = array.optJSONObject(index) ?: continue
                    add(engine.optString("name") + " (" + engine.optString("id") + ")")
                }
            }
        }

    suspend fun submitJob(
        config: RemoteAgentConfig,
        repo: String,
        commitSha: String,
        runtime: String,
        entrypoint: String,
        args: List<String> = emptyList(),
        allowNetwork: Boolean = false,
        installDependencies: Boolean = false,
        timeoutSeconds: Int = 300,
        memoryMiB: Int = 1024,
        cpus: Double = 1.0
    ): RemoteAgentJob = withContext(Dispatchers.IO) {
        require(args.size <= 20 && args.all { it.length <= 1024 && !it.contains('\u0000') }) {
            "Los parámetros superan los límites permitidos."
        }
        val body = JSONObject()
            .put("repo", repo)
            .put("sha", commitSha)
            .put("runtime", runtime)
            .put("entrypoint", entrypoint)
            .put("args", JSONArray().apply { args.forEach { put(it) } })
            .put("allowNetwork", allowNetwork)
            .put("installDependencies", installDependencies)
            .put("timeoutSeconds", timeoutSeconds)
            .put("memoryMiB", memoryMiB)
            .put("cpus", cpus)
        parseJob(request(config, "POST", "/v1/jobs", body, authenticated = true))
    }

    suspend fun getJob(config: RemoteAgentConfig, jobId: String): RemoteAgentJob =
        withContext(Dispatchers.IO) {
            require(jobId.matches(Regex("^[a-f0-9-]{36}$"))) { "Identificador del trabajo no válido." }
            parseJob(request(config, "GET", "/v1/jobs/" + jobId, authenticated = true))
        }

    suspend fun cancelJob(config: RemoteAgentConfig, jobId: String): RemoteAgentJob =
        withContext(Dispatchers.IO) {
            require(jobId.matches(Regex("^[a-f0-9-]{36}$"))) { "Identificador del trabajo no válido." }
            parseJob(request(config, "DELETE", "/v1/jobs/" + jobId, authenticated = true))
        }

    suspend fun listArtifacts(config: RemoteAgentConfig, jobId: String): RemoteAgentArtifactList =
        withContext(Dispatchers.IO) {
            require(jobId.matches(Regex("^[a-f0-9-]{36}$"))) { "Identificador del trabajo no válido." }
            val json = request(config, "GET", "/v1/jobs/" + jobId + "/files", authenticated = true)
            val array = json.optJSONArray("artifacts") ?: JSONArray()
            val artifacts = buildList {
                for (index in 0 until array.length()) {
                    val item = array.optJSONObject(index) ?: continue
                    val relative = validateArtifactPath(item.optString("path"))
                    val size = item.optLong("size", -1L)
                    val sha = item.optString("sha256").lowercase()
                    if (size < 0L || !sha.matches(Regex("^[a-f0-9]{64}$"))) continue
                    add(RemoteAgentArtifact(relative, size, sha))
                }
            }
            RemoteAgentArtifactList(
                artifacts = artifacts,
                truncated = json.optBoolean("truncated"),
                totalBytes = json.optLong("totalBytes"),
                error = json.optString("error").takeUnless { it == "null" || it.isBlank() }
            )
        }

    suspend fun downloadArtifact(
        config: RemoteAgentConfig,
        jobId: String,
        artifact: RemoteAgentArtifact,
        destination: OutputStream
    ): Long = withContext(Dispatchers.IO) {
        require(jobId.matches(Regex("^[a-f0-9-]{36}$"))) { "Identificador del trabajo no válido." }
        val safePath = validateArtifactPath(artifact.path)
        require(artifact.size in 0..(100L * 1024L * 1024L)) { "El archivo supera el límite de 100 MiB." }
        require(artifact.sha256.matches(Regex("^[a-fA-F0-9]{64}$"))) { "La huella del archivo no es válida." }

        val query = URLEncoder.encode(safePath, StandardCharsets.UTF_8.name()).replace("+", "%20")
        val safe = RemoteAgentConfigValidator.create(
            config.endpoint, config.certificateFingerprint, config.token
        )
        val connection = (URL(
            safe.endpoint.trimEnd('/') + "/v1/jobs/" + jobId + "/file?path=" + query
        ).openConnection() as HttpsURLConnection)
        val pinned = createPinnedTls(safe.certificateFingerprint)
        connection.sslSocketFactory = pinned.first
        connection.hostnameVerifier = pinned.second
        connection.requestMethod = "GET"
        connection.connectTimeout = 12_000
        connection.readTimeout = 60_000
        connection.instanceFollowRedirects = false
        connection.setRequestProperty("Authorization", "Bearer " + safe.token)
        connection.setRequestProperty("Accept", "application/octet-stream")
        connection.setRequestProperty("Cache-Control", "no-store")

        try {
            val status = connection.responseCode
            if (status !in 200..299) {
                val raw = connection.errorStream?.bufferedReader()?.use { it.readText().take(16_384) }.orEmpty()
                val message = runCatching { JSONObject(raw).optString("error") }.getOrNull().orEmpty()
                throw IOException(message.ifBlank { "El agente respondió con HTTP " + status + "." })
            }

            val declaredLength = connection.contentLengthLong
            if (declaredLength > 100L * 1024L * 1024L || (declaredLength >= 0L && declaredLength != artifact.size)) {
                throw IOException("El tamaño del archivo no coincide con el manifiesto.")
            }
            val responseHash = connection.getHeaderField("X-Artifact-Sha256")
            if (responseHash != null && !responseHash.equals(artifact.sha256, ignoreCase = true)) {
                throw IOException("La huella SHA-256 del servidor no coincide con el manifiesto.")
            }

            val digest = MessageDigest.getInstance("SHA-256")
            var total = 0L
            connection.inputStream.use { input ->
                val buffer = ByteArray(32 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    if (total > 100L * 1024L * 1024L || total > artifact.size) {
                        throw IOException("La descarga superó el tamaño anunciado.")
                    }
                    digest.update(buffer, 0, count)
                    destination.write(buffer, 0, count)
                }
            }
            destination.flush()
            val actualHash = digest.digest().joinToString("") { byte ->
                "%02x".format(byte.toInt() and 0xff)
            }
            if (total != artifact.size || !actualHash.equals(artifact.sha256, ignoreCase = true)) {
                throw IOException("La integridad del archivo descargado no se pudo verificar.")
            }
            total
        } finally {
            connection.disconnect()
        }
    }

    suspend fun dshStatus(config: RemoteAgentConfig): RemoteDshStatus =
        withContext(Dispatchers.IO) {
            val json = request(config, "GET", "/v1/dsh/status", authenticated = true)
            val task = json.optJSONObject("taskExecution")
            RemoteDshStatus(
                available = json.optBoolean("available"),
                enabled = json.optBoolean("enabled"),
                state = json.optString("state", "unknown"),
                message = task?.optString("message")?.takeUnless { it.isBlank() || it == "null" }
                    ?: json.optString("message", "Estado de DeepSeek no disponible."),
                taskExecutionAvailable = task?.optBoolean("available") == true,
                publishingAvailable = task?.optBoolean("publishingAvailable") == true
            )
        }

    suspend fun submitDshTask(
        config: RemoteAgentConfig,
        repo: String,
        commitSha: String,
        prompt: String
    ): RemoteDshTask = withContext(Dispatchers.IO) {
        require(commitSha.matches(Regex("^[a-fA-F0-9]{40}$"))) {
            "El commit de DeepSeek debe ser un SHA completo."
        }
        require(prompt.isNotBlank() && prompt.length <= 20_000) {
            "La instrucción debe contener entre 1 y 20000 caracteres."
        }
        val body = JSONObject()
            .put("repo", repo)
            .put("sha", commitSha)
            .put("prompt", prompt.trim())
        parseDshTask(request(config, "POST", "/v1/dsh/tasks", body, authenticated = true))
    }

    suspend fun getDshTask(config: RemoteAgentConfig, taskId: String): RemoteDshTask =
        withContext(Dispatchers.IO) {
            require(taskId.matches(Regex("^[a-f0-9-]{36}$"))) { "Identificador de tarea no válido." }
            parseDshTask(request(config, "GET", "/v1/dsh/tasks/" + taskId, authenticated = true))
        }

    suspend fun decideDshApproval(
        config: RemoteAgentConfig,
        taskId: String,
        approvalId: String,
        approved: Boolean
    ): JSONObject = withContext(Dispatchers.IO) {
        require(taskId.matches(Regex("^[a-f0-9-]{36}$")) &&
            approvalId.matches(Regex("^[a-f0-9-]{36}$"))) {
            "Identificador de aprobación no válido."
        }
        val body = JSONObject().put("approved", approved)
        request(
            config, "POST",
            "/v1/dsh/tasks/" + taskId + "/approvals/" + approvalId,
            body, authenticated = true
        )
    }

    suspend fun cancelDshTask(config: RemoteAgentConfig, taskId: String): RemoteDshTask =
        withContext(Dispatchers.IO) {
            require(taskId.matches(Regex("^[a-f0-9-]{36}$"))) { "Identificador de tarea no válido." }
            parseDshTask(request(config, "DELETE", "/v1/dsh/tasks/" + taskId, authenticated = true))
        }

    suspend fun publishDshTask(config: RemoteAgentConfig, taskId: String): JSONObject =\n        withContext(Dispatchers.IO) {\n            require(taskId.matches(Regex("^[a-f0-9-]{36}$"))) { "Identificador de tarea no válido." }\n            val body = JSONObject().put("confirm", true)\n            request(config, "POST", "/v1/dsh/tasks/" + taskId + "/publish", body, authenticated = true)\n        }\n\n    suspend fun getDshDiff(config: RemoteAgentConfig, taskId: String): RemoteDshDiff =
        withContext(Dispatchers.IO) {
            require(taskId.matches(Regex("^[a-f0-9-]{36}$"))) { "Identificador de tarea no válido." }
            val json = request(config, "GET", "/v1/dsh/tasks/" + taskId + "/diff", authenticated = true)
            val files = json.optJSONArray("newFiles") ?: JSONArray()
            val newFiles = buildList {
                for (index in 0 until files.length()) {
                    val item = files.optJSONObject(index) ?: continue
                    val relative = item.optString("path")
                    if (relative.isBlank() || relative.startsWith("/") ||
                        relative.replace('\\', '/').split('/').any { it.isBlank() || it == "." || it == ".." }) continue
                    add(
                        RemoteDshNewFile(
                            path = relative,
                            size = item.optLong("size"),
                            content = if (item.isNull("content")) null else item.optString("content"),
                            binary = item.optBoolean("binary"),
                            truncated = item.optBoolean("truncated")
                        )
                    )
                }
            }
            RemoteDshDiff(
                diff = json.optString("diff"),
                status = json.optString("status"),
                newFiles = newFiles,
                error = json.optString("error").takeUnless { it == "null" || it.isBlank() }
            )
        }

    private fun parseDshTask(json: JSONObject): RemoteDshTask {
        val approvals = json.optJSONArray("pendingApprovals") ?: JSONArray()
        val pending = buildList {
            for (index in 0 until approvals.length()) {
                val item = approvals.optJSONObject(index) ?: continue
                val id = item.optString("id")
                if (!id.matches(Regex("^[a-f0-9-]{36}$"))) continue
                add(
                    RemoteDshApproval(
                        id = id,
                        toolName = item.optString("toolName", "Operación"),
                        reason = item.optString("reason"),
                        createdAt = item.optString("createdAt")
                    )
                )
            }
        }
        return RemoteDshTask(
            id = json.optString("id"),
            repo = json.optString("repo"),
            sha = json.optString("sha"),
            status = json.optString("status"),
            finalResponse = json.optString("finalResponse"),
            finishReason = json.optString("finishReason").takeUnless { it == "null" || it.isBlank() },
            error = json.optString("error").takeUnless { it == "null" || it.isBlank() },
            eventCount = json.optInt("eventCount"),
            lastEvent = json.optString("lastEvent").takeUnless { it == "null" || it.isBlank() },
            supportsInteractiveApprovals = json.optBoolean("supportsInteractiveApprovals"),
            pendingApprovals = pending
        )
    }

    private fun validateArtifactPath(raw: String): String {
        val normalized = raw.replace('\\', '/')
        require(
            normalized.isNotBlank() &&
                normalized.length <= 240 &&
                !normalized.startsWith("/") &&
                !Regex("^[a-zA-Z]:").containsMatchIn(normalized) &&
                normalized.none { it.code == 0 } &&
                normalized.split('/').none { it.isBlank() || it == "." || it == ".." }
        ) { "La ruta del archivo generado no es válida." }
        return normalized
    }

    private fun parseJob(json: JSONObject): RemoteAgentJob = RemoteAgentJob(
        id = json.optString("id"),
        status = json.optString("status"),
        runtime = json.optString("runtime"),
        entrypoint = json.optString("entrypoint"),
        stdout = json.optString("stdout"),
        stderr = json.optString("stderr"),
        exitCode = if (json.isNull("exitCode")) null else json.optInt("exitCode"),
        error = json.optString("error").takeUnless { it == "null" || it.isBlank() },
        timedOut = json.optBoolean("timedOut"),
        allowNetwork = json.optBoolean("allowNetwork")
    )

    private fun request(
        config: RemoteAgentConfig,
        method: String,
        route: String,
        body: JSONObject? = null,
        authenticated: Boolean = false
    ): JSONObject {
        val safe = RemoteAgentConfigValidator.create(
            config.endpoint, config.certificateFingerprint, config.token
        )
        val connection = (URL(safe.endpoint.trimEnd('/') + route).openConnection() as HttpsURLConnection)
        val pinned = createPinnedTls(safe.certificateFingerprint)
        connection.sslSocketFactory = pinned.first
        connection.hostnameVerifier = pinned.second
        connection.requestMethod = method
        connection.connectTimeout = 12_000
        connection.readTimeout = 30_000
        connection.instanceFollowRedirects = false
        connection.setRequestProperty("Accept", "application/json")
        connection.setRequestProperty("Cache-Control", "no-store")
        if (authenticated) {
            connection.setRequestProperty("Authorization", "Bearer " + safe.token)
        }
        if (body != null) {
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            connection.outputStream.use { output ->
                output.write(body.toString().toByteArray(Charsets.UTF_8))
            }
        }

        try {
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val bytes = ByteArrayOutputStream()
            stream?.use { input ->
                val buffer = ByteArray(8192)
                var total = 0
                while (total < MAX_RESPONSE_BYTES) {
                    val count = input.read(buffer, 0, minOf(buffer.size, MAX_RESPONSE_BYTES - total))
                    if (count < 0) break
                    bytes.write(buffer, 0, count)
                    total += count
                }
            }
            val raw = bytes.toString(Charsets.UTF_8.name())
            val json = runCatching { JSONObject(raw) }.getOrElse {
                throw IOException("El agente del PC devolvió una respuesta que no es JSON.")
            }
            if (status !in 200..299) {
                throw IOException(json.optString("error").ifBlank {
                    "El agente del PC respondió con HTTP " + status + "."
                })
            }
            return json
        } finally {
            connection.disconnect()
        }
    }

    private fun createPinnedTls(
        expectedFingerprint: String
    ): Pair<javax.net.ssl.SSLSocketFactory, HostnameVerifier> {
        val normalized = RemoteAgentConfigValidator.normalizeFingerprint(expectedFingerprint)
        val trustManager = object : X509TrustManager {
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()

            override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) {
                throw java.security.cert.CertificateException("Client certificates are not used.")
            }

            override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
                val certificate = chain.firstOrNull()
                    ?: throw java.security.cert.CertificateException("The PC agent supplied no certificate.")
                if (fingerprint(certificate) != normalized) {
                    throw java.security.cert.CertificateException("PC agent certificate fingerprint mismatch.")
                }
            }
        }
        val context = SSLContext.getInstance("TLS")
        context.init(null, arrayOf(trustManager), SecureRandom())
        val verifier = HostnameVerifier { _, session: SSLSession ->
            runCatching {
                val certificate = session.peerCertificates.firstOrNull() as? X509Certificate
                certificate != null && fingerprint(certificate) == normalized
            }.getOrDefault(false)
        }
        return context.socketFactory to verifier
    }

    private fun fingerprint(certificate: X509Certificate): String =
        MessageDigest.getInstance("SHA-256")
            .digest(certificate.encoded)
            .joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }
}
