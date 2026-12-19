package com.example.ui.screens

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.GppMaybe
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.ThumbDown
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import com.example.R
import com.example.engine.AdBlockHosts
import com.example.engine.AntiAiEngine
import com.example.engine.AntiAiSimulatorHtml
import com.example.model.RemoteRules
import com.example.model.ShieldSettings
import com.example.model.ShieldStats
import com.example.model.SocialNetwork
import com.example.services.AiClassificationResult
import com.example.services.FeedbackStats
import com.example.ui.theme.ShieldEmerald
import com.example.ui.theme.ShieldEmeraldBright
import com.example.ui.theme.ShieldEmeraldContainer
import com.example.ui.theme.ShieldPausedContainer
import com.example.ui.theme.ShieldPausedSlate
import java.io.ByteArrayInputStream
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import kotlin.math.roundToInt

private class EscudoJsBridge(
    private val onBlockedMessage: (count: Int, rule: String?, reason: String?) -> Unit,
    private val onCheckImageRequested: (postId: String, imageUrl: String) -> Unit,
    private val onCheckImageDataRequested: (postId: String, dataUrl: String) -> Unit,
    private val onUserMarkFeedback: (isAi: Boolean, author: String?, imageUrl: String?, dataUrl: String?) -> Unit,
    private val onUserDislikeTopic: (topics: List<String>, author: String?) -> Unit,
    private val onAutoSkipShort: () -> Unit,
    private val onUserMarkModeChanged: (active: Boolean) -> Unit,
    private val onUserMarkNotFound: () -> Unit,
    private val onScanStatus: (scanned: Int, blocked: Int) -> Unit,
    private val onThemeColorDetected: (color: Color, isLight: Boolean) -> Unit,
) {
    private val mainHandler = Handler(Looper.getMainLooper())

    @JavascriptInterface
    fun postMessage(rawJson: String) {
        try {
            val json = JSONObject(rawJson)
            when (json.optString("type")) {
                "BLOCKED", "POST_BLOCKED" -> {
                    val count = json.optInt("count", 1).coerceIn(1, 25)
                    val rule = json.optString("rule").takeIf { it.isNotBlank() }
                    val reason = json.optString("reason").takeIf { it.isNotBlank() }
                    mainHandler.post {
                        onBlockedMessage(count, rule, reason)
                    }
                }

                "CHECK_IMAGE" -> {
                    val postId = json.optString("postId").takeIf { it.isNotBlank() } ?: return
                    val imageUrl = json.optString("imageUrl").takeIf { it.isNotBlank() } ?: return
                    mainHandler.post {
                        onCheckImageRequested(postId, imageUrl)
                    }
                }

                "CHECK_IMAGE_DATA" -> {
                    val postId = json.optString("postId").takeIf { it.isNotBlank() } ?: return
                    val dataUrl = json.optString("dataUrl").takeIf { it.isNotBlank() } ?: return
                    mainHandler.post {
                        onCheckImageDataRequested(postId, dataUrl)
                    }
                }

                "USER_MARK_AI", "USER_MARK_REAL" -> {
                    val isAi = json.optString("type") == "USER_MARK_AI"
                    val author = json.optString("author").takeIf { it.isNotBlank() }
                    val imageUrl = json.optString("imageUrl").takeIf { it.isNotBlank() }
                    val dataUrl = json.optString("dataUrl").takeIf { it.isNotBlank() }
                    mainHandler.post {
                        onUserMarkFeedback(isAi, author, imageUrl, dataUrl)
                    }
                }

                "USER_DISLIKE_TOPIC" -> {
                    val author = json.optString("author").takeIf { it.isNotBlank() }
                    val topicsArr = json.optJSONArray("topics")
                    val topics = buildList {
                        if (topicsArr != null) {
                            for (i in 0 until topicsArr.length()) {
                                val t = topicsArr.optString(i).trim()
                                if (t.isNotBlank()) add(t)
                            }
                        }
                    }
                    mainHandler.post {
                        onUserDislikeTopic(topics, author)
                    }
                }

                "AUTO_SKIP_SHORT" -> {
                    mainHandler.post {
                        onAutoSkipShort()
                    }
                }

                "USER_MARK_MODE" -> {
                    val active = json.optBoolean("active", false)
                    mainHandler.post {
                        onUserMarkModeChanged(active)
                    }
                }

                "USER_MARK_NOT_FOUND" -> {
                    mainHandler.post {
                        onUserMarkNotFound()
                    }
                }

                "SCAN_STATUS" -> {
                    val scanned = json.optInt("scanned", 0).coerceAtLeast(0)
                    val blocked = json.optInt("blocked", 0).coerceAtLeast(0)
                    mainHandler.post {
                        onScanStatus(scanned, blocked)
                    }
                }

                "THEME_COLOR" -> {
                    val hex = json.optString("color")
                    val isLight = json.optBoolean("isLight", false)
                    val parsed = parseSafeColor(hex) ?: return
                    mainHandler.post {
                        onThemeColorDetected(parsed, isLight)
                    }
                }
            }
        } catch (_: Exception) {
            // Ignora payloads malformados
        }
    }

    private fun parseSafeColor(hex: String?): Color? {
        if (hex.isNullOrBlank()) return null
        return try {
            Color(android.graphics.Color.parseColor(hex))
        } catch (_: Exception) {
            null
        }
    }
}

private class ShortSwipeCoordinator(
    private val networkUrl: String,
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var lastSwipeAtMs = 0L
    private var lastRecoveryRefreshAtMs = 0L

    fun swipeNext(webView: WebView?) {
        val target = webView ?: return
        val now = SystemClock.uptimeMillis()
        if (now - lastSwipeAtMs < 1500L) return
        lastSwipeAtMs = now

        mainHandler.post {
            if (!target.isAttachedToWindow) return@post
            val w = target.width.toFloat()
            val h = target.height.toFloat()
            if (w < 100f || h < 200f) return@post

            val x = w * 0.45f
            val startY = h * 0.72f
            val endY = h * 0.24f
            val downTime = SystemClock.uptimeMillis()
            val steps = 10
            val stepDelayMs = 18L

            val down = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, x, startY, 0).apply {
                source = InputDevice.SOURCE_TOUCHSCREEN
            }
            target.dispatchTouchEvent(down)
            down.recycle()

            for (step in 1..steps) {
                val t = step.toFloat() / steps
                val curY = startY + (endY - startY) * t
                mainHandler.postDelayed({
                    if (!target.isAttachedToWindow) return@postDelayed
                    val evTime = SystemClock.uptimeMillis()
                    val move = MotionEvent.obtain(downTime, evTime, MotionEvent.ACTION_MOVE, x, curY, 0).apply {
                        source = InputDevice.SOURCE_TOUCHSCREEN
                    }
                    target.dispatchTouchEvent(move)
                    move.recycle()
                }, step * stepDelayMs)
            }

            val upDelay = (steps + 1) * stepDelayMs
            mainHandler.postDelayed({
                if (!target.isAttachedToWindow) return@postDelayed
                val evTime = SystemClock.uptimeMillis()
                val up = MotionEvent.obtain(downTime, evTime, MotionEvent.ACTION_UP, x, endY, 0).apply {
                    source = InputDevice.SOURCE_TOUCHSCREEN
                }
                target.dispatchTouchEvent(up)
                up.recycle()
            }, upDelay)

            mainHandler.postDelayed({
                if (!target.isAttachedToWindow) return@postDelayed
                target.evaluateJavascript(
                    "try{window.__ESCUDO_ANTI_IA__&&window.__ESCUDO_ANTI_IA__.resumeActiveVideoIfNeeded();}catch(e){}",
                    null,
                )
            }, upDelay + 340L)

            mainHandler.postDelayed({
                if (!target.isAttachedToWindow) return@postDelayed
                target.evaluateJavascript(
                    "(function(){try{return window.__ESCUDO_ANTI_IA__&&window.__ESCUDO_ANTI_IA__.recoverStuckShort?window.__ESCUDO_ANTI_IA__.recoverStuckShort():'OK';}catch(e){return 'OK';}})();",
                ) { result ->
                    if (result != null && result.contains("NEEDS_REFRESH")) {
                        val currNow = SystemClock.uptimeMillis()
                        if (currNow - lastRecoveryRefreshAtMs >= 4500L) {
                            lastRecoveryRefreshAtMs = currNow
                            val curUrl = target.url.orEmpty()
                            if (curUrl.contains("youtube.com/shorts", ignoreCase = true)) {
                                target.loadUrl("https://m.youtube.com/shorts")
                            } else if (curUrl.contains("instagram.com/reel", ignoreCase = true)) {
                                target.loadUrl("https://www.instagram.com/reels/")
                            } else if (networkUrl.startsWith("http")) {
                                target.reload()
                            }
                        }
                    }
                }
            }, upDelay + 820L)
        }
    }

    fun dispose() {
        mainHandler.removeCallbacksAndMessages(null)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun SocialBrowserScreen(
    network: SocialNetwork,
    settings: ShieldSettings,
    rules: RemoteRules,
    stats: ShieldStats,
    feedbackStats: FeedbackStats,
    learningFeedback: String?,
    sessionBlockedCount: Int,
    onBlockedEvent: (count: Int, rule: String?, reason: String?) -> Unit,
    onClassifyImage: suspend (String) -> AiClassificationResult?,
    onClassifyVideoFrame: suspend (String) -> AiClassificationResult?,
    onTeachUserFeedback: (isAi: Boolean, author: String?, imageUrl: String?, dataUrl: String?) -> Unit,
    onDislikeTopic: (topics: List<String>, author: String?) -> Unit,
    onClearLearningFeedback: () -> Unit,
    onToggleShield: () -> Unit,
    onToggleHideCompletely: () -> Unit,
    onResetSessionCount: () -> Unit,
    onBackHome: () -> Unit,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val coroutineScope = rememberCoroutineScope()
    val latestSettings by rememberUpdatedState(settings)
    val latestRules by rememberUpdatedState(rules)
    val latestOnBlocked by rememberUpdatedState(onBlockedEvent)
    val latestOnClassify by rememberUpdatedState(onClassifyImage)
    val latestOnClassifyFrame by rememberUpdatedState(onClassifyVideoFrame)
    val latestOnTeachFeedback by rememberUpdatedState(onTeachUserFeedback)
    val latestOnDislikeTopic by rememberUpdatedState(onDislikeTopic)
    val networkAdBlockEnabled = remember {
        AtomicBoolean(settings.isShieldActive && settings.blockAdsEnabled)
    }
    LaunchedEffect(settings.isShieldActive, settings.blockAdsEnabled) {
        networkAdBlockEnabled.set(settings.isShieldActive && settings.blockAdsEnabled)
    }

    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    val swipeCoordinator = remember(network) { ShortSwipeCoordinator(network.url) }
    var loadProgress by remember { mutableIntStateOf(0) }
    var isLoading by remember { mutableStateOf(true) }
    var canGoBack by remember { mutableStateOf(false) }
    var showQuickMenu by remember { mutableStateOf(false) }
    var isMarkModeActive by remember { mutableStateOf(false) }
    var localToastMessage by remember { mutableStateOf<String?>(null) }
    var scannedPostsCount by remember { mutableIntStateOf(0) }
    var onnxChecksCount by remember { mutableIntStateOf(0) }

    LaunchedEffect(learningFeedback) {
        if (!learningFeedback.isNullOrBlank()) {
            delay(3200)
            onClearLearningFeedback()
        }
    }
    LaunchedEffect(localToastMessage) {
        if (!localToastMessage.isNullOrBlank()) {
            delay(2800)
            localToastMessage = null
        }
    }

    // Sincroniza cor da StatusBar dinamicamente com o tema da rede social aberta
    var statusBarBg by remember(network) {
        mutableStateOf(Color(network.defaultStatusBarColor))
    }
    var useLightStatusIcons by remember(network) {
        mutableStateOf(network.defaultLightStatusIcons)
    }
    val animatedStatusBarBg by animateColorAsState(
        targetValue = statusBarBg,
        animationSpec = tween(durationMillis = 280),
        label = "dynamic_statusbar_bg",
    )

    DisposableEffect(view, useLightStatusIcons) {
        val window = (view.context as? Activity)?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        controller?.isAppearanceLightStatusBars = useLightStatusIcons
        controller?.isAppearanceLightNavigationBars = useLightStatusIcons
        onDispose {
            // Restaura ícones claros ao retornar para o tema escuro do Dashboard
            controller?.isAppearanceLightStatusBars = false
            controller?.isAppearanceLightNavigationBars = false
        }
    }

    val webView = remember(context, network) {
        WebView(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            setBackgroundColor(network.defaultStatusBarColor.toInt())
            overScrollMode = android.view.View.OVER_SCROLL_NEVER
            isVerticalScrollBarEnabled = false
            isHorizontalScrollBarEnabled = false

            val cookieManager = CookieManager.getInstance()
            cookieManager.setAcceptCookie(true)
            cookieManager.setAcceptThirdPartyCookies(this, true)

            this.settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                databaseEnabled = true
                mediaPlaybackRequiresUserGesture = false
                loadWithOverviewMode = true
                useWideViewPort = true
                builtInZoomControls = true
                displayZoomControls = false
                mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                cacheMode = WebSettings.LOAD_DEFAULT
                userAgentString = AntiAiEngine.CHROME_MOBILE_USER_AGENT
            }

            addJavascriptInterface(
                EscudoJsBridge(
                    onBlockedMessage = { count, rule, reason ->
                        latestOnBlocked(count, rule, reason)
                    },
                    onCheckImageRequested = { postId, imageUrl ->
                        onnxChecksCount++
                        coroutineScope.launch {
                            val result = latestOnClassify(imageUrl)
                            if (result != null && result.isAi) {
                                webViewRef?.evaluateJavascript(
                                    AntiAiEngine.buildBlockPostByIdScript(postId, result.confidence),
                                    null,
                                )
                            }
                        }
                    },
                    onCheckImageDataRequested = { postId, dataUrl ->
                        onnxChecksCount++
                        coroutineScope.launch {
                            val result = latestOnClassifyFrame(dataUrl)
                            if (result != null && result.isAi) {
                                webViewRef?.evaluateJavascript(
                                    AntiAiEngine.buildBlockPostByIdScript(postId, result.confidence),
                                    null,
                                )
                            }
                        }
                    },
                    onUserMarkFeedback = { isAi, author, imageUrl, dataUrl ->
                        latestOnTeachFeedback(isAi, author, imageUrl, dataUrl)
                    },
                    onUserDislikeTopic = { topics, author ->
                        latestOnDislikeTopic(topics, author)
                    },
                    onAutoSkipShort = {
                        if (latestSettings.isShieldActive) {
                            swipeCoordinator.swipeNext(webViewRef)
                        }
                    },
                    onUserMarkModeChanged = { active ->
                        isMarkModeActive = active
                    },
                    onUserMarkNotFound = {
                        localToastMessage = "Toque diretamente sobre um vídeo ou post."
                    },
                    onScanStatus = { scanned, _ ->
                        scannedPostsCount = scanned
                    },
                    onThemeColorDetected = { detectedColor, isLight ->
                        statusBarBg = detectedColor
                        useLightStatusIcons = isLight
                    },
                ),
                AntiAiEngine.BRIDGE_NAME,
            )

            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    loadProgress = newProgress
                    isLoading = newProgress in 1..99
                }
            }

            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(
                    view: WebView?,
                    request: WebResourceRequest?,
                ): WebResourceResponse? {
                    if (networkAdBlockEnabled.get() && AdBlockHosts.isAdRequest(request?.url?.toString())) {
                        return WebResourceResponse(
                            "text/plain",
                            "UTF-8",
                            204,
                            "No Content",
                            emptyMap(),
                            ByteArrayInputStream(ByteArray(0)),
                        )
                    }
                    return super.shouldInterceptRequest(view, request)
                }

                override fun shouldOverrideUrlLoading(
                    view: WebView?,
                    request: WebResourceRequest?,
                ): Boolean {
                    val scheme = request?.url?.scheme?.lowercase()
                    return scheme != "http" && scheme != "https" && scheme != "about" && scheme != "data"
                }

                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                    super.onPageStarted(view, url, favicon)
                    isLoading = true
                    canGoBack = view?.canGoBack() == true
                    view?.evaluateJavascript(
                        AntiAiEngine.buildInjectionScript(latestSettings, latestRules),
                        null,
                    )
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    isLoading = false
                    canGoBack = view?.canGoBack() == true
                    view?.evaluateJavascript(
                        AntiAiEngine.buildInjectionScript(latestSettings, latestRules),
                        null,
                    )
                    CookieManager.getInstance().flush()
                }
            }

            if (network.isOfflineLab) {
                loadDataWithBaseURL(
                    "https://lab.local/",
                    AntiAiSimulatorHtml.buildHtml(),
                    "text/html",
                    "UTF-8",
                    null,
                )
            } else {
                loadUrl(network.url)
            }
        }
    }

    LaunchedEffect(
        settings.isShieldActive,
        settings.hideCompletely,
        settings.blockKnownSpamProfiles,
        settings.blockAdsEnabled,
        settings.localAiEnabled,
        settings.blacklistedProfiles,
        settings.dislikedTopics,
        rules,
        webViewRef,
    ) {
        webViewRef?.evaluateJavascript(
            AntiAiEngine.buildUpdateConfigScript(settings, rules),
            null,
        )
    }

    DisposableEffect(webView) {
        webViewRef = webView
        onDispose {
            swipeCoordinator.dispose()
            CookieManager.getInstance().flush()
            webView.stopLoading()
            webView.removeJavascriptInterface(AntiAiEngine.BRIDGE_NAME)
            webView.destroy()
            webViewRef = null
        }
    }

    BackHandler {
        if (showQuickMenu) {
            showQuickMenu = false
        } else {
            val current = webViewRef
            if (current != null && current.canGoBack()) {
                current.goBack()
            } else {
                onBackHome()
            }
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(animatedStatusBarBg),
    ) {
        val bottomOverlayPadding = (maxHeight * 0.40f).coerceIn(120.dp, 360.dp)
        // Full-screen WebView sem barra de URL ou cabeçalho fixo
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(animatedStatusBarBg)
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            AndroidView(
                factory = { webView },
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("protected_webview"),
            )
        }

        // Barra ultrafina de carregamento apenas durante navegação
        AnimatedVisibility(
            visible = isLoading,
            enter = fadeIn(tween(120)),
            exit = fadeOut(tween(240)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding(),
        ) {
            LinearProgressIndicator(
                progress = { (loadProgress / 100f).coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp),
                color = ShieldEmeraldBright,
                trackColor = Color.Transparent,
            )
        }

        // Controles fixos no canto inferior esquerdo (~40% acima da base, acima do nome do autor/legenda)
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .navigationBarsPadding()
                .padding(start = 10.dp, bottom = bottomOverlayPadding),
            horizontalAlignment = Alignment.Start,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            DraggableShieldBubble(
                isActive = settings.isShieldActive,
                sessionBlockedCount = sessionBlockedCount,
                onClick = { showQuickMenu = true },
            )

            Surface(
                modifier = Modifier
                    .height(48.dp)
                    .semantics {
                        contentDescription = "Não quero mais ver esse tipo de vídeo"
                    }
                    .clip(CircleShape)
                    .clickable(role = Role.Button) {
                        webViewRef?.evaluateJavascript(AntiAiEngine.buildDislikeVisibleVideoScript()) { result ->
                            if (result != null && result.contains("SWIPE_NEXT")) {
                                swipeCoordinator.swipeNext(webViewRef)
                            } else if (result == "false" || result == "null" || result == null) {
                                localToastMessage = "Nenhum vídeo visível para pular."
                            }
                        }
                    }
                    .testTag("dislike_video_button"),
                shape = CircleShape,
                color = Color(0xE8241117),
                border = BorderStroke(1.25.dp, Color(0xFFFB7185).copy(alpha = 0.78f)),
                shadowElevation = 8.dp,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ThumbDown,
                        contentDescription = null,
                        tint = Color(0xFFFDA4AF),
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "Não quero",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = Color(0xFFFFE4E6),
                        maxLines = 1,
                    )
                }
            }

            Surface(
                modifier = Modifier
                    .height(48.dp)
                    .semantics {
                        contentDescription = "Bloquear agora e ensinar como IA (1 clique)"
                    }
                    .clip(CircleShape)
                    .clickable(role = Role.Button) {
                        webViewRef?.evaluateJavascript(AntiAiEngine.buildMarkVisibleVideoScript()) { result ->
                            if (result != null && result.contains("SWIPE_NEXT")) {
                                swipeCoordinator.swipeNext(webViewRef)
                            } else if (result == "false" || result == "null" || result == null) {
                                localToastMessage = "Nenhum vídeo ou post visível para marcar."
                            }
                        }
                    }
                    .testTag("mark_ai_button"),
                shape = CircleShape,
                color = Color(0xE8241A08),
                border = BorderStroke(1.25.dp, Color(0xFFF59E0B).copy(alpha = 0.85f)),
                shadowElevation = 8.dp,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Flag,
                        contentDescription = null,
                        tint = Color(0xFFFBBF24),
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "Marcar IA",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = Color(0xFFFDE68A),
                        maxLines = 1,
                    )
                }
            }
        }

        // Banner superior quando o modo "Marcar IA" estiver ativo
        AnimatedVisibility(
            visible = isMarkModeActive,
            enter = fadeIn(tween(150)),
            exit = fadeOut(tween(150)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(start = 12.dp, end = 12.dp, top = 12.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color(0xF02B1F06),
                border = BorderStroke(1.25.dp, Color(0xFFF59E0B)),
                shadowElevation = 10.dp,
            ) {
                Row(
                    modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Flag,
                        contentDescription = null,
                        tint = Color(0xFFFBBF24),
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = "Toque no vídeo ou post de IA para bloquear e ensinar",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color(0xFFFEF3C7),
                        modifier = Modifier.weight(1f),
                    )
                    androidx.compose.material3.IconButton(
                        onClick = {
                            isMarkModeActive = false
                            webViewRef?.evaluateJavascript(AntiAiEngine.buildExitMarkModeScript(), null)
                        },
                        modifier = Modifier.testTag("cancel_mark_ai_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Cancelar seleção",
                            tint = Color(0xFFFBBF24),
                        )
                    }
                }
            }
        }

        // Feedback rápido no topo
        val activeToast = localToastMessage ?: learningFeedback
        AnimatedVisibility(
            visible = !activeToast.isNullOrBlank() && !isMarkModeActive,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(220)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(start = 14.dp, end = 14.dp, top = 12.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = Color(0xF00B1C16),
                border = BorderStroke(1.dp, ShieldEmerald.copy(alpha = 0.7f)),
                shadowElevation = 8.dp,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.VerifiedUser,
                        contentDescription = null,
                        tint = ShieldEmeraldBright,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = activeToast.orEmpty(),
                        style = MaterialTheme.typography.labelMedium,
                        color = Color(0xFFECFDF5),
                    )
                }
            }
        }
    }

    if (showQuickMenu) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showQuickMenu = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            QuickShieldModalContent(
                network = network,
                settings = settings,
                stats = stats,
                feedbackStats = feedbackStats,
                sessionBlockedCount = sessionBlockedCount,
                scannedPostsCount = scannedPostsCount,
                onnxChecksCount = onnxChecksCount,
                canGoBack = canGoBack,
                onToggleShield = onToggleShield,
                onToggleHideCompletely = onToggleHideCompletely,
                onMarkCurrentVideoAsAi = {
                    showQuickMenu = false
                    webViewRef?.evaluateJavascript(AntiAiEngine.buildMarkVisibleVideoScript()) { result ->
                        if (result != null && result.contains("SWIPE_NEXT")) {
                            swipeCoordinator.swipeNext(webViewRef)
                        } else if (result == "false" || result == "null" || result == null) {
                            webViewRef?.evaluateJavascript(AntiAiEngine.buildEnterMarkModeScript(), null)
                        }
                    }
                },
                onDislikeCurrentVideo = {
                    showQuickMenu = false
                    webViewRef?.evaluateJavascript(AntiAiEngine.buildDislikeVisibleVideoScript()) { result ->
                        if (result != null && result.contains("SWIPE_NEXT")) {
                            swipeCoordinator.swipeNext(webViewRef)
                        } else if (result == "false" || result == "null" || result == null) {
                            localToastMessage = "Nenhum vídeo visível para pular."
                        }
                    }
                },
                onRescanNow = {
                    webViewRef?.evaluateJavascript(AntiAiEngine.buildRescanScript(), null)
                },
                onGoBackInPage = {
                    showQuickMenu = false
                    webViewRef?.goBack()
                },
                onReload = {
                    showQuickMenu = false
                    scannedPostsCount = 0
                    onnxChecksCount = 0
                    onResetSessionCount()
                    if (network.isOfflineLab) {
                        webViewRef?.loadDataWithBaseURL(
                            "https://lab.local/",
                            AntiAiSimulatorHtml.buildHtml(),
                            "text/html",
                            "UTF-8",
                            null,
                        )
                    } else {
                        webViewRef?.reload()
                    }
                },
                onBackToNetworks = {
                    showQuickMenu = false
                    onBackHome()
                },
            )
        }
    }
}

@Composable
private fun DraggableShieldBubble(
    isActive: Boolean,
    sessionBlockedCount: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val containerColor by animateColorAsState(
        targetValue = if (isActive) {
            Color(0xE80C1714)
        } else {
            Color(0xE81B222C)
        },
        animationSpec = tween(220),
        label = "bubble_container_color",
    )
    val borderColor by animateColorAsState(
        targetValue = if (isActive) {
            ShieldEmerald.copy(alpha = 0.78f)
        } else {
            ShieldPausedSlate.copy(alpha = 0.65f)
        },
        animationSpec = tween(220),
        label = "bubble_border_color",
    )
    val contentColor by animateColorAsState(
        targetValue = if (isActive) ShieldEmeraldBright else Color(0xFFCBD5E1),
        animationSpec = tween(220),
        label = "bubble_content_color",
    )
    val bubbleDesc = stringResource(R.string.bubble_open_menu_desc, sessionBlockedCount)

    Surface(
        modifier = modifier
            .height(48.dp)
            .semantics { contentDescription = bubbleDesc }
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .testTag("floating_shield_bubble"),
        shape = CircleShape,
        color = containerColor,
        border = BorderStroke(1.25.dp, borderColor),
        shadowElevation = 10.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Icon(
                imageVector = if (isActive) Icons.Rounded.Shield else Icons.Rounded.GppMaybe,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(19.dp),
            )
            Text(
                text = sessionBlockedCount.toString(),
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = FontWeight.Bold,
                    fontFeatureSettings = "tnum",
                ),
                color = contentColor,
                maxLines = 1,
                modifier = Modifier.testTag("browser_blocked_badge"),
            )
        }
    }
}

@Composable
private fun QuickShieldModalContent(
    network: SocialNetwork,
    settings: ShieldSettings,
    stats: ShieldStats,
    feedbackStats: FeedbackStats,
    sessionBlockedCount: Int,
    scannedPostsCount: Int,
    onnxChecksCount: Int,
    canGoBack: Boolean,
    onToggleShield: () -> Unit,
    onToggleHideCompletely: () -> Unit,
    onMarkCurrentVideoAsAi: () -> Unit,
    onDislikeCurrentVideo: () -> Unit,
    onRescanNow: () -> Unit,
    onGoBackInPage: () -> Unit,
    onReload: () -> Unit,
    onBackToNetworks: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp)
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Cabeçalho do modal rápido
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.weight(1f),
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(
                            if (settings.isShieldActive) ShieldEmeraldContainer else ShieldPausedContainer,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (settings.isShieldActive) {
                            Icons.Rounded.VerifiedUser
                        } else {
                            Icons.Rounded.GppMaybe
                        },
                        contentDescription = null,
                        tint = if (settings.isShieldActive) ShieldEmeraldBright else ShieldPausedSlate,
                        modifier = Modifier.size(24.dp),
                    )
                }
                Column {
                    Text(
                        text = network.displayName,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = stringResource(
                            if (settings.isShieldActive) R.string.status_active else R.string.status_paused,
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (settings.isShieldActive) ShieldEmeraldBright else ShieldPausedSlate,
                    )
                }
            }

            Switch(
                checked = settings.isShieldActive,
                onCheckedChange = { onToggleShield() },
                modifier = Modifier.testTag("modal_toggle_shield_switch"),
                colors = SwitchDefaults.colors(
                    checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                    checkedTrackColor = ShieldEmerald,
                    uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    uncheckedTrackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    uncheckedBorderColor = MaterialTheme.colorScheme.outline,
                ),
            )
        }

        // Estatísticas rápidas
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            QuickStatTile(
                value = sessionBlockedCount,
                label = stringResource(R.string.bubble_modal_session_label),
                color = ShieldEmeraldBright,
                modifier = Modifier.weight(1f),
            )
            QuickStatTile(
                value = stats.blockedToday,
                label = stringResource(R.string.bubble_modal_today_label),
                color = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.weight(1f),
            )
            QuickStatTile(
                value = stats.blockedTotal,
                label = stringResource(R.string.bubble_modal_total_label),
                color = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.weight(1f),
            )
        }

        // Telemetria ao vivo do motor injetado
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "$scannedPostsCount posts analisados nesta tela",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = buildString {
                            if (settings.blockAdsEnabled) append("AdBlock ativo")
                            else append("AdBlock pausado")
                            append(" · ")
                            append("${feedbackStats.totalExamples} ensinados")
                            if (settings.localAiEnabled) append(" · $onnxChecksCount ONNX")
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                androidx.compose.material3.TextButton(
                    onClick = onRescanNow,
                    modifier = Modifier.testTag("modal_rescan_button"),
                ) {
                    Text(
                        text = "Reescanear",
                        style = MaterialTheme.typography.labelMedium,
                        color = ShieldEmeraldBright,
                    )
                }
            }
        }

        // Ação direta para marcar vídeo atual e ensinar o modelo local
        OutlinedButton(
            onClick = onMarkCurrentVideoAsAi,
            shape = MaterialTheme.shapes.medium,
            border = BorderStroke(1.dp, Color(0xFFF59E0B).copy(alpha = 0.7f)),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("modal_mark_current_video_ai_button"),
        ) {
            Icon(
                imageVector = Icons.Rounded.Flag,
                contentDescription = null,
                tint = Color(0xFFFBBF24),
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "Marcar vídeo atual como IA e ensinar modelo",
                color = Color(0xFFFDE68A),
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        OutlinedButton(
            onClick = onDislikeCurrentVideo,
            shape = MaterialTheme.shapes.medium,
            border = BorderStroke(1.dp, Color(0xFFFB7185).copy(alpha = 0.7f)),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("modal_dislike_video_button"),
        ) {
            Icon(
                imageVector = Icons.Rounded.ThumbDown,
                contentDescription = null,
                tint = Color(0xFFFDA4AF),
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "Não quero mais ver esse tipo de vídeo",
                color = Color(0xFFFFE4E6),
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        // Seletor rápido de modo
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.medium)
                .clickable(role = Role.Button, onClick = onToggleHideCompletely)
                .testTag("browser_mode_chip"),
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surfaceContainer,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = if (settings.hideCompletely) {
                            Icons.Rounded.VisibilityOff
                        } else {
                            Icons.Rounded.Visibility
                        },
                        contentDescription = null,
                        tint = ShieldEmeraldBright,
                        modifier = Modifier.size(20.dp),
                    )
                    Column {
                        Text(
                            text = stringResource(R.string.bubble_modal_mode_title),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = stringResource(
                                if (settings.hideCompletely) {
                                    R.string.block_mode_hide_short
                                } else {
                                    R.string.block_mode_notice_short
                                },
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Text(
                    text = "Trocar",
                    style = MaterialTheme.typography.labelMedium,
                    color = ShieldEmeraldBright,
                )
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        // Ações de navegação
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (canGoBack) {
                OutlinedButton(
                    onClick = onGoBackInPage,
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("modal_history_back_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.bubble_modal_history_back),
                        maxLines = 1,
                    )
                }
            }
            OutlinedButton(
                onClick = onReload,
                shape = MaterialTheme.shapes.medium,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("browser_reload_button"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.bubble_modal_reload),
                    maxLines = 1,
                )
            }
        }

        Button(
            onClick = onBackToNetworks,
            shape = MaterialTheme.shapes.medium,
            colors = ButtonDefaults.buttonColors(
                containerColor = ShieldEmerald,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
                .testTag("browser_home_button"),
        ) {
            Icon(
                imageVector = Icons.Rounded.GridView,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.bubble_modal_back_networks),
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
}

@Composable
private fun QuickStatTile(
    value: Int,
    label: String,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = value.toString(),
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontFeatureSettings = "tnum",
                ),
                color = color,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
