package io.xmake.lang.xmake.analysis.imports.syntax

/**
 * Failure while parsing an import/inherit module request.
 *
 * This is a script-module subsystem fact. Catalog refresh failures and final
 * diagnostics use their own contracts and must not be represented here.
 */
class ModuleImportParseException(
    message: String,
    cause: Throwable? = null
) : Exception("Import parse error: $message", cause)
