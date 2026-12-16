package io.xmake.lang.xmake.analysis.query

import com.intellij.util.concurrency.AppExecutorUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.diagnostics.XMakeDiagnostic
import io.xmake.lang.xmake.analysis.diagnostics.XMakeDiagnosticKind
import io.xmake.lang.xmake.analysis.diagnostics.XMakeDiagnosticSeverity
import io.xmake.lang.xmake.analysis.query.reference.IdentifierReferenceQuery
import io.xmake.lang.xmake.analysis.validation.identifier.IdentifierValidation
import java.util.concurrent.TimeUnit

class IdentifierSemanticDiagnosticsTest : XMakeTestCase() {

    private fun diagnosticsOf(identifier: LuaIdentifier): List<XMakeDiagnostic> =
        requireNotNull(IdentifierSemanticQuery.view(identifier)).diagnostics

    /** The identifier resolves to no declaration: the diagnostics below are about a name
     *  nothing answers. */
    private fun assertNoReferenceTarget(identifier: LuaIdentifier) {
        assertNull(IdentifierReferenceQuery.resolve(identifier))
    }

    fun testScriptDomainSetProjectValidationDiagnostic() {
        val identifier = identifierAtCaret(
            """
            target("demo")
                on_load(function (target)
                    set_<caret>project("demo")
                end)
            target_end()
            """.trimIndent()
        )

        val diagnostic = diagnosticsOf(identifier).single()
        assertEquals(XMakeDiagnosticSeverity.ERROR, diagnostic.severity)
        assertEquals(XMakeDiagnosticKind.VALIDATION_ERROR, diagnostic.kind)
        assertTrue(diagnostic.message.contains("script domain"))
        assertTrue(diagnostic.message.contains("Available in"))
        assertEquals(identifier.textRange.startOffset, requireNotNull(diagnostic.location.rangeStartOffset))
        assertEquals(identifier.textRange.endOffset, requireNotNull(diagnostic.location.rangeEndOffset))
    }

    fun testDeprecatedAliasReportsOneWarningOnTheCallName() {
        val identifier = identifierAtCaret("""add_sub<caret>dirs("sub")""")
        val diagnostic = diagnosticsOf(identifier).single()
        assertEquals(XMakeDiagnosticKind.DEPRECATION, diagnostic.kind)
        assertEquals(XMakeDiagnosticSeverity.WARNING, diagnostic.severity)
        assertEquals("API 'add_subdirs' is deprecated, please use includes() instead", diagnostic.message)
        assertEquals(identifier.textRange.startOffset, diagnostic.location.rangeStartOffset)
        assertEquals(identifier.textRange.endOffset, diagnostic.location.rangeEndOffset)
    }

    fun testUnresolvedVariableDiagnostic() {
        val identifier = identifierAtCaret(
            """
            local copy = <caret>y
            """.trimIndent()
        )

        val diagnostic = diagnosticsOf(identifier).single()
        assertEquals(XMakeDiagnosticSeverity.ERROR, diagnostic.severity)

        assertNoReferenceTarget(identifier)
        assertEquals(XMakeDiagnosticKind.UNRESOLVED_VARIABLE, diagnostic.kind)
        assertEquals("Unresolved variable 'y'", diagnostic.message)
    }

    fun testUnresolvedFunctionDiagnostic() {
        val identifier = identifierAtCaret(
            """
            missing_<caret>api()
            """.trimIndent()
        )

        val diagnostic = diagnosticsOf(identifier).single()
        assertEquals(XMakeDiagnosticSeverity.ERROR, diagnostic.severity)

        assertNoReferenceTarget(identifier)
        assertEquals(XMakeDiagnosticKind.UNRESOLVED_FUNCTION, diagnostic.kind)
        assertEquals("Unresolved function 'missing_api'", diagnostic.message)
    }

    fun testUnresolvedQualifiedMemberSemanticStatusAndDiagnosticStayAligned() {
        publishInstallation("modules/core/base/license.lua" to "")
        val identifier = identifierAtCaret(
            """
            target("demo")
                on_load(function (target)
                    import("core")
                    local encoded = core.missing.module.en<caret>code({})
                end)
            target_end()
            """.trimIndent()
        )

        val diagnostic = diagnosticsOf(identifier).single()
        assertEquals(XMakeDiagnosticSeverity.ERROR, diagnostic.severity)

        assertNoReferenceTarget(identifier)
        assertEquals(XMakeDiagnosticKind.UNRESOLVED_FUNCTION, diagnostic.kind)
        assertEquals("Unresolved function 'encode'", diagnostic.message)
        assertEquals(identifier.textRange.startOffset, requireNotNull(diagnostic.location.rangeStartOffset))
        assertEquals(identifier.textRange.endOffset, requireNotNull(diagnostic.location.rangeEndOffset))
    }

    fun testResolvedLocalProducesNoDiagnostics() {
        val identifier = identifierAtCaret(
            """
            local value = 1
            local copy = val<caret>ue
            """.trimIndent()
        )

        assertTrue(diagnosticsOf(identifier).isEmpty())
    }

    fun testValidApiProducesNoDiagnostics() {
        val identifier = identifierAtCaret(
            """
            set_<caret>project("demo")
            """.trimIndent()
        )

        assertTrue(diagnosticsOf(identifier).isEmpty())
    }

    fun testMissingGotoRetainsLabelValidationDiagnostic() {
        val identifier = identifierAtCaret("goto miss<caret>ing")

        val diagnostic = diagnosticsOf(identifier).single()
        assertEquals(XMakeDiagnosticSeverity.ERROR, diagnostic.severity)
        assertEquals(XMakeDiagnosticKind.VALIDATION_ERROR, diagnostic.kind)

        assertTrue(diagnostic.message.contains("Label 'missing' is not visible"))
    }

    fun testVisibleGotoAndLabelProduceNoDiagnostics() {
        val gotoIdentifier = identifierAtCaret(
            """
            goto do<caret>ne
            ::done::
            """.trimIndent()
        )
        assertTrue(diagnosticsOf(gotoIdentifier).isEmpty())

        val labelIdentifier = identifierAtCaret("::do<caret>ne::")
        assertTrue(diagnosticsOf(labelIdentifier).isEmpty())
    }

    fun testValidationAnalyzerAndDiagnosticQueryRequireCallerReadAccess() {
        val identifier = identifierAtCaret("set_<caret>project(\"demo\")")

        val analyzerFailure = AppExecutorUtil.getAppExecutorService().submit<Any> {
            runCatching { IdentifierValidation.validate(identifier, null) }.exceptionOrNull()
                ?: "no failure"
        }.get(30, TimeUnit.SECONDS)
        val queryFailure = AppExecutorUtil.getAppExecutorService().submit<Any> {
            runCatching { diagnosticsOf(identifier) }.exceptionOrNull()
                ?: "no failure"
        }.get(30, TimeUnit.SECONDS)

        assertTrue(analyzerFailure.toString(), analyzerFailure is AssertionError)
        assertTrue(queryFailure.toString(), queryFailure is AssertionError)
    }

    fun testInvalidatedIdentifierProducesNoValidationOrDiagnostics() {
        val identifier = identifierAtCaret("set_<caret>project(\"demo\")")
        configureXMakeLua("target(\"demo\")")

        assertFalse(identifier.isValid)
        assertNull(IdentifierValidation.validate(identifier, null))
        assertNull(IdentifierSemanticQuery.view(identifier))
    }
}
