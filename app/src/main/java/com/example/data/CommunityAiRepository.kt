package com.example.data

import android.content.Context
import android.util.Log
import com.example.data.local.BlockedEntry
import com.example.data.local.ShieldLocalDatabase
import com.google.firebase.Firebase
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.firestore
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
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

    private val localDb = ShieldLocalDatabase.getInstance(context)
    val localDao = localDb.blockedEntryDao()

    private fun getDb(): FirebaseFirestore {
        val dbId = runCatching { context.getString(com.example.R.string.firestore_database_id) }.getOrNull()
        return if (!dbId.isNullOrBlank() && dbId != "(default)") {
            try {
                FirebaseFirestore.getInstance(dbId)
            } catch (e: Exception) {
                Log.w("CommunityAiRepository", "Fallback to default Firestore: ${e.message}")
                Firebase.firestore
            }
        } else {
            Firebase.firestore
        }
    }

    suspend fun getLocalProfiles(): List<String> = localDao.getAllProfiles()

    suspend fun getLocalTopics(): List<String> = localDao.getAllTopics()

    fun observeLocalEntriesFlow(): Flow<List<BlockedEntry>> = localDao.getAllEntriesFlow()

    fun getLocalEntriesCountFlow(): Flow<Int> = localDao.getCountFlow()

    suspend fun recordLocalBlockAndSync(
        author: String,
        topics: List<String>,
        imageUrl: String = "",
        networkName: String = "",
    ) {
        val cleanAuthor = author.trim().removePrefix("@").lowercase()
        val cleanTopics = topics.map { it.trim().lowercase() }.filter { it.isNotBlank() }

        // 1. Salva imediatamente no banco de dados local cópia do cliente (busca instantânea a 0ms)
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

        // 2. Sincroniza em segundo plano com a nuvem Firestore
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
                getDb().collection("community_reports").add(data).await()
                Log.d("CommunityAiRepository", "User block synced to primary Firestore")
            } catch (e: Exception) {
                Log.w("CommunityAiRepository", "Primary sync failed, trying fallback: ${e.message}")
                try {
                    Firebase.firestore.collection("community_reports").add(data).await()
                    Log.d("CommunityAiRepository", "User block synced to fallback Firestore")
                } catch (e2: Exception) {
                    Log.e("CommunityAiRepository", "Could not sync block to Firestore", e2)
                }
            }
        }
    }

    suspend fun syncIncrementalFromCloud(reports: List<CommunityAiReport>): Int {
        if (reports.isEmpty()) return 0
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
        return missingEntries.size
    }

    fun observeCommunityReports(): Flow<List<CommunityAiReport>> = callbackFlow {
        var activeDb = getDb()
        var registration = try {
            activeDb.collection("community_reports")
                .limit(250)
                .addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        Log.w("CommunityAiRepository", "Primary db listener error: ${error.message}")
                        if (activeDb != Firebase.firestore) {
                            try {
                                activeDb = Firebase.firestore
                                activeDb.collection("community_reports")
                                    .limit(250)
                                    .addSnapshotListener { fbSnap, fbErr ->
                                        if (fbErr == null && fbSnap != null) {
                                            trySend(parseReports(fbSnap.documents))
                                        }
                                    }
                            } catch (_: Exception) {}
                        }
                        return@addSnapshotListener
                    }
                    if (snapshot != null) {
                        trySend(parseReports(snapshot.documents))
                    }
                }
        } catch (e: Exception) {
            Log.e("CommunityAiRepository", "Error setting up cloud listener", e)
            null
        }

        awaitClose { registration?.remove() }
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
