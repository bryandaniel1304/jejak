package app.jejak.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull

private val gJson = Json { ignoreUnknownKeys = true; isLenient = true }

/** Decodes a Google encoded polyline (precision 1e5) into real lat/lon points. */
fun decodePolyline(encoded: String): List<LatLon> {
    if (encoded.isEmpty()) return emptyList()
    val out = ArrayList<LatLon>()
    var index = 0
    var lat = 0L
    var lng = 0L
    while (index < encoded.length) {
        var shift = 0
        var result = 0L
        var b: Int
        do {
            if (index >= encoded.length) return out
            b = encoded[index++].code - 63
            result = result or ((b and 0x1f).toLong() shl shift)
            shift += 5
        } while (b >= 0x20)
        lat += if (result and 1L != 0L) (result shr 1).inv() else (result shr 1)

        shift = 0
        result = 0L
        do {
            if (index >= encoded.length) return out
            b = encoded[index++].code - 63
            result = result or ((b and 0x1f).toLong() shl shift)
            shift += 5
        } while (b >= 0x20)
        lng += if (result and 1L != 0L) (result shr 1).inv() else (result shr 1)

        out += LatLon(lat / 1e5, lng / 1e5)
    }
    return out
}

private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

/** Parses Google Places API (New) `places:searchText` results. */
fun parseGooglePlaces(body: String): List<PlaceResult> {
    val root = runCatching { gJson.parseToJsonElement(body) }.getOrNull() as? JsonObject ?: return emptyList()
    val places = root["places"] as? JsonArray ?: return emptyList()
    return places.mapNotNull { el ->
        val obj = el as? JsonObject ?: return@mapNotNull null
        val name = (obj["displayName"] as? JsonObject)?.str("text")?.trim().orEmpty()
        val loc = obj["location"] as? JsonObject ?: return@mapNotNull null
        val lat = (loc["latitude"] as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null
        val lon = (loc["longitude"] as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null
        val short = obj.str("shortFormattedAddress")?.trim().orEmpty()
        val full = obj.str("formattedAddress")?.trim().orEmpty()
        val detail = if (short.isNotBlank()) {
            short
        } else {
            full.split(", ").map { it.trim() }
                .filter { it.isNotEmpty() && !it.equals(name, ignoreCase = true) }
                .take(3).joinToString(", ")
        }
        if (name.isBlank() && detail.isBlank()) return@mapNotNull null
        PlaceResult(
            name = name.ifBlank { detail.substringBefore(",") },
            detail = detail,
            lat = lat,
            lon = lon,
        )
    }
}

/** Parses Google Geocoding API reverse response into a short Indonesian place label. */
fun parseGoogleGeocodeReverse(body: String): String? {
    val root = runCatching { gJson.parseToJsonElement(body) }.getOrNull() as? JsonObject ?: return null
    if (root.str("status") != "OK") return null
    val first = (root["results"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return null
    val byType = mutableMapOf<String, String>()
    (first["address_components"] as? JsonArray)?.forEach { compEl ->
        val comp = compEl as? JsonObject ?: return@forEach
        val longName = comp.str("long_name")?.trim().orEmpty()
        if (longName.isEmpty()) return@forEach
        (comp["types"] as? JsonArray)?.forEach { t ->
            (t as? JsonPrimitive)?.contentOrNull?.let { type -> if (!byType.containsKey(type)) byType[type] = longName }
        }
    }
    val candidates = listOfNotNull(
        byType["route"],
        byType["administrative_area_level_4"] ?: byType["neighborhood"] ?: byType["sublocality_level_1"] ?: byType["sublocality"],
        byType["administrative_area_level_2"] ?: byType["locality"] ?: byType["administrative_area_level_3"] ?: byType["administrative_area_level_1"],
    ).map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(3)
    if (candidates.isNotEmpty()) return candidates.joinToString(", ")
    val formatted = first.str("formatted_address") ?: return null
    val parts = formatted.split(", ").map { it.trim() }
        .filter { it.isNotEmpty() && it != "Indonesia" && !it.all { ch -> ch.isDigit() } && !it.contains("+") }
    return parts.take(3).joinToString(", ").ifBlank { null }
}

/** Converts Google Routes maneuver codes into Jejak's (type, modifier) pairs. */
internal fun googleManeuver(maneuver: String?): Pair<String, String> {
    val m = maneuver.orEmpty().uppercase()
    return when {
        m == "DEPART" -> "depart" to ""
        m == "DESTINATION" -> "arrive" to ""
        m == "STRAIGHT" -> "continue" to "straight"
        m == "NAME_CHANGE" -> "new name" to "straight"
        m.startsWith("TURN_") -> {
            val mod = when {
                m.contains("SLIGHT") -> "slight "
                m.contains("SHARP") -> "sharp "
                else -> ""
            } + when {
                m.endsWith("_LEFT") -> "left"
                m.endsWith("_RIGHT") -> "right"
                else -> "straight"
            }
            "turn" to mod
        }
        m.startsWith("UTURN") -> "uturn" to when {
            m.endsWith("_LEFT") -> "left"
            m.endsWith("_RIGHT") -> "right"
            else -> ""
        }
        m.startsWith("ROUNDABOUT") -> "roundabout" to when {
            m.endsWith("_LEFT") -> "left"
            m.endsWith("_RIGHT") -> "right"
            else -> ""
        }
        m.startsWith("KEEP_") -> "fork" to if (m.endsWith("_LEFT")) "left" else "right"
        m.startsWith("FORK_") -> "fork" to if (m.endsWith("_LEFT")) "left" else "right"
        m.startsWith("MERGE") -> "merge" to if (m.endsWith("_LEFT")) "left" else "right"
        m.startsWith("RAMP_") || m.contains("RAMP") -> "ramp" to when {
            m.endsWith("_LEFT") -> "left"
            m.endsWith("_RIGHT") -> "right"
            else -> ""
        }
        else -> "continue" to "straight"
    }
}

private fun googleSeconds(value: String?): Double {
    if (value.isNullOrBlank()) return 0.0
    return value.removeSuffix("s").toDoubleOrNull() ?: 0.0
}

/** Parses Google Routes API v2 `computeRoutes` JSON into Jejak's [RouteInfo] list (primary + alternatives). */
fun parseGoogleRoutes(body: String): List<RouteInfo> {
    val root = runCatching { gJson.parseToJsonElement(body) }.getOrNull() as? JsonObject ?: return emptyList()
    val routes = root["routes"] as? JsonArray ?: return emptyList()
    return routes.mapNotNull { el -> (el as? JsonObject)?.let { parseGoogleRouteObject(it) } }
}

/** Single-route convenience parser (first route). */
fun parseGoogleRoute(body: String): RouteInfo? = parseGoogleRoutes(body).firstOrNull()

private fun parseGoogleRouteObject(route: JsonObject): RouteInfo? {
    val distance = (route["distanceMeters"] as? JsonPrimitive)?.doubleOrNull ?: return null
    val duration = googleSeconds(route.str("duration"))
    val description = route.str("description").orEmpty().trim()
    val encoded = ((route["polyline"] as? JsonObject)?.str("encodedPolyline")).orEmpty()
    val points = decodePolyline(encoded)
    if (points.size < 2) return null

    val tollRegex = Regex("(?i)(jalan tol|gerbang tol|\\btol\\b|\\btoll\\b|turnpike)")
    var tollDistanceM = 0.0
    val steps = mutableListOf<RouteStep>()
    val legs = route["legs"] as? JsonArray
    legs?.forEach { legEl ->
        val leg = legEl as? JsonObject ?: return@forEach
        (leg["steps"] as? JsonArray)?.forEach { stepEl ->
            val step = stepEl as? JsonObject ?: return@forEach
            val stepDist = (step["distanceMeters"] as? JsonPrimitive)?.doubleOrNull ?: 0.0
            val stepDur = googleSeconds(step.str("staticDuration"))
            val nav = step["navigationInstruction"] as? JsonObject
            val (type, modifier) = googleManeuver(nav?.str("maneuver"))
            val rawInstruction = nav?.str("instructions").orEmpty().replace('\n', ' ')
                .replace(Regex("\\s+"), " ").trim()
            val instruction = rawInstruction.ifBlank {
                when (type) {
                    "depart" -> "Mulai perjalanan"
                    "arrive" -> "Tiba di tujuan"
                    "turn" -> "Belok ke ${if (modifier.contains("left")) "kiri" else if (modifier.contains("right")) "kanan" else "lurus"}"
                    else -> "Lanjut lurus"
                }
            }
            val stepPoints = decodePolyline(((step["polyline"] as? JsonObject)?.str("encodedPolyline")).orEmpty())
            if (tollRegex.containsMatchIn(rawInstruction.ifBlank { instruction })) {
                tollDistanceM += stepDist
            }
            steps += RouteStep(
                instruction = instruction,
                distanceM = stepDist,
                durationS = stepDur,
                type = type,
                modifier = modifier,
                road = "",
                points = stepPoints,
            )
        }
    }
    // Google usually ends with an instruction like "Tujuan ada di sebelah kiri" instead of
    // an explicit ARRIVE step; append one so guidance can count down to the destination.
    if (steps.isEmpty() || steps.last().type != "arrive") {
        steps += RouteStep("Tiba di tujuan", 0.0, 0.0, type = "arrive", modifier = "", road = "", points = emptyList())
    }
    val usesToll = tollDistanceM > 0.0 || tollRegex.containsMatchIn(description)
    val googleTollRp = parseGoogleTollEstimate(route["travelAdvisory"] as? JsonObject)
    val traffic = mutableListOf<TrafficInterval>()
    ((route["travelAdvisory"] as? JsonObject)?.get("speedReadingIntervals") as? JsonArray)?.forEach { el ->
        val obj = el as? JsonObject ?: return@forEach
        val start = (obj["startPolylinePointIndex"] as? JsonPrimitive)?.let { it.intOrNull ?: it.contentOrNull?.toIntOrNull() } ?: return@forEach
        val end = (obj["endPolylinePointIndex"] as? JsonPrimitive)?.let { it.intOrNull ?: it.contentOrNull?.toIntOrNull() } ?: return@forEach
        val speed = obj.str("speed")?.uppercase() ?: Traffic.NORMAL
        if (end > start) traffic += TrafficInterval(start, end, speed)
    }
    return RouteInfo(
        distanceM = distance,
        durationS = duration,
        points = points,
        steps = steps,
        description = description,
        usesToll = usesToll,
        tollDistanceM = tollDistanceM,
        traffic = traffic,
        googleTollEstimateRp = googleTollRp,
    )
}

/** Reads travelAdvisory.tollInfo.estimatedPrice when Google returns an IDR toll estimate. */
private fun parseGoogleTollEstimate(advisory: JsonObject?): Long? {
    val price = ((advisory?.get("tollInfo") as? JsonObject)?.get("estimatedPrice") as? JsonObject) ?: return null
    val currency = price.str("currencyCode")?.uppercase()
    if (currency != null && currency != "IDR") return null
    val units = price.str("units")?.toLongOrNull() ?: return null
    val nanos = price.str("nanos")?.toDoubleOrNull() ?: 0.0
    val total = units + (nanos / 1_000_000_000.0).toLong()
    return total.takeIf { it > 0L }
}

/** Estimated toll cost from detected toll-road distance and the user's Rp/km tariff (null if no tariff set). */
fun estimateTollCostRp(tollDistanceM: Double, ratePerKmRp: Long): Long? {
    if (tollDistanceM <= 0.0 || ratePerKmRp <= 0L) return null
    return kotlin.math.round((tollDistanceM / 1000.0) * ratePerKmRp).toLong()
}
