package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.model.AppDestination
import com.example.model.SocialNetwork
import com.example.ui.screens.BlacklistScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.SocialBrowserScreen
import com.example.ui.theme.EscudoAntiIaTheme
import com.example.viewmodel.ShieldViewModel

class MainActivity : ComponentActivity() {

    private val viewModel: ShieldViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        handleDeepLink(intent)

        setContent {
            EscudoAntiIaTheme {
                val uiState by viewModel.uiState.collectAsStateWithLifecycle()

                AnimatedContent(
                    targetState = uiState.destination,
                    transitionSpec = {
                        if (targetState is AppDestination.Dashboard) {
                            (slideInHorizontally(tween(220)) { -it / 5 } + fadeIn(tween(180)))
                                .togetherWith(slideOutHorizontally(tween(220)) { it / 5 } + fadeOut(tween(160)))
                        } else {
                            (slideInHorizontally(tween(240)) { it / 5 } + fadeIn(tween(200)))
                                .togetherWith(slideOutHorizontally(tween(220)) { -it / 5 } + fadeOut(tween(160)))
                        }
                    },
                    label = "screen_transition",
                ) { destination ->
                    when (destination) {
                        AppDestination.Dashboard -> {
                            DashboardScreen(
                                state = uiState,
                                onToggleShield = viewModel::toggleShieldActive,
                                onToggleHideCompletely = viewModel::setHideCompletely,
                                onToggleBlockSpamProfiles = viewModel::setBlockKnownSpamProfiles,
                                onToggleBlockAds = viewModel::setBlockAdsEnabled,
                                onToggleLocalAi = viewModel::setLocalAiEnabled,
                                onStartModelDownload = viewModel::startModelDownload,
                                onCancelModelDownload = viewModel::cancelModelDownload,
                                onDeleteModel = viewModel::deleteOnnxModel,
                                onSaveModelUrl = viewModel::updateOnnxModelUrl,
                                onResetFeedbackLearning = viewModel::resetFeedbackLearning,
                                onRefreshRules = { viewModel.refreshRemoteRules(silent = false) },
                                onSaveRulesUrl = viewModel::updateRemoteRulesUrl,
                                onCheckUpdates = { viewModel.checkForUpdates(silent = false) },
                                onOpenNetwork = viewModel::openNetwork,
                                onOpenBlacklist = viewModel::openBlacklist,
                                onResetStats = viewModel::resetAllStats,
                            )
                        }

                        is AppDestination.Browser -> {
                            SocialBrowserScreen(
                                network = destination.network,
                                settings = uiState.settings,
                                rules = uiState.rules,
                                stats = uiState.stats,
                                feedbackStats = uiState.feedbackStats,
                                learningFeedback = uiState.learningFeedback,
                                sessionBlockedCount = uiState.sessionBlockedCount,
                                onBlockedEvent = { count, rule, reason ->
                                    viewModel.recordBlockedEvent(
                                        count = count,
                                        ruleCode = rule,
                                        reason = reason,
                                        networkName = destination.network.displayName,
                                    )
                                },
                                onClassifyImage = viewModel::classifyImageOnDevice,
                                onClassifyVideoFrame = viewModel::classifyVideoFrameOnDevice,
                                onTeachUserFeedback = { isAi, author, imageUrl, dataUrl ->
                                    viewModel.teachUserFeedback(
                                        isAi = isAi,
                                        author = author,
                                        imageUrl = imageUrl,
                                        dataUrl = dataUrl,
                                        networkName = destination.network.displayName,
                                    )
                                },
                                onDislikeTopic = { topics, author ->
                                    viewModel.dislikeVideoTopic(
                                        topics = topics,
                                        author = author,
                                        networkName = destination.network.displayName,
                                    )
                                },
                                onClearLearningFeedback = viewModel::clearLearningFeedback,
                                onToggleShield = viewModel::toggleShieldActive,
                                onToggleHideCompletely = {
                                    viewModel.setHideCompletely(!uiState.settings.hideCompletely)
                                },
                                onResetSessionCount = viewModel::resetSessionCount,
                                onBackHome = viewModel::navigateHome,
                            )
                        }

                        AppDestination.Blacklist -> {
                            BlacklistScreen(
                                profiles = uiState.settings.blacklistedProfiles,
                                dislikedTopics = uiState.settings.dislikedTopics,
                                onAddProfile = viewModel::addBlacklistProfile,
                                onRemoveProfile = viewModel::removeBlacklistProfile,
                                onAddDislikedTopic = viewModel::addDislikedTopic,
                                onRemoveDislikedTopic = viewModel::removeDislikedTopic,
                                onClearDislikedTopics = viewModel::clearDislikedTopics,
                                onResetDefaults = viewModel::resetBlacklistDefaults,
                                onBack = viewModel::navigateHome,
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleDeepLink(intent)
    }

    private fun handleDeepLink(intent: Intent?) {
        val data = intent?.data ?: return
        if (!data.scheme.equals("aishield", ignoreCase = true)) return
        if (!data.host.equals("clone", ignoreCase = true)) return
        val networkId = data.lastPathSegment
        val network = SocialNetwork.fromDeepLinkId(networkId) ?: return
        viewModel.openNetwork(network)
    }
}
