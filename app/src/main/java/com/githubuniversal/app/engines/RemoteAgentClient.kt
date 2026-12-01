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
import java.net.URI
import java.net.URL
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
        allowNetwork: Boolean = false,
        timeoutSeconds: Int = 300,
        memoryMiB: Int = 1024,
        cpus: Double = 1.0
    ): RemoteAgentJob = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("repo", repo)
            .put("sha", commitSha)
            .put("runtime", runtime)
            .put("entrypoint", entrypoint)
            .put("args", JSONArray())
            .put("allowNetwork", allowNetwork)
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
            .joinToString("") { byte -> "%02x".format(byte) }
}
