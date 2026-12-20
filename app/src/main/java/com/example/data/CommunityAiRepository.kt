package com.example.data

import android.content.Context
import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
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

    suspend fun reportAiContent(
        author: String,
        topics: List<String>,
        imageUrl: String,
        networkName: String,
    ) {
        val cleanAuthor = author.trim().removePrefix("@").lowercase()
        val cleanTopics = topics.map { it.trim().lowercase() }.filter { it.isNotBlank() }
        if (cleanAuthor.isBlank() && cleanTopics.isEmpty()) return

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
            Log.d("CommunityAiRepository", "Report registered in primary Firestore db")
        } catch (e: Exception) {
            Log.w("CommunityAiRepository", "Primary db failed, attempting fallback: ${e.message}")
            try {
                Firebase.firestore.collection("community_reports").add(data).await()
                Log.d("CommunityAiRepository", "Report registered in fallback Firestore db")
            } catch (e2: Exception) {
                Log.e("CommunityAiRepository", "Failed to write community report", e2)
            }
        }
    }

    fun observeCommunityReports(): Flow<List<CommunityAiReport>> = callbackFlow {
        var activeDb = getDb()
        var registration = try {
            activeDb.collection("community_reports")
                .limit(200)
                .addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        Log.w("CommunityAiRepository", "Primary db listener error: ${error.message}")
                        if (activeDb != Firebase.firestore) {
                            try {
                                activeDb = Firebase.firestore
                                activeDb.collection("community_reports")
                                    .limit(200)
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
            Log.e("CommunityAiRepository", "Error setting up listener", e)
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
