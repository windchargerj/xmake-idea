package io.xmake.lang.xmake.analysis.project

import com.intellij.psi.PsiElement
import io.xmake.lang.xmake.analysis.context.ApiLookupView
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.language.XMakeFile

internal interface ProjectModuleSemantics {
    fun indexedModuleFunctions(modulePath: String, context: ApiLookupView): List<ApiModel>
    fun resolveVisibleModulePath(
        modulePath: String,
        context: ApiLookupView,
        file: XMakeFile? = null,
        place: PsiElement? = null
    ): String?
    fun visibleModuleFunctions(
        modulePath: String,
        context: ApiLookupView,
        file: XMakeFile? = null,
        place: PsiElement? = null
    ): List<ApiModel>

    /** The same, answering from an imported module bound by its own path when the path is no
     *  visible module; the receiver a call completes against may be such a module. */
    fun visibleModuleFunctionsIncludingImportedModuleApi(
        modulePath: String,
        context: ApiLookupView,
        file: XMakeFile? = null,
        place: PsiElement? = null
    ): List<ApiModel>
    fun visibleChildModulesForReceiver(
        modulePath: String,
        context: ApiLookupView,
        file: XMakeFile? = null,
        place: PsiElement? = null
    ): List<String>
    fun isVisibleModule(
        modulePath: String,
        context: ApiLookupView,
        file: XMakeFile? = null,
        place: PsiElement? = null
    ): Boolean
    fun isVisibleModulePath(
        modulePath: String,
        context: ApiLookupView,
        file: XMakeFile? = null,
        place: PsiElement? = null
    ): Boolean
    fun importChildModules(prefix: String, position: PsiElement? = null): List<String>
}
