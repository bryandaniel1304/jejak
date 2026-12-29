package app.jejak.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

data class PlaceResult(
    val name: String,
    val detail: String,
    val lat: Double,
    val lon: Double,
)

data class RouteStep(
    val instruction: String,
    val distanceM: Double,
    val durationS: Double = 0.0,
    val type: String = "",
    val modifier: String = "",
    val road: String = "",
    /** Geometry of just this step (LineString), used to place the next-turn marker. */
    val points: List<LatLon> = emptyList(),
)

data class RouteInfo(
    val distanceM: Double,
    val durationS: Double,
    val points: List<LatLon>,
    val steps: List<RouteStep>,
    /** Google's short route description, e.g. "Jl. Tol Dalam Kota". */
    val description: String = "",
    /** True when the route uses a toll road (detected from Google's road/instruction text). */
    val usesToll: Boolean = false,
    /** Distance driven on toll-road segments, in meters. */
    val tollDistanceM: Double = 0.0,
    /** Live/typical traffic speeds along the route (Google speedReadingIntervals). */
    val traffic: List<TrafficInterval> = emptyList(),
    /** Google Routes tollInfo estimate in IDR when the region is supported (usually null in Indonesia). */
    val googleTollEstimateRp: Long? = null,
)

private val json = Json { ignoreUnknownKeys = true; isLenient = true }

/** Parses Nominatim `/search?format=jsonv2` results (OSM real places). */
fun parseNominatimSearch(body: String): List<PlaceResult> {
    val root = runCatching { json.parseToJsonElement(body) }.getOrNull() as? JsonArray ?: return emptyList()
    return root.mapNotNull { el ->
        val obj = el as? JsonObject ?: return@mapNotNull null
        val lat = obj.str("lat")?.toDoubleOrNull() ?: return@mapNotNull null
        val lon = obj.str("lon")?.toDoubleOrNull() ?: return@mapNotNull null
        val display = obj.str("display_name").orEmpty()
        val parts = display.split(", ").map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.isEmpty()) return@mapNotNull null
        val name = obj.str("name")?.takeIf { it.isNotBlank() } ?: parts.first()
        val detail = parts.drop(1).filter { !it.equals(name, ignoreCase = true) }
            .take(3).joinToString(", ")
        PlaceResult(name = name, detail = detail, lat = lat, lon = lon)
    }
}

/** Parses Nominatim `/reverse?format=jsonv2` into a short human place name. */
fun parseNominatimReverse(body: String): String? {
    val obj = runCatching { json.parseToJsonElement(body) }.getOrNull() as? JsonObject ?: return null
    if (obj.str("error") != null) return null
    val address = obj["address"] as? JsonObject
    val candidates = if (address != null) {
        listOfNotNull(
            address.str("road"),
            address.str("village") ?: address.str("suburb") ?: address.str("neighbourhood"),
            address.str("city") ?: address.str("town") ?: address.str("county") ?: address.str("state_district"),
        )
    } else {
        emptyList()
    }
    val joined = candidates.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(3).joinToString(", ")
    if (joined.isNotBlank()) return joined
    val display = obj.str("display_name")?.split(", ")?.map { it.trim() }?.filter { it.isNotEmpty() && it != "Indonesia" }
        ?: return null
    return display.take(2).joinToString(", ").ifBlank { null }
}

/** Parses an OSRM route JSON response with `steps=true&geometries=geojson`. */
fun parseOsrmRoute(body: String): RouteInfo? {
    val root = runCatching { json.parseToJsonElement(body) }.getOrNull() as? JsonObject ?: return null
    if (root.str("code") != null && root.str("code") != "Ok") return null
    val route = (root["routes"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return null
    val distance = (route["distance"] as? JsonPrimitive)?.doubleOrNull ?: return null
    val duration = (route["duration"] as? JsonPrimitive)?.doubleOrNull ?: return null
    val points = parseLineString(route["geometry"] as? JsonObject)
    if (points.size < 2) return null
    val steps = mutableListOf<RouteStep>()
    var tollDistanceM = 0.0
    val legs = route["legs"] as? JsonArray
    legs?.forEach { legEl ->
        val leg = legEl as? JsonObject ?: return@forEach
        val stepsArr = leg["steps"] as? JsonArray
        stepsArr?.forEach { stepEl ->
            val step = stepEl as? JsonObject ?: return@forEach
            val stepDist = (step["distance"] as? JsonPrimitive)?.doubleOrNull ?: 0.0
            val stepDuration = (step["duration"] as? JsonPrimitive)?.doubleOrNull ?: 0.0
            val name = step.str("name").orEmpty().trim()
            val maneuver = step["maneuver"] as? JsonObject
            val type = maneuver?.str("type").orEmpty()
            val modifier = maneuver?.str("modifier").orEmpty()
            val instruction = osrmInstruction(type, modifier, name)
            if (TollEngine.isTollText("$instruction $name")) tollDistanceM += stepDist
            steps += RouteStep(
                instruction = instruction,
                distanceM = stepDist,
                durationS = stepDuration,
                type = type,
                modifier = modifier,
                road = name,
                points = parseLineString(step["geometry"] as? JsonObject),
            )
        }
    }
    return RouteInfo(
        distanceM = distance,
        durationS = duration,
        points = points,
        steps = steps,
        usesToll = tollDistanceM > 0.0,
        tollDistanceM = tollDistanceM,
    )
}

private fun parseLineString(geometry: JsonObject?): List<LatLon> {
    val coords = geometry?.get("coordinates") as? JsonArray ?: return emptyList()
    return coords.mapNotNull { c ->
        val pair = c as? JsonArray ?: return@mapNotNull null
        val lon = (pair.getOrNull(0) as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null
        val lat = (pair.getOrNull(1) as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null
        LatLon(lat, lon)
    }
}

private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

private fun osrmInstruction(type: String?, modifier: String?, road: String): String {
    val mod = when (modifier) {
        "left" -> "kiri"
        "right" -> "kanan"
        "sharp left" -> "tajam ke kiri"
        "sharp right" -> "tajam ke kanan"
        "slight left" -> "agak ke kiri"
        "slight right" -> "agak ke kanan"
        "uturn" -> "putar balik"
        "straight" -> "lurus"
        else -> null
    }
    val on = if (road.isNotBlank()) " ke $road" else ""
    return when (type) {
        "depart" -> if (road.isNotBlank()) "Mulai dari $road" else "Mulai perjalanan"
        "arrive" -> "Tiba di tujuan"
        "turn" -> if (mod != null) "Belok $mod$on" else "Belok$on"
        "new name" -> if (road.isNotBlank()) "Lanjut ke $road" else "Lanjut lurus"
        "continue" -> if (mod == "uturn") "Putar balik$on" else if (road.isNotBlank()) "Lurus di $road" else "Lanjut lurus"
        "merge" -> if (mod != null) "Gabung $mod$on" else "Gabung jalur$on"
        "fork" -> if (mod != null) "Ambil cabang $mod$on" else "Ambil cabang$on"
        "roundabout", "rotary" -> "Masuk bundaran$on"
        "exit roundabout", "exit rotary" -> "Keluar bundaran$on"
        "end of road" -> if (mod != null) "Di ujung jalan belok $mod$on" else "Ikuti ujung jalan$on"
        "ramp" -> "Ambil jalan penghubung$on"
        "on ramp" -> "Masuk jalan penghubung$on"
        "off ramp" -> "Keluar jalan penghubung$on"
        else -> if (road.isNotBlank()) "Lanjut ke $road" else "Lanjut lurus"
    }
}

/** Basic formatting for the OSRM step distance ("350 m", "12,4 km"). */
fun stepDistanceLabel(m: Double): String = formatDistance(m)
