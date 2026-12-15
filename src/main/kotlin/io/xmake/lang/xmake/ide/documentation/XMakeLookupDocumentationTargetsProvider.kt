package io.xmake.lang.xmake.ide.documentation

import com.intellij.codeInsight.lookup.LookupElement
import com.intellij.platform.backend.documentation.DocumentationTarget
import com.intellij.platform.backend.documentation.LookupElementDocumentationTargetProvider
import com.intellij.psi.PsiFile
import io.xmake.lang.xmake.analysis.arguments.XMakeDocsSignatures
import io.xmake.lang.xmake.analysis.context.ApiContextualAvailability
import io.xmake.lang.xmake.analysis.context.ApiLookupView
import io.xmake.lang.xmake.analysis.context.PsiDomainContextQuery
import io.xmake.lang.xmake.ide.completion.api.ApiCompletionEntry

/** Quick-doc targets for the APIs offered in the completion lookup: selecting
 *  `set_kind` in the lookup shows what hovering the call shows. */
internal class XMakeLookupDocumentationTargetsProvider : LookupElementDocumentationTargetProvider {

    override fun documentationTarget(file: PsiFile, lookupElement: LookupElement, offset: Int): DocumentationTarget? {
        val entry = lookupElement.`object` as? ApiCompletionEntry ?: return null
        val view = ApiLookupView.fromState(PsiDomainContextQuery.stateAt(file, offset.coerceIn(0, file.textLength)))
        return entry.api
            .takeIf { ApiContextualAvailability.isAvailable(it, view) }
            ?.let { XMakeApiDocumentationTarget(it, XMakeDocsSignatures.installedXMakeVersion(file.project), file.project) }
    }
}
