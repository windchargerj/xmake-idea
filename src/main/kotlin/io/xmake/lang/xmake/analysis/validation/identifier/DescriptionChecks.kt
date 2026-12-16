package io.xmake.lang.xmake.analysis.validation.identifier

import com.intellij.openapi.util.Key
import com.intellij.psi.PsiFile
import com.intellij.psi.util.CachedValue
import com.intellij.psi.util.PsiModificationTracker
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.psi.LuaFunctionBody
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.shape.LuaCallArgumentShapes
import io.xmake.lang.lua.psi.shape.LuaLiteralKind
import io.xmake.lang.xmake.analysis.calls.isXMakeCallCandidate
import io.xmake.lang.xmake.analysis.modules.XMakeModuleSearchEnvironment
import io.xmake.lang.xmake.analysis.project.cachedWithCatalog
import io.xmake.lang.xmake.description.scope.ConfigurationScopeKind

/**
 * Skip name checks in installation scripts and files that open an unmodelled scope.
 * For example, `platform("android")` puts the whole file in a scope absent from the API catalog.
 */
internal fun shouldSkipDescriptionChecks(file: PsiFile): Boolean =
    file.cachedWithCatalog(SKIP_DESCRIPTION_CHECKS, PsiModificationTracker.MODIFICATION_COUNT) {
        opensUnmodelledScopeKind(file) || isOutsideDescriptions(file)
    }

private fun isOutsideDescriptions(file: PsiFile): Boolean {
    val path = file.virtualFile?.path ?: return false
    return XMakeModuleSearchEnvironment.isOutsideDescriptions(file.project, path)
}

private fun opensUnmodelledScopeKind(file: PsiFile): Boolean =
    PsiTreeUtil.findChildrenOfType(file, LuaFunctionCall::class.java)
        .asSequence()
        .filter { PsiTreeUtil.getParentOfType(it, LuaFunctionCall::class.java, LuaFunctionBody::class.java) == null }
        .any { call ->
            call.isXMakeCallCandidate() &&
                call.calleeName in ConfigurationScopeKind.unmodelledScopeKinds &&
                LuaCallArgumentShapes.argumentKind(call, 0) == LuaLiteralKind.STRING
        }

private val SKIP_DESCRIPTION_CHECKS = Key.create<CachedValue<Boolean>>("xmake.description.file.unjudged")
