package io.xmake.lang.xmake.ide.completion.candidates

import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VfsUtil
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.xmake.analysis.context.PsiDomainContextQuery
import io.xmake.lang.xmake.analysis.description.project.XMakeDeclaredNames
import io.xmake.lang.xmake.catalog.api.DomainKind
import io.xmake.lang.xmake.ide.completion.context.CompletionContext

internal object XMakePathCompletionSource {

    /**
     * The files and directories inside the directory typed so far, next to the current
     * script: xmake resolves such paths against the script's directory. An absolute
     * directory and the `$(projectdir)` / `$(scriptdir)` macros resolve the way xmake's
     * path translation does. The script itself stays out of its own suggestions.
     * Null where no directory answers, so nothing lands and the result stays open.
     */
    fun pathCompletions(context: CompletionContext.ArgumentValue): List<XMakeCompletionCandidate>? {
        val token = context.token
        if (context.calleeName == "includes" && !isDescriptionCall(token)) {
            return null
        }
        val scriptFile = token.containingFile?.virtualFile
        val scriptDirectory = scriptFile?.parent?.takeIf { it.isValid && it.isDirectory } ?: return null

        val prefix = context.prefix.replace('\\', '/')
        val directoryPrefix = prefix.substringBeforeLast('/', "")
        val namePrefix = prefix.substringAfterLast('/')
        val directory = typedDirectory(directoryPrefix, scriptDirectory, token)?.takeIf { it.isDirectory } ?: return null
        return directory.children
            .filter { it.isValid && it.url != scriptFile.url && it.name.startsWith(namePrefix, ignoreCase = true) }
            .map { if (directoryPrefix.isEmpty()) it.name else "$directoryPrefix/${it.name}" }
            .map { if (directory.findChild(it.substringAfterLast('/'))?.isDirectory == true) "$it/" else it }
            .sorted()
            .map(XMakeCompletionCandidate::FilePath)
    }

    /** The directory a typed path points to: next to the script unless it is
     * absolute or starts with a `$(macro)` xmake expands (`projectdir`,
     *  `scriptdir`); null for any other macro, which the IDE cannot evaluate. */
    private fun typedDirectory(typed: String, scriptDirectory: VirtualFile, place: PsiElement): VirtualFile? {
        if (typed.isEmpty()) {
            return scriptDirectory
        }
        val macroEnd = if (typed.startsWith("\$(")) typed.indexOf(')') else -1
        if (macroEnd >= 0) {
            val base = when (typed.substring(2, macroEnd)) {
                "projectdir" -> XMakeDeclaredNames.rootDirectory(place)
                "scriptdir" -> scriptDirectory
                else -> return null
            } ?: return null
            return VfsUtil.findRelativeFile(typed.substring(macroEnd + 1).trimStart('/'), base)
        }
        if (typed.startsWith("/") || Regex("^[A-Za-z]:/").containsMatchIn(typed)) {
            return LocalFileSystem.getInstance().findFileByPath(typed)
        }
        return VfsUtil.findRelativeFile(typed, scriptDirectory)
    }

    private fun isDescriptionCall(token: PsiElement): Boolean {
        val call = PsiTreeUtil.getParentOfType(token, LuaFunctionCall::class.java) ?: return false
        val domain = PsiDomainContextQuery.stateAt(call).domain
        return domain == DomainKind.DESCRIPTION || domain == DomainKind.CONFIGURATION
    }
}
