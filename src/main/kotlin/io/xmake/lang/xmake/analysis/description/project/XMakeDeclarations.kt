package io.xmake.lang.xmake.analysis.description.project

import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiManager
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.psi.LuaString
import io.xmake.lang.lua.psi.shape.LuaStaticStringLiterals

/** Queries for targets, options, rules and packages declared under one root `xmake.lua`. */
internal object XMakeDeclarations {

    /** Reopening a namespace preserves object identity across files and loads. */
    internal data class DeclarationKey(
        val kind: String,
        val namespacePath: List<String>,
        val name: String,
    )

    /** One declaration name in one description file and load event. */
    internal data class DeclarationSite(
        val key: DeclarationKey,
        val string: LuaString,
        val source: VirtualFile?,
        /** The complete declaration string content before splitting off a `::` qualifier. */
        val content: String = LuaStaticStringLiterals.exactUnescapedStaticContentText(string).orEmpty(),
        /** The load event that executes this declaration. */
        val load: DescriptionLoadEvent? = null,
    )

    /** One reference name in one description file, with the object it resolved to. */
    internal data class ResolvedReference(
        val key: DeclarationKey,
        val string: LuaString,
        val source: VirtualFile?,
    )

    /** The directory of the project's root `xmake.lua`; null when no directory
     *  up the tree holds one. */
    fun rootDirectory(place: PsiElement): VirtualFile? = DescriptionFiles.rootDirectory(place)

    /** Every API whose arguments name what the project declares. */
    val referenceApis: Set<String>
        get() = ProjectDeclarationIndex.referenceApis

    /** add_deps follows the caller's scope kind, while add_options always names options. */
    fun referencedKind(calleeName: String, scopeKind: String?): String? =
        ProjectDeclarationIndex.referencedKind(calleeName, scopeKind)

    /** Completion shows each short name once, even when several namespaces declare it. */
    fun shortNames(place: PsiElement, kind: String): List<String> =
        ProjectDeclarationIndex.forPlace(place).declarationKeys
            .asSequence()
            .filter { it.kind == kind }
            .mapTo(sortedSetOf()) { it.name }
            .toList()

    /** Declaration keys (kind, namespace path and short name), sorted for stable
     *  presentation and rename use. Null [kind] returns every declaration kind. */
    internal fun keys(
        place: PsiElement,
        kind: String? = null,
    ): List<DeclarationKey> =
        ProjectDeclarationIndex.forPlace(place).declarationKeys
            .asSequence()
            .filter { kind == null || it.kind == kind }
            .sortedWith(
                compareBy<DeclarationKey>(
                    { it.kind },
                    { it.namespacePath.joinToString("::") },
                    { it.name },
                ),
            )
            .toList()

    /** All declarations of the project's description files, including repeated load events. */
    internal fun declarationSites(place: PsiElement): List<DeclarationSite> =
        ProjectDeclarationIndex.forPlace(place).declarationSites

    /** The declarations of [key] across the description files. Reopened namespaces and repeated
     *  loads keep every declaration site of one object. */
    internal fun declarationSitesOf(place: PsiElement, key: DeclarationKey): List<DeclarationSite> =
        ProjectDeclarationIndex.forPlace(place).declarationSitesOf(key)

    /** The object a `target("core")`/`target("a::core")`-like declaration string declares. */
    internal fun keyForDeclaration(string: LuaString): DeclarationKey? =
        ProjectDeclarationIndex.forPlace(string).declarationKeyFor(string)

    /** The object an `add_deps("core")`/`add_deps("a::core")`-like reference resolves to. */
    internal fun keyForReference(string: LuaString): DeclarationKey? =
        ProjectDeclarationIndex.forPlace(string).resolvedKeyFor(string)

    /** Every resolved reference string of the description files paired with its object. */
    internal fun resolvedReferences(place: PsiElement): List<ResolvedReference> =
        ProjectDeclarationIndex.forPlace(place).resolvedReferences

    /** The complete rename impact for [key] -> [newName], computed once by the shared index. */
    internal fun renameImpact(place: PsiElement, key: DeclarationKey, newName: String): RenameImpact =
        ProjectDeclarationIndex.forPlace(place).renameImpact(key, newName)

    /** Existing reference strings that would start naming the renamed object after [key] changes
     *  its name to [newName]. */
    internal fun referencesCapturedByRename(place: PsiElement, key: DeclarationKey, newName: String): List<String> =
        renameImpact(place, key, newName).captured

    /** Reference strings that refer to [key] now but would no longer refer to it after it is
     *  renamed to [newName] and their qualified name is rewritten with it. */
    internal fun referencesInvalidatedByRename(place: PsiElement, key: DeclarationKey, newName: String): List<String> =
        renameImpact(place, key, newName).invalidated

    /** Reference strings whose possible interpretations disagree and include [key] or would name
     *  it after renaming, so an automatic rewrite could corrupt another calling scope. */
    internal fun ambiguousRenameReferences(place: PsiElement, key: DeclarationKey, newName: String): List<String> =
        renameImpact(place, key, newName).ambiguous

    internal fun renamedReferenceContent(string: LuaString, newName: String): String? =
        renamedContent(string, newName)

    internal fun renamedDeclarationContent(string: LuaString, newName: String): String? =
        renamedContent(string, newName)

    /** Both declarations and references keep any explicit namespace qualifier. */
    private fun renamedContent(string: LuaString, newName: String): String? =
        LuaStaticStringLiterals.exactUnescapedStaticContentText(string)
            ?.let { withShortName(it, newName) }

    /** The content a declaration name takes when its short name is renamed to [newName]. */
    internal fun renamedDeclarationContent(content: String, newName: String): String =
        withShortName(content, newName)

    /** Whether the project already declares an object of the same kind, namespace and [newName]. */
    internal fun hasNameConflict(place: PsiElement, key: DeclarationKey, newName: String): Boolean =
        key.copy(name = newName) in ProjectDeclarationIndex.forPlace(place).declarationKeys

    /** Only a complete, unescaped first argument can be a declaration name. */
    fun declarationStringAt(element: PsiElement): LuaString? {
        val string = PsiTreeUtil.getParentOfType(element, LuaString::class.java, false) ?: return null
        return string.takeIf { ProjectDeclarationIndex.declarationCallOf(it) != null }
    }

    /** The keyword whose call declares the name written in [declaration], `target`; null for
     *  anything else. */
    fun declarationKindOf(declaration: LuaString): String? =
        ProjectDeclarationIndex.declarationCallOf(declaration)?.calleeName

    /** Calls [visit] with every description file of the project [place] is in (the root
     *  `xmake.lua` and every file it reaches through `includes`) until [visit] returns true. An
     *  included `.lua` file the IDE does not associate with the xmake language is parsed on demand. */
    fun visitDescriptionFiles(place: PsiElement, visit: (VirtualFile, PsiFile) -> Boolean) {
        for (file in DescriptionFiles.of(place)) {
            if (visit(file.virtualFile, file.psi)) return
        }
    }

    /** Whether [string] is a name argument of a name API that can refer to a declaration. */
    internal fun isReferenceString(string: LuaString): Boolean =
        ProjectDeclarationIndex.forPlace(string).isReferenceString(string)

    /** Resolves a reference string to the declaration name element it refers to. */
    internal fun navigationTarget(project: Project, string: LuaString): PsiElement? {
        val site = ProjectDeclarationIndex.forPlace(string).resolvedSiteFor(string) ?: return null
        return elementForSite(project, site)
    }

    /** For an on-demand parse, navigate to the same offset in the original Lua file. */
    private fun elementForSite(project: Project, site: DeclarationSite): PsiElement {
        val string = site.string
        if (string.containingFile?.virtualFile != null) return string
        val source = site.source ?: return string
        val file = PsiManager.getInstance(project).findFile(source) ?: return string
        val start = string.textRange.startOffset
        return file.findElementAt(start)?.takeIf { it.textRange.startOffset == start } ?: file
    }
}
