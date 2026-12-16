package io.xmake.lang.xmake.script.instances

@JvmInline
value class InstanceType(val value: String) {
    init {
        require(value.isNotBlank()) { "Instance type must not be blank" }
    }

    override fun toString(): String = value
}
