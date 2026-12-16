package io.xmake.lang.xmake.analysis.context

import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.util.TextRange
import com.intellij.openapi.vfs.VirtualFileManager
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.util.CachedValueProvider
import com.intellij.psi.util.CachedValuesManager
import io.xmake.lang.xmake.analysis.description.ownership.projectScopeKinds
import io.xmake.lang.xmake.analysis.project.xmakeApi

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
        val snapshot = CachedValuesManager.getCachedValue(file) {
            CachedValueProvider.Result.create(
                XMakePsiDomainInterpreter.interpret(file, projectScopeKinds(file)),
                file,
                VirtualFileManager.VFS_STRUCTURE_MODIFICATIONS,
                file.project.xmakeApi.apiModificationTracker,
            )
        }
        query(file, snapshot)
    }
