package io.xmake.lang.xmake.script.instances

/**
 * Type-safe wrapper for XMake instance type names.
 *
 * Provides compile-time type safety with zero runtime overhead through inline value class.
 * Prevents accidental confusion between instance type names and other string types like
 * module paths, API names, or identifiers.
 *
 * @property value The underlying instance type name string
 */
@JvmInline
value class InstanceType(val value: String) {
    init {
        require(value.isNotBlank()) { "Instance type must not be blank" }
    }

    override fun toString(): String = value
}
