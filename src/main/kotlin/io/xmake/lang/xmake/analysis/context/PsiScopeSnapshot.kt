package io.xmake.lang.xmake.analysis.context

import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.ModificationTracker
import com.intellij.openapi.util.TextRange
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.util.CachedValueProvider
import com.intellij.psi.util.CachedValuesManager
import io.xmake.lang.xmake.analysis.lookup.projectScopeKinds
import io.xmake.lang.xmake.language.xmakeCatalogSource

/** The file's offset index plus the PSI blocks needed to scan imports. */
internal class PsiScopeSnapshot(
    val fileScope: FileScope,
    val scriptContextRegions: List<PsiScriptContextRegion> = emptyList(),
) {
    fun scriptSearchRootRangeAt(offset: Int): TextRange? =
        fileScope.scriptSearchRootRangeAt(offset)?.let { TextRange(it.startOffset, it.endOffset) }
}

/** Read PSI offsets and resolve script pointers against the same file revision as the index. */
internal fun <T> PsiElement.withScopeSnapshot(query: (PsiFile, PsiScopeSnapshot) -> T): T =
    ReadAction.computeBlocking<T, RuntimeException> {
        val file = this as? PsiFile ?: containingFile ?: error("Element has no containing file")
        val project = file.project
        val snapshot = CachedValuesManager.getCachedValue(file) {
            CachedValueProvider.Result.create(
                XMakePsiDomainInterpreter.interpret(file, projectScopeKinds(project)),
                file,
                ModificationTracker { catalogRevisionStamp(project) },
            )
        }
        query(file, snapshot)
    }

private fun catalogRevisionStamp(project: Project): Long {
    val source = project.xmakeCatalogSource
    return source.apiCatalog().revision.value xor (System.identityHashCode(source).toLong() shl 32)
}
