package com.inkreader.sync

import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.GoogleAuthUtil
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Google sign-in for the Drive sync. The app asks only for its own hidden folder in the
 * user's Drive ("appDataFolder"): it can't see or touch any other file there.
 *
 * Google recognises the app by its package name and the SHA-1 of its signing key, registered
 * once as an Android OAuth client in the Google Cloud Console (see README).
 */
object GoogleDrive {
    private const val SCOPE = "https://www.googleapis.com/auth/drive.appdata"

    private fun request() = AuthorizationRequest.builder()
        .setRequestedScopes(listOf(Scope(SCOPE)))
        .build()

    /** Access token if the user has already allowed it; otherwise the result carries the consent screen. */
    suspend fun authorize(context: Context): AuthorizationResult =
        Identity.getAuthorizationClient(context).authorize(request()).await()

    fun resultFromIntent(context: Context, data: Intent?): AuthorizationResult =
        Identity.getAuthorizationClient(context).getAuthorizationResultFromIntent(data)

    /** The signed-in account's address (Drive's "about" names the user); null if unknown. */
    fun email(token: String): String? = runCatching {
        val about = JSONObject(DriveStore.http("GET", "https://www.googleapis.com/drive/v3/about?fields=user(emailAddress)", token).body)
        about.optJSONObject("user")?.optString("emailAddress")?.takeIf { it.isNotBlank() }
    }.getOrNull()

    class NotSignedIn : IOException("нужно снова войти в Google (Настройки → Синхронизация)")
}

/** The sync file in the app's hidden Drive folder, through the Drive REST API. */
class DriveStore(private val context: Context) : SyncStore {
    private var token: String? = null

    override suspend fun read(): String {
        val id = fileId() ?: return ""
        return call("GET", "$FILES/$id?alt=media").body
    }

    override suspend fun write(text: String) {
        val id = fileId()
        if (id == null) {
            // Multipart upload: metadata (name, folder) and content in one request.
            val boundary = "monoread" + System.nanoTime()
            val meta = JSONObject().put("name", NAME).put("parents", org.json.JSONArray().put("appDataFolder"))
            val body = "--$boundary\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n$meta\r\n" +
                "--$boundary\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n$text\r\n--$boundary--\r\n"
            call("POST", "$UPLOAD?uploadType=multipart", body, "multipart/related; boundary=$boundary")
        } else {
            // HttpURLConnection has no PATCH; Google APIs accept it as an override.
            call("POST", "$UPLOAD/$id?uploadType=media", text, "application/json; charset=UTF-8", override = "PATCH")
        }
    }

    /**
     * The sync file's id. Should both devices have created one at the same moment, both
     * settle on the oldest: nothing is lost, each device's own state is merged in again.
     */
    private suspend fun fileId(): String? {
        val q = URLEncoder.encode("name = '$NAME' and trashed = false", "UTF-8")
        val list = JSONObject(call("GET", "$FILES?spaces=appDataFolder&q=$q&orderBy=createdTime&fields=files(id)").body)
        val files = list.optJSONArray("files") ?: return null
        return if (files.length() == 0) null else files.getJSONObject(0).getString("id")
    }

    private suspend fun call(method: String, url: String, body: String? = null, type: String? = null, override: String? = null): Response =
        withContext(Dispatchers.IO) { callIo(method, url, body, type, override) }

    private suspend fun callIo(method: String, url: String, body: String?, type: String?, override: String?): Response {
        val first = http(method, url, token(), body, type, override)
        if (first.code != 401) return first.check()
        // The token expired or was revoked: drop it and ask Google for a fresh one, once.
        token?.let { t -> runCatching { GoogleAuthUtil.clearToken(context, t) } }
        token = null
        return http(method, url, token(), body, type, override).check()
    }

    private suspend fun token(): String = token ?: run {
        val r = GoogleDrive.authorize(context)
        if (r.hasResolution()) throw GoogleDrive.NotSignedIn()
        r.accessToken ?: throw GoogleDrive.NotSignedIn()
    }.also { token = it }

    data class Response(val code: Int, val body: String) {
        fun check(): Response {
            if (code in 200..299) return this
            val msg = runCatching { JSONObject(body).getJSONObject("error").getString("message") }.getOrDefault(body.take(200))
            throw IOException(
                when (code) {
                    401 -> "Google не принял вход: войдите снова"
                    403 -> "Google Диск отказал в доступе: $msg"
                    else -> "Google Диск: ошибка $code: $msg"
                },
            )
        }
    }

    companion object {
        const val NAME = "monoread-sync.json"
        private const val FILES = "https://www.googleapis.com/drive/v3/files"
        private const val UPLOAD = "https://www.googleapis.com/upload/drive/v3/files"

        fun http(method: String, url: String, token: String, body: String? = null, type: String? = null, override: String? = null): Response {
            val c = URL(url).openConnection() as HttpURLConnection
            try {
                c.requestMethod = method
                c.connectTimeout = 15_000
                c.readTimeout = 30_000
                c.setRequestProperty("Authorization", "Bearer $token")
                override?.let { c.setRequestProperty("X-HTTP-Method-Override", it) }
                if (body != null) {
                    c.doOutput = true
                    c.setRequestProperty("Content-Type", type ?: "application/json; charset=UTF-8")
                    c.outputStream.use { it.write(body.toByteArray()) }
                }
                val code = c.responseCode
                val stream = if (code in 200..299) c.inputStream else c.errorStream
                return Response(code, stream?.use { it.bufferedReader().readText() }.orEmpty())
            } catch (e: java.net.UnknownHostException) {
                throw IOException("нет интернета")
            } finally {
                c.disconnect()
            }
        }
    }
}
