package com.nicetide.tides.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Shared provider HTTP plumbing — every fetch in this package is a GET that
 * wants the body text, null on any transport or HTTP failure. The UA
 * identifies the app honestly; OSM-family usage policies require one.
 */
internal fun fetchText(
    http: OkHttpClient,
    url: String,
    ua: String = "NiceTide/1.0 (tide app)",
    vararg headers: Pair<String, String>,
): String? = runCatching {
    val b = Request.Builder().url(url).header("User-Agent", ua)
    for ((k, v) in headers) b.header(k, v)
    http.newCall(b.build()).execute().use { r ->
        if (r.isSuccessful) r.body?.string() else null
    }
}.getOrNull()

/** GET [url] → parsed JSON element (object or array), or null on any
 *  failure. */
internal fun fetchJson(
    http: OkHttpClient,
    json: Json,
    url: String,
    ua: String = "NiceTide/1.0 (tide app)",
    vararg headers: Pair<String, String>,
): JsonElement? = fetchText(http, url, ua, *headers)
    ?.let { runCatching { json.parseToJsonElement(it) }.getOrNull() }

/** GET [url] → parsed JSON object, or null on any failure. */
internal fun fetchJsonObject(
    http: OkHttpClient,
    json: Json,
    url: String,
    ua: String = "NiceTide/1.0 (tide app)",
    vararg headers: Pair<String, String>,
): JsonObject? = fetchJson(http, json, url, ua, *headers) as? JsonObject
