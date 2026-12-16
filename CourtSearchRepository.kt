package com.bankruptcy.helper.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

data class CourtEntry(
    val name: String,
    val address: String
)

class CourtSearchRepository(private val context: Context) {

    private val localCourts: List<CourtEntry> by lazy {
        val resId = context.resources.getIdentifier("arbitrazh_courts", "raw", context.packageName)
        if (resId == 0) return@lazy emptyList()
        val jsonStr = context.resources.openRawResource(resId)
            .bufferedReader(Charsets.UTF_8)
            .use { it.readText() }
        val array = JSONArray(jsonStr)
        buildList {
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                add(
                    CourtEntry(
                        name = obj.getString("name"),
                        address = obj.getString("address")
                    )
                )
            }
        }
    }

    suspend fun findCourtAddress(query: String): String? = withContext(Dispatchers.IO) {
        val cleaned = query.trim()
        if (cleaned.isEmpty()) return@withContext null

        val lowerQuery = cleaned.lowercase(Locale.ROOT)

        localCourts.firstOrNull { entry ->
            entry.name.lowercase(Locale.ROOT).contains(lowerQuery) ||
                lowerQuery.contains(entry.name.lowercase(Locale.ROOT)) ||
                extractRegionKey(entry.name)?.let { it in lowerQuery } == true
        }?.let { return@withContext it.address }

        return@withContext searchAddressOnline(cleaned)
    }

    private fun extractRegionKey(courtName: String): String? {
        val lower = courtName.lowercase(Locale.ROOT)
        val markers = listOf(
            "тверской", "татарстан", "московской", "свердловской",
            "новосибирской", "краснодарского", "самарской", "нижегородской",
            "ростовской", "челябинской", "пермского", "башкортостан", "воронежской"
        )
        return markers.firstOrNull { it in lower }
    }

    private fun searchAddressOnline(query: String): String? {
        return try {
            val encoded = URLEncoder.encode("$query адрес", "UTF-8")
            val url = URL("https://nominatim.openstreetmap.org/search?q=$encoded&format=json&limit=1")
            val connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                setRequestProperty("User-Agent", "BankruptcyHelperApp/1.0")
                connectTimeout = 7000
                readTimeout = 7000
            }
            if (connection.responseCode == HttpURLConnection.HTTP_OK) {
                val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                val arr = JSONArray(body)
                if (arr.length() > 0) {
                    arr.getJSONObject(0).optString("display_name").takeIf { it.isNotBlank() }
                } else null
            } else null
        } catch (_: Exception) {
            null
        }
    }
}
