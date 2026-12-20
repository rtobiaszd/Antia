package com.example.model

import androidx.compose.ui.graphics.Color
import com.example.ui.theme.BrandFacebook
import com.example.ui.theme.BrandInstagram
import com.example.ui.theme.BrandLab
import com.example.ui.theme.BrandTikTok
import com.example.ui.theme.BrandX
import com.example.ui.theme.BrandYouTube

enum class SocialNetwork(
    val id: String,
    val displayName: String,
    val domainLabel: String,
    val url: String,
    val accentColor: Color,
    val shortCode: String,
    val defaultStatusBarColor: Long = 0xFF0B0F14,
    val defaultLightStatusIcons: Boolean = false,
    val isOfflineLab: Boolean = false,
    val nativePackages: List<String> = emptyList(),
) {
    INSTAGRAM(
        id = "instagram",
        displayName = "Instagram",
        domainLabel = "instagram.com",
        url = "https://www.instagram.com",
        accentColor = BrandInstagram,
        shortCode = "IG",
        defaultStatusBarColor = 0xFF000000,
        defaultLightStatusIcons = false,
        nativePackages = listOf("com.instagram.android"),
    ),
    YOUTUBE(
        id = "youtube",
        displayName = "YouTube",
        domainLabel = "youtube.com",
        url = "https://m.youtube.com",
        accentColor = BrandYouTube,
        shortCode = "YT",
        defaultStatusBarColor = 0xFF0F0F0F,
        defaultLightStatusIcons = false,
        nativePackages = listOf("com.google.android.youtube"),
    ),
    FACEBOOK(
        id = "facebook",
        displayName = "Facebook",
        domainLabel = "facebook.com",
        url = "https://m.facebook.com",
        accentColor = BrandFacebook,
        shortCode = "FB",
        defaultStatusBarColor = 0xFF18191A,
        defaultLightStatusIcons = false,
        nativePackages = listOf("com.facebook.katana", "com.facebook.lite"),
    ),
    X_TWITTER(
        id = "x",
        displayName = "X / Twitter",
        domainLabel = "x.com",
        url = "https://x.com",
        accentColor = BrandX,
        shortCode = "X",
        defaultStatusBarColor = 0xFF000000,
        defaultLightStatusIcons = false,
        nativePackages = listOf("com.twitter.android"),
    ),
    TIKTOK(
        id = "tiktok",
        displayName = "TikTok",
        domainLabel = "tiktok.com",
        url = "https://www.tiktok.com",
        accentColor = BrandTikTok,
        shortCode = "TT",
        defaultStatusBarColor = 0xFF000000,
        defaultLightStatusIcons = false,
        nativePackages = listOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill"),
    ),
    SIMULATOR(
        id = "simulator",
        displayName = "Simulador Anti-IA",
        domainLabel = "lab.local",
        url = "about:blank",
        accentColor = BrandLab,
        shortCode = "LAB",
        defaultStatusBarColor = 0xFF0B0F14,
        defaultLightStatusIcons = false,
        isOfflineLab = true,
        nativePackages = emptyList(),
    );

    val deepLinkUri: String
        get() = "aishield://clone/$id"

    companion object {
        fun fromDeepLinkId(rawId: String?): SocialNetwork? {
            if (rawId.isNullOrBlank()) return null
            val cleaned = rawId.trim().trim('/').lowercase()
            return entries.firstOrNull {
                it.id == cleaned || (cleaned == "twitter" && it == X_TWITTER)
            }
        }
    }
}

enum class BlockRuleType(val code: String, val labelPt: String) {
    NATIVE_LABEL("LABEL", "Etiqueta Nativa"),
    BLACKLIST("BLACKLIST", "Lista Negra"),
    HEURISTIC("HEURISTIC", "Heurística"),
    ONNX_VISUAL("ONNX", "IA Local"),
    AD("AD", "Anúncio / Publi"),
    DISLIKED_TOPIC("DISLIKE", "Não Quero"),
    UNKNOWN("UNKNOWN", "Filtro IA");

    companion object {
        fun fromCode(code: String?): BlockRuleType =
            entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: UNKNOWN
    }
}

data class BlockedEvent(
    val id: Long,
    val rule: BlockRuleType,
    val reason: String,
    val networkName: String,
    val timestampMs: Long,
)

data class ShieldStats(
    val blockedToday: Int = 0,
    val blockedTotal: Int = 0,
    val blockedByLabel: Int = 0,
    val blockedByBlacklist: Int = 0,
    val blockedByHeuristic: Int = 0,
    val blockedByOnnx: Int = 0,
    val blockedByAd: Int = 0,
    val lastResetDate: String = "",
)

enum class LaunchMode(val id: String) {
    PWA("pwa"),
    NATIVE("native");

    companion object {
        fun fromId(raw: String?): LaunchMode =
            entries.firstOrNull { it.id.equals(raw, ignoreCase = true) } ?: PWA
    }
}

data class ShieldSettings(
    val isShieldActive: Boolean = true,
    val hideCompletely: Boolean = true,
    val blockKnownSpamProfiles: Boolean = true,
    val blockAdsEnabled: Boolean = true,
    val localAiEnabled: Boolean = true,
    val preferredLaunchMode: LaunchMode = LaunchMode.PWA,
    val onnxModelUrl: String = DEFAULT_ONNX_MODEL_URL,
    val remoteRulesUrl: String = DEFAULT_REMOTE_RULES_URL,
    val blacklistedProfiles: List<String> = DEFAULT_BLACKLIST,
    val dislikedTopics: List<String> = emptyList(),
)

data class RemoteRules(
    val version: Int = 1,
    val source: RulesSource = RulesSource.BUILTIN,
    val updatedAtMs: Long = 0L,
    val aiLabels: List<String> = DEFAULT_AI_LABELS,
    val blockedProfiles: List<String> = DEFAULT_BLACKLIST,
    val aiHashtags: List<String> = DEFAULT_AI_HASHTAGS,
    val selectors: Map<String, List<String>> = DEFAULT_SELECTORS,
)

enum class RulesSource(val labelPt: String) {
    REMOTE("Remotas"),
    CACHE("Cache local"),
    BUILTIN("Padrão offline"),
}

sealed interface ModelDownloadState {
    data object NotDownloaded : ModelDownloadState
    data class Downloading(
        val progressPercent: Int,
        val bytesDownloaded: Long,
        val totalBytes: Long,
    ) : ModelDownloadState
    data class Ready(
        val sizeBytes: Long,
        val isSessionLoaded: Boolean,
        val isEmbedded: Boolean = false,
    ) : ModelDownloadState
    data class Error(val message: String) : ModelDownloadState
}

sealed interface UpdateCheckState {
    data object Idle : UpdateCheckState
    data object Checking : UpdateCheckState
    data class UpToDate(val currentVersion: String) : UpdateCheckState
    data class Available(
        val latestTag: String,
        val releaseName: String,
        val notes: String,
        val downloadUrl: String,
        val releasePageUrl: String,
        val sizeBytes: Long,
    ) : UpdateCheckState
    data class Error(val message: String) : UpdateCheckState
}

sealed interface AppDestination {
    data object Dashboard : AppDestination
    data class Browser(val network: SocialNetwork) : AppDestination
    data object Blacklist : AppDestination
}

const val GITHUB_RELEASES_API_URL =
    "https://api.github.com/repos/rtobiaszd/Antia/releases/latest"
const val GITHUB_RELEASES_PAGE_URL =
    "https://github.com/rtobiaszd/Antia/releases"

const val DEFAULT_REMOTE_RULES_URL = ""

const val OLD_DEAD_RULES_URL =
    "https://raw.githubusercontent.com/ai-shield-community/rules/main/rules.json"

const val OLD_DEAD_ONNX_MODEL_URL =
    "https://huggingface.co/onnx-community/ai-vs-real-mobilenet/resolve/main/model_quantized.onnx"

const val DEFAULT_ONNX_MODEL_URL =
    "https://huggingface.co/onnx-community/ai-image-detect-distilled-ONNX/resolve/main/onnx/model.onnx"

const val ALT_ONNX_MODEL_URL =
    "https://huggingface.co/onnx-community/ai-image-detection-ONNX/resolve/main/onnx/model_quantized.onnx"

val DEFAULT_AI_LABELS: List<String> = listOf(
    "feito com ia",
    "feito por ia",
    "gerado por ia",
    "gerado com ia",
    "criado com ia",
    "criado por ia",
    "criado por inteligência artificial",
    "gerado por inteligência artificial",
    "feito com inteligência artificial",
    "vídeo de ia",
    "video de ia",
    "voz de ia",
    "narrado por ia",
    "avatar de ia",
    "música de ia",
    "musica de ia",
    "música gerada por ia",
    "informações de ia",
    "informacoes de ia",
    "rotulado como ia",
    "conteúdo alterado ou sintético",
    "conteudo alterado ou sintetico",
    "conteúdo sintético",
    "conteudo sintetico",
    "mídia sintética",
    "midia sintetica",
    "made with ai",
    "ai info",
    "ai-generated",
    "ai generated",
    "generated by ai",
    "created with ai",
    "created by ai",
    "altered or synthetic content",
    "synthetic media",
    "synthetic content",
    "labeled as ai",
    "ai voice",
    "ai avatar",
    "ai slop",
    "imagens geradas por ia",
    "vídeo gerado por ia",
    "video gerado por ia",
    "deepfake",
)

val DEFAULT_AI_HASHTAGS: List<String> = listOf(
    "#aiart",
    "#aiartwork",
    "#aigenerated",
    "#ai generated",
    "#aiartist",
    "#midjourney",
    "#midjourneyart",
    "#sora",
    "#sora2",
    "#soraai",
    "#veo",
    "#veo2",
    "#veo3",
    "#googleveo",
    "#kling",
    "#klingai",
    "#hailuo",
    "#hailuoai",
    "#minimaxai",
    "#lumaai",
    "#lumadreammachine",
    "#stablediffusion",
    "#comfyui",
    "#dalle",
    "#dalle3",
    "#runwayml",
    "#runwaygen3",
    "#runwaygen4",
    "#pikalabs",
    "#pikaart",
    "#fluxai",
    "#flux1",
    "#sunoai",
    "#udioai",
    "#elevenlabs",
    "#heygen",
    "#feitocomia",
    "#feitoporia",
    "#geradoporia",
    "#criadocomia",
    "#videodeia",
    "#videocomia",
    "#shortsdeia",
    "#arteia",
    "#iaart",
    "#artegenerativa",
    "#ia_generativa",
    "#iagenerativa",
    "#inteligenciaartificial",
    "#promptart",
    "#aiinfluencer",
    "#aivideo",
    "#aishorts",
    "#aislop",
    "#reelaigenerated",
    "#aihumor",
    "#aistory",
    "#aianimation",
    "#animacaodeia",
    "#historiadeia",
    "#curiosidadesia",
    "#feitoia",
)

val DEFAULT_SELECTORS: Map<String, List<String>> = mapOf(
    "instagram" to listOf(
        "article",
        "div[role=\"presentation\"] article",
        "main article",
        "div[role=\"dialog\"] article",
    ),
    "x" to listOf(
        "article[data-testid=\"tweet\"]",
        "div[data-testid=\"cellInnerDiv\"] article",
        "article",
    ),
    "youtube" to listOf(
        "ytm-rich-item-renderer",
        "ytm-reel-shelf-renderer",
        "ytm-video-with-context-renderer",
        "ytm-compact-video-renderer",
        "ytm-reel-item-renderer",
        "ytm-reel-video-renderer",
        "ytm-shorts-lockup-view-model",
        "ytd-rich-item-renderer",
    ),
    "facebook" to listOf(
        "[role=\"article\"]",
        "div[data-ft]",
        "div[data-mcomponent=\"MContainer\"][data-type=\"container\"]",
        "article",
    ),
    "tiktok" to listOf(
        "[data-e2e=\"recommend-list-item-container\"]",
        "[data-e2e=\"search-card-container\"]",
        "[data-e2e=\"feed-video\"]",
        "[data-e2e=\"user-post-item\"]",
        "div[class*=\"DivItemContainer\"]",
        "article",
    ),
    "default" to listOf("[data-anti-ai-post=\"true\"]", "article"),
)

val DEFAULT_BLACKLIST: List<String> = listOf(
    "midjourney",
    "aiartdaily",
    "sora.official",
    "gerador_de_ia",
    "prompts_diarios",
    "stablediffusion_bot",
    "dalle_gallery",
    "arte_sintetica",
    "runwayml_clips",
    "ia_viral_shorts",
)
