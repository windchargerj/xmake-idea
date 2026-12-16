package io.xmake.project.language

import io.xmake.lang.xmake.catalog.api.XMakeRuntimeEnvironment

internal fun XMakeCatalogRefreshState.settingsSummary(environment: XMakeRuntimeEnvironment?): String =
    when (this) {
        XMakeCatalogRefreshState.NeverAttempted -> "Not refreshed yet."
        XMakeCatalogRefreshState.WaitingForRuntime -> "Waiting for the selected xmake to answer."
        is XMakeCatalogRefreshState.Success -> successSummary(checkNotNull(environment), errors)
        is XMakeCatalogRefreshState.Failure ->
            "Last refresh failed (${kind.reason()}); " +
                if (environment != null) "the previous answer is still in use." else "no API catalog until a refresh succeeds."
    }

private fun successSummary(environment: XMakeRuntimeEnvironment, errors: List<String>): String = buildString {
    append("Last refresh: OK")
    environment.xmakeVersion?.let { append(", $it") }
    if (environment.projectDescriptionLoaded == false) {
        append("; the project's description did not load, so the scope kinds are xmake's own")
    }
    if (errors.isNotEmpty()) {
        append("; the xmake in use answered incompletely: ")
        errors.joinTo(this, "; ")
    }
    append('.')
}

private fun XMakeCatalogRefreshFailureKind.reason(): String = when (this) {
    XMakeCatalogRefreshFailureKind.NO_TOOLKIT_SELECTED -> "no build profile selects an xmake"
    XMakeCatalogRefreshFailureKind.PROCESS_CREATION -> "the xmake process could not start"
    XMakeCatalogRefreshFailureKind.PROCESS_OUTPUT -> "xmake gave no usable answer"
    XMakeCatalogRefreshFailureKind.NON_ZERO_EXIT -> "xmake exited with an error"
    XMakeCatalogRefreshFailureKind.VERSION_REFUSAL -> "the project requires a newer xmake"
    XMakeCatalogRefreshFailureKind.JSON_PARSE, XMakeCatalogRefreshFailureKind.SCHEMA ->
        "the answer of xmake could not be read"
}
