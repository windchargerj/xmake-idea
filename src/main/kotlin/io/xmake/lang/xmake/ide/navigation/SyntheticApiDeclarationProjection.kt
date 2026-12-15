package io.xmake.lang.xmake.ide.navigation

import com.intellij.openapi.project.Project
import com.intellij.psi.PsiFileFactory
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.catalog.api.ApiType
import io.xmake.lang.xmake.language.XMakeFile
import io.xmake.lang.xmake.language.XMakeLanguage

internal const val SYNTHETIC_API_DECLARATION_FILE_NAME = "__xmake_api_declarations__.lua"

private const val SYNTHETIC_FUNCTION_PREFIX = "function "
private const val SYNTHETIC_FILE_HEADER = "-- @xmake:synthetic-api-declarations\n\n"

/** One API of the catalog as the declaration line the synthetic file writes for it, with
 *  the offset its identifier takes inside that line. */
internal data class SyntheticApiDeclarationEntry(
    val fullName: String,
    val declarationName: String,
    val expectedIdentifier: String,
    val identifierRelativeOffset: Int,
    val identifierOffset: Int = -1
)

internal fun ApiModel.toSyntheticApiDeclarationEntry(): SyntheticApiDeclarationEntry {
    val declarationName = declarationName()
    return SyntheticApiDeclarationEntry(
        fullName = fullName,
        declarationName = declarationName,
        expectedIdentifier = name,
        identifierRelativeOffset = identifierStartInDeclarationName(declarationName)
    )
}

private fun ApiModel.declarationName(): String =
    when (type) {
        is ApiType.DescriptionApi.GlobalInterface,
        is ApiType.DescriptionApi.DeprecatedRootInterface,
        is ApiType.DescriptionApi.ConfigurationDomainEntry,
        is ApiType.DescriptionApi.ConfigurationDomainEnd,
        is ApiType.DescriptionApi.NamespaceEntry,
        is ApiType.DescriptionApi.NamespaceEnd,
        is ApiType.ScriptApi.TopLevelApi -> name

        is ApiType.DescriptionApi.ConfigurationItem,
        is ApiType.DescriptionApi.BuiltinModuleApi,
        is ApiType.ScriptApi.BuiltinModuleApi,
        is ApiType.ScriptApi.ExtensionModuleApi,
        is ApiType.ScriptApi.CallableExtensionModule,
        is ApiType.ScriptApi.InstanceApi -> fullName
    }

private fun identifierStartInDeclarationName(declarationName: String): Int {
    val separator = maxOf(declarationName.lastIndexOf('.'), declarationName.lastIndexOf(':'))
    return separator + 1
}

internal data class SyntheticApiDeclarationProjection(
    val fileText: String,
    val entries: List<SyntheticApiDeclarationEntry>
)

internal object SyntheticApiDeclarationProjectionBuilder {
    fun build(entries: List<SyntheticApiDeclarationEntry>): SyntheticApiDeclarationProjection {
        val projectedEntries = mutableListOf<SyntheticApiDeclarationEntry>()
        val content = buildString {
            append(SYNTHETIC_FILE_HEADER)
            entries.forEach { entry ->
                append("-- ").append(entry.fullName).append('\n')
                val declarationStart = length
                append(SYNTHETIC_FUNCTION_PREFIX).append(entry.declarationName).append("() end\n\n")
                projectedEntries += entry.copy(
                    identifierOffset = declarationStart +
                        SYNTHETIC_FUNCTION_PREFIX.length +
                        entry.identifierRelativeOffset
                )
            }
        }

        return SyntheticApiDeclarationProjection(fileText = content, entries = projectedEntries)
    }

    fun createFile(
        project: Project,
        content: String
    ): XMakeFile {
        return PsiFileFactory.getInstance(project)
            .createFileFromText(
                SYNTHETIC_API_DECLARATION_FILE_NAME,
                XMakeLanguage.INSTANCE,
                content
            ) as XMakeFile
    }
}
