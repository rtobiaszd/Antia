package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddToHomeScreen
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.GppMaybe
import androidx.compose.material.icons.rounded.Label
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.BuildConfig
import com.example.R
import com.example.model.SocialNetwork
import com.example.model.UpdateCheckState
import com.example.shortcuts.PinnedShortcutHelper
import com.example.shortcuts.ShortcutResult
import com.example.ui.components.LocalAiOnnxCard
import com.example.ui.components.RemoteRulesSyncCard
import com.example.ui.theme.ShieldEmerald
import com.example.ui.theme.ShieldEmeraldBright
import com.example.ui.theme.ShieldEmeraldContainer
import com.example.ui.theme.ShieldEmeraldDark
import com.example.ui.theme.ShieldPausedContainer
import com.example.ui.theme.ShieldPausedOutline
import com.example.ui.theme.ShieldPausedSlate
import com.example.viewmodel.ShieldUiState
import kotlinx.coroutines.launch

@Composable
fun DashboardScreen(
    state: ShieldUiState,
    onToggleShield: () -> Unit,
    onToggleHideCompletely: (Boolean) -> Unit,
    onToggleBlockSpamProfiles: (Boolean) -> Unit,
    onToggleBlockAds: (Boolean) -> Unit,
    onToggleLocalAi: (Boolean) -> Unit,
    onStartModelDownload: () -> Unit,
    onCancelModelDownload: () -> Unit,
    onDeleteModel: () -> Unit,
    onSaveModelUrl: (String) -> Unit,
    onResetFeedbackLearning: () -> Unit,
    onRefreshRules: () -> Unit,
    onSaveRulesUrl: (String) -> Unit,
    onCheckUpdates: () -> Unit,
    onOpenNetwork: (SocialNetwork) -> Unit,
    onOpenBlacklist: () -> Unit,
    onResetStats: () -> Unit,
) {
    var showResetDialog by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    if (showResetDialog) {
        AlertDialog(
            onDismissRequest = { showResetDialog = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = {
                Text(
                    text = stringResource(R.string.stats_reset_confirm_title),
                    style = MaterialTheme.typography.titleLarge,
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.stats_reset_confirm_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showResetDialog = false
                        onResetStats()
                    },
                    modifier = Modifier.testTag("confirm_reset_stats_button"),
                ) {
                    Text(
                        text = stringResource(R.string.action_confirm),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetDialog = false }) {
                    Text(
                        text = stringResource(R.string.action_cancel),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
        )
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = {
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.navigationBarsPadding(),
            )
        },
    ) { _ ->
        Box(modifier = Modifier.fillMaxSize()) {
            // Atmospheric dark radar backdrop at top
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(380.dp),
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_shield_hero_bg_1797715433959),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .alpha(if (state.settings.isShieldActive) 0.55f else 0.18f),
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    MaterialTheme.colorScheme.background.copy(alpha = 0.65f),
                                    MaterialTheme.colorScheme.background,
                                ),
                            ),
                        ),
                )
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 600.dp)
                    .align(Alignment.TopCenter)
                    .statusBarsPadding(),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 12.dp,
                    bottom = 32.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                item {
                    DashboardHeader(isActive = state.settings.isShieldActive)
                }

                val updateAvailable = state.updateState as? UpdateCheckState.Available
                if (updateAvailable != null) {
                    item {
                        AppUpdateBannerCard(
                            update = updateAvailable,
                            onDownloadClick = {
                                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(updateAvailable.downloadUrl))
                                runCatching { context.startActivity(intent) }
                            },
                        )
                    }
                }

                item {
                    ShieldHeroToggle(
                        isActive = state.settings.isShieldActive,
                        hideCompletely = state.settings.hideCompletely,
                        onClick = onToggleShield,
                    )
                }

                item {
                    StatsCard(
                        blockedToday = state.stats.blockedToday,
                        blockedTotal = state.stats.blockedTotal,
                        blockedByLabel = state.stats.blockedByLabel,
                        blockedByBlacklist = state.stats.blockedByBlacklist,
                        blockedByHeuristic = state.stats.blockedByHeuristic,
                        blockedByOnnx = state.stats.blockedByOnnx,
                        blockedByAd = state.stats.blockedByAd,
                        onResetClick = { showResetDialog = true },
                    )
                }

                item {
                    LocalAiOnnxCard(
                        localAiEnabled = state.settings.localAiEnabled,
                        modelUrl = state.settings.onnxModelUrl,
                        modelState = state.modelState,
                        feedbackStats = state.feedbackStats,
                        onToggleLocalAi = onToggleLocalAi,
                        onStartDownload = onStartModelDownload,
                        onCancelDownload = onCancelModelDownload,
                        onDeleteModel = onDeleteModel,
                        onSaveModelUrl = onSaveModelUrl,
                        onResetFeedbackLearning = onResetFeedbackLearning,
                    )
                }

                item {
                    SocialNetworksSection(
                        onOpenNetwork = onOpenNetwork,
                        onPinShortcut = { network ->
                            val result = PinnedShortcutHelper.requestCloneShortcut(context, network)
                            val message = when (result) {
                                is ShortcutResult.Requested -> context.getString(
                                    R.string.shortcut_added_feedback,
                                    result.networkName,
                                )
                                is ShortcutResult.Unsupported -> context.getString(
                                    R.string.shortcut_unsupported_feedback,
                                    result.deepLink,
                                )
                            }
                            scope.launch { snackbarHostState.showSnackbar(message) }
                        },
                    )
                }

                item {
                    RemoteRulesSyncCard(
                        rules = state.rules,
                        rulesUrl = state.settings.remoteRulesUrl,
                        isSyncing = state.isSyncingRules,
                        feedback = state.rulesFeedback,
                        onRefreshRules = onRefreshRules,
                        onSaveRulesUrl = onSaveRulesUrl,
                    )
                }

                item {
                    QuickSettingsCard(
                        hideCompletely = state.settings.hideCompletely,
                        blockKnownSpam = state.settings.blockKnownSpamProfiles,
                        blockAdsEnabled = state.settings.blockAdsEnabled,
                        blacklistCount = state.settings.blacklistedProfiles.size,
                        onToggleHideCompletely = onToggleHideCompletely,
                        onToggleBlockSpam = onToggleBlockSpamProfiles,
                        onToggleBlockAds = onToggleBlockAds,
                        onManageBlacklist = onOpenBlacklist,
                    )
                }

                item {
                    AppVersionUpdateCard(
                        updateState = state.updateState,
                        onCheckUpdates = onCheckUpdates,
                        onOpenRelease = { url ->
                            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                            runCatching { context.startActivity(intent) }
                        },
                    )
                }

                item {
                    EngineRulesCard()
                }

                item {
                    Spacer(modifier = Modifier.navigationBarsPadding())
                }
            }
        }
    }
}

@Composable
private fun DashboardHeader(isActive: Boolean) {
    val dotColor by animateColorAsState(
        targetValue = if (isActive) ShieldEmeraldBright else ShieldPausedSlate,
        animationSpec = tween(260),
        label = "status_dot",
    )
    val pillBg by animateColorAsState(
        targetValue = if (isActive) ShieldEmeraldContainer else ShieldPausedContainer,
        animationSpec = tween(260),
        label = "status_pill_bg",
    )
    val pillBorder by animateColorAsState(
        targetValue = if (isActive) ShieldEmerald.copy(alpha = 0.45f) else ShieldPausedOutline,
        animationSpec = tween(260),
        label = "status_pill_border",
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (isActive) ShieldEmeraldContainer else ShieldPausedContainer)
                    .border(
                        width = 1.dp,
                        color = pillBorder,
                        shape = RoundedCornerShape(12.dp),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Shield,
                    contentDescription = null,
                    tint = if (isActive) ShieldEmeraldBright else ShieldPausedSlate,
                    modifier = Modifier.size(22.dp),
                )
            }
            Column {
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Text(
                    text = "Só conteúdo real: sem IA, AdSense ou promoções pagas",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Surface(
            shape = CircleShape,
            color = pillBg,
            border = BorderStroke(1.dp, pillBorder),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(dotColor),
                )
                Text(
                    text = if (isActive) "ATIVO" else "PAUSADO",
                    style = MaterialTheme.typography.labelSmall,
                    color = dotColor,
                )
            }
        }
    }
}

@Composable
private fun ShieldHeroToggle(
    isActive: Boolean,
    hideCompletely: Boolean,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.94f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "toggle_scale",
    )

    val infiniteTransition = rememberInfiniteTransition(label = "radar_pulse")
    val pulseProgress by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "pulse_progress",
    )
    val glowBreath by infiniteTransition.animateFloat(
        initialValue = 0.25f,
        targetValue = 0.55f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "glow_breath",
    )

    val coreStartColor by animateColorAsState(
        targetValue = if (isActive) ShieldEmeraldBright else Color(0xFF334155),
        animationSpec = tween(280),
        label = "core_start",
    )
    val coreEndColor by animateColorAsState(
        targetValue = if (isActive) ShieldEmeraldDark else Color(0xFF1E293B),
        animationSpec = tween(280),
        label = "core_end",
    )
    val toggleDesc = stringResource(
        if (isActive) R.string.shield_toggle_active_desc else R.string.shield_toggle_paused_desc,
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(196.dp)
                .scale(scale)
                .semantics { contentDescription = toggleDesc }
                .clip(CircleShape)
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    role = Role.Switch,
                    onClick = onClick,
                )
                .testTag("shield_main_toggle"),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val center = this.center
                val maxR = size.minDimension / 2f

                if (isActive) {
                    val rippleR1 = maxR * (0.62f + 0.36f * pulseProgress)
                    val rippleAlpha1 = (1f - pulseProgress) * 0.42f
                    drawCircle(
                        color = ShieldEmerald.copy(alpha = rippleAlpha1),
                        radius = rippleR1,
                        center = center,
                        style = Stroke(width = 2.dp.toPx()),
                    )

                    val p2 = (pulseProgress + 0.5f) % 1f
                    val rippleR2 = maxR * (0.62f + 0.36f * p2)
                    val rippleAlpha2 = (1f - p2) * 0.3f
                    drawCircle(
                        color = ShieldEmeraldBright.copy(alpha = rippleAlpha2),
                        radius = rippleR2,
                        center = center,
                        style = Stroke(width = 1.5.dp.toPx()),
                    )

                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                ShieldEmerald.copy(alpha = glowBreath * 0.55f),
                                Color.Transparent,
                            ),
                            center = center,
                            radius = maxR * 0.98f,
                        ),
                        radius = maxR * 0.98f,
                        center = center,
                    )
                }

                // Subtle outer structural ring
                drawCircle(
                    color = if (isActive) {
                        ShieldEmerald.copy(alpha = 0.28f)
                    } else {
                        ShieldPausedOutline.copy(alpha = 0.8f)
                    },
                    radius = maxR * 0.72f,
                    center = center,
                    style = Stroke(width = 1.5.dp.toPx()),
                )
            }

            Box(
                modifier = Modifier
                    .size(124.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(coreStartColor, coreEndColor),
                        ),
                    )
                    .border(
                        width = 2.dp,
                        color = if (isActive) {
                            Color.White.copy(alpha = 0.28f)
                        } else {
                            Color.White.copy(alpha = 0.08f)
                        },
                        shape = CircleShape,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (isActive) Icons.Rounded.VerifiedUser else Icons.Rounded.GppMaybe,
                    contentDescription = null,
                    tint = if (isActive) MaterialTheme.colorScheme.onPrimary else Color(0xFF94A3B8),
                    modifier = Modifier.size(56.dp),
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        Text(
            text = stringResource(
                if (isActive) R.string.status_active else R.string.status_paused,
            ),
            style = MaterialTheme.typography.headlineMedium,
            color = if (isActive) ShieldEmeraldBright else MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = stringResource(
                if (isActive) R.string.status_active_subtitle else R.string.status_paused_subtitle,
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if (isActive) {
            Spacer(modifier = Modifier.height(10.dp))
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = if (hideCompletely) Icons.Rounded.VisibilityOff else Icons.Rounded.Shield,
                        contentDescription = null,
                        tint = ShieldEmeraldBright,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = stringResource(
                            if (hideCompletely) R.string.block_mode_hide_short else R.string.block_mode_notice_short,
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
}

@Composable
private fun StatsCard(
    blockedToday: Int,
    blockedTotal: Int,
    blockedByLabel: Int,
    blockedByBlacklist: Int,
    blockedByHeuristic: Int,
    blockedByOnnx: Int,
    blockedByAd: Int,
    onResetClick: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.stats_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (blockedTotal > 0 || blockedToday > 0) {
                    TextButton(
                        onClick = onResetClick,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier.testTag("reset_stats_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.RestartAlt,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.stats_reset_today),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                StatCounterBox(
                    value = blockedToday,
                    label = stringResource(R.string.stats_today_label),
                    accentColor = ShieldEmeraldBright,
                    modifier = Modifier.weight(1f),
                    testTag = "stats_today_value",
                )
                StatCounterBox(
                    value = blockedTotal,
                    label = stringResource(R.string.stats_total_label),
                    accentColor = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.weight(1f),
                    testTag = "stats_total_value",
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    RuleCounterChip(
                        label = stringResource(R.string.rule_badge_labels),
                        count = blockedByLabel,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f),
                    )
                    RuleCounterChip(
                        label = stringResource(R.string.rule_badge_blacklist),
                        count = blockedByBlacklist,
                        color = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    RuleCounterChip(
                        label = stringResource(R.string.rule_badge_heuristic),
                        count = blockedByHeuristic,
                        color = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.weight(1f),
                    )
                    RuleCounterChip(
                        label = "ONNX Local",
                        count = blockedByOnnx,
                        color = ShieldEmeraldBright,
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    RuleCounterChip(
                        label = "Anúncios",
                        count = blockedByAd,
                        color = Color(0xFFFBBF24),
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun StatCounterBox(
    value: Int,
    label: String,
    accentColor: Color,
    modifier: Modifier = Modifier,
    testTag: String,
) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = value.toString(),
                style = MaterialTheme.typography.displaySmall.copy(
                    fontFeatureSettings = "tnum",
                ),
                color = accentColor,
                modifier = Modifier.testTag(testTag),
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun RuleCounterChip(
    label: String,
    count: Int,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                color = color,
            )
        }
    }
}

@Composable
private fun SocialNetworksSection(
    onOpenNetwork: (SocialNetwork) -> Unit,
    onPinShortcut: (SocialNetwork) -> Unit,
) {
    val ctx = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Column {
            Text(
                text = "Clones Disponíveis",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
                text = "Toque para abrir no navegador padrão ou fixe atalho na tela inicial",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        val networks = SocialNetwork.entries
        for (i in networks.indices step 2) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SocialNetworkCard(
                    network = networks[i],
                    onClick = {
                        if (networks[i].isOfflineLab) {
                            onOpenNetwork(networks[i])
                        } else {
                            val uri = Uri.parse(networks[i].url)
                            val intent = Intent(Intent.ACTION_VIEW, uri).apply {
                                addCategory(Intent.CATEGORY_BROWSABLE)
                                // Tenta forçar o navegador (Chrome) em vez do app nativo
                                `package` = "com.android.chrome"
                            }
                            try {
                                ctx.startActivity(intent)
                            } catch (_: Exception) {
                                try {
                                    val fallback = Intent(Intent.ACTION_VIEW, uri).apply {
                                        addCategory(Intent.CATEGORY_BROWSABLE)
                                    }
                                    ctx.startActivity(fallback)
                                } catch (_: Exception) {}
                            }
                        }
                    },
                    onPinShortcut = { onPinShortcut(networks[i]) },
                    modifier = Modifier.weight(1f),
                )
                if (i + 1 < networks.size) {
                    SocialNetworkCard(
                        network = networks[i + 1],
                        onClick = {
                            if (networks[i + 1].isOfflineLab) {
                                onOpenNetwork(networks[i + 1])
                            } else {
                                val uri = Uri.parse(networks[i + 1].url)
                                val intent = Intent(Intent.ACTION_VIEW, uri).apply {
                                    addCategory(Intent.CATEGORY_BROWSABLE)
                                    `package` = "com.android.chrome"
                                }
                                try {
                                    ctx.startActivity(intent)
                                } catch (_: Exception) {
                                    try {
                                        val fallback = Intent(Intent.ACTION_VIEW, uri).apply {
                                            addCategory(Intent.CATEGORY_BROWSABLE)
                                        }
                                        ctx.startActivity(fallback)
                                    } catch (_: Exception) {}
                                }
                            }
                        },
                        onPinShortcut = { onPinShortcut(networks[i + 1]) },
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun SocialNetworkCard(
    network: SocialNetwork,
    onClick: () -> Unit,
    onPinShortcut: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shortcutDesc = stringResource(R.string.shortcut_add_desc, network.displayName)
    Surface(
        modifier = modifier
            .clip(MaterialTheme.shapes.medium)
            .clickable(role = Role.Button, onClick = onClick)
            .testTag("social_card_${network.id}"),
        shape = MaterialTheme.shapes.medium,
        color = if (network.isOfflineLab) ShieldEmeraldContainer.copy(alpha = 0.72f) else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = 1.dp,
            color = if (network.isOfflineLab) ShieldEmerald.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outline,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(network.accentColor.copy(alpha = 0.16f))
                        .border(
                            width = 1.dp,
                            color = network.accentColor.copy(alpha = 0.4f),
                            shape = RoundedCornerShape(12.dp),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (network.isOfflineLab) {
                        Icon(
                            imageVector = Icons.Rounded.Science,
                            contentDescription = null,
                            tint = ShieldEmeraldBright,
                            modifier = Modifier.size(20.dp),
                        )
                    } else {
                        Text(
                            text = network.shortCode,
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                            ),
                            color = network.accentColor,
                        )
                    }
                }
                IconButton(
                    onClick = onPinShortcut,
                    modifier = Modifier.testTag("pin_shortcut_${network.id}"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AddToHomeScreen,
                        contentDescription = shortcutDesc,
                        tint = if (network.isOfflineLab) ShieldEmeraldBright else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(19.dp),
                    )
                }
            }

            Column(
                modifier = Modifier.padding(end = 10.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = network.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (network.isOfflineLab) {
                        stringResource(R.string.quick_test_open)
                    } else {
                        network.domainLabel
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (network.isOfflineLab) ShieldEmeraldBright else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun QuickSettingsCard(
    hideCompletely: Boolean,
    blockKnownSpam: Boolean,
    blockAdsEnabled: Boolean,
    blacklistCount: Int,
    onToggleHideCompletely: (Boolean) -> Unit,
    onToggleBlockSpam: (Boolean) -> Unit,
    onToggleBlockAds: (Boolean) -> Unit,
    onManageBlacklist: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Column(modifier = Modifier.padding(vertical = 8.dp)) {
            Text(
                text = stringResource(R.string.settings_section_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            )

            SettingSwitchRow(
                icon = Icons.Rounded.Block,
                title = "Bloquear AdSense e promoções pagas",
                subtitle = "Remove anúncios, parcerias pagas, #publi e links de afiliado",
                checked = blockAdsEnabled,
                onCheckedChange = onToggleBlockAds,
                testTag = "switch_block_ads",
            )

            HorizontalDivider(
                color = MaterialTheme.colorScheme.outlineVariant,
                modifier = Modifier.padding(horizontal = 16.dp),
            )

            SettingSwitchRow(
                icon = Icons.Rounded.VisibilityOff,
                title = stringResource(R.string.setting_hide_completely),
                subtitle = stringResource(
                    if (hideCompletely) {
                        R.string.setting_hide_completely_desc
                    } else {
                        R.string.setting_show_placeholder_desc
                    },
                ),
                checked = hideCompletely,
                onCheckedChange = onToggleHideCompletely,
                testTag = "switch_hide_completely",
            )

            HorizontalDivider(
                color = MaterialTheme.colorScheme.outlineVariant,
                modifier = Modifier.padding(horizontal = 16.dp),
            )

            SettingSwitchRow(
                icon = Icons.Rounded.AutoAwesome,
                title = stringResource(R.string.setting_blacklist_toggle),
                subtitle = stringResource(R.string.setting_blacklist_desc),
                checked = blockKnownSpam,
                onCheckedChange = onToggleBlockSpam,
                testTag = "switch_block_spam_profiles",
            )

            HorizontalDivider(
                color = MaterialTheme.colorScheme.outlineVariant,
                modifier = Modifier.padding(horizontal = 16.dp),
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Button, onClick = onManageBlacklist)
                    .padding(horizontal = 16.dp, vertical = 14.dp)
                    .testTag("manage_blacklist_button"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Label,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.setting_manage_blacklist),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.blacklist_count_label, blacklistCount),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun SettingSwitchRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(
                    if (checked) ShieldEmeraldContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (checked) ShieldEmeraldBright else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag),
            colors = SwitchDefaults.colors(
                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                checkedTrackColor = ShieldEmerald,
                uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                uncheckedTrackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                uncheckedBorderColor = MaterialTheme.colorScheme.outline,
            ),
        )
    }
}

@Composable
private fun AppUpdateBannerCard(
    update: UpdateCheckState.Available,
    onDownloadClick: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = ShieldEmeraldContainer,
        border = BorderStroke(1.25.dp, ShieldEmeraldBright.copy(alpha = 0.7f)),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.SystemUpdate,
                    contentDescription = null,
                    tint = ShieldEmeraldBright,
                    modifier = Modifier.size(22.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Nova versão disponível: ${update.latestTag}",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "Instalada: v${BuildConfig.VERSION_NAME}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (update.notes.isNotBlank()) {
                Text(
                    text = update.notes,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f),
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Button(
                onClick = onDownloadClick,
                shape = MaterialTheme.shapes.medium,
                colors = ButtonDefaults.buttonColors(
                    containerColor = ShieldEmeraldBright,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("download_app_update_button"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.SystemUpdate,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Baixar atualização ${update.latestTag}",
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}

@Composable
private fun AppVersionUpdateCard(
    updateState: UpdateCheckState,
    onCheckUpdates: () -> Unit,
    onOpenRelease: (String) -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.SystemUpdate,
                    contentDescription = null,
                    tint = ShieldEmeraldBright,
                    modifier = Modifier.size(18.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Versão v${BuildConfig.VERSION_NAME}",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = when (updateState) {
                        UpdateCheckState.Idle -> "Atualização automática via GitHub Releases"
                        UpdateCheckState.Checking -> "Verificando nova release..."
                        is UpdateCheckState.UpToDate -> "Você já está na versão mais recente"
                        is UpdateCheckState.Available -> "Disponível: ${updateState.latestTag}"
                        is UpdateCheckState.Error -> updateState.message
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = when (updateState) {
                        is UpdateCheckState.Available -> ShieldEmeraldBright
                        is UpdateCheckState.Error -> MaterialTheme.colorScheme.error
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            when (updateState) {
                UpdateCheckState.Checking -> CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp,
                    color = ShieldEmeraldBright,
                )
                is UpdateCheckState.Available -> TextButton(
                    onClick = { onOpenRelease(updateState.downloadUrl) },
                    modifier = Modifier.testTag("card_update_button"),
                ) {
                    Text(
                        text = "Baixar",
                        color = ShieldEmeraldBright,
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
                else -> TextButton(
                    onClick = onCheckUpdates,
                    modifier = Modifier.testTag("check_updates_button"),
                ) {
                    Text(
                        text = "Verificar",
                        color = ShieldEmeraldBright,
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
        }
    }
}

@Composable
private fun EngineRulesCard() {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = ShieldEmeraldBright,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = stringResource(R.string.rules_info_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }

            RuleRow("01", stringResource(R.string.rule_1_title), stringResource(R.string.rule_1_desc))
            RuleRow("02", stringResource(R.string.rule_2_title), stringResource(R.string.rule_2_desc))
            RuleRow("03", stringResource(R.string.rule_3_title), stringResource(R.string.rule_3_desc))

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = stringResource(R.string.pro_hook_title),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.secondary,
                )
                Text(
                    text = stringResource(R.string.pro_hook_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun RuleRow(index: String, title: String, description: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Text(
                text = index,
                style = MaterialTheme.typography.labelSmall,
                color = ShieldEmeraldBright,
                modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
