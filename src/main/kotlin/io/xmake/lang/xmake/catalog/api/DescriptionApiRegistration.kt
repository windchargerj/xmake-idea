package io.xmake.lang.xmake.catalog.api

/**
 * Registration mechanism behind a description global API.
 *
 * Xmake lookup always falls back to root APIs, but generated project APIs add
 * a root-only scope guard while direct interpreter/custom registrations do not.
 */
enum class DescriptionApiRegistration {
    INTERPRETER_BUILTIN_FUNCTION,
    INTERPRETER_ROOT_CONTROL,
    PROJECT_CUSTOM,
    PROJECT_GENERATED,
    UNKNOWN,
}
