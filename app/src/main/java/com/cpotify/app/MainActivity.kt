package com.cpotify.app

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.net.http.SslError
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.webkit.CookieManager
import android.webkit.SslErrorHandler
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast

import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

class MainActivity : AppCompatActivity() {

    companion object {

        private const val WEBSITE_URL =
            "https://cpotify.cu.ma/"

        private const val ALLOWED_HOST =
            "cpotify.cu.ma"

        private const val APP_VERSION =
            "1.0.0"
    }

    private lateinit var webView: WebView

    private lateinit var progressBar: ProgressBar

    private lateinit var errorLayout: LinearLayout

    private lateinit var errorMessage: TextView

    private var pageFailed = false

    private var lastPageUrl = WEBSITE_URL

    private var fileCallback:
        ValueCallback<Array<Uri>>? = null

    private val filePicker =
        registerForActivityResult(
            ActivityResultContracts.StartActivityForResult()
        ) { result ->

            val callback = fileCallback

            fileCallback = null

            val files =
                WebChromeClient.FileChooserParams.parseResult(
                    result.resultCode,
                    result.data
                )

            callback?.onReceiveValue(files)
        }

    override fun onCreate(savedInstanceState: Bundle?) {

        super.onCreate(savedInstanceState)

        createInterface()

        configureWebView()

        configureBackButton()

        val restored = savedInstanceState?.let {
            webView.restoreState(it)
        }

        if (restored == null) {

            webView.loadUrl(WEBSITE_URL)
        }
    }

    private fun createInterface() {

        val root = FrameLayout(this).apply {

            setBackgroundColor(
                Color.parseColor("#121212")
            )
        }

        ViewCompat.setOnApplyWindowInsetsListener(root) {
            view, insets ->

            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or
                WindowInsetsCompat.Type.displayCutout() or
                WindowInsetsCompat.Type.ime()
            )

            view.setPadding(
                bars.left,
                bars.top,
                bars.right,
                bars.bottom
            )

            insets
        }

        webView = WebView(this).apply {

            setBackgroundColor(
                Color.parseColor("#121212")
            )

            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }

        progressBar = ProgressBar(
            this,
            null,
            android.R.attr.progressBarStyleHorizontal
        ).apply {

            max = 100

            progressTintList =
                android.content.res.ColorStateList.valueOf(
                    Color.parseColor("#1ED760")
                )

            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                dp(3),
                Gravity.TOP
            )
        }

        errorLayout = LinearLayout(this).apply {

            orientation = LinearLayout.VERTICAL

            gravity = Gravity.CENTER

            setPadding(
                dp(28),
                dp(28),
                dp(28),
                dp(28)
            )

            setBackgroundColor(
                Color.parseColor("#121212")
            )

            visibility = View.GONE

            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }

        val title = TextView(this).apply {

            text = "CPOTIFY"

            textSize = 32f

            gravity = Gravity.CENTER

            setTextColor(
                Color.parseColor("#1ED760")
            )

            setTypeface(
                null,
                android.graphics.Typeface.BOLD
            )
        }

        errorMessage = TextView(this).apply {

            text = "Unable to connect to CPOTIFY."

            textSize = 16f

            gravity = Gravity.CENTER

            setTextColor(Color.WHITE)

            setPadding(
                0,
                dp(20),
                0,
                dp(20)
            )
        }

        val retryButton = Button(this).apply {

            text = "Try again"

            setTextColor(Color.BLACK)

            backgroundTintList =
                android.content.res.ColorStateList.valueOf(
                    Color.parseColor("#1ED760")
                )

            setOnClickListener {

                retryPage()
            }
        }

        errorLayout.addView(title)

        errorLayout.addView(errorMessage)

        errorLayout.addView(retryButton)

        root.addView(webView)

        root.addView(errorLayout)

        root.addView(progressBar)

        setContentView(root)

        ViewCompat.requestApplyInsets(root)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureWebView() {

        WebView.setWebContentsDebuggingEnabled(false)

        webView.settings.apply {

            javaScriptEnabled = true

            domStorageEnabled = true

            allowFileAccess = false

            allowContentAccess = true

            allowFileAccessFromFileURLs = false

            allowUniversalAccessFromFileURLs = false

            mixedContentMode =
                android.webkit.WebSettings
                    .MIXED_CONTENT_NEVER_ALLOW

            mediaPlaybackRequiresUserGesture = true

            javaScriptCanOpenWindowsAutomatically = false

            setSupportMultipleWindows(false)

            setSupportZoom(false)

            builtInZoomControls = false

            displayZoomControls = false

            useWideViewPort = true

            loadWithOverviewMode = true

            safeBrowsingEnabled = true

            userAgentString =
                "$userAgentString CPOTIFYAndroid/$APP_VERSION"
        }

        CookieManager.getInstance().apply {

            setAcceptCookie(true)

            setAcceptThirdPartyCookies(
                webView,
                false
            )
        }

        webView.webViewClient = object : WebViewClient() {

            override fun shouldOverrideUrlLoading(
                view: WebView,
                request: WebResourceRequest
            ): Boolean {

                val uri = request.url

                if (isTrustedUrl(uri)) {

                    return false
                }

                if (
                    request.isForMainFrame &&
                    uri.scheme == "https"
                ) {

                    openExternalLink(uri)
                }

                return true
            }

            override fun onPageStarted(
                view: WebView,
                url: String?,
                favicon: android.graphics.Bitmap?
            ) {

                super.onPageStarted(
                    view,
                    url,
                    favicon
                )

                if (
                    url != null &&
                    isTrustedUrl(Uri.parse(url))
                ) {

                    lastPageUrl = url
                }

                pageFailed = false

                errorLayout.visibility = View.GONE

                webView.visibility = View.VISIBLE

                progressBar.visibility = View.VISIBLE

                progressBar.progress = 0
            }

            override fun onPageFinished(
                view: WebView,
                url: String?
            ) {

                super.onPageFinished(view, url)

                progressBar.visibility = View.GONE

                if (!pageFailed) {

                    errorLayout.visibility = View.GONE

                    webView.visibility = View.VISIBLE
                }

                CookieManager.getInstance().flush()
            }

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                error: WebResourceError
            ) {

                super.onReceivedError(
                    view,
                    request,
                    error
                )

                if (request.isForMainFrame) {

                    showError(
                        "Unable to connect to CPOTIFY.\n" +
                        "Check your internet connection."
                    )
                }
            }

            override fun onReceivedHttpError(
                view: WebView,
                request: WebResourceRequest,
                errorResponse: WebResourceResponse
            ) {

                super.onReceivedHttpError(
                    view,
                    request,
                    errorResponse
                )

                if (
                    request.isForMainFrame &&
                    errorResponse.statusCode >= 500
                ) {

                    showError(
                        "CPOTIFY server is temporarily " +
                        "unavailable.\nPlease try again."
                    )
                }
            }

            override fun onReceivedSslError(
                view: WebView,
                handler: SslErrorHandler,
                error: SslError
            ) {

                handler.cancel()

                showError(
                    "A secure connection could not " +
                    "be established.\nPlease try again later."
                )
            }
        }

        webView.webChromeClient =
            object : WebChromeClient() {

                override fun onProgressChanged(
                    view: WebView,
                    newProgress: Int
                ) {

                    progressBar.progress = newProgress

                    progressBar.visibility =
                        if (
                            newProgress >= 100 ||
                            pageFailed
                        ) {

                            View.GONE

                        } else {

                            View.VISIBLE
                        }
                }

                override fun onShowFileChooser(
                    webView: WebView,
                    callback: ValueCallback<Array<Uri>>,
                    params: FileChooserParams
                ): Boolean {

                    val currentUrl = webView.url

                    if (
                        currentUrl == null ||
                        !isTrustedUrl(Uri.parse(currentUrl))
                    ) {

                        callback.onReceiveValue(null)

                        return true
                    }

                    fileCallback?.onReceiveValue(null)

                    fileCallback = callback

                    try {

                        val intent = params.createIntent()

                        filePicker.launch(intent)

                    } catch (exception: Exception) {

                        fileCallback?.onReceiveValue(null)

                        fileCallback = null

                        Toast.makeText(
                            this@MainActivity,
                            "Unable to open file picker.",
                            Toast.LENGTH_SHORT
                        ).show()
                    }

                    return true
                }
            }
    }

    private fun isTrustedUrl(uri: Uri): Boolean {

        return uri.scheme.equals(
            "https",
            ignoreCase = true
        ) && uri.host.equals(
            ALLOWED_HOST,
            ignoreCase = true
        ) && (
            uri.port == -1 ||
            uri.port == 443
        )
    }

    private fun openExternalLink(uri: Uri) {

        try {

            startActivity(
                Intent(Intent.ACTION_VIEW, uri)
            )

        } catch (exception: Exception) {

            Toast.makeText(
                this,
                "Unable to open link.",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private fun showError(message: String) {

        pageFailed = true

        errorMessage.text = message

        progressBar.visibility = View.GONE

        webView.visibility = View.GONE

        errorLayout.visibility = View.VISIBLE
    }

    private fun retryPage() {

        pageFailed = false

        errorLayout.visibility = View.GONE

        webView.visibility = View.VISIBLE

        webView.loadUrl(lastPageUrl)
    }

    private fun configureBackButton() {

        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {

                override fun handleOnBackPressed() {

                    if (webView.canGoBack()) {

                        webView.goBack()

                    } else {

                        moveTaskToBack(true)
                    }
                }
            }
        )
    }

    override fun onSaveInstanceState(
        outState: Bundle
    ) {

        webView.saveState(outState)

        super.onSaveInstanceState(outState)
    }

    override fun onPause() {

        CookieManager.getInstance().flush()

        super.onPause()
    }

    override fun onDestroy() {

        fileCallback?.onReceiveValue(null)

        fileCallback = null

        CookieManager.getInstance().flush()

        webView.stopLoading()

        webView.destroy()

        super.onDestroy()
    }

    private fun dp(value: Int): Int {

        return (
            value * resources.displayMetrics.density
        ).toInt()
    }
}
