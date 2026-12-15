package io.xmake.lang.lua.editor.completion

import com.intellij.psi.PsiFileFactory
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.analysis.VisibleDeclarationSemantics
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

    fun testVisibleDeclarationsReturnNeutralLuaSemantics() {
        val file = configureXMakeLua(
            """
            local visible = 1
            local current = vis<caret>
            """.trimIndent()
        )

        assertEquals(
            listOf(
                VisibleDeclarationSemantics(
                    name = "visible",
                    kind = IdentifierDeclarationKind.LOCAL_VARIABLE
                )
            ),
            LuaCompletionCandidateSource.visibleDeclarations(file, identifierAtCaret())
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
            LuaCompletionCandidateSource.visibleDeclarations(originalFile, copyPlace).map { it.name }
        )
    }
}
