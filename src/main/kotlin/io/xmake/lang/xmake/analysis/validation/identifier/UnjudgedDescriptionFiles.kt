package io.xmake.lang.xmake.analysis.validation.identifier

import com.intellij.openapi.util.Key
import com.intellij.psi.PsiFile
import com.intellij.psi.util.CachedValue
import com.intellij.psi.util.CachedValueProvider
import com.intellij.psi.util.CachedValuesManager
import com.intellij.psi.util.PsiModificationTracker
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.psi.LuaFunctionBody
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.shape.LuaCallArgumentKind
import io.xmake.lang.lua.psi.shape.LuaCallArgumentShapes
import io.xmake.lang.xmake.analysis.calls.PsiPlainXMakeCallEligibility
import io.xmake.lang.xmake.analysis.modules.XMakeModuleSearchEnvironment
import io.xmake.lang.xmake.analysis.project.xmakeApi
import io.xmake.lang.xmake.description.scope.ConfigurationDomainType

/** The `xmake.lua` files the IDE judges no name in. One opens a scope kind it does not model,
 *  `platform("android")`: xmake loads such a file as that one scope whole, and no catalog
 *  lists what the scope answers to. One is a file of the xmake installation that is no
 *  description: a script under its `modules` or `core`, or a scope file under its `platforms`
 *  or `languages`. */
internal object UnjudgedDescriptionFiles {

    fun holds(file: PsiFile): Boolean =
        CachedValuesManager.getCachedValue(file, UNJUDGED) {
            val project = file.project
            CachedValueProvider.Result.create(
                opensUnmodelledScopeKind(file) ||
                    file.virtualFile?.path?.let { path ->
                        XMakeModuleSearchEnvironment.isOutsideDescriptions(project, path)
                    } == true,
                PsiModificationTracker.MODIFICATION_COUNT,
                project.xmakeApi.apiModificationTracker,
            )
        }

    private fun opensUnmodelledScopeKind(file: PsiFile): Boolean =
        PsiTreeUtil.findChildrenOfType(file, LuaFunctionCall::class.java)
            .asSequence()
            .filter { PsiTreeUtil.getParentOfType(it, LuaFunctionCall::class.java, LuaFunctionBody::class.java) == null }
            .any { call ->
                !PsiPlainXMakeCallEligibility.isProvenNonPlainOrShadowedCall(call) &&
                    call.calleeName in ConfigurationDomainType.unmodelledScopeKinds &&
                    LuaCallArgumentShapes.argumentKind(call, 0) == LuaCallArgumentKind.STRING
            }

    private val UNJUDGED = Key.create<CachedValue<Boolean>>("xmake.description.file.unjudged")
}
