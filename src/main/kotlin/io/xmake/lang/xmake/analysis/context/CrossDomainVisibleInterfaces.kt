package io.xmake.lang.xmake.analysis.context

import io.xmake.lang.xmake.catalog.api.DescriptionApiRegistration

/**
 * Registration-driven cross-domain visibility policy.
 */
internal object CrossDomainVisibleInterfaces {

    fun isGlobalInterfaceVisibleInConfigurationDomain(
        registration: DescriptionApiRegistration,
    ): Boolean = when (registration) {
        DescriptionApiRegistration.INTERPRETER_BUILTIN_FUNCTION,
        DescriptionApiRegistration.INTERPRETER_ROOT_CONTROL,
        DescriptionApiRegistration.PROJECT_CUSTOM,
        -> true

        DescriptionApiRegistration.PROJECT_GENERATED,
        DescriptionApiRegistration.UNKNOWN,
        -> false
    }

    fun isBuiltinFunctionInterface(registration: DescriptionApiRegistration): Boolean =
        registration == DescriptionApiRegistration.INTERPRETER_BUILTIN_FUNCTION
}
