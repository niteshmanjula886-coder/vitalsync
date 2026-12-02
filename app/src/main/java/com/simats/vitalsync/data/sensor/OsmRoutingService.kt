package com.simats.vitalsync.data.sensor

import android.net.Uri
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.osmdroid.util.GeoPoint
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

data class NominatimPlace(
    val displayName: String,
    val latitude: Double,
    val longitude: Double,
    val shortTitle: String = displayName.split(",").firstOrNull()?.trim() ?: displayName,
    val areaSubtitle: String = "",
    val distanceMeters: Float? = null,
    val osmClass: String = "",
    val osmType: String = "",
    val extentSpanDeg: Double = 0.0
)

data class OsmRouteResult(
    val points: List<GeoPoint>,
    val distanceMeters: Float,
    val durationSeconds: Float,
    val isFallback: Boolean = false
)

object OsmRoutingService {

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .build()
    }

    private const val USER_AGENT = "VitalSync/1.0 (Android; com.simats.vitalsync)"
    private const val EARTH_RADIUS_METERS = 6371000.0
    private const val DEFAULT_BIAS_LAT = 13.0827
    private const val DEFAULT_BIAS_LON = 80.2707

    private val EXACT_ABBREVIATION_MAP = mapOf(
        "tnagar" to "T Nagar",
        "t nagar" to "T Nagar",
        "t.nagar" to "T Nagar",
        "kknagar" to "K. K. Nagar",
        "kk nagar" to "K. K. Nagar",
        "k k nagar" to "K. K. Nagar",
        "annanagar" to "Anna Nagar",
        "anna nagar" to "Anna Nagar",
        "ashoknagar" to "Ashok Nagar",
        "ashok nagar" to "Ashok Nagar",
        "besantnagar" to "Besant Nagar",
        "besant nagar" to "Besant Nagar",
        "bessy" to "Besant Nagar",
        "cmbt" to "Koyambedu",
        "omr" to "Old Mahabalipuram Road",
        "ecr" to "East Coast Road",
        "gst" to "Grand Southern Trunk Road",
        "gst road" to "Grand Southern Trunk Road",
        "vadapalani" to "Vadapalani",
        "velacheri" to "Velachery",
        "thiruvanmiyur" to "Thiruvanmiyur"
    )

    private val TOKEN_ABBREVIATION_MAP = mapOf(
        "tnagar" to "T Nagar",
        "kknagar" to "K. K. Nagar",
        "annanagar" to "Anna Nagar",
        "ashoknagar" to "Ashok Nagar",
        "besantnagar" to "Besant Nagar",
        "cmbt" to "Koyambedu",
        "omr" to "Old Mahabalipuram Road",
        "ecr" to "East Coast Road",
        "gst" to "Grand Southern Trunk Road",
        "velacheri" to "Velachery"
    )

    private val HIGH_PRIORITY_POINT_TYPES = setOf(
        "station", "halt", "subway_entrance", "tram_stop", "bus_station", "bus_stop",
        "suburb", "neighbourhood", "quarter", "locality", "hamlet", "residential",
        "park", "Mall", "mall", "hospital", "university", "college", "school",
        "place_of_worship", "stadium", "marketplace", "junction"
    )

    private val HIGH_PRIORITY_CLASSES = setOf(
        "railway", "amenity", "leisure", "tourism", "shop", "public_transport"
    )

    /**
     * Expands unspaced or abbreviated local place names while preserving the user's raw query
     * so both exact and normalized forms can be queried and matched.
     */
    fun normalizeSearchQueries(rawQuery: String): List<String> {
        val raw = rawQuery.trim().replace(Regex("\\s+"), " ")
        if (raw.length < 2) return emptyList()

        val lowered = raw.lowercase(Locale.US)
        val compact = lowered.replace(".", "").replace(Regex("\\s+"), " ").trim()
        val spaceless = compact.replace(" ", "")

        val variants = LinkedHashSet<String>()

        EXACT_ABBREVIATION_MAP[compact]?.let { variants.add(it) }
        EXACT_ABBREVIATION_MAP[spaceless]?.let { variants.add(it) }

        // Expand abbreviations inside multi-word queries (e.g., "tnagar bus stand", "cmbt metro")
        val tokens = raw.split(" ").filter { it.isNotBlank() }
        if (tokens.size > 1) {
            val replacedTokens = tokens.map { tok ->
                val cleanTok = tok.lowercase(Locale.US).replace(".", "")
                TOKEN_ABBREVIATION_MAP[cleanTok] ?: tok
            }
            val joined = replacedTokens.joinToString(" ")
            if (!joined.equals(raw, ignoreCase = true)) {
                variants.add(joined)
            }
        } else if (spaceless.endsWith("nagar") && spaceless.length > 6 && !EXACT_ABBREVIATION_MAP.containsKey(spaceless)) {
            // Split unspaced "<name>nagar" into "<Name> Nagar"
            val prefix = spaceless.removeSuffix("nagar")
            if (prefix.length >= 2) {
                val formatted = prefix.replaceFirstChar { it.uppercase(Locale.US) } + " Nagar"
                variants.add(formatted)
            }
        }

        // Always keep user's raw input as a query variant too
        variants.add(raw)
        return variants.toList()
    }

    /**
     * Location-biased OpenStreetMap autocomplete + fallback search using Photon (primary) and
     * Nominatim viewbox search (fallback), ranked by proximity, specificity, and text match.
     */
    suspend fun searchPlaces(
        query: String,
        currentLat: Double? = null,
        currentLon: Double? = null
    ): List<NominatimPlace> = withContext(Dispatchers.IO) {
        val variants = normalizeSearchQueries(query)
        if (variants.isEmpty()) return@withContext emptyList()

        val biasLat = currentLat ?: DEFAULT_BIAS_LAT
        val biasLon = currentLon ?: DEFAULT_BIAS_LON

        val rawCandidates = mutableListOf<NominatimPlace>()

        // 1. Primary: Photon API with current GPS location bias (free, no API key)
        for (qVariant in variants.take(2)) {
            rawCandidates.addAll(queryPhoton(qVariant, biasLat, biasLon))
        }

        // 2. Fallback / Supplement: Nominatim with ~50km viewbox + addressdetails=1
        if (rawCandidates.size < 4) {
            for (qVariant in variants.take(2)) {
                rawCandidates.addAll(queryNominatim(qVariant, biasLat, biasLon))
            }
        }

        rankAndFormatPlaces(
            candidates = rawCandidates,
            queryVariants = variants,
            biasLat = currentLat,
            biasLon = currentLon,
            limit = 6
        )
    }

    private fun queryPhoton(query: String, biasLat: Double, biasLon: Double): List<NominatimPlace> {
        val encoded = Uri.encode(query)
        val url = String.format(
            Locale.US,
            "https://photon.komoot.io/api/?q=%s&lat=%.6f&lon=%.6f&limit=8&lang=en",
            encoded, biasLat, biasLon
        )
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json")
            .build()

        return try {
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return emptyList()
                val body = response.body?.string() ?: return emptyList()
                parsePhotonResponse(body)
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun JsonObject.str(key: String): String =
        get(key)?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()

    internal fun parsePhotonResponse(jsonBody: String): List<NominatimPlace> {
        return try {
            val root = JsonParser.parseString(jsonBody).asJsonObject
            val features = root.getAsJsonArray("features") ?: return emptyList()
            val results = mutableListOf<NominatimPlace>()

            for (el in features) {
                val feat = el?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
                val geom = feat.getAsJsonObject("geometry") ?: continue
                val coords = geom.getAsJsonArray("coordinates") ?: continue
                if (coords.size() < 2) continue
                val lon = coords[0]?.takeIf { !it.isJsonNull }?.asDouble ?: Double.NaN
                val lat = coords[1]?.takeIf { !it.isJsonNull }?.asDouble ?: Double.NaN
                if (lat.isNaN() || lon.isNaN() || (lat == 0.0 && lon == 0.0)) continue

                val props = feat.getAsJsonObject("properties") ?: continue
                val name = props.str("name")
                val street = props.str("street")
                val district = props.str("district")
                val locality = props.str("locality")
                val city = props.str("city")
                val county = props.str("county")
                val state = props.str("state")
                val country = props.str("country")

                val primaryTitle = listOf(name, street, district, locality, city)
                    .firstOrNull { it.isNotBlank() } ?: continue

                val areaParts = LinkedHashSet<String>()
                for (part in listOf(street, district, locality, city.ifBlank { county }, state, country)) {
                    if (part.isNotBlank() && !part.equals(primaryTitle, ignoreCase = true)) {
                        areaParts.add(part)
                    }
                }
                val areaStr = areaParts.take(4).joinToString(", ")
                val fullDisplay = if (areaStr.isNotBlank()) "$primaryTitle, $areaStr" else primaryTitle

                val osmKey = props.str("osm_key").lowercase(Locale.US)
                val osmValue = props.str("osm_value").lowercase(Locale.US)
                val extentArr = props.getAsJsonArray("extent")
                val extentSpan = if (extentArr != null && extentArr.size() >= 4) {
                    val minLon = extentArr[0]?.takeIf { !it.isJsonNull }?.asDouble ?: lon
                    val maxLat = extentArr[1]?.takeIf { !it.isJsonNull }?.asDouble ?: lat
                    val maxLon = extentArr[2]?.takeIf { !it.isJsonNull }?.asDouble ?: lon
                    val minLat = extentArr[3]?.takeIf { !it.isJsonNull }?.asDouble ?: lat
                    max(abs(maxLon - minLon), abs(maxLat - minLat))
                } else 0.0

                results.add(
                    NominatimPlace(
                        displayName = fullDisplay,
                        latitude = lat,
                        longitude = lon,
                        shortTitle = primaryTitle,
                        areaSubtitle = areaStr,
                        osmClass = osmKey,
                        osmType = osmValue,
                        extentSpanDeg = extentSpan
                    )
                )
            }
            results
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun queryNominatim(query: String, biasLat: Double, biasLon: Double): List<NominatimPlace> {
        val delta = 0.45 // ~50 km preferred viewbox around current location
        val viewbox = String.format(
            Locale.US,
            "%.4f,%.4f,%.4f,%.4f",
            biasLon - delta, biasLat + delta, biasLon + delta, biasLat - delta
        )
        val url = "https://nominatim.openstreetmap.org/search?format=json&addressdetails=1&limit=8" +
            "&viewbox=" + Uri.encode(viewbox) + "&bounded=0&q=" + Uri.encode(query)
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json")
            .build()

        return try {
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return emptyList()
                val body = response.body?.string() ?: return emptyList()
                parseNominatimResponse(body)
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    internal fun parseNominatimResponse(jsonBody: String): List<NominatimPlace> {
        return try {
            val jsonArray = JsonParser.parseString(jsonBody).asJsonArray
            val places = mutableListOf<NominatimPlace>()
            for (el in jsonArray) {
                val obj = el?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
                val displayName = obj.str("display_name")
                val lat = obj.str("lat").toDoubleOrNull() ?: 0.0
                val lon = obj.str("lon").toDoubleOrNull() ?: 0.0
                if (lat == 0.0 && lon == 0.0) continue
                if (displayName.isBlank()) continue

                val explicitName = obj.str("name")
                val shortTitle = explicitName.ifBlank {
                    displayName.split(",").firstOrNull()?.trim() ?: displayName
                }

                val addr = obj.getAsJsonObject("address")
                val areaParts = LinkedHashSet<String>()
                if (addr != null) {
                    val candidates = listOf(
                        addr.str("road"),
                        addr.str("neighbourhood"),
                        addr.str("suburb"),
                        addr.str("quarter"),
                        addr.str("city").ifBlank {
                            addr.str("town").ifBlank { addr.str("village") }
                        },
                        addr.str("state")
                    )
                    for (part in candidates) {
                        if (part.isNotBlank() && !part.equals(shortTitle, ignoreCase = true)) {
                            areaParts.add(part)
                        }
                    }
                }
                if (areaParts.isEmpty()) {
                    displayName.split(",").drop(1).take(3).forEach { seg ->
                        val cleaned = seg.trim()
                        if (cleaned.isNotBlank()) areaParts.add(cleaned)
                    }
                }
                val areaStr = areaParts.take(4).joinToString(", ")

                val osmClass = obj.str("class").lowercase(Locale.US)
                val osmType = obj.str("type").lowercase(Locale.US)
                val bbox = obj.getAsJsonArray("boundingbox")
                val extentSpan = if (bbox != null && bbox.size() >= 4) {
                    val sLat = bbox[0]?.takeIf { !it.isJsonNull }?.asString?.toDoubleOrNull() ?: lat
                    val nLat = bbox[1]?.takeIf { !it.isJsonNull }?.asString?.toDoubleOrNull() ?: lat
                    val wLon = bbox[2]?.takeIf { !it.isJsonNull }?.asString?.toDoubleOrNull() ?: lon
                    val eLon = bbox[3]?.takeIf { !it.isJsonNull }?.asString?.toDoubleOrNull() ?: lon
                    max(abs(nLat - sLat), abs(eLon - wLon))
                } else 0.0

                places.add(
                    NominatimPlace(
                        displayName = displayName,
                        latitude = lat,
                        longitude = lon,
                        shortTitle = shortTitle,
                        areaSubtitle = areaStr,
                        osmClass = osmClass,
                        osmType = osmType,
                        extentSpanDeg = extentSpan
                    )
                )
            }
            places
        } catch (_: Exception) {
            emptyList()
        }
    }

    /**
     * Ranks candidates by proximity to user's GPS position, prefers specific stations/suburbs/POIs
     * over broad administrative boundary centroids, deduplicates nearby matches, and formats distance.
     */
    internal fun rankAndFormatPlaces(
        candidates: List<NominatimPlace>,
        queryVariants: List<String>,
        biasLat: Double?,
        biasLon: Double?,
        limit: Int = 6
    ): List<NominatimPlace> {
        if (candidates.isEmpty()) return emptyList()

        val normQueries = queryVariants.map { it.lowercase(Locale.US).trim() }

        val scored = candidates.map { place ->
            val distM = if (biasLat != null && biasLon != null) {
                calculateHaversineDistance(biasLat, biasLon, place.latitude, place.longitude)
            } else {
                null
            }
            val distKm = (distM ?: 0f) / 1000.0

            // 1. Proximity score (heavily favors local metro/city over distant cities)
            val proximityScore = when {
                distM == null -> 0.0
                distKm <= 5.0 -> 60.0 - distKm * 1.5
                distKm <= 25.0 -> 50.0 - (distKm - 5.0) * 1.0
                distKm <= 60.0 -> 30.0 - (distKm - 25.0) * 0.6
                distKm <= 200.0 -> 5.0 - (distKm - 60.0) * 0.25
                else -> -60.0 - min(40.0, distKm / 25.0)
            }

            // 2. Point / locality specificity vs broad administrative boundary centroids
            val cls = place.osmClass.lowercase(Locale.US)
            val typ = place.osmType.lowercase(Locale.US)
            val isBroadBoundary = cls == "boundary" || typ == "administrative" || place.extentSpanDeg > 0.06
            val specificityScore = when {
                isBroadBoundary -> -45.0
                cls == "railway" || typ in setOf("station", "subway_entrance", "halt", "tram_stop", "bus_station") -> 35.0
                typ in setOf("suburb", "neighbourhood", "quarter", "locality", "residential") -> 28.0
                cls in HIGH_PRIORITY_CLASSES || typ in HIGH_PRIORITY_POINT_TYPES -> 22.0
                cls == "highway" -> 12.0
                else -> 4.0
            }

            // 3. Text relevance score against raw & expanded queries
            val titleLower = place.shortTitle.lowercase(Locale.US)
            val displayLower = place.displayName.lowercase(Locale.US)
            var textScore = 0.0
            for (q in normQueries) {
                val s = when {
                    titleLower == q -> 26.0
                    titleLower.startsWith(q) -> 18.0
                    titleLower.contains(q) -> 12.0
                    q.split(" ").all { tok -> tok.length >= 2 && displayLower.contains(tok) } -> 8.0
                    else -> 0.0
                }
                if (s > textScore) textScore = s
            }

            val totalScore = proximityScore + specificityScore + textScore

            // Format two-line secondary subtitle with area + distance
            val distSuffix = distM?.let { d ->
                if (d < 1000f) "${d.roundToInt()} m"
                else String.format(Locale.US, "%.1f km", d / 1000f)
            }
            val baseArea = place.areaSubtitle.ifBlank {
                place.displayName.split(",").drop(1).take(3).joinToString(", ") { it.trim() }
            }
            val subtitle = listOfNotNull(
                baseArea.takeIf { it.isNotBlank() },
                distSuffix
            ).joinToString(" · ")

            place.copy(
                areaSubtitle = subtitle.ifBlank { place.displayName },
                distanceMeters = distM
            ) to totalScore
        }.sortedByDescending { it.second }

        // Deduplicate points representing the same place (~120m or identical title + city)
        val deduplicated = mutableListOf<NominatimPlace>()
        for ((candidate, _) in scored) {
            val isDup = deduplicated.any { existing ->
                val sameTitle = existing.shortTitle.equals(candidate.shortTitle, ignoreCase = true)
                val closeBy = calculateHaversineDistance(
                    existing.latitude, existing.longitude,
                    candidate.latitude, candidate.longitude
                ) < 120f
                closeBy || (sameTitle && (
                    candidate.osmClass == "boundary" || candidate.osmType == "administrative"
                ))
            }
            if (!isDup) {
                deduplicated.add(candidate)
                if (deduplicated.size >= limit) break
            }
        }
        return deduplicated
    }

    /**
     * Fetches real route geometry and distance/duration via public OSRM router ("foot" or "cycling"),
     * ending exactly at the selected destination pin coordinate, with direct Haversine fallback offline.
     */
    suspend fun fetchRoute(
        startLat: Double,
        startLng: Double,
        destLat: Double,
        destLng: Double,
        profile: String = "foot"
    ): OsmRouteResult = withContext(Dispatchers.IO) {
        val osrmProfile = if (profile == "cycling") "cycling" else "foot"
        val url = String.format(
            Locale.US,
            "https://router.project-osrm.org/route/v1/%s/%.6f,%.6f;%.6f,%.6f?overview=full&geometries=geojson",
            osrmProfile, startLng, startLat, destLng, destLat
        )

        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .build()

        try {
            httpClient.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    val body = response.body?.string()
                    if (!body.isNullOrBlank()) {
                        val root = JsonParser.parseString(body).asJsonObject
                        if (root.str("code") == "Ok") {
                            val routes = root.getAsJsonArray("routes")
                            if (routes != null && routes.size() > 0) {
                                val routeObj = routes[0].asJsonObject
                                var dist = routeObj.get("distance")?.takeIf { !it.isJsonNull }?.asFloat ?: 0f
                                val dur = routeObj.get("duration")?.takeIf { !it.isJsonNull }?.asFloat ?: 0f
                                val geom = routeObj.getAsJsonObject("geometry")
                                val coords = geom?.getAsJsonArray("coordinates")
                                val points = mutableListOf<GeoPoint>()
                                if (coords != null && coords.size() > 0) {
                                    for (ptEl in coords) {
                                        val pt = ptEl.asJsonArray
                                        val cLng = pt[0].asDouble
                                        val cLat = pt[1].asDouble
                                        points.add(GeoPoint(cLat, cLng))
                                    }
                                }
                                if (points.isNotEmpty()) {
                                    val tailPt = points.last()
                                    val tailGapM = calculateHaversineDistance(
                                        tailPt.latitude, tailPt.longitude,
                                        destLat, destLng
                                    )
                                    if (tailGapM > 2.0f) {
                                        points.add(GeoPoint(destLat, destLng))
                                        dist += tailGapM
                                    }
                                    return@withContext OsmRouteResult(
                                        points = points,
                                        distanceMeters = dist,
                                        durationSeconds = dur,
                                        isFallback = false
                                    )
                                }
                            }
                        }
                    }
                }
            }
        } catch (_: Exception) {
            // Offline / unreachable fallback handled below
        }

        val distFallback = calculateHaversineDistance(startLat, startLng, destLat, destLng)
        val speedMps = if (osrmProfile == "cycling") (16.0f * 1000f / 3600f) else (5.0f * 1000f / 3600f)
        OsmRouteResult(
            points = listOf(GeoPoint(startLat, startLng), GeoPoint(destLat, destLng)),
            distanceMeters = distFallback,
            durationSeconds = distFallback / speedMps,
            isFallback = true
        )
    }

    suspend fun fetchCyclingRoute(
        startLat: Double,
        startLng: Double,
        destLat: Double,
        destLng: Double
    ): OsmRouteResult = fetchRoute(startLat, startLng, destLat, destLng, profile = "cycling")

    /**
     * Calculates destination coordinates given a starting point, distance in meters, and bearing.
     */
    fun calculateDestinationForDistance(
        startLat: Double,
        startLng: Double,
        distanceMeters: Double,
        bearingDegrees: Double = 45.0
    ): Pair<Double, Double> {
        val dByR = distanceMeters / EARTH_RADIUS_METERS
        val latRad = Math.toRadians(startLat)
        val lngRad = Math.toRadians(startLng)
        val bearingRad = Math.toRadians(bearingDegrees)

        val destLatRad = kotlin.math.asin(
            sin(latRad) * cos(dByR) +
                cos(latRad) * sin(dByR) * cos(bearingRad)
        )
        val destLngRad = lngRad + atan2(
            sin(bearingRad) * sin(dByR) * cos(latRad),
            cos(dByR) - sin(latRad) * sin(destLatRad)
        )
        return Pair(Math.toDegrees(destLatRad), Math.toDegrees(destLngRad))
    }

    fun calculateHaversineDistance(
        lat1: Double, lon1: Double,
        lat2: Double, lon2: Double
    ): Float {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val rLat1 = Math.toRadians(lat1)
        val rLat2 = Math.toRadians(lat2)

        val a = sin(dLat / 2.0) * sin(dLat / 2.0) +
            cos(rLat1) * cos(rLat2) * sin(dLon / 2.0) * sin(dLon / 2.0)
        val c = 2.0 * atan2(sqrt(a), sqrt((1.0 - a).coerceAtLeast(0.0)))
        return (EARTH_RADIUS_METERS * c).toFloat()
    }
}
