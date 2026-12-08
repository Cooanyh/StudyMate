package xin.coren.studymate.ui.feature.quiz

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.DownloadManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Base64
import android.view.ViewGroup
import android.webkit.DownloadListener
import android.webkit.GeolocationPermissions
import android.webkit.JavascriptInterface
import android.webkit.MimeTypeMap
import android.webkit.PermissionRequest
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.Keep
import androidx.core.content.ContextCompat
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.serialization.Serializable
import xin.coren.studymate.R
import xin.coren.studymate.ui.components.IosNavigationBar
import xin.coren.studymate.ui.theme.LocalIosColors
import java.io.File
import java.io.FileOutputStream

@Keep
@Serializable
object RandomQuizDestination

private const val RANDOM_QUIZ_URL = "https://www.coren.xin/practise/"
private const val RANDOM_QUIZ_ALLOWED_HOST_SUFFIX = "coren.xin"
private const val RANDOM_QUIZ_LIGHT_BG = 0xFFF8FAFC.toInt()
private const val RANDOM_QUIZ_DARK_BG = 0xFF0A0F1C.toInt()

private fun buildSyncRandomQuizThemeJs(isDark: Boolean): String {
    val targetTheme = if (isDark) "dark" else "light"
    return """
(function() {
  var target = '$targetTheme';
  try {
    localStorage.setItem('quizApp_theme', target);
    document.documentElement.removeAttribute('data-initial-theme');
    if (typeof setTheme === 'function') {
      setTheme(target);
    } else if (document.body) {
      if (target === 'dark') {
        document.body.removeAttribute('data-theme');
      } else {
        document.body.setAttribute('data-theme', 'light');
      }
      if (window.syncGrokTheme) window.syncGrokTheme();
      if (window.RandomQuizSceneThemes && window.RandomQuizSceneThemes.syncMode) {
        window.RandomQuizSceneThemes.syncMode();
      }
    }
  } catch (e) {}
})();
    """.trimIndent()
}

private const val JS_RANDOM_QUIZ_HELPERS = """
(function() {
  if (window.__rqAndroidHelpersInstalled) return;
  window.__rqAndroidHelpersInstalled = true;

  var origAnchorClick = HTMLAnchorElement.prototype.click;
  HTMLAnchorElement.prototype.click = function() {
    try {
      var href = this.getAttribute('href') || this.href || '';
      var hasDownload = this.hasAttribute('download');
      if (hasDownload && (href.indexOf('blob:') === 0 || href.indexOf('data:') === 0)) {
        var filename = this.getAttribute('download') || 'export';
        fetch(href)
          .then(function(res) { return res.blob(); })
          .then(function(blob) {
            var reader = new FileReader();
            reader.onloadend = function() {
              if (window.AndroidBridge && window.AndroidBridge.saveBase64File) {
                window.AndroidBridge.saveBase64File(reader.result, filename, blob.type || '');
              }
            };
            reader.readAsDataURL(blob);
          })
          .catch(function() {});
        return;
      }
    } catch (e) {}
    return origAnchorClick.apply(this, arguments);
  };
})();
"""

@Keep
private class RandomQuizAndroidBridge(
    private val context: Context
) {
    private val mainHandler = Handler(Looper.getMainLooper())

    @Keep
    @JavascriptInterface
    fun setLightStatusBar(isLight: Boolean) {
    }

    @Keep
    @JavascriptInterface
    fun saveBase64File(dataUrl: String, filename: String, mimeType: String) {
        saveRandomQuizBase64ToDownloads(context, mainHandler, dataUrl, filename, mimeType)
    }
}

private fun saveRandomQuizBase64ToDownloads(
    context: Context,
    mainHandler: Handler,
    dataUrl: String,
    rawFilename: String,
    rawMimeType: String
) {
    runCatching {
        val commaIdx = dataUrl.indexOf(',')
        val header = if (commaIdx > 0) dataUrl.substring(0, commaIdx) else ""
        val base64Body = if (commaIdx >= 0) dataUrl.substring(commaIdx + 1) else dataUrl
        val bytes = Base64.decode(base64Body, Base64.DEFAULT)

        val headerMime = header
            .removePrefix("data:")
            .substringBefore(';')
            .takeIf { it.contains('/') }
        val mimeType = rawMimeType.takeIf { it.isNotBlank() }
            ?: headerMime
            ?: "application/octet-stream"

        var filename = rawFilename.ifBlank { "RandomQuiz_Export" }
        if (!filename.contains('.')) {
            val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mimeType)
            if (!ext.isNullOrBlank()) {
                filename = "$filename.$ext"
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, filename)
                put(MediaStore.Downloads.MIME_TYPE, mimeType)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            }
            val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: error("无法创建下载文件")
            context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
        } else {
            @Suppress("DEPRECATION")
            val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            if (!dir.exists()) dir.mkdirs()
            val outFile = File(dir, filename)
            FileOutputStream(outFile).use { it.write(bytes) }
        }

        mainHandler.post {
            Toast.makeText(context, "已保存到下载目录: $filename", Toast.LENGTH_LONG).show()
        }
    }.onFailure { err ->
        mainHandler.post {
            Toast.makeText(context, "保存失败: ${err.message}", Toast.LENGTH_SHORT).show()
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun RandomQuizWebViewScreen(
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val hapticFeedback = LocalHapticFeedback.current
    val iosColors = LocalIosColors.current
    val isDark = iosColors.isDark
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var loadProgress by remember { mutableIntStateOf(0) }
    var isLoading by remember { mutableStateOf(true) }
    var filePathCallback by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
    var pendingGeoOrigin by remember { mutableStateOf<String?>(null) }
    var pendingGeoCallback by remember { mutableStateOf<GeolocationPermissions.Callback?>(null) }
    var pendingWebPermissionRequest by remember { mutableStateOf<PermissionRequest?>(null) }

    val isLocationGranted: () -> Boolean = {
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_COARSE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
    }

    val isAudioGranted: () -> Boolean = {
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    val isCameraGranted: () -> Boolean = {
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val isGranted = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true ||
            isLocationGranted()
        val origin = pendingGeoOrigin
        val callback = pendingGeoCallback
        pendingGeoOrigin = null
        pendingGeoCallback = null
        if (callback != null && origin != null) {
            callback.invoke(origin, isGranted, false)
        }
    }

    val mediaPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val request = pendingWebPermissionRequest
        pendingWebPermissionRequest = null
        if (request != null) {
            val grantedResources = request.resources.filter { resource ->
                when (resource) {
                    PermissionRequest.RESOURCE_AUDIO_CAPTURE ->
                        grants[Manifest.permission.RECORD_AUDIO] == true || isAudioGranted()
                    PermissionRequest.RESOURCE_VIDEO_CAPTURE ->
                        grants[Manifest.permission.CAMERA] == true || isCameraGranted()
                    else -> true
                }
            }
            if (grantedResources.isNotEmpty()) {
                runCatching { request.grant(grantedResources.toTypedArray()) }
            } else {
                runCatching { request.deny() }
            }
        }
    }

    LaunchedEffect(Unit) {
        val missingPermissions = buildList {
            if (!isLocationGranted()) {
                add(Manifest.permission.ACCESS_FINE_LOCATION)
                add(Manifest.permission.ACCESS_COARSE_LOCATION)
            }
            if (!isAudioGranted()) {
                add(Manifest.permission.RECORD_AUDIO)
            }
            if (!isCameraGranted()) {
                add(Manifest.permission.CAMERA)
            }
        }
        if (missingPermissions.isNotEmpty()) {
            locationPermissionLauncher.launch(missingPermissions.toTypedArray())
        }
    }

    LaunchedEffect(isDark, webViewRef) {
        val currentWebView = webViewRef ?: return@LaunchedEffect
        currentWebView.setBackgroundColor(if (isDark) RANDOM_QUIZ_DARK_BG else RANDOM_QUIZ_LIGHT_BG)
        currentWebView.evaluateJavascript(buildSyncRandomQuizThemeJs(isDark), null)
    }

    val fileChooserLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val callback = filePathCallback ?: return@rememberLauncherForActivityResult
        filePathCallback = null
        if (result.resultCode != Activity.RESULT_OK) {
            callback.onReceiveValue(null)
            return@rememberLauncherForActivityResult
        }
        val data = result.data
        val clipData = data?.clipData
        val uris: Array<Uri>? = when {
            clipData != null && clipData.itemCount > 0 ->
                Array(clipData.itemCount) { idx -> clipData.getItemAt(idx).uri }
            else -> WebChromeClient.FileChooserParams.parseResult(result.resultCode, data)
        }
        callback.onReceiveValue(uris)
    }

    BackHandler {
        val currentWebView = webViewRef
        if (currentWebView != null && currentWebView.canGoBack()) {
            currentWebView.goBack()
        } else {
            onBack()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            filePathCallback?.onReceiveValue(null)
            filePathCallback = null
            pendingGeoCallback?.invoke(pendingGeoOrigin.orEmpty(), false, false)
            pendingGeoOrigin = null
            pendingGeoCallback = null
            runCatching { pendingWebPermissionRequest?.deny() }
            pendingWebPermissionRequest = null
            webViewRef?.apply {
                stopLoading()
                destroy()
            }
            webViewRef = null
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(iosColors.background)
    ) {
        IosNavigationBar(
            title = "RandomQuiz",
            onBack = {
                hapticFeedback.performHapticFeedback(HapticFeedbackType.ContextClick)
                onBack()
            },
            actions = {
                IconButton(onClick = {
                    hapticFeedback.performHapticFeedback(HapticFeedbackType.ContextClick)
                    webViewRef?.reload()
                }) {
                    Icon(
                        painter = painterResource(R.drawable.ic_refresh_rounded),
                        contentDescription = "刷新",
                        tint = iosColors.primary,
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(onClick = {
                    hapticFeedback.performHapticFeedback(HapticFeedbackType.ContextClick)
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(RANDOM_QUIZ_URL)))
                    }
                }) {
                    Icon(
                        painter = painterResource(R.drawable.ic_link),
                        contentDescription = "浏览器打开",
                        tint = iosColors.primary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        )

        if (isLoading && loadProgress in 1..99) {
            LinearProgressIndicator(
                progress = { loadProgress / 100f },
                modifier = Modifier.fillMaxWidth(),
                color = iosColors.primary,
                trackColor = iosColors.separator
            )
        }

        AndroidView(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .imePadding(),
            factory = { ctx ->
                WebView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    setBackgroundColor(if (isDark) RANDOM_QUIZ_DARK_BG else RANDOM_QUIZ_LIGHT_BG)
                    settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        databaseEnabled = true
                        setGeolocationEnabled(true)
                        allowFileAccess = true
                        allowContentAccess = true
                        useWideViewPort = true
                        loadWithOverviewMode = true
                        mediaPlaybackRequiresUserGesture = false
                        mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                        cacheMode = WebSettings.LOAD_DEFAULT
                        userAgentString = "$userAgentString RandomQuizAndroid/1.0"
                    }

                    addJavascriptInterface(RandomQuizAndroidBridge(ctx), "AndroidBridge")

                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(
                            view: WebView?,
                            request: WebResourceRequest?
                        ): Boolean {
                            val targetUri = request?.url ?: return false
                            val scheme = targetUri.scheme?.lowercase() ?: return false
                            if (scheme == "http" || scheme == "https") {
                                val host = targetUri.host?.lowercase().orEmpty()
                                if (host == RANDOM_QUIZ_ALLOWED_HOST_SUFFIX || host.endsWith(".$RANDOM_QUIZ_ALLOWED_HOST_SUFFIX")) {
                                    return false
                                }
                                runCatching {
                                    ctx.startActivity(Intent(Intent.ACTION_VIEW, targetUri))
                                }.onFailure {
                                    Toast.makeText(ctx, "无法打开链接", Toast.LENGTH_SHORT).show()
                                }
                                return true
                            }
                            if (scheme != "blob" && scheme != "data" && scheme != "about") {
                                runCatching {
                                    ctx.startActivity(Intent(Intent.ACTION_VIEW, targetUri))
                                }.onFailure {
                                    Toast.makeText(ctx, "无法打开链接", Toast.LENGTH_SHORT).show()
                                }
                                return true
                            }
                            return false
                        }

                        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                            super.onPageStarted(view, url, favicon)
                            isLoading = true
                            view?.evaluateJavascript(buildSyncRandomQuizThemeJs(isDark), null)
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            super.onPageFinished(view, url)
                            isLoading = false
                            view?.evaluateJavascript(JS_RANDOM_QUIZ_HELPERS, null)
                            view?.evaluateJavascript(buildSyncRandomQuizThemeJs(isDark), null)
                        }
                    }

                    webChromeClient = object : WebChromeClient() {
                        override fun onProgressChanged(view: WebView?, newProgress: Int) {
                            super.onProgressChanged(view, newProgress)
                            loadProgress = newProgress
                            isLoading = newProgress < 100
                        }

                        override fun onGeolocationPermissionsShowPrompt(
                            origin: String?,
                            callback: GeolocationPermissions.Callback?
                        ) {
                            if (origin == null || callback == null) return
                            val host = runCatching { Uri.parse(origin).host?.lowercase().orEmpty() }.getOrDefault("")
                            val isAllowedOrigin = host == RANDOM_QUIZ_ALLOWED_HOST_SUFFIX ||
                                host.endsWith(".$RANDOM_QUIZ_ALLOWED_HOST_SUFFIX")
                            if (!isAllowedOrigin) {
                                callback.invoke(origin, false, false)
                                return
                            }
                            if (isLocationGranted()) {
                                callback.invoke(origin, true, false)
                            } else {
                                pendingGeoCallback?.invoke(pendingGeoOrigin.orEmpty(), false, false)
                                pendingGeoOrigin = origin
                                pendingGeoCallback = callback
                                locationPermissionLauncher.launch(
                                    arrayOf(
                                        Manifest.permission.ACCESS_FINE_LOCATION,
                                        Manifest.permission.ACCESS_COARSE_LOCATION
                                    )
                                )
                            }
                        }

                        override fun onPermissionRequest(request: PermissionRequest?) {
                            if (request == null) return
                            val host = runCatching { request.origin?.host?.lowercase().orEmpty() }.getOrDefault("")
                            val isAllowedOrigin = host == RANDOM_QUIZ_ALLOWED_HOST_SUFFIX ||
                                host.endsWith(".$RANDOM_QUIZ_ALLOWED_HOST_SUFFIX")
                            if (!isAllowedOrigin) {
                                runCatching { request.deny() }
                                return
                            }
                            val missingPermissions = buildList {
                                if (PermissionRequest.RESOURCE_AUDIO_CAPTURE in request.resources && !isAudioGranted()) {
                                    add(Manifest.permission.RECORD_AUDIO)
                                }
                                if (PermissionRequest.RESOURCE_VIDEO_CAPTURE in request.resources && !isCameraGranted()) {
                                    add(Manifest.permission.CAMERA)
                                }
                            }
                            if (missingPermissions.isEmpty()) {
                                runCatching { request.grant(request.resources) }
                            } else {
                                runCatching { pendingWebPermissionRequest?.deny() }
                                pendingWebPermissionRequest = request
                                mediaPermissionLauncher.launch(missingPermissions.toTypedArray())
                            }
                        }

                        override fun onPermissionRequestCanceled(request: PermissionRequest?) {
                            if (pendingWebPermissionRequest == request) {
                                pendingWebPermissionRequest = null
                            }
                        }

                        override fun onShowFileChooser(
                            webView: WebView?,
                            callback: ValueCallback<Array<Uri>>?,
                            fileChooserParams: FileChooserParams?
                        ): Boolean {
                            filePathCallback?.onReceiveValue(null)
                            filePathCallback = callback

                            val acceptTypes = fileChooserParams?.acceptTypes
                                ?.filter { it.isNotBlank() }
                                ?.toTypedArray()
                                ?: emptyArray()

                            val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
                                addCategory(Intent.CATEGORY_OPENABLE)
                                type = if (acceptTypes.size == 1) acceptTypes[0] else "*/*"
                                if (acceptTypes.size > 1) {
                                    putExtra(Intent.EXTRA_MIME_TYPES, acceptTypes)
                                }
                                if (fileChooserParams?.mode == FileChooserParams.MODE_OPEN_MULTIPLE) {
                                    putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                                }
                            }

                            return runCatching {
                                fileChooserLauncher.launch(Intent.createChooser(intent, "选择文件"))
                                true
                            }.getOrElse {
                                filePathCallback = null
                                false
                            }
                        }
                    }

                    setDownloadListener(
                        DownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
                            if (url.startsWith("data:")) {
                                val filename = URLUtil.guessFileName(url, contentDisposition, mimeType)
                                saveRandomQuizBase64ToDownloads(ctx, mainHandler, url, filename, mimeType)
                                return@DownloadListener
                            }
                            if (url.startsWith("blob:")) {
                                Toast.makeText(ctx, "正在准备导出文件...", Toast.LENGTH_SHORT).show()
                                return@DownloadListener
                            }
                            runCatching {
                                val filename = URLUtil.guessFileName(url, contentDisposition, mimeType)
                                val request = DownloadManager.Request(Uri.parse(url)).apply {
                                    setMimeType(mimeType)
                                    addRequestHeader("User-Agent", userAgent)
                                    setTitle(filename)
                                    setDescription("正在下载 $filename")
                                    setNotificationVisibility(
                                        DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED
                                    )
                                    setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, filename)
                                }
                                val dm = ctx.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
                                dm.enqueue(request)
                                Toast.makeText(ctx, "开始下载: $filename", Toast.LENGTH_SHORT).show()
                            }.onFailure { err ->
                                Toast.makeText(ctx, "下载失败: ${err.message}", Toast.LENGTH_SHORT).show()
                            }
                        }
                    )

                    webViewRef = this
                    loadUrl(RANDOM_QUIZ_URL)
                }
            }
        )
    }
}

