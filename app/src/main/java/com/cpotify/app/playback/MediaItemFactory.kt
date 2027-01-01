
package com.cpotify.app.playback

import android.net.Uri
import android.os.Bundle

import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata

import com.cpotify.app.network.SessionManager

import org.json.JSONArray
import org.json.JSONObject

object MediaItemFactory {

    const val VERSION = "2.0.1"

    private const val MAX_QUEUE_SIZE = 1000

    private const val MAX_TEXT_LENGTH = 255

    private const val UNKNOWN_TITLE =
        "Unknown Title"

    private const val UNKNOWN_ARTIST =
        "Unknown Artist"

    private const val UNKNOWN_ALBUM =
        "Unknown Album"

    private val revisionPattern =
        Regex("^[a-fA-F0-9]{24}$")

    data class Song(

        val id: String,

        val title: String,

        val artist: String,

        val album: String,

        val categoryId: String? = null,

        val playlistName: String? = null,

        val durationMs: Long = 0L,

        val hasCover: Boolean = false,

        val artworkRevision: String? = null
    )

    private fun cleanText(

        value: String?,

        fallback: String = ""

    ): String {

        return value
            ?.trim()
            ?.replace(
                Regex("[\\p{Cc}]"),
                " "
            )
            ?.take(MAX_TEXT_LENGTH)
            ?.takeIf {
                it.isNotBlank()
            }
            ?: fallback
    }

    private fun readString(

        json: JSONObject,

        vararg keys: String

    ): String? {

        for (key in keys) {

            if (
                !json.has(key) ||
                json.isNull(key)
            ) {
                continue
            }

            val value = json.opt(key)

            val text = when (value) {

                is String -> value

                is Int -> value.toString()

                is Long -> value.toString()

                else -> null
            }

            if (!text.isNullOrBlank()) {

                return text.trim()
            }
        }

        return null
    }

    private fun readBoolean(

        json: JSONObject,

        vararg keys: String

    ): Boolean {

        for (key in keys) {

            if (
                !json.has(key) ||
                json.isNull(key)
            ) {
                continue
            }

            return when (
                val value = json.opt(key)
            ) {

                is Boolean -> value

                is Number ->
                    value.toDouble() == 1.0

                is String ->

                    value.equals("true", true) ||
                        value == "1"

                else -> false
            }
        }

        return false
    }

    private fun readDuration(

        json: JSONObject

    ): Long {

        val maxDurationMs =
            4294967295L * 1000L

        val milliseconds = readString(

            json,

            "durationMs",

            "duration_ms"

        )?.toLongOrNull()

        if (
            milliseconds != null &&
            milliseconds in 1L..maxDurationMs
        ) {

            return milliseconds
        }

        val seconds = readString(

            json,

            "durationSeconds",

            "duration_seconds"

        )?.toLongOrNull() ?: 0L

        if (
            seconds <= 0L ||
            seconds > 4294967295L
        ) {

            return 0L
        }

        return seconds * 1000L
    }

    private fun normalizeRevision(

        value: String?

    ): String? {

        return value
            ?.trim()
            ?.takeIf {

                revisionPattern.matches(it)
            }
            ?.lowercase(
                java.util.Locale.ROOT
            )
    }

    fun fromJson(

        json: JSONObject

    ): Song? {

        val songId = readString(

            json,

            "id",

            "songId",

            "song_id"

        ) ?: return null

        if (
            !SessionManager.isValidSongId(
                songId
            )
        ) {

            return null
        }

        val categoryId = readString(

            json,

            "categoryId",

            "category_id"

        )?.takeIf {

            SessionManager.isValidSongId(it)
        }

        val artworkRevision =
            normalizeRevision(

                readString(

                    json,

                    "artworkRevision",

                    "artwork_revision"
                )
            )

        return Song(

            id = songId,

            title = cleanText(

                readString(json, "title"),

                UNKNOWN_TITLE
            ),

            artist = cleanText(

                readString(json, "artist"),

                UNKNOWN_ARTIST
            ),

            album = cleanText(

                readString(json, "album"),

                UNKNOWN_ALBUM
            ),

            categoryId = categoryId,

            playlistName = cleanText(

                readString(

                    json,

                    "playlistName",

                    "playlist_name",

                    "categoryName",

                    "category_name"
                )

            ).takeIf {

                it.isNotBlank()
            },

            durationMs = readDuration(json),

            hasCover = readBoolean(

                json,

                "hasCover",

                "has_cover"
            ),

            artworkRevision = artworkRevision
        )
    }

    fun fromJsonString(

        json: String

    ): Song? {

        if (
            json.isBlank() ||
            json.length > 16384
        ) {

            return null
        }

        return try {

            fromJson(
                JSONObject(json)
            )

        } catch (_: Exception) {

            null
        }
    }

    fun create(

        song: Song

    ): MediaItem {

        require(

            SessionManager.isValidSongId(
                song.id
            )

        ) {

            "Invalid CPOTIFY song ID."
        }

        val streamUrl =
            SessionManager.getStreamUrl(
                song.id
            )

        val title = cleanText(

            song.title,

            UNKNOWN_TITLE
        )

        val artist = cleanText(

            song.artist,

            UNKNOWN_ARTIST
        )

        val album = cleanText(

            song.album,

            UNKNOWN_ALBUM
        )

        val extras = Bundle().apply {

            putString(
                "song_id",
                song.id
            )

            putString(
                "category_id",
                song.categoryId
            )

            putString(
                "playlist_name",
                song.playlistName
            )

            putLong(
                "duration_ms",
                song.durationMs.coerceAtLeast(0L)
            )

            putBoolean(
                "has_cover",
                song.hasCover
            )

            putString(
                "artwork_revision",
                normalizeRevision(
                    song.artworkRevision
                )
            )

            putString(
                "source",
                "cpotify"
            )
        }

        val metadataBuilder =
            MediaMetadata.Builder()

                .setTitle(title)

                .setDisplayTitle(title)

                .setArtist(artist)

                .setAlbumTitle(album)

                .setIsPlayable(true)

                .setIsBrowsable(false)

                .setMediaType(
                    MediaMetadata.MEDIA_TYPE_MUSIC
                )

                .setExtras(extras)

        if (song.hasCover) {

            val artworkUrl =
                SessionManager.getArtworkUrl(

                    song.id,

                    normalizeRevision(
                        song.artworkRevision
                    )
                )

            metadataBuilder.setArtworkUri(

                Uri.parse(artworkUrl)
            )
        }

        return MediaItem.Builder()

            .setMediaId(song.id)

            .setUri(streamUrl)

            .setMediaMetadata(

                metadataBuilder.build()
            )

            .build()
    }

    fun createFromJson(

        json: JSONObject

    ): MediaItem? {

        val song = fromJson(json)
            ?: return null

        return create(song)
    }

    fun createQueue(

        songs: List<Song>

    ): List<MediaItem> {

        val queue =
            mutableListOf<MediaItem>()

        val addedIds =
            HashSet<String>()

        for (song in songs) {

            if (
                queue.size >= MAX_QUEUE_SIZE
            ) {

                break
            }

            if (
                !SessionManager.isValidSongId(
                    song.id
                )
            ) {

                continue
            }

            if (!addedIds.add(song.id)) {

                continue
            }

            queue.add(

                create(song)
            )
        }

        return queue.toList()
    }

    fun createQueueFromJson(

        json: JSONArray

    ): List<MediaItem> {

        val songs =
            mutableListOf<Song>()

        val addedIds =
            HashSet<String>()

        for (index in 0 until json.length()) {

            if (
                songs.size >= MAX_QUEUE_SIZE
            ) {

                break
            }

            val item =
                json.optJSONObject(index)
                    ?: continue

            val song =
                fromJson(item)
                    ?: continue

            if (addedIds.add(song.id)) {

                songs.add(song)
            }
        }

        return createQueue(songs)
    }

    fun createQueueFromJsonString(

        json: String

    ): List<MediaItem> {

        if (
            json.isBlank() ||
            json.length > 2000000
        ) {

            return emptyList()
        }

        return try {

            createQueueFromJson(

                JSONArray(json)
            )

        } catch (_: Exception) {

            emptyList()
        }
    }

    fun findSongIndex(

        queue: List<MediaItem>,

        songId: String

    ): Int {

        if (
            !SessionManager.isValidSongId(
                songId
            )
        ) {

            return -1
        }

        return queue.indexOfFirst {

            it.mediaId == songId
        }
    }

    fun toJson(

        mediaItem: MediaItem

    ): JSONObject {

        val metadata =
            mediaItem.mediaMetadata

        val extras =
            metadata.extras

        return JSONObject().apply {

            put(
                "id",
                mediaItem.mediaId
            )

            put(
                "title",
                metadata.title?.toString()
                    ?: UNKNOWN_TITLE
            )

            put(
                "artist",
                metadata.artist?.toString()
                    ?: UNKNOWN_ARTIST
            )

            put(
                "album",
                metadata.albumTitle?.toString()
                    ?: UNKNOWN_ALBUM
            )

            put(
                "categoryId",
                extras?.getString(
                    "category_id"
                ) ?: JSONObject.NULL
            )

            put(
                "playlistName",
                extras?.getString(
                    "playlist_name"
                ) ?: JSONObject.NULL
            )

            put(
                "durationMs",
                extras?.getLong(
                    "duration_ms",
                    0L
                ) ?: 0L
            )

            put(
                "hasCover",
                extras?.getBoolean(
                    "has_cover",
                    false
                ) ?: false
            )

            put(
                "artworkRevision",
                extras?.getString(
                    "artwork_revision"
                ) ?: JSONObject.NULL
            )
        }
    }

    fun queueToJson(

        queue: List<MediaItem>

    ): JSONArray {

        return JSONArray().apply {

            queue.take(MAX_QUEUE_SIZE)
                .forEach { item ->

                    put(
                        toJson(item)
                    )
                }
        }
    }
}
