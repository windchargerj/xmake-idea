package io.xmake.lang.xmake.analysis.validation.identifier

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.classification.call.CallAnalysis
import io.xmake.lang.xmake.analysis.classification.identifier.XMakeOverlayIdentifierClassification

class XMakeApiCallValidationTest : XMakeTestCase() {

    fun testIncludesAfterOpenOptionScopeUsesRuntimeVisibleRootFallback() {
        val identifier = identifierAtCaret(
            """
            option("demo")
                set_default(false)
                incl<caret>udes("child")
            option_end()
            """.trimIndent()
        )

        assertNull(XMakeApiCallValidation.validate(identifier, callableInfo = null))
    }

    fun testSetProjectAfterOpenOptionScopeStaysRootOnly() {
        val identifier = identifierAtCaret(
            """
            option("demo")
                set_default(false)
                set_<caret>project("demo")
            option_end()
            """.trimIndent()
        )

        val issue = XMakeApiCallValidation.validate(identifier, callableInfo = null)

        assertNotNull(issue)
        assertTrue(requireNotNull(issue).message.contains("API 'set_project' is not available"))
    }

    fun testOverlayFunctionCallDoesNotBypassApiAvailabilityValidation() {
        val identifier = identifierAtCaret(
            """
            target("demo")
                on_load(function (target)
                    set_<caret>project("demo")
                end)
            target_end()
            """.trimIndent()
        )
        val overlayCallable = CallAnalysis(
            kind = XMakeOverlayIdentifierClassification.FUNCTION_CALL
        )

        val issue = XMakeApiCallValidation.validate(identifier, overlayCallable)

        assertNotNull(issue)
        assertTrue(requireNotNull(issue).message.contains("set_project"))
    }
}
