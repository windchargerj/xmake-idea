package io.xmake.lang.xmake.ide.navigation

import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.project.Project
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.language.XMakeFile

/** The declaration every API of one catalog generation gets in the synthetic file, found by
 *  its full name; stale once the catalog answers with a newer generation. */
internal class SyntheticApiDeclarationIndex private constructor(
    private val project: Project,
    private val entriesByFullName: Map<String, SyntheticApiDeclarationEntry>,
    val generation: Long,
    private val isGenerationCurrent: (Long) -> Boolean
) {
    fun syntheticDeclaration(fullName: String): XMakeSyntheticApiDeclaration? {
        val entry = entriesByFullName[fullName] ?: return null
        return ReadAction.computeBlocking<XMakeSyntheticApiDeclaration?, RuntimeException> {
            // Only the requested entry is projected, and the line format is the one the
            // full projection writes, so the file and text contracts keep holding.
            val projection = SyntheticApiDeclarationProjectionBuilder.build(listOf(entry))
            val file = SyntheticApiDeclarationProjectionBuilder.createFile(project, projection.fileText)
            resolveDeclarationIdentifier(file, fullName, projection.entries.single())
                ?.let { identifier ->
                    XMakeSyntheticApiDeclaration(identifier, fullName, generation, isGenerationCurrent)
                }
        }
    }

    private fun resolveDeclarationIdentifier(
        file: XMakeFile,
        fullName: String,
        entry: SyntheticApiDeclarationEntry
    ): LuaIdentifier? {
        val leaf = requireNotNull(file.findElementAt(entry.identifierOffset)) {
            "Missing synthetic declaration leaf at offset ${entry.identifierOffset} for $fullName"
        }
        val identifier = PsiTreeUtil.getParentOfType(leaf, LuaIdentifier::class.java, false)
            ?: (leaf as? LuaIdentifier)
            ?: error("Missing synthetic declaration identifier at offset ${entry.identifierOffset} for $fullName")
        return identifier.takeIf { it.text == entry.expectedIdentifier }
    }

    companion object {
        fun build(
            project: Project,
            apis: List<ApiModel>,
            generation: Long,
            isGenerationCurrent: (Long) -> Boolean
        ): SyntheticApiDeclarationIndex {
            val entries = apis
                .distinctBy(ApiModel::fullName)
                .sortedBy(ApiModel::fullName)
                .map { it.toSyntheticApiDeclarationEntry() }

            val projection = SyntheticApiDeclarationProjectionBuilder.build(entries)
            return SyntheticApiDeclarationIndex(
                project = project,
                entriesByFullName = projection.entries.associateBy(SyntheticApiDeclarationEntry::fullName),
                generation = generation,
                isGenerationCurrent = isGenerationCurrent,
            )
        }
    }
}
