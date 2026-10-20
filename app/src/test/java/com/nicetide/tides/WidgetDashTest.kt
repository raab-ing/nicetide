package com.nicetide.tides

import com.nicetide.tides.data.TideData
import com.nicetide.tides.data.WeatherReport
import com.nicetide.tides.widget.DashBitmap
import com.nicetide.tides.widget.WidgetConfig
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

/**
 * Dashboard-widget catalogue and rendering-logic tests. The bitmap itself
 * needs Android's Canvas, so these cover the parts that are pure logic:
 * catalogue integrity, field extraction, and config persistence.
 */
class WidgetDashTest {

    private fun ctx(
        weather: WeatherReport? = null,
        extra: DashBitmap.Extra = DashBitmap.Extra(),
        config: WidgetConfig = WidgetConfig(),
    ) = DashBitmap.Ctx(
        data = TideData(
            locationSlug = "test", locationName = "Test Bay",
            utcOffsetHours = -7.0, fetchedAt = 1_700_000_000_000L,
            days = emptyList()),
        weather = weather,
        extra = extra,
        w = 1100, h = 550,
        units = "ft", timeFormat = "12", offset = ZoneId.of("UTC-7"),
        windUnit = "kn", tempUnit = "f", distUnit = "mi",
        pressureUnit = "inhg",
        config = config,
        now = 1_700_000_000_000L,
        stale = false)

    private fun weather() = WeatherReport(
        fetchedAt = 1_700_000_000_000L,
        airTempC = 18.0, windKmh = 22.0, windDirDeg = 310.0,
        gustKmh = 33.0, cloudCover = 45, precipMm = 0.0,
        waterTempC = 15.0, waveHeightM = 1.2, waveDirDeg = 280.0,
        wavePeriodS = 9.0, swellHeightM = 0.9, swellDirDeg = 275.0,
        hourly = emptyList(), grid = emptyList())

    // ---------- catalogue integrity ----------

    @Test
    fun everyTemplateHasADisplayName() {
        assertEquals(DashBitmap.TEMPLATES.keys, DashBitmap.TEMPLATE_NAMES.keys)
    }

    @Test
    fun everyTemplateFieldIsInDashFields() {
        DashBitmap.TEMPLATES.forEach { (t, fields) ->
            fields.forEach { f ->
                assertTrue("template '$t' uses unknown field '$f'",
                    f in WidgetConfig.DASH_FIELDS)
            }
        }
    }

    @Test
    fun defaultCustomFieldsAreValid() {
        WidgetConfig.DEFAULT_CUSTOM_FIELDS.forEach {
            assertTrue(it in WidgetConfig.DASH_FIELDS)
        }
    }

    @Test
    fun chartVarsAreDistinct() {
        assertEquals(WidgetConfig.CHART_VARS.size,
            WidgetConfig.CHART_VARS.keys.toSet().size)
    }

    // ---------- field extraction ----------

    @Test
    fun missingWeatherRendersDashNotFakeData() {
        val x = ctx(weather = null)
        assertEquals("—", DashBitmap.cellValue("air", x).value)
        assertEquals("—", DashBitmap.cellValue("sea", x).value)
        assertEquals("—", DashBitmap.cellValue("wind", x).value)
        assertEquals("—", DashBitmap.cellValue("uv", x).value)
    }

    @Test
    fun airCellUsesRealTemperature() {
        val x = ctx(weather = weather())
        val cell = DashBitmap.cellValue("air", x)
        assertTrue(cell.value.contains("64")) // 18°C → 64°F
        assertTrue(cell.value.contains("°") || cell.value.contains("F"))
    }

    @Test
    fun windCellShowsDirectionAndGusts() {
        val x = ctx(weather = weather())
        val sub = DashBitmap.cellValue("wind", x).sub
        assertTrue(sub.contains("NW"))
        assertTrue(sub.contains("gusts"))
    }

    @Test
    fun quakeCellReportsQuietWhenEmpty() {
        val x = ctx(extra = DashBitmap.Extra(quakes = emptyList()))
        assertEquals("None", DashBitmap.cellValue("quake", x).value)
    }

    @Test
    fun unknownFieldRendersDash() {
        val cell = DashBitmap.cellValue("bogus", ctx())
        assertEquals("—", cell.value)
    }

    @Test
    fun noTideEventsYieldsDashCountdown() {
        val x = ctx()
        assertEquals("—", DashBitmap.cellValue("tide", x).value)
        assertEquals("—", DashBitmap.cellValue("nexttide", x).value)
    }

    // ---------- per-instance config persistence ----------

    @Test
    fun configRoundTripsNewFields() {
        val json = Json { ignoreUnknownKeys = true }
        val cfg = WidgetConfig(
            fields = listOf("tide", "moon", "quake"),
            chartVar = "swell", rangeH = 72)
        val back = json.decodeFromString(
            WidgetConfig.serializer(),
            json.encodeToString(WidgetConfig.serializer(), cfg))
        assertEquals(listOf("tide", "moon", "quake"), back.fields)
        assertEquals("swell", back.chartVar)
        assertEquals(72, back.rangeH)
    }

    @Test
    fun oldConfigsWithoutNewFieldsStillDecode() {
        val json = Json { ignoreUnknownKeys = true }
        val back = json.decodeFromString(
            WidgetConfig.serializer(),
            """{"locationSlug":"x","theme":"midnight"}""")
        assertEquals(WidgetConfig.DEFAULT.fields, back.fields)
        assertEquals("temp", back.chartVar)
        assertEquals(24, back.rangeH)
    }

    // ---------- size-tier classifier ----------

    @Test
    fun stripTierOnShortBody() {
        // 4×1 launcher slice: 1100px wide × ~250px body at 2.6 px/dp
        assertEquals(DashBitmap.Tier.STRIP,
            DashBitmap.tierOf(1100f, 250f, 2.6f))
        assertEquals(DashBitmap.Tier.STRIP,
            DashBitmap.tierOf(500f, 200f, 2.6f))
    }

    @Test
    fun wideTierOnLandscape() {
        assertEquals(DashBitmap.Tier.WIDE,
            DashBitmap.tierOf(1100f, 460f, 2.6f))
        assertEquals(DashBitmap.Tier.WIDE,
            DashBitmap.tierOf(1400f, 460f, 2.6f))
    }

    @Test
    fun squareAndTallOnPortraitShapes() {
        assertEquals(DashBitmap.Tier.SQUARE,
            DashBitmap.tierOf(700f, 700f, 2.6f))
        assertEquals(DashBitmap.Tier.TALL,
            DashBitmap.tierOf(500f, 800f, 2.6f))
    }

    // ---------- countdown text ----------

    @Test
    fun countdownTextIsNeverAmbiguousWithClockTime() {
        assertEquals("4h 25m", DashBitmap.cdText(4 * 3600_000L + 25 * 60_000L))
        assertEquals("12h 05m",
            DashBitmap.cdText(12 * 3600_000L + 5 * 60_000L))
        assertEquals("45m", DashBitmap.cdText(45 * 60_000L))
        assertEquals("1m", DashBitmap.cdText(30_000L)) // <1min floors at 1m
    }

    // ---------- cell icons ----------

    @Test
    fun keyCellsCarryIcons() {
        val x = ctx(weather = weather())
        assertEquals("cond", DashBitmap.cellValue("air", x).icon)
        assertEquals("wind", DashBitmap.cellValue("wind", x).icon)
        assertEquals("rain", DashBitmap.cellValue("rain", x).icon)
        assertEquals("moon", DashBitmap.cellValue("moon", x).icon)
        assertEquals("quake", DashBitmap.cellValue("quake", x).icon)
        assertEquals("launch", DashBitmap.cellValue("launch", x).icon)
    }

    @Test
    fun tideIconFollowsRising() {
        // no events → rising=false path → tidedn
        assertEquals("tidedn", DashBitmap.cellValue("tide", ctx()).icon)
    }

    @Test
    fun weatherPresetHasNoDuplicateFeelsCell() {
        val fields = DashBitmap.TEMPLATES.getValue("weather")
        assertTrue("weather preset dropped the duplicated feels cell",
            "feels" !in fields)
        // 'feels' stays a valid custom field — dedupe is a preset choice
        assertTrue("feels" in WidgetConfig.DASH_FIELDS)
    }
}
