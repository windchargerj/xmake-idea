package io.xmake.lang.xmake.ide.reference

import com.intellij.psi.PsiFileSystemItem
import com.intellij.psi.PsiManager
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.psi.util.PsiTreeUtil.isAncestor
import com.intellij.util.concurrency.annotations.RequiresReadLock
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaString
import io.xmake.lang.lua.psi.shape.LuaStaticStringLiterals
import io.xmake.lang.xmake.analysis.description.project.DescriptionModel
import io.xmake.lang.xmake.analysis.imports.syntax.PsiScriptImportCallParser
import io.xmake.lang.xmake.analysis.modules.ImportModuleFileResolver
import io.xmake.lang.xmake.analysis.modules.LocalModuleSearch

/** What xmake finds for the module path of an `import`, found the way the analysis reads the
 *  module. */
internal object XMakeImportReferenceResolver {

    @RequiresReadLock
    fun isReferenceCandidate(string: LuaString): Boolean {
        assertReadAccessAndNotCanceled()
        return LuaStaticStringLiterals.exactUnescapedStaticContentText(string) != null && importCall(string) != null
    }

    /** The module's file, its directory when the module is one, or null for a path xmake finds
     *  nothing for. */
    @RequiresReadLock
    fun resolve(string: LuaString): PsiFileSystemItem? {
        assertReadAccessAndNotCanceled()
        if (!string.isValid || string.project.isDisposed) return null
        val call = importCall(string) ?: return null
        val imported = PsiScriptImportCallParser.parse(call).getOrNull() ?: return null
        val found = ImportModuleFileResolver.resolveModuleFile(
            modulePath = imported.modulePath.value,
            search = LocalModuleSearch(
                scriptDirectory = ImportModuleFileResolver.scriptDirectoryOf(string),
                rootDir = imported.rootDir,
                noLocal = imported.noLocal,
                moduleDirectories = DescriptionModel.forPlace(string)?.moduleDirectories.orEmpty(),
            ),
            project = string.project,
        )?.file?.takeIf { it.isValid } ?: return null
        val psiManager = PsiManager.getInstance(string.project)
        return (if (found.isDirectory) psiManager.findDirectory(found) else psiManager.findFile(found))
            ?.takeIf { it.isValid }
    }

    /** The `import` or `inherit` call that takes [string] as its module path. */
    private fun importCall(string: LuaString): LuaFunctionCall? {
        val call = PsiTreeUtil.getParentOfType(string, LuaFunctionCall::class.java, false) ?: return null
        if (call.arguments.firstOrNull()?.let { isAncestor(it, string, false) } != true) return null
        return call.takeIf { PsiScriptImportCallParser.isImportCall(it) }
    }
}
