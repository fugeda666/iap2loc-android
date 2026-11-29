package com.github.IAP2Loc

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

internal object RouteGeometry {
    private const val EARTH_RADIUS_METERS = 6_371_000.0

    fun distanceMeters(points: List<GeoPoint>): Double =
        points.zipWithNext().sumOf { (start, end) -> distanceMeters(start, end) }

    fun pointAtDistance(points: List<GeoPoint>, distanceMeters: Double): GeoPoint {
        require(points.size >= 2)
        var remaining = distanceMeters.coerceAtLeast(0.0)
        for ((start, end) in points.zipWithNext()) {
            val segmentDistance = distanceMeters(start, end)
            if (remaining <= segmentDistance && segmentDistance > 0.0) {
                val fraction = remaining / segmentDistance
                val longitudeDelta = ((end.lon - start.lon + 540.0) % 360.0) - 180.0
                val longitude = ((start.lon + longitudeDelta * fraction + 540.0) % 360.0) - 180.0
                return GeoPoint(
                    start.lat + (end.lat - start.lat) * fraction,
                    longitude
                )
            }
            remaining -= segmentDistance
        }
        return points.last()
    }

    private fun distanceMeters(start: GeoPoint, end: GeoPoint): Double {
        val lat1 = Math.toRadians(start.lat)
        val lat2 = Math.toRadians(end.lat)
        val deltaLat = lat2 - lat1
        val deltaLon = Math.toRadians(((end.lon - start.lon + 540.0) % 360.0) - 180.0)
        val a = sin(deltaLat / 2).pow(2) + cos(lat1) * cos(lat2) * sin(deltaLon / 2).pow(2)
        return EARTH_RADIUS_METERS * 2 * asin(sqrt(a.coerceIn(0.0, 1.0)))
    }
}
