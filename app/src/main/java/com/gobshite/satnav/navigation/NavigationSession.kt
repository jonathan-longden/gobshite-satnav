package com.gobshite.satnav.navigation

import com.gobshite.satnav.roaddata.Geo
import com.gobshite.satnav.roaddata.LatLon
import com.gobshite.satnav.routing.Maneuver
import com.gobshite.satnav.routing.Route

data class NavProgress(
    val distanceAlongM: Double,
    val remainingM: Double,
    val remainingS: Double,
    val currentIndex: Int,
    val next: Maneuver?,
    val nextIndex: Int?,
    val distanceToNextM: Double,
    val distanceFromRouteM: Double,
    val offRoute: Boolean,
    val arrived: Boolean,
)

/** Tracks the driver's progress along one route. Pure logic, no Android. */
class NavigationSession(val route: Route) {
    private var lastSeg = 0
    private var offCount = 0

    fun update(lat: Double, lon: Double, accuracyM: Double): NavProgress {
        val p = LatLon(lat, lon)
        val pts = route.points
        val lastIndex = pts.size - 2

        fun search(from: Int, to: Int): Triple<Int, Double, Double> {
            var bestSeg = from
            var bestD = Double.MAX_VALUE
            var bestT = 0.0
            for (i in from..to) {
                val (d, t) = Geo.projectOnSegment(p, pts[i], pts[i + 1])
                if (d < bestD) { bestD = d; bestSeg = i; bestT = t }
            }
            return Triple(bestSeg, bestD, bestT)
        }

        // Look near where we were first (avoids jumping to a parallel/overlapping bit of route).
        var (seg, dist, t) = search((lastSeg - 3).coerceAtLeast(0), (lastSeg + 80).coerceAtMost(lastIndex))
        if (dist > 60.0) {
            val full = search(0, lastIndex)
            if (full.second < dist) { seg = full.first; dist = full.second; t = full.third }
        }
        lastSeg = seg

        val segLen = route.cumDist[seg + 1] - route.cumDist[seg]
        val along = route.cumDist[seg] + segLen * t
        val total = route.cumDist.last()
        val remaining = (total - along).coerceAtLeast(0.0)

        val mans = route.maneuvers
        var current = 0
        for (i in mans.indices) if (mans[i].beginIndex <= seg) current = i
        val nextIndex = if (current + 1 < mans.size) current + 1 else null
        val next = nextIndex?.let { mans[it] }
        val nextAt = next?.let { route.cumDist[it.beginIndex.coerceAtMost(pts.size - 1)] } ?: total
        val toNext = (nextAt - along).coerceAtLeast(0.0)

        val curStart = route.cumDist[mans[current].beginIndex.coerceAtMost(pts.size - 1)]
        val curSpan = (nextAt - curStart).coerceAtLeast(1.0)
        val fractionLeft = (toNext / curSpan).coerceIn(0.0, 1.0)
        var remainingS = mans[current].timeS * fractionLeft
        for (i in current + 1 until mans.size) remainingS += mans[i].timeS

        val threshold = 35.0 + accuracyM.coerceAtMost(30.0)
        offCount = if (dist > threshold) offCount + 1 else 0

        return NavProgress(
            distanceAlongM = along,
            remainingM = remaining,
            remainingS = remainingS,
            currentIndex = current,
            next = next,
            nextIndex = nextIndex,
            distanceToNextM = toNext,
            distanceFromRouteM = dist,
            offRoute = offCount >= 3,
            arrived = remaining < 25.0 && dist < 50.0,
        )
    }
}
