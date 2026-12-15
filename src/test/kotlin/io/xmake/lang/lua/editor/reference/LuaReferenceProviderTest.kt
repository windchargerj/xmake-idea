package io.xmake.lang.lua.editor.reference

import com.intellij.psi.PsiElement
import com.intellij.psi.PsiReference
import com.intellij.util.ProcessingContext
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaIdentifier

class LuaReferenceProviderTest : XMakeTestCase() {

    fun testNonLuaElementIsExcludedWithoutInvokingFactory() {
        var invocationCount = 0
        val provider = TestProvider { identifier ->
            invocationCount++
            TestReference(identifier)
        }
        configureXMakeLua("local value = 1")

        assertTrue(provider.getReferencesByElement(myFixture.file, ProcessingContext()).isEmpty())
        assertEquals(0, invocationCount)
    }

    fun testAllSixReferenceCandidateExclusionsSkipFactory() {
        val excludedSources = listOf(
            "label" to "::do<caret>ne::",
            "declaration" to "local val<caret>ue = 1",
            "qualified function declaration final name" to "function module.gre<caret>et() end",
            "global assignment target" to "val<caret>ue = 1",
            "local attribute" to "local value <co<caret>nst> = 1",
            "table key" to "local values = { ke<caret>y = 1 }"
        )

        excludedSources.forEach { (caseName, source) ->
            var invocationCount = 0
            val provider = TestProvider { identifier ->
                invocationCount++
                TestReference(identifier)
            }
            val identifier = identifierAtCaret(source)

            assertTrue(
                "Expected $caseName '${identifier.text}' to be excluded",
                provider.getReferencesByElement(identifier, ProcessingContext()).isEmpty()
            )
            assertEquals("Factory must not run for $caseName", 0, invocationCount)
        }
    }

    fun testCandidateInvokesFactoryOnceWithSameIdentifierAndReturnsSingleReference() {
        val identifier = identifierAtCaret(
            """
            local value = 1
            local copy = val<caret>ue
            """.trimIndent()
        )
        val receivedIdentifiers = mutableListOf<LuaIdentifier>()
        val createdReference = TestReference(identifier)
        val provider = TestProvider { candidate ->
            receivedIdentifiers += candidate
            createdReference
        }

        val references = provider.getReferencesByElement(identifier, ProcessingContext())

        assertEquals(1, receivedIdentifiers.size)
        assertSame(identifier, receivedIdentifiers.single())
        assertEquals(1, references.size)
        assertSame(createdReference, references.single())
        assertSame(identifier, references.single().element)
    }

    private class TestProvider(
        referenceFactory: (LuaIdentifier) -> PsiReference
    ) : LuaReferenceProvider(referenceFactory)

    private class TestReference(identifier: LuaIdentifier) : LuaPsiReference(identifier) {
        override fun resolve(): PsiElement? = null

        override fun isReferenceTo(element: PsiElement): Boolean = false

        override fun handleElementRename(newElementName: String): PsiElement = identifier

        override fun bindToElement(element: PsiElement): PsiElement = identifier
    }
}
