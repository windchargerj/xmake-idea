package io.xmake.lang.xmake.analysis.identifiers

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.util.Key
import com.intellij.openapi.vfs.VirtualFileManager
import com.intellij.psi.util.CachedValue
import com.intellij.psi.util.PsiModificationTracker
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.names.classification.IdentifierClassification
import io.xmake.lang.xmake.analysis.names.classification.IdentifierKind
import io.xmake.lang.xmake.analysis.names.classification.NameResolutionIssue
import io.xmake.lang.xmake.analysis.project.cachedWithCatalog
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView

internal data class IdentifierFacts(
    private val classification: IdentifierClassification?,
    /** Only unshadowed plain calls need API validation. The scope value retains no PSI. */
    val plainApiCallContext: ApiLookupView? = null,
) {
    val kind: IdentifierKind? get() = classification as? IdentifierKind
    val nameIssue: NameResolutionIssue? get() = classification as? NameResolutionIssue

    companion object {
        private val CACHE_KEY = Key.create<CachedValue<IdentifierFacts>>("xmake.identifier.facts")

        fun forElement(element: LuaIdentifier): IdentifierFacts {
            ApplicationManager.getApplication().assertReadAccessAllowed()
            return element.cachedWithCatalog(
                CACHE_KEY,
                PsiModificationTracker.MODIFICATION_COUNT,
                VirtualFileManager.VFS_STRUCTURE_MODIFICATIONS,
            ) {
                IdentifierClassifier(element).classify()
            }
        }
    }
}
