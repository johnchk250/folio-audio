package com.example.data.ai

import com.example.data.db.CharacterEntity

data class CharacterSummaryResult(
    val summary: String,
    val isPlaceholder: Boolean,
    val notice: String? = null
)

interface CharacterAiRepository {
    suspend fun generateCharacterSummary(
        bookTitle: String,
        author: String,
        character: CharacterEntity,
        allCharacters: List<CharacterEntity>
    ): CharacterSummaryResult
}

/**
 * Placeholder implementation used when Firebase AI Logic setup was declined.
 * Clearly labels the generated summary as a local placeholder and surfaces a notice
 * that connecting Gemini requires enabling Firebase AI Logic.
 */
class LocalPlaceholderCharacterAiRepository : CharacterAiRepository {
    override suspend fun generateCharacterSummary(
        bookTitle: String,
        author: String,
        character: CharacterEntity,
        allCharacters: List<CharacterEntity>
    ): CharacterSummaryResult {
        val roleText = character.role.ifBlank { "Supporting figure" }
        val notesExcerpt = character.notes.trim().ifBlank { "No listening notes recorded yet." }
        val companions = allCharacters
            .filter { it.id != character.id }
            .take(3)
            .joinToString(", ") { it.name }

        val connectionLine = if (companions.isNotBlank()) {
            " Logged alongside $companions in your dossier."
        } else ""

        val sample = buildString {
            append("[Sample Placeholder Summary] ")
            append("${character.name} ($roleText) in \"$bookTitle\" by $author. ")
            append("Key listener notes: $notesExcerpt")
            append(connectionLine)
        }

        return CharacterSummaryResult(
            summary = sample,
            isPlaceholder = true,
            notice = "AI character summaries require Firebase AI Logic. Enable Firebase to connect live Gemini summaries."
        )
    }
}
