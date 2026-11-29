package com.github.IAP2Loc

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject

data class GeoPoint(val lat: Double, val lon: Double)
data class Favorite(val name: String, val point: GeoPoint)
data class SavedRoute(val name: String, val points: List<GeoPoint>, val speedMetersPerSecond: Double)

object LocationData {
    private const val PREFS = "jingwei"

    fun readFavorites(context: Context): List<Favorite> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("favorites", "[]") ?: "[]"
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).map { i ->
                val item = array.getJSONObject(i)
                Favorite(item.getString("name"), GeoPoint(item.getDouble("lat"), item.getDouble("lon")))
            }
        }.getOrDefault(emptyList())
    }

    fun writeFavorites(context: Context, favorites: List<Favorite>) {
        val array = JSONArray()
        favorites.forEach { item ->
            array.put(JSONObject().put("name", item.name).put("lat", item.point.lat).put("lon", item.point.lon))
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("favorites", array.toString()).apply()
    }

    fun readRoutes(context: Context): List<SavedRoute> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("routes", "[]") ?: "[]"
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { i ->
                val item = array.getJSONObject(i)
                val coordinates = item.getJSONArray("points")
                val points = (0 until coordinates.length()).map { index ->
                    val coordinate = coordinates.getJSONArray(index)
                    GeoPoint(coordinate.getDouble(0), coordinate.getDouble(1))
                }
                val speed = item.optDouble("speed", Double.NaN)
                SavedRoute(item.getString("name"), points, speed)
                    .takeIf { it.name.isNotBlank() && it.points.size >= 2 && speed.isFinite() && speed > 0.0 }
            }
        }.getOrDefault(emptyList())
    }

    fun writeRoutes(context: Context, routes: List<SavedRoute>) {
        val array = JSONArray()
        routes.forEach { route ->
            val points = JSONArray().apply {
                route.points.forEach { point -> put(JSONArray().put(point.lat).put(point.lon)) }
            }
            array.put(JSONObject().put("name", route.name).put("speed", route.speedMetersPerSecond).put("points", points))
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("routes", array.toString()).apply()
    }

    fun copyPrivateFile(context: Context, uri: Uri, name: String): String {
        val destination = java.io.File(context.filesDir, "identity/$name")
        destination.parentFile?.mkdirs()
        context.contentResolver.openInputStream(uri).use { input ->
            requireNotNull(input) { "无法读取所选文件" }.copyTo(destination.outputStream())
        }
        return destination.absolutePath
    }

}
