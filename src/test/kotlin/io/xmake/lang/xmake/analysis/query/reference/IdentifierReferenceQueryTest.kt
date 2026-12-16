package io.xmake.lang.xmake.analysis.query.reference

import io.xmake.lang.XMakeTestCase

class IdentifierReferenceQueryTest : XMakeTestCase() {

    fun testParameterDeclarationIsNotAReferenceCandidate() {
        val identifier = identifierAtCaret(
            """
            local function greet(na<caret>me)
                return name
            end
            """.trimIndent()
        )

        assertFalse(IdentifierReferenceQuery.isReferenceCandidate(identifier))
    }

    fun testResolvedBuiltinModuleFunctionIsAReferenceCandidate() {
        val identifier = identifierAtCaret(
            """
            local joined = path.jo<caret>in("src", "main.c")
            """.trimIndent()
        )

        assertTrue(IdentifierReferenceQuery.isReferenceCandidate(identifier))
        assertNotNull(IdentifierReferenceQuery.resolve(identifier))
    }

    fun testUnresolvedFunctionIsAReferenceCandidate() {
        val identifier = identifierAtCaret(
            """
            missing_<caret>api()
            """.trimIndent()
        )

        assertTrue(IdentifierReferenceQuery.isReferenceCandidate(identifier))
        assertNull(IdentifierReferenceQuery.resolve(identifier))
    }

    fun testEditorRecoveryCallHeadIsNotAReferenceCandidate() {
        val identifier = identifierAtCaret(
            """
            local function greet()
            end
            gre<caret>et
            """.trimIndent()
        )

        assertFalse(IdentifierReferenceQuery.isReferenceCandidate(identifier))
    }
}
