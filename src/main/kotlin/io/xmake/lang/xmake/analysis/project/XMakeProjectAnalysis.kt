package io.xmake.lang.xmake.analysis.project

import com.intellij.openapi.components.service
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Key
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.util.CachedValue
import com.intellij.psi.util.CachedValueProvider
import com.intellij.psi.util.CachedValuesManager
import io.xmake.lang.xmake.analysis.calls.DescriptionBindings
import io.xmake.lang.xmake.analysis.catalog.ProjectApiCatalog

internal interface XMakeProjectAnalysis {
    val catalog: ProjectApiCatalog

    /** Execution facts only. Building these must never require a scope snapshot. */
    fun descriptionBindings(file: PsiFile): DescriptionBindings
}

internal val Project.xmakeAnalysis: XMakeProjectAnalysis
    get() = service()

/** Bind both the computation and IntelliJ's subsequent dependency check. The stored
 *  provider must read the active catalog on recomputation, never capture a publication. */
internal inline fun <T> PsiElement.cachedWithCatalog(
    key: Key<CachedValue<T>>,
    vararg dependencies: Any,
    crossinline compute: () -> T,
): T = project.xmakeAnalysis.catalog.withSnapshot {
    CachedValuesManager.getCachedValue(this, key) {
        CachedValueProvider.Result.create(compute(), project.xmakeAnalysis.catalog.apiModificationTracker, *dependencies)
    }
}
