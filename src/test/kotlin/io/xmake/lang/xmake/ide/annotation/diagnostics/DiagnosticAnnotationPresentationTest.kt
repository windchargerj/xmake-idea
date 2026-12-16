package io.xmake.lang.xmake.ide.annotation.diagnostics

import com.intellij.lang.annotation.HighlightSeverity
import com.intellij.openapi.util.TextRange
import com.intellij.psi.PsiFileFactory
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.diagnostics.XMakeDiagnostic
import io.xmake.lang.xmake.analysis.diagnostics.XMakeDiagnosticKind
import io.xmake.lang.xmake.analysis.diagnostics.XMakeDiagnosticSeverity
import io.xmake.lang.lua.psi.LuaFile
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.language.XMakeLanguage
import io.xmake.lang.xmake.language.source.FileIdentity
import io.xmake.lang.xmake.language.source.SemanticLocation

class DiagnosticAnnotationPresentationTest : XMakeTestCase() {

    fun testSameFileValidContainedRangeReturnsDiagnosticRange() {
        val identifier = identifierAtCaret("""set_<caret>project("demo")""")
        val diagnosticRange = TextRange(identifier.textRange.startOffset + 1, identifier.textRange.endOffset - 1)

        val range = DiagnosticAnnotationPresentation.range(
            diagnostic(identifier, range = diagnosticRange),
            identifier
        )

        assertEquals(diagnosticRange, range)
    }

    fun testSameFileMissingRangeFallsBackToElementRange() {
        val identifier = identifierAtCaret("""set_<caret>project("demo")""")

        val range = DiagnosticAnnotationPresentation.range(
            diagnostic(identifier, range = null),
            identifier
        )

        assertEquals(identifier.textRange, range)
    }

    fun testEmptyAndOutOfFileRangesFallBackToTheIdentifier() {
        val identifier = identifierAtCaret("""set_<caret>project("demo")""")
        val start = identifier.textRange.startOffset
        val ranges = listOf(TextRange(start, start), TextRange(start, identifier.containingFile.textLength + 1))
        for (range in ranges) {
            assertEquals(
                identifier.textRange,
                DiagnosticAnnotationPresentation.range(diagnostic(identifier, range = range), identifier),
            )
        }
    }

    fun testSameFileRangeOutsideCurrentElementReturnsNull() {
        val identifier = identifierAtCaret("""set_<caret>project("demo")""")
        val outsideRange = TextRange(identifier.textRange.endOffset, identifier.textRange.endOffset + 1)

        val range = DiagnosticAnnotationPresentation.range(
            diagnostic(identifier, range = outsideRange),
            identifier
        )

        assertNull(range)
    }

    fun testFileIdentityMismatchReturnsNull() {
        val identifier = identifierAtCaret("""set_<caret>project("demo")""")

        val range = DiagnosticAnnotationPresentation.range(
            diagnostic(identifier, fileIdentity = "other.lua"),
            identifier
        )

        assertNull(range)
    }

    fun testFileWithoutVirtualFileIsNamedByItsName() {
        val identifier = identifierInDetachedFile("detached.lua")

        val range = DiagnosticAnnotationPresentation.range(diagnostic(identifier), identifier)

        assertEquals(identifier.textRange, range)
    }

    fun testMissingFileIdentityReturnsNull() {
        val identifier = identifierInDetachedFile("")

        val range = DiagnosticAnnotationPresentation.range(
            diagnostic(identifier, fileIdentity = "<unknown>"),
            identifier
        )

        assertNull(range)
    }

    fun testErrorSeverityMapsToHighlightError() {
        val identifier = identifierAtCaret("""set_<caret>project("demo")""")

        val severity = DiagnosticAnnotationPresentation.severity(
            diagnostic(identifier, severity = XMakeDiagnosticSeverity.ERROR)
        )

        assertEquals(HighlightSeverity.ERROR, severity)
    }

    private fun diagnostic(
        element: LuaIdentifier,
        fileIdentity: String = fileIdentity(element),
        range: TextRange? = element.textRange,
        severity: XMakeDiagnosticSeverity = XMakeDiagnosticSeverity.ERROR
    ): XMakeDiagnostic {
        return XMakeDiagnostic(
            location = SemanticLocation(
                fileIdentity = FileIdentity(fileIdentity),
                offset = range?.startOffset ?: element.textOffset,
                rangeStartOffset = range?.startOffset,
                rangeEndOffset = range?.endOffset
            ),
            message = "test diagnostic",
            severity = severity,
            kind = XMakeDiagnosticKind.VALIDATION_ERROR
        )
    }

    private fun fileIdentity(element: LuaIdentifier): String =
        element.containingFile.virtualFile?.path?.takeIf(String::isNotBlank)
            ?: element.containingFile.name

    /** A factory file built without PSI events has a null virtual file, so its identity
     *  comes from its name; a blank name leaves it without an identity. */
    private fun identifierInDetachedFile(name: String): LuaIdentifier {
        val file = PsiFileFactory.getInstance(project).createFileFromText(
            name,
            XMakeLanguage,
            """target("demo")""",
            false,
            false,
        ) as LuaFile
        return requireNotNull(PsiTreeUtil.findChildOfType(file, LuaIdentifier::class.java))
    }
}
