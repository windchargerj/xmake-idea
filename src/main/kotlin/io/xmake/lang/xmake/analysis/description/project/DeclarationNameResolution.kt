package io.xmake.lang.xmake.analysis.description.project

import io.xmake.lang.xmake.analysis.description.project.XMakeDeclarations.DeclarationKey
import io.xmake.lang.xmake.analysis.scopes.model.DomainRoot

/** The explicit qualifier and short name shared by declaration and reference strings. */
internal data class QualifiedName(
    val namespaceSegments: List<String>,
    val shortName: String,
) {
    /** A declaration always extends its enclosing namespace, including for `target("a::lib")`. */
    fun declarationKey(kind: String, namespacePath: List<String>): DeclarationKey =
        DeclarationKey(kind, namespacePath + namespaceSegments, shortName)
}

/** Splits a short or qualified name. Empty segments do not identify an object. */
internal fun qualifiedNameOrNull(content: String): QualifiedName? {
    if (content.isBlank()) return null
    if ("::" !in content) return QualifiedName(emptyList(), content)
    val segments = content.split("::")
    if (segments.any { it.isBlank() }) return null
    return QualifiedName(
        namespaceSegments = segments.dropLast(1),
        shortName = segments.last(),
    )
}

/** A reference such as `add_deps("a::lib")` in one caller's namespace. */
internal data class NameLookup(
    val kind: String,
    val namespacePath: List<String>,
    val content: String,
) {
    fun rewrittenForRename(newName: String): NameLookup = copy(content = withShortName(content, newName))

    /** Try the spelling as written, then the exact caller namespace. Never search parents. */
    fun resolveIn(keys: Set<DeclarationKey>): DeclarationKey? {
        val name = qualifiedNameOrNull(content) ?: return null
        val absolute = DeclarationKey(kind, name.namespaceSegments, name.shortName)
        if (absolute in keys) return absolute
        if (namespacePath.isEmpty()) return null
        return name.declarationKey(kind, namespacePath).takeIf { it in keys }
    }
}

/** Every load and caller must resolve, and all must name the same object. */
internal inline fun <T> Collection<T>.commonTarget(resolve: (T) -> DeclarationKey?): DeclarationKey? {
    var target: DeclarationKey? = null
    for (item in this) {
        val resolved = resolve(item) ?: return null
        if (target != null && target != resolved) return null
        target = resolved
    }
    return target
}

internal fun DomainRoot.localNamespacePath(): List<String>? =
    when (this) {
        DomainRoot.Global -> emptyList()
        is DomainRoot.Namespace -> identityPath
        DomainRoot.Unknown -> null
    }

/** The content a name takes when its last segment is renamed to [newName]. */
internal fun withShortName(content: String, newName: String): String =
    if ("::" in content) content.substringBeforeLast("::") + "::" + newName else newName
