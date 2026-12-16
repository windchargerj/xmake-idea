package io.xmake.lang.xmake.analysis.scopes.model

/** The namespace used to qualify names. A configuration or script can retain its enclosing namespace. */
sealed interface DomainRoot {

    data object Global : DomainRoot

    data class Namespace(
        val name: String?,
        val parent: DomainRoot = Global,
        val identity: String = name ?: "<anonymous>"
    ) : DomainRoot {

        val identityPath: List<String>
            get() = when (parent) {
                is Namespace -> parent.identityPath + identity
                Global, Unknown -> listOf(identity)
            }

        val depth: Int
            get() = when (parent) {
                is Namespace -> parent.depth + 1
                Global, Unknown -> 1
            }

        init {
            require(name == null || name.isNotBlank()) { "name must not be blank" }
            require(identity.isNotBlank()) { "identity must not be blank" }
        }
    }

    data object Unknown : DomainRoot
}

internal fun namespaceDepth(root: DomainRoot): Int =
    when (root) {
        DomainRoot.Global,
        DomainRoot.Unknown -> 0
        is DomainRoot.Namespace -> root.depth
    }
