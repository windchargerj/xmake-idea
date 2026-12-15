package io.xmake.lang.xmake.analysis.query.reference

import io.xmake.lang.XMakeTestCase

class IdentifierReferenceQueryTest : XMakeTestCase() {

    fun testReferenceProjectionKeepsParameterDeclarationOutOfReferenceCandidates() {
        val identifier = identifierAtCaret(
            """
            local function greet(na<caret>me)
                return name
            end
            """.trimIndent()
        )

        val semantics = IdentifierReferenceQuery.semantics(identifier)

        assertFalse(semantics.isReferenceCandidate)
    }

    fun testReferenceProjectionKeepsResolvedBuiltinModuleFunctionAsReferenceCandidate() {
        val identifier = identifierAtCaret(
            """
            local joined = path.jo<caret>in("src", "main.c")
            """.trimIndent()
        )

        val semantics = IdentifierReferenceQuery.semantics(identifier)

        assertTrue(semantics.isReferenceCandidate)
        assertNotNull(semantics.declaration)
    }

    fun testReferenceProjectionKeepsUnresolvedFunctionReferenceAsReferenceCandidate() {
        val identifier = identifierAtCaret(
            """
            missing_<caret>api()
            """.trimIndent()
        )

        val semantics = IdentifierReferenceQuery.semantics(identifier)

        assertTrue(semantics.isReferenceCandidate)
        assertNull(semantics.declaration)
    }

    fun testReferenceProjectionRejectsEditorRecoveryCallHeads() {
        val identifier = identifierAtCaret(
            """
            local function greet()
            end
            gre<caret>et
            """.trimIndent()
        )

        val semantics = IdentifierReferenceQuery.semantics(identifier)

        assertFalse(semantics.isReferenceCandidate)
    }
}
