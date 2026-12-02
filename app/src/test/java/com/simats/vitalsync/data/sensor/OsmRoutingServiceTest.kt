package com.simats.vitalsync.data.sensor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OsmRoutingServiceTest {

    @Test
    fun normalizeSearchQueriesExpandsLocalShortNamesWhileKeepingRawInput() {
        val tNagar = OsmRoutingService.normalizeSearchQueries("tnagar")
        assertTrue(tNagar.contains("T Nagar"))
        assertTrue(tNagar.contains("tnagar"))

        val kkNagar = OsmRoutingService.normalizeSearchQueries("kknagar")
        assertTrue(kkNagar.contains("K. K. Nagar"))
        assertTrue(kkNagar.contains("kknagar"))

        val annaNagar = OsmRoutingService.normalizeSearchQueries("anna nagar")
        assertTrue(annaNagar.contains("Anna Nagar"))

        val cmbt = OsmRoutingService.normalizeSearchQueries("cmbt")
        assertTrue(cmbt.contains("Koyambedu"))
        assertTrue(cmbt.contains("cmbt"))

        val omr = OsmRoutingService.normalizeSearchQueries("omr")
        assertTrue(omr.contains("Old Mahabalipuram Road"))

        val ecr = OsmRoutingService.normalizeSearchQueries("ecr")
        assertTrue(ecr.contains("East Coast Road"))

        val multiWord = OsmRoutingService.normalizeSearchQueries("tnagar bus stand")
        assertTrue(multiWord.contains("T Nagar bus stand"))
        assertTrue(multiWord.contains("tnagar bus stand"))
    }

    @Test
    fun parsesPhotonGeoJsonCoordinatesAndBuildsAreaSubtitle() {
        val samplePhotonJson = """
            {
              "features": [
                {
                  "geometry": { "type": "Point", "coordinates": [80.2116, 13.0355] },
                  "properties": {
                    "osm_key": "railway",
                    "osm_value": "station",
                    "name": "Ashok Nagar Metro",
                    "district": "Ashok Nagar",
                    "city": "Chennai",
                    "state": "Tamil Nadu",
                    "country": "India"
                  }
                }
              ]
            }
        """.trimIndent()

        val parsed = OsmRoutingService.parsePhotonResponse(samplePhotonJson)
        assertEquals(1, parsed.size)
        assertEquals("Ashok Nagar Metro", parsed[0].shortTitle)
        assertEquals(13.0355, parsed[0].latitude, 0.0001)
        assertEquals(80.2116, parsed[0].longitude, 0.0001)
        assertEquals("railway", parsed[0].osmClass)
        assertEquals("station", parsed[0].osmType)
        assertTrue(parsed[0].areaSubtitle.contains("Chennai"))
    }

    @Test
    fun ranksNearbyChennaiResultAheadOfDistantBengaluruResult() {
        val currentLat = 13.0405 // Near Kodambakkam / T Nagar, Chennai
        val currentLon = 80.2230

        val candidates = listOf(
            NominatimPlace(
                displayName = "Ashok Nagar, Bengaluru, Karnataka, India",
                latitude = 12.9716,
                longitude = 77.6100,
                shortTitle = "Ashok Nagar",
                areaSubtitle = "Bengaluru, Karnataka",
                osmClass = "place",
                osmType = "suburb"
            ),
            NominatimPlace(
                displayName = "Ashok Nagar Metro, Ashok Nagar, Chennai, Tamil Nadu, India",
                latitude = 13.0355,
                longitude = 80.2116,
                shortTitle = "Ashok Nagar Metro",
                areaSubtitle = "Ashok Nagar, Chennai, Tamil Nadu",
                osmClass = "railway",
                osmType = "station"
            )
        )

        val ranked = OsmRoutingService.rankAndFormatPlaces(
            candidates = candidates,
            queryVariants = listOf("Ashok Nagar", "ashoknagar"),
            biasLat = currentLat,
            biasLon = currentLon
        )

        assertEquals("Ashok Nagar Metro", ranked.first().shortTitle)
        assertTrue(ranked.first().areaSubtitle.contains("km") || ranked.first().areaSubtitle.contains("m"))
    }

    @Test
    fun prefersSpecificLocalityOrStationOverAdministrativeBoundaryCentroidForGuindy() {
        val currentLat = 13.0200
        val currentLon = 80.2250

        val boundaryCentroidShiftedNorth = NominatimPlace(
            displayName = "Guindy, Chennai, Tamil Nadu, India",
            latitude = 13.0285, // Shifted north past Saidapet toward Nandanam
            longitude = 80.2330,
            shortTitle = "Guindy",
            areaSubtitle = "Chennai District, Tamil Nadu",
            osmClass = "boundary",
            osmType = "administrative",
            extentSpanDeg = 0.08
        )
        val specificSuburb = NominatimPlace(
            displayName = "Guindy, Chennai, Tamil Nadu, India",
            latitude = 13.0067,
            longitude = 80.2206,
            shortTitle = "Guindy",
            areaSubtitle = "Guindy, Chennai, Tamil Nadu",
            osmClass = "place",
            osmType = "suburb",
            extentSpanDeg = 0.01
        )
        val specificStation = NominatimPlace(
            displayName = "Guindy Railway Station, Guindy, Chennai",
            latitude = 13.0088,
            longitude = 80.2128,
            shortTitle = "Guindy",
            areaSubtitle = "Guindy, Chennai",
            osmClass = "railway",
            osmType = "station"
        )

        val ranked = OsmRoutingService.rankAndFormatPlaces(
            candidates = listOf(boundaryCentroidShiftedNorth, specificSuburb, specificStation),
            queryVariants = listOf("guindy"),
            biasLat = currentLat,
            biasLon = currentLon
        )

        assertTrue(ranked.isNotEmpty())
        assertTrue("Expected station or suburb first, got ${ranked.first().osmClass}/${ranked.first().osmType}",
            ranked.first().osmClass != "boundary" && ranked.first().osmType != "administrative"
        )
        assertTrue("Expected coordinate in real Guindy (~13.006-13.009), got ${ranked.first().latitude}",
            ranked.first().latitude < 13.015
        )
    }
}
