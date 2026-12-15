package io.xmake.lang.xmake.ide.completion.api

import io.xmake.lang.xmake.catalog.api.ApiModel

/** An API on offer in the completion lookup. [api] is that one API of the catalog, so that the
 *  documentation shows it and not another that shares its name. */
data class ApiCompletionEntry(
    val api: ApiModel,
    val typeText: String = api.displayText,
    val kind: ApiCompletionEntryKind? = null,
    val insertKind: ApiCompletionInsertKind,
    /** The parameter list shown behind the name, `(kind: string)`; null when unknown. */
    val signature: String? = null
) {

    val name: String get() = api.name

    init {
        require(name.isNotBlank()) { "name must not be blank" }
        require(typeText.isNotBlank()) { "typeText must not be blank" }
    }
}

enum class ApiCompletionEntryKind {
    FUNCTION,
    METHOD
}

enum class ApiCompletionInsertKind {
    STRUCTURAL_ENTRY,
    STRUCTURAL_END,
    CALL_WITH_PARENTHESES,
    CALLBACK_BLOCK
}
