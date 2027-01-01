
package com.cpotify.app.network

import android.net.Uri
import android.webkit.CookieManager

object SessionManager {

    const val VERSION = "2.0.1"

    const val BASE_URL = "https://cpotify.cu.ma"

    private const val TRUSTED_HOST = "cpotify.cu.ma"

    private const val STREAM_PATH = "/api/stream.php"

    private const val ARTWORK_PATH = "/api/artwork.php"

    private const val MAX_SONG_ID =
        "18446744073709551615"

    private val songIdPattern =
        Regex("^[1-9][0-9]{0,19}$")

    fun isTrustedUrl(url: String): Boolean {

        return try {

            val uri = Uri.parse(url)

            uri.scheme.equals("https", true) &&
                uri.host.equals(TRUSTED_HOST, true) &&
                uri.userInfo == null &&
                (uri.port == -1 || uri.port == 443)

        } catch (_: Exception) {

            false
        }
    }

    fun isValidSongId(songId: String): Boolean {

        if (!songIdPattern.matches(songId)) {
            return false
        }

        if (
            songId.length == 20 &&
            songId.compareTo(MAX_SONG_ID) > 0
        ) {
            return false
        }

        return true
    }

    fun getStreamUrl(songId: String): String {

        require(isValidSongId(songId)) {
            "Invalid song ID."
        }

        return Uri.parse(BASE_URL + STREAM_PATH)
            .buildUpon()
            .appendQueryParameter("song_id", songId)
            .build()
            .toString()
    }

    fun getArtworkUrl(
        songId: String,
        revision: String? = null
    ): String {

        require(isValidSongId(songId)) {
            "Invalid song ID."
        }

        val builder = Uri.parse(
            BASE_URL + ARTWORK_PATH
        )
            .buildUpon()
            .appendQueryParameter("song_id", songId)

        if (
            revision != null &&
            revision.matches(Regex("^[a-fA-F0-9]{24}$"))
        ) {

            builder.appendQueryParameter(
                "v",
                revision
            )
        }

        return builder.build().toString()
    }

    fun getSessionCookie(url: String): String? {

        if (!isTrustedUrl(url)) {
            return null
        }

        return try {

            CookieManager.getInstance()
                .getCookie(url)
                ?.trim()
                ?.takeIf {

                    it.isNotEmpty() &&
                        !it.contains('\r') &&
                        !it.contains('\n')
                }

        } catch (_: Exception) {

            null
        }
    }

    fun hasSessionCookie(): Boolean {

        return !getSessionCookie(
            BASE_URL + STREAM_PATH
        ).isNullOrBlank()
    }

    fun getRequestHeaders(
        url: String
    ): Map<String, String> {

        require(isTrustedUrl(url)) {
            "Untrusted CPOTIFY URL."
        }

        val headers = mutableMapOf<String, String>()

        headers["Accept"] = "*/*"

        headers["User-Agent"] =
            "CPOTIFYAndroid/2.0.1"

        getSessionCookie(url)?.let { cookie ->

            headers["Cookie"] = cookie
        }

        return headers.toMap()
    }

    fun synchronizeCookies() {

        try {

            CookieManager.getInstance().flush()

        } catch (_: Exception) {

            // Cookie persistence unavailable.
        }
    }
}
