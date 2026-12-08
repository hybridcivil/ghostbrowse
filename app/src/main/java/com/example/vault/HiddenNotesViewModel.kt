package com.example.vault

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface NotesUiState {
    data object Loading : NotesUiState
    data class Success(val notes: List<PrivateNote>) : NotesUiState
    data class Error(val message: String) : NotesUiState
}

class HiddenNotesViewModel(
    private val repository: NotesRepository,
    private val currentUserId: String
) : ViewModel() {

    val notesState: StateFlow<NotesUiState> = repository.observeNotes(currentUserId)
        .map<List<PrivateNote>, NotesUiState> { NotesUiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            Log.w(TAG, "Error observing private notes", rootError)
            emit(NotesUiState.Error(rootError.localizedMessage ?: "Failed to load notes"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = NotesUiState.Loading
        )

    private val _isSaving = MutableStateFlow(false)
    val isSaving: StateFlow<Boolean> = _isSaving.asStateFlow()

    private val _actionError = MutableStateFlow<String?>(null)
    val actionError: StateFlow<String?> = _actionError.asStateFlow()

    fun clearActionError() {
        _actionError.value = null
    }

    fun saveNote(
        existingNoteId: String?,
        title: String,
        content: String,
        pinned: Boolean,
        colorTag: NoteColorTag,
        onSaved: () -> Unit
    ) {
        viewModelScope.launch {
            _isSaving.value = true
            _actionError.value = null
            val result = if (existingNoteId.isNullOrBlank()) {
                repository.createNote(
                    userId = currentUserId,
                    title = title,
                    content = content,
                    pinned = pinned,
                    colorTag = colorTag
                )
            } else {
                repository.updateNote(
                    userId = currentUserId,
                    noteId = existingNoteId,
                    title = title,
                    content = content,
                    pinned = pinned,
                    colorTag = colorTag
                )
            }
            _isSaving.value = false
            result.onSuccess {
                onSaved()
            }.onFailure { err ->
                _actionError.value = err.localizedMessage ?: "Could not save note."
            }
        }
    }

    fun togglePin(note: PrivateNote) {
        viewModelScope.launch {
            val result = repository.togglePin(
                userId = currentUserId,
                noteId = note.id,
                currentlyPinned = note.pinned
            )
            result.onFailure { err ->
                _actionError.value = err.localizedMessage ?: "Could not update pin."
            }
        }
    }

    fun deleteNote(noteId: String, onDeleted: () -> Unit = {}) {
        viewModelScope.launch {
            _isSaving.value = true
            _actionError.value = null
            val result = repository.deleteNote(currentUserId, noteId)
            _isSaving.value = false
            result.onSuccess {
                onDeleted()
            }.onFailure { err ->
                _actionError.value = err.localizedMessage ?: "Could not delete note."
            }
        }
    }

    private companion object {
        const val TAG = "HiddenNotesVM"
        const val STOP_TIMEOUT_MILLIS = 5000L
    }
}
