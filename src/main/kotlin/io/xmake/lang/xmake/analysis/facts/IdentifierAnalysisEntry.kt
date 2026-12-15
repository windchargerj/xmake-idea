package io.xmake.lang.xmake.analysis.facts

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.util.Key
import com.intellij.psi.util.CachedValue
import com.intellij.openapi.vfs.VirtualFileManager
import com.intellij.psi.util.CachedValueProvider
import com.intellij.psi.util.CachedValuesManager
import com.intellij.psi.util.PsiModificationTracker
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.project.xmakeApi

internal object IdentifierAnalysisEntry {

    private val CACHE_KEY = Key.create<CachedValue<IdentifierFactSnapshot>>("xmake.identifier.facts")

    fun forElement(element: LuaIdentifier): IdentifierFactSnapshot {
        ApplicationManager.getApplication().assertReadAccessAllowed()
        return CachedValuesManager.getCachedValue(element, CACHE_KEY) {
            CachedValueProvider.Result.create(
                factsOf(element),
                PsiModificationTracker.MODIFICATION_COUNT,
                VirtualFileManager.VFS_STRUCTURE_MODIFICATIONS,
                element.project.xmakeApi.apiModificationTracker
            )
        }
    }

    private fun factsOf(element: LuaIdentifier): IdentifierFactSnapshot {
        val callableInfo = CallableClassificationAnalyzer.classify(element)
        val classification = IdentifierClassificationAnalyzer.classify(element, callableInfo)

        return IdentifierFactSnapshot(
            classificationKind = classification.classificationKind,
            resolutionStatus = classification.resolutionStatus,
            callableInfo = callableInfo
        )
    }
}
