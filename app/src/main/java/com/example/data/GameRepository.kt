package com.example.data

import android.content.Context
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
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

class GameRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth,
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("Please sign in with Google to access ForgeCrew projects.")
    }

    private fun projectsRef(uid: String) =
        db.collection("users").document(uid).collection("projects")

    private fun entitiesRef(uid: String, projectId: String) =
        projectsRef(uid).document(projectId).collection("entities")

    private fun messagesRef(uid: String, projectId: String) =
        projectsRef(uid).document(projectId).collection("messages")

    private fun agentConfigsRef(uid: String) =
        db.collection("users").document(uid).collection("agentConfigs")

    fun observeProjects(userId: String): Flow<List<GameProject>> = flow {
        val path = "users/$userId/projects"
        emitAll(
            projectsRef(userId)
                .orderBy("updatedAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        GameProject::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    logStreamErrorIfActive(error, userId, OperationType.LIST, path)
                    throw error
                }
        )
    }

    fun observeEntities(userId: String, projectId: String): Flow<List<SceneEntity>> = flow {
        val path = "users/$userId/projects/$projectId/entities"
        emitAll(
            entitiesRef(userId, projectId)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        SceneEntity::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedBy { it.name.lowercase() }
                }
                .catch { error ->
                    logStreamErrorIfActive(error, userId, OperationType.LIST, path)
                    throw error
                }
        )
    }

    fun observeMessages(userId: String, projectId: String): Flow<List<AgentMessage>> = flow {
        val path = "users/$userId/projects/$projectId/messages"
        emitAll(
            messagesRef(userId, projectId)
                .orderBy("stageOrder", Query.Direction.ASCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        AgentMessage::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    logStreamErrorIfActive(error, userId, OperationType.LIST, path)
                    throw error
                }
        )
    }

    fun observeAgentConfigs(userId: String): Flow<List<AgentConfig>> = flow {
        val path = "users/$userId/agentConfigs"
        emitAll(
            agentConfigsRef(userId)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        AgentConfig::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    logStreamErrorIfActive(error, userId, OperationType.LIST, path)
                    throw error
                }
        )
    }

    private fun logStreamErrorIfActive(
        error: Throwable,
        uid: String,
        operation: OperationType,
        path: String,
    ) {
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val ex = firestoreError ?: (error as? Exception)
        if (ex != null && auth.currentUser?.uid == uid) {
            handleFirestoreError(ex, operation, path)
        }
    }

    suspend fun createProject(
        title: String,
        prompt: String,
        genre: String,
        pipelineMode: PipelineMode,
        activeAgents: List<String>,
    ): Result<String> {
        var docPath = "users/unknown/projects"
        return try {
            val uid = requireUserId()
            val safeTitle = title.trim().ifBlank { "Untitled 3D Game" }.take(80)
            val safePrompt = prompt.trim().take(600)
            require(safePrompt.isNotBlank()) { "Please describe your 3D game idea." }
            val safeGenre = genre.trim().ifBlank { "Arcade" }.take(40)
            val validAgents = activeAgents.filter { id ->
                AgentRole.entries.any { it.id == id }
            }.distinct().take(5).ifEmpty { listOf("director", "world", "physics") }

            val docRef = projectsRef(uid).document()
            docPath = docRef.path

            val payload = mapOf(
                "userId" to uid,
                "title" to safeTitle,
                "prompt" to safePrompt,
                "genre" to safeGenre,
                "status" to ProjectStatus.BUILDING.id,
                "pipelineMode" to pipelineMode.id,
                "activeAgents" to validAgents,
                "directorSummary" to "",
                "coreLoop" to "",
                "winCondition" to "",
                "cameraStyle" to "Isometric chase camera",
                "skyColor" to "#0B0F17",
                "groundColor" to "#141C2B",
                "gridColor" to "#22D3EE",
                "fogColor" to "#0F172A",
                "accentColor" to "#FF6B4A",
                "gravity" to 16.0,
                "moveSpeed" to 8.5,
                "jumpForce" to 10.5,
                "scorePerItem" to 100L,
                "controlsSummary" to "D-pad moves, Jump leaps over obstacles.",
                "hudObjective" to "Collect items and reach the goal",
                "kotlinScript" to "",
                "lightingRig" to "",
                "musicMood" to "",
                "sfxNotes" to "",
                "qaScore" to 0L,
                "qaSummary" to "",
                "qaTips" to emptyList<String>(),
                "entityCount" to 0L,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
            )
            docRef.set(payload).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateProjectFields(
        projectId: String,
        fields: Map<String, Any?>,
    ): Result<Unit> {
        var docPath = "users/unknown/projects/$projectId"
        return try {
            val uid = requireUserId()
            require(projectId.isNotBlank()) { "Project ID cannot be blank." }
            val allowed = setOf(
                "title", "prompt", "genre", "status", "pipelineMode", "activeAgents",
                "directorSummary", "coreLoop", "winCondition", "cameraStyle",
                "skyColor", "groundColor", "gridColor", "fogColor", "accentColor",
                "gravity", "moveSpeed", "jumpForce", "scorePerItem",
                "controlsSummary", "hudObjective", "kotlinScript",
                "lightingRig", "musicMood", "sfxNotes",
                "qaScore", "qaSummary", "qaTips", "entityCount",
            )
            val cleaned = fields
                .filterKeys { it in allowed }
                .filterValues { it != null }
                .toMutableMap()
            cleaned["updatedAt"] = FieldValue.serverTimestamp()

            val docRef = projectsRef(uid).document(projectId)
            docPath = docRef.path
            docRef.update(cleaned).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteProject(projectId: String): Result<Unit> {
        var docPath = "users/unknown/projects/$projectId"
        return try {
            val uid = requireUserId()
            require(projectId.isNotBlank()) { "Project ID cannot be blank." }
            val pRef = projectsRef(uid).document(projectId)
            docPath = pRef.path

            // Delete subcollection documents in batches before deleting parent
            val entities = entitiesRef(uid, projectId).get().await()
            val messages = messagesRef(uid, projectId).get().await()
            val batch = db.batch()
            entities.documents.forEach { batch.delete(it.reference) }
            messages.documents.forEach { batch.delete(it.reference) }
            batch.delete(pRef)
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun replaceEntities(
        projectId: String,
        entities: List<SceneEntity>,
    ): Result<Unit> {
        var docPath = "users/unknown/projects/$projectId/entities"
        return try {
            val uid = requireUserId()
            val existing = entitiesRef(uid, projectId).get().await()
            val capped = entities.take(60)
            val batch = db.batch()
            existing.documents.forEach { batch.delete(it.reference) }
            capped.forEach { ent ->
                val newRef = entitiesRef(uid, projectId).document()
                batch.set(newRef, entityCreateMap(uid, ent))
            }
            val pRef = projectsRef(uid).document(projectId)
            batch.update(
                pRef,
                mapOf(
                    "entityCount" to capped.size.toLong(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            )
            docPath = pRef.path
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun addEntity(projectId: String, entity: SceneEntity): Result<String> {
        var docPath = "users/unknown/projects/$projectId/entities"
        return try {
            val uid = requireUserId()
            val docRef = entitiesRef(uid, projectId).document()
            docPath = docRef.path
            docRef.set(entityCreateMap(uid, entity)).await()
            projectsRef(uid).document(projectId).update(
                mapOf(
                    "entityCount" to FieldValue.increment(1L),
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            ).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateEntity(projectId: String, entity: SceneEntity): Result<Unit> {
        var docPath = "users/unknown/projects/$projectId/entities/${entity.id}"
        return try {
            val uid = requireUserId()
            require(entity.id.isNotBlank()) { "Entity ID cannot be blank." }
            val docRef = entitiesRef(uid, projectId).document(entity.id)
            docPath = docRef.path
            docRef.update(
                mapOf(
                    "name" to entity.name.trim().ifBlank { "Entity" }.take(60),
                    "shape" to ShapeType.fromId(entity.shape).id,
                    "role" to EntityRole.fromId(entity.role).id,
                    "motion" to MotionType.fromId(entity.motion).id,
                    "x" to entity.x.coerceIn(-100.0, 100.0),
                    "y" to entity.y.coerceIn(-50.0, 100.0),
                    "z" to entity.z.coerceIn(-100.0, 100.0),
                    "scaleX" to entity.scaleX.coerceIn(0.1, 40.0),
                    "scaleY" to entity.scaleY.coerceIn(0.1, 40.0),
                    "scaleZ" to entity.scaleZ.coerceIn(0.1, 40.0),
                    "rotY" to entity.rotY.coerceIn(-360.0, 360.0),
                    "colorHex" to sanitizeHexColor(entity.colorHex, "#22D3EE"),
                    "emissive" to entity.emissive,
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteEntity(projectId: String, entityId: String): Result<Unit> {
        var docPath = "users/unknown/projects/$projectId/entities/$entityId"
        return try {
            val uid = requireUserId()
            require(entityId.isNotBlank()) { "Entity ID cannot be blank." }
            val docRef = entitiesRef(uid, projectId).document(entityId)
            docPath = docRef.path
            val batch = db.batch()
            batch.delete(docRef)
            batch.update(
                projectsRef(uid).document(projectId),
                mapOf(
                    "entityCount" to FieldValue.increment(-1L),
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            )
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun addMessage(
        projectId: String,
        fromAgent: String,
        toAgent: String,
        summary: String,
        detail: String,
        stageOrder: Long,
        status: String = "done",
    ): Result<Unit> {
        var docPath = "users/unknown/projects/$projectId/messages"
        return try {
            val uid = requireUserId()
            val safeFrom = if (fromAgent in setOf("user", "director", "world", "physics", "shader", "qa", "system")) fromAgent else "system"
            val safeTo = if (toAgent in setOf("director", "world", "physics", "shader", "qa", "all", "user")) toAgent else "all"
            val safeStatus = if (status in setOf("done", "error", "info")) status else "info"
            val docRef = messagesRef(uid, projectId).document()
            docPath = docRef.path
            docRef.set(
                mapOf(
                    "userId" to uid,
                    "fromAgent" to safeFrom,
                    "toAgent" to safeTo,
                    "summary" to summary.trim().ifBlank { "Agent update" }.take(160),
                    "detail" to detail.trim().take(2000),
                    "stageOrder" to stageOrder.coerceIn(0L, 500L),
                    "status" to safeStatus,
                    "createdAt" to FieldValue.serverTimestamp(),
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun saveAgentConfig(config: AgentConfig): Result<Unit> {
        var docPath = "users/unknown/agentConfigs/${config.agentId}"
        return try {
            val uid = requireUserId()
            val role = AgentRole.fromId(config.agentId)
            val validConnections = config.connectedTo
                .filter { id -> id != role.id && AgentRole.entries.any { it.id == id } }
                .distinct()
                .take(5)
            val docRef = agentConfigsRef(uid).document(role.id)
            docPath = docRef.path
            docRef.set(
                mapOf(
                    "userId" to uid,
                    "agentId" to role.id,
                    "enabled" to config.enabled,
                    "customDirective" to config.customDirective.trim().take(400),
                    "connectedTo" to validConnections,
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    private fun entityCreateMap(uid: String, entity: SceneEntity): Map<String, Any> = mapOf(
        "userId" to uid,
        "name" to entity.name.trim().ifBlank { "Entity" }.take(60),
        "shape" to ShapeType.fromId(entity.shape).id,
        "role" to EntityRole.fromId(entity.role).id,
        "motion" to MotionType.fromId(entity.motion).id,
        "x" to entity.x.coerceIn(-100.0, 100.0),
        "y" to entity.y.coerceIn(-50.0, 100.0),
        "z" to entity.z.coerceIn(-100.0, 100.0),
        "scaleX" to entity.scaleX.coerceIn(0.1, 40.0),
        "scaleY" to entity.scaleY.coerceIn(0.1, 40.0),
        "scaleZ" to entity.scaleZ.coerceIn(0.1, 40.0),
        "rotY" to entity.rotY.coerceIn(-360.0, 360.0),
        "colorHex" to sanitizeHexColor(entity.colorHex, "#22D3EE"),
        "emissive" to entity.emissive,
        "createdAt" to FieldValue.serverTimestamp(),
        "updatedAt" to FieldValue.serverTimestamp(),
    )
}
