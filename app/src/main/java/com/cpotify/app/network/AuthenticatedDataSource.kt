
package com.cpotify.app.network

import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource

import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response

import java.io.IOException
import java.util.concurrent.TimeUnit

@UnstableApi
object AuthenticatedDataSource {

    const val VERSION = "2.0.1"

    private const val TRUSTED_HOST =
        "cpotify.cu.ma"

    private const val STREAM_PATH =
        "/api/stream.php"

    private const val ARTWORK_PATH =
        "/api/artwork.php"

    private const val USER_AGENT =
        "CPOTIFYAndroid/2.0.1"

    private const val CONNECT_TIMEOUT_SECONDS =
        20L

    private const val READ_TIMEOUT_SECONDS =
        30L

    private const val WRITE_TIMEOUT_SECONDS =
        20L

    class AuthenticationException(
        message: String
    ) : IOException(message)

    class SecurityException(
        message: String
    ) : IOException(message)

    private fun isTrustedEndpoint(
        url: HttpUrl
    ): Boolean {

        if (
            url.scheme != "https" ||
            url.host != TRUSTED_HOST ||
            url.port != 443 ||
            url.username.isNotEmpty() ||
            url.password.isNotEmpty()
        ) {

            return false
        }

        val path = url.encodedPath

        if (
            path != STREAM_PATH &&
            path != ARTWORK_PATH
        ) {

            return false
        }

        val songIds =
            url.queryParameterValues("song_id")

        if (songIds.size != 1) {

            return false
        }

        val songId =
            songIds.firstOrNull()
                ?: return false

        if (
            !SessionManager.isValidSongId(
                songId
            )
        ) {

            return false
        }

        val allowedParameters =
            if (path == ARTWORK_PATH) {

                setOf(
                    "song_id",
                    "v"
                )

            } else {

                setOf(
                    "song_id"
                )
            }

        return url.queryParameterNames.all {

            it in allowedParameters
        }
    }

    private class SessionInterceptor :
        Interceptor {

        override fun intercept(
            chain: Interceptor.Chain
        ): Response {

            val originalRequest =
                chain.request()

            val url =
                originalRequest.url

            if (!isTrustedEndpoint(url)) {

                throw SecurityException(
                    "Untrusted CPOTIFY endpoint."
                )
            }

            if (
                originalRequest.method != "GET" &&
                originalRequest.method != "HEAD"
            ) {

                throw SecurityException(
                    "Unsupported request method."
                )
            }

            val cookie =
                SessionManager.getSessionCookie(
                    url.toString()
                )

            if (cookie.isNullOrBlank()) {

                throw AuthenticationException(
                    "CPOTIFY login is required."
                )
            }

            val acceptHeader =
                if (
                    url.encodedPath ==
                        ARTWORK_PATH
                ) {

                    "image/*"

                } else {

                    "audio/*, application/octet-stream"
                }

            val authenticatedRequest =
                originalRequest.newBuilder()

                    .removeHeader("Cookie")

                    .removeHeader("Authorization")

                    .header(
                        "Cookie",
                        cookie
                    )

                    .header(
                        "User-Agent",
                        USER_AGENT
                    )

                    .header(
                        "Accept",
                        acceptHeader
                    )

                    .header(
                        "Accept-Encoding",
                        "identity"
                    )

                    .header(
                        "Cache-Control",
                        "no-cache, no-store"
                    )

                    .build()

            val response =
                chain.proceed(
                    authenticatedRequest
                )

            if (response.code in 300..399) {

                response.close()

                throw SecurityException(
                    "Streaming redirects are not allowed."
                )
            }

            if (
                response.code == 401 ||
                response.code == 403
            ) {

                response.close()

                throw AuthenticationException(
                    "CPOTIFY session expired or access denied."
                )
            }

            if (
                response.isSuccessful &&
                response.code != 204
            ) {

                val contentType =
                    response.header(
                        "Content-Type"
                    )
                        ?.substringBefore(';')
                        ?.trim()
                        ?.lowercase(
                            java.util.Locale.ROOT
                        )

                val validContentType =
                    if (
                        url.encodedPath ==
                            ARTWORK_PATH
                    ) {

                        contentType?.startsWith(
                            "image/"
                        ) == true

                    } else {

                        contentType?.startsWith(
                            "audio/"
                        ) == true ||

                        contentType ==
                            "application/octet-stream" ||

                        contentType ==
                            "application/ogg"
                    }

                if (!validContentType) {

                    response.close()

                    throw IOException(
                        "Unexpected CPOTIFY response format."
                    )
                }
            }

            return response
        }
    }

    private val httpClient:
        OkHttpClient by lazy {

            OkHttpClient.Builder()

                .connectTimeout(

                    CONNECT_TIMEOUT_SECONDS,

                    TimeUnit.SECONDS
                )

                .readTimeout(

                    READ_TIMEOUT_SECONDS,

                    TimeUnit.SECONDS
                )

                .writeTimeout(

                    WRITE_TIMEOUT_SECONDS,

                    TimeUnit.SECONDS
                )

                .followRedirects(false)

                .followSslRedirects(false)

                .retryOnConnectionFailure(true)

                .cookieJar(
                    CookieJar.NO_COOKIES
                )

                .addInterceptor(
                    SessionInterceptor()
                )

                .build()
        }

    fun createFactory():
        DataSource.Factory {

        return OkHttpDataSource.Factory(
            httpClient
        )

            .setUserAgent(
                USER_AGENT
            )
    }

    fun hasSession(): Boolean {

        return SessionManager.hasSessionCookie()
    }

    fun getClient(): OkHttpClient {

        return httpClient
    }
}
