package com.nicetide.tides

import com.nicetide.tides.data.WeatherAlerts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WeatherAlertsTest {

    // ---------- region gates ----------

    @Test
    fun canadaGateCoversLandNotUs() {
        assertTrue(WeatherAlerts.inCanada(44.65, -63.58))   // Halifax
        assertTrue(WeatherAlerts.inCanada(64.20, -83.40))   // Coral Harbour
        assertTrue(WeatherAlerts.inCanada(42.30, -83.00))   // Windsor
        // Portland ME is inside the coarse box — that's fine: the gate is a
        // pre-filter only and ECCC 404s non-Canadian points downstream
        assertTrue(WeatherAlerts.inCanada(43.66, -70.25))
        assertFalse(WeatherAlerts.inCanada(25.79, -80.13))  // Miami
        assertFalse(WeatherAlerts.inCanada(55.75, 37.61))   // Moscow
    }

    @Test
    fun ukGateCoversBritainNotIreland() {
        assertTrue(WeatherAlerts.inUk(51.50, -0.12))   // London
        assertTrue(WeatherAlerts.inUk(60.30, -1.40))   // Shetland
        assertTrue(WeatherAlerts.inUk(54.60, -5.93))   // Belfast
        assertTrue(WeatherAlerts.inUk(49.45, -2.55))   // Guernsey
        assertFalse(WeatherAlerts.inUk(53.35, -6.26))  // Dublin
        assertFalse(WeatherAlerts.inUk(51.90, -8.47))  // Cork
        assertFalse(WeatherAlerts.inUk(48.85, 2.35))   // Paris
    }

    @Test
    fun koreaGateCoversPeninsula() {
        assertTrue(WeatherAlerts.inKorea(37.45, 126.71))  // Incheon
        assertTrue(WeatherAlerts.inKorea(35.10, 129.04))  // Busan
        assertTrue(WeatherAlerts.inKorea(33.25, 126.56))  // Jeju
        assertFalse(WeatherAlerts.inKorea(35.68, 139.69)) // Tokyo
        assertFalse(WeatherAlerts.inKorea(31.23, 121.47)) // Shanghai
    }

    @Test
    fun bomRoutesToStateFeeds() {
        assertEquals(listOf("IDZ00060.warnings_wa.xml"),
            WeatherAlerts.bomFeeds(-31.95, 115.86).map { it.product })      // Perth
        assertEquals(listOf("IDZ00054.warnings_nsw.xml"),
            WeatherAlerts.bomFeeds(-33.87, 151.21).map { it.product })      // Sydney
        assertEquals(listOf("IDZ00056.warnings_qld.xml"),
            WeatherAlerts.bomFeeds(-16.92, 145.77).map { it.product })      // Cairns
        assertEquals(listOf("IDZ00058.warnings_tas.xml"),
            WeatherAlerts.bomFeeds(-42.88, 147.33).map { it.product })      // Hobart
        assertEquals(listOf("IDZ00055.warnings_nt.xml"),
            WeatherAlerts.bomFeeds(-12.46, 130.84).map { it.product })      // Darwin
        assertEquals(listOf("IDZ00054.warnings_nsw.xml"),
            WeatherAlerts.bomFeeds(-35.28, 149.13).map { it.product })      // Canberra
        assertTrue(WeatherAlerts.bomFeeds(40.7, -74.0).isEmpty())           // NYC
    }

    @Test
    fun bomBorderTownCanHitTwoStates() {
        // SA/NSW/VIC tri-border region — more than one state feed is correct
        val feeds = WeatherAlerts.bomFeeds(-34.5, 140.9).map { it.product }
        assertTrue(feeds.size >= 2)
    }

    // ---------- ECCC atom ----------

    private val ECCC_QUIET = """
        <feed><entry>
            <title>No watches or warnings in effect, Halifax</title>
            <link href="https://weather.gc.ca/warnings/report_e.html?ns"/>
            <updated>2026-10-11T08:47:34Z</updated>
            <summary>No watches or warnings in effect.</summary>
        </entry></feed>
    """.trimIndent()

    private val ECCC_ACTIVE = """
        <feed><entry>
            <title>Snowfall warning in effect</title>
            <link href="https://weather.gc.ca/warnings/report_e.html?mb"/>
            <category term="Warnings"/>
            <updated>2026-10-15T13:00:00Z</updated>
            <summary>&lt;p&gt;Snowfall with total amounts of 15 to 25 cm is expected.&lt;/p&gt;</summary>
        </entry></feed>
    """.trimIndent()

    @Test
    fun ecccSkipsQuietSentinel() {
        assertTrue(WeatherAlerts.parseEccc(ECCC_QUIET).isEmpty())
    }

    @Test
    fun ecccParsesActiveWarning() {
        val a = WeatherAlerts.parseEccc(ECCC_ACTIVE).single()
        assertEquals("Snowfall warning", a.event)
        assertEquals("Severe", a.severity)
        assertEquals("ECCC", a.source)
        assertTrue(a.description.contains("15 to 25 cm"))
        assertTrue(a.url.startsWith("https://weather.gc.ca"))
    }

    // ---------- BOM RSS ----------

    private val BOM_FEED = """
        <rss><channel>
        <item>
            <title>16/14:53 EST                  Cancellation of                 Road Weather Alert       </title>
            <link>http://reg.bom.gov.au/qld/warnings/road.shtml</link>
            <pubDate>Fri, 16 Oct 2026 04:53:00 GMT</pubDate>
        </item>
        <item>
            <title>16/16:45 EDT Warning to Sheep Graziers
for Northern Tablelands forecast district</title>
            <link>http://reg.bom.gov.au/nsw/warnings/sheep.shtml</link>
            <pubDate>Fri, 16 Oct 2026 05:45:47 GMT</pubDate>
        </item>
        <item>
            <title>16/10:15 EDT Gale Warning for Macquarie Coast</title>
            <link>http://reg.bom.gov.au/nsw/warnings/marinewind.shtml</link>
            <pubDate>Fri, 16 Oct 2026 00:15:01 GMT</pubDate>
        </item>
        </channel></rss>
    """.trimIndent()

    @Test
    fun bomCleansTitleAndExtractsArea() {
        val list = WeatherAlerts.parseBomItems(BOM_FEED)
        assertEquals(2, list.size)
        assertEquals("Warning to Sheep Graziers for Northern Tablelands forecast district",
            list[0].event)
        assertEquals("Northern Tablelands", list[0].areaDesc)
        assertEquals("BOM", list[0].source)
        assertTrue(list[1].event.startsWith("Gale Warning"))
    }

    // ---------- KMA index ----------

    private val KMA_INDEX = """
        <rss><channel>
        <item>
            <title>W2610062(Thu, 15 Oct 2026 08:00:00 GMT), Wind and Waves Clear(WWL), No. 62</title>
            <link>https://www.weather.go.kr/w/repositary/xml/wrn/xml/KR.W2610062_WWL_62_EN.xml</link>
        </item>
        <item>
            <title>W2610061(Thu, 15 Oct 2026 04:00:00 GMT), Wind and Waves Watch(WWA), No. 61</title>
            <link>https://www.weather.go.kr/w/repositary/xml/wrn/xml/KR.W2610061_WWA_61_EN.xml</link>
        </item>
        <item>
            <title>W2610044(Wed, 14 Oct 2026 19:30:00 GMT), Strong Wind Watch(SWA), No. 44</title>
            <link>https://www.weather.go.kr/w/repositary/xml/wrn/xml/KR.W2610044_SWA_44_EN.xml</link>
        </item>
        </channel></rss>
    """.trimIndent()

    @Test
    fun kmaIndexSkipsCancellations() {
        val links = WeatherAlerts.kmaIndexLinks(KMA_INDEX)
        assertEquals(2, links.size)
        assertTrue(links.all { it.contains("_EN.xml") })
        assertFalse(links.any { it.contains("WWL") })
    }

    // ---------- CAP parsing + polygons ----------

    // Real shape from KR.W2610061 (KMA Wind Wave Advisory), polygons intact
    private val KMA_CAP = """
        <alert>
          <identifier>KR.W2610061_202610151300_WWA_61_EN</identifier>
          <sender>webmasterkma@korea.kr</sender>
          <sent>2026-10-15T13:00:00+09:00</sent>
          <info>
            <language>en-US</language>
            <category>Met</category>
            <event>Wind Wave Advisory</event>
            <urgency>Future</urgency>
            <severity>Moderate</severity>
            <certainty>Observed</certainty>
            <onset>2026-10-15T15:00:00+09:00</onset>
            <expires>2030-01-01T00:00:00+09:00</expires>
            <headline>KMA Wind Wave Advisory</headline>
            <description>(1) Wind Wave Advisory Announcement : Wind of 14m/s or more sustains for over 3 hours at sea</description>
            <web>https://www.kma.go.kr/neng/forecast/warning.do</web>
            <area>
              <areaDesc>Outer offshore waters of the mid-West Sea</areaDesc>
              <polygon>36.0,125.0 36.0,122.713783 38.0,122.728455 38.0,124.0 36.0,125.0</polygon>
            </area>
            <area>
              <areaDesc>Inner offshore waters of the mid-West Sea</areaDesc>
              <polygon>36.00001,126.27406 36.0,125.0 38.0,124.0 38.0,124.667873 37.983849,124.667873 37.961389,124.746667 37.8425,124.728889 37.779167,124.772223 37.036389,125.975 36.664723,125.855 36.317771,126.168884 36.283056,126.193056 36.00001,126.27406</polygon>
            </area>
          </info>
        </alert>
    """.trimIndent()

    @Test
    fun capMatchesPointInsidePolygon() {
        // 37.0,125.5 sits inside the inner-offshore polygon
        val a = WeatherAlerts.parseCap(KMA_CAP, 37.0, 125.5, "KMA", "")
        assertNotNull(a)
        assertEquals("Wind Wave Advisory", a!!.event)
        assertEquals("Moderate", a.severity)
        assertTrue(a.areaDesc.contains("mid-West Sea"))
        assertTrue(a.onsetMillis > 0)
    }

    @Test
    fun capRejectsPointOutsideAllPolygons() {
        // Busan is far from the West Sea zones
        assertNull(WeatherAlerts.parseCap(KMA_CAP, 35.1, 129.0, "KMA", ""))
    }

    @Test
    fun capDropsExpiredAlerts() {
        val expired = KMA_CAP.replace(
            "<expires>2030-01-01T00:00:00+09:00</expires>",
            "<expires>2001-01-01T00:00:00+09:00</expires>")
        assertNull(WeatherAlerts.parseCap(expired, 37.0, 125.5, "KMA", ""))
    }

    @Test
    fun capIncludesWhenNoPolygonsPublished() {
        val cap = """
            <alert><info><language>en-US</language>
            <event>Severe weather warning</event><severity>Severe</severity>
            <area><areaDesc>South East England</areaDesc></area>
            </info></alert>
        """.trimIndent()
        assertNotNull(WeatherAlerts.parseCap(cap, 51.5, -0.5, "Met Office", ""))
    }

    @Test
    fun pointInPolygonMath() {
        val sq = "0.0,0.0 0.0,10.0 10.0,10.0 10.0,0.0 0.0,0.0"
        assertTrue(WeatherAlerts.pointInPolygon(5.0, 5.0, sq))
        assertFalse(WeatherAlerts.pointInPolygon(15.0, 5.0, sq))
        assertFalse(WeatherAlerts.pointInPolygon(-1.0, -1.0, sq))
        // concave polygon: point in the notch is outside
        val concave = "0.0,0.0 0.0,10.0 5.0,10.0 5.0,5.0 10.0,5.0 10.0,0.0 0.0,0.0"
        assertFalse(WeatherAlerts.pointInPolygon(7.5, 7.5, concave))
        assertTrue(WeatherAlerts.pointInPolygon(2.5, 7.5, concave))
    }

    // ---------- Meteoalarm links ----------

    @Test
    fun meteoalarmPicksXmlLinks() {
        val feed = """
            <feed>
            <entry>
                <title>Yellow wind warning</title>
                <link href="https://meteoalarm.org/en/uk/abc"/>
                <link href="https://feeds.meteoalarm.org/api/v1/cap/abc.xml"/>
            </entry>
            <entry>
                <title>Orange rain warning</title>
                <link href="https://feeds.meteoalarm.org/api/v1/cap/def.xml"/>
            </entry>
            </feed>
        """.trimIndent()
        val links = WeatherAlerts.meteoalarmCapLinks(feed)
        assertEquals(listOf(
            "https://feeds.meteoalarm.org/api/v1/cap/abc.xml",
            "https://feeds.meteoalarm.org/api/v1/cap/def.xml"), links)
    }
}
