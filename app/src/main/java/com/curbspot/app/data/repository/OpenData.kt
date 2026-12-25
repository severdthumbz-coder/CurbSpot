package com.curbspot.app.data.repository

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** One plain request to NYC Open Data, shared by the lookups and the borough downloads. */
internal object OpenData {
    fun get(address: String, readTimeoutMillis: Int = 10_000): String {
        val connection = URL(address).openConnection() as HttpURLConnection
        connection.connectTimeout = 6_000
        connection.readTimeout = readTimeoutMillis
        return try {
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                throw IOException("NYC Open Data answered ${connection.responseCode}")
            }
            connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }
}
