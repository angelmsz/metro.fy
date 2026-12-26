package com.metrolist.shared.spotifyimport

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

object SpotifyPathfinderQueries {
    const val PATHFINDER_URL = "https://api-partner.spotify.com/pathfinder/v2/query"

    val LIBRARY_V3_HASHES =
        listOf(
            "83c39c86ce0bd2f045ba068154ef1bf7a75483951fa1c7f1bf28a77b9540f38c",
            "390c78e5b951029bad359785e69b07b536a509c581cbcd0aded5e5067f187455",
        )

    val PLAYLIST_CONTENTS_HASHES =
        listOf(
            "5c94045b048151be305a86df3e5c339309cbe07082e2f7975dbf14b055b06e6b",
            "e4b2953f160e58e38ac025d79b5a9b3aceee5c4c716598e9830bfceb69faff5f",
        )

    val LIBRARY_TRACKS_HASHES =
        listOf("087278b20b743578a6262c2b0b4bcd20d879c503cc359a2285baf083ef944240")

    val PLAYLIST_MUTATION_HASHES =
        listOf("47b2a1234b17748d332dd0431534f22450e9ecbb3d5ddcdacbd83368636a0990")

    val SEARCH_DESKTOP_HASHES =
        listOf("4801118d4a100f756e833d33984436a3899cff359c532f8fd3aaf174b60b3b49")

    val PROFILE_ATTRIBUTES_HASHES =
        listOf("08ffb4730af3746e04a8301396f20875dbbce10c75243803091a9274eacc8ac0")

    val SEARCH_SUGGESTIONS_HASHES =
        listOf("b50ebd72524415b132ddaca04158fd7aca529da28be322c9924643c0633df5bd")

    fun isPersistedQueryNotFound(root: JsonObject): Boolean {
        val errors = root["errors"] as? JsonArray ?: return false
        return errors.any { element ->
            val error = element as? JsonObject ?: return@any false
            val message = (error["message"] as? JsonPrimitive)?.contentOrNull
            val code =
                ((error["extensions"] as? JsonObject)?.get("code") as? JsonPrimitive)
                    ?.contentOrNull
            message?.contains("PersistedQueryNotFound", ignoreCase = true) == true ||
                code == "PERSISTED_QUERY_NOT_FOUND"
        }
    }
}
