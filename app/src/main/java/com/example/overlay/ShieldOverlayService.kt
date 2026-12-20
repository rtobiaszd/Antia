package com.example.overlay

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.data.CommunityAiRepository
import com.example.data.ShieldPreferencesRepository
import com.example.model.BlockRuleType
import com.example.model.SocialNetwork
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.math.abs

class ShieldOverlayService : Service() {

    private var windowManager: WindowManager? = null
    private var bubbleView: FrameLayout? = null
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var bubbleIconBg: GradientDrawable? = null
    private var bubbleStatusDot: GradientDrawable? = null

    private var menuView: LinearLayout? = null
    private var menuParams: WindowManager.LayoutParams? = null
    private var isMenuOpen = false

    private var currentNetwork: SocialNetwork? = null
    private lateinit var prefsRepository: ShieldPreferencesRepository
    private lateinit var communityRepository: CommunityAiRepository
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var touchSlop = 12
    private var bubbleSizePx = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        prefsRepository = ShieldPreferencesRepository(this)
        communityRepository = CommunityAiRepository(this)
        touchSlop = ViewConfiguration.get(this).scaledTouchSlop
        bubbleSizePx = dp(56)
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopOverlayAndSelf()
                return START_NOT_STICKY
            }

            ACTION_TOGGLE_SHIELD -> {
                toggleShieldState()
                return START_STICKY
            }

            else -> {
                val networkId = intent?.getStringExtra(EXTRA_NETWORK_ID)
                if (!networkId.isNullOrBlank()) {
                    currentNetwork = SocialNetwork.fromDeepLinkId(networkId)
                    _activeNetworkId.value = currentNetwork?.id
                }
                startForegroundSafe()
                if (!canDrawOverlaysSafe()) {
                    stopOverlayAndSelf()
                    return START_NOT_STICKY
                }
                if (bubbleView == null) {
                    attachBubble()
                } else {
                    refreshBubbleVisuals()
                    updateNotification()
                }
                _isRunning.value = true
                return START_STICKY
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        closeQuickMenu()
        clampBubbleToScreen(snapToEdge = true)
    }

    override fun onDestroy() {
        detachMenu()
        detachBubble()
        serviceScope.cancel()
        _isRunning.value = false
        _activeNetworkId.value = null
        super.onDestroy()
    }

    private fun canDrawOverlaysSafe(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            runCatching { Settings.canDrawOverlays(this) }.getOrDefault(false)
        } else {
            true
        }
    }

    private fun overlayWindowType(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
    }

    private fun startForegroundSafe() {
        val notification = buildNotification()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (_: Exception) {
            runCatching { startForeground(NOTIFICATION_ID, notification) }
        }
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java) ?: return
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.overlay_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = getString(R.string.overlay_channel_desc)
                setShowBadge(false)
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openAppPending = PendingIntent.getActivity(
            this,
            0,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val stopIntent = Intent(this, ShieldOverlayService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPending = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val network = currentNetwork
        val bodyText = if (network != null) {
            getString(R.string.overlay_notification_text_network, network.displayName)
        } else {
            getString(R.string.overlay_notification_text)
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_shield_bubble)
            .setContentTitle(getString(R.string.overlay_notification_title))
            .setContentText(bodyText)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openAppPending)
            .addAction(0, getString(R.string.overlay_action_close), stopPending)
            .build()
    }

    private fun updateNotification() {
        runCatching {
            val nm = getSystemService(NotificationManager::class.java)
            nm?.notify(NOTIFICATION_ID, buildNotification())
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachBubble() {
        val wm = windowManager ?: return
        val dm = resources.displayMetrics
        val margin = dp(10)

        val isActive = prefsRepository.loadSettings().isShieldActive

        val root = FrameLayout(this).apply {
            clipToPadding = false
            clipChildren = false
        }

        val bg = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(if (isActive) COLOR_EMERALD else COLOR_PAUSED)
            setStroke(dp(2), if (isActive) COLOR_EMERALD_BORDER else COLOR_PAUSED_BORDER)
        }
        bubbleIconBg = bg

        val badge = FrameLayout(this).apply {
            background = bg
            elevation = dp(8).toFloat()
        }

        val icon = ImageView(this).apply {
            setImageResource(R.drawable.ic_shield_bubble)
            contentDescription = getString(R.string.app_name)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        val iconSize = dp(28)
        badge.addView(
            icon,
            FrameLayout.LayoutParams(iconSize, iconSize, Gravity.CENTER),
        )

        val dotBg = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(if (isActive) COLOR_DOT_ACTIVE else COLOR_DOT_PAUSED)
            setStroke(dp(2), COLOR_DARK_SURFACE)
        }
        bubbleStatusDot = dotBg

        val statusDot = View(this).apply {
            background = dotBg
        }

        val badgeSize = dp(52)
        root.addView(
            badge,
            FrameLayout.LayoutParams(badgeSize, badgeSize, Gravity.CENTER),
        )
        root.addView(
            statusDot,
            FrameLayout.LayoutParams(dp(14), dp(14), Gravity.TOP or Gravity.END).apply {
                topMargin = dp(2)
                marginEnd = dp(2)
            },
        )

        val params = WindowManager.LayoutParams(
            bubbleSizePx,
            bubbleSizePx,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dm.widthPixels - bubbleSizePx - margin
            y = (dm.heightPixels * 0.42f).toInt()
        }

        var initialX = 0
        var initialY = 0
        var touchStartX = 0f
        var touchStartY = 0f
        var moved = false

        root.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    touchStartX = event.rawX
                    touchStartY = event.rawY
                    moved = false
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchStartX).toInt()
                    val dy = (event.rawY - touchStartY).toInt()
                    if (!moved && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
                        moved = true
                        if (isMenuOpen) closeQuickMenu()
                    }
                    if (moved) {
                        val metrics = resources.displayMetrics
                        val maxX = (metrics.widthPixels - bubbleSizePx).coerceAtLeast(0)
                        val minY = dp(28)
                        val maxY = (metrics.heightPixels - bubbleSizePx - dp(36)).coerceAtLeast(minY)
                        params.x = (initialX + dx).coerceIn(0, maxX)
                        params.y = (initialY + dy).coerceIn(minY, maxY)
                        runCatching { wm.updateViewLayout(root, params) }
                    }
                    true
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (!moved) {
                        toggleQuickMenu()
                    } else {
                        snapBubbleToNearestEdge()
                    }
                    true
                }

                else -> false
            }
        }

        runCatching {
            wm.addView(root, params)
            bubbleView = root
            bubbleParams = params
        }
    }

    private fun clampBubbleToScreen(snapToEdge: Boolean) {
        val wm = windowManager ?: return
        val view = bubbleView ?: return
        val params = bubbleParams ?: return
        val metrics = resources.displayMetrics
        val maxX = (metrics.widthPixels - bubbleSizePx).coerceAtLeast(0)
        val minY = dp(28)
        val maxY = (metrics.heightPixels - bubbleSizePx - dp(36)).coerceAtLeast(minY)
        params.x = params.x.coerceIn(0, maxX)
        params.y = params.y.coerceIn(minY, maxY)
        runCatching { wm.updateViewLayout(view, params) }
        if (snapToEdge) snapBubbleToNearestEdge()
    }

    private fun snapBubbleToNearestEdge() {
        val wm = windowManager ?: return
        val view = bubbleView ?: return
        val params = bubbleParams ?: return
        val metrics = resources.displayMetrics
        val margin = dp(10)
        val startX = params.x
        val midScreen = metrics.widthPixels / 2
        val targetX = if (startX + bubbleSizePx / 2 < midScreen) {
            margin
        } else {
            (metrics.widthPixels - bubbleSizePx - margin).coerceAtLeast(margin)
        }

        ValueAnimator.ofInt(startX, targetX).apply {
            duration = 200L
            interpolator = DecelerateInterpolator()
            addUpdateListener { anim ->
                params.x = anim.animatedValue as Int
                if (view.isAttachedToWindow) {
                    runCatching { wm.updateViewLayout(view, params) }
                }
            }
            start()
        }
    }

    private fun refreshBubbleVisuals() {
        val isActive = prefsRepository.loadSettings().isShieldActive
        bubbleIconBg?.apply {
            setColor(if (isActive) COLOR_EMERALD else COLOR_PAUSED)
            setStroke(dp(2), if (isActive) COLOR_EMERALD_BORDER else COLOR_PAUSED_BORDER)
        }
        bubbleStatusDot?.setColor(if (isActive) COLOR_DOT_ACTIVE else COLOR_DOT_PAUSED)
        bubbleView?.invalidate()
    }

    private fun toggleQuickMenu() {
        if (isMenuOpen) closeQuickMenu() else openQuickMenu()
    }

    private fun openQuickMenu() {
        if (isMenuOpen) return
        val wm = windowManager ?: return
        val bParams = bubbleParams ?: return
        val metrics = resources.displayMetrics
        val isActive = prefsRepository.loadSettings().isShieldActive
        val network = currentNetwork

        val panelWidth = dp(248).coerceAtMost((metrics.widthPixels * 0.78f).toInt())

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(14), dp(14), dp(14))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(18).toFloat()
                setColor(COLOR_DARK_SURFACE)
                setStroke(dp(1), if (isActive) COLOR_EMERALD_BORDER else COLOR_PAUSED_BORDER)
            }
            elevation = dp(12).toFloat()
        }

        // Header
        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        titleCol.addView(
            TextView(this).apply {
                text = network?.displayName ?: getString(R.string.app_name)
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                typeface = Typeface.DEFAULT_BOLD
            },
        )
        titleCol.addView(
            TextView(this).apply {
                text = if (isActive) "Escudo ativo" else "Escudo pausado"
                setTextColor(if (isActive) COLOR_DOT_ACTIVE else COLOR_TEXT_MUTED)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            },
        )
        headerRow.addView(titleCol)
        panel.addView(headerRow)

        panel.addView(spacer(dp(10)))

        // 1. Unified block/report action
        panel.addView(
            buildMenuButton(
                label = "Não quero ver mais / Bloquear IA",
                bgColor = COLOR_REPORT_BG,
                textColor = Color.WHITE,
                strokeColor = COLOR_EMERALD_BORDER,
                onClick = {
                    val netName = network?.displayName ?: "App Nativo"
                    prefsRepository.recordBlocked(1, BlockRuleType.ONNX_VISUAL)
                    serviceScope.launch {
                        communityRepository.recordLocalBlockAndSync(
                            author = "",
                            topics = listOf("reporte_rapido_${netName.lowercase().replace(" ", "_")}"),
                            imageUrl = "",
                            networkName = netName,
                        )
                    }
                    Toast.makeText(
                        this,
                        getString(R.string.overlay_report_success),
                        Toast.LENGTH_SHORT,
                    ).show()
                    closeQuickMenu()
                },
            ),
        )
        panel.addView(spacer(dp(8)))

        // 2. Toggle shield active / paused
        panel.addView(
            buildMenuButton(
                label = if (isActive) "Pausar escudo" else "Reativar escudo",
                bgColor = COLOR_BUTTON_SURFACE,
                textColor = if (isActive) Color.WHITE else COLOR_DOT_ACTIVE,
                strokeColor = COLOR_STROKE_SUBTLE,
                onClick = {
                    toggleShieldState()
                    closeQuickMenu()
                },
            ),
        )
        panel.addView(spacer(dp(8)))

        // 3. Open in Protected PWA mode (automatic DOM/ONNX filtering)
        if (network != null && !network.isOfflineLab) {
            panel.addView(
                buildMenuButton(
                    label = "Abrir no PWA (Filtro Total)",
                    bgColor = COLOR_EMERALD_CONTAINER,
                    textColor = COLOR_DOT_ACTIVE,
                    strokeColor = COLOR_EMERALD_BORDER,
                    onClick = {
                        val deepLink = Intent(Intent.ACTION_VIEW, Uri.parse(network.deepLinkUri)).apply {
                            setPackage(packageName)
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                        }
                        runCatching { startActivity(deepLink) }
                        closeQuickMenu()
                    },
                ),
            )
            panel.addView(spacer(dp(8)))
        }

        // 4. Bottom row: Return to app + Close bubble
        val footerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        val homeBtn = buildMenuButton(
            label = "Abrir App",
            bgColor = COLOR_BUTTON_SURFACE,
            textColor = Color.WHITE,
            strokeColor = COLOR_STROKE_SUBTLE,
            onClick = {
                val mainIntent = Intent(this, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                }
                runCatching { startActivity(mainIntent) }
                closeQuickMenu()
            },
        ).apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(42), 1f).apply {
                marginEnd = dp(6)
            }
        }
        val closeBtn = buildMenuButton(
            label = "Fechar bolha",
            bgColor = COLOR_CLOSE_BG,
            textColor = COLOR_CLOSE_TEXT,
            strokeColor = COLOR_CLOSE_BORDER,
            onClick = { stopOverlayAndSelf() },
        ).apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(42), 1f)
        }
        footerRow.addView(homeBtn)
        footerRow.addView(closeBtn)
        panel.addView(footerRow)

        val isBubbleOnRight = bParams.x + bubbleSizePx / 2 > metrics.widthPixels / 2
        val targetX = if (isBubbleOnRight) {
            (bParams.x - panelWidth - dp(8)).coerceAtLeast(dp(12))
        } else {
            (bParams.x + bubbleSizePx + dp(8)).coerceAtMost(metrics.widthPixels - panelWidth - dp(12))
        }
        val estimatedMenuHeight = dp(248)
        val targetY = bParams.y.coerceIn(
            dp(40),
            (metrics.heightPixels - estimatedMenuHeight - dp(40)).coerceAtLeast(dp(40)),
        )

        val mParams = WindowManager.LayoutParams(
            panelWidth,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = targetX
            y = targetY
        }

        runCatching {
            wm.addView(panel, mParams)
            menuView = panel
            menuParams = mParams
            isMenuOpen = true
        }
    }

    private fun buildMenuButton(
        label: String,
        bgColor: Int,
        textColor: Int,
        strokeColor: Int,
        onClick: () -> Unit,
    ): TextView {
        return TextView(this).apply {
            text = label
            setTextColor(textColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            minHeight = dp(42)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(12).toFloat()
                setColor(bgColor)
                setStroke(dp(1), strokeColor)
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
            setOnClickListener { onClick() }
        }
    }

    private fun spacer(heightPx: Int): View {
        return View(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                heightPx,
            )
        }
    }

    private fun toggleShieldState() {
        val current = prefsRepository.loadSettings().isShieldActive
        prefsRepository.setShieldActive(!current)
        refreshBubbleVisuals()
        updateNotification()
        Toast.makeText(
            this,
            if (!current) "Escudo Anti-IA reativado" else "Escudo Anti-IA pausado",
            Toast.LENGTH_SHORT,
        ).show()
    }

    private fun closeQuickMenu() {
        detachMenu()
        isMenuOpen = false
    }

    private fun detachMenu() {
        val view = menuView ?: return
        runCatching { windowManager?.removeView(view) }
        menuView = null
        menuParams = null
    }

    private fun detachBubble() {
        val view = bubbleView ?: return
        runCatching { windowManager?.removeView(view) }
        bubbleView = null
        bubbleParams = null
        bubbleIconBg = null
        bubbleStatusDot = null
    }

    private fun stopOverlayAndSelf() {
        closeQuickMenu()
        detachBubble()
        _isRunning.value = false
        _activeNetworkId.value = null
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
        }
        stopSelf()
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics,
        ).toInt()

    companion object {
        const val ACTION_START_OR_UPDATE = "com.example.overlay.ACTION_START"
        const val ACTION_STOP = "com.example.overlay.ACTION_STOP"
        const val ACTION_TOGGLE_SHIELD = "com.example.overlay.ACTION_TOGGLE"
        const val EXTRA_NETWORK_ID = "extra_network_id"

        private const val CHANNEL_ID = "ai_shield_overlay_channel"
        private const val NOTIFICATION_ID = 4201

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        private val _activeNetworkId = MutableStateFlow<String?>(null)
        val activeNetworkId: StateFlow<String?> = _activeNetworkId.asStateFlow()

        private val COLOR_EMERALD = Color.parseColor("#0F766E")
        private val COLOR_EMERALD_BORDER = Color.parseColor("#34D399")
        private val COLOR_EMERALD_CONTAINER = Color.parseColor("#0A2F27")
        private val COLOR_DOT_ACTIVE = Color.parseColor("#34D399")
        private val COLOR_DOT_PAUSED = Color.parseColor("#94A3B8")
        private val COLOR_PAUSED = Color.parseColor("#1E293B")
        private val COLOR_PAUSED_BORDER = Color.parseColor("#475569")
        private val COLOR_DARK_SURFACE = Color.parseColor("#0F172A")
        private val COLOR_BUTTON_SURFACE = Color.parseColor("#1E293B")
        private val COLOR_STROKE_SUBTLE = Color.parseColor("#334155")
        private val COLOR_TEXT_MUTED = Color.parseColor("#94A3B8")
        private val COLOR_REPORT_BG = Color.parseColor("#047857")
        private val COLOR_CLOSE_BG = Color.parseColor("#2E1418")
        private val COLOR_CLOSE_TEXT = Color.parseColor("#FCA5A5")
        private val COLOR_CLOSE_BORDER = Color.parseColor("#7F1D1D")
    }
}
