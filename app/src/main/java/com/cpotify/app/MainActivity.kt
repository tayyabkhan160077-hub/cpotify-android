package com.cpotify.app

import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.net.http.SslError
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.MimeTypeMap
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat

/**
 * =====================================================
 * CPOTIFY V1.2.1.9
 * Android Native Application Engine
 *
 * APK Version: 1.1.0
 * =====================================================
 */

class MainActivity : AppCompatActivity() {

    companion object {

        private const val TRUSTED_HOST = "cpotify.cu.ma"

        private const val APP_BACKGROUND = "#121212"

        private const val APP_ACCENT = "#1ED760"

        private const val TEXT_SECONDARY = "#A7A7A7"

    }

    private lateinit var rootLayout: FrameLayout

    private lateinit var webView: WebView

    private lateinit var progressBar: ProgressBar

    private lateinit var errorScreen: ScrollView

    private lateinit var errorTitle: TextView

    private lateinit var errorDescription: TextView

    private lateinit var retryButton: Button

    private lateinit var websiteUrl: String

    private var lastPageUrl: String = ""

    private var currentPageUrl: String = ""

    private var pageFailed = false

    private var rendererGone = false

    private var backHandling = false

    private var fileChooserActive = false

    private var fileCallback:
        ValueCallback<Array<Uri>>? = null


    /*
    |--------------------------------------------------------------------------
    | Android File Picker
    |--------------------------------------------------------------------------
    */

    private val filePicker = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->

        fileChooserActive = false

        val callback = fileCallback

        fileCallback = null

        if (callback != null) {

            if (
                result.resultCode == RESULT_OK &&
                !rendererGone &&
                isTrustedUrl(webView.url)
            ) {

                val selectedFiles = mutableListOf<Uri>()

                val intent = result.data

                val clipData = intent?.clipData

                if (clipData != null) {

                    for (index in 0 until clipData.itemCount) {

                        val uri = clipData.getItemAt(index).uri

                        if (uri != null) {

                            selectedFiles.add(uri)

                        }

                    }

                } else {

                    intent?.data?.let { uri ->

                        selectedFiles.add(uri)

                    }

                }

                val safeFiles = selectedFiles
                    .distinct()
                    .filter { uri ->

                        isSafeSelectedFile(uri)

                    }
                    .toTypedArray()

                if (safeFiles.isNotEmpty()) {

                    callback.onReceiveValue(safeFiles)

                } else {

                    callback.onReceiveValue(null)

                    showToast(
                        getString(R.string.file_selection_error)
                    )

                }

            } else {

                callback.onReceiveValue(null)

            }

        }

    }


    /*
    |--------------------------------------------------------------------------
    | Application Initialization
    |--------------------------------------------------------------------------
    */

    override fun onCreate(savedInstanceState: Bundle?) {

        installSplashScreen()

        super.onCreate(savedInstanceState)

        websiteUrl = getString(R.string.website_url)

        lastPageUrl = websiteUrl

        configureWindow()

        createInterface()

        configureWebView()

        configureBackNavigation()

        if (savedInstanceState != null) {

            val savedUrl = savedInstanceState
                .getString("last_page_url")

            if (isTrustedUrl(savedUrl)) {

                lastPageUrl = savedUrl!!

            }

            val restoredState = webView.restoreState(
                savedInstanceState
            )

            if (restoredState == null) {

                loadWebsite(lastPageUrl)

            } else {

                val restoredUrl = webView.url

                if (isTrustedUrl(restoredUrl)) {

                    lastPageUrl = restoredUrl!!

                    currentPageUrl = restoredUrl

                } else {

                    loadWebsite(websiteUrl)

                }

            }

        } else {

            loadWebsite(websiteUrl)

        }

    }


    /*
    |--------------------------------------------------------------------------
    | Android Window Configuration
    |--------------------------------------------------------------------------
    */

    @Suppress("DEPRECATION")
    private fun configureWindow() {

        WindowCompat.setDecorFitsSystemWindows(
            window,
            false
        )

        window.statusBarColor = Color.TRANSPARENT

        window.navigationBarColor = Color.TRANSPARENT

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {

            window.isStatusBarContrastEnforced = false

            window.isNavigationBarContrastEnforced = false

        }

        window.decorView.setBackgroundColor(
            Color.parseColor(APP_BACKGROUND)
        )

    }


    /*
    |--------------------------------------------------------------------------
    | Native Application Interface
    |--------------------------------------------------------------------------
    */

    private fun createInterface() {

        rootLayout = FrameLayout(this).apply {

            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )

            setBackgroundColor(
                Color.parseColor(APP_BACKGROUND)
            )

        }

        webView = WebView(this).apply {

            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )

            setBackgroundColor(
                Color.parseColor(APP_BACKGROUND)
            )

            isVerticalScrollBarEnabled = false

            isHorizontalScrollBarEnabled = false

            overScrollMode = View.OVER_SCROLL_NEVER

        }

        rootLayout.addView(webView)

        progressBar = ProgressBar(
            this,
            null,
            android.R.attr.progressBarStyleHorizontal
        ).apply {

            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(3),
                Gravity.TOP
            )

            max = 100

            progress = 0

            progressTintList = ColorStateList.valueOf(
                Color.parseColor(APP_ACCENT)
            )

            progressBackgroundTintList =
                ColorStateList.valueOf(
                    Color.parseColor(APP_BACKGROUND)
                )

            visibility = View.GONE

            contentDescription = getString(
                R.string.loading
            )

        }

        rootLayout.addView(progressBar)

        createErrorScreen()

        rootLayout.addView(errorScreen)

        setContentView(rootLayout)

        configureWindowInsets()

    }


    /*
    |--------------------------------------------------------------------------
    | Safe Areas And Keyboard Insets
    |--------------------------------------------------------------------------
    */

    private fun configureWindowInsets() {

        val controller = WindowCompat.getInsetsController(
            window,
            rootLayout
        )

        controller.isAppearanceLightStatusBars = false

        controller.isAppearanceLightNavigationBars = false

        ViewCompat.setOnApplyWindowInsetsListener(
            rootLayout
        ) { view, windowInsets ->

            val insets = windowInsets.getInsets(

                WindowInsetsCompat.Type.systemBars() or

                WindowInsetsCompat.Type.displayCutout() or

                WindowInsetsCompat.Type.ime()

            )

            view.setPadding(

                insets.left,

                insets.top,

                insets.right,

                insets.bottom

            )

            WindowInsetsCompat.CONSUMED

        }

        ViewCompat.requestApplyInsets(rootLayout)

    }


    /*
    |--------------------------------------------------------------------------
    | Native Connection Error Screen
    |--------------------------------------------------------------------------
    */

    private fun createErrorScreen() {

        errorScreen = ScrollView(this).apply {

            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )

            setBackgroundColor(
                Color.parseColor(APP_BACKGROUND)
            )

            isFillViewport = true

            isVerticalScrollBarEnabled = false

            visibility = View.GONE

        }

        val container = LinearLayout(this).apply {

            orientation = LinearLayout.VERTICAL

            gravity = Gravity.CENTER

            setPadding(
                dp(28),
                dp(28),
                dp(28),
                dp(28)
            )

            layoutParams = ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )

        }

        val logo = ImageView(this).apply {

            setImageResource(R.drawable.ic_launcher)

            scaleType = ImageView.ScaleType.FIT_CENTER

            contentDescription = getString(
                R.string.app_name
            )

            layoutParams = LinearLayout.LayoutParams(
                dp(88),
                dp(88)
            ).apply {

                bottomMargin = dp(24)

            }

        }

        container.addView(logo)

        errorTitle = TextView(this).apply {

            textSize = 23f

            gravity = Gravity.CENTER

            setTextColor(Color.WHITE)

            setTypeface(
                Typeface.DEFAULT,
                Typeface.BOLD
            )

        }

        container.addView(errorTitle)

        errorDescription = TextView(this).apply {

            textSize = 14f

            gravity = Gravity.CENTER

            setTextColor(
                Color.parseColor(TEXT_SECONDARY)
            )

            setLineSpacing(dp(3).toFloat(), 1f)

            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {

                topMargin = dp(12)

                bottomMargin = dp(28)

            }

        }

        container.addView(errorDescription)

        retryButton = Button(this).apply {

            text = getString(R.string.retry)

            textSize = 14f

            isAllCaps = false

            setTextColor(
                Color.parseColor("#07170D")
            )

            setTypeface(
                Typeface.DEFAULT,
                Typeface.BOLD
            )

            background = GradientDrawable().apply {

                setColor(
                    Color.parseColor(APP_ACCENT)
                )

                cornerRadius = dp(24).toFloat()

            }

            layoutParams = LinearLayout.LayoutParams(
                dp(180),
                dp(48)
            )

            setOnClickListener {

                if (rendererGone) {

                    recreate()

                } else {

                    loadWebsite(lastPageUrl)

                }

            }

        }

        container.addView(retryButton)

        errorScreen.addView(container)

    }


    /*
    |--------------------------------------------------------------------------
    | Secure WebView Configuration
    |--------------------------------------------------------------------------
    */

    @SuppressLint("SetJavaScriptEnabled")
    @Suppress("DEPRECATION")
    private fun configureWebView() {

        with(webView.settings) {

            javaScriptEnabled = true

            domStorageEnabled = true

            databaseEnabled = true

            allowFileAccess = false

            allowContentAccess = true

            allowFileAccessFromFileURLs = false

            allowUniversalAccessFromFileURLs = false

            mixedContentMode =
                WebSettings.MIXED_CONTENT_NEVER_ALLOW

            mediaPlaybackRequiresUserGesture = true

            javaScriptCanOpenWindowsAutomatically = false

            setSupportMultipleWindows(false)

            setSupportZoom(false)

            builtInZoomControls = false

            displayZoomControls = false

            useWideViewPort = true

            loadWithOverviewMode = true

            textZoom = 100

            cacheMode = WebSettings.LOAD_DEFAULT

            safeBrowsingEnabled = true

            userAgentString =
                "$userAgentString CPOTIFYAndroid/1.1.0"

        }

        val cookies = CookieManager.getInstance()

        cookies.setAcceptCookie(true)

        cookies.setAcceptThirdPartyCookies(
            webView,
            false
        )

        WebView.setWebContentsDebuggingEnabled(false)

        configureWebViewClient()

        configureChromeClient()

    }


    /*
    |--------------------------------------------------------------------------
    | Trusted Website Validation
    |--------------------------------------------------------------------------
    */

    private fun isTrustedUrl(value: String?): Boolean {

        if (value.isNullOrBlank()) {

            return false

        }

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

            (uri.port == -1 || uri.port == 443)

        } catch (_: Exception) {

            false

        }

    }


    /*
    |--------------------------------------------------------------------------
    | WebView Navigation And Security
    |--------------------------------------------------------------------------
    */

    private fun configureWebViewClient() {

        webView.webViewClient = object : WebViewClient() {

            override fun shouldOverrideUrlLoading(

                view: WebView,

                request: WebResourceRequest

            ): Boolean {

                val destination = request.url.toString()

                if (isTrustedUrl(destination)) {

                    return false

                }

                if (!request.isForMainFrame) {

                    return true

                }

                if (

                    request.url.scheme.equals(
                        "https",
                        ignoreCase = true
                    ) &&

                    request.hasGesture()

                ) {

                    openExternalLink(request.url)

                }

                return true

            }

            override fun onPageStarted(

                view: WebView,

                url: String?,

                favicon: android.graphics.Bitmap?

            ) {

                cancelFileSelection()

                if (!isTrustedUrl(url)) {

                    view.stopLoading()

                    showConnectionError(
                        secureError = true
                    )

                    return

                }

                currentPageUrl = url!!

                lastPageUrl = url

                pageFailed = false

                errorScreen.visibility = View.GONE

                view.visibility = View.VISIBLE

                progressBar.progress = 0

                progressBar.visibility = View.VISIBLE

            }

            override fun onPageFinished(

                view: WebView,

                url: String?

            ) {

                if (

                    pageFailed ||

                    !isTrustedUrl(url) ||

                    url != currentPageUrl

                ) {

                    return

                }

                progressBar.visibility = View.GONE

                errorScreen.visibility = View.GONE

                view.visibility = View.VISIBLE

                CookieManager.getInstance().flush()

            }

            override fun onReceivedError(

                view: WebView,

                request: WebResourceRequest,

                error: WebResourceError

            ) {

                if (

                    request.isForMainFrame &&

                    request.url.toString() == currentPageUrl

                ) {

                    showConnectionError()

                }

            }

            override fun onReceivedHttpError(

                view: WebView,

                request: WebResourceRequest,

                errorResponse: WebResourceResponse

            ) {

                if (

                    request.isForMainFrame &&

                    request.url.toString() == currentPageUrl &&

                    errorResponse.statusCode >= 500

                ) {

                    showConnectionError()

                }

            }

            override fun onReceivedSslError(

                view: WebView,

                handler: SslErrorHandler,

                error: SslError

            ) {

                handler.cancel()

                if (

                    error.url == currentPageUrl ||

                    error.url == view.url

                ) {

                    showConnectionError(
                        secureError = true
                    )

                }

            }

            override fun onRenderProcessGone(

                view: WebView,

                detail: RenderProcessGoneDetail

            ): Boolean {

                cancelFileSelection()

                rendererGone = true

                pageFailed = true

                rootLayout.removeView(view)

                view.destroy()

                progressBar.visibility = View.GONE

                errorTitle.text = getString(
                    R.string.renderer_error
                )

                errorDescription.text = getString(
                    R.string.renderer_error_description
                )

                errorScreen.visibility = View.VISIBLE

                return true

            }

        }

    }


    /*
    |--------------------------------------------------------------------------
    | Chrome Client And Upload Integration
    |--------------------------------------------------------------------------
    */

    private fun configureChromeClient() {

        webView.webChromeClient = object : WebChromeClient() {

            override fun onProgressChanged(

                view: WebView,

                newProgress: Int

            ) {

                if (pageFailed || rendererGone) {

                    return

                }

                progressBar.progress = newProgress

                progressBar.visibility = if (
                    newProgress >= 100
                ) {

                    View.GONE

                } else {

                    View.VISIBLE

                }

            }

            override fun onShowFileChooser(

                webView: WebView,

                filePathCallback: ValueCallback<Array<Uri>>,

                fileChooserParams: FileChooserParams

            ): Boolean {

                if (

                    !isTrustedUrl(webView.url) ||

                    fileChooserActive ||

                    rendererGone

                ) {

                    filePathCallback.onReceiveValue(null)

                    return true

                }

                cancelFileSelection()

                fileCallback = filePathCallback

                val acceptedTypes = fileChooserParams
                    .acceptTypes
                    .orEmpty()
                    .flatMap { it.split(",") }
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .mapNotNull { type ->

                        if (type.startsWith(".")) {

                            MimeTypeMap
                                .getSingleton()
                                .getMimeTypeFromExtension(

                                    type.removePrefix(".")
                                        .lowercase()

                                )

                        } else if (type.contains("/")) {

                            type

                        } else {

                            null

                        }

                    }
                    .distinct()

                val pickerIntent = Intent(
                    Intent.ACTION_OPEN_DOCUMENT
                ).apply {

                    addCategory(
                        Intent.CATEGORY_OPENABLE
                    )

                    type = if (acceptedTypes.size == 1) {

                        acceptedTypes.first()

                    } else {

                        "*/*"

                    }

                    if (acceptedTypes.size > 1) {

                        putExtra(

                            Intent.EXTRA_MIME_TYPES,

                            acceptedTypes.toTypedArray()

                        )

                    }

                    putExtra(

                        Intent.EXTRA_ALLOW_MULTIPLE,

                        fileChooserParams.mode ==
                            FileChooserParams.MODE_OPEN_MULTIPLE

                    )

                    addFlags(
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )

                }

                return try {

                    fileChooserActive = true

                    filePicker.launch(pickerIntent)

                    true

                } catch (_: Exception) {

                    fileChooserActive = false

                    cancelFileSelection()

                    showToast(
                        getString(
                            R.string.file_selection_error
                        )
                    )

                    true

                }

            }

        }

    }


    /*
    |--------------------------------------------------------------------------
    | File Selection Security
    |--------------------------------------------------------------------------
    */

    @Suppress("DEPRECATION")
    private fun isSafeSelectedFile(uri: Uri): Boolean {

        if (uri.scheme != "content") {

            return false

        }

        val authority = uri.authority ?: return false

        return try {

            val provider = packageManager
                .resolveContentProvider(
                    authority,
                    0
                )

            if (

                provider?.applicationInfo?.uid ==
                    applicationInfo.uid

            ) {

                return false

            }

            val permission = checkUriPermission(

                uri,

                Process.myPid(),

                Process.myUid(),

                Intent.FLAG_GRANT_READ_URI_PERMISSION

            )

            permission == PackageManager.PERMISSION_GRANTED

        } catch (_: Exception) {

            false

        }

    }

    private fun cancelFileSelection() {

        val callback = fileCallback

        fileCallback = null

        callback?.onReceiveValue(null)

    }


    /*
    |--------------------------------------------------------------------------
    | Android Back Navigation
    |--------------------------------------------------------------------------
    */

    private fun configureBackNavigation() {

        onBackPressedDispatcher.addCallback(

            this,

            object : OnBackPressedCallback(true) {

                override fun handleOnBackPressed() {

                    handleNativeBack()

                }

            }

        )

    }

    private fun handleNativeBack() {

        if (backHandling) {

            return

        }

        if (

            rendererGone ||

            errorScreen.visibility == View.VISIBLE ||

            !isTrustedUrl(webView.url)

        ) {

            navigateBackOrMinimize()

            return

        }

        backHandling = true

        val script = """
            (function () {

                try {

                    const player =
                        window.CPOTIFYMobilePlayer;

                    if (
                        player &&
                        typeof player.isOpen === 'function' &&
                        typeof player.close === 'function' &&
                        player.isOpen()
                    ) {

                        player.close();

                        return true;

                    }

                    const dialogs =
                        document.querySelectorAll(
                            'dialog[open]'
                        );

                    if (dialogs.length > 0) {

                        const dialog =
                            dialogs[dialogs.length - 1];

                        const closeButton =
                            dialog.querySelector(
                                '#closeUploadModal,' +
                                '.metadata-close,' +
                                '.artwork-close-button,' +
                                '.cpotify-privacy-close,' +
                                '.cpotify-library-dialog-close,' +
                                '.cpotify-playlist-close'
                            );

                        if (
                            closeButton &&
                            !closeButton.disabled
                        ) {

                            closeButton.click();

                        }

                        return true;

                    }

                    const homeView =
                        document.getElementById(
                            'homeView'
                        );

                    const homeButton =
                        document.querySelector(
                            '.mobile-nav [data-view="home"]'
                        );

                    if (
                        homeView &&
                        homeButton &&
                        homeView.getClientRects().length === 0
                    ) {

                        homeButton.click();

                        return true;

                    }

                    return false;

                } catch (error) {

                    return false;

                }

            })();
        """.trimIndent()

        webView.evaluateJavascript(script) { result ->

            backHandling = false

            if (

                !isFinishing &&

                !isDestroyed &&

                result != "true"

            ) {

                navigateBackOrMinimize()

            }

        }

    }

    private fun navigateBackOrMinimize() {

        if (!rendererGone && webView.canGoBack()) {

            val history = webView.copyBackForwardList()

            val previousIndex = history.currentIndex - 1

            if (previousIndex >= 0) {

                val previousPage = history
                    .getItemAtIndex(previousIndex)

                if (isTrustedUrl(previousPage?.url)) {

                    pageFailed = false

                    errorScreen.visibility = View.GONE

                    webView.visibility = View.VISIBLE

                    webView.goBack()

                    return

                }

            }

        }

        moveTaskToBack(true)

    }


    /*
    |--------------------------------------------------------------------------
    | Website Loading
    |--------------------------------------------------------------------------
    */

    private fun loadWebsite(value: String) {

        if (rendererGone) {

            recreate()

            return

        }

        val destination = if (isTrustedUrl(value)) {

            value

        } else {

            websiteUrl

        }

        lastPageUrl = destination

        currentPageUrl = destination

        if (!hasInternetConnection()) {

            showConnectionError()

            return

        }

        pageFailed = false

        errorScreen.visibility = View.GONE

        webView.visibility = View.VISIBLE

        progressBar.progress = 0

        progressBar.visibility = View.VISIBLE

        webView.loadUrl(destination)

    }


    /*
    |--------------------------------------------------------------------------
    | Connection Management
    |--------------------------------------------------------------------------
    */

    private fun hasInternetConnection(): Boolean {

        val manager = getSystemService(
            CONNECTIVITY_SERVICE
        ) as ConnectivityManager

        val network = manager.activeNetwork
            ?: return false

        val capabilities = manager
            .getNetworkCapabilities(network)
            ?: return false

        return capabilities.hasCapability(

            NetworkCapabilities.NET_CAPABILITY_INTERNET

        )

    }

    private fun showConnectionError(

        secureError: Boolean = false

    ) {

        if (rendererGone) {

            return

        }

        pageFailed = true

        progressBar.visibility = View.GONE

        webView.visibility = View.INVISIBLE

        when {

            secureError -> {

                errorTitle.text = getString(
                    R.string.secure_connection_error
                )

                errorDescription.text = getString(
                    R.string.secure_connection_description
                )

            }

            !hasInternetConnection() -> {

                errorTitle.text = getString(
                    R.string.no_internet
                )

                errorDescription.text = getString(
                    R.string.offline_description
                )

            }

            else -> {

                errorTitle.text = getString(
                    R.string.connection_error
                )

                errorDescription.text = getString(
                    R.string.connection_error_description
                )

            }

        }

        errorScreen.visibility = View.VISIBLE

    }


    /*
    |--------------------------------------------------------------------------
    | External Links
    |--------------------------------------------------------------------------
    */

    private fun openExternalLink(uri: Uri) {

        try {

            startActivity(

                Intent(
                    Intent.ACTION_VIEW,
                    uri
                )

            )

        } catch (_: Exception) {

            showToast(
                getString(R.string.external_link_error)
            )

        }

    }


    /*
    |--------------------------------------------------------------------------
    | Utility Methods
    |--------------------------------------------------------------------------
    */

    private fun dp(value: Int): Int {

        return (

            value * resources.displayMetrics.density + 0.5f

        ).toInt()

    }

    private fun showToast(message: String) {

        Toast.makeText(

            this,

            message,

            Toast.LENGTH_SHORT

        ).show()

    }


    /*
    |--------------------------------------------------------------------------
    | Application Lifecycle
    |--------------------------------------------------------------------------
    */

    override fun onResume() {

        super.onResume()

        if (::webView.isInitialized && !rendererGone) {

            webView.onResume()

        }

    }

    override fun onPause() {

        CookieManager.getInstance().flush()

        /*
         * Preserve the WebView playback lifecycle.
         *
         * Do not globally pause WebView timers here.
         */

        super.onPause()

    }

    override fun onSaveInstanceState(outState: Bundle) {

        outState.putString(

            "last_page_url",

            lastPageUrl

        )

        if (::webView.isInitialized && !rendererGone) {

            webView.saveState(outState)

        }

        super.onSaveInstanceState(outState)

    }

    override fun onDestroy() {

        cancelFileSelection()

        if (::webView.isInitialized && !rendererGone) {

            webView.stopLoading()

            (webView.parent as? ViewGroup)
                ?.removeView(webView)

            webView.destroy()

        }

        super.onDestroy()

    }

}

/*
|--------------------------------------------------------------------------
| END OF CPOTIFY ANDROID NATIVE ENGINE
|--------------------------------------------------------------------------
*/
