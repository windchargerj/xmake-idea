package io.xmake.project.language

internal fun XMakeCatalogRefreshState<XMakeApis>.settingsSummary(servesAnAnswer: Boolean): String =
    when (val attempt = latestAttempt) {
        XMakeCatalogLatestAttempt.NeverAttempted -> "Not refreshed yet."
        XMakeCatalogLatestAttempt.Success ->
            if (servesAnAnswer) successSummary(lastSuccess?.payload)
            else "Waiting for the selected xmake to answer."
        is XMakeCatalogLatestAttempt.Failure ->
            "Last refresh failed (${attempt.kind.reason()}); " +
                if (servesAnAnswer) "the previous answer is still in use." else "no API catalog until a refresh succeeds."
    }

private fun successSummary(answer: XMakeApis?): String = buildString {
    append("Last refresh: OK")
    answer?.xmakeVersion?.let { append(", $it") }
    if (answer?.projectDescriptionLoaded == false) {
        append("; the project's description did not load, so the scope kinds are xmake's own")
    }
    if (!answer?.errors.isNullOrEmpty()) {
        append("; the xmake in use answered incompletely: ")
        answer.errors.joinTo(this, "; ")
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
