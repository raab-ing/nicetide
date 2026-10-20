package com.nicetide.tides

import com.nicetide.tides.data.MapTiles
import com.nicetide.tides.data.SolarMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class MapTilesTest {

    @Test fun `wrapTile wraps tile indices into the world`() {
        assertEquals(0, MapTiles.wrapTile(128, 128))
        assertEquals(127, MapTiles.wrapTile(-1, 128))
        assertEquals(3, MapTiles.wrapTile(-125, 128))
        assertEquals(5, MapTiles.wrapTile(5, 128))
        assertEquals(0, MapTiles.wrapTile(0, 128))
    }

    @Test fun `clampViewportCenter keeps the viewport inside the world`() {
        val world = 128f
        // normal case — center stops half a viewport from each edge
        assertEquals(10f, MapTiles.clampViewportCenter(2f, 10f, world))
        assertEquals(118f, MapTiles.clampViewportCenter(126f, 10f, world))
        assertEquals(64f, MapTiles.clampViewportCenter(64f, 10f, world))
    }

    @Test fun `clampViewportCenter centers when the view spans the world`() {
        // a view taller than the world locks to the world midpoint
        assertEquals(64f, MapTiles.clampViewportCenter(20f, 70f, 128f))
        assertEquals(64f, MapTiles.clampViewportCenter(110f, 70f, 128f))
    }

    @Test fun `sun altitude track is continuous across the day`() {
        // the ArcChart premise — real altitude crosses the horizon smoothly:
        // below at midnight, above near noon on a normal day (Peñasco)
        val lat = 31.33; val lon = -113.53
        val day0 = LocalDate.of(2026, 10, 20)
            .atStartOfDay(ZoneOffset.ofHours(-7)).toInstant().toEpochMilli()
        val midnight = SolarMath.sunAltAz(day0, lat, lon).first
        val noon = SolarMath.sunAltAz(day0 + 12 * 3600_000L, lat, lon).first
        assertTrue(midnight < 0.0)
        assertTrue(noon > 0.0)
    }

    @Test fun `moon altitude sampler returns sane degrees`() {
        val lat = 31.33; val lon = -113.53
        val t = LocalDate.of(2026, 10, 20)
            .atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
        val (alt, az) = SolarMath.moonAltAz(t, lat, lon)
        assertTrue(alt in -90.0..90.0)
        assertTrue(az in 0.0..360.0)
    }
}
