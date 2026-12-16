package io.xmake.lang.xmake.analysis.query

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.util.Key
import com.intellij.openapi.util.TextRange
import com.intellij.psi.PsiErrorElement
import com.intellij.psi.PsiFile
import com.intellij.psi.util.CachedValue
import com.intellij.psi.util.CachedValueProvider
import com.intellij.psi.util.CachedValuesManager
import com.intellij.psi.util.PsiModificationTracker
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.util.concurrency.annotations.RequiresReadLock
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaStatement
import io.xmake.lang.xmake.analysis.classification.identifier.IdentifierClassificationKind
import io.xmake.lang.xmake.analysis.diagnostics.XMakeDiagnostic
import io.xmake.lang.xmake.analysis.facts.IdentifierFacts
import io.xmake.lang.xmake.analysis.validation.identifier.IdentifierValidation

/** The editor-facing semantics of one identifier, computed once for both its diagnostics and
 *  its highlight classification. */
internal data class IdentifierSemanticView(
    val diagnostics: List<XMakeDiagnostic>,
    val classification: IdentifierClassificationKind?,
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
        val validationIssue = IdentifierValidation.validate(element, facts.call)
        val syntaxErrors = syntaxErrorsOf(file)
        val diagnostics = when {
            syntaxErrors.hasRecoveryBefore(element.textRange.startOffset) -> emptyList()
            validationIssue == null && element.isInStatementWithSyntaxError(syntaxErrors) -> emptyList()
            else -> IdentifierDiagnosticProjection.diagnostics(element, facts, validationIssue)
        }

        return IdentifierSemanticView(
            diagnostics = diagnostics,
            classification = facts.classificationKind.takeIf { validationIssue == null },
        )
    }

    // The annotator visits every identifier. Scan the file once per PSI revision.
    private fun syntaxErrorsOf(file: PsiFile): SyntaxErrors =
        CachedValuesManager.getCachedValue(file, SYNTAX_ERRORS) {
            CachedValueProvider.Result.create(
                SyntaxErrors(PsiTreeUtil.findChildrenOfType(file, PsiErrorElement::class.java).toList()),
                PsiModificationTracker.MODIFICATION_COUNT,
            )
        }

    // Incomplete syntax such as `target:name` makes unresolved names unreliable within the statement.
    private fun LuaIdentifier.isInStatementWithSyntaxError(syntaxErrors: SyntaxErrors): Boolean {
        if (syntaxErrors.isEmpty) return false
        val statement = outermostStatement() ?: return false
        return syntaxErrors.hasErrorInside(statement.textRange)
    }

    private fun LuaIdentifier.outermostStatement(): LuaStatement? {
        var statement = PsiTreeUtil.getParentOfType(this, LuaStatement::class.java) ?: return null
        while (true) {
            statement = PsiTreeUtil.getParentOfType(statement, LuaStatement::class.java) ?: return statement
        }
    }

    private class SyntaxErrors(errors: List<PsiErrorElement>) {

        // Recovery can place all later statements inside an unclosed call, changing their scope.
        private val firstRecoveryOffset = errors.asSequence()
            .filter { it.isRecovery() }
            .minOfOrNull { it.textRange.startOffset }

        private val ranges = errors.map { it.textRange }

        val isEmpty: Boolean
            get() = ranges.isEmpty()

        fun hasRecoveryBefore(offset: Int): Boolean = firstRecoveryOffset?.let { it < offset } ?: false

        fun hasErrorInside(range: TextRange): Boolean = ranges.any(range::contains)
    }

    private fun PsiErrorElement.isRecovery(): Boolean {
        val description = errorDescription
        return description.startsWith("<missing") || description.startsWith("extraneous input")
    }
}
