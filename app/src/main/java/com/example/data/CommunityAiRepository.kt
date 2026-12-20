package com.example.data

import android.content.Context
import android.util.Log
import com.example.data.local.BlockedEntry
import com.example.data.local.ShieldLocalDatabase
import com.google.firebase.Firebase
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.firestore
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.tasks.await

data class CommunityAiReport(
    val id: String = "",
    val userId: String = "",
    val author: String = "",
    val topics: List<String> = emptyList(),
    val imageUrl: String = "",
    val networkName: String = "",
    val timestampMs: Long = System.currentTimeMillis(),
)

class CommunityAiRepository(private val context: Context) {

    private val localDb by lazy {
        ShieldLocalDatabase.getInstance(context)
    }

    private val localDao get() = localDb.blockedEntryDao()

    private fun getDbSafe(): FirebaseFirestore? {
        // 1. Tenta conectar no banco padrão (default) do Firestore do projeto Firebase
        return try {
            Firebase.firestore
        } catch (e1: Exception) {
            Log.w("CommunityAiRepository", "Default Firestore not ready: ${e1.message}")
            try {
                val dbId = runCatching { context.getString(com.example.R.string.firestore_database_id) }.getOrNull()
                if (!dbId.isNullOrBlank() && dbId != "(default)") {
                    FirebaseFirestore.getInstance(dbId)
                } else null
            } catch (e2: Exception) {
                Log.w("CommunityAiRepository", "Named Firestore not ready: ${e2.message}")
                null
            }
        }
    }

    suspend fun getLocalProfiles(): List<String> = try {
        localDao.getAllProfiles()
    } catch (e: Exception) {
        Log.w("CommunityAiRepository", "Could not get local profiles: ${e.message}")
        emptyList()
    }

    suspend fun getLocalTopics(): List<String> = try {
        localDao.getAllTopics()
    } catch (e: Exception) {
        Log.w("CommunityAiRepository", "Could not get local topics: ${e.message}")
        emptyList()
    }

    fun observeLocalEntriesFlow(): Flow<List<BlockedEntry>> = flow {
        try {
            localDao.getAllEntriesFlow().collect { emit(it) }
        } catch (e: Exception) {
            Log.w("CommunityAiRepository", "Local entries flow caught: ${e.message}")
            emit(emptyList())
        }
    }

    fun getLocalEntriesCountFlow(): Flow<Int> = flow {
        try {
            localDao.getCountFlow().collect { emit(it) }
        } catch (e: Exception) {
            Log.w("CommunityAiRepository", "Local count flow caught: ${e.message}")
            emit(0)
        }
    }

    suspend fun recordLocalBlockAndSync(
        author: String,
        topics: List<String>,
        imageUrl: String = "",
        networkName: String = "",
    ) {
        val cleanAuthor = author.trim().removePrefix("@").lowercase()
        val cleanTopics = topics.map { it.trim().lowercase() }.filter { it.isNotBlank() }

        // 1. Salva imediatamente no banco local do cliente a 0ms (totalmente offline e instantâneo)
        try {
            if (cleanAuthor.isNotBlank()) {
                localDao.upsertEntry(
                    BlockedEntry(
                        id = "profile:$cleanAuthor",
                        type = "PROFILE",
                        value = cleanAuthor,
                        source = "LOCAL",
                    ),
                )
            }
            for (topic in cleanTopics) {
                localDao.upsertEntry(
                    BlockedEntry(
                        id = "topic:$topic",
                        type = "TOPIC",
                        value = topic,
                        source = "LOCAL",
                    ),
                )
            }
        } catch (e: Exception) {
            Log.w("CommunityAiRepository", "Failed to save block locally: ${e.message}")
        }

        // 2. Sincroniza em segundo plano com a nuvem Firestore sem bloquear a interface
        if (cleanAuthor.isNotBlank() || cleanTopics.isNotEmpty()) {
            val data = hashMapOf(
                "userId" to "community_user",
                "author" to cleanAuthor,
                "topics" to cleanTopics,
                "imageUrl" to imageUrl,
                "networkName" to networkName,
                "timestamp" to FieldValue.serverTimestamp(),
                "timestampMs" to System.currentTimeMillis(),
            )
            try {
                val db = getDbSafe()
                if (db != null) {
                    db.collection("community_reports").add(data).await()
                    Log.d("CommunityAiRepository", "Report synced to Firestore successfully")
                }
            } catch (e: Exception) {
                Log.w("CommunityAiRepository", "Cloud sync skipped: ${e.message}")
            }
        }
    }

    suspend fun syncIncrementalFromCloud(reports: List<CommunityAiReport>): Int = try {
        if (reports.isEmpty()) 0 else {
            val existingIds = localDao.getAllIds().toSet()
            val missingEntries = mutableListOf<BlockedEntry>()

            for (report in reports) {
                val author = report.author.trim().removePrefix("@").lowercase()
                if (author.isNotBlank()) {
                    val profileId = "profile:$author"
                    if (!existingIds.contains(profileId)) {
                        missingEntries.add(
                            BlockedEntry(
                                id = profileId,
                                type = "PROFILE",
                                value = author,
                                source = "COMMUNITY",
                                timestampMs = report.timestampMs,
                            ),
                        )
                    }
                }
                for (topic in report.topics) {
                    val cleanTopic = topic.trim().lowercase()
                    if (cleanTopic.isNotBlank()) {
                        val topicId = "topic:$cleanTopic"
                        if (!existingIds.contains(topicId)) {
                            missingEntries.add(
                                BlockedEntry(
                                    id = topicId,
                                    type = "TOPIC",
                                    value = cleanTopic,
                                    source = "COMMUNITY",
                                    timestampMs = report.timestampMs,
                                ),
                            )
                        }
                    }
                }
            }

            if (missingEntries.isNotEmpty()) {
                localDao.insertAllIfMissing(missingEntries)
                Log.d("CommunityAiRepository", "Incremental sync inserted ${missingEntries.size} new blocked items locally")
            }
            missingEntries.size
        }
    } catch (e: Exception) {
        Log.w("CommunityAiRepository", "Incremental cloud sync error: ${e.message}")
        0
    }

    fun observeCommunityReports(): Flow<List<CommunityAiReport>> = callbackFlow {
        var registration: ListenerRegistration? = null
        try {
            val db = getDbSafe()
            if (db != null) {
                registration = db.collection("community_reports")
                    .limit(250)
                    .addSnapshotListener { snapshot, error ->
                        if (error != null) {
                            Log.w("CommunityAiRepository", "Cloud snapshot listener error: ${error.message}")
                            return@addSnapshotListener
                        }
                        if (snapshot != null) {
                            trySend(parseReports(snapshot.documents))
                        }
                    }
            }
        } catch (e: Exception) {
            Log.w("CommunityAiRepository", "Error setting up cloud listener: ${e.message}")
        }

        awaitClose {
            try {
                registration?.remove()
            } catch (_: Exception) {}
        }
    }

    private fun parseReports(docs: List<DocumentSnapshot>): List<CommunityAiReport> {
        return docs.mapNotNull { doc ->
            try {
                val author = (doc.getString("author") ?: "").trim().removePrefix("@").lowercase()
                @Suppress("UNCHECKED_CAST")
                val topics = (doc.get("topics") as? List<String>) ?: emptyList()
                val imageUrl = doc.getString("imageUrl") ?: ""
                val networkName = doc.getString("networkName") ?: ""
                val ts = doc.getLong("timestampMs") ?: System.currentTimeMillis()
                CommunityAiReport(
                    id = doc.id,
                    author = author,
                    topics = topics,
                    imageUrl = imageUrl,
                    networkName = networkName,
                    timestampMs = ts,
                )
            } catch (_: Exception) {
                null
            }
        }
    }
}
