package com.github.IAP2Loc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteGeometryTest {
    @Test
    fun distanceAndInterpolationFollowRouteSegments() {
        val start = GeoPoint(0.0, 0.0)
        val middle = GeoPoint(0.0, 0.001)
        val end = GeoPoint(0.001, 0.001)
        val route = listOf(start, middle, end)
        val firstSegment = RouteGeometry.distanceMeters(listOf(start, middle))
        val total = RouteGeometry.distanceMeters(route)

        assertTrue(firstSegment in 110.0..112.0)
        assertTrue(total > firstSegment * 1.9)
        assertEquals(middle.lat, RouteGeometry.pointAtDistance(route, firstSegment).lat, 1e-9)
        assertEquals(middle.lon, RouteGeometry.pointAtDistance(route, firstSegment).lon, 1e-9)
        assertEquals(end, RouteGeometry.pointAtDistance(route, total + 10.0))
    }

    @Test
    fun interpolationWrapsAcrossInternationalDateLine() {
        val start = GeoPoint(0.0, 179.999)
        val end = GeoPoint(0.0, -179.999)
        val midpoint = RouteGeometry.pointAtDistance(
            listOf(start, end),
            RouteGeometry.distanceMeters(listOf(start, end)) / 2.0
        )

        assertEquals(0.0, midpoint.lat, 1e-9)
        assertEquals(180.0, kotlin.math.abs(midpoint.lon), 1e-9)
    }
}
