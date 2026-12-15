package io.xmake.lang.xmake.analysis.description.project

import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiManager
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.psi.LuaArgs
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaString
import io.xmake.lang.lua.psi.shape.LuaStaticStringLiterals
import io.xmake.lang.xmake.analysis.calls.PsiPlainXMakeCallEligibility
import java.util.TreeSet

/** What the project declares, and which arguments of its calls name it. The files it is declared
 *  in are the ones xmake loads ([DescriptionFiles]). */
internal object XMakeDeclaredNames {

    /** The directory of the project's root `xmake.lua`; null when no directory
     *  up the tree holds one. */
    fun rootDirectory(place: PsiElement): VirtualFile? = DescriptionFiles.rootDirectory(place)

    /** The APIs whose arguments name what the project declares, by the keyword that declares
     *  it; `add_deps` names what the scope it is written in declares, `target` at the root. */
    private val declaredBy: Map<String, (String?) -> String> = mapOf(
        "add_deps" to { scopeName -> scopeName ?: "target" },
        "add_options" to { "option" },
        "set_options" to { "option" },
        "add_rules" to { "rule" },
        "set_rules" to { "rule" },
        "add_packages" to { "package" },
        "add_requires" to { "package" },
        "add_requireconfs" to { "package" },
    )

    /** Every API whose arguments name what the project declares. */
    val nameApis: Set<String> get() = declaredBy.keys

    /** The keyword whose declarations the arguments of [calleeName] name inside the scope
     *  [scopeName] names; null when the arguments name nothing the project declares. */
    fun entryKeywordOf(calleeName: String, scopeName: String?): String? = declaredBy[calleeName]?.invoke(scopeName)

    /** Names declared by `<entryKeyword>("name")` calls across the project's description files
     *  (the root `xmake.lua` and every file it reaches through `includes`), in name order. */
    fun declared(place: PsiElement, entryKeyword: String): List<String> {
        val names = TreeSet<String>()
        visitNameArguments(place, entryKeyword) { _, _, name ->
            LuaStaticStringLiterals.contentText(name)?.let(names::add)
            false
        }
        return names.toList()
    }

    /** The name argument of the call that declares [name] with [entryKeyword]. In an included
     *  `.lua` file the IDE does not read as xmake it is the place of the name in the file the IDE
     *  does read, or that file where the IDE reads no finer than the whole text. */
    fun declaration(project: Project, place: PsiElement, entryKeyword: String, name: String): PsiElement? {
        var declaration: PsiElement? = null
        visitNameArguments(place, entryKeyword) { virtualFile, file, nameArgument ->
            if (LuaStaticStringLiterals.contentText(nameArgument) != name) {
                false
            } else {
                val start = nameArgument.textRange.startOffset
                val read = if (file.virtualFile == null) PsiManager.getInstance(project).findFile(virtualFile) else null
                declaration = read?.findElementAt(start)?.takeIf { it.textRange.startOffset == start }
                    ?: read ?: nameArgument
                true
            }
        }
        return declaration
    }

    /** The keywords whose call declares what the name APIs refer to: `target`, `option`, `rule`, `package`. */
    private val entryKeywords: Set<String> = declaredBy.values.map { it(null) }.toSet()

    /** The name argument of a declaring call that [element] is written in, `target("core")`,
     *  when nothing in it needs an escape, which is the only way the IDE reads a name back from a
     *  string; null anywhere else, a use of the name included. */
    fun declarationNameAround(element: PsiElement): LuaString? {
        val string = PsiTreeUtil.getParentOfType(element, LuaString::class.java, false) ?: return null
        val call = PsiTreeUtil.getParentOfType(string, LuaFunctionCall::class.java, false) ?: return null
        if (call.calleeName !in entryKeywords || PsiPlainXMakeCallEligibility.isProvenNonPlainOrShadowedCall(call)) {
            return null
        }
        val name = PsiTreeUtil.findChildOfType(call, LuaArgs::class.java)
            ?.let { PsiTreeUtil.findChildOfType(it, LuaString::class.java) }
        return string.takeIf { it === name && LuaStaticStringLiterals.exactUnescapedStaticContentRange(it) != null }
    }

    /** The keyword whose call declares the name written in [declaration], `target`; null for
     *  anything else. */
    fun keywordOf(declaration: LuaString): String? =
        PsiTreeUtil.getParentOfType(declaration, LuaFunctionCall::class.java, false)
            ?.takeUnless { PsiPlainXMakeCallEligibility.isProvenNonPlainOrShadowedCall(it) }
            ?.calleeName
            ?.takeIf { it in entryKeywords }

    /** Calls [visit] with every description file of the project [place] is in (the root
     *  `xmake.lua` and every file it reaches through `includes`) until [visit] returns true. An
     *  included `.lua` file the IDE does not associate with the xmake language is parsed on demand. */
    fun visitDescriptionFiles(place: PsiElement, visit: (VirtualFile, PsiFile) -> Boolean) {
        for (file in DescriptionFiles.of(place)) {
            if (visit(file.source, file.psi)) return
        }
    }

    /** Calls [visit] with the name argument of every `<entryKeyword>("name")` call in the
     *  project's description files, until [visit] returns true. */
    private fun visitNameArguments(
        place: PsiElement,
        entryKeyword: String,
        visit: (VirtualFile, PsiFile, LuaString) -> Boolean,
    ) {
        visitDescriptionFiles(place) { includedIn, file ->
            for (call in PsiTreeUtil.findChildrenOfType(file, LuaFunctionCall::class.java)) {
                if (call.calleeName != entryKeyword || PsiPlainXMakeCallEligibility.isProvenNonPlainOrShadowedCall(call)) {
                    continue
                }
                val name = PsiTreeUtil.findChildOfType(call, LuaArgs::class.java)
                    ?.let { PsiTreeUtil.findChildOfType(it, LuaString::class.java) }
                if (name != null && visit(includedIn, file, name)) return@visitDescriptionFiles true
            }
            false
        }
    }
}
