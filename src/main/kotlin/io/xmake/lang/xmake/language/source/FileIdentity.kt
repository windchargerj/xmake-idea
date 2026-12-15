package io.xmake.lang.xmake.language.source

/**
 * Type-safe wrapper for file identity strings.
 *
 * Provides compile-time type safety with zero runtime overhead through inline value class.
 * Prevents accidental confusion between file identities and other string types like module paths,
 * API names, or regular file paths.
 *
 * @property value The underlying file identity string (typically a virtual file path)
 */
@JvmInline
value class FileIdentity(val value: String) {
    init {
        require(value.isNotBlank()) { "File identity must not be blank" }
    }

    override fun toString(): String = value
}
