package io.xmake.lang.xmake.analysis.query.reference

import com.intellij.openapi.application.ApplicationManager
import com.intellij.util.concurrency.annotations.RequiresReadLock
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.facts.IdentifierAnalysisEntry
import io.xmake.lang.xmake.analysis.facts.IdentifierFactSnapshot

/** What one identifier's reference answers: the declaration it resolves to, if any, and whether
 *  the platform may treat the identifier as a renameable reference candidate. */
internal data class IdentifierReferenceSemantics(
    val declaration: IdentifierReferenceDeclarationResolution?,
    val isReferenceCandidate: Boolean
)

internal object IdentifierReferenceQuery {

    @RequiresReadLock
    fun semantics(element: LuaIdentifier): IdentifierReferenceSemantics {
        val analysis = IdentifierAnalysisEntry.forElement(element)
        return IdentifierReferenceSemantics(
            declaration = IdentifierReferenceDeclarationResolver.resolve(element),
            isReferenceCandidate = analysis.isReferenceCandidate
        )
    }

    @RequiresReadLock
    fun declarationResolution(element: LuaIdentifier): IdentifierReferenceDeclarationResolution? {
        ApplicationManager.getApplication().assertReadAccessAllowed()
        return IdentifierReferenceDeclarationResolver.resolve(element)
    }
}

private val IdentifierFactSnapshot.isReferenceCandidate: Boolean
    get() = when {
        callableInfo?.isStableFact == false -> false
        classificationKind != null -> classificationKind.isReferenceCandidate
        resolutionStatus.isUnresolved -> true
        else -> false
    }
