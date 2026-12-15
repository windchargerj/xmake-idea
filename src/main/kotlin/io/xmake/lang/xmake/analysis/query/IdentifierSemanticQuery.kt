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
import io.xmake.lang.xmake.analysis.facts.IdentifierAnalysisEntry
import io.xmake.lang.xmake.analysis.validation.identifier.IdentifierValidationAnalyzer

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

        val analysis = IdentifierAnalysisEntry.forElement(element)
        val validationIssue = IdentifierValidationAnalyzer.validate(element, analysis.callableInfo)
        val syntaxErrors = syntaxErrorsOf(file)
        val precededByRecovery = syntaxErrors.hasRecoveryBefore(element.textRange.startOffset)
        val diagnostics = when {
            validationIssue != null && !precededByRecovery ->
                IdentifierDiagnosticProjection.diagnostics(element, analysis, validationIssue)
            validationIssue != null -> emptyList()
            precededByRecovery || element.isInStatementWithSyntaxError(syntaxErrors) -> emptyList()
            else -> IdentifierDiagnosticProjection.diagnostics(element, analysis, null)
        }
        return IdentifierSemanticView(
            diagnostics = diagnostics,
            classification = analysis.classificationKind.takeIf {
                validationIssue == null && !analysis.resolutionStatus.isUnresolved
            },
        )
    }

    /** The file's parser errors, read once per pass. The annotator asks for every identifier, so
     *  a walk of the file per identifier would make one pass cost identifiers times file size. */
    private fun syntaxErrorsOf(file: PsiFile): SyntaxErrors =
        CachedValuesManager.getCachedValue(file, SYNTAX_ERRORS) {
            CachedValueProvider.Result.create(
                SyntaxErrors(PsiTreeUtil.findChildrenOfType(file, PsiErrorElement::class.java).toList()),
                PsiModificationTracker.MODIFICATION_COUNT,
            )
        }

    /** An unresolved name inside a statement that has a syntax error is not evidence of a typo:
     *  the parser invented the member's place, as it does for a half-typed `target:name`. */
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

        /** Where each parser error of the recovery kind starts, `<missing` or `extraneous input`.
         *  Recovery after an unclosed call hangs the statements that follow into that call, so
         *  the scope the recovered tree reports for them is not the scope xmake would load. An
         *  error of that kind before the identifier silences its verdicts. The rule is wide on
         *  purpose: a silenced check costs a missed hint, a verdict on a recovered tree costs a
         *  red name that is not wrong in the file the user meant to write. */
        private val recoveryStarts = errors
            .filter { it.isRecovery() }
            .map { it.textRange.startOffset }
            .sorted()

        private val ranges = errors.map { it.textRange }

        val isEmpty: Boolean
            get() = ranges.isEmpty()

        fun hasRecoveryBefore(offset: Int): Boolean = recoveryStarts.any { it < offset }

        fun hasErrorInside(range: TextRange): Boolean = ranges.any(range::contains)
    }

    private fun PsiErrorElement.isRecovery(): Boolean {
        val description = errorDescription.orEmpty()
        return description.startsWith("<missing") || description.startsWith("extraneous input")
    }
}
