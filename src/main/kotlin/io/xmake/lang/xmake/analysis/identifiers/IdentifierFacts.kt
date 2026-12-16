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
import io.xmake.lang.xmake.analysis.names.classification.IdentifierKind
import io.xmake.lang.xmake.analysis.names.classification.NameResolutionIssue
import io.xmake.lang.xmake.analysis.project.xmakeAnalysis

internal data class IdentifierFacts(
    val classificationKind: IdentifierKind?,
    /** A reportable name lookup failure. Null also covers insufficient information. */
    val nameIssue: NameResolutionIssue? = null,
    val call: CallClassification? = null
) {
    init {
        check(nameIssue == null || classificationKind == null) {
            "IdentifierFacts requires classificationKind to be null when a name issue is reported: " +
                "nameIssue=$nameIssue, classificationKind=$classificationKind"
        }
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
