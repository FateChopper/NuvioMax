package com.nuvio.app.features.tmdb

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class WatchOffersTest {
    private val answer = Json { ignoreUnknownKeys = true }.decodeFromString<TmdbWatchProviders>(
        """{"id":550,"results":{
          "GB":{"link":"https://www.themoviedb.org/movie/550/watch?locale=GB",
            "flatrate":[
              {"logo_path":"/ads.jpg","provider_id":1796,"provider_name":"Netflix Standard with Ads","display_priority":9},
              {"logo_path":"/disney.jpg","provider_id":337,"provider_name":"Disney Plus","display_priority":1},
              {"logo_path":"/netflix.jpg","provider_id":8,"provider_name":"Netflix","display_priority":0}],
            "ads":[{"logo_path":null,"provider_id":1,"provider_name":"Channel 4","display_priority":3}],
            "buy":[{"logo_path":"/apple.jpg","provider_id":2,"provider_name":"Apple TV","display_priority":2}]},
          "US":{"link":"x","rent":[{"provider_name":"Apple TV"}]}}}""",
    )

    @Test
    fun eachServiceIsListedOnceInTheOrderOfTheCountry() {
        val offers = answer.offersIn("gb")!!
        assertEquals(listOf("Netflix", "Disney Plus", "Channel 4"), offers.services.map { it.name })
        assertEquals(listOf(false, false, true), offers.services.map { it.isFree })
        assertEquals("https://image.tmdb.org/t/p/w154/netflix.jpg", offers.services.first().logo)
    }

    @Test
    fun buyingAndRentingIsNotStreaming() {
        assertNull(answer.offersIn("US"))
        assertNull(answer.offersIn("GR"))
    }
}
