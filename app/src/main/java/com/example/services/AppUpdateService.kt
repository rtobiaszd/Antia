package com.example.services

import com.example.BuildConfig
import com.example.model.GITHUB_RELEASES_API_URL
import com.example.model.GITHUB_RELEASES_PAGE_URL
import com.example.model.UpdateCheckState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class AppUpdateService {

    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    suspend fun checkLatestRelease(): UpdateCheckState = withContext(Dispatchers.IO) {
        val currentVersion = BuildConfig.VERSION_NAME
        try {
            val request = Request.Builder()
                .url(GITHUB_RELEASES_API_URL)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "AI-Shield-Android/$currentVersion")
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext if (response.code == 404) {
                        UpdateCheckState.UpToDate(currentVersion)
                    } else {
                        UpdateCheckState.Error("Não foi possível verificar (HTTP ${response.code}).")
                    }
                }
                val body = response.body?.string().orEmpty()
                if (body.isBlank()) {
                    return@withContext UpdateCheckState.Error("Resposta vazia ao consultar releases.")
                }

                val json = JSONObject(body)
                val tagName = json.optString("tag_name").trim()
                if (tagName.isBlank()) {
                    return@withContext UpdateCheckState.UpToDate(currentVersion)
                }

                if (!isNewerVersion(remoteTag = tagName, currentVersion = currentVersion)) {
                    return@withContext UpdateCheckState.UpToDate(currentVersion)
                }

                val releaseName = json.optString("name").trim().ifBlank { "AI Shield $tagName" }
                val releasePageUrl = json.optString("html_url").trim().ifBlank { GITHUB_RELEASES_PAGE_URL }
                val rawBody = json.optString("body").trim()
                val shortNotes = rawBody
                    .lineSequence()
                    .map { it.trim() }
                    .filter { it.isNotBlank() && !it.startsWith("## ") && !it.startsWith("### ") }
                    .take(3)
                    .joinToString("\n")
                    .ifBlank { "Nova versão disponível nas Releases do GitHub." }

                var apkUrl = ""
                var apkSize = 0L
                val assets = json.optJSONArray("assets")
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val asset = assets.optJSONObject(i) ?: continue
                        val name = asset.optString("name").lowercase()
                        val url = asset.optString("browser_download_url").trim()
                        if (name.endsWith(".apk") && url.startsWith("https://")) {
                            apkUrl = url
                            apkSize = asset.optLong("size", 0L)
                            break
                        }
                    }
                }

                UpdateCheckState.Available(
                    latestTag = tagName,
                    releaseName = releaseName,
                    notes = shortNotes,
                    downloadUrl = apkUrl.ifBlank { releasePageUrl },
                    releasePageUrl = releasePageUrl,
                    sizeBytes = apkSize,
                )
            }
        } catch (e: Exception) {
            UpdateCheckState.Error("Sem conexão para verificar atualizações.")
        }
    }

    internal fun isNewerVersion(remoteTag: String, currentVersion: String): Boolean {
        val remote = parseVersionParts(remoteTag)
        val local = parseVersionParts(currentVersion)
        if (remote.isEmpty() || local.isEmpty()) return false
        val maxLen = maxOf(remote.size, local.size)
        for (i in 0 until maxLen) {
            val r = remote.getOrElse(i) { 0 }
            val l = local.getOrElse(i) { 0 }
            if (r > l) return true
            if (r < l) return false
        }
        return false
    }

    private fun parseVersionParts(raw: String): List<Int> {
        val clean = raw.trim().removePrefix("v").removePrefix("V")
            .substringBefore('-')
            .substringBefore('+')
        return clean.split('.')
            .mapNotNull { part -> part.trim().toIntOrNull() }
    }
}
