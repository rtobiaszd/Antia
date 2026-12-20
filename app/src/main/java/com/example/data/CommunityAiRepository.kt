package com.example.data

import android.content.Context
import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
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
    val timestamp: com.google.firebase.Timestamp? = null,
)

class CommunityAiRepository(private val context: Context) {
    private val db: FirebaseFirestore by lazy {
        val dbId = context.getString(com.example.R.string.firestore_database_id)
        FirebaseFirestore.getInstance(dbId)
    }

    suspend fun reportAiContent(
        author: String,
        topics: List<String>,
        imageUrl: String,
        networkName: String,
    ) {
        try {
            val user = Firebase.auth.currentUser
            val uid = user?.uid ?: "anonymous"
            val data = hashMapOf(
                "userId" to uid,
                "author" to author.trim().lowercase(),
                "topics" to topics.map { it.trim().lowercase() },
                "imageUrl" to imageUrl,
                "networkName" to networkName,
                "timestamp" to FieldValue.serverTimestamp(),
            )
            db.collection("community_reports").add(data).await()
        } catch (e: Exception) {
            Log.e("CommunityAiRepository", "Error reporting AI content to Firestore", e)
        }
    }

    fun observeCommunityReports(): Flow<List<CommunityAiReport>> = callbackFlow {
        val listener = db.collection("community_reports")
            .orderBy("timestamp", Query.Direction.DESCENDING)
            .limit(100)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    return@addSnapshotListener
                }
                val reports = snapshot?.documents?.mapNotNull { doc ->
                    try {
                        val report = doc.toObject(CommunityAiReport::class.java)
                        report?.copy(id = doc.id)
                    } catch (_: Exception) {
                        null
                    }
                } ?: emptyList()
                trySend(reports)
            }
        awaitClose { listener.remove() }
    }
}
