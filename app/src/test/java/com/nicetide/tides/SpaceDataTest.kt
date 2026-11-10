package com.nicetide.tides

import com.nicetide.tides.data.LaunchLibrary
import com.nicetide.tides.data.SpaceWeather
import com.nicetide.tides.data.Swpc
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpaceDataTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun parsesLaunchResults() {
        val body = """{"results":[{
            "id":"abc","slug":"falcon-9-block-5-starlink-15-15",
            "name":"Falcon 9 Block 5 | Starlink 15-15",
            "net":"2026-10-20T22:14:00Z",
            "net_precision":{"abbrev":"MIN"},
            "status":{"abbrev":"Go"},
            "pad":{"name":"Space Launch Complex 4E",
                "location":{"id":11,"name":"Vandenberg SFB, CA, USA"}},
            "launch_service_provider":{"name":"SpaceX"},
            "mission":{"name":"Starlink 15-15"}}]}"""
        val list = LaunchLibrary.parse(body, json)
        assertEquals(1, list.size)
        val l = list[0]
        assertEquals("vafb", l.site)
        assertEquals("Vandenberg", l.siteLabel)
        assertEquals("Space Launch Complex 4E", l.padName)
        assertEquals("SpaceX", l.provider)
        assertEquals("Go", l.statusAbbrev)
        assertTrue(l.isGo)
        assertTrue(l.netMillis > 0)
        // the LL2 slug keys the Space Launch Now event page
        assertEquals("falcon-9-block-5-starlink-15-15", l.slug)
        assertEquals(
            "https://spacelaunchnow.me/launch/falcon-9-block-5-starlink-15-15/",
            l.pageUrl)
    }

    @Test
    fun launchUrlFallsBackToProviderPage() {
        // cached payloads predating the slug field still get a link —
        // the provider's own launch manifest
        fun launchFor(provider: String) = LaunchLibrary.parse(
            """{"results":[{"id":"x","name":"R | M",
                "net":"2027-01-01T00:00:00Z","status":{"abbrev":"Go"},
                "pad":{"name":"P","location":{"id":12,"name":"Cape"}},
                "launch_service_provider":{"name":"$provider"}}]}""",
            json)[0]
        assertEquals("https://www.spacex.com/launches",
            launchFor("SpaceX").pageUrl)
        assertEquals("https://www.ulalaunch.com/",
            launchFor("United Launch Alliance").pageUrl)
        assertEquals("https://www.spaceforce.mil/",
            launchFor("United States Space Force").pageUrl)
        assertNull(launchFor("Mystery Aerospace").pageUrl)
    }

    @Test
    fun siteMappingCoversBothRanges() {
        fun siteFor(id: Int, name: String) = LaunchLibrary.parse(
            """{"results":[{"id":"x","name":"R | M",
                "net":"2027-01-01T00:00:00Z","status":{"abbrev":"TBD"},
                "pad":{"name":"P","location":{"id":$id,"name":"$name"}}}]}""",
            json)[0].site
        assertEquals("vafb", siteFor(11, "Vandenberg SFB"))
        assertEquals("ccafs", siteFor(12, "Cape Canaveral SFS"))
        assertEquals("ksc", siteFor(27, "Kennedy Space Center"))
        // name fallback when the id drifts
        assertEquals("vafb", siteFor(0, "Vandenberg SFB, CA, USA"))
    }

    @Test
    fun malformedRowsAreSkipped() {
        val body = """{"results":[
            {"id":"ok","name":"A | B","net":"2027-01-01T00:00:00Z",
             "status":{"abbrev":"Go"},"pad":{"name":"P",
             "location":{"id":12,"name":"Cape"}}},
            {"id":"bad","name":"no net"},
            {"id":"bad2","net":"2027-01-01T00:00:00Z"}]}"""
        assertEquals(1, LaunchLibrary.parse(body, json).size)
    }

    @Test
    fun kpParseTakesLastRow() {
        val body = """[
            {"time_tag":"2026-10-14T12:00:00","Kp":2.0,"a_running":7,"station_count":8},
            {"time_tag":"2026-10-14T15:00:00","Kp":2.0,"a_running":7,"station_count":8},
            {"time_tag":"2026-10-14T18:00:00","Kp":2.67,"a_running":12,"station_count":8}]"""
        val (kp, obs) = Swpc.parseKp(body, json)!!
        assertEquals(2.67, kp, 0.001)
        assertTrue(obs > 0)
    }

    @Test
    fun gScaleBoundaries() {
        assertEquals("Quiet", Swpc.gScaleOf(0.0))
        assertEquals("Quiet", Swpc.gScaleOf(3.99))
        assertEquals("Unsettled", Swpc.gScaleOf(4.0))
        assertEquals("G1 minor", Swpc.gScaleOf(5.0))
        assertEquals("G2 moderate", Swpc.gScaleOf(6.0))
        assertEquals("G3 strong", Swpc.gScaleOf(7.0))
        assertEquals("G4 severe", Swpc.gScaleOf(8.0))
        assertEquals("G5 extreme", Swpc.gScaleOf(9.0))
    }

    @Test
    fun flareParsingPicksBiggestAndCountsMX() {
        val body = """[
            {"max_class":"C1.6","max_time":"2026-10-08T00:59:00Z"},
            {"max_class":"M6.7","max_time":"2026-10-08T15:48:00Z"},
            {"max_class":"C9.9","max_time":"2026-10-09T01:00:00Z"},
            {"max_class":"X1.2","max_time":"2026-10-10T02:00:00Z"},
            {"max_class":"M1.0","max_time":null}]"""
        val (biggest, mx) = Swpc.parseFlares(body, json)
        assertEquals("X1.2", biggest)
        assertEquals(3, mx)
    }

    @Test
    fun flareRankOrdersAcrossBands() {
        assertTrue(Swpc.flareRank("X1.0") > Swpc.flareRank("M9.9"))
        assertTrue(Swpc.flareRank("M6.4") > Swpc.flareRank("C9.9"))
        assertTrue(Swpc.flareRank("C9.9") > Swpc.flareRank("B2.0"))
        assertTrue(Swpc.flareRank("X10") > Swpc.flareRank("X2"))
    }

    @Test
    fun auroraHintNeedsLatitude() {
        val stormy = SpaceWeather(6.0, "G2 moderate", "M1.0", 1, 6.0, 0L)
        assertNull(stormy.auroraHint(null))
        assertNull(stormy.auroraHint(30.0))
        assertTrue(stormy.auroraHint(47.0)!!.contains("Aurora"))
        val quiet = SpaceWeather(2.0, "Quiet", null, 0, 2.0, 0L)
        assertNull(quiet.auroraHint(60.0))
        val forecasted = SpaceWeather(2.0, "Quiet", null, 0, 5.3, 0L)
        assertTrue(forecasted.auroraHint(50.0)!!.contains("few days"))
    }

    @Test
    fun carringtonBenchmarkOnlyAtExtreme() {
        assertNull(SpaceWeather(6.0, "G2 moderate", null, 0, 6.0, 0L).carringtonNote)
        assertTrue(SpaceWeather(7.5, "G3 strong", null, 0, 7.5, 0L)
            .carringtonNote!!.contains("Carrington"))
        assertTrue(SpaceWeather(9.0, "G5 extreme", null, 0, 9.0, 0L)
            .carringtonNote!!.contains("1859"))
    }
}
