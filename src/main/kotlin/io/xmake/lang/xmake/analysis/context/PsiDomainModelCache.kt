package io.xmake.lang.xmake.analysis.context

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.ModificationTracker
import com.intellij.psi.PsiFile
import com.intellij.psi.util.CachedValueProvider
import com.intellij.psi.util.CachedValuesManager
import io.xmake.lang.xmake.language.xmakeCatalogSource

internal object PsiDomainModelCache {

    fun <T> read(action: () -> T): T =
        ReadAction.computeBlocking<T, RuntimeException> { action() }

    fun modelInternal(file: PsiFile): PsiDomainFileModel {
        ApplicationManager.getApplication().assertReadAccessAllowed()
        val project = file.project
        return CachedValuesManager.getCachedValue(file) {
            CachedValueProvider.Result.create(
                XMakePsiDomainInterpreter.interpret(file, projectScopeKinds(project)),
                file,
                ModificationTracker { catalogRevisionStamp(project) },
            )
        }
    }

    private fun catalogRevisionStamp(project: Project): Long {
        val source = project.xmakeCatalogSource
        return source.apiCatalog().revision.value xor (System.identityHashCode(source).toLong() shl 32)
    }
}
