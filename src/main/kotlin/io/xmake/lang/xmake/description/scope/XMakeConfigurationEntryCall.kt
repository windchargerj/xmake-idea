package io.xmake.lang.xmake.description.scope

internal data class XMakeConfigurationEntryCall(
    val functionName: String,
    val scopeKind: ConfigurationScopeKind,
    val nameArgument: NameArgument,
    val bodyShape: BodyShape,
    private val nameContext: NameContext,
) {
    /** Xmake prefixes the namespace before validating the name. Both ns::1 and ns:: load. */
    enum class NameContext { GLOBAL, POSSIBLY_NAMESPACED }

    val opensScope: Boolean
        get() = when (nameArgument) {
            NameArgument.Invalid -> false
            NameArgument.Number -> nameContext != NameContext.GLOBAL
            else -> true
        }

    private val emptyTargetName: Boolean
        get() = nameContext == NameContext.GLOBAL && scopeKind == ConfigurationScopeKind.TARGET &&
            nameArgument is NameArgument.StaticString && nameArgument.exactValue == ""

    val isRecoveredScope: Boolean
        get() = nameArgument == NameArgument.Incomplete || emptyTargetName

    val entryIssueMessage: String?
        get() = when {
            !opensScope -> "$functionName() name must be a string."
            emptyTargetName -> "$functionName() name must not be empty."
            else -> null
        }

    /** Xmake closes the scope for a dictionary (index 1 is nil) or a function body. */
    val closesScopeOnReturn: Boolean
        get() = bodyShape == BodyShape.TABLE || bodyShape == BodyShape.FUNCTION

    sealed interface NameArgument {
        /** A complete zero-argument call selects the root of this configuration kind. */
        data object Root : NameArgument
        /** The parser could not establish a complete argument list. */
        data object Incomplete : NameArgument
        /** Keep the spelling for table diagnostics even when escapes make the value unknown. */
        data class StaticString(val value: String, val exactValue: String?) : NameArgument
        data object Number : NameArgument
        data object Dynamic : NameArgument
        data object Invalid : NameArgument
    }

    enum class BodyShape {
        PERSISTENT,
        /** A table known to satisfy xmake's table.is_dictionary. */
        TABLE,
        ARRAY,
        FUNCTION,
        DYNAMIC
    }
}
