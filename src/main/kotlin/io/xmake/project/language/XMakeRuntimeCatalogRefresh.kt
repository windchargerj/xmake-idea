package io.xmake.project.language

import com.intellij.execution.ExecutionException
import com.intellij.execution.configurations.RuntimeConfigurationError
import io.xmake.project.toolkit.XMakeVersionRefusalException
import io.xmake.run.command.XMakeCommandException

/** Why one catalog refresh attempt failed; the snapshot layer only distinguishes
 *  failure from success, so this exists for the refresh state consumers. */
internal enum class XMakeCatalogRefreshFailureKind {
    NO_TOOLKIT_SELECTED,
    PROCESS_CREATION,
    PROCESS_OUTPUT,
    NON_ZERO_EXIT,
    VERSION_REFUSAL,
    JSON_PARSE,
    SCHEMA,
}

/** Why a query that threw failed, by what the executor reports: the project refusing the
 *  xmake version, a command that could not start, because its toolkit is unavailable or its
 *  process did not, or one that exited with an error. */
internal fun failureKindOf(error: Exception): XMakeCatalogRefreshFailureKind = when (error) {
    is XMakeVersionRefusalException -> XMakeCatalogRefreshFailureKind.VERSION_REFUSAL
    is XMakeCommandException -> XMakeCatalogRefreshFailureKind.NON_ZERO_EXIT
    is RuntimeConfigurationError,
    is ExecutionException -> XMakeCatalogRefreshFailureKind.PROCESS_CREATION
    else -> XMakeCatalogRefreshFailureKind.PROCESS_OUTPUT
}

/** Only completed attempts own a generation. A change of runtime withdraws the old diagnostics. */
internal sealed interface XMakeCatalogRefreshState {
    val generation: Long get() = 0

    data object NeverAttempted : XMakeCatalogRefreshState
    data object WaitingForRuntime : XMakeCatalogRefreshState

    data class Success(override val generation: Long, val errors: List<String>) : XMakeCatalogRefreshState
    data class Failure(override val generation: Long, val kind: XMakeCatalogRefreshFailureKind) : XMakeCatalogRefreshState

    fun onRuntimeChange(): XMakeCatalogRefreshState = when (this) {
        is Success, WaitingForRuntime -> WaitingForRuntime
        is Failure, NeverAttempted -> NeverAttempted
    }
}

internal sealed interface XMakeCatalogDecodeResult<out T> {
    data class Success<T>(val value: T) : XMakeCatalogDecodeResult<T>

    data class Failure(val kind: XMakeCatalogRefreshFailureKind) : XMakeCatalogDecodeResult<Nothing>
}
