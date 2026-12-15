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

internal sealed interface XMakeCatalogLatestAttempt {
    data object NeverAttempted : XMakeCatalogLatestAttempt

    data object Success : XMakeCatalogLatestAttempt

    data class Failure(val kind: XMakeCatalogRefreshFailureKind) : XMakeCatalogLatestAttempt
}

internal data class XMakeCatalogRefreshSuccess<T>(
    val payload: T,
    val generation: Long,
)

internal data class XMakeCatalogRefreshState<T>(
    val generation: Long = 0,
    val latestAttempt: XMakeCatalogLatestAttempt = XMakeCatalogLatestAttempt.NeverAttempted,
    val lastSuccess: XMakeCatalogRefreshSuccess<T>? = null,
)

internal sealed interface XMakeCatalogDecodeResult<out T> {
    data class Success<T>(val value: T) : XMakeCatalogDecodeResult<T>

    data class Failure(val kind: XMakeCatalogRefreshFailureKind) : XMakeCatalogDecodeResult<Nothing>
}

internal fun XMakeApis.snapshot(): XMakeApis = copy(
    descriptionBuiltinApis = descriptionBuiltinApis.toList(),
    descriptionBuiltinModuleApis = descriptionBuiltinModuleApis.toList(),
    scriptInstanceApis = scriptInstanceApis.toList(),
    scriptExtensionModuleApis = scriptExtensionModuleApis.toList(),
    scriptCallableModuleApis = scriptCallableModuleApis.toList(),
    descriptionScopeApis = descriptionScopeApis.toList(),
    scriptBuiltinApis = scriptBuiltinApis.toList(),
    scriptBuiltinModuleApis = scriptBuiltinModuleApis.toList(),
    runtimeApiRegistrations = runtimeApiRegistrations.toList(),
    descriptionFiles = descriptionFiles.toList(),
    policies = policies?.toList(),
)
