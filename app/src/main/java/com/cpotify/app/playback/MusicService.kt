
package com.cpotify.app.playback

import android.app.PendingIntent
import android.content.Intent
import android.util.Log

import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi

import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory

import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

import com.cpotify.app.MainActivity
import com.cpotify.app.network.AuthenticatedDataSource
import com.cpotify.app.network.SessionManager

import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

@UnstableApi
class MusicService : MediaSessionService() {

    companion object {

        const val VERSION = "2.0.1"

        private const val TAG =
            "CPOTIFYMusicService"

        private const val SESSION_ID =
            "CPOTIFY_NATIVE_PLAYBACK"

        private const val MAX_QUEUE_SIZE =
            1000
    }

    private var player:
        ExoPlayer? = null

    private var mediaSession:
        MediaSession? = null

    private val playerListener =
        object : Player.Listener {

            override fun onIsPlayingChanged(
                isPlaying: Boolean
            ) {

                Log.d(
                    TAG,
                    "Playback active: $isPlaying"
                )
            }

            override fun onPlaybackStateChanged(
                playbackState: Int
            ) {

                val state = when (
                    playbackState
                ) {

                    Player.STATE_IDLE ->
                        "IDLE"

                    Player.STATE_BUFFERING ->
                        "BUFFERING"

                    Player.STATE_READY ->
                        "READY"

                    Player.STATE_ENDED ->
                        "ENDED"

                    else ->
                        "UNKNOWN"
                }

                Log.d(
                    TAG,
                    "Playback state: $state"
                )
            }

            override fun onMediaItemTransition(

                mediaItem: MediaItem?,

                reason: Int

            ) {

                Log.d(
                    TAG,
                    "Native media item changed."
                )
            }

            override fun onPlayerError(
                error: PlaybackException
            ) {

                val authenticationFailed =
                    containsAuthenticationError(
                        error
                    )

                val securityFailed =
                    containsSecurityError(
                        error
                    )

                when {

                    authenticationFailed -> {

                        Log.w(
                            TAG,
                            "Music authentication failed."
                        )

                        player?.pause()
                    }

                    securityFailed -> {

                        Log.w(
                            TAG,
                            "Unsafe music request rejected."
                        )

                        player?.pause()
                    }

                    else -> {

                        Log.e(
                            TAG,
                            "Playback error: ${error.errorCodeName}"
                        )
                    }
                }
            }
        }

    override fun onCreate() {

        super.onCreate()

        initializePlayer()

        initializeMediaSession()

        Log.d(
            TAG,
            "Authenticated native music service initialized."
        )
    }

    private fun initializePlayer() {

        if (player != null) {

            return
        }

        val audioAttributes =
            AudioAttributes.Builder()

                .setUsage(
                    C.USAGE_MEDIA
                )

                .setContentType(
                    C.AUDIO_CONTENT_TYPE_MUSIC
                )

                .build()

        val dataSourceFactory =
            AuthenticatedDataSource
                .createFactory()

        val mediaSourceFactory =
            DefaultMediaSourceFactory(
                dataSourceFactory
            )

        player = ExoPlayer.Builder(this)

            .setMediaSourceFactory(
                mediaSourceFactory
            )

            .setAudioAttributes(

                audioAttributes,

                true
            )

            .setHandleAudioBecomingNoisy(
                true
            )

            .setWakeMode(
                C.WAKE_MODE_LOCAL
            )

            .build()

            .apply {

                playWhenReady = false

                repeatMode =
                    Player.REPEAT_MODE_OFF

                shuffleModeEnabled = false

                volume = 1.0f

                addListener(
                    playerListener
                )
            }
    }

    private fun initializeMediaSession() {

        if (mediaSession != null) {

            return
        }

        val activePlayer =
            player ?: return

        val activityIntent =
            Intent(

                this,

                MainActivity::class.java

            ).apply {

                flags =
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            }

        val sessionActivity =
            PendingIntent.getActivity(

                this,

                2001,

                activityIntent,

                PendingIntent.FLAG_UPDATE_CURRENT or
                    PendingIntent.FLAG_IMMUTABLE
            )

        mediaSession =
            MediaSession.Builder(

                this,

                activePlayer
            )

                .setId(
                    SESSION_ID
                )

                .setSessionActivity(
                    sessionActivity
                )

                .setCallback(
                    sessionCallback
                )

                .build()
    }

    private fun isOwnController(

        controller:
            MediaSession.ControllerInfo

    ): Boolean {

        return controller.uid ==
            applicationInfo.uid &&

            controller.packageName ==
                packageName
    }

    private val sessionCallback =
        object : MediaSession.Callback {

            override fun onConnect(

                session: MediaSession,

                controller:
                    MediaSession.ControllerInfo

            ): MediaSession.ConnectionResult {

                val ownController =
                    isOwnController(
                        controller
                    )

                if (
                    !ownController &&
                    !controller.isTrusted
                ) {

                    return MediaSession
                        .ConnectionResult
                        .reject()
                }

                if (ownController) {

                    return super.onConnect(

                        session,

                        controller
                    )
                }

                val playbackCommands =
                    Player.Commands.Builder()

                        .addAll(
                            session.player
                                .availableCommands
                        )

                        .remove(
                            Player.COMMAND_SET_MEDIA_ITEM
                        )

                        .remove(
                            Player.COMMAND_CHANGE_MEDIA_ITEMS
                        )

                        .build()

                return MediaSession
                    .ConnectionResult
                    .AcceptedResultBuilder(
                        session
                    )

                    .setAvailablePlayerCommands(
                        playbackCommands
                    )

                    .build()
            }

            override fun onAddMediaItems(

                mediaSession: MediaSession,

                controller:
                    MediaSession.ControllerInfo,

                mediaItems: List<MediaItem>

            ): ListenableFuture<List<MediaItem>> {

                if (!isOwnController(controller)) {

                    return Futures.immediateFailedFuture(

                        java.lang.SecurityException(
                            "Media item modification denied."
                        )
                    )
                }

                if (
                    mediaItems.size >
                        MAX_QUEUE_SIZE
                ) {

                    return Futures.immediateFailedFuture(

                        IllegalArgumentException(
                            "Music queue limit exceeded."
                        )
                    )
                }

                return try {

                    val resolvedItems =
                        mediaItems.map { item ->

                            resolveMediaItem(
                                item
                            )
                        }

                    Futures.immediateFuture(
                        resolvedItems
                    )

                } catch (error: Exception) {

                    Futures.immediateFailedFuture(
                        error
                    )
                }
            }
        }

    private fun resolveMediaItem(

        item: MediaItem

    ): MediaItem {

        val songId =
            item.mediaId

        require(

            SessionManager.isValidSongId(
                songId
            )

        ) {

            "Invalid CPOTIFY song ID."
        }

        val songJson =
            MediaItemFactory.toJson(
                item
            )

        val song =
            MediaItemFactory.fromJson(
                songJson
            )

                ?: throw IllegalArgumentException(
                    "Invalid music metadata."
                )

        return MediaItemFactory.create(
            song
        )
    }

    private fun containsAuthenticationError(

        error: Throwable

    ): Boolean {

        var cause: Throwable? =
            error

        var depth = 0

        while (
            cause != null &&
            depth < 20
        ) {

            if (
                cause is
                    AuthenticatedDataSource
                        .AuthenticationException
            ) {

                return true
            }

            val nextCause =
                cause.cause

            if (nextCause === cause) {

                break
            }

            cause = nextCause

            depth++
        }

        return false
    }

    private fun containsSecurityError(

        error: Throwable

    ): Boolean {

        var cause: Throwable? =
            error

        var depth = 0

        while (
            cause != null &&
            depth < 20
        ) {

            if (
                cause is
                    AuthenticatedDataSource
                        .SecurityException
            ) {

                return true
            }

            val nextCause =
                cause.cause

            if (nextCause === cause) {

                break
            }

            cause = nextCause

            depth++
        }

        return false
    }

    override fun onGetSession(

        controllerInfo:
            MediaSession.ControllerInfo

    ): MediaSession? {

        return mediaSession
    }

    override fun onTaskRemoved(

        rootIntent: Intent?

    ) {

        val activePlayer =
            player

        val shouldContinuePlayback =
            activePlayer != null &&

                activePlayer.playWhenReady &&

                activePlayer.mediaItemCount > 0 &&

                activePlayer.playbackState !=
                    Player.STATE_ENDED &&

                activePlayer.playbackState !=
                    Player.STATE_IDLE

        if (!shouldContinuePlayback) {

            activePlayer?.pause()

            stopSelf()
        }
    }

    override fun onDestroy() {

        Log.d(
            TAG,
            "Releasing authenticated music service."
        )

        mediaSession?.release()

        mediaSession = null

        player?.let { activePlayer ->

            activePlayer.removeListener(
                playerListener
            )

            activePlayer.release()
        }

        player = null

        super.onDestroy()
    }
}
