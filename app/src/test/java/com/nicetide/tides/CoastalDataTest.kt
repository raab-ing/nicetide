package com.nicetide.tides

import com.nicetide.tides.data.Insights
import com.nicetide.tides.data.Nhc
import com.nicetide.tides.data.Storm
import com.nicetide.tides.data.WeatherHour
import com.nicetide.tides.data.WeatherReport
import com.nicetide.tides.ui.Format
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

class CoastalDataTest {

    private fun storm(id: String, windKt: Int = 34, lat: Double = 20.0,
        lon: Double = -107.0, watches: Boolean = false) = Storm(
        id = id, name = "Test", classification = "TS", windKt = windKt,
        pressureMb = 1000, lat = lat, lon = lon, moveDirDeg = 270,
        moveSpeedMph = 5, basin = id.take(2), advisoryNum = "1",
        updatedMillis = 0, advisoryUrl = "", hasWatches = watches)

    // ---- basin + relevance ----

    @Test
    fun basinAssignmentIsHonest() {
        // Puerto Peñasco (Gulf of California) is East Pacific
        assertEquals("ep", Nhc.basinFor(-113.5))
        // Miami is Atlantic
        assertEquals("al", Nhc.basinFor(-80.2))
        // Tokyo is W Pacific — JTWC's basin now that the feeds are unioned
        assertEquals("wp", Nhc.basinFor(139.7))
        // off Sri Lanka — JTWC's North Indian basin
        assertEquals("io", Nhc.basinFor(82.0))
    }

    @Test
    fun relevantKeepsBasinStormsWithinLongRange() {
        // EPac storm ~1,700 km from Puerto Peñasco — own basin, inside 2,000 km
        val farEp = storm("ep99", lat = 20.0, lon = -102.0)
        val rel = Nhc.relevant(31.3, -113.5, listOf(farEp))
        assertTrue(rel.any { it.id == "ep99" })
    }

    @Test
    fun relevantKeepsNearbyCrossBasinStorms() {
        // Honduras Caribbean shore is "al"; an EPac storm ~550 km off its
        // Pacific coast is close enough that the basin line doesn't matter
        val nearEp = storm("ep88", lat = 13.5, lon = -91.5)
        val rel = Nhc.relevant(15.8, -87.0, listOf(nearEp))
        assertTrue(rel.any { it.id == "ep88" })
    }

    @Test
    fun relevantDropsFarCrossBasinStorms() {
        // Gulf storm ~2,400 km from Puerto Peñasco — cross-basin, past 1,500 km
        val midAl = storm("al01", lat = 25.0, lon = -90.0)
        assertTrue(Nhc.relevant(31.3, -113.5, listOf(midAl)).isEmpty())
        // deep Atlantic is even further
        val farAl = storm("al02", lat = 12.0, lon = -45.0)
        assertTrue(Nhc.relevant(31.3, -113.5, listOf(farAl)).isEmpty())
    }

    @Test
    fun relevantCapsSameBasinAtVeryLongRange() {
        // a storm beyond ~2,000 km isn't actionable even in your own basin
        val deepAl = storm("al03", lat = 12.0, lon = -45.0)  // ~4,500 km off
        assertTrue(Nhc.relevant(15.8, -87.0, listOf(deepAl)).isEmpty())
        // a Caribbean hurricane ~1,500 km out is still Miami's business
        val carib = storm("al04", lat = 16.0, lon = -70.0)
        assertTrue(Nhc.relevant(25.8, -80.2, listOf(carib))
            .any { it.id == "al04" })
        // but the same hurricane ~2,600 km out is context, not threat
        val farCarib = storm("al05", lat = 12.0, lon = -60.0)
        assertTrue(Nhc.relevant(25.8, -80.2, listOf(farCarib)).isEmpty())
    }

    @Test
    fun relevantSortsNearestFirst() {
        val near = storm("ep01", lat = 28.0, lon = -112.0)
        val far = storm("ep02", lat = 15.0, lon = -95.0)
        val rel = Nhc.relevant(31.3, -113.5, listOf(far, near))
        assertEquals("ep01", rel.first().id)
    }

    // ---- storm labels ----

    @Test
    fun hurricaneCategoriesFollowSaffirSimpson() {
        assertEquals("Category 1 hurricane",
            storm("ep01", windKt = 80).copy(classification = "HU").label)
        assertEquals("Category 5 hurricane",
            storm("ep01", windKt = 140).copy(classification = "HU").label)
        assertEquals("Tropical storm",
            storm("ep01", windKt = 50).label)
        assertTrue(storm("ep01", windKt = 70)
            .copy(classification = "HU").isMajor.not())
        assertTrue(storm("ep01", windKt = 96)
            .copy(classification = "HU").isMajor)
        assertTrue(storm("ep01", windKt = 50, watches = true).isMajor)
    }

    // ---- distance formatting ----

    @Test
    fun distancesFollowTheHeightUnitPref() {
        assertEquals("621 mi", Format.distance(1000.0, "ft"))
        assertEquals("1 km", Format.distance(1.0, "m"))
    }

    // ---- outlook insights ----

    private fun report(hours: List<WeatherHour>, waveNow: Double? = null,
        windNow: Double? = null) = WeatherReport(
        fetchedAt = 0,
        airTempC = null, windKmh = windNow, windDirDeg = null,
        gustKmh = null, cloudCover = null, precipMm = null,
        waterTempC = null, waveHeightM = waveNow, waveDirDeg = null,
        wavePeriodS = null, swellHeightM = null, swellDirDeg = null,
        hourly = hours, grid = emptyList())

    @Test
    fun outlookIsSilentOnAFlatDay() {
        val now = System.currentTimeMillis()
        val hours = (0..23).map { i ->
            WeatherHour(now + i * 3600_000L, 15.0, null, null, 1.0) }
        assertNull(Insights.outlook(report(hours, waveNow = 1.0, windNow = 15.0),
            now, ZoneOffset.UTC, "24", "m", "kmh"))
    }

    @Test
    fun outlookCallsBuildingWaves() {
        val now = System.currentTimeMillis()
        val hours = (0..23).map { i ->
            WeatherHour(now + i * 3600_000L, 15.0, null, null,
                1.0 + i * 0.2) }
        val line = Insights.outlook(report(hours, waveNow = 1.0, windNow = 15.0),
            now, ZoneOffset.UTC, "24", "m", "kmh")
        assertTrue(line!!.contains("waves build"))
    }

    @Test
    fun outlookCallsRainOnset() {
        val now = System.currentTimeMillis()
        val hours = (0..23).map { i ->
            WeatherHour(now + i * 3600_000L, 15.0, null, null, 1.0,
                precipProbPct = if (i == 6) 70 else 10) }
        val line = Insights.outlook(report(hours, waveNow = 1.0, windNow = 15.0),
            now, ZoneOffset.UTC, "24", "m", "kmh")
        assertTrue(line!!.contains("rain likely"))
    }

    // ---- NHC forecast track (TCM advisory parsing) ----

    @Test
    fun parseTrackReadsForecastAndOutlookPositions() {
        // issued Oct 13 15:00Z — the 14/0000Z valid rolls cleanly inside the
        // same month; outlook lines mark day-4/5 uncertainty
        val issued = java.time.Instant.parse("2026-10-13T15:00:00Z")
            .toEpochMilli()
        val tcm = """
            FORECAST VALID 14/0000Z 20.3N 107.6W
            MAX WIND  80 KT...GUSTS 100 KT.
            64 KT... 10NE  10SE  10SW  10NW.

            FORECAST VALID 14/1200Z 20.3N 107.8W
            MAX WIND  80 KT...GUSTS 100 KT.

            EXTENDED OUTLOOK. NOTE...ERRORS FOR TRACK HAVE AVERAGED NEAR 100 NM

            OUTLOOK VALID 16/1200Z 22.8N 108.2W
            MAX WIND  70 KT...GUSTS  85 KT.
        """.trimIndent()
        val pts = Nhc.parseTrack(tcm, issued)
        assertEquals(3, pts.size)
        assertEquals(20.3, pts[0].lat, 0.01)
        assertEquals(-107.6, pts[0].lon, 0.01)
        assertEquals(80, pts[0].windKt)
        assertTrue(!pts[0].outlook && !pts[1].outlook)
        assertTrue(pts[2].outlook)
        assertEquals(70, pts[2].windKt)
        // 14/0000Z on Oct 13 issuance → Oct 14
        assertEquals(java.time.Instant.parse("2026-10-14T00:00:00Z")
            .toEpochMilli(), pts[0].validMillis)
    }

    @Test
    fun parseTrackRollsAcrossAMonthBoundary() {
        // advisory issued Oct 30 forecasting Nov 1 — day-of-month wraps
        val issued = java.time.Instant.parse("2026-10-30T09:00:00Z")
            .toEpochMilli()
        val tcm = """
            FORECAST VALID 30/1800Z 25.0N 60.0W
            MAX WIND  90 KT...GUSTS 110 KT.

            FORECAST VALID 01/0600Z 26.5N 62.0W
            MAX WIND  85 KT...GUSTS 105 KT.
        """.trimIndent()
        val pts = Nhc.parseTrack(tcm, issued)
        assertEquals(2, pts.size)
        assertEquals(java.time.Instant.parse("2026-11-01T06:00:00Z")
            .toEpochMilli(), pts[1].validMillis)
    }

    @Test
    fun parseTrackHandlesSouthernAndWesternSigns() {
        val issued = java.time.Instant.parse("2026-10-13T15:00:00Z")
            .toEpochMilli()
        val pts = Nhc.parseTrack(
            "FORECAST VALID 14/0000Z 12.5S 160.3E\nMAX WIND  45 KT...GUSTS 55 KT.",
            issued)
        assertEquals(-12.5, pts[0].lat, 0.01)
        assertEquals(160.3, pts[0].lon, 0.01)
    }

    // ---- SkyEvents ----

    @Test
    fun nextFullMoonIsNamedAndDated() {
        // from mid-October 2026 the next full moon lands late October —
        // Hunter's Moon territory by the almanac
        val e = com.nicetide.tides.data.SkyEvents
            .nextFullMoon(java.time.LocalDate.of(2026, 10, 13))!!
        assertTrue(e.date.isAfter(java.time.LocalDate.of(2026, 10, 13)))
        assertTrue(e.date.isBefore(java.time.LocalDate.of(2026, 11, 15)))
        assertTrue(e.name.endsWith("Moon"))
    }

    @Test
    fun nextEclipsesComeFromTheNasaCanon() {
        val list = com.nicetide.tides.data.SkyEvents
            .nextEclipses(java.time.LocalDate.of(2026, 10, 13))
        // first after mid-Oct 2026 is the Feb 6, 2027 annular solar
        assertEquals(java.time.LocalDate.of(2027, 2, 6), list.first().date)
        assertTrue(list.first().name.contains("solar", true))
    }

    @Test
    fun nextShowerRollsAcrossTheYearBoundary() {
        val e = com.nicetide.tides.data.SkyEvents
            .nextShower(java.time.LocalDate.of(2026, 12, 25))!!
        // nothing left in late Dec → the Quadrantids open January
        assertEquals("Quadrantids", e.name)
        assertEquals(java.time.LocalDate.of(2027, 1, 4), e.date)
    }
}
