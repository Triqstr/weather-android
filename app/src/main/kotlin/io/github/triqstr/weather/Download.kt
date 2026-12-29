package io.github.triqstr.weather

import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

private const val TRIES = 2

/** Downloads JSON from a web address, trying again once if the connection hiccups. */
fun downloadJson(url: String): JSONObject {
    var problem: IOException? = null
    repeat(TRIES) { attempt ->
        if (attempt > 0) Thread.sleep(1000)
        try {
            return downloadOnce(url)
        } catch (e: NotFoundException) {
            throw e
        } catch (e: IOException) {
            problem = e
        }
    }
    throw problem!!
}

private fun downloadOnce(url: String): JSONObject {
    val connection = URL(url).openConnection() as HttpURLConnection
    try {
        connection.connectTimeout = 10_000
        connection.readTimeout = 15_000
        // weather.gov requires every app to say what it is.
        connection.setRequestProperty("User-Agent", "(weather-android)")
        connection.setRequestProperty("Accept", "application/geo+json, application/json")
        val status = connection.responseCode
        if (status == 404) throw NotFoundException(url)
        if (status != 200) throw IOException("Error $status from $url")
        return JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
    } catch (e: JSONException) {
        throw IOException("Unreadable answer from $url", e)
    } finally {
        connection.disconnect()
    }
}
