package app.jejak.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/**
 * Real map services used by Jejak.
 *
 * Primary stack (when a Google Maps Platform key is present):
 * - Places API (New) for place search
 * - Geocoding API for reverse geocoding / place names
 * - Routes API v2 for driving routes with turn-by-turn steps
 *
 * Fallback when the key is missing or a Google call fails (offline/network):
 * - OpenStreetMap Nominatim (search + reverse) and OSRM (routes).
 *
 * No mock data: if a service is unreachable the caller gets null/empty and the
 * UI says so honestly.
 */
class MapServices(private val googleKey: String = "") {

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .callTimeout(25, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val userAgent = "Jejak-Android/0.2 (personal trip journal; Google Maps Platform / OpenStreetMap client)"
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    val usesGoogle: Boolean get() = googleKey.isNotBlank()

    // ------------------------------------------------------------ search

    suspend fun searchPlaces(query: String, near: LatLon? = null): List<PlaceResult> = withContext(Dispatchers.IO) {
        val q = query.trim()
        if (q.length < 2) return@withContext emptyList()
        if (usesGoogle) {
            val google = runCatching { googleSearchPlaces(q, near) }.getOrNull()
            if (google != null) return@withContext google
        }
        searchPlacesOsm(q, near)
    }

    private fun googleSearchPlaces(query: String, near: LatLon?): List<PlaceResult>? {
        val body = buildJsonObject {
            put("textQuery", query)
            put("languageCode", "id")
            put("regionCode", "ID")
            put("maxResultCount", 7)
            if (near != null) {
                putJsonObject("locationBias") {
                    putJsonObject("circle") {
                        putJsonObject("center") {
                            put("latitude", near.lat)
                            put("longitude", near.lon)
                        }
                        put("radius", 50000.0)
                    }
                }
            }
        }.toString()
        val resp = postJson(
            url = "https://places.googleapis.com/v1/places:searchText",
            body = body,
            headers = mapOf(
                "X-Goog-Api-Key" to googleKey,
                "X-Goog-FieldMask" to "places.displayName,places.formattedAddress,places.shortFormattedAddress,places.location",
            ),
        ) ?: return null
        return parseGooglePlaces(resp)
    }

    private fun searchPlacesOsm(q: String, near: LatLon?): List<PlaceResult> {
        val url = buildString {
            append("https://nominatim.openstreetmap.org/search?format=jsonv2&addressdetails=1&limit=7")
            append("&accept-language=id&countrycodes=id&q=")
            append(java.net.URLEncoder.encode(q, "UTF-8"))
            if (near != null) {
                val dl = 1.2
                val dLon = 1.2 / kotlin.math.cos(Math.toRadians(near.lat)).coerceAtLeast(0.2)
                append("&viewbox=")
                append(String.format(java.util.Locale.US, "%.5f,%.5f,%.5f,%.5f", near.lon - dLon, near.lat + dl, near.lon + dLon, near.lat - dl))
            }
        }
        val body = get(url) ?: return emptyList()
        return parseNominatimSearch(body)
    }

    // ------------------------------------------------------------ reverse geocoding

    suspend fun reverse(lat: Double, lon: Double): String? = withContext(Dispatchers.IO) {
        if (usesGoogle) {
            val google = runCatching {
                val url = "https://maps.googleapis.com/maps/api/geocode/json?latlng=$lat,$lon&language=id&key=$googleKey"
                val body = get(url)
                if (body != null) parseGoogleGeocodeReverse(body) else null
            }.getOrNull()
            if (!google.isNullOrBlank()) return@withContext google
        }
        val url = "https://nominatim.openstreetmap.org/reverse?format=jsonv2&accept-language=id&zoom=16&lat=$lat&lon=$lon"
        val body = get(url) ?: return@withContext null
        parseNominatimReverse(body)
    }

    // ------------------------------------------------------------ routing

    /** All route options (primary + alternatives). Falls back to a single OSRM route. */
    suspend fun routes(from: LatLon, to: LatLon): List<RouteInfo> = withContext(Dispatchers.IO) {
        if (usesGoogle) {
            val google = runCatching { googleRoutes(from, to) }.getOrNull()
            if (!google.isNullOrEmpty()) return@withContext google
        }
        listOfNotNull(routeOsm(from, to))
    }

    suspend fun route(from: LatLon, to: LatLon): RouteInfo? = routes(from, to).firstOrNull()

    private fun googleRoutes(from: LatLon, to: LatLon): List<RouteInfo>? {
        val body = buildJsonObject {
            putJsonObject("origin") {
                putJsonObject("location") {
                    putJsonObject("latLng") {
                        put("latitude", from.lat)
                        put("longitude", from.lon)
                    }
                }
            }
            putJsonObject("destination") {
                putJsonObject("location") {
                    putJsonObject("latLng") {
                        put("latitude", to.lat)
                        put("longitude", to.lon)
                    }
                }
            }
            put("travelMode", "DRIVE")
            put("routingPreference", "TRAFFIC_AWARE")
            putJsonArray("extraComputations") {
                add("TRAFFIC_ON_POLYLINE")
                add("TOLLS")
            }
            put("polylineQuality", "OVERVIEW")
            put("polylineEncoding", "ENCODED_POLYLINE")
            put("languageCode", "id")
            put("units", "METRIC")
            put("computeAlternativeRoutes", true)
        }.toString()
        val resp = postJson(
            url = "https://routes.googleapis.com/directions/v2:computeRoutes",
            body = body,
            headers = mapOf(
                "X-Goog-Api-Key" to googleKey,
                "X-Goog-FieldMask" to "routes.distanceMeters,routes.duration,routes.description,routes.routeLabels,routes.polyline.encodedPolyline,routes.travelAdvisory.speedReadingIntervals,routes.travelAdvisory.tollInfo," +
                    "routes.legs.steps.distanceMeters,routes.legs.steps.staticDuration," +
                    "routes.legs.steps.navigationInstruction,routes.legs.steps.polyline.encodedPolyline",
            ),
        ) ?: return null
        return parseGoogleRoutes(resp).take(3)
    }

    private fun routeOsm(from: LatLon, to: LatLon): RouteInfo? {
        val url = "https://router.project-osrm.org/route/v1/driving/" +
            "${from.lon},${from.lat};${to.lon},${to.lat}" +
            "?overview=full&geometries=geojson&steps=true&alternatives=false"
        val body = get(url) ?: return null
        return parseOsrmRoute(body)
    }

    // ------------------------------------------------------------ http

    private fun get(url: String): String? = runCatching {
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("User-Agent", userAgent)
            .build()
        client.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) null else resp.body?.string()
        }
    }.getOrNull()

    private fun postJson(url: String, body: String, headers: Map<String, String>): String? = runCatching {
        val builder = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("User-Agent", userAgent)
            .post(body.toRequestBody(jsonMedia))
        headers.forEach { (k, v) -> builder.header(k, v) }
        client.newCall(builder.build()).execute().use { resp ->
            if (!resp.isSuccessful) null else resp.body?.string()
        }
    }.getOrNull()
}
