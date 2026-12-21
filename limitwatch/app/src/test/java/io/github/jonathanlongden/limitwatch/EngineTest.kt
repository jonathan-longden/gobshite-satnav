package io.github.jonathanlongden.limitwatch

import io.github.jonathanlongden.limitwatch.core.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class EngineTest {
    // A tiny made-up town near Nottingham. 1e-6 deg lat ≈ 0.111 m.
    private val lat0 = 52_950_000; private val lon0 = -1_150_000
    private fun north(m: Double) = (m / 0.11132).toInt()
    private fun east(m: Double) = (m / (0.11132 * Math.cos(Math.toRadians(52.95)))).toInt()

    private fun road(id: Long, lim: Int, name: String, vararg pts: Pair<Double, Double>, flags: Int = 2 shl 4) =
        Road(id, lim, lim, flags, name, "A60", pts.map { lat0 + north(it.first) }.toIntArray(), pts.map { lon0 + east(it.second) }.toIntArray())

    private fun town(): RoadIndex {
        val a = road(1, 30, "Mansfield Road", 0.0 to 0.0, 250.0 to 0.0, 500.0 to 0.0)
        val b = road(2, 40, "Mansfield Road", 500.0 to 0.0, 1000.0 to 0.0)
        val c = Road(3, 20, 20, 6 shl 4, "Side Street", "", intArrayOf(lat0 + north(500.0), lat0 + north(500.0)), intArrayOf(lon0, lon0 + east(300.0)))
        val cam = Camera(lat0 + north(300.0), lon0 + east(3.0), 30, -1)
        return RoadIndex().apply { add(Cell("t", listOf(a, b, c), listOf(cam))) }
    }

    private fun latAt(n: Double) = (lat0 + north(n)) * 1e-6
    private val lon = lon0 * 1e-6

    @Test fun matchesRoadAndDirection() {
        val idx = town(); val m = Matcher(idx)
        val r = m.match(latAt(100.0), lon + 0.00003, 0.0, 8.0)!!
        assertEquals(1L, r.road.id); assertTrue(r.forward); assertEquals(30, r.limit)
        val back = Matcher(idx).match(latAt(100.0), lon, 180.0, 8.0)!!
        assertFalse(back.forward)
    }

    @Test fun findsNextLimitAndCamera() {
        val idx = town()
        val m = Matcher(idx).match(latAt(100.0), lon, 0.0, 5.0)!!
        val a = LookAhead(idx).ahead(m)
        assertEquals(40, a.nextLimit)
        assertEquals(400.0, a.nextLimitDistanceM!!, 8.0)
        assertEquals(200.0, a.cameraDistanceM!!, 8.0)
    }

    @Test fun nothingAheadGoingTheOtherWay() {
        val idx = town()
        val m = Matcher(idx).match(latAt(100.0), lon, 180.0, 5.0)!!
        val a = LookAhead(idx).ahead(m)
        assertNull(a.nextLimit)
        assertNull(a.cameraDistanceM)
    }

    @Test fun onewayIsRespected() {
        val ow = Road(9, 30, 30, (1 shl 4) or 4, "One Way", "", intArrayOf(lat0, lat0 + north(300.0)), intArrayOf(lon0, lon0))
        val idx = RoadIndex().apply { add(Cell("o", listOf(ow), emptyList())) }
        assertNull(Matcher(idx).match(latAt(100.0), lon, 180.0, 5.0)?.takeIf { !it.forward })
    }

    @Test fun ukDistanceWords() {
        assertEquals("200 yards", Words.distance(185.0))
        assertEquals("half a mile", Words.distance(1000.0))
        assertEquals("now", Words.distance(20.0))
    }

    /** Real OpenStreetMap data for Nottingham, downloaded by the build (skipped if absent). */
    @Test fun realNottinghamData() {
        val f = File(System.getenv("LW_TEST_CELL") ?: "none")
        if (!f.exists()) { println("no real data file; skipped"); return }
        val cell = PackReader.readGzip(f.readBytes(), "6_10")
        println("Nottingham square: ${cell.roads.size} roads, ${cell.cameras.size} cameras")
        assertTrue(cell.roads.size > 20_000)
        val idx = RoadIndex().apply { add(cell) }
        // Put a GPS fix on the middle of 500 long, limited roads, heading along them.
        val sample = cell.roads.filter { it.limitForward > 0 && it.size >= 2 && it.allows(true) && it.roadClass in setOf("primary", "secondary", "tertiary", "trunk") }
            .shuffled(java.util.Random(7)).take(500)
        var right = 0; var ahead = 0
        for (r in sample) {
            val i = (r.size - 2) / 2
            val la = (r.lat[i] + r.lat[i + 1]) * 0.5e-6; val lo = (r.lon[i] + r.lon[i + 1]) * 0.5e-6
            val b = Geo.bearing(r.lat[i] * 1e-6, r.lon[i] * 1e-6, r.lat[i + 1] * 1e-6, r.lon[i + 1] * 1e-6)
            val m = Matcher(idx).match(la, lo, b, 6.0) ?: continue
            if (m.limit == r.limitForward) right++
            if (LookAhead(idx).ahead(m).followedM > 100) ahead++
        }
        println("matched the right limit on $right/${sample.size}; followed >100 m on $ahead")
        assertTrue(right >= sample.size * 0.93)
        assertTrue(ahead >= sample.size * 0.7)
    }
}
