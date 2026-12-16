package io.xmake.lang.xmake.analysis.identifiers

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.util.Key
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiErrorElement
import com.intellij.psi.PsiFile
import com.intellij.psi.util.CachedValue
import com.intellij.psi.util.CachedValueProvider
import com.intellij.psi.util.CachedValuesManager
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.util.concurrency.annotations.RequiresReadLock
import io.xmake.lang.lua.psi.LuaBlock
import io.xmake.lang.lua.psi.LuaFunctionBody
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaReturnStatement
import io.xmake.lang.lua.psi.LuaStatement
import io.xmake.lang.xmake.analysis.diagnostics.XMakeDiagnostic
import io.xmake.lang.xmake.analysis.names.classification.IdentifierKind
import io.xmake.lang.xmake.analysis.validation.identifier.IdentifierValidation

/** The editor-facing semantics of one identifier, computed once for both its diagnostics and
 *  its highlight classification. */
internal data class IdentifierSemanticView(
    val diagnostics: List<XMakeDiagnostic>,
    val classification: IdentifierKind?,
)

internal object IdentifierSemanticQuery {

    private val SYNTAX_ERRORS = Key.create<CachedValue<SyntaxErrors>>("xmake.file.syntaxErrors")

    @RequiresReadLock
    fun view(element: LuaIdentifier): IdentifierSemanticView? {
        ApplicationManager.getApplication().assertReadAccessAllowed()
        if (!element.isValid) return null

        val project = element.project
        if (project.isDisposed) return null

        val file = element.containingFile ?: return null
        if (!file.isValid || file.project !== project) return null

        val facts = IdentifierFacts.forElement(element)
        val validationIssue = IdentifierValidation.validate(element, facts.classificationKind, facts.plainApiCallContext)
        if (validationIssue == null && facts.nameIssue == null) {
            return IdentifierSemanticView(emptyList(), facts.classificationKind)
        }

        val syntaxErrors = syntaxErrorsOf(file)
        val diagnostics = when {
            syntaxErrors.isInsideFunctionWithBrokenHeader(element) -> emptyList()
            validationIssue == null && syntaxErrors.hasBrokenStatement(element) -> emptyList()
            else -> IdentifierDiagnostics.diagnostics(element, facts, validationIssue)
        }
        return IdentifierSemanticView(diagnostics, classification = null)
    }

    // The annotator visits every identifier. Scan the file once per PSI revision.
    private fun syntaxErrorsOf(file: PsiFile): SyntaxErrors =
        CachedValuesManager.getCachedValue(file, SYNTAX_ERRORS) {
            CachedValueProvider.Result.create(
                SyntaxErrors(PsiTreeUtil.findChildrenOfType(file, PsiErrorElement::class.java)),
                file,
            )
        }

    private class SyntaxErrors(errors: Collection<PsiErrorElement>) {
        private val brokenStatements = errors.mapNotNullTo(mutableSetOf()) { it.statement() }
        private val brokenHeaders = errors.mapNotNullTo(mutableSetOf()) { it.functionWithBrokenHeader() }

        // An unfinished member access such as `target:name` only affects its own statement.
        fun hasBrokenStatement(element: LuaIdentifier): Boolean =
            brokenStatements.isNotEmpty() && element.statement() in brokenStatements

        private fun PsiElement.statement(): PsiElement? =
            PsiTreeUtil.getParentOfType(this, LuaStatement::class.java, LuaReturnStatement::class.java)

        // A malformed parameter list can pull unrelated statements into the function's scope.
        fun isInsideFunctionWithBrokenHeader(element: LuaIdentifier): Boolean =
            brokenHeaders.isNotEmpty() && PsiTreeUtil.findFirstParent(element) {
                it is LuaFunctionBody && it in brokenHeaders
            } != null

        private fun PsiErrorElement.functionWithBrokenHeader(): LuaFunctionBody? {
            val body = PsiTreeUtil.getParentOfType(this, LuaFunctionBody::class.java, LuaBlock::class.java)
                as? LuaFunctionBody ?: return null
            // A missing 'end' follows the block. The statements inside still have a known scope.
            val block = PsiTreeUtil.getChildOfType(body, LuaBlock::class.java) ?: return body
            return body.takeIf { textRange.endOffset <= block.textRange.startOffset }
        }
    }
}
