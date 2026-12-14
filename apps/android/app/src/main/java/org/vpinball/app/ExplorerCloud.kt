package org.vpinball.app

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Xml
import java.io.File
import java.io.IOException
import java.security.KeyStore
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.Credentials
import okhttp3.FormBody
import org.json.JSONObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.xmlpull.v1.XmlPullParser

@Serializable
data class ExplorerCloudConfig(
    val server: String,
    val username: String,
    val password: String,
    val folder: String,
    val userId: String = "",
    val legacyDav: Boolean = false,
)

data class ExplorerCloudEntry(val name: String, val url: String, val directory: Boolean, val etag: String, val size: Long)

class ExplorerCloudStore(context: Context) {
    private val prefs = context.getSharedPreferences("explorer_cloud", Context.MODE_PRIVATE)
    private val alias = "vpx-explorer-nextcloud-v1"
    fun isEnabled() = prefs.getBoolean("enabled", false)
    fun disable() { prefs.edit().putBoolean("enabled", false).apply() }
    fun forget() { prefs.edit().clear().apply() }

    fun rememberFolder(root: String, folder: String) {
        prefs.edit().putString("browse_root", root).putString("browse_folder", folder).apply()
    }
    fun lastFolder(root: String): String? =
        if (prefs.getString("browse_root", null) == root) prefs.getString("browse_folder", null) else null

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(alias, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }

    fun save(config: ExplorerCloudConfig) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val bytes = cipher.doFinal(Json.encodeToString(ExplorerCloudConfig.serializer(), config).toByteArray(Charsets.UTF_8))
        prefs.edit().putString("iv", Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .putString("config", Base64.encodeToString(bytes, Base64.NO_WRAP))
            .putBoolean("enabled", true).commit()
    }

    fun load(): ExplorerCloudConfig? = runCatching {
        val iv = Base64.decode(prefs.getString("iv", null) ?: return null, Base64.NO_WRAP)
        val bytes = Base64.decode(prefs.getString("config", null) ?: return null, Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
        Json.decodeFromString(ExplorerCloudConfig.serializer(), cipher.doFinal(bytes).toString(Charsets.UTF_8))
    }.getOrNull()
}

// Server-issued per-app credentials via Nextcloud Login Flow v2.
class ExplorerCloudLogin(server: String) {
    private val base = server.trim().trimEnd('/').toHttpUrl()
    private val http = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .connectTimeout(20, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()
    init { require(base.isHttps && base.username.isEmpty() && base.password.isEmpty() && base.query == null && base.fragment == null) { "Enter your HTTPS Nextcloud server address" } }
    data class Session(val login: String, val endpoint: String, val token: String)
    private fun trusted(value: String): HttpUrl {
        val u = value.toHttpUrl()
        require(u.isHttps && u.host == base.host && u.port == base.port && u.username.isEmpty() && u.password.isEmpty()) {
            "Nextcloud returned a different server address. Check its reverse-proxy URL configuration."
        }
        return u
    }
    private fun post(url: HttpUrl, body: okhttp3.RequestBody) = Request.Builder().url(url)
        .header("User-Agent", "VPX Explorer").header("Accept", "application/json").post(body).build()
    fun start(): Session {
        val endpoint = base.newBuilder().addPathSegments("index.php/login/v2").build()
        return http.newCall(post(endpoint, "".toRequestBody())).execute().use { response ->
            if (!response.isSuccessful) throw IOException(cloudHttpError(response.code, "Browser login"))
            val json = JSONObject(response.body?.string() ?: throw IOException("Empty login response"))
            val poll = json.getJSONObject("poll")
            Session(trusted(json.getString("login")).toString(), trusted(poll.getString("endpoint")).toString(), poll.getString("token"))
        }
    }
    fun poll(session: Session, folder: String): ExplorerCloudConfig? {
        val request = post(trusted(session.endpoint), FormBody.Builder().add("token", session.token).build())
        return http.newCall(request).execute().use { response ->
            if (response.code == 404) return@use null
            if (!response.isSuccessful) throw IOException(cloudHttpError(response.code, "Browser authorization"))
            val json = JSONObject(response.body?.string() ?: throw IOException("Empty authorization response"))
            ExplorerCloudConfig(trusted(json.getString("server")).toString().trimEnd('/'), json.getString("loginName"), json.getString("appPassword"), folder)
        }
    }
}

private fun cloudHttpError(code: Int, operation: String): String = when (code) {
    401 -> "$operation: HTTP 401. Use a Nextcloud app password or Sign in with browser."
    403 -> "$operation: HTTP 403. Access denied by Nextcloud or its reverse proxy."
    404 -> "$operation: HTTP 404. Check the server and folder. Leave Folder empty to browse Files."
    405 -> "$operation: HTTP 405. The server or reverse proxy does not allow this WebDAV method."
    301, 302, 303, 307, 308 -> "$operation: HTTP $code redirect. Check the HTTPS server address and proxy settings."
    429 -> "$operation: HTTP 429. Too many requests; try again later."
    in 500..599 -> "$operation: HTTP $code. Nextcloud or its reverse proxy is unavailable."
    else -> "$operation failed (HTTP $code)."
}

private class CloudRequestException(val code: Int, message: String) : IOException(message)

// Do not display raw response bodies, headers, credentials or server-provided URLs.
private fun cloudResponseError(response: okhttp3.Response, operation: String): CloudRequestException {
    val body = runCatching { response.peekBody(16384L).string() }.getOrDefault("")
    val detail = when {
        body.contains("No 'Authorization: Basic' header found", ignoreCase = true) ->
            " The server reports that the Basic Authorization header is missing. The app sends it; check the reverse proxy and Apache/PHP authorization forwarding."
        body.contains("Username or password was incorrect", ignoreCase = true) ||
            body.contains("Invalid credentials", ignoreCase = true) ->
            " Nextcloud rejected the supplied credential."
        body.contains("Current user principal", ignoreCase = true) ->
            " The authenticated account does not match the requested WebDAV user ID."
        response.code == 401 && response.header("WWW-Authenticate")?.contains("Basic", ignoreCase = true) == true ->
            " The server returned a Basic authentication challenge."
        response.code == 401 && body.contains("<html", ignoreCase = true) ->
            " The reply is an HTML authentication page rather than a WebDAV response; check the proxy access list."
        else -> ""
    }
    return CloudRequestException(response.code, cloudHttpError(response.code, operation) + detail)
}

private fun cloudIdentity(config: ExplorerCloudConfig): String {
    val base = config.server.trim().trimEnd('/').toHttpUrl()
    require(base.isHttps && base.username.isEmpty() && base.password.isEmpty() && base.query == null && base.fragment == null) {
        "Enter a valid HTTPS Nextcloud server URL"
    }
    val url = base.newBuilder().addPathSegments("ocs/v2.php/cloud/user").addQueryParameter("format", "json").build()
    val http = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .connectTimeout(20, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()
    val req = Request.Builder().url(url)
        .header("Authorization", Credentials.basic(config.username, config.password, Charsets.UTF_8))
        .header("OCS-APIRequest", "true").header("Accept", "application/json")
        .header("User-Agent", "VPX Explorer").get().build()
    return http.newCall(req).execute().use { response ->
        if (!response.isSuccessful) throw cloudResponseError(response, "Account authentication")
        val ocs = JSONObject(response.body?.string() ?: throw IOException("Empty account response")).getJSONObject("ocs")
        val meta = ocs.getJSONObject("meta")
        if (meta.optString("status") != "ok" && meta.optInt("statuscode") !in listOf(100, 200)) {
            throw IOException("Account authentication failed (OCS status ${meta.optInt("statuscode")}).")
        }
        ocs.getJSONObject("data").getString("id").also { require(it.isNotBlank()) { "Nextcloud returned an empty account ID" } }
    }
}

data class ExplorerCloudConnection(val config: ExplorerCloudConfig, val client: ExplorerCloudClient, val entries: List<ExplorerCloudEntry>)

fun connectExplorerCloud(config: ExplorerCloudConfig): ExplorerCloudConnection {
    // loginName is for authentication; the OCS account ID is for the modern DAV path.
    val userId = cloudIdentity(config)
    val modern = config.copy(userId = userId, legacyDav = false)
    val client = ExplorerCloudClient(modern)
    try {
        return ExplorerCloudConnection(modern, client, client.list(client.rootUrl()))
    } catch (e: CloudRequestException) {
        if (e.code !in listOf(401, 404, 405)) throw e
        // Credentials already passed OCS. Try the documented legacy DAV endpoint
        // once, on the same HTTPS origin, with the same credentials.
        val legacy = modern.copy(legacyDav = true)
        val fallback = ExplorerCloudClient(legacy)
        try {
            return ExplorerCloudConnection(legacy, fallback, fallback.list(fallback.rootUrl()))
        } catch (second: CloudRequestException) {
            throw IOException("Account authentication passed, but WebDAV failed. Modern: ${e.message} Legacy: ${second.message}")
        }
    }
}

class ExplorerCloudClient(private val config: ExplorerCloudConfig) {
    private val http = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .connectTimeout(20, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()
    private val root: HttpUrl
    init {
        val base = config.server.trim().trimEnd('/').toHttpUrl()
        require(base.isHttps && base.username.isEmpty() && base.password.isEmpty() && base.query == null && base.fragment == null) {
            "Enter an HTTPS Nextcloud server URL without credentials or a query"
        }
        require(config.username.isNotBlank() && config.password.isNotBlank()) { "Username and app password required" }
        val builder = base.newBuilder()
        if (config.legacyDav) builder.addPathSegments("remote.php/webdav")
        else builder.addPathSegments("remote.php/dav/files").addPathSegment(config.userId.ifBlank { config.username })
        config.folder.trim('/').split('/').filter { it.isNotEmpty() }.forEach {
            require(it != "." && it != "..") { "Invalid folder path" }
            builder.addPathSegment(it)
        }
        root = builder.addPathSegment("").build()
    }

    fun rootUrl(): String = root.toString()

    private fun safe(url: HttpUrl): Boolean =
        url.isHttps && url.host == root.host && url.port == root.port &&
            url.username.isEmpty() && url.password.isEmpty() && url.query == null && url.fragment == null &&
            url.pathSegments.dropLastWhile { it.isEmpty() }.let { candidate ->
                val prefix = root.pathSegments.dropLastWhile { it.isEmpty() }
                candidate.size >= prefix.size && candidate.take(prefix.size) == prefix
            }

    private fun request(url: HttpUrl): Request.Builder {
        require(safe(url)) { "Folder is outside the selected Nextcloud library" }
        return Request.Builder().url(url).header("Authorization", Credentials.basic(config.username, config.password, Charsets.UTF_8))
            .header("User-Agent", "VPX Explorer")
    }

    fun list(folder: String): List<ExplorerCloudEntry> {
        val url = folder.toHttpUrl()
        val xml = """<?xml version="1.0"?><d:propfind xmlns:d="DAV:"><d:prop><d:resourcetype/><d:getetag/><d:getcontentlength/></d:prop></d:propfind>"""
        val req = request(url).header("Depth", "1").method("PROPFIND", xml.toRequestBody("application/xml".toMediaType())).build()
        return http.newCall(req).execute().use { response ->
            if (response.code != 207) throw cloudResponseError(response, "Folder request")
            val parser = Xml.newPullParser()
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false)
            parser.setInput(response.body?.byteStream() ?: throw IOException("Empty server response"), null)
            val entries = mutableListOf<ExplorerCloudEntry>()
            var href = ""
            var etag = ""
            var size = -1L
            var directory = false
            var inResponse = false
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG && parser.namespace == "DAV:") {
                    when (parser.name) {
                        "response" -> { inResponse = true; href = ""; etag = ""; size = -1; directory = false }
                        "href" -> if (inResponse) href = parser.nextText()
                        "getetag" -> if (inResponse) etag = parser.nextText()
                        "getcontentlength" -> if (inResponse) size = parser.nextText().toLongOrNull() ?: -1
                        "collection" -> if (inResponse) directory = true
                    }
                } else if (event == XmlPullParser.END_TAG && parser.namespace == "DAV:" && parser.name == "response") {
                    inResponse = false
                    val resolved = url.resolve(href)
                    if (resolved != null && safe(resolved) && resolved.pathSegments.dropLastWhile { it.isEmpty() } != url.pathSegments.dropLastWhile { it.isEmpty() }) {
                        val name = resolved.pathSegments.lastOrNull { it.isNotEmpty() }.orEmpty()
                        val ext = name.substringAfterLast('.', "").lowercase()
                        if (name.isNotBlank() && (directory || ext in setOf("vpx", "vpz", "vpxz"))) {
                            entries.add(ExplorerCloudEntry(name, resolved.toString(), directory, etag, size))
                        }
                    }
                }
                event = parser.next()
            }
            entries.distinctBy { it.url }.sortedWith(compareByDescending<ExplorerCloudEntry> { it.directory }.thenBy { it.name.lowercase() })
        }
    }

    fun download(entry: ExplorerCloudEntry, dir: File): File {
        require(!entry.directory && entry.name.isNotBlank() && entry.name != "." && entry.name != ".." &&
            !entry.name.contains('/') && !entry.name.contains('\\')) { "Invalid table file" }
        val output = File(dir, entry.name)
        if (entry.size > 0 && entry.size > dir.usableSpace) throw IOException("Not enough space for table download")
        val req = request(entry.url.toHttpUrl()).get().build()
        http.newCall(req).execute().use { response ->
            if (!response.isSuccessful) throw cloudResponseError(response, "Table download")
            val body = response.body ?: throw IOException("Empty download")
            body.byteStream().use { input -> output.outputStream().use { stream -> input.copyTo(stream) } }
        }
        if (entry.size >= 0 && output.length() != entry.size) throw IOException("Incomplete table download")
        return output
    }
}
