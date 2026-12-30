package com.carlosivars.financias.sync

import com.carlosivars.financias.data.SecurePreferencesManager
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.MalformedURLException
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException

/** Error cuyo mensaje se puede enseñar tal cual. */
class CloudException(message: String, val isSessionExpired: Boolean = false) : IOException(message)

/** Peticiones al servidor de FinancIAs, con renovación automática de la sesión. */
class CloudApi(private val prefs: SecurePreferencesManager) {

    private class Response(val code: Int, val body: String) {
        val isOk: Boolean get() = code in 200..299
    }

    fun post(path: String, body: JSONObject): JSONObject = authorized("POST", path, body)

    fun get(path: String): JSONObject = authorized("GET", path, null)

    fun login(serverUrl: String, username: String, password: String) {
        val credentials = JSONObject().put("username", username).put("password", password)
        val response = send("POST", normalizeBaseUrl(serverUrl), "/api/token/", credentials, token = "")
        if (response.code == 401 || response.code == 400) throw CloudException("Usuario o contraseña incorrectos.")
        if (response.code == 429) throw CloudException("Demasiados intentos. Espera un minuto y vuelve a probar.")
        val tokens = json(response)
        prefs.cloudServerUrl = normalizeBaseUrl(serverUrl)
        prefs.cloudAuthToken = tokens.getString("access")
        prefs.cloudRefreshToken = tokens.getString("refresh")
        prefs.cloudUsername = username
    }

    private fun authorized(method: String, path: String, body: JSONObject?): JSONObject {
        val baseUrl = normalizeBaseUrl(prefs.cloudServerUrl)
        var response = send(method, baseUrl, path, body, prefs.cloudAuthToken)
        if (response.code == 401 && prefs.cloudRefreshToken.isNotBlank()) {
            renewSession(baseUrl)
            response = send(method, baseUrl, path, body, prefs.cloudAuthToken)
        }
        if (response.code == 401) throw sessionExpired()
        return json(response)
    }

    private fun renewSession(baseUrl: String) {
        val response = send("POST", baseUrl, "/api/token/refresh/", JSONObject().put("refresh", prefs.cloudRefreshToken), token = "")
        if (response.code == 401 || response.code == 400) {
            prefs.cloudAuthToken = ""
            prefs.cloudRefreshToken = ""
            throw sessionExpired()
        }
        val tokens = json(response)
        prefs.cloudAuthToken = tokens.getString("access")
        // El servidor entrega uno nuevo en cada renovación e invalida el anterior.
        if (tokens.has("refresh")) prefs.cloudRefreshToken = tokens.getString("refresh")
    }

    private fun sessionExpired() =
        CloudException("La sesión ha caducado. Vuelve a iniciar sesión en Ajustes.", isSessionExpired = true)

    private fun json(response: Response): JSONObject {
        if (!response.isOk) {
            throw CloudException(
                when (response.code) {
                    in 300..399 -> "El servidor redirige a otra página. Revisa la dirección y los datos de Cloudflare."
                    403 -> "El servidor ha denegado el acceso. Revisa los datos de Cloudflare si los usas."
                    404 -> "En esa dirección no hay un servidor de FinancIAs."
                    429 -> "Demasiadas peticiones seguidas. Prueba dentro de un minuto."
                    in 500..599 -> "El servidor tiene un problema (error ${response.code}). Prueba más tarde."
                    else -> "El servidor ha respondido con un error (${response.code})."
                }
            )
        }
        return try {
            JSONObject(response.body)
        } catch (_: JSONException) {
            // Una página web (por ejemplo, el acceso de Cloudflare) también responde 200.
            throw CloudException("La respuesta no es de un servidor de FinancIAs. Revisa la dirección.")
        }
    }

    private fun send(method: String, baseUrl: String, path: String, body: JSONObject?, token: String): Response {
        val connection = try {
            URL(baseUrl + path).openConnection() as HttpURLConnection
        } catch (_: MalformedURLException) {
            throw CloudException("La dirección del servidor no es válida.")
        }
        try {
            connection.requestMethod = method
            connection.connectTimeout = 10_000
            connection.readTimeout = 30_000
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("Accept", "application/json")
            if (token.isNotBlank()) connection.setRequestProperty("Authorization", "Bearer ${token.trim()}")
            val clientId = prefs.cloudFlareClientId.trim()
            val clientSecret = prefs.cloudFlareClientSecret.trim()
            if (clientId.isNotBlank() && clientSecret.isNotBlank()) {
                connection.setRequestProperty("CF-Access-Client-Id", clientId)
                connection.setRequestProperty("CF-Access-Client-Secret", clientSecret)
            }
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            return Response(code, stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: "")
        } catch (_: UnknownHostException) {
            throw CloudException("No se encuentra el servidor. Revisa la dirección y tu conexión.")
        } catch (_: SocketTimeoutException) {
            throw CloudException("El servidor tarda demasiado en responder.")
        } catch (e: IOException) {
            if (e.message?.contains("cleartext", ignoreCase = true) == true) {
                throw CloudException("Por seguridad, la dirección debe empezar por https://")
            }
            throw CloudException("No se ha podido conectar con el servidor.")
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        fun normalizeBaseUrl(url: String): String {
            var base = url.trim().trimEnd('/')
            if (!base.startsWith("http://") && !base.startsWith("https://")) base = "https://$base"
            return base.removeSuffix("/api").trimEnd('/')
        }
    }
}
