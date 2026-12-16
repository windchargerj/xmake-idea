package io.xmake.lang.xmake.ide.reference

import com.intellij.psi.PsiElement
import com.intellij.util.concurrency.annotations.RequiresReadLock
import io.xmake.lang.lua.psi.LuaString
import io.xmake.lang.xmake.analysis.description.project.XMakeDeclarations

/** A string that names something the project declares, `add_deps("core")`, read back to the call
 *  that declares it. The declaration is selected by kind, namespace path and name, so names in
 *  different namespaces do not capture each other. */
internal object XMakeDeclarationReferenceResolver {

    @RequiresReadLock
    fun isReferenceCandidate(string: LuaString): Boolean {
        assertReadAccessAndNotCanceled()
        return XMakeDeclarations.isReferenceString(string)
    }

    @RequiresReadLock
    fun resolve(string: LuaString): PsiElement? {
        assertReadAccessAndNotCanceled()
        if (!string.isValid) return null
        val project = string.project
        if (project.isDisposed) return null
        return XMakeDeclarations.navigationTarget(project, string)
    }
}
