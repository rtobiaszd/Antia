package com.example.services

import android.content.Context
import com.example.model.DEFAULT_AI_HASHTAGS
import com.example.model.DEFAULT_AI_LABELS
import com.example.model.DEFAULT_BLACKLIST
import com.example.model.DEFAULT_SELECTORS
import com.example.model.RemoteRules
import com.example.model.RulesSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

data class RulesSyncResult(
    val rules: RemoteRules,
    val succeededRemote: Boolean,
    val errorMessage: String? = null,
)

/**
 * Gerenciador de regras zero-cost:
 * - Tenta baixar rules.json remoto (GitHub Pages / Gist / raw)
 * - Salva em cache local (filesDir/ai_shield_rules.json)
 * - Usa cache local ou regras embutidas quando offline
 */
class RulesService(context: Context) {

    private val cacheFile = File(context.applicationContext.filesDir, CACHE_FILE_NAME)

    fun loadCachedOrDefaultRules(): RemoteRules {
        if (cacheFile.exists()) {
            try {
                val parsed = parseRulesJson(cacheFile.readText(), RulesSource.CACHE)
                if (parsed != null) return parsed
            } catch (_: Exception) {
                // Fallback seguro para embutidas
            }
        }
        return RemoteRules(
            version = 1,
            source = RulesSource.BUILTIN,
            updatedAtMs = 0L,
            aiLabels = DEFAULT_AI_LABELS,
            blockedProfiles = DEFAULT_BLACKLIST,
            aiHashtags = DEFAULT_AI_HASHTAGS,
            selectors = DEFAULT_SELECTORS,
        )
    }

    suspend fun fetchRemoteRules(remoteUrl: String): RulesSyncResult = withContext(Dispatchers.IO) {
        val trimmed = remoteUrl.trim()
        if (trimmed.isEmpty()) {
            return@withContext RulesSyncResult(
                rules = loadCachedOrDefaultRules(),
                succeededRemote = false,
                errorMessage = "Usando regras embutidas offline. Configure uma URL HTTPS se desejar sincronizar.",
            )
        }
        if (!trimmed.startsWith("https://")) {
            return@withContext RulesSyncResult(
                rules = loadCachedOrDefaultRules(),
                succeededRemote = false,
                errorMessage = "Use uma URL HTTPS válida para rules.json.",
            )
        }

        var connection: HttpURLConnection? = null
        try {
            connection = (URL(trimmed).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8_000
                readTimeout = 8_000
                requestMethod = "GET"
                setRequestProperty("Accept", "application/json")
            }

            val code = connection.responseCode
            if (code !in 200..299) {
                return@withContext RulesSyncResult(
                    rules = loadCachedOrDefaultRules(),
                    succeededRemote = false,
                    errorMessage = "HTTP $code ao buscar regras remotas. Mantendo cache local.",
                )
            }

            val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                reader.readText()
            }
            if (body.length > MAX_RULES_BYTES) {
                return@withContext RulesSyncResult(
                    rules = loadCachedOrDefaultRules(),
                    succeededRemote = false,
                    errorMessage = "Arquivo rules.json excede o limite de segurança.",
                )
            }

            val parsed = parseRulesJson(body, RulesSource.REMOTE)
                ?: return@withContext RulesSyncResult(
                    rules = loadCachedOrDefaultRules(),
                    succeededRemote = false,
                    errorMessage = "Formato inválido em rules.json. Mantendo cache local.",
                )

            cacheFile.writeText(body)
            RulesSyncResult(
                rules = parsed,
                succeededRemote = true,
            )
        } catch (e: Exception) {
            RulesSyncResult(
                rules = loadCachedOrDefaultRules(),
                succeededRemote = false,
                errorMessage = "Sem conexão com rules.json (${e.javaClass.simpleName}). Usando regras locais.",
            )
        } finally {
            connection?.disconnect()
        }
    }

    private fun parseRulesJson(raw: String, source: RulesSource): RemoteRules? {
        return try {
            val json = JSONObject(raw)
            val labels = json.optJSONArray("aiLabels")?.toLowerList()
                ?.takeIf { it.isNotEmpty() } ?: DEFAULT_AI_LABELS
            val profiles = json.optJSONArray("blockedProfiles")
                ?.toLowerList()
                ?.map { it.removePrefix("@") }
                ?.filter { it.isNotEmpty() }
                ?.takeIf { it.isNotEmpty() } ?: DEFAULT_BLACKLIST
            val hashtags = json.optJSONArray("aiHashtags")?.toLowerList()
                ?.takeIf { it.isNotEmpty() } ?: DEFAULT_AI_HASHTAGS

            val selectorsObj = json.optJSONObject("selectors")
            val selectorsMap = if (selectorsObj != null) {
                buildMap<String, List<String>> {
                    putAll(DEFAULT_SELECTORS)
                    val keys = selectorsObj.keys()
                    while (keys.hasNext()) {
                        val key = keys.next().lowercase()
                        val list = selectorsObj.optJSONArray(key)?.toCleanList()
                        if (!list.isNullOrEmpty()) {
                            put(key, list)
                        }
                    }
                }
            } else {
                DEFAULT_SELECTORS
            }

            RemoteRules(
                version = json.optInt("version", 1),
                source = source,
                updatedAtMs = System.currentTimeMillis(),
                aiLabels = labels,
                blockedProfiles = profiles,
                aiHashtags = hashtags,
                selectors = selectorsMap,
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun JSONArray.toLowerList(): List<String> = buildList {
        for (i in 0 until length()) {
            val item = optString(i).trim().lowercase()
            if (item.isNotEmpty()) add(item)
        }
    }

    private fun JSONArray.toCleanList(): List<String> = buildList {
        for (i in 0 until length()) {
            val item = optString(i).trim()
            if (item.isNotEmpty()) add(item)
        }
    }

    companion object {
        private const val CACHE_FILE_NAME = "ai_shield_rules.json"
        private const val MAX_RULES_BYTES = 512 * 1024
    }
}
