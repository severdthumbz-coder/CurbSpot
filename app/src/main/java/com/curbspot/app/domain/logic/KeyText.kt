package com.curbspot.app.domain.logic

/** Checks a key a person pasted in, which often arrives with spaces, quotes or a line break. */
object KeyText {
    sealed interface Result {
        data class Ok(val key: String) : Result
        data class Bad(val reason: String) : Result
    }

    fun check(input: String): Result {
        val key = input.trim().trim('"', '\'').trim()
        return when {
            key.isEmpty() -> Result.Bad("Paste the key first.")
            key.any { it.isWhitespace() } -> Result.Bad("A key has no spaces. Copy only the key itself.")
            key.length !in MIN_LENGTH..MAX_LENGTH -> Result.Bad("That does not look like a key. Copy the whole key from the portal.")
            !key.all { it.isLetterOrDigit() || it == '-' || it == '_' } ->
                Result.Bad("A key uses only letters, numbers, dashes and underscores.")
            else -> Result.Ok(key)
        }
    }

    private const val MIN_LENGTH = 16
    private const val MAX_LENGTH = 80
}
