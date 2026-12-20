package com.example.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.ShieldPreferencesRepository
import com.example.model.AppDestination
import com.example.model.BlockRuleType
import com.example.model.BlockedEvent
import com.example.model.DEFAULT_BLACKLIST
import com.example.model.LaunchMode
import com.example.model.ModelDownloadState
import com.example.model.RemoteRules
import com.example.model.ShieldSettings
import com.example.model.ShieldStats
import com.example.model.SocialNetwork
import com.example.model.UpdateCheckState
import com.example.services.AiClassificationResult
import com.example.services.AppUpdateService
import com.example.services.FeedbackStats
import com.example.services.LocalAiDetector
import com.example.services.RulesService
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong

data class ShieldUiState(
    val settings: ShieldSettings = ShieldSettings(),
    val stats: ShieldStats = ShieldStats(),
    val rules: RemoteRules = RemoteRules(),
    val isSyncingRules: Boolean = false,
    val rulesFeedback: String? = null,
    val modelState: ModelDownloadState = ModelDownloadState.NotDownloaded,
    val feedbackStats: FeedbackStats = FeedbackStats(),
    val learningFeedback: String? = null,
    val updateState: UpdateCheckState = UpdateCheckState.Idle,
    val destination: AppDestination = AppDestination.Dashboard,
    val sessionBlockedCount: Int = 0,
    val communitySyncCount: Int = 0,
    val recentEvents: List<BlockedEvent> = emptyList(),
)

class ShieldViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = ShieldPreferencesRepository(application)
    private val rulesService = RulesService(application)
    private val localAiDetector = LocalAiDetector(application)
    private val appUpdateService = AppUpdateService()
    private val communityAiRepository = com.example.data.CommunityAiRepository(application)
    private val eventIdCounter = AtomicLong(1L)
    private var downloadJob: Job? = null

    private val _uiState = MutableStateFlow(
        ShieldUiState(
            settings = repository.loadSettings(),
            stats = repository.loadStats(),
            rules = rulesService.loadCachedOrDefaultRules(),
            modelState = localAiDetector.currentModelState(),
            feedbackStats = localAiDetector.getFeedbackStats(),
        ),
    )
    val uiState: StateFlow<ShieldUiState> = _uiState.asStateFlow()

    init {
        checkForUpdates(silent = true)
        if (_uiState.value.settings.remoteRulesUrl.isNotBlank()) {
            refreshRemoteRules(silent = true)
        }
        viewModelScope.launch {
            try {
                // 1. Carrega imediatamente do banco local solitário do cliente (0ms, offline e instantâneo)
                val localProfiles = communityAiRepository.getLocalProfiles()
                val localTopics = communityAiRepository.getLocalTopics()
                if (localProfiles.isNotEmpty() || localTopics.isNotEmpty()) {
                    val curBl = _uiState.value.settings.blacklistedProfiles
                    val curTp = _uiState.value.settings.dislikedTopics
                    _uiState.update { current ->
                        current.copy(
                            settings = current.settings.copy(
                                blacklistedProfiles = (curBl + localProfiles).distinct().sorted(),
                                dislikedTopics = (curTp + localTopics).distinct().sorted(),
                            ),
                            communitySyncCount = localProfiles.size + localTopics.size,
                        )
                    }
                }
            } catch (e: Exception) {
                android.util.Log.w("ShieldViewModel", "Initial local DB load: ${e.message}")
            }

            // 2. Observa o banco local cópia do cliente de forma reativa
            launch {
                try {
                    communityAiRepository.observeLocalEntriesFlow().collect { entries ->
                        if (entries.isNotEmpty()) {
                            val profiles = entries.filter { it.type == "PROFILE" }.map { it.value }
                            val topics = entries.filter { it.type == "TOPIC" }.map { it.value }
                            val curBl = _uiState.value.settings.blacklistedProfiles
                            val curTp = _uiState.value.settings.dislikedTopics
                            _uiState.update { current ->
                                current.copy(
                                    settings = current.settings.copy(
                                        blacklistedProfiles = (curBl + profiles).distinct().sorted(),
                                        dislikedTopics = (curTp + topics).distinct().sorted(),
                                    ),
                                    communitySyncCount = entries.size,
                                )
                            }
                        }
                    }
                } catch (e: Exception) {
                    android.util.Log.w("ShieldViewModel", "Local entries collector: ${e.message}")
                }
            }

            // 3. Sincroniza incrementalmente da nuvem Firestore (apenas o que ainda não tem localmente)
            launch {
                try {
                    communityAiRepository.observeCommunityReports().collect { reports ->
                        if (reports.isNotEmpty()) {
                            communityAiRepository.syncIncrementalFromCloud(reports)
                        }
                    }
                } catch (e: Exception) {
                    android.util.Log.w("ShieldViewModel", "Community reports collector: ${e.message}")
                }
            }
        }
        if (_uiState.value.settings.localAiEnabled && localAiDetector.isReady()) {
            viewModelScope.launch {
                val res = localAiDetector.ensureSessionLoaded()
                if (res.isSuccess) {
                    _uiState.update { it.copy(modelState = localAiDetector.currentModelState()) }
                } else {
                    _uiState.update {
                        it.copy(
                            modelState = ModelDownloadState.Error(
                                "Não foi possível iniciar o modelo embutido: ${res.exceptionOrNull()?.message ?: "erro interno"}",
                            ),
                        )
                    }
                }
            }
        }
    }

    fun toggleShieldActive() {
        val next = !_uiState.value.settings.isShieldActive
        repository.setShieldActive(next)
        _uiState.update { it.copy(settings = it.settings.copy(isShieldActive = next)) }
    }

    fun setLaunchMode(mode: LaunchMode) {
        repository.setPreferredLaunchMode(mode)
        _uiState.update { it.copy(settings = it.settings.copy(preferredLaunchMode = mode)) }
    }

    fun refreshFromPreferences() {
        val loadedSettings = repository.loadSettings()
        val loadedStats = repository.loadStats()
        _uiState.update { current ->
            current.copy(
                settings = current.settings.copy(
                    isShieldActive = loadedSettings.isShieldActive,
                    preferredLaunchMode = loadedSettings.preferredLaunchMode,
                ),
                stats = loadedStats,
            )
        }
    }

    fun setHideCompletely(hide: Boolean) {
        repository.setHideCompletely(hide)
        _uiState.update { it.copy(settings = it.settings.copy(hideCompletely = hide)) }
    }

    fun setBlockKnownSpamProfiles(enabled: Boolean) {
        repository.setBlockKnownSpamProfiles(enabled)
        _uiState.update { it.copy(settings = it.settings.copy(blockKnownSpamProfiles = enabled)) }
    }

    fun setBlockAdsEnabled(enabled: Boolean) {
        repository.setBlockAdsEnabled(enabled)
        _uiState.update { it.copy(settings = it.settings.copy(blockAdsEnabled = enabled)) }
    }

    fun setLocalAiEnabled(enabled: Boolean) {
        if (enabled && !localAiDetector.isReady()) {
            restoreEmbeddedModel()
            return
        }
        repository.setLocalAiEnabled(enabled)
        _uiState.update { it.copy(settings = it.settings.copy(localAiEnabled = enabled)) }
        if (enabled) {
            viewModelScope.launch {
                val loadResult = localAiDetector.ensureSessionLoaded()
                if (loadResult.isFailure) {
                    repository.setLocalAiEnabled(false)
                    _uiState.update {
                        it.copy(
                            settings = it.settings.copy(localAiEnabled = false),
                            modelState = ModelDownloadState.Error(
                                "Erro ao carregar modelo ONNX: ${loadResult.exceptionOrNull()?.message ?: "arquivo inválido"}",
                            ),
                        )
                    }
                } else {
                    _uiState.update { it.copy(modelState = localAiDetector.currentModelState()) }
                }
            }
        } else {
            localAiDetector.unloadSession()
            _uiState.update { it.copy(modelState = localAiDetector.currentModelState()) }
        }
    }

    fun updateOnnxModelUrl(url: String) {
        val trimmed = url.trim()
        if (!trimmed.startsWith("https://")) return
        repository.setOnnxModelUrl(trimmed)
        _uiState.update { it.copy(settings = it.settings.copy(onnxModelUrl = trimmed)) }
    }

    fun startModelDownload() {
        if (downloadJob?.isActive == true) return
        val url = _uiState.value.settings.onnxModelUrl
        downloadJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    modelState = ModelDownloadState.Downloading(
                        progressPercent = 0,
                        bytesDownloaded = 0L,
                        totalBytes = 0L,
                    ),
                )
            }
            val result = localAiDetector.downloadModel(url) { progress ->
                _uiState.update { it.copy(modelState = progress) }
            }
            _uiState.update { it.copy(modelState = result) }
            if (result is ModelDownloadState.Ready) {
                setLocalAiEnabled(true)
            }
        }
    }

    fun cancelModelDownload() {
        downloadJob?.cancel()
        downloadJob = null
        _uiState.update { it.copy(modelState = localAiDetector.currentModelState()) }
    }

    fun restoreEmbeddedModel() {
        downloadJob?.cancel()
        downloadJob = null
        localAiDetector.restoreEmbeddedModel()
        repository.setLocalAiEnabled(true)
        viewModelScope.launch {
            val res = localAiDetector.ensureSessionLoaded()
            _uiState.update {
                it.copy(
                    settings = it.settings.copy(localAiEnabled = res.isSuccess),
                    modelState = if (res.isSuccess) {
                        localAiDetector.currentModelState()
                    } else {
                        ModelDownloadState.Error("Falha ao restaurar modelo embutido.")
                    },
                )
            }
        }
    }

    fun deleteOnnxModel() {
        downloadJob?.cancel()
        downloadJob = null
        localAiDetector.restoreEmbeddedModel()
        repository.setLocalAiEnabled(true)
        viewModelScope.launch {
            val res = localAiDetector.ensureSessionLoaded()
            _uiState.update {
                it.copy(
                    settings = it.settings.copy(localAiEnabled = res.isSuccess),
                    modelState = if (res.isSuccess) {
                        localAiDetector.currentModelState()
                    } else {
                        ModelDownloadState.Error(
                            "Falha ao iniciar modelo embutido: ${res.exceptionOrNull()?.message ?: "erro interno"}",
                        )
                    },
                    learningFeedback = if (res.isSuccess) {
                        "IA embutida no APK ativada offline."
                    } else {
                        "Erro ao iniciar modelo embutido."
                    },
                )
            }
        }
    }

    fun resetFeedbackLearning() {
        val cleared = localAiDetector.resetFeedbackLearning()
        _uiState.update {
            it.copy(
                feedbackStats = cleared,
                learningFeedback = "Aprendizado local reiniciado.",
            )
        }
    }

    fun clearLearningFeedback() {
        _uiState.update { it.copy(learningFeedback = null) }
    }

    fun teachUserFeedback(
        isAi: Boolean,
        author: String?,
        imageUrl: String?,
        dataUrl: String?,
        networkName: String,
    ) {
        viewModelScope.launch {
            val updated = localAiDetector.teachFromUserFeedback(
                imageUrl = imageUrl,
                dataUrl = dataUrl,
                isAi = isAi,
            )

            var blockedAuthor: String? = null
            if (isAi && !author.isNullOrBlank()) {
                val clean = sanitizeAuthorHandle(author)
                if (clean != null) {
                    val added = addBlacklistProfile(clean)
                    if (added) blockedAuthor = "@$clean"
                }
            } else if (!isAi && !author.isNullOrBlank()) {
                val clean = sanitizeAuthorHandle(author)
                if (clean != null) {
                    removeBlacklistProfile(clean)
                }
            }

            if (isAi) {
                recordBlockedEvent(
                    count = 1,
                    ruleCode = BlockRuleType.ONNX_VISUAL.code,
                    reason = blockedAuthor?.let { "Ensinado pelo usuário ($it)" } ?: "Ensinado pelo usuário",
                    networkName = networkName,
                )
                viewModelScope.launch {
                    try {
                        communityAiRepository.recordLocalBlockAndSync(
                            author = author.orEmpty(),
                            topics = emptyList(),
                            imageUrl = imageUrl ?: dataUrl.orEmpty(),
                            networkName = networkName,
                        )
                    } catch (_: Exception) {}
                }
            }

            val message = if (isAi) {
                buildString {
                    append("IA local aprendeu este padrão")
                    if (blockedAuthor != null) append(" e bloqueou $blockedAuthor")
                    append(" (${updated.aiExamples} exemplos).")
                }
            } else {
                "Corrigido! Modelo local atualizado como conteúdo real (${updated.realExamples})."
            }

            _uiState.update {
                it.copy(
                    feedbackStats = updated,
                    learningFeedback = message,
                )
            }
        }
    }

    private fun sanitizeAuthorHandle(raw: String): String? {
        val cleaned = raw.trim()
            .removePrefix("@")
            .substringBefore('?')
            .substringBefore('/')
            .substringBefore(' ')
            .lowercase()
        if (cleaned.length < 3 || cleaned.length > 36) return null
        val reserved = setOf(
            "home", "explore", "reels", "reel", "shorts", "watch", "feed", "search",
            "direct", "messages", "notifications", "settings", "login", "signup",
            "accounts", "stories", "share", "hashtag", "profile", "about", "privacy",
            "patrocinado", "sponsored", "publicidade", "youtube", "instagram", "tiktok", "facebook",
        )
        if (cleaned in reserved) return null
        return if (cleaned.matches(Regex("[a-z0-9._-]+"))) cleaned else null
    }

    fun refreshRemoteRules(silent: Boolean = false) {
        if (_uiState.value.isSyncingRules) return
        val url = _uiState.value.settings.remoteRulesUrl
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isSyncingRules = true,
                    rulesFeedback = if (silent) it.rulesFeedback else null,
                )
            }
            val result = rulesService.fetchRemoteRules(url)
            _uiState.update {
                it.copy(
                    rules = result.rules,
                    isSyncingRules = false,
                    rulesFeedback = when {
                        result.succeededRemote -> "Regras atualizadas (v${result.rules.version})"
                        silent -> null
                        else -> result.errorMessage
                    },
                )
            }
        }
    }

    fun updateRemoteRulesUrl(url: String) {
        val trimmed = url.trim()
        if (!trimmed.startsWith("https://")) return
        repository.setRemoteRulesUrl(trimmed)
        _uiState.update { it.copy(settings = it.settings.copy(remoteRulesUrl = trimmed)) }
    }

    suspend fun classifyImageOnDevice(imageUrl: String): AiClassificationResult? {
        if (!_uiState.value.settings.localAiEnabled) return null
        return localAiDetector.classifyImage(imageUrl)
    }

    suspend fun classifyVideoFrameOnDevice(dataUrl: String): AiClassificationResult? {
        if (!_uiState.value.settings.localAiEnabled) return null
        return localAiDetector.classifyImageBase64(dataUrl)
    }

    fun addBlacklistProfile(rawInput: String): Boolean {
        val cleaned = rawInput.trim().removePrefix("@").lowercase()
        if (cleaned.length < 2) return false
        val current = _uiState.value.settings.blacklistedProfiles
        if (current.any { it.equals(cleaned, ignoreCase = true) }) return false
        val updated = (current + cleaned).sorted()
        repository.saveBlacklist(updated)
        _uiState.update { it.copy(settings = it.settings.copy(blacklistedProfiles = updated)) }
        return true
    }

    fun removeBlacklistProfile(profile: String) {
        val updated = _uiState.value.settings.blacklistedProfiles.filterNot {
            it.equals(profile, ignoreCase = true)
        }
        repository.saveBlacklist(updated)
        _uiState.update { it.copy(settings = it.settings.copy(blacklistedProfiles = updated)) }
    }

    fun checkForUpdates(silent: Boolean = false) {
        if (_uiState.value.updateState is UpdateCheckState.Checking) return
        viewModelScope.launch {
            if (!silent) {
                _uiState.update { it.copy(updateState = UpdateCheckState.Checking) }
            }
            val result = appUpdateService.checkLatestRelease()
            _uiState.update { current ->
                current.copy(
                    updateState = when {
                        silent && result is UpdateCheckState.Error -> current.updateState
                        silent && result is UpdateCheckState.UpToDate -> UpdateCheckState.Idle
                        else -> result
                    },
                )
            }
        }
    }

    fun dislikeVideoTopic(
        topics: List<String>,
        author: String?,
        networkName: String,
    ) {
        val current = _uiState.value.settings.dislikedTopics.toMutableList()
        val addedLabels = mutableListOf<String>()
        for (raw in topics) {
            val cleaned = sanitizeDislikedTopic(raw) ?: continue
            if (current.none { it.equals(cleaned, ignoreCase = true) }) {
                current.add(cleaned)
                addedLabels.add(cleaned)
            }
        }
        val sorted = current.sorted()
        if (addedLabels.isNotEmpty()) {
            repository.saveDislikedTopics(sorted)
            _uiState.update { it.copy(settings = it.settings.copy(dislikedTopics = sorted)) }
        }

        val cleanAuthor = author?.let { sanitizeAuthorHandle(it) }
        val addedAuthor = if (addedLabels.isEmpty() && cleanAuthor != null) {
            if (addBlacklistProfile(cleanAuthor)) "@$cleanAuthor" else null
        } else {
            null
        }

        recordBlockedEvent(
            count = 1,
            ruleCode = BlockRuleType.DISLIKED_TOPIC.code,
            reason = when {
                addedLabels.isNotEmpty() -> addedLabels.take(2).joinToString(", ")
                addedAuthor != null -> "Canal $addedAuthor ocultado"
                else -> "Vídeo pulado (Não quero)"
            },
            networkName = networkName,
        )

        viewModelScope.launch {
            try {
                communityAiRepository.recordLocalBlockAndSync(
                    author = cleanAuthor ?: author.orEmpty(),
                    topics = addedLabels.ifEmpty { topics },
                    imageUrl = "",
                    networkName = networkName,
                )
            } catch (_: Exception) {}
        }

        val message = when {
            addedLabels.isNotEmpty() -> "Não mostraremos mais vídeos de: ${addedLabels.take(2).joinToString(", ")}"
            addedAuthor != null -> "Não mostraremos mais vídeos de $addedAuthor"
            else -> "Vídeo pulado • vamos evitar conteúdo parecido."
        }
        _uiState.update { it.copy(learningFeedback = message) }
    }

    fun addDislikedTopic(rawInput: String): Boolean {
        val cleaned = sanitizeDislikedTopic(rawInput) ?: return false
        val current = _uiState.value.settings.dislikedTopics
        if (current.any { it.equals(cleaned, ignoreCase = true) }) return false
        val updated = (current + cleaned).sorted()
        repository.saveDislikedTopics(updated)
        _uiState.update { it.copy(settings = it.settings.copy(dislikedTopics = updated)) }
        return true
    }

    fun removeDislikedTopic(topic: String) {
        val updated = _uiState.value.settings.dislikedTopics.filterNot {
            it.equals(topic, ignoreCase = true)
        }
        repository.saveDislikedTopics(updated)
        _uiState.update { it.copy(settings = it.settings.copy(dislikedTopics = updated)) }
    }

    fun clearDislikedTopics() {
        repository.saveDislikedTopics(emptyList())
        _uiState.update { it.copy(settings = it.settings.copy(dislikedTopics = emptyList())) }
    }

    private fun sanitizeDislikedTopic(raw: String): String? {
        val trimmed = raw.trim().lowercase()
            .replace(Regex("[^a-z0-9áàâãéêíóôõúç#_-]"), "")
        val bare = trimmed.removePrefix("#")
        if (bare.length < 3 || bare.length > 28) return null
        return trimmed
    }

    fun resetBlacklistDefaults() {
        val sorted = DEFAULT_BLACKLIST.sorted()
        repository.saveBlacklist(sorted)
        _uiState.update { it.copy(settings = it.settings.copy(blacklistedProfiles = sorted)) }
    }

    fun openNetwork(network: SocialNetwork) {
        _uiState.update {
            it.copy(
                destination = AppDestination.Browser(network),
                sessionBlockedCount = 0,
            )
        }
    }

    fun openBlacklist() {
        _uiState.update { it.copy(destination = AppDestination.Blacklist) }
    }

    fun navigateHome() {
        _uiState.update { it.copy(destination = AppDestination.Dashboard) }
    }

    fun resetSessionCount() {
        _uiState.update { it.copy(sessionBlockedCount = 0) }
    }

    fun recordBlockedEvent(
        count: Int,
        ruleCode: String?,
        reason: String?,
        networkName: String,
    ) {
        val safeCount = count.coerceIn(1, 25)
        val rule = BlockRuleType.fromCode(ruleCode)
        val updatedStats = repository.recordBlocked(safeCount, rule)
        val newEvent = BlockedEvent(
            id = eventIdCounter.getAndIncrement(),
            rule = rule,
            reason = reason?.take(48).orEmpty().ifBlank { rule.labelPt },
            networkName = networkName,
            timestampMs = System.currentTimeMillis(),
        )
        _uiState.update {
            it.copy(
                stats = updatedStats,
                sessionBlockedCount = it.sessionBlockedCount + safeCount,
                recentEvents = (listOf(newEvent) + it.recentEvents).take(8),
            )
        }
    }

    fun resetAllStats() {
        val cleared = repository.resetStats()
        _uiState.update {
            it.copy(
                stats = cleared,
                sessionBlockedCount = 0,
                recentEvents = emptyList(),
            )
        }
    }

    override fun onCleared() {
        downloadJob?.cancel()
        localAiDetector.unloadSession()
        super.onCleared()
    }
}
