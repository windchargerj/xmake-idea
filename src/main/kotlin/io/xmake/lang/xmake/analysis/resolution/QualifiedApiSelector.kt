package io.xmake.lang.xmake.analysis.resolution

import io.xmake.lang.xmake.script.instances.InstanceType
import io.xmake.lang.xmake.script.modules.ModulePath

/**
 * Semantic selector for API access that already carries an explicit receiver,
 * such as `path.join` or `target:add`.
 */
sealed interface QualifiedApiSelector {
    data class ModuleFunction(
        val modulePath: ModulePath,
        val functionName: String
    ) : QualifiedApiSelector

    data class InstanceMethod(
        val instanceType: InstanceType,
        val methodName: String
    ) : QualifiedApiSelector
}
