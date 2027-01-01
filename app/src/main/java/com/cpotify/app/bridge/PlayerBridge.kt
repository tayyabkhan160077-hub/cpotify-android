
package com.cpotify.app.bridge

import android.os.Handler
import android.os.Looper
import android.webkit.WebView

import androidx.media3.common.util.UnstableApi

import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

import com.cpotify.app.network.SessionManager
import com.cpotify.app.playback.PlaybackManager

import org.json.JSONObject

@UnstableApi
class PlayerBridge(

    private val webView: WebView,

    private val playbackManager: PlaybackManager,

    private val canCommunicate: () -> Boolean

) {

    companion object {

        const val VERSION = "2.0.1"

        private const val BRIDGE_NAME =
            "CPOTIFYNativeBridge"

        private const val TRUSTED_ORIGIN =
            "https://cpotify.cu.ma"

        private const val MAX_MESSAGE_LENGTH =
            2000000

        private const val MAX_REQUEST_ID_LENGTH =
            100

        private const val UPDATE_INTERVAL_MS =
            1000L
    }

    private val handler =
        Handler(Looper.getMainLooper())

    private var installed = false

    private var released = false

    private var subscribed = false

    private var replyProxy:
        JavaScriptReplyProxy? = null

    private val progressRunnable =
        object : Runnable {

            override fun run() {

                if (
                    released ||
                    !installed ||
                    !subscribed
                ) {

                    return
                }

                if (isCommunicationAllowed()) {

                    sendPlaybackState()
                }

                handler.postDelayed(

                    this,

                    UPDATE_INTERVAL_MS
                )
            }
        }

    private fun requireMainThread() {

        check(

            Looper.myLooper() ==
                Looper.getMainLooper()

        ) {

            "PlayerBridge requires the main thread."
        }
    }

    private fun isCommunicationAllowed(): Boolean {

        if (
            released ||
            !installed
        ) {

            return false
        }

        return try {

            canCommunicate() &&
                SessionManager.isTrustedUrl(
                    webView.url ?: ""
                )

        } catch (_: Exception) {

            false
        }
    }

    fun isSupported(): Boolean {

        return WebViewFeature.isFeatureSupported(

            WebViewFeature.WEB_MESSAGE_LISTENER
        )
    }

    fun install(): Boolean {

        requireMainThread()

        if (released) {

            return false
        }

        if (installed) {

            return true
        }

        if (!isSupported()) {

            return false
        }

        return try {

            WebViewCompat.addWebMessageListener(

                webView,

                BRIDGE_NAME,

                setOf(TRUSTED_ORIGIN)

            ) { view, message, sourceOrigin,
                isMainFrame, proxy ->

                if (
                    view !== webView ||
                    !isMainFrame ||
                    !SessionManager.isTrustedUrl(
                        sourceOrigin.toString()
                    ) ||
                    !isCommunicationAllowed()
                ) {

                    return@addWebMessageListener
                }

                val data = try {

                    message.data

                } catch (_: Exception) {

                    null
                }

                if (
                    data.isNullOrBlank() ||
                    data.length > MAX_MESSAGE_LENGTH
                ) {

                    return@addWebMessageListener
                }

                handleMessage(

                    data,

                    proxy
                )
            }

            installed = true

            playbackManager.setStateListener {

                state ->

                if (
                    subscribed &&
                    isCommunicationAllowed()
                ) {

                    sendEvent(

                        "playbackState",

                        state
                    )
                }
            }

            true

        } catch (_: Exception) {

            installed = false

            try {

                WebViewCompat.removeWebMessageListener(

                    webView,

                    BRIDGE_NAME
                )

            } catch (_: Exception) {

                // Listener unavailable.
            }

            playbackManager.setStateListener(null)

            false
        }
    }

    private fun handleMessage(

        rawMessage: String,

        proxy: JavaScriptReplyProxy

    ) {

        val request = try {

            JSONObject(rawMessage)

        } catch (_: Exception) {

            sendError(

                proxy,

                "",

                "INVALID_JSON",

                "Invalid native player request."
            )

            return
        }

        val requestId =
            request.optString("requestId", "")

        if (
            requestId.isBlank() ||
            requestId.length > MAX_REQUEST_ID_LENGTH
        ) {

            sendError(

                proxy,

                "",

                "INVALID_REQUEST_ID",

                "Invalid request identifier."
            )

            return
        }

        val command =
            request.optString("command", "")

        val payload =
            request.optJSONObject("payload")
                ?: JSONObject()

        try {

            when (command) {

                "initialize" -> {

                    replyProxy = proxy

                    subscribed = true

                    playbackManager.connect()

                    startProgressUpdates()

                    sendSuccess(

                        proxy,

                        requestId,

                        JSONObject().apply {

                            put("version", VERSION)

                            put("engine", "native-media3")

                            put("supported", true)

                            put(

                                "connected",

                                playbackManager.isConnected()
                            )
                        }
                    )

                    sendPlaybackState()
                }

                "getState" -> {

                    sendSuccess(

                        proxy,

                        requestId,

                        playbackManager.getPlaybackState()
                    )
                }

                "getQueue" -> {

                    sendSuccess(

                        proxy,

                        requestId,

                        JSONObject().apply {

                            put(

                                "songs",

                                playbackManager.getQueue()
                            )
                        }
                    )
                }

                "unsubscribe" -> {

                    clearPage()

                    sendSuccess(

                        proxy,

                        requestId
                    )
                }

                else -> {

                    if (
                        !playbackManager.isConnected()
                    ) {

                        playbackManager.connect()

                        sendError(

                            proxy,

                            requestId,

                            "PLAYER_NOT_READY",

                            "Native player is connecting."
                        )

                        return
                    }

                    executeCommand(

                        command,

                        payload,

                        requestId,

                        proxy
                    )
                }
            }

        } catch (_: Exception) {

            sendError(

                proxy,

                requestId,

                "COMMAND_FAILED",

                "Unable to process playback command."
            )
        }
    }

    private fun executeCommand(

        command: String,

        payload: JSONObject,

        requestId: String,

        proxy: JavaScriptReplyProxy

    ) {

        val result = when (command) {

            "playSong" -> {

                val song =
                    payload.optJSONObject("song")

                song != null &&
                    playbackManager.playSong(song)
            }

            "playQueue" -> {

                val songs =
                    payload.optJSONArray("songs")

                val selectedSongId =
                    payload.optString(
                        "selectedSongId",
                        ""
                    )

                val shuffle =
                    payload.optBoolean(
                        "shuffle",
                        false
                    )

                val position =
                    payload.optLong(
                        "positionMs",
                        0L
                    )

                songs != null &&
                    SessionManager.isValidSongId(
                        selectedSongId
                    ) &&
                    playbackManager.playQueue(

                        songs,

                        selectedSongId,

                        shuffle,

                        position.coerceAtLeast(0L)
                    )
            }

            "play" ->

                playbackManager.play()

            "pause" ->

                playbackManager.pause()

            "toggle" ->

                playbackManager.toggle()

            "stop" ->

                playbackManager.stop()

            "next" ->

                playbackManager.next()

            "previous" ->

                playbackManager.previous()

            "seekTo" -> {

                val position =
                    payload.optLong(
                        "positionMs",
                        -1L
                    )

                position >= 0L &&
                    playbackManager.seekTo(position)
            }

            "seekToPercentage" -> {

                val percentage =
                    payload.optDouble(
                        "percentage",
                        Double.NaN
                    )

                percentage.isFinite() &&
                    percentage in 0.0..100.0 &&
                    playbackManager.seekToPercentage(
                        percentage
                    )
            }

            "setShuffle" -> {

                val enabled =
                    payload.opt("enabled")

                enabled is Boolean &&
                    playbackManager.setShuffle(enabled)
            }

            "toggleShuffle" ->

                playbackManager.toggleShuffle()

            "setRepeatMode" -> {

                playbackManager.setRepeatMode(

                    payload.optString(
                        "mode",
                        ""
                    )
                )
            }

            "cycleRepeat" ->

                playbackManager.cycleRepeat()

            "setVolume" -> {

                val volume =
                    payload.optDouble(
                        "volume",
                        Double.NaN
                    )

                volume.isFinite() &&
                    volume in 0.0..1.0 &&
                    playbackManager.setVolume(
                        volume.toFloat()
                    )
            }

            "toggleMute" ->

                playbackManager.toggleMute()

            "setPlaybackSpeed" -> {

                val speed =
                    payload.optDouble(
                        "speed",
                        Double.NaN
                    )

                speed.isFinite() &&
                    speed in 0.5..2.0 &&
                    playbackManager.setPlaybackSpeed(
                        speed.toFloat()
                    )
            }

            "addToQueue" -> {

                val song =
                    payload.optJSONObject("song")

                song != null &&
                    playbackManager.addToQueue(song)
            }

            "playNext" -> {

                val song =
                    payload.optJSONObject("song")

                song != null &&
                    playbackManager.playNext(song)
            }

            "removeFromQueue" -> {

                val index =
                    payload.optInt(
                        "index",
                        -1
                    )

                index >= 0 &&
                    playbackManager.removeFromQueue(
                        index
                    )
            }

            "moveQueueItem" -> {

                val fromIndex =
                    payload.optInt(
                        "fromIndex",
                        -1
                    )

                val toIndex =
                    payload.optInt(
                        "toIndex",
                        -1
                    )

                fromIndex >= 0 &&
                    toIndex >= 0 &&
                    playbackManager.moveQueueItem(

                        fromIndex,

                        toIndex
                    )
            }

            "playQueueItem" -> {

                val index =
                    payload.optInt(
                        "index",
                        -1
                    )

                index >= 0 &&
                    playbackManager.playQueueItem(
                        index
                    )
            }

            "clearQueue" ->

                playbackManager.clearQueue()

            "resetPlayback" ->

                playbackManager.resetPlayback()

            else -> {

                sendError(

                    proxy,

                    requestId,

                    "UNKNOWN_COMMAND",

                    "Unsupported native player command."
                )

                return
            }
        }

        if (result) {

            sendSuccess(

                proxy,

                requestId,

                playbackManager.getPlaybackState()
            )

        } else {

            sendError(

                proxy,

                requestId,

                "ACTION_REJECTED",

                "Playback action could not be accepted."
            )
        }
    }

    private fun sendSuccess(

        proxy: JavaScriptReplyProxy,

        requestId: String,

        data: JSONObject = JSONObject()

    ) {

        val response =
            JSONObject().apply {

                put("type", "response")

                put("requestId", requestId)

                put("success", true)

                put("data", data)
            }

        postMessage(

            proxy,

            response
        )
    }

    private fun sendError(

        proxy: JavaScriptReplyProxy,

        requestId: String,

        code: String,

        message: String

    ) {

        val response =
            JSONObject().apply {

                put("type", "response")

                put("requestId", requestId)

                put("success", false)

                put(

                    "error",

                    JSONObject().apply {

                        put("code", code)

                        put("message", message)
                    }
                )
            }

        postMessage(

            proxy,

            response
        )
    }

    private fun sendEvent(

        event: String,

        data: JSONObject

    ) {

        val proxy =
            replyProxy ?: return

        val response =
            JSONObject().apply {

                put("type", "event")

                put("event", event)

                put("data", data)
            }

        postMessage(

            proxy,

            response
        )
    }

    private fun postMessage(

        proxy: JavaScriptReplyProxy,

        response: JSONObject

    ) {

        if (!isCommunicationAllowed()) {

            return
        }

        try {

            proxy.postMessage(

                response.toString()
            )

        } catch (_: Exception) {

            if (replyProxy === proxy) {

                clearPage()
            }
        }
    }

    private fun sendPlaybackState() {

        if (
            !subscribed ||
            !isCommunicationAllowed()
        ) {

            return
        }

        sendEvent(

            "playbackState",

            playbackManager.getPlaybackState()
        )
    }

    private fun startProgressUpdates() {

        handler.removeCallbacks(
            progressRunnable
        )

        handler.postDelayed(

            progressRunnable,

            UPDATE_INTERVAL_MS
        )
    }

    fun clearPage() {

        requireMainThread()

        subscribed = false

        replyProxy = null

        handler.removeCallbacks(
            progressRunnable
        )
    }

    fun refresh() {

        requireMainThread()

        sendPlaybackState()
    }

    fun release() {

        requireMainThread()

        if (released) {

            return
        }

        clearPage()

        playbackManager.setStateListener(null)

        if (
            installed &&
            isSupported()
        ) {

            try {

                WebViewCompat.removeWebMessageListener(

                    webView,

                    BRIDGE_NAME
                )

            } catch (_: Exception) {

                // WebView may already be unavailable.
            }
        }

        installed = false

        released = true
    }
}
