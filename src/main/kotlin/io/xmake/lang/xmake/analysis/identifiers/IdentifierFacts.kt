package io.xmake.lang.xmake.analysis.identifiers

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.util.Key
import com.intellij.openapi.vfs.VirtualFileManager
import com.intellij.psi.util.CachedValue
import com.intellij.psi.util.CachedValueProvider
import com.intellij.psi.util.CachedValuesManager
import com.intellij.psi.util.PsiModificationTracker
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.names.classification.CallClassification
import io.xmake.lang.xmake.analysis.names.classification.IdentifierClassification
import io.xmake.lang.xmake.analysis.names.classification.IdentifierKind
import io.xmake.lang.xmake.analysis.names.classification.NameResolutionIssue
import io.xmake.lang.xmake.analysis.project.xmakeAnalysis
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView

internal data class IdentifierFacts(
    private val classification: IdentifierClassification?,
    /** Only unshadowed plain calls need API validation. The scope value retains no PSI. */
    val plainApiCallContext: ApiLookupView? = null,
) {
    val call: CallClassification? get() = classification as? CallClassification
    val nameIssue: NameResolutionIssue? get() = classification as? NameResolutionIssue

    val classificationKind: IdentifierKind?
        get() = when (classification) {
            is IdentifierKind -> classification
            is CallClassification -> classification.kind.takeIf { classification.isFromStablePsi }
            is NameResolutionIssue, null -> null
        }

    companion object {
        private val CACHE_KEY = Key.create<CachedValue<IdentifierFacts>>("xmake.identifier.facts")

        fun forElement(element: LuaIdentifier): IdentifierFacts {
            ApplicationManager.getApplication().assertReadAccessAllowed()
            return CachedValuesManager.getCachedValue(element, CACHE_KEY) {
                CachedValueProvider.Result.create(
                    IdentifierClassifier(element).classify(),
                    PsiModificationTracker.MODIFICATION_COUNT,
                    VirtualFileManager.VFS_STRUCTURE_MODIFICATIONS,
                    element.project.xmakeAnalysis.catalog.apiModificationTracker
                )
            }
        }
    }
}
