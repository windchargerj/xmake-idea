package io.xmake.lang.lua.editor.completion

import com.intellij.psi.PsiFileFactory
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.IdentifierDeclarationKind
import io.xmake.lang.lua.psi.LuaFile

class LuaCompletionCandidateSourceTest : XMakeTestCase() {

    fun testKeywordsPreserveLuaLexicalOrder() {
        assertEquals(
            listOf(
                "and", "break", "do", "else", "elseif", "end", "false", "for", "function",
                "goto", "if", "in", "local", "nil", "not", "or", "repeat", "return",
                "then", "true", "until", "while"
            ),
            LuaCompletionCandidateSource.keywords()
        )
    }

    fun testGotoOffersForwardLabelsButDoesNotCrossFunctionOrChildBlockBoundaries() {
        val place = identifierAtCaret(
            """
            ::outside::
            local function run()
                goto ne<caret>xt
                do ::hidden:: end
                ::next::
            end
            """.trimIndent()
        )
        assertEquals(listOf("next"), LuaCompletionCandidateSource.labelsAfterGoto(place))
    }

    fun testEmptyGotoSuggestionsDifferFromOrdinaryCompletion() {
        val label = identifierAtCaret("goto mi<caret>ssing")
        assertEquals(emptyList<String>(), LuaCompletionCandidateSource.labelsAfterGoto(label))
        val value = identifierAtCaret("print(mi<caret>ssing)")
        assertNull(LuaCompletionCandidateSource.labelsAfterGoto(value))
    }

    fun testVisibleDeclarationsReturnNeutralLuaSemantics() {
        val file = configureXMakeLua(
            """
            local visible = 1
            local current = vis<caret>
            """.trimIndent()
        )

        assertEquals(
            listOf(
                LuaNameCompletion(
                    name = "visible",
                    kind = IdentifierDeclarationKind.LOCAL_VARIABLE
                )
            ),
            LuaCompletionCandidateSource.visibleNames(file, identifierAtCaret())
        )
    }

    fun testCompletionCopyOffsetMapsBackToOriginalLuaFile() {
        val originalFile = configureXMakeLua(
            """
            local visible = 1
            <caret>
            """.trimIndent()
        )
        val completionCopy = PsiFileFactory.getInstance(project).createFileFromText(
            "xmake.lua",
            originalFile.language,
            originalFile.text + "completion_dummy"
        ) as LuaFile
        val copyPlace = requireNotNull(
            completionCopy.findElementAt(completionCopy.textLength - 1)
        )

        assertEquals(
            listOf("visible"),
            LuaCompletionCandidateSource.visibleNames(originalFile, copyPlace).map { it.name }
        )
    }
}
