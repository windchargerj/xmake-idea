package io.xmake.lang.xmake.analysis.diagnostics

/** The family a diagnostic belongs to, in xmake's own error vocabulary.
 *
 *  xmake's interpreter (`core/base/interpreter.lua`) reports a name-level problem as
 *  `unknown interface: x(), please check the api name or its scope` -- and because every
 *  scope has its own interpreter and API set, that one message covers both a name that
 *  exists nowhere and an API that exists but sits in another scope. It reports an unknown
 *  scope-table key as `unknown key for scope("name")`. These are one family: the name or
 *  its usage does not resolve here. Structural breakage is the other family: the Lua
 *  parser's own errors. Warnings (deprecated APIs, unknown policies) are a third. */
enum class XMakeDiagnosticKind {
    /** A name or its usage does not resolve in this scope: an API outside its domain, an
     *  unknown scope-table key, a label rule. xmake: `unknown interface` / `unknown key`. */
    VALIDATION_ERROR,

    /** A variable no declaration answers. */
    UNRESOLVED_VARIABLE,

    /** A function no declaration or API answers. xmake: `unknown interface`. */
    UNRESOLVED_FUNCTION,

    /** A call to an API xmake still runs but tells the user not to write, such as the
     *  `add_subdirs`/`add_subfiles` aliases of `includes` (`core/base/interpreter.lua` emits
     *  `... is deprecated, please uses ... instead of it`). Rendered like Kotlin renders a
     *  deprecated symbol: struck through. */
    DEPRECATION;

    /** Whether the editor paints this kind as an unresolved name (red text) rather than a
     *  structural error (wave). */
    val isUnresolvedFamily: Boolean
        get() = when (this) {
            VALIDATION_ERROR, UNRESOLVED_VARIABLE, UNRESOLVED_FUNCTION -> true
            DEPRECATION -> false
        }
}
