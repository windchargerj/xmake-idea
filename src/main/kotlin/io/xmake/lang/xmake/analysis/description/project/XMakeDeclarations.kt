package io.xmake.lang.xmake.analysis.description.project

import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiElement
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

    /** One occurrence of a declaration name. */
    internal data class DeclarationSite(
        val key: DeclarationKey,
        val string: LuaString,
        val source: VirtualFile?,
        /** The complete declaration string content before splitting off a `::` qualifier. */
        val content: String = LuaStaticStringLiterals.exactUnescapedStaticContentText(string).orEmpty(),
        /** The load that owns the declaration site. */
        val load: FileLoad? = null,
    )

    /** Every API whose arguments name what the project declares. */
    val referenceApis: Set<String>
        get() = DeclarationIndexer.referenceApis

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
                compareBy(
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

    /** A declaration in a shared include can also declare another object on a different load. */
    internal fun declarationStringsForRename(place: PsiElement, key: DeclarationKey): List<LuaString> {
        val index = ProjectDeclarationIndex.forPlace(place)
        return index.declarationSitesOf(key)
            .map { it.string }
            .distinct()
            .filter { index.declarationKeyFor(it) == key }
    }

    /** The object a `target("core")`/`target("a::core")`-like declaration string declares. */
    internal fun keyForDeclaration(string: LuaString): DeclarationKey? =
        ProjectDeclarationIndex.forPlace(string).declarationKeyFor(string)

    /** One usage per physical string, only when every execution selects [key]. */
    internal fun referencesTo(place: PsiElement, key: DeclarationKey): List<ProjectDeclarationIndex.ReferenceSite> =
        ProjectDeclarationIndex.forPlace(place).referencesTo(key)

    /** The shared index caches recent rename previews for this project snapshot. */
    internal fun renameImpact(place: PsiElement, key: DeclarationKey, newName: String): RenameImpact =
        ProjectDeclarationIndex.forPlace(place).renameImpact(key, newName)

    /** Both declarations and references keep any explicit namespace qualifier. */
    internal fun renamedContent(string: LuaString, newName: String): String? =
        LuaStaticStringLiterals.exactUnescapedStaticContentText(string)
            ?.let { withShortName(it, newName) }

    /** The content a declaration name takes when its short name is renamed to [newName]. */
    internal fun renamedContent(content: String, newName: String): String =
        withShortName(content, newName)

    /** Whether the project already declares an object of the same kind, namespace and [newName]. */
    internal fun hasNameConflict(place: PsiElement, key: DeclarationKey, newName: String): Boolean =
        key.copy(name = newName) in ProjectDeclarationIndex.forPlace(place).declarationKeys

    /** Only a complete, unescaped first argument can be a declaration name. */
    fun declarationStringAt(element: PsiElement): LuaString? {
        val string = PsiTreeUtil.getParentOfType(element, LuaString::class.java, false) ?: return null
        return string.takeIf { DeclarationIndexer.declarationCallOf(it) != null }
    }

    /** Whether [string] is a name argument of a name API that can refer to a declaration. */
    internal fun isReferenceString(string: LuaString): Boolean =
        ProjectDeclarationIndex.forPlace(string).isReferenceString(string)

    /** Navigate to the first declaration only when all loads and callers agree on the target. */
    internal fun navigationTarget(project: Project, string: LuaString): PsiElement? {
        val site = ProjectDeclarationIndex.forPlace(string).navigationTarget(string) ?: return null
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
