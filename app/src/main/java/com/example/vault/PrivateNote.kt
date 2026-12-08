package com.example.vault

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class NoteColorTag(val key: String, val label: String) {
    SLATE("slate", "Slate"),
    CYAN("cyan", "Cyan"),
    EMERALD("emerald", "Mint"),
    AMBER("amber", "Amber"),
    ROSE("rose", "Rose");

    companion object {
        fun fromKey(raw: String?): NoteColorTag =
            entries.firstOrNull { it.key == raw } ?: CYAN
    }
}

@Keep
@IgnoreExtraProperties
data class PrivateNote(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val content: String = "",
    val pinned: Boolean = false,
    val colorTag: String = NoteColorTag.CYAN.key,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)
