package io.xmake.lang.xmake.ide.documentation

import com.intellij.platform.backend.documentation.DocumentationTarget
import com.intellij.platform.backend.documentation.DocumentationTargetProvider
import com.intellij.psi.PsiFile
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.arguments.ArgumentCatalog
import io.xmake.lang.xmake.analysis.identifiers.IdentifierReferenceQuery
import io.xmake.lang.xmake.analysis.identifiers.ReferenceTarget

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
        val api = (IdentifierReferenceQuery.resolve(identifier)
            as? ReferenceTarget.Api)?.api
            ?: return emptyList()
        return listOf(
            XMakeApiDocumentationTarget(api, ArgumentCatalog.installedVersion(file.project), file.project)
        )
    }
}
