package io.xmake.lang.xmake.script.modules

/**
 * Open identity for an Xmake script module path.
 *
 * Accepted text is retained exactly without parsing, normalization, or
 * canonicalization. Blank rejection is a plugin-local defensive invariant,
 * not an Xmake module-name validity rule.
 */
@JvmInline
value class ModulePath(val value: String) {
    init {
        require(value.isNotBlank()) { "Module path must not be blank" }
    }

    override fun toString(): String = value
}
