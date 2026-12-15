package io.xmake.lang.xmake.ide.reference

import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.util.concurrency.annotations.RequiresReadLock
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaString
import io.xmake.lang.lua.psi.shape.LuaStaticStringLiterals
import io.xmake.lang.xmake.analysis.calls.PsiPlainXMakeCallEligibility
import io.xmake.lang.xmake.analysis.context.PsiDomainContextQuery
import io.xmake.lang.xmake.analysis.description.project.XMakeDeclaredNames
import io.xmake.lang.xmake.catalog.api.DomainKind
import io.xmake.lang.xmake.description.scope.toDescriptionKeywordOrNull

/** A string that names something the project declares, `add_deps("core")`, read back to the call
 *  that declares it. */
internal object XMakeDeclaredNameReferenceResolver {

    @RequiresReadLock
    fun isReferenceCandidate(string: LuaString): Boolean {
        assertReadAccessAndNotCanceled()
        return LuaStaticStringLiterals.exactUnescapedStaticContentText(string) != null && entryKeywordOf(string) != null
    }

    @RequiresReadLock
    fun resolve(string: LuaString): PsiElement? {
        assertReadAccessAndNotCanceled()
        if (!string.isValid) return null
        val project = string.project
        if (project.isDisposed) return null
        val name = LuaStaticStringLiterals.exactUnescapedStaticContentText(string) ?: return null
        val entryKeyword = entryKeywordOf(string) ?: return null
        return XMakeDeclaredNames.declaration(project, string, entryKeyword, name)
    }

    /** The keyword whose declarations the string names, when it is an argument the DSL reads as
     *  a name; the DSL reads arguments only in the description of a project. */
    private fun entryKeywordOf(string: LuaString): String? {
        val call = PsiTreeUtil.getParentOfType(string, LuaFunctionCall::class.java, false) ?: return null
        if (PsiPlainXMakeCallEligibility.isProvenNonPlainOrShadowedCall(call)) return null
        val domain = PsiDomainContextQuery.stateAt(call).domain
        if (domain != DomainKind.DESCRIPTION && domain != DomainKind.CONFIGURATION) return null
        val calleeName = call.calleeName ?: return null
        val scopeName = PsiDomainContextQuery.stateAt(call).configurationType
            ?.toDescriptionKeywordOrNull()
        return XMakeDeclaredNames.entryKeywordOf(calleeName, scopeName)
    }
}
