package ir.barbari.quote

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** ارتباط با REST افزونه: /wp-json/bq/v1/... */
object Api {

    private fun enc(m: Map<String, String>): String =
        m.entries.joinToString("&") {
            URLEncoder.encode(it.key, "UTF-8") + "=" + URLEncoder.encode(it.value, "UTF-8")
        }

    private fun url(alt: Boolean, path: String, query: Map<String, String>): String {
        val site = BuildConfig.SITE_URL.trimEnd('/')
        return if (!alt) {
            site + "/wp-json/bq/v1" + path + (if (query.isEmpty()) "" else "?" + enc(query))
        } else {
            // برای سایت‌هایی که پیوند یکتا (permalink) ساده دارند
            site + "/?rest_route=" + URLEncoder.encode("/bq/v1$path", "UTF-8") +
                (if (query.isEmpty()) "" else "&" + enc(query))
        }
    }

    @Throws(IOException::class)
    fun get(path: String, token: String? = null, query: Map<String, String> = emptyMap()): JSONObject =
        withFallback { alt -> call("GET", url(alt, path, query), token, null) }

    @Throws(IOException::class)
    fun post(path: String, form: Map<String, String>, token: String? = null): JSONObject =
        withFallback { alt -> call("POST", url(alt, path, emptyMap()), token, form) }

    private fun withFallback(block: (Boolean) -> JSONObject): JSONObject {
        return try {
            block(false)
        } catch (e: NotJsonException) {
            block(true)
        }
    }

    private class NotJsonException(msg: String) : IOException(msg)

    private fun call(method: String, url: String, token: String?, form: Map<String, String>?): JSONObject {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.requestMethod = method
            c.connectTimeout = 15000
            c.readTimeout = 20000
            c.setRequestProperty("Accept", "application/json")
            if (token != null) c.setRequestProperty("X-BQ-Token", token)
            if (form != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                c.outputStream.use { it.write(enc(form).toByteArray(Charsets.UTF_8)) }
            }
            val code = c.responseCode
            val stream = if (code >= 400) c.errorStream else c.inputStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            val json = try {
                JSONObject(text)
            } catch (e: Exception) {
                throw NotJsonException("HTTP $code")
            }
            if (code >= 400 && !json.has("success")) {
                throw IOException(json.optString("message", "HTTP $code"))
            }
            return json
        } finally {
            c.disconnect()
        }
    }
}
