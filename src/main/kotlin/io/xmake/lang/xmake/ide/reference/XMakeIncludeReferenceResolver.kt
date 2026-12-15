package io.xmake.lang.xmake.ide.reference

import com.intellij.psi.PsiFile
import com.intellij.psi.PsiManager
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.psi.util.PsiTreeUtil.isAncestor
import com.intellij.util.concurrency.annotations.RequiresReadLock
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaString
import io.xmake.lang.lua.psi.shape.LuaStaticStringLiterals
import io.xmake.lang.xmake.analysis.context.PsiDomainContextQuery
import io.xmake.lang.xmake.analysis.description.project.DESCRIPTION_INCLUDE_CALL_NAMES
import io.xmake.lang.xmake.analysis.description.project.DescriptionIncludesCallObserver
import io.xmake.lang.xmake.analysis.description.project.DescriptionIncludesLoads
import io.xmake.lang.xmake.catalog.api.DomainKind
import io.xmake.lang.xmake.language.source.FileIdentity

internal object XMakeIncludeReferenceResolver {

    @RequiresReadLock
    fun isReferenceCandidate(element: LuaString): Boolean {
        assertReadAccessAndNotCanceled()
        if (LuaStaticStringLiterals.exactUnescapedStaticContentText(element) == null) {
            return false
        }
        val call = enclosingIncludeCall(element) ?: return false
        if (includeArgumentOrdinal(element) == null) return false
        val containingFile = element.containingFile ?: return false
        val currentVirtualFile = containingFile.virtualFile
            ?.takeIf { it.isValid && !it.isDirectory }
            ?: return false
        return DescriptionIncludesCallObserver.observe(
            call,
            FileIdentity(currentVirtualFile.path),
        ) != null
    }

    /** The files xmake loads for the string, in path order: none for a path that names none the
     *  IDE can place, or that names only the file it is written in. */
    @RequiresReadLock
    fun resolveAll(element: LuaString): List<PsiFile> {
        assertReadAccessAndNotCanceled()
        if (!element.isValid) return emptyList()
        val project = element.project
        if (project.isDisposed) return emptyList()
        val containingFile = element.containingFile
        if (!containingFile.isValid || containingFile.project !== project) return emptyList()

        val requestedSubpath = LuaStaticStringLiterals.exactUnescapedStaticContentText(element)
            ?: return emptyList()
        val call = enclosingIncludeCall(element) ?: return emptyList()
        val argumentOrdinal = includeArgumentOrdinal(element) ?: return emptyList()
        val currentVirtualFile = containingFile.virtualFile
            ?.takeIf { it.isValid && !it.isDirectory }
            ?: return emptyList()

        val load = DescriptionIncludesLoads.of(call, currentVirtualFile)
            ?.firstOrNull { it.argumentOrdinal == argumentOrdinal && it.requestedSubpath == requestedSubpath }
            ?: return emptyList()

        val psiManager = PsiManager.getInstance(project)
        return load.files.mapNotNull { file ->
            psiManager.findFile(file)?.takeIf { it.isValid && it.project === project }
        }
    }

    private fun includeArgumentOrdinal(element: LuaString): Int? {
        val call = enclosingIncludeCall(element) ?: return null
        return call.arguments.indexOfFirst { argument -> isAncestor(argument, element, false) }
            .takeIf { it >= 0 }
    }

    private fun enclosingIncludeCall(element: LuaString): LuaFunctionCall? {
        val call = PsiTreeUtil.getParentOfType(element, LuaFunctionCall::class.java, false)
            ?: return null
        if (call.calleeName !in DESCRIPTION_INCLUDE_CALL_NAMES) return null
        val domain = PsiDomainContextQuery.stateAt(call).domain
        if (domain != DomainKind.DESCRIPTION && domain != DomainKind.CONFIGURATION) {
            return null
        }
        return call
    }
}
