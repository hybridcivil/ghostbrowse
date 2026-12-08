package com.example.vault

import android.content.Context
import com.example.R
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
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

class NotesRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = FirebaseAuth.getInstance()
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    fun observeNotes(userId: String): Flow<List<PrivateNote>> = flow {
        val uid = auth.currentUser?.uid
        if (uid.isNullOrBlank() || uid != userId) {
            throw IllegalStateException("Authenticated Google user is required to observe notes.")
        }
        val path = "users/$userId/notes"
        emitAll(
            db.collection("users")
                .document(userId)
                .collection("notes")
                .orderBy("updatedAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        PrivateNote::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedWith(
                        compareByDescending<PrivateNote> { it.pinned }
                            .thenByDescending { it.updatedAt ?: it.createdAt ?: Timestamp(0, 0) }
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun createNote(
        userId: String,
        title: String,
        content: String,
        pinned: Boolean,
        colorTag: NoteColorTag
    ): Result<Unit> {
        val cleanTitle = title.trim().take(MAX_TITLE_LENGTH)
        val cleanContent = content.trim().take(MAX_CONTENT_LENGTH)
        var docPath = "users/$userId/notes"
        return try {
            val uid = auth.currentUser?.uid
                ?: error("User must be signed in with Google before saving notes.")
            check(uid == userId) { "Signed-in user changed; refusing cross-user write." }
            require(cleanTitle.isNotEmpty() || cleanContent.isNotEmpty()) {
                "Enter a title or some note text before saving."
            }
            val docRef = db.collection("users")
                .document(userId)
                .collection("notes")
                .document()
            docPath = docRef.path
            val payload = mapOf(
                "userId" to uid,
                "title" to cleanTitle,
                "content" to cleanContent,
                "pinned" to pinned,
                "colorTag" to colorTag.key,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateNote(
        userId: String,
        noteId: String,
        title: String,
        content: String,
        pinned: Boolean,
        colorTag: NoteColorTag
    ): Result<Unit> {
        val cleanTitle = title.trim().take(MAX_TITLE_LENGTH)
        val cleanContent = content.trim().take(MAX_CONTENT_LENGTH)
        val docPath = "users/$userId/notes/$noteId"
        return try {
            val uid = auth.currentUser?.uid
                ?: error("User must be signed in with Google before updating notes.")
            check(uid == userId) { "Signed-in user changed; refusing cross-user write." }
            require(noteId.isNotBlank()) { "Note ID must not be blank for update." }
            require(cleanTitle.isNotEmpty() || cleanContent.isNotEmpty()) {
                "Enter a title or some note text before saving."
            }
            db.collection("users")
                .document(userId)
                .collection("notes")
                .document(noteId)
                .update(
                    mapOf(
                        "title" to cleanTitle,
                        "content" to cleanContent,
                        "pinned" to pinned,
                        "colorTag" to colorTag.key,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun togglePin(
        userId: String,
        noteId: String,
        currentlyPinned: Boolean
    ): Result<Unit> {
        val docPath = "users/$userId/notes/$noteId"
        return try {
            val uid = auth.currentUser?.uid
                ?: error("User must be signed in with Google before updating notes.")
            check(uid == userId) { "Signed-in user changed; refusing cross-user write." }
            require(noteId.isNotBlank()) { "Note ID must not be blank." }
            db.collection("users")
                .document(userId)
                .collection("notes")
                .document(noteId)
                .update(
                    mapOf(
                        "pinned" to !currentlyPinned,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteNote(userId: String, noteId: String): Result<Unit> {
        val docPath = "users/$userId/notes/$noteId"
        return try {
            val uid = auth.currentUser?.uid
                ?: error("User must be signed in with Google before deleting notes.")
            check(uid == userId) { "Signed-in user changed; refusing cross-user delete." }
            require(noteId.isNotBlank()) { "Note ID must not be blank." }
            db.collection("users")
                .document(userId)
                .collection("notes")
                .document(noteId)
                .delete()
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    companion object {
        const val MAX_TITLE_LENGTH = 120
        const val MAX_CONTENT_LENGTH = 10000
    }
}
