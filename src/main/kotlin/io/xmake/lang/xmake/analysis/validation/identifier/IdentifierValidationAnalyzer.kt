package io.xmake.lang.xmake.analysis.validation.identifier

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.progress.ProgressManager
import com.intellij.util.concurrency.annotations.RequiresReadLock
import io.xmake.lang.lua.analysis.validation.IdentifierValidationIssue
import io.xmake.lang.lua.analysis.validation.LuaLabelValidation
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaIdentifierRoles
import io.xmake.lang.xmake.analysis.classification.call.CallAnalysis
import io.xmake.lang.xmake.analysis.context.ScopeTable

/** Where the checks on one identifier are chosen: Lua's own rule for a label and for the name
 *  after `goto`, xmake's for a function call and for the key of a scope table. */
internal object IdentifierValidationAnalyzer {

    fun shouldValidate(element: LuaIdentifier): Boolean {
        return LuaIdentifierRoles.isFunctionCall(element) ||
            LuaIdentifierRoles.isGotoLabelReference(element) ||
            LuaIdentifierRoles.isLabel(element) ||
            ScopeTable.keyAt(element) != null
    }

    @RequiresReadLock
    fun validate(
        element: LuaIdentifier,
        callableInfo: CallAnalysis?
    ): IdentifierValidationIssue? {
        ApplicationManager.getApplication().assertReadAccessAllowed()
        ProgressManager.checkCanceled()
        if (!element.isValid) return null

        val project = element.project
        if (project.isDisposed) return null

        val file = element.containingFile ?: return null
        if (!file.isValid || file.project !== project) return null

        if (!shouldValidate(element)) return null

        return computeValidation(element, callableInfo)
    }

    private fun computeValidation(
        element: LuaIdentifier,
        callableInfo: CallAnalysis?
    ): IdentifierValidationIssue? =
        when {
            LuaIdentifierRoles.isGotoLabelReference(element) || LuaIdentifierRoles.isLabel(element) ->
                LuaLabelValidation.validate(element)
            LuaIdentifierRoles.isFunctionCall(element) ->
                XMakeApiCallValidation.validate(element, callableInfo)
            ScopeTable.keyAt(element) != null ->
                XMakeApiCallValidation.validateScopeTableKey(element)
            else -> null
        }

}
