package io.xmake.lang.xmake.description.scope

internal data class XMakeConfigurationEntryCall(
    val functionName: String,
    val type: ConfigurationDomainType,
    val nameArgument: NameArgument,
    val bodyShape: BodyShape
) {
    val opensConfigurationFrame: Boolean
        get() = nameArgument !is NameArgument.Invalid

    val usesRecoveryFrame: Boolean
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

            NameArgument.Dynamic -> null
            NameArgument.Invalid -> "$functionName() name must be a string."
        }

    val isSelfClosingConfiguration: Boolean
        get() = bodyShape != BodyShape.PERSISTENT

    sealed interface NameArgument {
        data object Missing : NameArgument
        data class StaticString(val value: String) : NameArgument
        data object Dynamic : NameArgument
        data object Invalid : NameArgument
    }

    enum class BodyShape {
        PERSISTENT,
        TABLE,
        FUNCTION,
        DYNAMIC
    }
}
