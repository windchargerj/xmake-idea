package io.xmake.lang.xmake.catalog.api

/** The kind of scope a location is in: the description file's own scope, a configuration scope
 *  (`target()` ... `target_end()` and its kin), or a sandboxed script callback. */
enum class DomainKind {
    DESCRIPTION,
    CONFIGURATION,
    SCRIPT,
    UNKNOWN
}
