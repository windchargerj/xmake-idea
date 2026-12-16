package io.xmake.lang.xmake.ide.reference

import com.intellij.psi.PsiFile
import com.intellij.psi.PsiManager
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.psi.util.PsiTreeUtil.isAncestor
import com.intellij.util.concurrency.annotations.RequiresReadLock
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaString
import io.xmake.lang.lua.psi.shape.LuaStaticStringLiterals
import io.xmake.lang.lua.psi.shape.LuaStaticTableConstructors
import io.xmake.lang.xmake.analysis.context.domainState
import io.xmake.lang.xmake.analysis.description.project.DESCRIPTION_INCLUDE_CALL_NAMES
import io.xmake.lang.xmake.analysis.description.project.IncludeCallParser
import io.xmake.lang.xmake.analysis.description.project.IncludePathResolver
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
        if (includeArgumentIndex(call, element) == null) return false
        val containingFile = element.containingFile ?: return false
        val currentVirtualFile = containingFile.virtualFile
            ?.takeIf { it.isValid && !it.isDirectory }
            ?: return false
        return IncludeCallParser.parse(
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

        val pathText = LuaStaticStringLiterals.exactUnescapedStaticContentText(element)
            ?: return emptyList()
        val call = enclosingIncludeCall(element) ?: return emptyList()
        val argumentIndex = includeArgumentIndex(call, element) ?: return emptyList()
        val currentVirtualFile = containingFile.virtualFile
            ?.takeIf { it.isValid && !it.isDirectory }
            ?: return emptyList()

        val resolution = IncludePathResolver.resolve(call, currentVirtualFile)
            ?.firstOrNull { it.argumentIndex == argumentIndex && it.pathText == pathText }
            ?: return emptyList()

        val psiManager = PsiManager.getInstance(project)
        return resolution.files.mapNotNull { file ->
            psiManager.findFile(file)?.takeIf { it.isValid && it.project === project }
        }
    }

    /** A keyed field can have the same text as a positional path in the same table. */
    private fun includeArgumentIndex(call: LuaFunctionCall, element: LuaString): Int? {
        val ordinal = call.arguments.indexOfFirst { isAncestor(it, element, false) }
        val argument = call.arguments.getOrNull(ordinal) ?: return null
        if (LuaStaticStringLiterals.exactUnescapedStaticContentText(argument) != null) return ordinal
        val table = LuaStaticTableConstructors.table(argument) ?: return null
        val paths = LuaStaticTableConstructors.positionalStringExpressions(table) ?: return null
        return ordinal.takeIf { paths.any { it === element } }
    }

    private fun enclosingIncludeCall(element: LuaString): LuaFunctionCall? {
        val call = PsiTreeUtil.getParentOfType(element, LuaFunctionCall::class.java, false)
            ?: return null
        if (call.calleeName !in DESCRIPTION_INCLUDE_CALL_NAMES) return null
        val domain = call.domainState().domain
        if (domain != DomainKind.DESCRIPTION && domain != DomainKind.CONFIGURATION) {
            return null
        }
        return call
    }
}
