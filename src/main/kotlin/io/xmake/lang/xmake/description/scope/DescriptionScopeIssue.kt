package io.xmake.lang.xmake.description.scope

import io.xmake.lang.xmake.language.source.SemanticLocation

data class DescriptionScopeIssue(
    val severity: Severity,
    val message: String,
    val location: SemanticLocation? = null
) {

    init {
        require(message.isNotBlank()) { "message must not be blank" }
    }

    enum class Severity {
        INFO,
        WARNING,
        ERROR
    }
}
