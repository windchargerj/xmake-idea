package io.xmake.lang.xmake.analysis.facts

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.util.Key
import com.intellij.openapi.vfs.VirtualFileManager
import com.intellij.psi.util.CachedValue
import com.intellij.psi.util.CachedValueProvider
import com.intellij.psi.util.CachedValuesManager
import com.intellij.psi.util.PsiModificationTracker
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.classification.call.CallClassification
import io.xmake.lang.xmake.analysis.classification.identifier.IdentifierClassificationKind
import io.xmake.lang.xmake.analysis.classification.identifier.NameResolutionIssue
import io.xmake.lang.xmake.analysis.project.xmakeApi

internal data class IdentifierFacts(
    val classificationKind: IdentifierClassificationKind?,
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
                    element.project.xmakeApi.apiModificationTracker
                )
            }
        }
    }
}
