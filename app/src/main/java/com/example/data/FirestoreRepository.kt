package com.example.data

import android.content.Context
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.util.UUID

class FirestoreRepository(private val db: FirebaseFirestore) {

    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private val auth = Firebase.auth

    private fun requireUserId(): String {
        val uid = auth.currentUser?.uid
        if (uid.isNullOrBlank()) {
            throw IllegalStateException("Please sign in with Google before accessing cloud history.")
        }
        return uid
    }

    private fun safeId(): String = UUID.randomUUID().toString().replace("-", "").take(24)

    private fun conversationsCol(uid: String) =
        db.collection("users").document(uid).collection("conversations")

    private fun messagesCol(uid: String, conversationId: String) =
        conversationsCol(uid).document(conversationId).collection("messages")

    private fun tasksCol(uid: String) =
        db.collection("users").document(uid).collection("agentTasks")

    private fun preferencesDoc(uid: String) =
        db.collection("users").document(uid).collection("preferences").document("settings")

    fun observeConversations(): Flow<List<Conversation>> = flow {
        val uid = requireUserId()
        val path = "users/$uid/conversations"
        emitAll(
            conversationsCol(uid)
                .orderBy("updatedAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snap ->
                    snap.toObjects(Conversation::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error -> logIfSignedIn(error, uid, OperationType.LIST, path); throw error }
        )
    }

    fun observeMessages(conversationId: String): Flow<List<ChatMessage>> = flow {
        val uid = requireUserId()
        val path = "users/$uid/conversations/$conversationId/messages"
        emitAll(
            messagesCol(uid, conversationId)
                .orderBy("createdAt", Query.Direction.ASCENDING)
                .snapshots()
                .map { snap ->
                    snap.toObjects(ChatMessage::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error -> logIfSignedIn(error, uid, OperationType.LIST, path); throw error }
        )
    }

    fun observeAgentTasks(): Flow<List<AgentTask>> = flow {
        val uid = requireUserId()
        val path = "users/$uid/agentTasks"
        emitAll(
            tasksCol(uid)
                .orderBy("updatedAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snap ->
                    snap.documents.map { doc ->
                        val rawSteps = (doc.get("steps") as? List<*>)?.mapNotNull { item ->
                            val map = item as? Map<*, *> ?: return@mapNotNull null
                            AgentStep(
                                stepId = map["stepId"] as? String ?: "",
                                title = map["title"] as? String ?: "",
                                detail = map["detail"] as? String ?: "",
                                actionType = map["actionType"] as? String ?: "ANALYZE",
                                consequential = map["consequential"] as? Boolean ?: false,
                                status = map["status"] as? String ?: "PENDING",
                                result = map["result"] as? String ?: ""
                            )
                        } ?: emptyList()
                        AgentTask(
                            id = doc.id,
                            userId = doc.getString("userId") ?: "",
                            goal = doc.getString("goal") ?: "",
                            summary = doc.getString("summary") ?: "",
                            status = doc.getString("status") ?: AgentTaskStatus.PLANNED.name,
                            steps = rawSteps,
                            requiresConfirmation = doc.getBoolean("requiresConfirmation") ?: false,
                            confirmed = doc.getBoolean("confirmed") ?: false,
                            createdAt = doc.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE),
                            updatedAt = doc.getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        )
                    }
                }
                .catch { error -> logIfSignedIn(error, uid, OperationType.LIST, path); throw error }
        )
    }

    fun observePreferences(): Flow<UserPreferences?> = flow {
        val uid = requireUserId()
        val path = "users/$uid/preferences/settings"
        emitAll(
            preferencesDoc(uid)
                .snapshots()
                .map { doc ->
                    if (!doc.exists()) null
                    else doc.toObject(UserPreferences::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error -> logIfSignedIn(error, uid, OperationType.GET, path); throw error }
        )
    }

    suspend fun createConversation(
        title: String,
        provider: AiProvider,
        modelId: String,
        systemPrompt: String
    ): Result<String> {
        var path = "users/${auth.currentUser?.uid ?: "unauthenticated"}/conversations"
        return try {
            val uid = requireUserId()
            val id = safeId()
            val docRef = conversationsCol(uid).document(id)
            path = docRef.path
            val payload = mapOf(
                "userId" to uid,
                "title" to title.trim().ifBlank { "New Chat" }.take(160),
                "provider" to provider.name,
                "modelId" to modelId.trim().ifBlank { "gemini-4-hydrogen" }.take(120),
                "systemPrompt" to systemPrompt.take(4000),
                "messageCount" to 0L,
                "lastMessagePreview" to "",
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateConversationMeta(
        conversationId: String,
        title: String? = null,
        provider: AiProvider? = null,
        modelId: String? = null,
        systemPrompt: String? = null,
        messageCount: Long? = null,
        lastMessagePreview: String? = null
    ): Result<Unit> {
        var path = "users/${auth.currentUser?.uid ?: "unauthenticated"}/conversations/$conversationId"
        return try {
            val uid = requireUserId()
            require(conversationId.isNotBlank())
            val docRef = conversationsCol(uid).document(conversationId)
            path = docRef.path
            val updates = buildMap<String, Any> {
                title?.let { put("title", it.trim().ifBlank { "New Chat" }.take(160)) }
                provider?.let { put("provider", it.name) }
                modelId?.let { put("modelId", it.trim().take(120)) }
                systemPrompt?.let { put("systemPrompt", it.take(4000)) }
                messageCount?.let { put("messageCount", it.coerceIn(0L, 5000L)) }
                lastMessagePreview?.let { put("lastMessagePreview", it.take(300)) }
                put("updatedAt", FieldValue.serverTimestamp())
            }
            docRef.update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteConversation(conversationId: String): Result<Unit> {
        var path = "users/${auth.currentUser?.uid ?: "unauthenticated"}/conversations/$conversationId"
        return try {
            val uid = requireUserId()
            val msgs = messagesCol(uid, conversationId).get().await()
            val batch = db.batch()
            msgs.documents.forEach { batch.delete(it.reference) }
            val convRef = conversationsCol(uid).document(conversationId)
            path = convRef.path
            batch.delete(convRef)
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun addMessage(
        conversationId: String,
        role: MessageRole,
        content: String,
        modelUsed: String,
        providerUsed: AiProvider,
        hasAttachment: Boolean = false,
        attachmentLabel: String? = null
    ): Result<String> {
        var path = "users/${auth.currentUser?.uid ?: "unauthenticated"}/conversations/$conversationId/messages"
        return try {
            val uid = requireUserId()
            val id = safeId()
            val docRef = messagesCol(uid, conversationId).document(id)
            path = docRef.path
            val payload = mapOf(
                "userId" to uid,
                "role" to role.name,
                "content" to content.take(50000),
                "modelUsed" to modelUsed.take(120),
                "providerUsed" to providerUsed.name,
                "hasAttachment" to hasAttachment,
                "attachmentLabel" to attachmentLabel?.take(160),
                "edited" to false,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }
            docRef.set(payload).await()
            Result.success(id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateMessage(
        conversationId: String,
        messageId: String,
        content: String,
        modelUsed: String? = null,
        providerUsed: AiProvider? = null,
        markEdited: Boolean = true
    ): Result<Unit> {
        var path = "users/${auth.currentUser?.uid ?: "unauthenticated"}/conversations/$conversationId/messages/$messageId"
        return try {
            val uid = requireUserId()
            val docRef = messagesCol(uid, conversationId).document(messageId)
            path = docRef.path
            val updates = buildMap<String, Any> {
                put("content", content.take(50000))
                modelUsed?.let { put("modelUsed", it.take(120)) }
                providerUsed?.let { put("providerUsed", it.name) }
                put("edited", markEdited)
                put("updatedAt", FieldValue.serverTimestamp())
            }
            docRef.update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteMessage(conversationId: String, messageId: String): Result<Unit> {
        var path = "users/${auth.currentUser?.uid ?: "unauthenticated"}/conversations/$conversationId/messages/$messageId"
        return try {
            val uid = requireUserId()
            val docRef = messagesCol(uid, conversationId).document(messageId)
            path = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun createAgentTask(
        goal: String,
        summary: String,
        steps: List<AgentStep>,
        requiresConfirmation: Boolean
    ): Result<String> {
        var path = "users/${auth.currentUser?.uid ?: "unauthenticated"}/agentTasks"
        return try {
            val uid = requireUserId()
            val id = safeId()
            val docRef = tasksCol(uid).document(id)
            path = docRef.path
            val status = if (requiresConfirmation) {
                AgentTaskStatus.AWAITING_CONFIRMATION
            } else {
                AgentTaskStatus.PLANNED
            }
            val payload = mapOf(
                "userId" to uid,
                "goal" to goal.trim().take(2000),
                "summary" to summary.trim().take(4000),
                "status" to status.name,
                "steps" to steps.take(25).map { it.toMap() },
                "requiresConfirmation" to requiresConfirmation,
                "confirmed" to false,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateAgentTask(
        taskId: String,
        summary: String,
        status: AgentTaskStatus,
        steps: List<AgentStep>,
        confirmed: Boolean
    ): Result<Unit> {
        var path = "users/${auth.currentUser?.uid ?: "unauthenticated"}/agentTasks/$taskId"
        return try {
            val uid = requireUserId()
            val docRef = tasksCol(uid).document(taskId)
            path = docRef.path
            docRef.update(
                mapOf(
                    "summary" to summary.take(4000),
                    "status" to status.name,
                    "steps" to steps.take(25).map { it.toMap() },
                    "confirmed" to confirmed,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteAgentTask(taskId: String): Result<Unit> {
        var path = "users/${auth.currentUser?.uid ?: "unauthenticated"}/agentTasks/$taskId"
        return try {
            val uid = requireUserId()
            val docRef = tasksCol(uid).document(taskId)
            path = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun savePreferences(prefs: UserPreferences): Result<Unit> {
        var path = "users/${auth.currentUser?.uid ?: "unauthenticated"}/preferences/settings"
        return try {
            val uid = requireUserId()
            val docRef = preferencesDoc(uid)
            path = docRef.path
            val existing = docRef.get().await()
            if (!existing.exists()) {
                docRef.set(
                    mapOf(
                        "userId" to uid,
                        "selectedProvider" to AiProvider.fromRaw(prefs.selectedProvider).name,
                        "selectedModelId" to prefs.selectedModelId.ifBlank { "gemini-4-hydrogen" }.take(120),
                        "languageCode" to AppLanguage.fromCode(prefs.languageCode).code,
                        "accentTheme" to AccentTheme.fromRaw(prefs.accentTheme).name,
                        "ttsEnabled" to prefs.ttsEnabled,
                        "autoSpeakLive" to prefs.autoSpeakLive,
                        "systemPersona" to prefs.systemPersona.take(4000),
                        "historySyncEnabled" to prefs.historySyncEnabled,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                docRef.update(
                    mapOf(
                        "selectedProvider" to AiProvider.fromRaw(prefs.selectedProvider).name,
                        "selectedModelId" to prefs.selectedModelId.ifBlank { "gemini-4-hydrogen" }.take(120),
                        "languageCode" to AppLanguage.fromCode(prefs.languageCode).code,
                        "accentTheme" to AccentTheme.fromRaw(prefs.accentTheme).name,
                        "ttsEnabled" to prefs.ttsEnabled,
                        "autoSpeakLive" to prefs.autoSpeakLive,
                        "systemPersona" to prefs.systemPersona.take(4000),
                        "historySyncEnabled" to prefs.historySyncEnabled,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun clearAllUserData(): Result<Unit> {
        var path = "users/${auth.currentUser?.uid ?: "unauthenticated"}"
        return try {
            val uid = requireUserId()
            path = "users/$uid/conversations"
            val convs = conversationsCol(uid).get().await()
            convs.documents.forEach { conv ->
                deleteConversation(conv.id).getOrThrow()
            }
            val tasks = tasksCol(uid).get().await()
            val batch = db.batch()
            tasks.documents.forEach { batch.delete(it.reference) }
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    private fun logIfSignedIn(
        error: Throwable,
        uid: String,
        op: OperationType,
        path: String
    ) {
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) return
        if (auth.currentUser?.uid == uid) {
            handleFirestoreError(firestoreError ?: error, op, path)
        }
    }
}
