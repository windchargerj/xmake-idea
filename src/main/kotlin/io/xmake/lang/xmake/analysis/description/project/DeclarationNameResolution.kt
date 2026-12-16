package io.xmake.lang.xmake.analysis.description.project

import io.xmake.lang.xmake.analysis.description.project.XMakeDeclarations.DeclarationKey
import io.xmake.lang.xmake.analysis.lookup.DomainRoot

/** A declaration string split into its explicit namespace segments and short name. */
internal data class QualifiedName(
    val namespaceSegments: List<String>,
    val shortName: String,
)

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

/** Xmake checks the name as written first, even for `a::lib`. Only a miss tries the
 *  exact current namespace as a prefix. Parent namespaces are never searched. */
internal fun resolveDeclarationKey(
    kind: String,
    namespacePath: List<String>,
    content: String,
    keys: Set<DeclarationKey>,
): DeclarationKey? {
    val name = qualifiedNameOrNull(content) ?: return null
    val original = DeclarationKey(kind, name.namespaceSegments, name.shortName)
    if (original in keys) return original
    if (namespacePath.isEmpty()) return null
    return original.copy(namespacePath = namespacePath + name.namespaceSegments).takeIf { it in keys }
}

/** Every load and caller must resolve, and all must name the same object. */
internal inline fun <T> List<T>.commonTarget(resolve: (T) -> DeclarationKey?): DeclarationKey? {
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
