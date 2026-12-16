package io.xmake.lang.xmake.analysis.validation.identifier

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.progress.ProgressManager
import com.intellij.util.concurrency.annotations.RequiresReadLock
import io.xmake.lang.lua.analysis.validation.IdentifierValidationIssue
import io.xmake.lang.lua.analysis.validation.LuaLabelValidation
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.names.classification.IdentifierKind
import io.xmake.lang.xmake.analysis.names.classification.LuaIdentifierKind
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView

/** Reuse the role and call context chosen during classification. */
internal object IdentifierValidation {

    @RequiresReadLock
    fun validate(
        element: LuaIdentifier,
        classificationKind: IdentifierKind?,
        plainApiCallContext: ApiLookupView?,
    ): IdentifierValidationIssue? {
        ApplicationManager.getApplication().assertReadAccessAllowed()
        ProgressManager.checkCanceled()
        if (!element.isValid) return null

        val project = element.project
        if (project.isDisposed) return null

        val file = element.containingFile ?: return null
        if (!file.isValid || file.project !== project) return null

        return when (classificationKind) {
            LuaIdentifierKind.LABEL -> LuaLabelValidation.validate(element)
            LuaIdentifierKind.TABLE_KEY -> XMakeApiCallValidation.validateScopeTableKey(element)
            else -> plainApiCallContext?.let { XMakeApiCallValidation.validate(element, it) }
        }
    }
}
