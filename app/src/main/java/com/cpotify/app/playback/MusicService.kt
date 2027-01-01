
package com.cpotify.app.playback

import android.app.PendingIntent
import android.content.Intent
import android.util.Log

import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi

import androidx.media3.exoplayer.ExoPlayer

import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

import com.cpotify.app.MainActivity

@UnstableApi
class MusicService : MediaSessionService() {

    companion object {

        const val VERSION = "2.0.1"

        private const val TAG =
            "CPOTIFYMusicService"

        private const val SESSION_ID =
            "CPOTIFY_NATIVE_PLAYBACK"
    }

    private var player: ExoPlayer? = null

    private var mediaSession: MediaSession? = null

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

                val state = when (playbackState) {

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

            override fun onPlayerError(
                error: PlaybackException
            ) {

                Log.e(
                    TAG,
                    "Playback error: ${error.errorCodeName}"
                )
            }
        }

    override fun onCreate() {

        super.onCreate()

        initializePlayer()

        initializeMediaSession()

        Log.d(
            TAG,
            "Native music service initialized."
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

        player = ExoPlayer.Builder(this)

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

        val activePlayer = player ?: return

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

    private val sessionCallback =
        object : MediaSession.Callback {

            override fun onConnect(

                session: MediaSession,

                controller:
                    MediaSession.ControllerInfo

            ): MediaSession.ConnectionResult {

                val isOwnApplication =
                    controller.uid ==
                        applicationInfo.uid &&
                    controller.packageName ==
                        packageName

                val isTrustedController =
                    controller.isTrusted

                if (
                    !isOwnApplication &&
                    !isTrustedController
                ) {

                    return MediaSession
                        .ConnectionResult
                        .reject()
                }

                if (isOwnApplication) {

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
                    .AcceptedResultBuilder(session)

                    .setAvailablePlayerCommands(
                        playbackCommands
                    )

                    .build()
            }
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

        val activePlayer = player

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
            "Releasing native music service."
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
