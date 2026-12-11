package com.gobshite.satnav.search

import com.gobshite.satnav.roaddata.LatLon
import org.json.JSONArray
import org.json.JSONObject

data class Place(val name: String, val address: String, val lat: Double, val lon: Double) {
    val latLon: LatLon get() = LatLon(lat, lon)

    /** Two places are "the same" if they're within ~20 m. */
    fun sameAs(other: Place): Boolean =
        kotlin.math.abs(lat - other.lat) < 0.0002 && kotlin.math.abs(lon - other.lon) < 0.0003

    fun toJson(): JSONObject = JSONObject().put("name", name).put("address", address).put("lat", lat).put("lon", lon)

    companion object {
        fun fromJson(o: JSONObject) = Place(o.optString("name"), o.optString("address"), o.getDouble("lat"), o.getDouble("lon"))

        fun listFromJson(text: String?): List<Place> {
            if (text.isNullOrBlank()) return emptyList()
            return runCatching {
                val arr = JSONArray(text)
                (0 until arr.length()).map { fromJson(arr.getJSONObject(it)) }
            }.getOrDefault(emptyList())
        }

        fun listToJson(list: List<Place>): String = JSONArray().apply { list.forEach { put(it.toJson()) } }.toString()
    }
}
