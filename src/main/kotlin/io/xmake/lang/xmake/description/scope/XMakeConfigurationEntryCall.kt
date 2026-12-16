package io.xmake.lang.xmake.description.scope

internal data class XMakeConfigurationEntryCall(
    val functionName: String,
    val scopeKind: ConfigurationDomainType,
    val nameArgument: NameArgument,
    val bodyShape: BodyShape
) {
    val opensScope: Boolean
        get() = nameArgument !is NameArgument.Invalid

    val isRecoveredScope: Boolean
        get() = when (nameArgument) {
            NameArgument.Missing -> true
            is NameArgument.StaticString -> nameArgument.value.isBlank()
            else -> false
        }

    val entryIssueMessage: String?
        get() = when (nameArgument) {
            NameArgument.Missing -> "$functionName() requires a name."
            is NameArgument.StaticString -> {
                if (nameArgument.value.isBlank()) "$functionName() name must not be empty." else null
            }

            NameArgument.Root, NameArgument.Dynamic -> null
            NameArgument.Invalid -> "$functionName() name must be a string."
        }

    /** Xmake closes the scope for a dictionary (index 1 is nil) or a function body. */
    val closesScopeOnReturn: Boolean
        get() = bodyShape == BodyShape.TABLE || bodyShape == BodyShape.FUNCTION

    sealed interface NameArgument {
        /** A complete zero-argument call selects the root of this configuration kind. */
        data object Root : NameArgument
        /** The parser could not establish a complete argument list. */
        data object Missing : NameArgument
        data class StaticString(val value: String) : NameArgument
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
