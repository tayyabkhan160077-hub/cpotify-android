
package com.cpotify.app.playback

import android.content.ComponentName
import android.content.Context
import android.os.Looper

import androidx.core.content.ContextCompat

import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi

import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken

import com.cpotify.app.network.SessionManager
import com.google.common.util.concurrent.ListenableFuture

import org.json.JSONArray
import org.json.JSONObject

@UnstableApi
class PlaybackManager(context: Context) {

    companion object {

        const val VERSION = "2.0.1"

        private const val MAX_QUEUE_SIZE = 1000
    }

    private val appContext =
        context.applicationContext

    private val mainExecutor =
        ContextCompat.getMainExecutor(appContext)

    private var controllerFuture:
        ListenableFuture<MediaController>? = null

    private var controller:
        MediaController? = null

    private var connecting = false

    private var released = false

    private var muted = false

    private var previousVolume = 1.0f

    private var lastError: String? = null

    private var stateListener:
        ((JSONObject) -> Unit)? = null

    private var connectionListener:
        ((Boolean) -> Unit)? = null

    private val playerListener =
        object : Player.Listener {

            override fun onEvents(
                player: Player,
                events: Player.Events
            ) {

                publishState()
            }

            override fun onPlayerError(
                error: PlaybackException
            ) {

                lastError = when (error.errorCode) {

                    PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS ->
                        "Unable to access the music stream."

                    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ->
                        "Network connection failed."

                    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ->
                        "Music connection timed out."

                    PlaybackException.ERROR_CODE_DECODING_FAILED ->
                        "Unable to decode this audio file."

                    else ->
                        "Music playback failed."
                }

                publishState()
            }
        }

    private val controllerListener =
        object : MediaController.Listener {

            override fun onDisconnected(
                controller: MediaController
            ) {

                if (this@PlaybackManager.controller !== controller) {
                    return
                }

                controller.removeListener(
                    playerListener
                )

                this@PlaybackManager.controller = null

                connecting = false

                val future = controllerFuture

                controllerFuture = null

                future?.let {

                    MediaController.releaseFuture(it)
                }

                if (!released) {

                    connectionListener?.invoke(false)

                    publishState()
                }
            }
        }

    private fun requireMainThread() {

        check(
            Looper.myLooper() ==
                Looper.getMainLooper()
        ) {

            "PlaybackManager must be accessed on the main thread."
        }
    }

    fun connect() {

        requireMainThread()

        if (
            released ||
            connecting ||
            controller != null
        ) {

            return
        }

        connecting = true

        lastError = null

        publishState()

        val token = SessionToken(

            appContext,

            ComponentName(
                appContext,
                MusicService::class.java
            )
        )

        val future =
            MediaController.Builder(
                appContext,
                token
            )

                .setListener(
                    controllerListener
                )

                .buildAsync()

        controllerFuture = future

        future.addListener({

            if (
                !released &&
                controllerFuture === future
            ) {

                try {

                    val activeController =
                        future.get()

                    controller =
                        activeController

                    connecting = false

                    activeController.addListener(
                        playerListener
                    )

                    muted =
                        activeController.volume == 0f

                    if (
                        activeController.volume > 0f
                    ) {

                        previousVolume =
                            activeController.volume
                    }

                    lastError = null

                    connectionListener?.invoke(true)

                    publishState()

                } catch (_: Exception) {

                    controller = null

                    controllerFuture = null

                    connecting = false

                    MediaController.releaseFuture(
                        future
                    )

                    lastError =
                        "Unable to connect to the music service."

                    connectionListener?.invoke(false)

                    publishState()
                }
            }

        }, mainExecutor)
    }

    fun isConnected(): Boolean {

        requireMainThread()

        return controller != null &&
            !released
    }

    fun isConnecting(): Boolean {

        requireMainThread()

        return connecting
    }

    fun setStateListener(
        listener: ((JSONObject) -> Unit)?
    ) {

        requireMainThread()

        stateListener = listener

        publishState()
    }

    fun setConnectionListener(
        listener: ((Boolean) -> Unit)?
    ) {

        requireMainThread()

        connectionListener = listener

        listener?.invoke(
            isConnected()
        )
    }

    private fun perform(
        action: (MediaController) -> Boolean
    ): Boolean {

        requireMainThread()

        if (released) {

            return false
        }

        val activeController =
            controller ?: return false

        return try {

            lastError = null

            val result =
                action(activeController)

            publishState()

            result

        } catch (_: Exception) {

            lastError =
                "Unable to complete playback action."

            publishState()

            false
        }
    }

    fun playSong(
        song: JSONObject
    ): Boolean {

        val mediaItem =
            MediaItemFactory.createFromJson(song)
                ?: return false

        return perform { player ->

            if (
                !player.isCommandAvailable(
                    Player.COMMAND_SET_MEDIA_ITEM
                )
            ) {

                return@perform false
            }

            player.setMediaItem(
                mediaItem
            )

            player.prepare()

            player.play()

            true
        }
    }

    fun playQueue(

        songs: JSONArray,

        selectedSongId: String,

        shuffle: Boolean = false,

        startPositionMs: Long = 0L

    ): Boolean {

        if (
            !SessionManager.isValidSongId(
                selectedSongId
            )
        ) {

            return false
        }

        val queue =
            MediaItemFactory.createQueueFromJson(
                songs
            )

        if (queue.isEmpty()) {

            return false
        }

        val selectedIndex =
            MediaItemFactory.findSongIndex(

                queue,

                selectedSongId
            )

        if (selectedIndex < 0) {

            return false
        }

        return perform { player ->

            if (
                !player.isCommandAvailable(
                    Player.COMMAND_CHANGE_MEDIA_ITEMS
                )
            ) {

                return@perform false
            }

            player.shuffleModeEnabled =
                shuffle

            player.setMediaItems(

                queue,

                selectedIndex,

                startPositionMs.coerceAtLeast(0L)
            )

            player.prepare()

            player.play()

            true
        }
    }

    fun play(): Boolean {

        return perform { player ->

            if (player.mediaItemCount == 0) {

                return@perform false
            }

            when (player.playbackState) {

                Player.STATE_IDLE -> {

                    player.prepare()
                }

                Player.STATE_ENDED -> {

                    player.seekTo(
                        0L
                    )
                }
            }

            player.play()

            true
        }
    }

    fun pause(): Boolean {

        return perform { player ->

            player.pause()

            true
        }
    }

    fun toggle(): Boolean {

        requireMainThread()

        val player =
            controller ?: return false

        return if (player.playWhenReady) {

            pause()

        } else {

            play()
        }
    }

    fun stop(): Boolean {

        return perform { player ->

            player.pause()

            player.stop()

            true
        }
    }

    fun next(): Boolean {

        return perform { player ->

            if (
                !player.hasNextMediaItem() ||
                !player.isCommandAvailable(
                    Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM
                )
            ) {

                return@perform false
            }

            player.seekToNextMediaItem()

            true
        }
    }

    fun previous(): Boolean {

        return perform { player ->

            if (player.mediaItemCount == 0) {

                return@perform false
            }

            if (player.currentPosition > 3000L) {

                if (
                    !player.isCommandAvailable(
                        Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM
                    )
                ) {

                    return@perform false
                }

                player.seekTo(0L)

            } else if (
                player.hasPreviousMediaItem() &&
                player.isCommandAvailable(
                    Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM
                )
            ) {

                player.seekToPreviousMediaItem()

            } else {

                if (
                    !player.isCommandAvailable(
                        Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM
                    )
                ) {

                    return@perform false
                }

                player.seekTo(0L)
            }

            true
        }
    }

    fun seekTo(
        positionMs: Long
    ): Boolean {

        return perform { player ->

            if (
                player.mediaItemCount == 0 ||
                !player.isCurrentMediaItemSeekable ||
                !player.isCommandAvailable(
                    Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM
                )
            ) {

                return@perform false
            }

            val duration =
                player.duration

            val position =
                if (
                    duration != C.TIME_UNSET &&
                    duration > 0L
                ) {

                    positionMs.coerceIn(
                        0L,
                        duration
                    )

                } else {

                    positionMs.coerceAtLeast(0L)
                }

            player.seekTo(position)

            true
        }
    }

    fun seekToPercentage(
        percentage: Double
    ): Boolean {

        requireMainThread()

        if (!percentage.isFinite()) {

            return false
        }

        val player =
            controller ?: return false

        val duration =
            player.duration

        if (
            duration == C.TIME_UNSET ||
            duration <= 0L
        ) {

            return false
        }

        val position = (

            duration.toDouble() *
                percentage.coerceIn(
                    0.0,
                    100.0
                ) / 100.0

        ).toLong()

        return seekTo(position)
    }

    fun setShuffle(
        enabled: Boolean
    ): Boolean {

        return perform { player ->

            player.shuffleModeEnabled =
                enabled

            true
        }
    }

    fun toggleShuffle(): Boolean {

        requireMainThread()

        val player =
            controller ?: return false

        return setShuffle(
            !player.shuffleModeEnabled
        )
    }

    fun setRepeatMode(
        mode: String
    ): Boolean {

        val repeatMode = when (
            mode.lowercase(java.util.Locale.ROOT)
        ) {

            "off" ->
                Player.REPEAT_MODE_OFF

            "one" ->
                Player.REPEAT_MODE_ONE

            "all" ->
                Player.REPEAT_MODE_ALL

            else ->
                return false
        }

        return perform { player ->

            player.repeatMode =
                repeatMode

            true
        }
    }

    fun cycleRepeat(): Boolean {

        requireMainThread()

        val player =
            controller ?: return false

        val nextMode =
            when (player.repeatMode) {

                Player.REPEAT_MODE_OFF ->
                    "all"

                Player.REPEAT_MODE_ALL ->
                    "one"

                else ->
                    "off"
            }

        return setRepeatMode(
            nextMode
        )
    }

    fun setVolume(
        volume: Float
    ): Boolean {

        if (!volume.isFinite()) {

            return false
        }

        return perform { player ->

            val safeVolume =
                volume.coerceIn(
                    0f,
                    1f
                )

            if (safeVolume > 0f) {

                previousVolume =
                    safeVolume
            }

            player.volume =
                safeVolume

            muted =
                safeVolume == 0f

            true
        }
    }

    fun toggleMute(): Boolean {

        requireMainThread()

        val player =
            controller ?: return false

        return if (player.volume == 0f) {

            setVolume(

                previousVolume.takeIf {
                    it > 0f
                } ?: 1f
            )

        } else {

            previousVolume =
                player.volume

            setVolume(0f)
        }
    }

    fun setPlaybackSpeed(
        speed: Float
    ): Boolean {

        if (
            !speed.isFinite() ||
            speed !in 0.5f..2.0f
        ) {

            return false
        }

        return perform { player ->

            if (
                !player.isCommandAvailable(
                    Player.COMMAND_SET_SPEED_AND_PITCH
                )
            ) {

                return@perform false
            }

            player.setPlaybackSpeed(
                speed
            )

            true
        }
    }

    fun addToQueue(
        song: JSONObject
    ): Boolean {

        val item =
            MediaItemFactory.createFromJson(song)
                ?: return false

        return perform { player ->

            if (
                player.mediaItemCount >= MAX_QUEUE_SIZE ||
                !player.isCommandAvailable(
                    Player.COMMAND_CHANGE_MEDIA_ITEMS
                )
            ) {

                return@perform false
            }

            player.addMediaItem(
                item
            )

            true
        }
    }

    fun playNext(
        song: JSONObject
    ): Boolean {

        val item =
            MediaItemFactory.createFromJson(song)
                ?: return false

        return perform { player ->

            if (
                player.mediaItemCount >= MAX_QUEUE_SIZE ||
                !player.isCommandAvailable(
                    Player.COMMAND_CHANGE_MEDIA_ITEMS
                )
            ) {

                return@perform false
            }

            val insertIndex =
                if (player.mediaItemCount == 0) {

                    0

                } else {

                    (
                        player.currentMediaItemIndex + 1
                    ).coerceIn(
                        0,
                        player.mediaItemCount
                    )
                }

            player.addMediaItem(

                insertIndex,

                item
            )

            true
        }
    }

    fun removeFromQueue(
        index: Int
    ): Boolean {

        return perform { player ->

            if (
                index !in 0 until player.mediaItemCount ||
                index == player.currentMediaItemIndex ||
                !player.isCommandAvailable(
                    Player.COMMAND_CHANGE_MEDIA_ITEMS
                )
            ) {

                return@perform false
            }

            player.removeMediaItem(
                index
            )

            true
        }
    }

    fun moveQueueItem(

        fromIndex: Int,

        toIndex: Int

    ): Boolean {

        return perform { player ->

            val count =
                player.mediaItemCount

            if (
                fromIndex !in 0 until count ||
                toIndex !in 0 until count ||
                fromIndex == player.currentMediaItemIndex ||
                toIndex == player.currentMediaItemIndex ||
                !player.isCommandAvailable(
                    Player.COMMAND_CHANGE_MEDIA_ITEMS
                )
            ) {

                return@perform false
            }

            if (fromIndex != toIndex) {

                player.moveMediaItem(

                    fromIndex,

                    toIndex
                )
            }

            true
        }
    }

    fun playQueueItem(
        index: Int
    ): Boolean {

        return perform { player ->

            if (
                index !in 0 until player.mediaItemCount ||
                !player.isCommandAvailable(
                    Player.COMMAND_SEEK_TO_MEDIA_ITEM
                )
            ) {

                return@perform false
            }

            player.seekToDefaultPosition(
                index
            )

            if (
                player.playbackState ==
                    Player.STATE_IDLE
            ) {

                player.prepare()
            }

            player.play()

            true
        }
    }

    fun clearQueue(): Boolean {

        return perform { player ->

            if (
                !player.isCommandAvailable(
                    Player.COMMAND_CHANGE_MEDIA_ITEMS
                )
            ) {

                return@perform false
            }

            if (player.mediaItemCount == 0) {

                return@perform true
            }

            val currentIndex =
                player.currentMediaItemIndex

            val count =
                player.mediaItemCount

            if (currentIndex + 1 < count) {

                player.removeMediaItems(

                    currentIndex + 1,

                    count
                )
            }

            if (currentIndex > 0) {

                player.removeMediaItems(

                    0,

                    currentIndex
                )
            }

            true
        }
    }

    fun resetPlayback(): Boolean {

        return perform { player ->

            player.pause()

            player.stop()

            player.clearMediaItems()

            true
        }
    }

    fun getCurrentSong(): JSONObject? {

        requireMainThread()

        val item =
            controller?.currentMediaItem
                ?: return null

        return MediaItemFactory.toJson(
            item
        )
    }

    fun getQueue(): JSONArray {

        requireMainThread()

        val player =
            controller ?: return JSONArray()

        val queue =
            mutableListOf<MediaItem>()

        for (
            index in 0 until
                player.mediaItemCount.coerceAtMost(
                    MAX_QUEUE_SIZE
                )
        ) {

            queue.add(

                player.getMediaItemAt(index)
            )
        }

        return MediaItemFactory.queueToJson(
            queue
        )
    }

    fun getPlaybackState(): JSONObject {

        requireMainThread()

        val player =
            controller

        val duration =
            player?.duration ?: 0L

        val safeDuration =
            if (
                duration == C.TIME_UNSET ||
                duration < 0L
            ) {

                0L

            } else {

                duration
            }

        val position =
            player?.currentPosition
                ?.coerceAtLeast(0L) ?: 0L

        val bufferedPosition =
            player?.bufferedPosition
                ?.coerceAtLeast(0L) ?: 0L

        val progress =
            if (safeDuration > 0L) {

                (
                    position.toDouble() /
                        safeDuration.toDouble() *
                        100.0
                ).coerceIn(
                    0.0,
                    100.0
                )

            } else {

                0.0
            }

        val state =
            when (player?.playbackState) {

                Player.STATE_BUFFERING ->
                    "buffering"

                Player.STATE_READY ->
                    "ready"

                Player.STATE_ENDED ->
                    "ended"

                else ->
                    "idle"
            }

        val repeatMode =
            when (player?.repeatMode) {

                Player.REPEAT_MODE_ONE ->
                    "one"

                Player.REPEAT_MODE_ALL ->
                    "all"

                else ->
                    "off"
            }

        val volume =
            player?.volume ?: 1f

        return JSONObject().apply {

            put(
                "version",
                VERSION
            )

            put(
                "engine",
                "native-media3"
            )

            put(
                "connected",
                player != null
            )

            put(
                "connecting",
                connecting
            )

            put(
                "state",
                state
            )

            put(
                "playing",
                player?.isPlaying ?: false
            )

            put(
                "playWhenReady",
                player?.playWhenReady ?: false
            )

            put(
                "loading",
                player?.playbackState ==
                    Player.STATE_BUFFERING
            )

            put(
                "positionMs",
                position
            )

            put(
                "durationMs",
                safeDuration
            )

            put(
                "bufferedPositionMs",
                bufferedPosition
            )

            put(
                "currentTime",
                position / 1000.0
            )

            put(
                "duration",
                safeDuration / 1000.0
            )

            put(
                "progress",
                progress
            )

            put(
                "volume",
                volume.toDouble()
            )

            put(
                "muted",
                volume == 0f
            )

            put(
                "shuffle",
                player?.shuffleModeEnabled ?: false
            )

            put(
                "repeatMode",
                repeatMode
            )

            put(
                "playbackSpeed",
                player?.playbackParameters
                    ?.speed?.toDouble() ?: 1.0
            )

            put(
                "seekable",
                player?.isCurrentMediaItemSeekable
                    ?: false
            )

            put(
                "queueIndex",
                if (
                    player != null &&
                    player.mediaItemCount > 0
                ) {

                    player.currentMediaItemIndex

                } else {

                    -1
                }
            )

            put(
                "queueSize",
                player?.mediaItemCount ?: 0
            )

            put(
                "hasNext",
                player?.hasNextMediaItem() ?: false
            )

            put(
                "hasPrevious",
                player?.hasPreviousMediaItem() ?: false
            )

            put(
                "currentSong",
                getCurrentSong() ?: JSONObject.NULL
            )

            put(
                "error",
                lastError ?: JSONObject.NULL
            )
        }
    }

    fun refresh() {

        requireMainThread()

        publishState()
    }

    private fun publishState() {

        if (released) {

            return
        }

        stateListener?.invoke(
            getPlaybackState()
        )
    }

    fun release() {

        requireMainThread()

        if (released) {

            return
        }

        released = true

        controller?.removeListener(
            playerListener
        )

        controller = null

        connecting = false

        stateListener = null

        connectionListener = null

        controllerFuture?.let {

            MediaController.releaseFuture(
                it
            )
        }

        controllerFuture = null
    }
}
