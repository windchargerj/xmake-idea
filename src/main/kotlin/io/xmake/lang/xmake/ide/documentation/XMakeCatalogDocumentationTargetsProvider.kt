package io.xmake.lang.xmake.ide.documentation

import com.intellij.platform.backend.documentation.DocumentationTarget
import com.intellij.platform.backend.documentation.DocumentationTargetProvider
import com.intellij.psi.PsiFile
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.arguments.XMakeDocsSignatures
import io.xmake.lang.xmake.analysis.query.reference.IdentifierReferenceDeclarationResolution
import io.xmake.lang.xmake.analysis.query.reference.IdentifierReferenceQuery

/** Quick-doc targets for catalog API calls: hover on `set_kind` shows the page
 *  [XMakeApiDocumentationHtml] builds for the API. */
internal class XMakeCatalogDocumentationTargetsProvider : DocumentationTargetProvider {

    override fun documentationTargets(
        file: PsiFile,
        offset: Int,
    ): List<DocumentationTarget> {
        if (file.textLength <= 0) return emptyList()
        val leaf = file.findElementAt(offset.coerceIn(0, file.textLength - 1))
            ?: file.findElementAt((offset - 1).coerceIn(0, file.textLength - 1))
            ?: return emptyList()
        val identifier = leaf as? LuaIdentifier
            ?: PsiTreeUtil.getParentOfType(leaf, LuaIdentifier::class.java, false)
            ?: return emptyList()
        val api = (IdentifierReferenceQuery.declarationResolution(identifier)
            as? IdentifierReferenceDeclarationResolution.Api)?.api
            ?: return emptyList()
        return listOf(
            XMakeApiDocumentationTarget(api, XMakeDocsSignatures.installedXMakeVersion(file.project), file.project)
        )
    }
}
