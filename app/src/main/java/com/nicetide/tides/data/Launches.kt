package com.nicetide.tides.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.time.Instant

/**
 * Launch Library 2 (The Space Devs) — the community-maintained rocket
 * launch manifest. Free, keyless, ~15 req/hr anonymous; the repository
 * caches for an hour so the device-side poll stays far under that.
 *
 * Scoped to the two US ranges the user asked about: Vandenberg SFB (CA,
 * location id 11) and Cape Canaveral SFS / Kennedy SC (FL, ids 12 + 27).
 * Each launch carries NET ("no earlier than") T-0, a status letter from
 * the provider (Go / TBC / TBD), the pad, and the mission name.
 */
data class RocketLaunch(
    val id: String,
    /** "Falcon 9 Block 5 | Starlink Group 15-15" — vehicle | mission. */
    val name: String,
    /** Mission part of [name] alone, when parseable. */
    val mission: String,
    /** NET T-0, epoch millis. */
    val netMillis: Long,
    /** Provider-confirmed timing: "Go" | "TBC" | "TBD" | "Success"… */
    val statusAbbrev: String,
    /** e.g. "Space Launch Complex 4E". */
    val padName: String,
    /** "vafb" (Vandenberg), "ccafs" (Cape Canaveral), "ksc" (Kennedy). */
    val site: String,
    /** Launch service provider abbrev — "SpaceX", "ULA", "Rocket Lab"… */
    val provider: String,
    /** T-0 granularity — "MIN"/"HOUR" is firm; "DAY"/"MONTH" is a
     *  placeholder date that will move. */
    val netPrecision: String,
) {
    /** Human site label for the chip. */
    val siteLabel: String get() = when (site) {
        "vafb" -> "Vandenberg"
        "ccafs" -> "Cape Canaveral"
        else -> "Kennedy"
    }

    /** True while T-0 is officially firm (status Go). */
    val isGo: Boolean get() = statusAbbrev == "Go"
}

object LaunchLibrary {

    /** Vandenberg SFB=11, Cape Canaveral SFS=12, Kennedy SC=27. */
    private const val URL =
        "https://ll.thespacedevs.com/2.3.0/launches/upcoming/" +
            "?limit=10&mode=normal&location__ids=11,12,27"

    private fun siteOf(locationId: Int, locationName: String): String = when {
        locationId == 11 -> "vafb"
        locationId == 27 -> "ksc"
        locationId == 12 -> "ccafs"
        locationName.contains("Vandenberg", true) -> "vafb"
        locationName.contains("Kennedy", true) -> "ksc"
        else -> "ccafs"
    }

    /** Next launches at the US ranges, soonest first; empty on error —
     *  callers treat it as "nothing scheduled" and hide the card. */
    fun fetch(http: OkHttpClient, json: Json): List<RocketLaunch> =
        runCatching {
            val req = Request.Builder().url(URL)
                .header("User-Agent", "NiceTide/1.0 (tide app)").build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                parse(resp.body?.string() ?: return emptyList(), json)
            }
        }.getOrDefault(emptyList())

    /** Parse the LL2 `results` array — internal so tests can feed it a
     *  recorded response without the network. */
    internal fun parse(body: String, json: Json): List<RocketLaunch> =
        runCatching {
            val root = json.parseToJsonElement(body).jsonObject
            root["results"]?.jsonArray?.mapNotNull { el ->
                    val l = el.jsonObject
                    val pad = l["pad"]?.jsonObject ?: JsonObject(emptyMap())
                    val loc = pad["location"]?.jsonObject
                        ?: JsonObject(emptyMap())
                    val locName = loc["name"]?.jsonPrimitive
                        ?.contentOrNull ?: ""
                    val locId = loc["id"]?.jsonPrimitive?.contentOrNull
                        ?.toIntOrNull() ?: 0
                    val net = runCatching {
                        Instant.parse(l["net"]!!.jsonPrimitive.content)
                            .toEpochMilli()
                    }.getOrNull() ?: return@mapNotNull null
                    val full = l["name"]?.jsonPrimitive?.contentOrNull
                        ?: return@mapNotNull null
                    RocketLaunch(
                        id = l["id"]?.jsonPrimitive?.contentOrNull
                            ?: return@mapNotNull null,
                        name = full,
                        mission = l["mission"]?.jsonObject?.get("name")
                            ?.jsonPrimitive?.contentOrNull
                            ?: full.substringAfter(" | ", full),
                        netMillis = net,
                        statusAbbrev = l["status"]?.jsonObject?.get("abbrev")
                            ?.jsonPrimitive?.contentOrNull ?: "TBD",
                        padName = pad["name"]?.jsonPrimitive
                            ?.contentOrNull ?: "",
                        site = siteOf(locId, locName),
                        provider = l["launch_service_provider"]?.jsonObject
                            ?.get("name")?.jsonPrimitive?.contentOrNull ?: "",
                        netPrecision = l["net_precision"]?.jsonObject
                            ?.get("abbrev")?.jsonPrimitive?.contentOrNull ?: "",
                    )
                }?.sortedBy { it.netMillis } ?: emptyList()
        }.getOrDefault(emptyList())
}
