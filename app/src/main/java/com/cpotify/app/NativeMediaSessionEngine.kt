package com.cpotify.app

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.Icon
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Base64
import android.util.Log
import android.webkit.WebView

import androidx.core.content.ContextCompat

import org.json.JSONObject
import org.json.JSONTokener

/*
|--------------------------------------------------------------------------
| CPOTIFY V1.2.2.1
| Native Android Media Session Engine
|--------------------------------------------------------------------------
|
| Connects Android system media controls to the existing
| CPOTIFY WebView music player.
|
| No secondary audio player is created.
|
|--------------------------------------------------------------------------
*/

class NativeMediaSessionEngine(

    private val context: Context,

    private val webView: WebView,

    private val canReadPlayer: () -> Boolean

) {

    companion object {

        private const val TAG =
            "CPOTIFY-MediaSession"

        private const val CHANNEL_ID =
            "cpotify_music_playback"

        private const val NOTIFICATION_ID =
            12021

        private const val CONTROL_ACTION =
            "com.cpotify.app.MEDIA_CONTROL"

        private const val EXTRA_COMMAND =
            "media_command"

        private const val TRUSTED_HOST =
            "cpotify.cu.ma"

        private const val UPDATE_INTERVAL =
            1500L

    }


    /*
    |--------------------------------------------------------------------------
    | Native Media State
    |--------------------------------------------------------------------------
    */

    private val handler =
        Handler(Looper.getMainLooper())

    private val notificationManager =
        context.getSystemService(
            Context.NOTIFICATION_SERVICE
        ) as NotificationManager

    private val mediaSession =
        MediaSession(
            context,
            "CPOTIFYPlaybackSession"
        )

    private var running = false

    private var released = false

    private var receiverRegistered = false

    private var requestPending = false

    private var generation = 0L

    private var currentTrack: TrackState? = null

    private var artwork: Bitmap? = null

    private var artworkKey = ""

    private var lastMetadataKey = ""

    private var lastNotificationKey = ""


    /*
    |--------------------------------------------------------------------------
    | Playback Snapshot
    |--------------------------------------------------------------------------
    */

    private data class TrackState(

        val id: String,

        val title: String,

        val artist: String,

        val album: String,

        val playing: Boolean,

        val loading: Boolean,

        val position: Long,

        val duration: Long,

        val seekable: Boolean,

        val artworkKey: String

    )


    /*
    |--------------------------------------------------------------------------
    | Android Notification Action Receiver
    |--------------------------------------------------------------------------
    */

    private val controlReceiver =
        object : BroadcastReceiver() {

            override fun onReceive(

                context: Context,

                intent: Intent

            ) {

                if (

                    intent.action != CONTROL_ACTION ||

                    released

                ) {

                    return

                }

                when (
                    intent.getStringExtra(EXTRA_COMMAND)
                ) {

                    "play" ->

                        executeCommand("play")

                    "pause" ->

                        executeCommand("pause")

                    "next" ->

                        executeCommand("next")

                    "previous" ->

                        executeCommand("previous")

                }

            }

        }


    /*
    |--------------------------------------------------------------------------
    | Periodic Player Synchronization
    |--------------------------------------------------------------------------
    */

    private val updateTask = object : Runnable {

        override fun run() {

            if (!running || released) {

                return

            }

            if (isPlayerAvailable()) {

                readPlaybackState()

            } else if (

                currentTrack != null ||

                requestPending

            ) {

                clear()

            }

            handler.postDelayed(

                this,

                UPDATE_INTERVAL

            )

        }

    }


    /*
    |--------------------------------------------------------------------------
    | Initialize Native Media Session
    |--------------------------------------------------------------------------
    */

    fun start() {

        if (running || released) {

            return

        }

        createNotificationChannel()

        registerControlReceiver()

        configureMediaSession()

        running = true

        handler.post(updateTask)

        Log.i(

            TAG,

            "Native media session initialized."

        )

    }


    /*
    |--------------------------------------------------------------------------
    | Notification Channel
    |--------------------------------------------------------------------------
    */

    private fun createNotificationChannel() {

        val channel = NotificationChannel(

            CHANNEL_ID,

            "Music playback",

            NotificationManager.IMPORTANCE_LOW

        ).apply {

            description =
                "CPOTIFY music playback controls"

            setShowBadge(false)

            setSound(null, null)

            enableVibration(false)

            enableLights(false)

            lockscreenVisibility =
                Notification.VISIBILITY_PUBLIC

        }

        notificationManager
            .createNotificationChannel(channel)

    }


    /*
    |--------------------------------------------------------------------------
    | Private Notification Receiver Registration
    |--------------------------------------------------------------------------
    */

    private fun registerControlReceiver() {

        if (receiverRegistered) {

            return

        }

        ContextCompat.registerReceiver(

            context,

            controlReceiver,

            IntentFilter(CONTROL_ACTION),

            ContextCompat.RECEIVER_NOT_EXPORTED

        )

        receiverRegistered = true

    }


    /*
    |--------------------------------------------------------------------------
    | Native Media Session Callbacks
    |--------------------------------------------------------------------------
    */

    @Suppress("DEPRECATION")
    private fun configureMediaSession() {

        mediaSession.setFlags(

            MediaSession.FLAG_HANDLES_MEDIA_BUTTONS or

            MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS

        )

        mediaSession.setSessionActivity(
            createOpenAppIntent()
        )

        mediaSession.setCallback(

            object : MediaSession.Callback() {

                override fun onPlay() {

                    executeCommand("play")

                }

                override fun onPause() {

                    executeCommand("pause")

                }

                override fun onSkipToNext() {

                    executeCommand("next")

                }

                override fun onSkipToPrevious() {

                    executeCommand("previous")

                }

                override fun onSeekTo(position: Long) {

                    executeSeek(position)

                }

                override fun onStop() {

                    executeCommand("pause")

                }

            },

            handler

        )

        mediaSession.isActive = false

    }


    /*
    |--------------------------------------------------------------------------
    | Trusted Website Validation
    |--------------------------------------------------------------------------
    */

    private fun isTrustedWebsite(): Boolean {

        val value = webView.url

            ?: return false

        return try {

            val uri = Uri.parse(value)

            uri.scheme.equals(

                "https",

                ignoreCase = true

            ) &&

            uri.host.equals(

                TRUSTED_HOST,

                ignoreCase = true

            ) &&

            uri.userInfo == null &&

            (

                uri.port == -1 ||

                uri.port == 443

            )

        } catch (_: Exception) {

            false

        }

    }


    /*
    |--------------------------------------------------------------------------
    | Player Availability
    |--------------------------------------------------------------------------
    */

    private fun isPlayerAvailable(): Boolean {

        return !released &&

            canReadPlayer() &&

            isTrustedWebsite()

    }


    /*
    |--------------------------------------------------------------------------
    | Read Existing CPOTIFY Playback State
    |--------------------------------------------------------------------------
    */

    private fun readPlaybackState() {

        if (

            requestPending ||

            !isPlayerAvailable()

        ) {

            return

        }

        requestPending = true

        val requestGeneration = generation

        val previousArtworkKey =
            JSONObject.quote(artworkKey)

        val script = """
            (function () {

                try {

                    const player =
                        window.CPOTIFYPlayer;

                    const audio =
                        document.getElementById(
                            'cpotifyAudio'
                        );

                    if (

                        !player ||

                        !audio ||

                        typeof player.getCurrentSong !== 'function'

                    ) {

                        return JSON.stringify({

                            available: false

                        });

                    }

                    const song =
                        player.getCurrentSong();

                    if (!song || !song.id) {

                        return JSON.stringify({

                            available: false

                        });

                    }

                    const state =
                        typeof player.getPlaybackState === 'function'

                        ? player.getPlaybackState()

                        : {};

                    const position =
                        Number.isFinite(audio.currentTime)

                        ? Math.max(0, audio.currentTime)

                        : 0;

                    const duration =
                        Number.isFinite(audio.duration)

                        ? Math.max(0, audio.duration)

                        : 0;

                    const playing =

                        !audio.paused &&

                        !audio.ended &&

                        !audio.error;

                    const seekable =

                        duration > 0 &&

                        audio.seekable.length > 0;

                    /*
                     * Reuse artwork already displayed
                     * inside the CPOTIFY player.
                     */

                    const image =
                        document.querySelector(
                            '.player .track-art img'
                        );

                    let imageKey = '';

                    let imageData = '';

                    if (

                        image &&

                        image.complete &&

                        image.naturalWidth > 0

                    ) {

                        imageKey =

                            String(song.id) + ':' +

                            String(

                                image.currentSrc ||

                                image.src ||

                                ''

                            ).slice(0, 1000);

                        if (

                            imageKey !== $previousArtworkKey

                        ) {

                            try {

                                const canvas =
                                    document.createElement(
                                        'canvas'
                                    );

                                canvas.width = 256;

                                canvas.height = 256;

                                const ctx =
                                    canvas.getContext('2d');

                                if (ctx) {

                                    ctx.drawImage(

                                        image,

                                        0,

                                        0,

                                        256,

                                        256

                                    );

                                    imageData =
                                        canvas.toDataURL(

                                            'image/jpeg',

                                            0.78

                                        ).split(',')[1] || '';

                                }

                            } catch (error) {

                                imageData = '';

                            }

                        }

                    }

                    return JSON.stringify({

                        available: true,

                        id:
                            String(song.id),

                        title:
                            String(
                                song.title || 'Unknown Song'
                            ).slice(0, 255),

                        artist:
                            String(
                                song.artist || 'Unknown Artist'
                            ).slice(0, 255),

                        album:
                            String(
                                song.album || 'Unknown Album'
                            ).slice(0, 255),

                        playing:
                            playing,

                        loading:
                            Boolean(state.loading),

                        position:
                            Math.round(position * 1000),

                        duration:
                            Math.round(duration * 1000),

                        seekable:
                            seekable,

                        artworkKey:
                            imageKey,

                        artworkData:
                            imageData

                    });

                } catch (error) {

                    return JSON.stringify({

                        available: false

                    });

                }

            })();
        """.trimIndent()

        try {

            webView.evaluateJavascript(
                script
            ) { result ->

                if (

                    released ||

                    generation != requestGeneration

                ) {

                    return@evaluateJavascript

                }

                requestPending = false

                if (!isPlayerAvailable()) {

                    clear()

                    return@evaluateJavascript

                }

                processPlaybackState(result)

            }

        } catch (exception: Exception) {

            requestPending = false

            Log.w(

                TAG,

                "Unable to read player state."

            )

        }

        /*
         * Recover if the WebView fails to respond.
         */

        handler.postDelayed({

            if (

                requestPending &&

                generation == requestGeneration

            ) {

                generation++

                requestPending = false

            }

        }, 5000L)

    }


    /*
    |--------------------------------------------------------------------------
    | Process Playback Snapshot
    |--------------------------------------------------------------------------
    */

    private fun processPlaybackState(raw: String?) {

        if (raw.isNullOrBlank() || raw == "null") {

            clear()

            return

        }

        try {

            val decoded = JSONTokener(raw)
                .nextValue()

            val data = when (decoded) {

                is String -> JSONObject(decoded)

                is JSONObject -> decoded

                else -> {

                    clear()

                    return

                }

            }

            if (!data.optBoolean("available", false)) {

                clear()

                return

            }

            val id = data.optString("id")

            if (id.isBlank()) {

                clear()

                return

            }

            val duration = data
                .optLong("duration", 0L)
                .coerceAtLeast(0L)

            val rawPosition = data
                .optLong("position", 0L)
                .coerceAtLeast(0L)

            val position = if (duration > 0L) {

                rawPosition.coerceAtMost(duration)

            } else {

                rawPosition

            }

            val track = TrackState(

                id = id.take(100),

                title = data.optString(

                    "title",

                    "Unknown Song"

                ).take(255),

                artist = data.optString(

                    "artist",

                    "Unknown Artist"

                ).take(255),

                album = data.optString(

                    "album",

                    "Unknown Album"

                ).take(255),

                playing = data.optBoolean("playing"),

                loading = data.optBoolean("loading"),

                position = position,

                duration = duration,

                seekable = data.optBoolean(
                    "seekable"
                ) && duration > 0L,

                artworkKey = data
                    .optString("artworkKey")
                    .take(1100)

            )

            updateArtwork(

                track.artworkKey,

                data.optString("artworkData")

            )

            currentTrack = track

            updateMediaMetadata(track)

            updateNativePlaybackState(track)

            if (!mediaSession.isActive) {

                mediaSession.isActive = true

            }

            updateNotification(track)

        } catch (exception: Exception) {

            Log.w(

                TAG,

                "Unable to synchronize player state."

            )

        }

    }


    /*
    |--------------------------------------------------------------------------
    | Album Artwork Synchronization
    |--------------------------------------------------------------------------
    */

    private fun updateArtwork(

        newKey: String,

        encodedArtwork: String

    ) {

        if (newKey == artworkKey) {

            return

        }

        artworkKey = newKey

        artwork = null

        if (

            encodedArtwork.isNotBlank() &&

            encodedArtwork.length <= 200000

        ) {

            artwork = try {

                val bytes = Base64.decode(

                    encodedArtwork,

                    Base64.DEFAULT

                )

                BitmapFactory.decodeByteArray(

                    bytes,

                    0,

                    bytes.size

                )

            } catch (_: Exception) {

                null

            }

        }

        lastMetadataKey = ""

        lastNotificationKey = ""

    }


    /*
    |--------------------------------------------------------------------------
    | Android Media Metadata
    |--------------------------------------------------------------------------
    */

    private fun updateMediaMetadata(track: TrackState) {

        val metadataKey = listOf(

            track.id,

            track.title,

            track.artist,

            track.album,

            track.duration.toString(),

            track.artworkKey

        ).joinToString("|")

        if (metadataKey == lastMetadataKey) {

            return

        }

        lastMetadataKey = metadataKey

        val metadata = MediaMetadata.Builder()

            .putString(

                MediaMetadata.METADATA_KEY_MEDIA_ID,

                track.id

            )

            .putString(

                MediaMetadata.METADATA_KEY_TITLE,

                track.title

            )

            .putString(

                MediaMetadata.METADATA_KEY_ARTIST,

                track.artist

            )

            .putString(

                MediaMetadata.METADATA_KEY_ALBUM,

                track.album

            )

            .putLong(

                MediaMetadata.METADATA_KEY_DURATION,

                track.duration

            )

        artwork?.let { bitmap ->

            metadata.putBitmap(

                MediaMetadata.METADATA_KEY_ALBUM_ART,

                bitmap

            )

        }

        mediaSession.setMetadata(
            metadata.build()
        )

    }


    /*
    |--------------------------------------------------------------------------
    | Native Playback State
    |--------------------------------------------------------------------------
    */

    private fun updateNativePlaybackState(

        track: TrackState

    ) {

        var actions =

            PlaybackState.ACTION_PLAY or

            PlaybackState.ACTION_PAUSE or

            PlaybackState.ACTION_PLAY_PAUSE or

            PlaybackState.ACTION_SKIP_TO_NEXT or

            PlaybackState.ACTION_SKIP_TO_PREVIOUS

        if (track.seekable) {

            actions = actions or

                PlaybackState.ACTION_SEEK_TO

        }

        val state = when {

            track.loading ->

                PlaybackState.STATE_BUFFERING

            track.playing ->

                PlaybackState.STATE_PLAYING

            else ->

                PlaybackState.STATE_PAUSED

        }

        val speed = if (

            state == PlaybackState.STATE_PLAYING

        ) {

            1.0f

        } else {

            0.0f

        }

        val playbackState = PlaybackState.Builder()

            .setActions(actions)

            .setState(

                state,

                track.position,

                speed,

                SystemClock.elapsedRealtime()

            )

            .build()

        mediaSession.setPlaybackState(
            playbackState
        )

    }


    /*
    |--------------------------------------------------------------------------
    | Notification Open Application Intent
    |--------------------------------------------------------------------------
    */

    private fun createOpenAppIntent(): PendingIntent {

        val intent = Intent(

            context,

            MainActivity::class.java

        ).apply {

            flags =

                Intent.FLAG_ACTIVITY_CLEAR_TOP or

                Intent.FLAG_ACTIVITY_SINGLE_TOP

        }

        return PendingIntent.getActivity(

            context,

            12000,

            intent,

            PendingIntent.FLAG_UPDATE_CURRENT or

            PendingIntent.FLAG_IMMUTABLE

        )

    }


    /*
    |--------------------------------------------------------------------------
    | Secure Notification Control Intents
    |--------------------------------------------------------------------------
    */

    private fun createControlIntent(

        command: String,

        requestCode: Int

    ): PendingIntent {

        val intent = Intent(CONTROL_ACTION).apply {

            setPackage(context.packageName)

            putExtra(

                EXTRA_COMMAND,

                command

            )

        }

        return PendingIntent.getBroadcast(

            context,

            requestCode,

            intent,

            PendingIntent.FLAG_UPDATE_CURRENT or

            PendingIntent.FLAG_IMMUTABLE

        )

    }


    /*
    |--------------------------------------------------------------------------
    | Native Android Music Notification
    |--------------------------------------------------------------------------
    */

    @SuppressLint("MissingPermission")
    private fun updateNotification(

        track: TrackState

    ) {

        val notificationKey = listOf(

            track.id,

            track.title,

            track.artist,

            track.album,

            track.playing.toString(),

            track.loading.toString(),

            track.artworkKey

        ).joinToString("|")

        /*
         * Avoid rebuilding the notification
         * on every playback-position update.
         */

        if (

            notificationKey == lastNotificationKey

        ) {

            return

        }

        val previousAction =
            Notification.Action.Builder(

                Icon.createWithResource(

                    context,

                    android.R.drawable.ic_media_previous

                ),

                "Previous",

                createControlIntent(

                    "previous",

                    12001

                )

            ).build()

        val playPauseAction = if (track.playing) {

            Notification.Action.Builder(

                Icon.createWithResource(

                    context,

                    android.R.drawable.ic_media_pause

                ),

                "Pause",

                createControlIntent(

                    "pause",

                    12002

                )

            ).build()

        } else {

            Notification.Action.Builder(

                Icon.createWithResource(

                    context,

                    android.R.drawable.ic_media_play

                ),

                "Play",

                createControlIntent(

                    "play",

                    12003

                )

            ).build()

        }

        val nextAction =
            Notification.Action.Builder(

                Icon.createWithResource(

                    context,

                    android.R.drawable.ic_media_next

                ),

                "Next",

                createControlIntent(

                    "next",

                    12004

                )

            ).build()

        val mediaStyle =
            Notification.MediaStyle()

                .setMediaSession(
                    mediaSession.sessionToken
                )

                .setShowActionsInCompactView(

                    0,

                    1,

                    2

                )

        val builder = Notification.Builder(

            context,

            CHANNEL_ID

        )

            .setSmallIcon(
                R.drawable.ic_media_notification
            )

            .setContentTitle(track.title)

            .setContentText(track.artist)

            .setSubText("CPOTIFY")

            .setContentIntent(
                createOpenAppIntent()
            )

            .setCategory(
                Notification.CATEGORY_TRANSPORT
            )

            .setVisibility(
                Notification.VISIBILITY_PUBLIC
            )

            .setOnlyAlertOnce(true)

            .setShowWhen(false)

            .setOngoing(track.playing)

            .setStyle(mediaStyle)

            .addAction(previousAction)

            .addAction(playPauseAction)

            .addAction(nextAction)

        artwork?.let { bitmap ->

            builder.setLargeIcon(bitmap)

        }

        try {

            notificationManager.notify(

                NOTIFICATION_ID,

                builder.build()

            )

            lastNotificationKey = notificationKey

        } catch (exception: SecurityException) {

            Log.w(

                TAG,

                "Media notification could not be posted."

            )

        }

    }


    /*
    |--------------------------------------------------------------------------
    | Execute Native Media Commands
    |--------------------------------------------------------------------------
    */

    private fun executeCommand(command: String) {

        if (!isPlayerAvailable()) {

            return

        }

        if (

            command !in setOf(

                "play",

                "pause",

                "next",

                "previous"

            )

        ) {

            return

        }

        val safeCommand =
            JSONObject.quote(command)

        val script = """
            (function () {

                try {

                    const player =
                        window.CPOTIFYPlayer;

                    const command =
                        $safeCommand;

                    if (

                        !player ||

                        typeof player[command] !== 'function'

                    ) {

                        return false;

                    }

                    const result =
                        player[command]();

                    if (

                        result &&

                        typeof result.catch === 'function'

                    ) {

                        result.catch(function () {});

                    }

                    return true;

                } catch (error) {

                    return false;

                }

            })();
        """.trimIndent()

        try {

            webView.evaluateJavascript(
                script
            ) {

                if (!released) {

                    readPlaybackState()

                }

            }

        } catch (_: Exception) {

            Log.w(

                TAG,

                "Unable to execute media command."

            )

        }

    }


    /*
    |--------------------------------------------------------------------------
    | Lock-Screen Seeking Integration
    |--------------------------------------------------------------------------
    */

    private fun executeSeek(position: Long) {

        val track = currentTrack

            ?: return

        if (

            !track.seekable ||

            !isPlayerAvailable()

        ) {

            return

        }

        val safePosition = position.coerceIn(

            0L,

            track.duration

        )

        val script = """
            (function () {

                try {

                    const audio =
                        document.getElementById(
                            'cpotifyAudio'
                        );

                    if (

                        !audio ||

                        !Number.isFinite(audio.duration) ||

                        audio.seekable.length === 0

                    ) {

                        return false;

                    }

                    const target =
                        $safePosition / 1000;

                    for (

                        let i = 0;

                        i < audio.seekable.length;

                        i++

                    ) {

                        if (

                            target >= audio.seekable.start(i) &&

                            target <= audio.seekable.end(i)

                        ) {

                            audio.currentTime = target;

                            return true;

                        }

                    }

                    return false;

                } catch (error) {

                    return false;

                }

            })();
        """.trimIndent()

        try {

            webView.evaluateJavascript(
                script
            ) {

                if (!released) {

                    readPlaybackState()

                }

            }

        } catch (_: Exception) {

            Log.w(

                TAG,

                "Unable to seek playback."

            )

        }

    }


    /*
    |--------------------------------------------------------------------------
    | Clear Playback Session
    |--------------------------------------------------------------------------
    */

    fun clear() {

        if (released) {

            return

        }

        generation++

        requestPending = false

        currentTrack = null

        artwork = null

        artworkKey = ""

        lastMetadataKey = ""

        lastNotificationKey = ""

        mediaSession.setPlaybackState(

            PlaybackState.Builder()

                .setState(

                    PlaybackState.STATE_NONE,

                    0L,

                    0.0f

                )

                .build()

        )

        mediaSession.setMetadata(null)

        mediaSession.isActive = false

        notificationManager.cancel(
            NOTIFICATION_ID
        )

    }


    /*
    |--------------------------------------------------------------------------
    | Release Native Resources
    |--------------------------------------------------------------------------
    */

    fun release() {

        if (released) {

            return

        }

        running = false

        handler.removeCallbacksAndMessages(null)

        clear()

        released = true

        if (receiverRegistered) {

            try {

                context.unregisterReceiver(
                    controlReceiver
                )

            } catch (_: Exception) {

                // Receiver already unregistered.

            }

            receiverRegistered = false

        }

        mediaSession.release()

        Log.i(

            TAG,

            "Native media session released."

        )

    }

}

/*
|--------------------------------------------------------------------------
| END OF CPOTIFY NATIVE MEDIA SESSION ENGINE
|--------------------------------------------------------------------------
*/
