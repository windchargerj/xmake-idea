package io.xmake.lang.xmake.analysis.resolution.member

import io.xmake.lang.xmake.analysis.context.ApiLookupView
import io.xmake.lang.xmake.analysis.project.XMakeProjectSemantics
import io.xmake.lang.xmake.analysis.resolution.QualifiedApiSelector
import io.xmake.lang.xmake.language.XMakeFile

internal object XMakeCallKnownnessRules {

    fun isQualifiedCallKnown(
        api: XMakeProjectSemantics,
        selector: QualifiedApiSelector,
        context: ApiLookupView,
        file: XMakeFile? = null
    ): Boolean =
        when (selector) {
            is QualifiedApiSelector.ModuleFunction ->
                moduleFunctions(api, selector.modulePath.value, context, file).any { it.name == selector.functionName }

            is QualifiedApiSelector.InstanceMethod ->
                api.instanceApis(selector.instanceType, context).any { it.name == selector.methodName }
        }

    private fun moduleFunctions(
        api: XMakeProjectSemantics,
        modulePath: String,
        context: ApiLookupView,
        file: XMakeFile?
    ) =
        if (file != null) {
            api.visibleModuleFunctionsIncludingImportedModuleApi(
                modulePath = modulePath,
                context = context,
                file = file,
                place = null
            )
        } else {
            api.indexedModuleFunctions(modulePath, context)
        }
}
