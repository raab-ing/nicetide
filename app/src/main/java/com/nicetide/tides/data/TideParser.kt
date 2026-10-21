package com.nicetide.tides.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.util.Locale

/**
 * Parses tide-forecast.com pages.
 *
 *  - `/locations/<slug>/tides/latest` → today + ~30 days of high/low tides,
 *    sun/moon times, and the 3-hourly weather forecast embedded in the page.
 *  - `/countries`                    → country list
 *  - `/countries/<name>`             → location list for that country
 */
object TideParser {

    private val timeFmt: DateTimeFormatter =
        DateTimeFormatterBuilder().parseCaseInsensitive()
            .appendPattern("h:mm a").toFormatter(Locale.US)
    private val sunMoonFmt: DateTimeFormatter =
        DateTimeFormatterBuilder().parseCaseInsensitive()
            .appendPattern("h:mma").toFormatter(Locale.US)
    private val dayDateFmt: DateTimeFormatter =
        DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", Locale.US)

    private val utcOffsetRe = Regex("""UTC\s*([+-]?\d+(?:\.\d+)?)\s*hrs""")
    private val fullDateRe = Regex("""\d{1,2}\s+[A-Za-z]+\s+\d{4}""")
    private val shortDateFmt: DateTimeFormatter =
        DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.US)

    // the catalog/page glues a comma-grouped population ("Horta 6,572") or
    // a bare numeric id onto some place names — real coastal names never
    // end in a grouped number, so the tail is safe to drop
    private val trailingId = Regex("""\s+\d{1,3}(,\d{3})+$|\s+\(?\d{4,}\)?$""")
    internal fun cleanPlaceName(name: String): String =
        name.replace(trailingId, "").trim().ifBlank { name.trim() }

    // ---------------------------------------------------------------
    // Tide page
    // ---------------------------------------------------------------

    fun parseTides(html: String, slug: String, fetchedAt: Long = System.currentTimeMillis()): TideData {
        val doc = Jsoup.parse(html)

        val offsetHours = doc.selectFirst(".tide-table-header__subtitle")
            ?.text()
            ?.let { utcOffsetRe.find(it)?.groupValues?.get(1)?.toDoubleOrNull() }
            ?: 0.0
        val offset = ZoneOffset.ofTotalSeconds((offsetHours * 3600).toInt())

        val locationName = (doc.selectFirst(".tide-header__title")?.text()
            ?.removePrefix("Today's tide times for ")?.trim()
            ?: doc.selectFirst("h1.title")?.text()
                ?.removePrefix("Tide Times for ")?.trim()
            ?: slug).let(::cleanPlaceName)

        val days = mutableListOf<DayTides>()

        // "Today" table in the page header
        val todayTable = doc.selectFirst(".tide-header-today table.tide-day-tides")
        if (todayTable != null) {
            val year = doc.selectFirst(".tide-header-summary")?.text()
                ?.let { fullDateRe.find(it)?.value?.split(" ")?.lastOrNull()?.toIntOrNull() }
            val events = parseTideTable(todayTable, offset, year)
            val summary = doc.selectFirst(".tide-header-summary")?.text().orEmpty()
            val date = events.firstOrNull()?.let {
                LocalDateTime.ofEpochSecond(it.epochMillis / 1000, 0, offset).toLocalDate()
            }
            if (date != null) {
                days += DayTides(
                    date = date.toString(),
                    events = events,
                    sunrise = parseSunMoonSummary(summary, "Sunrise", date, offset),
                    sunset = parseSunMoonSummary(summary, "Sunset", date, offset),
                )
            }
        }

        // Future days
        for (dayDiv in doc.select("div.tide-day")) {
            val dateText = dayDiv.selectFirst(".tide-day__date")?.text() ?: continue
            val dateStr = dateText.substringAfter(":").trim()
            val date = runCatching { LocalDate.parse(dateStr, dayDateFmt) }.getOrNull() ?: continue
            val table = dayDiv.selectFirst("table.tide-day-tides") ?: continue
            val events = parseTideTable(table, offset, date.year)

            var sunrise: Long? = null
            var sunset: Long? = null
            var moonrise: Long? = null
            var moonset: Long? = null
            for (cell in dayDiv.select(".tide-day__sun-moon-cell")) {
                val t = cell.text()
                val v = t.substringAfter(":").trim()
                val time = runCatching { LocalTime.parse(v, sunMoonFmt) }.getOrNull() ?: continue
                val millis = LocalDateTime.of(date, time).toInstant(offset).toEpochMilli()
                when {
                    t.startsWith("Sunrise") -> sunrise = millis
                    t.startsWith("Sunset") -> sunset = millis
                    t.startsWith("Moonrise") -> moonrise = millis
                    t.startsWith("Moonset") -> moonset = millis
                }
            }
            days += DayTides(date.toString(), events, sunrise, sunset, moonrise, moonset, null, null)
        }

        // Merge daily moon phase/illumination/rise/set from the wide 30-day
        // table — cells align positionally under th.tide-table__day columns.
        attachMoonData(doc, days, offset)

        // station coordinates — embedded as "lat":"x","lng":"y" in the page
        val lat = findCoord(html, "lat")?.toDoubleOrNull()
        val lon = findCoord(html, "lng")?.toDoubleOrNull()

        return TideData(
            locationSlug = slug,
            locationName = locationName,
            utcOffsetHours = offsetHours,
            fetchedAt = fetchedAt,
            days = days.sortedBy { it.date },
            weather = parseWeather(doc),
            latitude = lat,
            longitude = lon,
        )
    }

    /** `"lat":"31.30"` / `"lng":"-113.38"` inside the page's JSON blobs. */
    private fun findCoord(html: String, key: String): String? =
        Regex(""""$key"\s*:\s*"?(-?\d+\.?\d*)"?""").find(html)?.groupValues?.get(1)

    private val moonAriaRe = Regex(
        """(\d+)%\s*illuminated,\s*Moon age\s+(\d+)\s*days?,\s*(.*)""",
        RegexOption.IGNORE_CASE)
    private val moonTimeRe = Regex("""\b\d{1,2}:\d{2}\s*[AP]M\b""", RegexOption.IGNORE_CASE)

    /**
     * The 30-day table's `th.tide-table__day` headers carry `data-date` and
     * `colspan`, so every moon cell maps to a calendar day by column position.
     * A cell's phase comes from the svg aria-label; rise/set times are the
     * direct-child `div`s — today splits them across icon-tagged cells
     * (`moonrise-*.svg` / `moonset-*.svg`), while other days pack them into
     * one cell in label order: set first, rise second.
     */
    private fun attachMoonData(doc: Document, days: MutableList<DayTides>, offset: ZoneOffset) {
        val table = doc.selectFirst("table.tide-table__table") ?: return
        val headRow = table.select("tr").firstOrNull {
            it.select("th.tide-table__day").isNotEmpty()
        } ?: return
        val colDates = mutableListOf<String>()
        for (th in headRow.select("th.tide-table__day")) {
            val date = th.attr("data-date").takeIf { it.isNotBlank() } ?: continue
            repeat(th.attr("colspan").toIntOrNull() ?: 1) { colDates += date }
        }
        if (colDates.isEmpty()) return
        val moonRow = table.select("tr").firstOrNull {
            it.select("td.tide-table__part--moon").isNotEmpty()
        } ?: return

        var col = 0
        for (td in moonRow.children().filter { it.tagName() == "td" }) {
            val date = colDates.getOrNull(col)
            col += td.attr("colspan").toIntOrNull() ?: 1
            if (date == null || !td.hasClass("tide-table__part--moon") ||
                td.hasClass("tide-table__part--empty")) continue
            val idx = days.indexOfFirst { it.date == date }
            if (idx < 0) continue
            var day = days[idx]

            // phase + illumination
            td.selectFirst("svg[aria-label]")?.attr("aria-label")
                ?.let { moonAriaRe.find(it) }?.let { m ->
                    val phase = MoonPhase.fromLabel(m.groupValues[3])
                    val illum = m.groupValues[1].toIntOrNull()?.div(100.0)
                    val age = m.groupValues[2].toIntOrNull()
                    day = day.copy(
                        moonPhase = phase ?: day.moonPhase,
                        moonIllumination = illum ?: day.moonIllumination,
                        moonAgeDays = age ?: day.moonAgeDays,
                    )
                }

            // rise/set clock times — direct-child divs only
            val times = td.children().filter { it.tagName() == "div" }
                .mapNotNull { d ->
                    val t = d.ownText().trim()
                    if (moonTimeRe.matches(t))
                        runCatching { LocalTime.parse(t, sunMoonFmt) }.getOrNull()
                    else null
                }
            val riseIcon = td.selectFirst("img[src*=moonrise]") != null
            val setIcon = td.selectFirst("img[src*=moonset]") != null
            var rise: Long? = null
            var set: Long? = null
            val dateObj = LocalDate.parse(date)
            fun toMillis(t: LocalTime) =
                LocalDateTime.of(dateObj, t).toInstant(offset).toEpochMilli()
            when {
                riseIcon && times.isNotEmpty() -> rise = toMillis(times.last())
                setIcon && times.isNotEmpty() -> set = toMillis(times.last())
                // label order: Set then Rise
                times.size >= 2 -> { set = toMillis(times[0]); rise = toMillis(times[1]) }
            }
            if (rise != null || set != null) {
                day = day.copy(
                    moonrise = day.moonrise ?: rise,
                    moonset = day.moonset ?: set,
                )
            }
            days[idx] = day
        }
    }

    private fun parseTideTable(table: Element, offset: ZoneOffset, yearHint: Int?): List<TideEvent> {
        val events = mutableListOf<TideEvent>()
        for (row in table.select("tr")) {
            val cells = row.select("td")
            if (cells.size < 3) continue
            val type = when {
                cells[0].text().contains("High", true) -> TideType.HIGH
                cells[0].text().contains("Low", true) -> TideType.LOW
                else -> continue
            }
            val timeText = cells[1].selectFirst("b")?.text()?.trim() ?: continue
            val dateText = cells[1].selectFirst(".tide-day-tides__secondary")?.text()
                ?.removePrefix("(")?.removeSuffix(")")?.trim() ?: continue
            // "(Wed 23 September)" → drop weekday, append year
            val datePart = dateText.substringAfter(" ").trim()
            val year = yearHint ?: LocalDate.now().year
            val heightText = cells[2].selectFirst(".js-two-units-length-value__primary")
                ?.text()?.replace("m", "")?.trim() ?: continue

            val time = runCatching { LocalTime.parse(timeText, timeFmt) }.getOrNull() ?: continue
            val date = runCatching {
                LocalDate.parse("$datePart $year", shortDateFmt)
            }.getOrNull() ?: continue
            val height = heightText.toDoubleOrNull() ?: continue

            events += TideEvent(type, LocalDateTime.of(date, time).toInstant(offset).toEpochMilli(), height)
        }
        return events.sortedBy { it.epochMillis }
    }

    private fun parseSunMoonSummary(summary: String, label: String, date: LocalDate, offset: ZoneOffset): Long? {
        val m = Regex("""$label is at\s+(\d{1,2}:\d{2}[ap]m)""", RegexOption.IGNORE_CASE)
            .find(summary) ?: return null
        val time = runCatching { LocalTime.parse(m.groupValues[1], sunMoonFmt) }.getOrNull()
            ?: return null
        return LocalDateTime.of(date, time).toInstant(offset).toEpochMilli()
    }

    private fun parseWeather(doc: Document): List<WeatherPeriod> {
        val el = doc.selectFirst(".live-conditions") ?: return emptyList()
        val firstStart = el.attr("data-first-period-start").toLongOrNull() ?: return emptyList()
        val duration = el.attr("data-period-duration").toLongOrNull() ?: return emptyList()
        val raw = el.attr("data-periods")
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = Json.parseToJsonElement(raw).jsonArray
            arr.mapIndexed { i, el ->
                val o = el.jsonObject
                fun str(key: String) = o[key]?.jsonPrimitive?.content.orEmpty()
                WeatherPeriod(
                    startMillis = (firstStart + i * duration) * 1000,
                    durationSeconds = duration,
                    summary = str("weather_summary"),
                    windSpeedKmh = str("wind_speed").toDoubleOrNull()
                        ?: o["wind_speed"]?.jsonPrimitive?.doubleOrNull,
                    windAngleDeg = o["wind_angle"]?.jsonPrimitive?.doubleOrNull,
                    swellHeightM = str("swell_height").toDoubleOrNull()
                        ?: o["swell_height"]?.jsonPrimitive?.doubleOrNull,
                    swellPeriodS = str("swell_period").toDoubleOrNull()
                        ?: o["swell_period"]?.jsonPrimitive?.doubleOrNull ?: 0.0,
                    swellDirection = str("swell_direction"),
                )
            }
        }.getOrDefault(emptyList())
    }

    // ---------------------------------------------------------------
    // Location index
    // ---------------------------------------------------------------

    /**
     * `/countries` → entries grouped by the page's own continent headers
     * (`h2.countries-title` walks in document order over the country <li>s).
     */
    fun parseCountries(html: String): List<CountryEntry> {
        val doc = Jsoup.parse(html)
        var continent = ""
        val out = mutableListOf<CountryEntry>()
        doc.select("h2.countries-title, a[href^=/countries/]").forEach { el ->
            if (el.tagName() == "h2") continent = el.text().trim()
            else {
                val name = el.text().trim()
                val path = el.attr("href").removePrefix("/countries/")
                if (name.isNotBlank())
                    out += CountryEntry(name, path, continent)
            }
        }
        return out.distinctBy { it.name to it.path }
    }

    /** `/countries/<name>` → locations under that country. */
    fun parseLocations(html: String, country: String): List<TideLocation> {
        val doc = Jsoup.parse(html)
        return doc.select("""a[href^="/locations/"][href$="/tides/latest"]""")
            .mapNotNull { a ->
                val slug = a.attr("href")
                    .removePrefix("/locations/")
                    .removeSuffix("/tides/latest")
                val name = cleanPlaceName(a.text().trim())
                if (slug.isBlank() || name.isBlank()) null
                else TideLocation(slug, name, country)
            }
            .distinctBy { it.slug }
            .sortedBy { it.name }
    }
}
