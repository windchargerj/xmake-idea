package io.xmake.lang.xmake.ide.completion.api

import com.intellij.openapi.project.Project
import io.xmake.lang.xmake.analysis.arguments.XMakeApiSignatures
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.catalog.api.ApiType
import io.xmake.lang.xmake.description.scope.isScriptRegistration

internal fun ApiModel.toApiCompletionEntry(
    typeText: String = displayText,
    kind: ApiCompletionEntryKind? = ApiCompletionEntryKind.FUNCTION,
    insertKind: ApiCompletionInsertKind = toApiCompletionInsertKind(),
    project: Project? = null,
): ApiCompletionEntry =
    ApiCompletionEntry(
        api = this,
        typeText = typeText,
        kind = kind,
        insertKind = insertKind,
        signature = project?.let { XMakeApiSignatures.parameterList(it, this) } ?: XMakeApiSignatures.parameterList(this)
    )

/** What completing the API inserts follows what the catalog says it is: a scope the project's
 *  xmake registered at runtime opens and closes like a built-in one. */
private fun ApiModel.toApiCompletionInsertKind(): ApiCompletionInsertKind =
    when (type) {
        is ApiType.DescriptionApi.ConfigurationDomainEntry,
        ApiType.DescriptionApi.NamespaceEntry,
            -> ApiCompletionInsertKind.STRUCTURAL_ENTRY

        is ApiType.DescriptionApi.ConfigurationDomainEnd,
        ApiType.DescriptionApi.NamespaceEnd,
            -> ApiCompletionInsertKind.STRUCTURAL_END

        else ->
            if (isScriptRegistration(name)) ApiCompletionInsertKind.CALLBACK_BLOCK
            else ApiCompletionInsertKind.CALL_WITH_PARENTHESES
    }
