package io.xmake.lang.xmake.script.modules

/** Preserves the original spelling, including leading dots used for relative imports. */
@JvmInline
value class ModulePath(val value: String) {
    init {
        require(value.isNotBlank()) { "Module path must not be blank" }
    }

    override fun toString(): String = value
}
